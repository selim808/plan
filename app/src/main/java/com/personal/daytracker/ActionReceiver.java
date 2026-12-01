package com.personal.daytracker;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.json.JSONArray;
import org.json.JSONObject;

/** Handles the Done / Not yet buttons on a check-in notification. */
public class ActionReceiver extends BroadcastReceiver {
    static final String ACTION_DONE = "com.personal.daytracker.DONE";
    static final String ACTION_NOT_YET = "com.personal.daytracker.NOT_YET";

    @Override
    public void onReceive(Context c, Intent intent) {
        c.getSystemService(NotificationManager.class).cancel(intent.getIntExtra("nid", 0));
        if (!ACTION_DONE.equals(intent.getAction())) return;
        String id = intent.getStringExtra("task");
        boolean changed = false;
        synchronized (Store.LOCK) {
            try {
                JSONObject d = new JSONObject(Store.read(c));
                JSONArray ts = d.optJSONArray("tasks");
                if (ts != null) for (int i = 0; i < ts.length(); i++) {
                    JSONObject t = ts.optJSONObject(i);
                    if (t != null && t.optString("id").equals(id)) {
                        t.put("p", 100);
                        changed = true;
                        break;
                    }
                }
                if (changed) Store.write(c, d.toString());
            } catch (Exception ignored) {
            }
        }
        if (changed) {
            Scheduler.reschedule(c, System.currentTimeMillis());
            MainActivity.dataChanged();
        }
    }
}
