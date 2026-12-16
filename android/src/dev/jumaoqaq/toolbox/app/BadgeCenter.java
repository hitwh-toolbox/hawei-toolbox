package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 「我的」红点数据源：消息未读 + 管理员待处理反馈/举报。
 *
 * <p>只调一个轻量接口 /api/badge?since=last_seen，不拉完整消息列表。结果在内存里
 * 缓存，切换 tab / 进「我的」时先秒显，再后台刷新；MainActivity 前台每 15 秒刷新一次，
 * 监听者（底栏、我的菜单）同时收到更新。</p>
 */
public final class BadgeCenter {

    public interface Listener {
        void onBadge(int msgUnread, int adminPending);
    }

    private static int msgUnread = -1;
    private static int adminPending = -1;
    private static boolean fetching = false;
    private static int generation = 0;
    private static final List<Listener> listeners = new ArrayList<Listener>();

    private BadgeCenter() {
    }

    public static int msgUnread() {
        return msgUnread < 0 ? 0 : msgUnread;
    }

    public static int adminPending() {
        return adminPending < 0 ? 0 : adminPending;
    }

    /** 是否已有至少一次成功结果，可供页面秒显。 */
    public static boolean ready() {
        return msgUnread >= 0 && adminPending >= 0;
    }

    public static void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) listeners.add(l);
    }

    public static void removeListener(Listener l) {
        if (l != null) listeners.remove(l);
    }

    /** 换账号时清缓存并作废在途请求；监听者仍保留（页面稍后自己重建）。 */
    public static void reset() {
        generation++;
        msgUnread = -1;
        adminPending = -1;
        fetching = false;
    }

    public static void refresh(Context c) {
        if (!Account.loggedIn(c)) {
            msgUnread = 0;
            adminPending = 0;
            return;
        }
        if (fetching) return;
        fetching = true;
        final int gen = ++generation;
        final Context app = c.getApplicationContext();
        final long uid = Account.uid(app);
        final SharedPreferences sp = app.getSharedPreferences("notif", 0);
        final long seen = sp.getLong("last_seen", 0);

        Net.call("GET", "/api/badge?since=" + seen, null, Account.token(app), new Net.Cb() {
            @Override
            public void ok(Object j) {
                if (gen != generation) return;
                fetching = false;
                if (uid == 0 || uid != Account.uid(app)) return;
                // 请求期间刚看完消息（last_seen 变了），旧 since 的结果不能用，马上按新进度重拉
                if (sp.getLong("last_seen", 0) != seen) {
                    refresh(app);
                    return;
                }
                Map<String, Object> m = Net.Json.obj(j);
                Map<String, Object> n = Net.Json.obj(m.get("notif"));
                int reply = (int) Net.Json.num(n, "reply", 0);
                int like = (int) Net.Json.num(n, "like", 0);
                int ticket = (int) Net.Json.num(n, "ticket", 0);
                int dm = (int) Net.Json.num(n, "dm", 0);
                int title = (int) Net.Json.num(n, "title", 0);
                boolean muteReply = sp.getBoolean("mute_reply", false);
                boolean muteLike = sp.getBoolean("mute_like", false);
                msgUnread = dm + ticket + title + (muteReply ? 0 : reply) + (muteLike ? 0 : like);
                adminPending = Account.isStaff(app)
                        ? (int) (Net.Json.num(m, "feedback", 0) + Net.Json.num(m, "reports", 0))
                        : 0;
                notifyListeners();
            }

            @Override
            public void fail(String msg) {
                if (gen != generation) return;
                fetching = false;
            }
        });
    }

    private static void notifyListeners() {
        List<Listener> copy = new ArrayList<Listener>(listeners);
        for (int i = 0; i < copy.size(); i++) {
            Listener l = copy.get(i);
            if (l != null) l.onBadge(msgUnread(), adminPending());
        }
    }
}
