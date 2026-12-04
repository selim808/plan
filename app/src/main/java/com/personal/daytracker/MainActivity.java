package com.personal.daytracker;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;

/**
 * Hosts the tracker UI (assets/index.html) in a WebView.
 * All data is one JSON file in the app's private storage (see Store),
 * which Android Auto Backup copies to the user's Google account.
 */
public class MainActivity extends Activity {
    private static final int REQ_EXPORT = 1;
    private static final int REQ_IMPORT = 2;
    private static final int REQ_NOTIF = 3;
    private static final int MAX_IMPORT_BYTES = 20 * 1024 * 1024;

    private static WeakReference<MainActivity> current = new WeakReference<>(null);

    private WebView web;
    private String pendingExport;
    private boolean pageReady;
    private Intent pendingOpen;

    /** Called when a notification button changed the data file, so the open screen reloads it. */
    static void dataChanged() {
        MainActivity a = current.get();
        if (a != null) a.runOnUiThread(() -> a.callJs("reloadData", ""));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        current = new WeakReference<>(this);
        Scheduler.channels(this);

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return true; // the app never navigates away from its own page
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageReady = true;
                if (pendingOpen != null) {
                    openFrom(pendingOpen);
                    pendingOpen = null;
                }
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
        pendingOpen = getIntent();

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (pageReady) openFrom(intent);
        else pendingOpen = intent;
    }

    @Override
    protected void onResume() {
        super.onResume();
        current = new WeakReference<>(this);
        if (pageReady) callJs("reloadData", "");
        Scheduler.reschedule(this, System.currentTimeMillis());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_NOTIF && pageReady) callJs("render", "");
    }

    /** A tapped notification says which screen to show. */
    private void openFrom(Intent i) {
        if (i == null) return;
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            // Text shared from Claude (or anywhere): the page previews any Day Tracker code in it.
            CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            i.setAction(Intent.ACTION_MAIN);
            i.removeExtra(Intent.EXTRA_TEXT);
            callJs("onShared", JSONObject.quote(t == null ? "" : t.toString()));
            return;
        }
        if (i.getStringExtra("tab") == null) return;
        callJs("openTab", JSONObject.quote(i.getStringExtra("tab")) + "," + JSONObject.quote(String.valueOf(i.getStringExtra("date"))));
        i.removeExtra("tab");
    }

    private void applyBars(String mode) {
        int bg;
        boolean lightIcons;
        switch (mode) {
            case "dark": bg = Color.parseColor("#111413"); lightIcons = true; break;
            case "sepia": bg = Color.parseColor("#F5ECD7"); lightIcons = false; break;
            default: bg = Color.WHITE; lightIcons = false;
        }
        Window w = getWindow();
        w.setStatusBarColor(bg);
        w.setNavigationBarColor(bg);
        web.setBackgroundColor(bg);
        View d = w.getDecorView();
        int flags = d.getSystemUiVisibility();
        int dark = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        d.setSystemUiVisibility(lightIcons ? (flags & ~dark) : (flags | dark));
    }

    private void callJs(String fn, String arg) {
        web.post(() -> web.evaluateJavascript("window." + fn + "&&window." + fn + "(" + arg + ")", null));
    }

    private class Bridge {
        @JavascriptInterface
        public String load() {
            return Store.read(MainActivity.this);
        }

        @JavascriptInterface
        public void save(String json) {
            if (Store.write(MainActivity.this, json)) {
                Scheduler.reschedule(MainActivity.this, System.currentTimeMillis());
            }
        }

        @JavascriptInterface
        public void exportBackup(String json, String name) {
            runOnUiThread(() -> {
                pendingExport = json;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("application/json");
                i.putExtra(Intent.EXTRA_TITLE, name);
                try {
                    startActivityForResult(i, REQ_EXPORT);
                } catch (Exception e) {
                    callJs("onExported", "false");
                }
            });
        }

        @JavascriptInterface
        public void importBackup() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain", "application/octet-stream"});
                try {
                    startActivityForResult(i, REQ_IMPORT);
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public void setTheme(String mode) {
            runOnUiThread(() -> applyBars(mode == null ? "light" : mode));
        }

        @JavascriptInterface
        public boolean isNight() {
            int m = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return m == Configuration.UI_MODE_NIGHT_YES;
        }

        @JavascriptInterface
        public boolean notifAllowed() {
            return getSystemService(NotificationManager.class).areNotificationsEnabled();
        }

        @JavascriptInterface
        public void shareText(String text) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
                try {
                    startActivity(Intent.createChooser(i, "Send to Claude"));
                } catch (Exception ignored) {
                }
            });
        }

        @JavascriptInterface
        public void copyText(String text) {
            runOnUiThread(() -> getSystemService(ClipboardManager.class)
                    .setPrimaryClip(ClipData.newPlainText("Day Tracker", text)));
        }

        @JavascriptInterface
        public void pasteFromClipboard() {
            runOnUiThread(() -> {
                String t = "";
                ClipData c = getSystemService(ClipboardManager.class).getPrimaryClip();
                if (c != null && c.getItemCount() > 0) {
                    CharSequence cs = c.getItemAt(0).coerceToText(MainActivity.this);
                    if (cs != null) t = cs.toString();
                }
                callJs("onShared", JSONObject.quote(t));
            });
        }

        @JavascriptInterface
        public void openNotifSettings() {
            runOnUiThread(() -> {
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                try {
                    startActivity(i);
                } catch (Exception ignored) {
                }
            });
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Uri uri = (resultCode == RESULT_OK && data != null) ? data.getData() : null;
        if (requestCode == REQ_EXPORT) {
            boolean ok = false;
            if (uri != null && pendingExport != null) {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    out.write(pendingExport.getBytes(StandardCharsets.UTF_8));
                    ok = true;
                } catch (Exception ignored) {
                }
            }
            pendingExport = null;
            callJs("onExported", ok ? "true" : "false");
        } else if (requestCode == REQ_IMPORT && uri != null) {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                String text = Store.readAll(in, MAX_IMPORT_BYTES);
                callJs("onImport", JSONObject.quote(text));
            } catch (Exception e) {
                callJs("onImport", "''");
            }
        }
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.handleBack?window.handleBack():false", v -> {
            if (!"true".equals(v)) finish();
        });
    }
}
