package com.biznes.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/** Раз в день проверяет сроки оплаты и показывает уведомление. Работает без интернета. */
public class Reminders extends BroadcastReceiver {

    private static final String CHECK = "com.biznes.app.CHECK", CHANNEL = "debts";

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("reminders", Context.MODE_PRIVATE);
    }

    static boolean allowed(Context c) {
        return c.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    static void save(Context c, String json) {
        prefs(c).edit().putString("data", json).apply();
        schedule(c);
    }

    private static JSONObject data(Context c) {
        try {
            return new JSONObject(prefs(c).getString("data", "{}"));
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static void schedule(Context c) {
        JSONObject d = data(c);
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent pi = PendingIntent.getBroadcast(c, 0, new Intent(c, Reminders.class).setAction(CHECK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        if (!d.optBoolean("on")) return;
        Calendar at = Calendar.getInstance();
        at.set(Calendar.HOUR_OF_DAY, d.optInt("hour", 9));
        at.set(Calendar.MINUTE, 0);
        at.set(Calendar.SECOND, 0);
        at.set(Calendar.MILLISECOND, 0);
        if (at.getTimeInMillis() <= System.currentTimeMillis()) at.add(Calendar.DATE, 1);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), pi);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        if (CHECK.equals(intent.getAction())) check(c);
        schedule(c); // следующий день, а также после перезагрузки, обновления и смены времени
    }

    private static long day(String iso) throws java.text.ParseException {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.parse(iso).getTime() / 86400000L;
    }

    private static void check(Context c) {
        JSONObject d = data(c);
        JSONArray items = d.optJSONArray("items");
        if (!d.optBoolean("on") || items == null || !allowed(c)) return;
        List<String> lines = new ArrayList<>();
        try {
            long today = day(new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date()));
            for (int i = 0; i < items.length(); i++) {
                JSONObject x = items.getJSONObject(i);
                long late = today - day(x.getString("d"));
                // в день срока, на 1-й и 3-й день просрочки, дальше раз в неделю
                if (late == 0) lines.add("Сегодня: " + x.getString("n") + ", " + x.getString("a"));
                else if (late == 1 || late == 3 || (late > 0 && late % 7 == 0))
                    lines.add("Просрочено: " + x.getString("n") + ", " + x.getString("a"));
            }
        } catch (Exception e) {
            return;
        }
        if (!lines.isEmpty()) show(c, lines);
    }

    private static Notification.Builder builder(Context c) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        return b.setSmallIcon(R.drawable.ic_notify).setColor(0xff0f5a46).setContentTitle("Пора получить оплату");
    }

    private static void show(Context c, List<String> lines) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Напоминания о долгах", NotificationManager.IMPORTANCE_DEFAULT));
        }
        Notification.InboxStyle style = new Notification.InboxStyle();
        for (int i = 0; i < lines.size() && i < 6; i++) style.addLine(lines.get(i));
        if (lines.size() > 6) style.setSummaryText("и ещё " + (lines.size() - 6));
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class)
                .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        // на заблокированном экране имена и суммы не показываем
        nm.notify(1, builder(c).setContentText(lines.size() == 1 ? lines.get(0) : "Клиентов: " + lines.size())
                .setStyle(style).setContentIntent(open).setAutoCancel(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(builder(c).setContentText("Откройте приложение").build()).build());
    }
}
