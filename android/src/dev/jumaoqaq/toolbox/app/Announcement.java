package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.TextView;

import java.util.Map;

/**
 * 实时公告：读网站根目录的 announcement.json，不经过 D1，也不依赖 App 更新。
 * 公告的 id 变化才会再次弹出；用户点「知道了」或关闭后把 id 记到本地。
 */
public class Announcement {

    private static final String PREF = "dw_announcement";
    private static boolean checking = false;
    private static boolean showing = false;

    public static void check(final Activity a) {
        if (a == null || a.isFinishing() || checking || showing) return;
        if (Version.isUpdateDialogShowing()) return;
        checking = true;
        Net.getText(Version.HOME + "announcement.json?t=" + System.currentTimeMillis(),
                new Net.CbText() {
                    @Override
                    public void ok(final String txt) {
                        checking = false;
                        if (a.isFinishing()) return;
                        Map<String, Object> m;
                        try {
                            m = Net.Json.obj(Net.Json.parse(txt));
                        } catch (Exception e) {
                            return;
                        }
                        if (!Net.Json.bool(m, "enabled", false)) return;
                        final String id = Net.Json.str(m, "id", "");
                        String title = Net.Json.str(m, "title", "公告");
                        final String body = Net.Json.str(m, "body", "");
                        if (id.length() == 0 || body.trim().length() == 0) return;
                        final SharedPreferences sp = a.getSharedPreferences(PREF, 0);
                        if (id.equals(sp.getString("last_id", ""))) return;
                        if (Version.isUpdateDialogShowing()) return;

                        showing = true;
                        TextView content = Ui.tv(a, body, 13.5f, Ui.TEXT_SUB, false);
                        content.setLineSpacing(Ui.dp(a, 4), 1f);
                        final Dialog d = Ui.fancyDialog(a, title, content,
                                new String[]{"知道了"}, new int[]{0},
                                new View.OnClickListener[]{null});
                        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
                            @Override
                            public void onDismiss(DialogInterface dialog) {
                                showing = false;
                                sp.edit().putString("last_id", id).apply();
                            }
                        });
                    }

                    @Override
                    public void fail(String msg) {
                        checking = false;
                    }
                });
    }
}
