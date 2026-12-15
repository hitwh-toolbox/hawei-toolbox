package dev.jumaoqaq.toolbox.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机 / App 更新后把截止提醒重新挂回去。
 *
 * <p>AlarmManager 里的闹钟只活到下一次重启：手机一关一开就全没了，用户从此收不到任何
 * 截止提醒，直到他再打开一次作业页。所以排闹钟时把整批存档（{@code YktReminder.KEY_ALARMS}），
 * 开机广播里照存档重挂一遍——用户不用打开 App，提醒照样准点响。</p>
 *
 * <p>只干重挂这一件事，不联网、不拉数据；进程被杀也一样（静态广播会拉起本进程）。</p>
 */
public class YktBootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent it) {
        if (c == null || it == null) return;
        String a = it.getAction();
        if (a == null) return;
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(a)) {
            return;
        }
        try {
            YktReminder.restore(c);
        } catch (Exception ignore) {
        }
    }
}
