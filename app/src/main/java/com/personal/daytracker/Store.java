package com.personal.daytracker;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** The app's single data file (files/data.json), shared by the UI and the notification receivers. */
final class Store {
    static final Object LOCK = new Object();

    private Store() {}

    static File file(Context c) {
        return new File(c.getFilesDir(), "data.json");
    }

    static String read(Context c) {
        synchronized (LOCK) {
            File f = file(c);
            if (!f.exists()) return "";
            try (InputStream in = new FileInputStream(f)) {
                return readAll(in, Integer.MAX_VALUE);
            } catch (Exception e) {
                return "";
            }
        }
    }

    static boolean write(Context c, String json) {
        synchronized (LOCK) {
            File tmp = new File(c.getFilesDir(), "data.json.tmp");
            try (OutputStream out = new FileOutputStream(tmp)) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
                out.flush();
            } catch (Exception e) {
                return false;
            }
            return tmp.renameTo(file(c)); // atomic replace
        }
    }

    static String readAll(InputStream in, int max) throws Exception {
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
}
