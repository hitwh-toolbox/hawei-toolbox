package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 消息中心：别人回复/点赞「我的评价」的汇总（老师评价 + 课程评价）。
 *
 * <p>数据来自 GET /api/notifications（后端把回复和点赞 UNION 后按时间倒序给 100 条）。
 * 已读进度存本地 SharedPreferences：进一次本页就把最新一条的时间记下来，
 * 「我的」页红点数 = 比它新的条数。服务端不记已读，换设备重新数一遍也无妨。
 *
 * <p>提醒开关（回复提醒 / 点赞提醒）也存本地：关掉后该类消息不显示、不计未读。
 * 只是本地隐藏，服务端照常记录——重新打开开关后历史消息会回来。
 */
public class MsgPage {

    // ================= 未读数（「我的」页红点用） =================

    /** 「我的」页取未读数：拉一次消息列表，数比 last_seen 新且没被静音的。失败静默。 */
    public static void unreadCount(final Activity a, final UnreadCb cb) {
        if (!Account.loggedIn(a)) {
            cb.ok(0);
            return;
        }
        Net.call("GET", "/api/notifications", null, Account.token(a), new Net.Cb() {
            @Override
            public void ok(Object j) {
                SharedPreferences sp = a.getSharedPreferences("notif", 0);
                long seen = sp.getLong("last_seen", 0);
                List<Object> items = Net.Json.arr(Net.Json.obj(j), "items");
                int n = 0;
                for (int i = 0; i < items.size(); i++) {
                    java.util.Map<String, Object> it = Net.Json.obj(items.get(i));
                    long at = (long) Net.Json.num(it, "created_at", 0);
                    String src = Net.Json.str(it, "src", "t");
                    boolean ownDm = "dm".equals(src) && Net.Json.num(it, "from_admin", 0) == 0;
                    if (at > seen && !ownDm && !muted(sp, src)) n++;
                }
                cb.ok(n);
            }

            @Override
            public void fail(String m) {
                cb.ok(0);
            }
        });
    }

    public interface UnreadCb {
        void ok(int n);
    }

    static boolean muted(SharedPreferences sp, String src) {
        if ("tk".equals(src) || "dm".equals(src) || "ti".equals(src)) return false;
        boolean like = src != null && src.startsWith("l");
        return sp.getBoolean(like ? "mute_like" : "mute_reply", false);
    }

    // ================= 页面 =================

    public static View build(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        final SharedPreferences sp = a.getSharedPreferences("notif", 0);

        // ---- 消息列表（先声明，开关要触发它重算） ----
        final LinearLayout list = Ui.column(a);
        final LinearLayout tipCard = Ui.card(a);
        final TextView tip = Ui.hint(a, "正在加载…");
        tipCard.addView(tip);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(a, 12);
        inner.addView(tipCard, tlp);
        inner.addView(list);

        final List<Object> items = new ArrayList<Object>();
        final Runnable rebuild = new Runnable() {
            @Override
            public void run() {
                list.removeAllViews();
                int shown = 0;
                for (int i = 0; i < items.size(); i++) {
                    java.util.Map<String, Object> it = Net.Json.obj(items.get(i));
                    if (muted(sp, Net.Json.str(it, "src", "t"))) continue;
                    list.addView(row(a, host, it));
                    shown++;
                }
                if (shown == 0) {
                    boolean bothMuted = sp.getBoolean("mute_reply", false)
                            && sp.getBoolean("mute_like", false);
                    TextView empty = Ui.hint(a, items.isEmpty()
                            ? "还没有消息。\n收到兑换券、称号、别人回复或点赞你的评价，都会提醒在这里。"
                            : (bothMuted
                                    ? "提醒已全部关闭，重新打开后历史消息会回来。"
                                    : "有提醒被关闭，打开对应提醒后历史消息会回来。"));
                    empty.setPadding(0, Ui.dp(a, 8), 0, 0);
                    list.addView(empty);
                }
            }
        };

        // ---- 上次的消息先画出来（秒开），网络回来再替换 ----
        Object cachedN = Account.cacheGet(a, "notifs");
        if (cachedN != null) {
            List<Object> got0 = Net.Json.arr(Net.Json.obj(cachedN), "items");
            if (!got0.isEmpty()) {
                for (int i = 0; i < got0.size(); i++) items.add(Net.Json.obj(got0.get(i)));
                inner.removeView(tipCard);
                rebuild.run();
            }
        }

        // ---- 提醒设置（放在标题下，进页第一眼能看到在哪关） ----
        LinearLayout setCard = Ui.card(a);
        setCard.addView(Ui.cardHead(a, "提醒设置", ""));
        setCard.addView(toggleRow(a, sp, "mute_reply", "回复提醒", "有人回复你的评价时提醒", rebuild));
        setCard.addView(toggleRow(a, sp, "mute_like", "点赞提醒", "有人觉得你的评价有用时提醒", rebuild));
        inner.addView(setCard);

        // 加载：抽成 Runnable，失败时就地重试，不用退出页面再进
        final Runnable[] load = new Runnable[1];
        load[0] = new Runnable() {
            @Override
            public void run() {
                tipCard.removeAllViews();
                tipCard.addView(tip);
                if (tipCard.getParent() == null) inner.addView(tipCard, 0);
                tipCard.setVisibility(View.VISIBLE);
                tip.setText("正在加载…");
                Net.call("GET", "/api/notifications", null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object j) {
                        if (!list.isAttachedToWindow()) return;
                        Account.cachePut(a, "notifs", j);
                        List<Object> got = Net.Json.arr(Net.Json.obj(j), "items");
                        if (got.isEmpty()) {
                            items.clear();
                            rebuild.run();
                            tip.setText("还没有人回复或点赞过你的评价。\n有了会提醒在这里。");
                            tipCard.setVisibility(View.GONE);
                            return;
                        }
                        inner.removeView(tipCard);
                        items.clear();
                        long newest = 0;
                        for (int i = 0; i < got.size(); i++) {
                            java.util.Map<String, Object> it = Net.Json.obj(got.get(i));
                            long at = (long) Net.Json.num(it, "created_at", 0);
                            if (at > newest) newest = at;
                            items.add(it);
                        }
                        sp.edit().putLong("last_seen", newest).apply();
                        rebuild.run();
                    }

                    @Override
                    public void fail(final String m) {
                        if (!list.isAttachedToWindow()) return;
                        tipCard.removeAllViews();
                        tipCard.addView(Ui.failBox(a, m, new Runnable() {
                            @Override
                            public void run() {
                                load[0].run();
                            }
                        }));
                        // 缓存已经渲染过时 tipCard 被移出去了，这里再放回顶部
                        if (tipCard.getParent() == null) inner.addView(tipCard, 0);
                    }
                });
            }
        };
        inner.post(load[0]);

        return Ui.scroll(a, inner);
    }

    /** 带「清空」顶栏按钮的消息页。 */
    public static MainActivity.Page buildPage(final Activity a, final MainActivity host) {
        final MainActivity.Page page = new MainActivity.Page(build(a, host), "消息", true);
        page.rightLabel = "清空";
        page.right = new Runnable() {
            @Override
            public void run() {
                Ui.confirm(a, "清空全部消息", "只清空你这边的消息列表，管理员那边仍保留会话记录。",
                        "清空", new Runnable() {
                            @Override
                            public void run() {
                                Net.call("DELETE", "/api/notifications", null, Account.token(a),
                                        new Net.Cb() {
                                            @Override
                                            public void ok(Object j) {
                                                a.getSharedPreferences("notif", 0).edit()
                                                        .putLong("last_seen", System.currentTimeMillis()).apply();
                                                Account.sp(a).edit().remove("cache_notifs").apply();
                                                BadgeCenter.refresh(a);
                                                Ui.toast(a, "消息已清空");
                                                host.replace(buildPage(a, host));
                                            }

                                            @Override
                                            public void fail(String m) {
                                                Ui.toast(a, m);
                                            }
                                        });
                            }
                        });
            }
        };
        return page;
    }

    /** 提醒开关行：左边标题+说明，右边「开 / 关」，点一下切换并即时重算列表。 */
    private static View toggleRow(final Activity a, final SharedPreferences sp,
                                  final String key, final String label, final String desc,
                                  final Runnable onChanged) {
        LinearLayout r = Ui.row(a);
        r.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
        r.setClickable(true);

        LinearLayout col = Ui.column(a);
        col.addView(Ui.tv(a, label, 13.5f, Ui.TEXT_MAIN, true));
        TextView d = Ui.tv(a, desc, 11.5f, Ui.TEXT_HINT, false);
        d.setPadding(0, Ui.dp(a, 2), 0, 0);
        col.addView(d);
        r.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final android.widget.Switch sw = new android.widget.Switch(a);
        sw.setChecked(!sp.getBoolean(key, false));
        sw.setClickable(false);
        sw.setFocusable(false);
        sw.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.addView(sw, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        r.setContentDescription(label + (sw.isChecked() ? "，已开启" : "，已关闭"));

        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean now = !sp.getBoolean(key, false);
                sp.edit().putBoolean(key, now).apply();
                sw.setChecked(!now);
                r.setContentDescription(label + (now ? "，已关闭" : "，已开启"));
                Ui.toast(a, now ? label + "已关闭" : label + "已打开");
                onChanged.run();
            }
        });
        return r;
    }

    // ================= 单条消息 =================

    private static LinearLayout row(final Activity a, final MainActivity host,
                                    java.util.Map<String, Object> it) {
        String nick = Net.Json.str(it, "nickname", "匿名");
        long seq = (long) Net.Json.num(it, "seq", 0);
        String body = Net.Json.str(it, "body", "");
        String reviewBody = Net.Json.str(it, "review_body", "");
        String place = Net.Json.str(it, "place", "");
        long at = (long) Net.Json.num(it, "created_at", 0);
        String src = Net.Json.str(it, "src", "t");
        boolean ticket = src.equals("tk");
        int amount = (int) Net.Json.num(it, "amount", 0);
        boolean like = src.startsWith("l");
        boolean course = src.equals("c") || src.equals("lc");
        boolean fbReply = src.equals("fr");
        // 2.6.3：举报也有回复了，只做管理员→举报人单向，所以不给「继续回复」
        boolean rpReply = src.equals("rr");
        boolean dm = src.equals("dm");
        boolean dmAdmin = dm && Net.Json.num(it, "from_admin", 0) == 1;
        boolean titleNotice = src.equals("ti");

        LinearLayout card = Ui.card(a);

        LinearLayout head = Ui.row(a);
        View av = avatarDot(a, ticket ? "兑" : (dm ? (dmAdmin ? "管" : "我") : (titleNotice ? "称" : nick)));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                Ui.dp(a, 30), Ui.dp(a, 30));
        alp.rightMargin = Ui.dp(a, 10);
        head.addView(av, alp);
        LinearLayout hc = Ui.column(a);
        hc.addView(Ui.tv(a, ticket ? "收到 " + amount + " 张兑换券"
                        : dm ? (dmAdmin ? "管理员给你发来消息" : "你回复了管理员")
                        : titleNotice ? "称号提醒"
                        : fbReply ? "管理员回复了你的反馈"
                        : rpReply ? "管理员回复了你的举报"
                        : nick + (seq > 0 ? "  #" + seq : "")
                        + (like ? " 觉得我的" : " 回复了我的")
                        + (course ? "课程" : "") + "评价"
                        + (like ? "有用" : ""),
                13, Ui.TEXT_MAIN, true));
        TextView t = Ui.tv(a, EvalPage.ago(at) + (place.length() > 0 ? " · " + place : ""),
                11.5f, Ui.TEXT_HINT, false);
        t.setPadding(0, Ui.dp(a, 2), 0, 0);
        hc.addView(t);
        head.addView(hc, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);

        if (body.length() > 0) {
            TextView b = Ui.tv(a, body, 13.5f, Ui.TEXT_SUB, false);
            b.setLineSpacing(Ui.dp(a, 3), 1f);
            b.setPadding(0, Ui.dp(a, 8), 0, 0);
            b.setTextIsSelectable(true);
            card.addView(b);
        }

        if (reviewBody.length() > 0) {
            String quote = reviewBody.length() > 60 ? reviewBody.substring(0, 60) + "…" : reviewBody;
            TextView q = Ui.tv(a, (fbReply ? "你的反馈：" : rpReply ? "举报理由：" : "我的评价：") + quote, 11.5f, Ui.TEXT_HINT, false);
            q.setLineSpacing(Ui.dp(a, 2), 1f);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(0xFFF7FAFC);
            g.setCornerRadius(Ui.dp(a, 8));
            q.setBackground(g);
            q.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8));
            LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            qlp.topMargin = Ui.dp(a, 8);
            q.setLayoutParams(qlp);
            card.addView(q);
        }

        if (ticket || titleNotice) {
            TextView go = Ui.tv(a, "去我的称号查看 ›", 12.5f, Ui.BRAND, true);
            go.setPadding(0, Ui.dp(a, 10), 0, 0);
            go.setClickable(true);
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(TitlePage.build(a, host), "我的称号", true));
                }
            });
            card.addView(go);
        }

        // 2.5.0：点这里直达那条评价——原来消息只能看个大概，回不到原帖
        final long tId = (long) Net.Json.num(it, "teacher_id", 0);
        final long cId = (long) Net.Json.num(it, "course_id", 0);
        final long rvId = (long) Net.Json.num(it, "review_id", 0);
        if (!fbReply && !rpReply && rvId > 0 && (tId > 0 || cId > 0)) {
            TextView go = Ui.tv(a, "去看这条评价 ›", 12.5f, Ui.BRAND, true);
            go.setPadding(0, Ui.dp(a, 10), 0, 0);
            go.setClickable(true);
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    EvalPage.FOCUS_REV = rvId;
                    String title = place.length() > 0 ? place : "评价";
                    host.push(new MainActivity.Page(
                            cId > 0 ? EvalPage.course(a, host, cId, title, null)
                                    : EvalPage.teacher(a, host, tId, title, null),
                            title, true));
                }
            });
            card.addView(go);
        }

        // 2.5.8：管理员把那条反馈整理掉了（fb_closed=1）就不再显示「继续回复」，
        // 消息本身留着——以前的回复不该因为对方清箱子就消失。
        if (fbReply && Net.Json.num(it, "fb_closed", 0) == 0) {
            final long fbId = (long) Net.Json.num(it, "feedback_id", 0);
            if (fbId > 0) {
                TextView rp = Ui.tv(a, "↩ 继续回复", 12.5f, Ui.BRAND, true);
                rp.setPadding(0, Ui.dp(a, 10), 0, 0);
                rp.setClickable(true);
                rp.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        EvalPage.promptText(a, "回复这条反馈",
                                "管理员会在反馈箱里看到你的补充",
                                new EvalPage.StrCb() {
                                    @Override
                                    public void on(final String s) {
                                        if (s.trim().length() == 0) return;
                                        Net.call("POST", "/api/feedback/" + fbId + "/reply",
                                                "{\"body\":\"" + Account.esc(s) + "\"}",
                                                Account.token(a), new Net.Cb() {
                                                    @Override
                                                    public void ok(Object j) {
                                                        Ui.toast(a, "已回复，管理员会看到");
                                                    }

                                                    @Override
                                                    public void fail(String m) {
                                                        Ui.toast(a, m);
                                                    }
                                                });
                                    }
                                });
                    }
                });
                card.addView(rp);
            }
        }
        if (dmAdmin) {
            TextView reply = Ui.tv(a, "↩ 回复管理员", 12.5f, Ui.BRAND, true);
            reply.setPadding(0, Ui.dp(a, 10), 0, 0);
            reply.setClickable(true);
            reply.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    EvalPage.promptText(a, "回复管理员",
                            "管理员会在成员管理里看到你的回复",
                            new EvalPage.StrCb() {
                                @Override
                                public void on(final String s) {
                                    if (s.trim().length() == 0) return;
                                    Net.call("POST", "/api/messages",
                                            "{\"body\":\"" + Account.esc(s) + "\"}",
                                            Account.token(a), new Net.Cb() {
                                                @Override
                                                public void ok(Object j) {
                                                    Ui.toast(a, "已回复管理员");
                                                    host.replace(buildPage(a, host));
                                                }

                                                @Override
                                                public void fail(String m) {
                                                    Ui.toast(a, m);
                                                }
                                            });
                                }
                            });
                }
            });
            card.addView(reply);
        }
        return card;
    }

    /** 头像圆点：首字 + 按昵称哈希取底色（与评价卡一致）。 */
    static View avatarDot(Activity a, String nick) {
        String n = (nick == null || nick.trim().length() == 0) ? "匿" : nick.trim();
        TextView v = new TextView(a);
        v.setText(Ui.firstChar(n));
        v.setTextSize(13);
        v.setTextColor(0xFFFFFFFF);
        v.setGravity(Gravity.CENTER);
        v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(EvalPage.avatarColor(n));
        v.setBackground(g);
        return v;
    }
}
