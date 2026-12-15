package dev.jumaoqaq.toolbox.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 用户解锁手机，视为已经看到提醒：停掉持续震动。 */
public class YktUnlockReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent it) {
        if (Intent.ACTION_USER_PRESENT.equals(it.getAction())) {
            YktVibrate.stop(c);
            YktAlertService.stop(c);
        }
    }
}
