package com.personal.daytracker;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Hosts the tracker UI (assets/index.html) in a WebView.
 * All data is one JSON file in the app's private storage (files/data.json),
 * which Android Auto Backup copies to the user's Google account.
 */
public class MainActivity extends Activity {
    private static final int REQ_EXPORT = 1;
    private static final int REQ_IMPORT = 2;
    private static final int MAX_IMPORT_BYTES = 20 * 1024 * 1024;

    private WebView web;
    private String pendingExport;
    private final Object fileLock = new Object();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    private File dataFile() {
        return new File(getFilesDir(), "data.json");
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
            synchronized (fileLock) {
                File f = dataFile();
                if (!f.exists()) return "";
                try (InputStream in = new FileInputStream(f)) {
                    return readAll(in, Integer.MAX_VALUE);
                } catch (Exception e) {
                    return "";
                }
            }
        }

        @JavascriptInterface
        public void save(String json) {
            synchronized (fileLock) {
                File tmp = new File(getFilesDir(), "data.json.tmp");
                try (OutputStream out = new FileOutputStream(tmp)) {
                    out.write(json.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                } catch (Exception e) {
                    return;
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(dataFile()); // atomic replace, so a crash never leaves half a file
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
                String text = readAll(in, MAX_IMPORT_BYTES);
                callJs("onImport", JSONObject.quote(text));
            } catch (Exception e) {
                callJs("onImport", "''");
            }
        }
    }

    private static String readAll(InputStream in, int max) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n, total = 0;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (total > max) throw new Exception("too large");
            bo.write(buf, 0, n);
        }
        return bo.toString("UTF-8");
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.handleBack?window.handleBack():false", v -> {
            if (!"true".equals(v)) finish();
        });
    }
}
