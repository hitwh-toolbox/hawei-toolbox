package dev.jumaoqaq.toolbox.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * 持续震动的「直接震动」实现：不依赖前台服务，广播接收器里就能拉起。
 *
 * <p>为什么不用前台服务：部分系统（实测 realme / Android 15）会拒绝广播接收器在后台
 * 启动前台服务（{@code ForegroundServiceStartNotAllowedException}），服务刚创建就被杀，
 * 震动也就没了。这里直接在 receiver 里调用 Vibrator 循环震动，同时用 AlarmManager
 * 挂一个 5 分钟后的停止闹钟兜底；点通知、进 App、点「停止震动」、划掉通知或解锁
 * 手机都会取消。</p>
 *
 * <p>震动用 ALARM 用途：手机静音时也能震。夜间 23:30–07:30 不触发由
 * {@link YktReminder} 的排程保证。</p>
 */
public class YktVibrate {

    private static final int STOP_REQUEST = 920904;
    /** 保存发起震动的那个 Vibrator 实例；部分系统只有同一个实例 cancel 才真正生效。 */
    private static Vibrator activeVibrator;
    /** 和前台服务保持一致的安全上限：5 分钟没人理就停，避免耗光电池。 */
    private static final long MAX_VIBRATE_MS = 5L * 60L * 1000L;

    static void start(Context c, String mode) {
        mode = YktReminder.normalizeMode(mode);
        if (!hasVibration(mode)) return;
        stop(c); // 同一时间只保留一条持续震动
        Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator()) return;
        long[] pattern = finitePattern(mode);
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                VibrationAttributes attrs = new VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_ALARM)
                        .build();
                v.vibrate(VibrationEffect.createWaveform(pattern, -1), attrs);
            } else if (Build.VERSION.SDK_INT >= 26) {
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                v.vibrate(VibrationEffect.createWaveform(pattern, -1), attrs);
            } else {
                v.vibrate(pattern, -1);
            }
            activeVibrator = v;
        } catch (Exception ignore) {
            return;
        }
        scheduleSafetyStop(c);
    }

    /**
     * 把「轻震 / 强震」循环展开成一条 5 分钟的有限波形，而不是 repeat=0 无限循环。
     * 这样即使 App 进程被系统杀掉、静态 Vibrator 实例丢了，震动也会在 5 分钟后自然结束，
     * 不会变成停不下来的马达。
     */
    private static long[] finitePattern(String mode) {
        long[] unit = YktReminder.MODE_STRONG.equals(mode)
                ? YktReminder.VIBRATE_STRONG : YktReminder.VIBRATE_LIGHT;
        long gap = unit.length > 2 ? unit[2] : 120;
        long cycle = gap;
        for (int i = 1; i < unit.length; i++) cycle += unit[i];
        if (cycle <= 0) cycle = 1;
        int cycles = (int) Math.max(1, MAX_VIBRATE_MS / cycle);
        long[] out = new long[1 + cycles * unit.length];
        out[0] = 0; // 立即开始
        int at = 1;
        for (int n = 0; n < cycles; n++) {
            for (int i = 1; i < unit.length; i++) out[at++] = unit[i];
            out[at++] = gap;
        }
        return out;
    }

    static void stop(Context c) {
        try {
            if (activeVibrator != null) {
                activeVibrator.cancel();
                activeVibrator = null;
            } else {
                Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
                if (v != null) v.cancel();
            }
        } catch (Exception ignore) {
        }
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) {
            PendingIntent pi = stopPi(c, PendingIntent.FLAG_NO_CREATE);
            if (pi != null) {
                am.cancel(pi);
                pi.cancel();
            }
        }
    }

    static boolean hasVibration(String mode) {
        mode = YktReminder.normalizeMode(mode);
        return YktReminder.MODE_VIBRATE.equals(mode)
                || YktReminder.MODE_SOUND_VIBRATE.equals(mode)
                || YktReminder.MODE_STRONG.equals(mode);
    }

    static boolean hasVibrator(Context c) {
        Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        return v != null && v.hasVibrator();
    }

    private static void scheduleSafetyStop(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        try {
            PendingIntent pi = stopPi(c, PendingIntent.FLAG_UPDATE_CURRENT);
            am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + MAX_VIBRATE_MS, pi);
        } catch (Exception ignore) {
        }
    }

    private static PendingIntent stopPi(Context c, int baseFlags) {
        Intent it = new Intent(c, YktReminderReceiver.class)
                .setAction(YktReminderReceiver.ACTION_STOP_ALERT);
        int flags = baseFlags;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, STOP_REQUEST, it, flags);
    }
}
