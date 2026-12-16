package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/**
 * 我的贡献值：总榜 / 月榜切换 + 明细 + 前十。
 * 总榜：加入天数×1 + 有效评价×1.5 + 添加老师/课程×1 + 奖励分。
 * 月榜：每周期新增贡献 + 每日登录（每月最多 15 分），每月 16 日清零。
 */
public class ContributionPage {

    public static View build(final Activity a, final MainActivity host) {
        final LinearLayout inner = Ui.column(a);
        final String[] board = {"total"};
        render(a, inner, board);
        ScrollView sv = new ScrollView(a);
        sv.addView(inner);
        return sv;
    }

    private static void render(final Activity a, final LinearLayout inner, final String[] board) {
        inner.removeAllViews();
        TextView tip = Ui.hint(a, "总榜：加入天数×1 + 有效评价×1.5 + 添加老师/课程×1 + 奖励分。\n月榜：每周期新增贡献 + 每日登录（每月最多 15 分），每月 16 日清零。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 10));
        inner.addView(tip);

        LinearLayout seg = Ui.segment(a, new String[]{"总榜", "月榜"}, "month".equals(board[0]) ? 1 : 0,
                new Ui.SegCb() {
                    @Override
                    public void pick(int i) {
                        String next = i == 1 ? "month" : "total";
                        if (next.equals(board[0])) return;
                        board[0] = next;
                        render(a, inner, board);
                    }
                });
        inner.addView(seg);

        LinearLayout myCard = Ui.card(a);
        myCard.addView(Ui.sectionTitle(a, "month".equals(board[0]) ? "我的本周期贡献" : "我的贡献值"));
        myCard.addView(Ui.skeleton(a, 60));
        inner.addView(myCard);

        LinearLayout rankCard = Ui.card(a);
        rankCard.addView(Ui.sectionTitle(a, "month".equals(board[0]) ? "月榜（本周期前 10）" : "总榜（前 10）"));
        rankCard.addView(Ui.skeleton(a, 56));
        rankCard.addView(Ui.skeleton(a, 56));
        rankCard.addView(Ui.skeleton(a, 56));
        inner.addView(rankCard);

        loadMine(a, myCard, board[0]);
        loadRank(a, rankCard, board[0]);
    }

    /** 我的明细：总榜或当前周期月榜。缓存秒显，网络回来覆盖；失败就地重试。 */
    private static void loadMine(final Activity a, final LinearLayout card, final String board) {
        final Runnable[] load = new Runnable[1];
        final boolean[] hasData = {false};
        load[0] = new Runnable() {
            @Override
            public void run() {
                Object cached = Account.cacheGet(a, "contrib_mine");
                if (cached != null) {
                    hasData[0] = true;
                    renderMine(a, card, cached, board);
                }
                Net.call("GET", "/api/contribution", null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object body) {
                        Account.cachePut(a, "contrib_mine", body);
                        hasData[0] = true;
                        renderMine(a, card, body, board);
                    }

                    @Override
                    public void fail(final String msg) {
                        if (hasData[0]) return;
                        card.post(new Runnable() {
                            @Override
                            public void run() {
                                card.removeAllViews();
                                card.addView(Ui.sectionTitle(a, "month".equals(board) ? "我的本周期贡献" : "我的贡献值"));
                                card.addView(Ui.failBox(a, msg, new Runnable() {
                                    @Override
                                    public void run() {
                                        card.removeAllViews();
                                        card.addView(Ui.sectionTitle(a, "month".equals(board) ? "我的本周期贡献" : "我的贡献值"));
                                        card.addView(Ui.hint(a, "正在加载…"));
                                        load[0].run();
                                    }
                                }));
                            }
                        });
                    }
                });
            }
        };
        load[0].run();
    }

    private static void renderMine(final Activity a, final LinearLayout card, Object body, final String board) {
        final Map<String, Object> m = Net.Json.obj(body);
        final Map<String, Object> c = Net.Json.obj(m.get("contribution"));
        final Map<String, Object> mo = Net.Json.obj(m.get("month"));
        if (c == null) return;
        final boolean month = "month".equals(board);
        final double score = Net.Json.num(month ? mo : c, "score", 0);
        card.post(new Runnable() {
            @Override
            public void run() {
                card.removeAllViews();
                card.addView(Ui.sectionTitle(a, month ? "我的本周期贡献" : "我的贡献值"));

                TextView big = Ui.tv(a, fmt(score), 30, Ui.BRAND, true);
                big.setTypeface(Typeface.DEFAULT_BOLD);
                big.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 2));
                card.addView(big);
                long rank = (long) Net.Json.num(month ? mo : c, "rank", 0);
                if (rank > 0) {
                    card.addView(Ui.tv(a, "第 " + rank + " 名", 14, Ui.BRAND, true));
                }

                if (month) {
                    long login = (long) Net.Json.num(mo, "login_days", 0);
                    long reviews = (long) Net.Json.num(mo, "reviews", 0);
                    long adds = (long) Net.Json.num(mo, "adds", 0);
                    double bonus = Net.Json.num(mo, "bonus", 0);
                    long votes = (long) Net.Json.num(mo, "votes", 0);
                    card.addView(row(a, "本周期登录 " + login + " 天", "+" + login));
                    card.addView(row(a, "本周期发评价 " + reviews + " 条", "+" + fmt(reviews * 1.5)));
                    card.addView(row(a, "本周期添加老师/课程 " + adds + " 个", "+" + adds));
                    card.addView(row(a, "本周期反馈/举报奖励", bonus > 0 ? "+" + fmt(bonus) : "+0"));
                    card.addView(row(a, "本周期投票 " + votes + " 票", "+" + votes));
                    TextView hint = Ui.hint(a, "登录每天 1 分，每月最多 15 分；只统计本周期新增贡献，不计加入天数；每投一票 +1。");
                    hint.setPadding(0, Ui.dp(a, 8), 0, 0);
                    card.addView(hint);
                } else {
                    final long days = (long) Net.Json.num(c, "days", 0);
                    final long reviews = (long) Net.Json.num(c, "reviews", 0);
                    final long adds = (long) Net.Json.num(c, "adds", 0);
                    final double bonus = Net.Json.num(c, "bonus", 0);
                    final long votes = (long) Net.Json.num(c, "votes", 0);
                    card.addView(row(a, "加入 " + days + " 天", "+" + days));
                    card.addView(row(a, "发评价 " + reviews + " 条", "+" + fmt(reviews * 1.5)));
                    card.addView(row(a, "添加老师/课程 " + adds + " 个", "+" + adds));
                    card.addView(row(a, "反馈/举报奖励", bonus > 0 ? "+" + fmt(bonus) : "+0"));
                    card.addView(row(a, "参与投票 " + votes + " 票", "+" + votes));
                    TextView hint = Ui.hint(a,
                            "加入每天 +1，发评价每条 +1.5，添加老师/课程每个 +1，每投一票 +1；反馈建议 +2 分、举报 +1.5 分（管理员在反馈箱里发放）。");
                    hint.setPadding(0, Ui.dp(a, 8), 0, 0);
                    card.addView(hint);
                }
            }
        });
    }

    /** 排行榜：全站前十；总榜 / 月榜各缓存一份。 */
    private static void loadRank(final Activity a, final LinearLayout card, final String board) {
        final Runnable[] load = new Runnable[1];
        final boolean[] hasData = {false};
        final String cacheKey = "contrib_rank_" + board;
        load[0] = new Runnable() {
            @Override
            public void run() {
                Object cached = Account.cacheGet(a, cacheKey);
                if (cached != null) {
                    hasData[0] = true;
                    renderRank(a, card, cached, board);
                }
                Net.call("GET", "/api/contribution/rank?board=" + board, null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object body) {
                        Account.cachePut(a, cacheKey, body);
                        hasData[0] = true;
                        renderRank(a, card, body, board);
                    }

                    @Override
                    public void fail(final String msg) {
                        if (hasData[0]) return;
                        card.post(new Runnable() {
                            @Override
                            public void run() {
                                card.removeAllViews();
                                card.addView(Ui.sectionTitle(a, "month".equals(board) ? "月榜（本周期前 10）" : "总榜（前 10）"));
                                card.addView(Ui.failBox(a, msg, new Runnable() {
                                    @Override
                                    public void run() {
                                        card.removeAllViews();
                                        card.addView(Ui.sectionTitle(a, "month".equals(board) ? "月榜（本周期前 10）" : "总榜（前 10）"));
                                        card.addView(Ui.hint(a, "正在加载…"));
                                        load[0].run();
                                    }
                                }));
                            }
                        });
                    }
                });
            }
        };
        load[0].run();
    }

    private static void renderRank(final Activity a, final LinearLayout card, Object body, final String board) {
        Map<String, Object> m = Net.Json.obj(body);
        final List<Object> list = Net.Json.arr(m, "list");
        final long me = (long) Net.Json.num(m, "me", 0);
        card.post(new Runnable() {
            @Override
            public void run() {
                card.removeAllViews();
                card.addView(Ui.sectionTitle(a, "month".equals(board) ? "月榜（本周期前 10）" : "总榜（前 10）"));
                if (list == null || list.isEmpty()) {
                    card.addView(Ui.hint(a, "month".equals(board) ? "本周期还没有人上榜。" : "还没有数据。"));
                    return;
                }
                for (int i = 0; i < list.size(); i++) {
                    Map<String, Object> r = Net.Json.obj(list.get(i));
                    card.addView(rankRow(a, i + 1, r, me, board));
                }
                TextView hint = Ui.hint(a, "month".equals(board)
                        ? "月榜每天更新，每月 16 日清零；本周期登录每天 1 分，每月最多 15 分；投票每票 +1。"
                        : "总榜每天更新一次，只展示前十；投票每票 +1。");
                hint.setPadding(0, Ui.dp(a, 8), 0, 0);
                card.addView(hint);
            }
        });
    }

    private static View rankRow(Activity a, int pos, Map<String, Object> r, long me, String board) {
        LinearLayout row = Ui.row(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));

        boolean isMe = (long) Net.Json.num(r, "id", 0) == me;
        String nick = Net.Json.str(r, "nickname", "同学");

        int badgeColor;
        if (pos == 1) badgeColor = 0xFFD69E2E;
        else if (pos == 2) badgeColor = 0xFFA0AEC0;
        else if (pos == 3) badgeColor = 0xFFC05621;
        else badgeColor = Ui.TEXT_HINT;
        TextView badge = Ui.tv(a, String.valueOf(pos), 13, 0xFFFFFFFF, true);
        badge.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(badgeColor);
        badge.setBackground(g);
        row.addView(badge, new LinearLayout.LayoutParams(Ui.dp(a, 26), Ui.dp(a, 26)));

        long ruid = (long) Net.Json.num(r, "id", 0);
        long rver = (long) Net.Json.num(r, "avatar_ver", 0);
        View av = Avatars.view(a, 28, ruid, rver, nick);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28));
        alp.leftMargin = Ui.dp(a, 9);
        row.addView(av, alp);

        LinearLayout col = Ui.column(a);
        LinearLayout nameRow = Ui.row(a);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView nm = Ui.tv(a, nick, 14, isMe ? Ui.BRAND : Ui.TEXT_MAIN, true);
        nameRow.addView(nm);
        View titleChip = TitlePage.chip(a, r);
        if (titleChip != null) {
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.leftMargin = Ui.dp(a, 6);
            nameRow.addView(titleChip, tlp);
        }
        col.addView(nameRow);
        double score = Net.Json.num(r, "score", 0);
        long reviews = (long) Net.Json.num(r, "reviews", 0);
        long adds = (long) Net.Json.num(r, "adds", 0);
        long votes = (long) Net.Json.num(r, "votes", 0);
        if ("month".equals(board)) {
            long login = (long) Net.Json.num(r, "login_days", 0);
            col.addView(Ui.tv(a, "登录 " + login + " 天 · 评价 " + reviews + " 条 · 添加 " + adds + " 个 · 投票 " + votes + " 票",
                    11, Ui.TEXT_HINT, false));
        } else {
            long days = (long) Net.Json.num(r, "days", 0);
            col.addView(Ui.tv(a, days + " 天 · " + reviews + " 条评价 · " + adds + " 个添加 · 投票 " + votes + " 票",
                    11, Ui.TEXT_HINT, false));
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(a, 12);
        row.addView(col, clp);

        TextView sc = Ui.tv(a, fmt(score), 16, isMe ? Ui.BRAND : Ui.TEXT_MAIN, true);
        row.addView(sc);

        if (isMe) {
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(Ui.dp(a, 12));
            bg.setColor(0x1A4E86 & 0x14FFFFFF);
            row.setBackground(bg);
            row.setPadding(Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10));
        }
        return row;
    }

    private static View row(Activity a, String label, String val) {
        LinearLayout row = Ui.row(a);
        row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
        TextView l = Ui.tv(a, label, 13.5f, Ui.TEXT_SUB, false);
        row.addView(l, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(Ui.tv(a, val, 13.5f, Ui.TEXT_MAIN, true));
        return row;
    }

    private static String fmt(double d) {
        if (d == Math.floor(d)) return String.valueOf((long) d);
        return String.valueOf(Math.round(d * 10) / 10.0);
    }
}
