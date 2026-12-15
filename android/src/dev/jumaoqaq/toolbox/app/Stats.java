package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/**
 * 数据看板（只给管理员）：每天多少人用 App。
 *
 * <p>数据来源：App 每次冷启动静默调一次 {@code POST /api/stats/ping}（登录才发），
 * 后端按「用户 × 天 × 平台」记一行。看板只拉 {@code GET /api/stats/overview}，
 * 拿到的就是聚合结果，页面上不做任何计算。</p>
 *
 * <p>日期是中国时区（后端 localDay 按 UTC+8 算），这里不重复换算。</p>
 */
public class Stats {

    /**
     * 启动上报：登录了就静默 ping 一次，失败不提示（统计不能打扰用户）。
     * 每次进程冷启动只发一次—— onResume 每次回前台都会调，用标记拦掉重复。
     */
    private static boolean pinged = false;

    public static void ping(final Activity a) {
        if (pinged) return;
        // token 未登录时是空串，不是 null
        if (Account.token(a).length() == 0) return;
        pinged = true;
        android.util.Log.i("Stats", "ping -> send");
        Net.call("POST", "/api/stats/ping", "{\"platform\":\"app\"}",
                Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        android.util.Log.i("Stats", "ping ok");
                    }

                    @Override
                    public void fail(String msg) {
                        // 没网就下次再说；pinged 已置位，本次会话不再重试
                        android.util.Log.w("Stats", "ping fail: " + msg);
                    }
                });
    }

    public static View build(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);

        LinearLayout head = Ui.card(a);
        head.addView(Ui.tag(a, Account.isAdmin(a) ? "管理员" : "运营管理员",
                Ui.soft(0xFF8A5A00), 0xFF8A5A00));
        TextView t = Ui.tv(a, "数据看板", 19f, Ui.TEXT_MAIN, true);
        t.setPadding(0, Ui.dp(a, 8), 0, 0);
        head.addView(t);
        TextView sub = Ui.tv(a, "每天有多少人打开哈威工具箱。数据从 App 启动上报来，"
                + "没登录的人不计入。", 12.5f, Ui.TEXT_HINT, false);
        sub.setPadding(0, Ui.dp(a, 4), 0, 0);
        head.addView(sub);
        inner.addView(head);
        inner.addView(Ui.space(a, 12));

        final LinearLayout body = Ui.column(a);
        body.addView(Ui.skeleton(a, 90));
        body.addView(Ui.space(a, 10));
        body.addView(Ui.skeleton(a, 74));
        body.addView(Ui.skeleton(a, 74));
        inner.addView(body);

        load(a, body);
        return Ui.scrollTight(a, inner);
    }

    private static void load(final Activity a, final LinearLayout body) {
        final Runnable[] again = new Runnable[1];
        again[0] = new Runnable() {
            @Override
            public void run() {
        Net.call("GET", "/api/stats/overview", null, Account.token(a), new Net.Cb() {            @Override
            public void ok(Object json) {
                        android.util.Log.i("Stats", "ping ok");
                if (!body.isAttachedToWindow()) return;
                Map<String, Object> m = Net.Json.obj(json);
                Map<String, Object> today = Net.Json.obj(m.get("today"));
                Map<String, Object> users = Net.Json.obj(m.get("users"));
                body.removeAllViews();

                // ---- 今日活跃：三个大数字 ----
                LinearLayout c1 = Ui.card(a);
                c1.addView(Ui.sectionTitle(a, "今日活跃"));
                LinearLayout row = Ui.row(a);
                row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 4));
                row.addView(bigCell(a, Net.Json.num(today, "app", 0), "App"));
                row.addView(bigCell(a, Net.Json.num(today, "web", 0), "网页"));
                row.addView(bigCell(a, Net.Json.num(today, "all", 0), "合计"));
                c1.addView(row);
                body.addView(c1);
                body.addView(Ui.space(a, 10));

                // ---- 用户总量 ----
                LinearLayout c2 = Ui.card(a);
                c2.addView(Ui.sectionTitle(a, "用户"));
                c2.addView(statRow(a, "注册总数", Net.Json.num(users, "total", 0)));
                c2.addView(statRow(a, "已激活", Net.Json.num(users, "active", 0)));
                c2.addView(statRow(a, "近 30 天打开过", Net.Json.num(m, "active30", 0)));
                body.addView(c2);
                body.addView(Ui.space(a, 10));

                // ---- 近 30 天每日活跃：倒序（最新在上），横条按占比 ----
                LinearLayout c3 = Ui.card(a);
                c3.addView(Ui.sectionTitle(a, "每日活跃（近 30 天）"));
                List<Object> days = Net.Json.arr(m, "days");
                if (days.isEmpty()) {
                    TextView e = Ui.tv(a, "还没有上报数据。App 从这版起每次启动会记一笔，"
                            + "明天再来看就有今天的人数了。", 12.5f, Ui.TEXT_HINT, false);
                    e.setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 8));
                    c3.addView(e);
                } else {
                    double max = 1;
                    for (int i = 0; i < days.size(); i++) {
                        max = Math.max(max, Net.Json.num(
                                Net.Json.obj(days.get(i)), "dau", 0));
                    }
                    for (int i = days.size() - 1; i >= 0; i--) {
                        Map<String, Object> d = Net.Json.obj(days.get(i));
                        c3.addView(dayRow(a, Net.Json.str(d, "day", ""),
                                Net.Json.num(d, "dau", 0), max));
                    }
                }
                body.addView(c3);
            }

            @Override
            public void fail(final String msg) {
                if (!body.isAttachedToWindow()) return;
                body.removeAllViews();
                body.addView(Ui.failBox(a, msg, new Runnable() {
                    @Override
                    public void run() {
                        Ui.showLoading(body, a);
                        again[0].run();
                    }
                }));
            }
        });
            }
        };
        again[0].run();
    }

    /** 大数字格：数字加粗 + 下方小标签。 */
    private static View bigCell(Activity a, double v, String label) {
        LinearLayout col = Ui.column(a);
        col.setGravity(Gravity.CENTER);
        TextView n = Ui.tv(a, trim(v), 26f, Ui.BRAND, true);
        n.setGravity(Gravity.CENTER);
        col.addView(n);
        TextView l = Ui.tv(a, label, 12f, Ui.TEXT_HINT, false);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, Ui.dp(a, 2), 0, 0);
        col.addView(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        col.setLayoutParams(lp);
        return col;
    }

    private static View statRow(Activity a, String label, double v) {
        return Ui.resultRow(a, label, trim(v));
    }

    /** 一天的活跃：日期 + 占比横条 + 数字。条是普通 View 按权重拉伸。 */
    private static View dayRow(Activity a, String day, double dau, double max) {
        LinearLayout row = Ui.row(a);
        row.setPadding(0, Ui.dp(a, 5), 0, Ui.dp(a, 5));

        TextView d = Ui.tv(a, day.substring(5), 12f, Ui.TEXT_SUB, false);
        d.setWidth(Ui.dp(a, 42));
        row.addView(d);

        LinearLayout track = new LinearLayout(a);
        track.setBackgroundColor(0xFFF0F2F5);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0,
                Ui.dp(a, 14), 1f);
        LinearLayout fill = new LinearLayout(a);
        fill.setBackgroundColor(Ui.BRAND);
        fill.setLayoutParams(new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, (float) Math.max(0.04, dau / max)));
        track.addView(fill);
        row.addView(track);

        TextView n = Ui.tv(a, trim(dau), 12.5f, Ui.TEXT_MAIN, true);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(
                Ui.dp(a, 36), ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.leftMargin = Ui.dp(a, 8);
        n.setLayoutParams(nl);
        row.addView(n);
        return row;
    }

    private static String trim(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.001) return String.valueOf((long) v);
        return String.valueOf(v);
    }
}
