package dev.jumaoqaq.toolbox.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

/**
 * 截止提醒的闹钟接收器：manifest 注册，App 进程死了也能收到。
 *
 * <p>只干一件事：把闹钟里带的（标题/课程/截止时间/提前量/提醒方式）发成一条通知，
 * 点通知回到 App 首页。不做任何网络请求——receiver 生命周期短，别放重活。</p>
 *
 * <p>Android 8.0 起声音/震动是 channel 级别，不能对单条通知临时改。所以五种提醒方式
 * 各对应一个固定 channel：静默、仅声音、仅震动、声音+震动、强提醒。旧 channel
 * {@code ykt_reminder} 不再使用，避免用户改过旧 channel 后新逻辑失效。</p>
 */
public class YktReminderReceiver extends BroadcastReceiver {

    static final String ACTION_STOP_ALERT = "dev.jumaoqaq.toolbox.app.YKT_STOP_ALERT";

    private static final String CH_QUIET = "ykt_reminder_quiet";
    private static final String CH_SOUND = "ykt_reminder_sound";
    private static final String CH_VIBRATE = "ykt_reminder_vibrate";
    private static final String CH_SOUND_VIBRATE = "ykt_reminder_sound_vibrate";
    private static final String CH_STRONG = "ykt_reminder_strong";
    // 持续震动专用的 channel：声音只响一次，震动交给 YktVibrate 循环
    private static final String CH_VIBRATE_LOOP = "ykt_reminder_vibrate_loop";
    private static final String CH_SOUND_VIBRATE_LOOP = "ykt_reminder_sound_vibrate_loop";
    private static final String CH_STRONG_LOOP = "ykt_reminder_strong_loop";

    private static final long[] VIBRATE_LIGHT = YktReminder.VIBRATE_LIGHT;
    private static final long[] VIBRATE_STRONG = YktReminder.VIBRATE_STRONG;

    @Override
    public void onReceive(Context c, Intent it) {
        if (ACTION_STOP_ALERT.equals(it.getAction())) {
            int stopCode = it.getIntExtra("code", 0);
            if (stopCode == 0 && it.getData() != null) {
                try {
                    stopCode = Integer.parseInt(it.getData().getLastPathSegment());
                } catch (Exception ignore) {
                }
            }
            YktVibrate.stop(c);
            YktAlertService.stop(c);
            if (stopCode != 0) {
                NotificationManager nm = (NotificationManager)
                        c.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel(stopCode);
            }
            return;
        }
        String title = it.getStringExtra("title");
        if (title == null || title.length() == 0) return;
        int code = it.getIntExtra("code", 0);
        String course = it.getStringExtra("course");
        long endMs = it.getLongExtra("endMs", 0);
        String lead = it.getStringExtra("lead");
        String mode = YktReminder.normalizeMode(it.getStringExtra("mode"));
        boolean looping = YktVibrate.hasVibration(mode);
        // 先删存档再发通知：MainActivity.onResume 的 restore() 不会再把同一条挂到 5 秒后
        if (code != 0) YktReminder.removeAlarm(c, code);

        NotificationManager nm = (NotificationManager)
                c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        ensureChannels(nm);

        // 带震动的模式：直接在 receiver 里拉起循环震动（不依赖前台服务，
        // realme / Android 15 实测会拒绝广播接收器后台启动 FGS）
        if (looping) YktVibrate.start(c, mode);

        String when = endMs > 0 ? YktTodo.when(endMs) : "不限时";
        String state = endMs > 0 ? YktTodo.left(endMs) : "不限时";
        String text = (course != null && course.length() > 0 ? course + " · " : "")
                + state + (endMs > 0 ? "（截止 " + when + "）" : "");

        // 原来只用 title+lead：不同课程的同名作业会互相覆盖通知。
        // code 本身含课程/作业 id，优先用它；没有 code 时把 course 也拼进 hash。
        int nid = code != 0 ? code
                : ("ykt_" + title + "_" + (course == null ? "" : course) + "_" + lead).hashCode();

        Intent open = new Intent(c, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 700001, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, looping ? channelForLoop(mode) : channelFor(mode))
                : new Notification.Builder(c);
        applyLegacyAlert(b, mode);

        b.setSmallIcon(R.drawable.ic_alarm)
                .setContentTitle((endMs > 0 && endMs <= System.currentTimeMillis()
                        ? "已截止：" : "截止提醒：") + title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(pi);

        if (looping) {
            Intent stopAct = new Intent(c, YktStopActivity.class)
                    .setData(Uri.parse("ykt://stop/" + nid))
                    .putExtra("code", nid);
            PendingIntent stopActPi = PendingIntent.getActivity(c, 700002, stopAct,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent del = new Intent(c, YktReminderReceiver.class)
                    .setAction(ACTION_STOP_ALERT)
                    .setData(Uri.parse("ykt://stop/" + nid))
                    .putExtra("code", nid);
            PendingIntent delPi = PendingIntent.getBroadcast(c, 700003, del,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.setDeleteIntent(delPi)
                    .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止震动", stopActPi);
            // 持续震动不靠通知渠道的一次性震动
            if (Build.VERSION.SDK_INT < 26) b.setVibrate(null);
        }

        try {
            nm.notify(nid, b.build());
        } catch (SecurityException noPermission) {
            // Android 13+ 用户拒绝通知权限时静默失败；打开 App 里还能看到待办
        }

        if (!looping) return;
        // 不再拉起前台服务：realme / Android 15 实测会拒绝广播接收器后台启动 FGS，
        // 服务刚创建就被杀，反而留下一条重复通知。持续震动已由 YktVibrate 直接完成。
    }

    /** 仅在 Android 8.0 以下用；8.0+ 的 channel 已经固定了声音和震动。 */
    private static void applyLegacyAlert(Notification.Builder b, String mode) {
        if (Build.VERSION.SDK_INT >= 26) return;
        if (YktReminder.MODE_QUIET.equals(mode)) {
            b.setPriority(Notification.PRIORITY_LOW);
            b.setSound(null);
            b.setVibrate(null);
        } else if (YktReminder.MODE_SOUND.equals(mode)) {
            b.setPriority(Notification.PRIORITY_DEFAULT);
            b.setSound(defaultSound());
            b.setVibrate(null);
        } else if (YktReminder.MODE_VIBRATE.equals(mode)) {
            b.setPriority(Notification.PRIORITY_DEFAULT);
            b.setSound(null);
            b.setVibrate(VIBRATE_LIGHT);
        } else if (YktReminder.MODE_STRONG.equals(mode)) {
            b.setPriority(Notification.PRIORITY_HIGH);
            b.setSound(defaultSound());
            b.setVibrate(VIBRATE_STRONG);
        } else {
            b.setPriority(Notification.PRIORITY_DEFAULT);
            b.setSound(defaultSound());
            b.setVibrate(VIBRATE_LIGHT);
        }
    }

    private static Uri defaultSound() {
        return Settings.System.DEFAULT_NOTIFICATION_URI;
    }

    private static String channelFor(String mode) {
        if (YktReminder.MODE_QUIET.equals(mode)) return CH_QUIET;
        if (YktReminder.MODE_SOUND.equals(mode)) return CH_SOUND;
        if (YktReminder.MODE_VIBRATE.equals(mode)) return CH_VIBRATE;
        if (YktReminder.MODE_STRONG.equals(mode)) return CH_STRONG;
        return CH_SOUND_VIBRATE;
    }

    /** 带震动模式走持续服务的 channel：声音只响一次，channel 本身不震。 */
    static String channelForLoop(String mode) {
        mode = YktReminder.normalizeMode(mode);
        if (YktReminder.MODE_STRONG.equals(mode)) return CH_STRONG_LOOP;
        if (YktReminder.MODE_VIBRATE.equals(mode)) return CH_VIBRATE_LOOP;
        return CH_SOUND_VIBRATE_LOOP;
    }

    /** 固定 channel；已创建过时系统会保留用户改过的设置，不再覆盖。 */
    static void ensureChannels(NotificationManager nm) {
        if (Build.VERSION.SDK_INT < 26) return;
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();

        NotificationChannel quiet = new NotificationChannel(CH_QUIET,
                "截止提醒 · 静默", NotificationManager.IMPORTANCE_LOW);
        quiet.setDescription("只在通知栏留一条，不响也不震");
        quiet.setSound(null, null);
        quiet.enableVibration(false);
        quiet.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(quiet);

        NotificationChannel sound = new NotificationChannel(CH_SOUND,
                "截止提醒 · 仅声音", NotificationManager.IMPORTANCE_DEFAULT);
        sound.setDescription("短提示音，不震动");
        sound.setSound(defaultSound(), attrs);
        sound.enableVibration(false);
        sound.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(sound);

        NotificationChannel vibrate = new NotificationChannel(CH_VIBRATE,
                "截止提醒 · 仅震动", NotificationManager.IMPORTANCE_DEFAULT);
        vibrate.setDescription("不响，只震动");
        vibrate.setSound(null, null);
        vibrate.enableVibration(true);
        vibrate.setVibrationPattern(VIBRATE_LIGHT);
        vibrate.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(vibrate);

        NotificationChannel both = new NotificationChannel(CH_SOUND_VIBRATE,
                "截止提醒 · 声音+震动", NotificationManager.IMPORTANCE_DEFAULT);
        both.setDescription("短提示音 + 轻震动");
        both.setSound(defaultSound(), attrs);
        both.enableVibration(true);
        both.setVibrationPattern(VIBRATE_LIGHT);
        both.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(both);

        NotificationChannel strong = new NotificationChannel(CH_STRONG,
                "截止提醒 · 强提醒", NotificationManager.IMPORTANCE_HIGH);
        strong.setDescription("高优先级弹出，短提示音 + 较强震动；建议只给最后 1 小时用");
        strong.setSound(defaultSound(), attrs);
        strong.enableVibration(true);
        strong.setVibrationPattern(VIBRATE_STRONG);
        strong.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(strong);

        NotificationChannel vibrateLoop = new NotificationChannel(CH_VIBRATE_LOOP,
                "截止提醒 · 仅震动（持续）", NotificationManager.IMPORTANCE_DEFAULT);
        vibrateLoop.setDescription("不响，持续震动到你点通知、进 App 或点停止");
        vibrateLoop.setSound(null, null);
        vibrateLoop.enableVibration(false); // 震动由前台服务循环，channel 不重复震
        vibrateLoop.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(vibrateLoop);

        NotificationChannel bothLoop = new NotificationChannel(CH_SOUND_VIBRATE_LOOP,
                "截止提醒 · 声音+震动（持续）", NotificationManager.IMPORTANCE_DEFAULT);
        bothLoop.setDescription("响一声，然后持续轻震到用户确认");
        bothLoop.setSound(defaultSound(), attrs);
        bothLoop.enableVibration(false);
        bothLoop.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(bothLoop);

        NotificationChannel strongLoop = new NotificationChannel(CH_STRONG_LOOP,
                "截止提醒 · 强提醒（持续）", NotificationManager.IMPORTANCE_HIGH);
        strongLoop.setDescription("高优先级弹出，响一声后持续较强震动直到用户确认");
        strongLoop.setSound(defaultSound(), attrs);
        strongLoop.enableVibration(false);
        strongLoop.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(strongLoop);
    }

    private static String leadText(String lead) {
        // lead 现在是分钟数字符串（如 "1440"），文案统一走 YktReminder 的格式化
        return YktReminder.leadText(lead);
    }
}
