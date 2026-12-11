package com.ale.lunita;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

/** Guarda y programa los avisos (recordatorio diario, regla, días fértiles). */
public final class Reminders {

    static final String CHANNEL = "lunita_avisos";
    private static final String PREFS = "lunita_avisos";

    private Reminders() { }

    static void save(Context c, String json) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        p.edit().putString("list", json).apply();
    }

    static void schedule(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        // Cancela los avisos anteriores
        int old = p.getInt("count", 0);
        for (int i = 0; i < old; i++) {
            PendingIntent pi = PendingIntent.getBroadcast(c, i, new Intent(c, ReminderReceiver.class),
                    PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
            if (pi != null) {
                am.cancel(pi);
                pi.cancel();
            }
        }

        int count = 0;
        long now = System.currentTimeMillis();
        try {
            JSONArray arr = new JSONArray(p.getString("list", "[]"));
            for (int i = 0; i < arr.length() && count < 60; i++) {
                JSONObject o = arr.getJSONObject(i);
                long at = o.getLong("at");
                if (at <= now) continue;
                Intent it = new Intent(c, ReminderReceiver.class);
                it.putExtra("title", o.optString("title", "Lunita"));
                it.putExtra("text", o.optString("text", ""));
                it.putExtra("id", count);
                PendingIntent pi = PendingIntent.getBroadcast(c, count, it,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                count++;
            }
        } catch (Exception ignored) { }
        p.edit().putInt("count", count).apply();
    }

    static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Avisos de Lunita",
                        NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("Recordatorios de tu diario, tu regla y tus días fértiles");
                nm.createNotificationChannel(ch);
            }
        }
    }
}
