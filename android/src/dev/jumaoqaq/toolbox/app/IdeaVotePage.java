package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.net.Uri;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 大家来投票：管理员发一个想法 + 任意个选项（最多 100 个），登录用户一人一票；
 * 投完才显示票数（没投之前看到结果会带偏投票），管理员可以截止、删除。
 *
 * <p>票数不在本地算，全部以服务端 /api/ideas 为准：换手机、清缓存都还是那些票。</p>
 */
public class IdeaVotePage {

    private static final int[] COLORS = {
            0xFF2F74BC, 0xFF38A169, 0xFF805AD5, 0xFFC05621, 0xFFC53030,
            0xFF2C7A7B, 0xFFB7791F, 0xFF6B46C1, 0xFF2B6CB0, 0xFFB83232
    };
    private static final int MAX_OPTIONS = 100;

    public static View build(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        final Runnable[] refresh = new Runnable[1];
        refresh[0] = new Runnable() {
            @Override
            public void run() {
                load(a, host, inner, refresh[0]);
            }
        };
        ScrollView sv = Ui.scroll(a, inner);
        refresh[0].run();
        return sv;
    }

    private static void load(final Activity a, final MainActivity host,
                             final LinearLayout inner, final Runnable again) {
        if (!Account.loggedIn(a)) {
            inner.removeAllViews();
            inner.addView(introCard(a, false, null, null));
            LinearLayout card = Ui.card(a);
            card.addView(Ui.sectionTitle(a, "先登录"));
            card.addView(Ui.hint(a, "投票按账号记，一人一票；登录后就能投，也能看到自己投过哪边。"));
            TextView login = pill(a, "去登录", Ui.BRAND, 0xFFEAF2FB);
            login.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(
                            Account.login(a, host, false), "登录", true));
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(a, 10);
            card.addView(login, lp);
            inner.addView(card);
            return;
        }

        inner.removeAllViews();
        LinearLayout loading = Ui.card(a);
        loading.addView(Ui.hint(a, "正在加载想法…"));
        inner.addView(loading);

        Net.call("GET", "/api/ideas", null, Account.token(a), new Net.Cb() {
            @Override
            public void ok(Object json) {
                Map<String, Object> m = Net.Json.obj(json);
                render(a, host, inner, again, m);
            }

            @Override
            public void fail(String msg) {
                inner.removeAllViews();
                inner.addView(introCard(a, Account.isStaff(a), host, again));
                LinearLayout card = Ui.card(a);
                card.addView(Ui.sectionTitle(a, "没加载出来"));
                card.addView(Ui.failBox(a, msg, again));
                inner.addView(card);
            }
        });
    }

    private static void render(final Activity a, final MainActivity host,
                               LinearLayout inner, final Runnable again, Map<String, Object> m) {
        inner.removeAllViews();
        boolean admin = Account.isStaff(a) || Net.Json.bool(m, "is_admin", false)
                || Net.Json.bool(m, "can_manage", false);
        List<Object> ideas = Net.Json.arr(m, "ideas");

        inner.addView(introCard(a, admin, host, again));

        if (ideas.isEmpty()) {
            LinearLayout empty = Ui.card(a);
            empty.addView(Ui.sectionTitle(a, "还没有想法"));
            empty.addView(Ui.hint(a, admin
                    ? "点上面「＋ 新想法」发第一条：一个标题 + 至少两个选项，发出来大家就能投。"
                    : "等管理员发第一条，之后这里会不定期出现新的想法。"));
            inner.addView(empty);
            return;
        }

        for (Object o : ideas) {
            Map<String, Object> x = Net.Json.obj(o);
            inner.addView(ideaCard(a, host, again, x, admin));
        }
    }

    private static LinearLayout introCard(final Activity a, boolean admin,
                                          final MainActivity host, final Runnable again) {
        LinearLayout card = Ui.card(a);
        LinearLayout head = Ui.row(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.sectionTitle(a, "大家来投票"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (admin) {
            final TextView add = pill(a, "＋ 新想法", Ui.BRAND, 0xFFEAF2FB);
            add.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openNewIdea(a, host, again);
                }
            });
            head.addView(add);
        }
        card.addView(head);

        TextView desc = Ui.tv(a, "这里时不时会有一些想法，大家投票决定未来修改方向。",
                12.5f, Ui.TEXT_SUB, false);
        desc.setLineSpacing(Ui.dp(a, 3), 1f);
        desc.setPadding(0, Ui.dp(a, 6), 0, 0);
        card.addView(desc);

        TextView note = Ui.tv(a, "每个想法可以有两个或更多选项，一人一票；投完才能看到票数，投出后不能改。",
                11.5f, Ui.TEXT_HINT, false);
        note.setLineSpacing(Ui.dp(a, 2), 1f);
        note.setPadding(0, Ui.dp(a, 5), 0, 0);
        card.addView(note);
        return card;
    }

    private static View ideaCard(final Activity a, final MainActivity host, final Runnable again,
                                 Map<String, Object> x, boolean admin) {
        final long id = Net.Json.lng(x, "id", 0);
        final String title = Net.Json.str(x, "title", "");
        final String aText = Net.Json.str(x, "a", "");
        final String bText = Net.Json.str(x, "b", "");
        final String status = Net.Json.str(x, "status", "open");
        final String voted = Net.Json.str(x, "voted", "");
        final long votedOptionId = Net.Json.lng(x, "voted_option", 0);
        final List<Option> opts = readOptions(x, aText, bText);
        boolean open = "open".equals(status);
        boolean visible = Net.Json.bool(x, "visible", false);
        int total = (int) Net.Json.num(x, "total", 0);
        if (total <= 0) {
            for (Option o : opts) total += o.count;
        }
        int mineIndex = -1;
        if (votedOptionId > 0) {
            for (int i = 0; i < opts.size(); i++) {
                if (opts.get(i).id == votedOptionId) {
                    mineIndex = i;
                    break;
                }
            }
        }
        if (mineIndex < 0 && "a".equals(voted) && opts.size() > 0) mineIndex = 0;
        if (mineIndex < 0 && "b".equals(voted) && opts.size() > 1) mineIndex = 1;
        boolean hasVoted = votedOptionId > 0 || voted.length() > 0 || mineIndex >= 0;

        LinearLayout card = Ui.card(a);
        LinearLayout head = Ui.row(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = Ui.tv(a, title, 14.5f, Ui.TEXT_MAIN, true);
        t.setLineSpacing(Ui.dp(a, 2), 1f);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String chipText = open ? "进行中" : "已截止";
        TextView chip = pill(a, chipText, open ? Ui.BRAND : Ui.TEXT_HINT,
                open ? 0xFFEAF2FB : 0xFFEDF2F7);
        chip.setTextSize(11f);
        chip.setPadding(Ui.dp(a, 9), Ui.dp(a, 3), Ui.dp(a, 9), Ui.dp(a, 3));
        head.addView(chip);
        card.addView(head);

        List<Object> imgs = Net.Json.arr(x, "images");
        if (!imgs.isEmpty()) {
            LinearLayout ir = Ui.row(a);
            ir.setPadding(0, Ui.dp(a, 9), 0, 0);
            for (int k = 0; k < imgs.size() && k < 3; k++) {
                String key = Net.Json.str(Net.Json.obj(imgs.get(k)), "key", "");
                if (key.length() == 0) continue;
                View th = Img.thumb(a, Net.API + "/api/idea/image/" + key, 88);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        Ui.dp(a, 88), Ui.dp(a, 88));
                ilp.rightMargin = Ui.dp(a, 8);
                ir.addView(th, ilp);
            }
            card.addView(ir);
        }

        if (admin) {
            if (opts.isEmpty()) {
                card.addView(Ui.hint(a, "这个想法还没有选项。"));
            } else {
                TextView voterHint = Ui.tv(a, "管理员：点击任意选项查看投票人", 11f, Ui.TEXT_HINT, false);
                voterHint.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 2));
                card.addView(voterHint);
                for (int i = 0; i < opts.size(); i++) {
                    final Option opt = opts.get(i);
                    final String letter = optionLetter(i);
                    card.addView(resultRow(a, opt, letter, total, i == mineIndex, color(i),
                            new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    showVoters(a, id, opt, letter);
                                }
                            }));
                }
                String footText = "共 " + total + " 票";
                if (mineIndex >= 0 && mineIndex < opts.size()) {
                    footText += " · 你投了「" + opts.get(mineIndex).label + "」";
                } else if (hasVoted) {
                    footText += " · 你已经投过票";
                }
                TextView foot = Ui.tv(a, footText, 11f, Ui.TEXT_HINT, false);
                foot.setPadding(0, Ui.dp(a, 8), 0, 0);
                card.addView(foot);
                if (open && !hasVoted) {
                    TextView voteTitle = Ui.tv(a, "我也投一票", 12f, Ui.TEXT_SUB, true);
                    voteTitle.setPadding(0, Ui.dp(a, 10), 0, 0);
                    card.addView(voteTitle);
                    for (int i = 0; i < opts.size(); i++) {
                        card.addView(optionButton(a, again, id, opts.get(i),
                                color(i), optionLetter(i)));
                    }
                    TextView tip = Ui.tv(a, "点一个就投出去，投出后不能改", 11f, Ui.TEXT_HINT, false);
                    tip.setPadding(0, Ui.dp(a, 8), 0, 0);
                    card.addView(tip);
                }
            }
        } else if (open && !hasVoted) {
            if (opts.isEmpty()) {
                card.addView(Ui.hint(a, "这个想法还没有选项。"));
            } else {
                for (int i = 0; i < opts.size(); i++) {
                    card.addView(optionButton(a, again, id, opts.get(i),
                            color(i), optionLetter(i)));
                }
                TextView tip = Ui.tv(a, "点一个就投出去，投完显示当前票数", 11f, Ui.TEXT_HINT, false);
                tip.setPadding(0, Ui.dp(a, 8), 0, 0);
                card.addView(tip);
            }
        } else if (visible) {
            for (int i = 0; i < opts.size(); i++) {
                card.addView(resultRow(a, opts.get(i), optionLetter(i), total,
                        i == mineIndex, color(i), null));
            }
            String footText = "共 " + total + " 票";
            if (mineIndex >= 0 && mineIndex < opts.size()) {
                footText += " · 你投了「" + opts.get(mineIndex).label + "」";
            } else if (hasVoted) {
                footText += " · 你已经投过票";
            }
            TextView foot = Ui.tv(a, footText, 11f, Ui.TEXT_HINT, false);
            foot.setPadding(0, Ui.dp(a, 8), 0, 0);
            card.addView(foot);
        } else {
            card.addView(Ui.hint(a, "投完就能看到票数。"));
        }

        if (admin) {
            LinearLayout ops = Ui.row(a);
            ops.setGravity(Gravity.END);
            if (open) {
                TextView close = pill(a, "截止", 0xFFB7791F, 0xFFFFF5E1);
                close.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Ui.confirm(a, "截止「" + title + "」？",
                                "截止后所有人能看到最终票数，但不能再投。", "截止",
                                new Runnable() {
                                    @Override
                                    public void run() {
                                        Net.call("POST", "/api/ideas/" + id + "/close", "{}",
                                                Account.token(a), new Net.Cb() {
                                                    @Override
                                                    public void ok(Object json) {
                                                        Ui.toast(a, "已截止");
                                                        again.run();
                                                    }

                                                    @Override
                                                    public void fail(String msg) {
                                                        Ui.toast(a, msg);
                                                    }
                                                });
                                    }
                                });
                    }
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = Ui.dp(a, 8);
                ops.addView(close, clp);
            }
            TextView del = pill(a, "删除", 0xFFC53030, 0xFFFFE8E8);
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.confirm(a, "删除「" + title + "」？",
                            "这个想法和它的票都会一起清掉，删了恢复不了。", "删除",
                            new Runnable() {
                                @Override
                                public void run() {
                                    Net.call("DELETE", "/api/ideas/" + id, null,
                                            Account.token(a), new Net.Cb() {
                                                @Override
                                                public void ok(Object json) {
                                                    Ui.toast(a, "已删除");
                                                    again.run();
                                                }

                                                @Override
                                                public void fail(String msg) {
                                                    Ui.toast(a, msg);
                                                }
                                            });
                                }
                            });
                }
            });
            ops.addView(del);
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            olp.topMargin = Ui.dp(a, 10);
            card.addView(ops, olp);
        }
        return card;
    }

    /** 管理员点选项：从后端拉这个选项的投票人并弹出名单。 */
    private static void showVoters(final Activity a, final long ideaId,
                                   final Option opt, final String letter) {
        Net.call("GET", "/api/staff/ideas/" + ideaId + "/voters", null, Account.token(a),
                new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        Map<String, Object> m = Net.Json.obj(json);
                        List<Object> options = Net.Json.arr(m, "options");
                        Map<String, Object> target = null;
                        for (Object o : options) {
                            Map<String, Object> x = Net.Json.obj(o);
                            if (opt.id > 0 && Net.Json.lng(x, "id", 0) == opt.id) {
                                target = x;
                                break;
                            }
                        }
                        if (target == null && opt.label != null) {
                            for (Object o : options) {
                                Map<String, Object> x = Net.Json.obj(o);
                                if (opt.label.equals(Net.Json.str(x, "label", ""))) {
                                    target = x;
                                    break;
                                }
                            }
                        }
                        List<Object> voters = target == null
                                ? new ArrayList<Object>() : Net.Json.arr(target, "voters");
                        LinearLayout list = Ui.column(a);
                        if (voters.isEmpty()) {
                            list.addView(Ui.hint(a, "还没有人投这个选项"));
                        } else {
                            for (Object vo : voters) {
                                Map<String, Object> v = Net.Json.obj(vo);
                                long uid = Net.Json.lng(v, "id", 0);
                                String nick = Net.Json.str(v, "nickname", "用户");
                                long ver = Net.Json.lng(v, "avatar_ver", 0);
                                int seq = (int) Net.Json.num(v, "seq", 0);
                                LinearLayout row = Ui.row(a);
                                row.setGravity(Gravity.CENTER_VERTICAL);
                                row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
                                View av = Avatars.view(a, 30, uid, ver, nick);
                                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                                        Ui.dp(a, 30), Ui.dp(a, 30));
                                alp.rightMargin = Ui.dp(a, 10);
                                row.addView(av, alp);
                                TextView name = Ui.tv(a, nick, 13f, Ui.TEXT_MAIN, true);
                                row.addView(name, new LinearLayout.LayoutParams(
                                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                                if (seq > 0) {
                                    row.addView(Ui.tv(a, "#" + String.format(
                                            java.util.Locale.US, "%05d", seq),
                                            11f, Ui.TEXT_HINT, false));
                                }
                                list.addView(row);
                            }
                        }
                        ScrollView sv = new ScrollView(a) {
                            @Override
                            protected void onMeasure(int widthSpec, int heightSpec) {
                                int max = Ui.dp(a, 360);
                                super.onMeasure(widthSpec,
                                        View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST));
                            }
                        };
                        sv.addView(list, new ScrollView.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        Ui.fancyDialog(a, "投票人 · " + letter + " " + opt.label
                                        + "（" + voters.size() + "）", sv,
                                new String[]{"关闭"}, new int[]{0},
                                new View.OnClickListener[]{null});
                    }

                    @Override
                    public void fail(String msg) {
                        Ui.toast(a, msg);
                    }
                });
    }

    /** 未投票时：一行一个选项，点一下就进确认。 */
    private static View optionButton(final Activity a, final Runnable again,
                                     final long ideaId, final Option opt,
                                     int color, String letter) {
        LinearLayout row = Ui.row(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.stroke(0xFFFFFFFF, 12, 0xFFD8E2ED, 1, a));
        row.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));
        row.setClickable(true);
        row.setFocusable(true);

        TextView tag = Ui.tv(a, letter, 12f, color, true);
        tag.setGravity(Gravity.CENTER);
        tag.setBackground(Ui.shape(soft(color), 9, a));
        row.addView(tag, new LinearLayout.LayoutParams(Ui.dp(a, 26), Ui.dp(a, 26)));

        TextView label = Ui.tv(a, opt.label, 13f, Ui.TEXT_MAIN, true);
        label.setPadding(Ui.dp(a, 10), 0, Ui.dp(a, 8), 0);
        row.addView(label, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView go = Ui.tv(a, "投这个 ›", 11.5f, color, true);
        row.addView(go);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 8);
        row.setLayoutParams(lp);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String labelText = opt.label;
                Ui.confirm(a, "投给「" + labelText + "」？",
                        "一人一票，投出后不能改；投票成功后贡献值 +1，投完就能看到当前票数。", "投票",
                        new Runnable() {
                            @Override
                            public void run() {
                                String body = opt.id > 0
                                        ? "{\"option_id\":" + opt.id + "}"
                                        : "{\"choice\":\"" + opt.legacy + "\"}";
                                Net.call("POST", "/api/ideas/" + ideaId + "/vote",
                                        body, Account.token(a), new Net.Cb() {
                                            @Override
                                            public void ok(Object json) {
                                                Ui.toast(a, "已投给「" + labelText + "」，贡献值 +1");
                                                again.run();
                                            }

                                            @Override
                                            public void fail(String msg) {
                                                Ui.toast(a, msg);
                                                again.run();
                                            }
                                        });
                            }
                        });
            }
        });
        return row;
    }

    /** 投票后 / 截止后：票数条 + 百分比，自己投的那个带「你投的」。 */
    private static View resultRow(Activity a, Option opt, String letter,
                                  int total, boolean mine, int color,
                                  View.OnClickListener click) {
        LinearLayout col = Ui.column(a);
        LinearLayout line = Ui.row(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Ui.tv(a, letter + "  " + opt.label, 12.5f,
                mine ? color : Ui.TEXT_MAIN, mine);
        line.addView(name, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (mine) {
            TextView tag = Ui.tv(a, "你投的", 10.5f, color, true);
            tag.setPadding(Ui.dp(a, 7), Ui.dp(a, 2), Ui.dp(a, 7), Ui.dp(a, 2));
            tag.setBackground(Ui.shape(soft(color), 8, a));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.rightMargin = Ui.dp(a, 8);
            line.addView(tag, tlp);
        }
        int pct = total > 0 ? (int) Math.round(opt.count * 100.0 / total) : 0;
        line.addView(Ui.tv(a, opt.count + " 票 · " + pct + "%", 11.5f, Ui.TEXT_HINT, false));
        col.addView(line);

        LinearLayout track = Ui.row(a);
        track.setBackground(Ui.shape(0xFFEDF2F7, 5, a));
        View fill = new View(a);
        fill.setBackground(Ui.shape(color, 5, a));
        if (total > 0 && opt.count > 0) {
            track.addView(fill, new LinearLayout.LayoutParams(0, Ui.dp(a, 8), opt.count));
            View rest = new View(a);
            track.addView(rest, new LinearLayout.LayoutParams(0, Ui.dp(a, 8), total - opt.count));
        } else {
            track.addView(new View(a), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 8)));
        }
        LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 8));
        tlp2.topMargin = Ui.dp(a, 6);
        col.addView(track, tlp2);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(a, 10);
        col.setLayoutParams(clp);
        if (click != null) {
            col.setClickable(true);
            col.setFocusable(true);
            col.setOnClickListener(click);
        }
        return col;
    }

    /** 管理员发一条新想法：标题 + 至少两个、最多一百个选项。 */
    private static void openNewIdea(final Activity a, final MainActivity host,
                                    final Runnable again) {
        final LinearLayout form = Ui.column(a);
        form.addView(label(a, "想法（一句话说清要改什么）"));
        final EditText title = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        title.setHint("比如：首页要不要加夜间模式");
        form.addView(title, gap(a));

        form.addView(label(a, "照片（可选，最多 " + ImgSend.MAX + " 张）"));
        final List<Uri> picked = new ArrayList<Uri>();
        final LinearLayout pickRow = Ui.row(a);
        pickRow.setPadding(0, Ui.dp(a, 9), 0, 0);
        form.addView(pickRow);
        final Runnable[] redraw = new Runnable[1];
        redraw[0] = new Runnable() {
            @Override
            public void run() {
                pickRow.removeAllViews();
                for (int i = 0; i < picked.size(); i++) {
                    final int idx = i;
                    View thumb = ImgSend.preview(a, picked.get(i), 72, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            picked.remove(idx);
                            redraw[0].run();
                        }
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            Ui.dp(a, 72), Ui.dp(a, 72));
                    lp.rightMargin = Ui.dp(a, 8);
                    pickRow.addView(thumb, lp);
                }
                if (picked.size() < ImgSend.MAX) {
                    TextView addImg = Ui.tv(a, "＋\n图片", 12, Ui.BRAND, true);
                    addImg.setGravity(Gravity.CENTER);
                    addImg.setBackground(Ui.stroke(0xFFEAF2FB, 10, 0xFFC9DBF5, 1, a));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            Ui.dp(a, 72), Ui.dp(a, 72));
                    addImg.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            host.pickImage(new MainActivity.PickCb() {
                                @Override
                                public void pick(Uri uri) {
                                    if (picked.size() >= ImgSend.MAX) {
                                        Ui.toast(a, "最多加 " + ImgSend.MAX + " 张图");
                                        return;
                                    }
                                    picked.add(uri);
                                    redraw[0].run();
                                }
                            });
                        }
                    });
                    pickRow.addView(addImg, lp);
                }
                TextView count = Ui.tv(a, picked.isEmpty() ? "可附照片，最多 " + ImgSend.MAX + " 张"
                                : "已选 " + picked.size() + "/" + ImgSend.MAX + " 张，点右上角 ✕ 可删",
                        11, Ui.TEXT_HINT, false);
                count.setPadding(Ui.dp(a, 4), 0, 0, 0);
                pickRow.addView(count, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
        };
        redraw[0].run();

        form.addView(label(a, "选项（至少 2 个，最多 " + MAX_OPTIONS + " 个）"));
        final LinearLayout rows = Ui.column(a);
        form.addView(rows);
        final List<EditText> fields = new ArrayList<EditText>();
        final List<TextView> tags = new ArrayList<TextView>();
        final List<TextView> removes = new ArrayList<TextView>();

        final Runnable[] sync = new Runnable[1];
        sync[0] = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < fields.size(); i++) {
                    String letter = optionLetter(i);
                    tags.get(i).setText(letter);
                    fields.get(i).setHint("选项 " + letter);
                    removes.get(i).setVisibility(
                            fields.size() > 2 ? View.VISIBLE : View.GONE);
                }
            }
        };

        addOptionField(a, rows, fields, tags, removes, sync[0]);
        addOptionField(a, rows, fields, tags, removes, sync[0]);
        sync[0].run();

        TextView add = Ui.buttonSoft(a, "＋ 添加选项");
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (fields.size() >= MAX_OPTIONS) {
                    Ui.toast(a, "最多 " + MAX_OPTIONS + " 个选项");
                    return;
                }
                addOptionField(a, rows, fields, tags, removes, sync[0]);
                sync[0].run();
            }
        });
        form.addView(add, gap(a));

        TextView tip = Ui.tv(a, "每个选项最多 30 个字；发布后大家就能投。",
                11f, Ui.TEXT_HINT, false);
        tip.setPadding(0, Ui.dp(a, 8), 0, 0);
        form.addView(tip);

        ScrollView sv = new ScrollView(a) {
            @Override
            protected void onMeasure(int widthSpec, int heightSpec) {
                int max = Ui.dp(a, 360);
                super.onMeasure(widthSpec,
                        View.MeasureSpec.makeMeasureSpec(max, View.MeasureSpec.AT_MOST));
            }
        };
        sv.setFillViewport(true);
        sv.addView(form, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final boolean[] publishing = {false};
        final android.app.Dialog[] dlgRef = new android.app.Dialog[1];
        dlgRef[0] = Ui.fancyDialog(a, "新想法", sv,
                new String[]{"取消", "发布"}, new int[]{0, 1},
                new Ui.GuardedClick[]{null, new Ui.GuardedClick() {
                    @Override
                    public boolean onClick(View v) {
                        if (publishing[0]) return false;
                        final String ti = title.getText().toString().trim();
                        if (ti.length() < 2) {
                            Ui.toast(a, "标题至少写 2 个字");
                            return false;
                        }
                        if (ti.length() > 60) {
                            Ui.toast(a, "标题最多 60 个字");
                            return false;
                        }
                        final List<String> labels = new ArrayList<String>();
                        for (int i = 0; i < fields.size(); i++) {
                            String s = fields.get(i).getText().toString().trim();
                            if (s.length() == 0) {
                                Ui.toast(a, "选项 " + optionLetter(i) + " 还没填");
                                return false;
                            }
                            if (s.length() > 30) {
                                Ui.toast(a, "选项 " + optionLetter(i) + " 最多 30 个字");
                                return false;
                            }
                            labels.add(s);
                        }
                        if (labels.size() < 2) {
                            Ui.toast(a, "至少需要两个选项");
                            return false;
                        }
                        publishing[0] = true;
                        final List<Uri> sending = new ArrayList<Uri>(picked);
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                String imgJson;
                                try {
                                    imgJson = sending.isEmpty() ? ""
                                            : ImgSend.json(a, sending);
                                } catch (final Throwable ex) {
                                    a.runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            publishing[0] = false;
                                            Ui.toast(a, ex.getMessage() == null
                                                    ? "图片处理失败" : ex.getMessage());
                                        }
                                    });
                                    return;
                                }
                                final String fimg = imgJson;
                                a.runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        try {
                                            JSONArray arr = new JSONArray();
                                            for (String s : labels) arr.put(s);
                                            JSONObject body = new JSONObject();
                                            body.put("title", ti);
                                            body.put("options", arr);
                                            // 旧后端只认 a / b；带上前两个，降级时至少还能存两条
                                            body.put("a", labels.get(0));
                                            body.put("b", labels.get(1));
                                            if (fimg.length() > 0) {
                                                body.put("images", new JSONArray(fimg));
                                            }
                                            Net.call("POST", "/api/ideas", body.toString(),
                                                    Account.token(a), new Net.Cb() {
                                                        @Override
                                                        public void ok(Object json) {
                                                            publishing[0] = false;
                                                            if (dlgRef[0] != null && dlgRef[0].isShowing()) {
                                                                dlgRef[0].dismiss();
                                                            }
                                                            Ui.toast(a, "已发布，大家现在就能投");
                                                            again.run();
                                                        }

                                                        @Override
                                                        public void fail(String msg) {
                                                            publishing[0] = false;
                                                            Ui.toast(a, msg);
                                                        }
                                                    });
                                        } catch (Exception e) {
                                            publishing[0] = false;
                                            Ui.toast(a, "内容没读出来，请重试");
                                        }
                                    }
                                });
                            }
                        }).start();
                        return false;
                    }
                }});
    }

    private static void addOptionField(final Activity a, final LinearLayout rows,
                                       final List<EditText> fields,
                                       final List<TextView> tags,
                                       final List<TextView> removes,
                                       final Runnable sync) {
        final int index = fields.size();
        final String letter = optionLetter(index);
        final LinearLayout row = Ui.row(a);
        row.setGravity(Gravity.CENTER_VERTICAL);

        final TextView tag = Ui.tv(a, letter, 12f, Ui.BRAND, true);
        tag.setGravity(Gravity.CENTER);
        tag.setBackground(Ui.shape(0xFFEAF2FB, 9, a));
        row.addView(tag, new LinearLayout.LayoutParams(Ui.dp(a, 26), Ui.dp(a, 26)));

        final EditText input = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        input.setHint("选项 " + letter);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = Ui.dp(a, 8);
        row.addView(input, ilp);

        final TextView remove = Ui.tv(a, "✕", 14f, 0xFFC53030, false);
        remove.setGravity(Gravity.CENTER);
        remove.setPadding(Ui.dp(a, 8), Ui.dp(a, 6), Ui.dp(a, 4), Ui.dp(a, 6));
        remove.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (fields.size() <= 2) {
                    Ui.toast(a, "至少保留两个选项");
                    return;
                }
                rows.removeView(row);
                fields.remove(input);
                tags.remove(tag);
                removes.remove(remove);
                sync.run();
            }
        });
        row.addView(remove);

        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(a, 6);
        rows.addView(row, rlp);
        fields.add(input);
        tags.add(tag);
        removes.add(remove);
    }

    private static List<Option> readOptions(Map<String, Object> x, String aText, String bText) {
        List<Option> out = new ArrayList<Option>();
        List<Object> raw = Net.Json.arr(x, "options");
        for (int i = 0; i < raw.size(); i++) {
            Map<String, Object> o = Net.Json.obj(raw.get(i));
            String label = Net.Json.str(o, "label", "");
            if (label.length() == 0) continue;
            Option opt = new Option();
            opt.id = Net.Json.lng(o, "id", 0);
            opt.label = label;
            opt.count = (int) Net.Json.num(o, "count", 0);
            opt.legacy = i == 0 ? "a" : (i == 1 ? "b" : "");
            out.add(opt);
        }
        if (out.isEmpty()) {
            // 旧后端还没有 options 字段，退回 a / b，保证新 App 也能用
            if (aText.length() > 0) {
                Option opt = new Option();
                opt.id = 0;
                opt.label = aText;
                opt.legacy = "a";
                opt.count = (int) Net.Json.num(x, "a_count", 0);
                out.add(opt);
            }
            if (bText.length() > 0) {
                Option opt = new Option();
                opt.id = 0;
                opt.label = bText;
                opt.legacy = "b";
                opt.count = (int) Net.Json.num(x, "b_count", 0);
                out.add(opt);
            }
        }
        return out;
    }

    private static int color(int index) {
        return COLORS[index % COLORS.length];
    }

    private static String optionLetter(int index) {
        return index >= 0 && index < 26
                ? String.valueOf((char) ('A' + index)) : String.valueOf(index + 1);
    }

    private static LinearLayout.LayoutParams gap(Activity a) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 6);
        return lp;
    }

    private static TextView label(Activity a, String t) {
        TextView v = Ui.tv(a, t, 11.5f, Ui.TEXT_HINT, true);
        v.setPadding(0, Ui.dp(a, 12), 0, 0);
        return v;
    }

    private static TextView pill(Activity a, String text, int color, int bg) {
        TextView t = Ui.tv(a, text, 12f, color, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(a, 10), Ui.dp(a, 6), Ui.dp(a, 10), Ui.dp(a, 6));
        t.setBackground(Ui.shape(bg, 12, a));
        t.setClickable(true);
        return t;
    }

    private static int soft(int color) {
        return (color & 0x00FFFFFF) | 0x22000000;
    }

    private static class Option {
        long id;
        String label;
        String legacy;
        int count;
    }
}
