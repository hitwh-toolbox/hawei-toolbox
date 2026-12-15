package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/**
 * 持续震动通知上的「停止震动」动作：透明 Activity，创建后立刻取消震动和通知再退出。
 *
 * <p>为什么不用广播：部分系统会把发给后台接收器的停止广播延后（实测 realme 会把
 * manifest receiver 的广播 deferred 一两分钟），期间震动一直不停。Activity 由用户
 * 点通知触发，属于前台交互，系统不会延后，能立刻执行取消。</p>
 */
public class YktStopActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        YktVibrate.stop(this);
        YktAlertService.stop(this);
        int code = getIntent().getIntExtra("code", 0);
        if (code == 0 && getIntent().getData() != null) {
            try {
                code = Integer.parseInt(getIntent().getData().getLastPathSegment());
            } catch (Exception ignore) {
            }
        }
        if (code != 0) {
            try {
                NotificationManager nm = (NotificationManager)
                        getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel(code);
            } catch (Exception ignore) {
            }
        }
        // 稍等一下再退出：个别系统上 cancel 是异步的，Activity 立刻结束会来不及
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                finish();
            }
        }, 600L);
    }
}
