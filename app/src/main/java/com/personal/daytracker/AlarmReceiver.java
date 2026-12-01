package com.personal.daytracker;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Fires at a reminder time: posts everything due at that moment, then sets the next alarm. */
public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        long at = intent.getLongExtra(Scheduler.EXTRA_AT, 0);
        if (at > 0) {
            Scheduler.channels(c);
            for (Scheduler.Ev e : Scheduler.events(c, at - 1000, at + 1000)) Scheduler.post(c, e);
        }
        Scheduler.reschedule(c, Math.max(at + 1000, System.currentTimeMillis()));
    }
}
