package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Map;

/**
 * 管理员在「我的 → 发公告」发布全局公告。
 * 公告由后端保存，网站动态 announcement.json 和 2.13.0+ App 在一分钟内读到。
 */
public class AnnouncementAdminPage {

    public static MainActivity.Page page(final Activity a, final MainActivity host) {
        final LinearLayout inner = Ui.column(a);
        final LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "发公告"));
        TextView tip = Ui.hint(a, "发布会覆盖当前公告；所有 2.13.0 及以上 App 和网页会在 60 秒内弹窗。"
                + "关闭后 App 和网页都不再显示这条公告。");
        tip.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 8));
        card.addView(tip);

        final TextView status = Ui.tv(a, "正在读取当前公告…", 12f, Ui.TEXT_HINT, false);
        status.setPadding(0, 0, 0, Ui.dp(a, 8));
        card.addView(status);

        card.addView(Ui.tv(a, "标题", 12.5f, Ui.TEXT_SUB, true));
        final EditText title = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        title.setHint("比如：关于今天部分功能暂时不可用的说明");
        card.addView(title, gap(a));

        card.addView(Ui.tv(a, "正文（支持换行）", 12.5f, Ui.TEXT_SUB, true));
        final EditText body = Ui.input(a, "", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        body.setHint("写给学生看的公告内容");
        body.setMinLines(6);
        body.setSingleLine(false);
        body.setGravity(Gravity.TOP);
        card.addView(body, gap(a));

        final boolean[] busy = {false};
        final TextView publish = Ui.button(a, "发布公告", Ui.BRAND);
        card.addView(publish, gap(a));
        final TextView disable = Ui.buttonSoft(a, "关闭当前公告");
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(a, 8);
        card.addView(disable, dlp);
        inner.addView(card);

        final Runnable[] load = new Runnable[1];
        load[0] = new Runnable() {
            @Override
            public void run() {
                Net.call("GET", "/api/announcement", null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        Map<String, Object> m = Net.Json.obj(json);
                        boolean managed = Net.Json.bool(m, "managed", false);
                        boolean enabled = Net.Json.bool(m, "enabled", false);
                        if (!managed) {
                            status.setText("当前没有通过 App 发布的公告；网站静态公告仍作为兜底。");
                            title.setText("");
                            body.setText("");
                            return;
                        }
                        title.setText(Net.Json.str(m, "title", ""));
                        body.setText(Net.Json.str(m, "body", ""));
                        status.setText(enabled ? "当前公告已开启，修改后重新发布会覆盖它。"
                                : "当前公告已关闭。");
                    }

                    @Override
                    public void fail(String msg) {
                        status.setText("读取当前公告失败：" + msg);
                    }
                });
            }
        };
        load[0].run();

        publish.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (busy[0]) return;
                final String ti = title.getText().toString().trim();
                final String text = body.getText().toString().trim();
                if (ti.length() < 2 || ti.length() > 80) {
                    Ui.toast(a, "标题写 2–80 个字");
                    return;
                }
                if (text.length() < 1 || text.length() > 3000) {
                    Ui.toast(a, "正文写 1–3000 个字");
                    return;
                }
                busy[0] = true;
                publish.setEnabled(false);
                publish.setText("发布中...");
                try {
                    org.json.JSONObject req = new org.json.JSONObject();
                    req.put("action", "send");
                    req.put("title", ti);
                    req.put("body", text);
                    Net.call("POST", "/api/staff/announcement", req.toString(), Account.token(a),
                            new Net.Cb() {
                                @Override
                                public void ok(Object json) {
                                    busy[0] = false;
                                    publish.setEnabled(true);
                                    publish.setText("发布公告");
                                    Ui.toast(a, "已发布，其他用户约 1 分钟内收到");
                                    load[0].run();
                                }

                                @Override
                                public void fail(String msg) {
                                    busy[0] = false;
                                    publish.setEnabled(true);
                                    publish.setText("发布公告");
                                    Ui.toast(a, msg);
                                }
                            });
                } catch (Exception e) {
                    busy[0] = false;
                    publish.setEnabled(true);
                    publish.setText("发布公告");
                    Ui.toast(a, "公告内容没读出来，请重试");
                }
            }
        });

        disable.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (busy[0]) return;
                Ui.confirm(a, "关闭当前公告？", "关闭后 App 和网页都不再显示当前公告。",
                        "关闭", new Runnable() {
                            @Override
                            public void run() {
                                busy[0] = true;
                                disable.setEnabled(false);
                                disable.setText("关闭中...");
                                try {
                                    org.json.JSONObject req = new org.json.JSONObject();
                                    req.put("action", "disable");
                                    Net.call("POST", "/api/staff/announcement", req.toString(),
                                            Account.token(a), new Net.Cb() {
                                                @Override
                                                public void ok(Object json) {
                                                    busy[0] = false;
                                                    disable.setEnabled(true);
                                                    disable.setText("关闭当前公告");
                                                    Ui.toast(a, "公告已关闭");
                                                    load[0].run();
                                                }

                                                @Override
                                                public void fail(String msg) {
                                                    busy[0] = false;
                                                    disable.setEnabled(true);
                                                    disable.setText("关闭当前公告");
                                                    Ui.toast(a, msg);
                                                }
                                            });
                                } catch (Exception e) {
                                    busy[0] = false;
                                    disable.setEnabled(true);
                                    disable.setText("关闭当前公告");
                                    Ui.toast(a, "操作失败，请重试");
                                }
                            }
                        });
            }
        });

        return new MainActivity.Page(Ui.scroll(a, inner), "发公告", true);
    }

    private static LinearLayout.LayoutParams gap(Activity a) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 6);
        return lp;
    }
}
