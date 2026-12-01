package com.personal.daytracker;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Works out reminder times from data.json and keeps exactly one alarm set: the next one.
 * When it fires, AlarmReceiver posts every reminder due at that moment and asks for the next.
 */
final class Scheduler {
    static final String CH_START = "task_start", CH_CHECK = "task_checkin", CH_WEEK = "weekly_review";
    static final String EXTRA_AT = "at";
    private static final int WEEKLY_OFFSET_MIN = 15 * 60; // 1 hour before the 16-hour day ends

    private Scheduler() {}

    static final class Ev {
        long at;
        String kind; // start | check | week
        String date;
        String taskId = "";
        String title = "";
        String bucket = "";
        int startMin, endMin;
        int color = 0xFF0F6B4F;

        int notifId() {
            return (kind + ":" + taskId + ":" + date).hashCode();
        }
    }

    static void channels(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH_START, "Task starting", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel(CH_CHECK, "Task check-in", NotificationManager.IMPORTANCE_HIGH));
        nm.createNotificationChannel(new NotificationChannel(CH_WEEK, "Weekly review", NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static long at(LocalDate d, int minutes, ZoneId z) {
        return d.atStartOfDay(z).plusMinutes(minutes).toInstant().toEpochMilli();
    }

    /** All reminders with from < at <= to. */
    static List<Ev> events(Context c, long from, long to) {
        List<Ev> out = new ArrayList<>();
        String raw = Store.read(c);
        if (raw.isEmpty()) return out;
        try {
            JSONObject d = new JSONObject(raw);
            JSONObject n = d.optJSONObject("notif");
            boolean onStart = n == null || n.optBoolean("start", true);
            boolean onCheck = n == null || n.optBoolean("check", true);
            boolean onWeek = n == null || n.optBoolean("weekly", true);
            JSONObject wake = d.optJSONObject("wake");
            int defWake = d.optInt("defWake", 330);
            ZoneId z = ZoneId.systemDefault();

            Map<String, String> names = new HashMap<>();
            Map<String, Integer> colors = new HashMap<>();
            JSONArray bs = d.optJSONArray("buckets");
            if (bs != null) for (int i = 0; i < bs.length(); i++) {
                JSONObject b = bs.optJSONObject(i);
                if (b == null) continue;
                names.put(b.optString("id"), b.optString("n"));
                try { colors.put(b.optString("id"), Color.parseColor(b.optString("c"))); } catch (Exception ignored) {}
            }

            JSONArray ts = d.optJSONArray("tasks");
            if (ts != null && (onStart || onCheck)) for (int i = 0; i < ts.length(); i++) {
                JSONObject t = ts.optJSONObject(i);
                if (t == null || t.optBoolean("m") || t.optDouble("p", 0) >= 100) continue;
                String date = t.optString("date");
                LocalDate ld;
                try { ld = LocalDate.parse(date); } catch (Exception e) { continue; }
                int w = (wake != null && wake.has(date)) ? wake.optInt(date, defWake) : defWake;
                int s = w + t.optInt("off"), e = s + t.optInt("dur", 60);
                for (int k = 0; k < 2; k++) {
                    if (k == 0 && !onStart || k == 1 && !onCheck) continue;
                    long when = at(ld, k == 0 ? s : e, z);
                    if (when <= from || when > to) continue;
                    Ev ev = new Ev();
                    ev.at = when; ev.kind = k == 0 ? "start" : "check"; ev.date = date;
                    ev.taskId = t.optString("id"); ev.title = t.optString("t");
                    ev.bucket = names.getOrDefault(t.optString("b"), "");
                    ev.color = colors.getOrDefault(t.optString("b"), ev.color);
                    ev.startMin = s; ev.endMin = e;
                    out.add(ev);
                }
            }

            if (onWeek) {
                LocalDate today = LocalDate.now(z);
                for (int i = -1; i <= 9; i++) {
                    LocalDate ld = today.plusDays(i);
                    if (ld.getDayOfWeek() != DayOfWeek.SATURDAY) continue;
                    String date = ld.toString();
                    int w = (wake != null && wake.has(date)) ? wake.optInt(date, defWake) : defWake;
                    long when = at(ld, w + WEEKLY_OFFSET_MIN, z);
                    if (when <= from || when > to) continue;
                    Ev ev = new Ev();
                    ev.at = when; ev.kind = "week"; ev.date = date;
                    out.add(ev);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static PendingIntent alarmIntent(Context c, long when) {
        Intent i = new Intent(c, AlarmReceiver.class).putExtra(EXTRA_AT, when);
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Sets the single alarm for the first reminder after {@code from}. */
    static void reschedule(Context c, long from) {
        long next = Long.MAX_VALUE;
        for (Ev e : events(c, from, from + 10L * 24 * 3600 * 1000)) next = Math.min(next, e.at);
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (next == Long.MAX_VALUE) {
            am.cancel(alarmIntent(c, 0));
            return;
        }
        PendingIntent pi = alarmIntent(c, next);
        boolean exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms();
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
    }

    private static String hm(int m) {
        m = ((m % 1440) + 1440) % 1440;
        return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    static void post(Context c, Ev e) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        Intent open = new Intent(c, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("tab", "week".equals(e.kind) ? "review" : "day")
                .putExtra("date", e.date);
        PendingIntent openPi = PendingIntent.getActivity(c, e.notifId(), open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String letter = e.bucket.isEmpty() ? "" : e.bucket.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + ": ";
        String range = hm(e.startMin) + "–" + hm(e.endMin);

        Notification.Builder b;
        switch (e.kind) {
            case "start":
                b = new Notification.Builder(c, CH_START)
                        .setContentTitle("Now: " + letter + e.title)
                        .setContentText(range + (e.bucket.isEmpty() ? "" : " · " + e.bucket));
                break;
            case "check":
                b = new Notification.Builder(c, CH_CHECK)
                        .setContentTitle("Did you finish " + letter + e.title + "?")
                        .setContentText(range + (e.bucket.isEmpty() ? "" : " · " + e.bucket))
                        .addAction(action(c, e, ActionReceiver.ACTION_DONE, "Done"))
                        .addAction(action(c, e, ActionReceiver.ACTION_NOT_YET, "Not yet"));
                break;
            default:
                b = new Notification.Builder(c, CH_WEEK)
                        .setContentTitle("Time for your weekly review")
                        .setContentText("See what you finished, what slipped, and plan next week.");
        }
        b.setSmallIcon(R.drawable.ic_notif)
                .setColor(e.color)
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .setWhen(e.at)
                .setShowWhen(true);
        nm.notify(e.notifId(), b.build());
    }

    private static Notification.Action action(Context c, Ev e, String act, String label) {
        Intent i = new Intent(c, ActionReceiver.class).setAction(act)
                .putExtra("task", e.taskId).putExtra("nid", e.notifId());
        PendingIntent pi = PendingIntent.getBroadcast(c, (act + e.notifId()).hashCode(), i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_notif), label, pi).build();
    }
}
