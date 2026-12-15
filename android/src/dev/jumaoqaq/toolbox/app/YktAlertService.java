package dev.jumaoqaq.toolbox.app;

import android.app.NotificationManager;
import android.content.Context;

/**
 * 旧版前台服务通知的清理入口。
 *
 * <p>2.6.9 早期版本用前台服务循环震动，但部分系统（实测 realme / Android 15）会拒绝
 * 广播接收器后台启动 FGS，服务刚创建就被杀。现在持续震动由 {@link YktVibrate}
 * 直接在接收器里完成，这个类只保留取消旧通知（id 920901）的方法。</p>
 */
public final class YktAlertService {

    private static final int NOTIF_ID = 920901;

    private YktAlertService() {
    }

    /** App 回到前台 / 用户点「停止震动」时调用，清掉旧版可能留下的持续通知。 */
    static void stop(Context c) {
        try {
            NotificationManager nm = (NotificationManager)
                    c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Exception ignore) {
        }
    }
}
