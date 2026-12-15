package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * 日常行为分记录：上面一个总分，下面一串明细，右下角能记一笔、能清空。
 *
 * <p>用途很具体：综测里的日常行为分是一条条加出来的，随手记一下，
 * 到截止前不用翻聊天记录找「那次活动加了几分」。</p>
 */
public class BehaviorPage {

    public static View build(final Activity a, final MainActivity host) {
        final LinearLayout inner = Ui.column(a);
        final View sv = Ui.scroll(a, inner);

        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override
            public void run() {
                render(a, host, inner, render[0]);
            }
        };
        render[0].run();
        return sv;
    }

    private static void render(final Activity a, final MainActivity host,
                               LinearLayout inner, final Runnable again) {
        List<Behavior.Item> items = Behavior.list(a);
        double total = Behavior.total(items);
        inner.removeAllViews();

        // ---------------- 网站说明 + 官方查分入口 ----------------
        LinearLayout siteCard = Ui.card(a);
        siteCard.addView(Ui.sectionTitle(a, "哈威日常行为分网站"));
        TextView siteDesc = Ui.tv(a, "由于学校大部分社团集中在寒暑假及开学前后才统计加分，所以不具有实效性，仅供参考。",
                12f, Ui.TEXT_HINT, false);
        siteDesc.setLineSpacing(Ui.dp(a, 3), 1f);
        siteDesc.setPadding(0, Ui.dp(a, 6), 0, 0);
        siteCard.addView(siteDesc);

        TextView siteWarn = Ui.tv(a, "注意：请使用校园网打开", 12f, 0xFFB7791F, true);
        siteWarn.setLineSpacing(Ui.dp(a, 3), 1f);
        siteWarn.setPadding(0, Ui.dp(a, 6), 0, 0);
        siteCard.addView(siteWarn);

        TextView siteLink = Ui.tv(a, "打开官方查分  ›", 12.5f, Ui.BRAND, true);
        siteLink.setGravity(Gravity.CENTER);
        siteLink.setBackground(Ui.shape(Ui.BRAND_SOFT, 14, a));
        siteLink.setPadding(Ui.dp(a, 12), Ui.dp(a, 11), Ui.dp(a, 12), Ui.dp(a, 11));
        siteLink.setClickable(true);
        siteLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 443 端口是关的，只有 http 能通；明文流量只为 hitwh.edu.cn 放开（见 network_security_config）
                // 1080 = 这套加分系统的桌面版宽度，按它排版再整体缩进手机
                host.push(new MainActivity.Page(WebPage.build(a, "http://2ketang.hitwh.edu.cn/", "日常行为分", 1080),
                        "哈威日常行为分网站", true));
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(a, 10);
        siteCard.addView(siteLink, slp);
        inner.addView(siteCard);

        // ---------------- 总分 ----------------
        LinearLayout sumCard = Ui.card(a);
        sumCard.addView(Ui.tv(a, "当前总分", 11.5f, Ui.TEXT_HINT, true));
        LinearLayout srow = Ui.row(a);
        srow.setGravity(Gravity.BOTTOM);
        int color = total > 0 ? Ui.OK : (total < 0 ? Ui.DANGER : Ui.TEXT_MAIN);
        TextView big = Ui.tv(a, Behavior.fmt(total), 34f, color, true);
        big.setLetterSpacing(-0.02f);
        srow.addView(big);
        TextView unit = Ui.tv(a, " 分", 13f, Ui.TEXT_HINT, false);
        unit.setPadding(0, 0, 0, Ui.dp(a, 7));
        srow.addView(unit);
        sumCard.addView(srow);
        TextView sub = Ui.tv(a, items.isEmpty() ? "还没有记录，点下面「记一笔」开始"
                        : "共 " + items.size() + " 条记录",
                11.5f, Ui.TEXT_HINT, false);
        sub.setPadding(0, Ui.dp(a, 2), 0, 0);
        sumCard.addView(sub);
        inner.addView(sumCard);

        // ---------------- 明细 ----------------
        LinearLayout listCard = Ui.card(a);
        LinearLayout head = Ui.row(a);
        head.addView(Ui.sectionTitle(a, "明细"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView addBtn = pill(a, "＋ 记一笔");
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAdd(a, again, "", "", "");
            }
        });
        head.addView(addBtn);
        listCard.addView(head);

        if (items.isEmpty()) {
            TextView empty = Ui.tv(a, "比如「迎新志愿 +2」，名称、备注不写也行。",
                    12f, Ui.TEXT_HINT, false);
            empty.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 10));
            listCard.addView(empty);
        } else {
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) listCard.addView(Ui.divider(a));
                listCard.addView(itemRow(a, i, items.get(i), again));
            }
        }
        inner.addView(listCard);

        // ---------------- 清空 ----------------
        LinearLayout clrCard = Ui.card(a);
        com.google.android.material.button.MaterialButton clear =
                Ui.buttonSoft(a, "清空全部记录");
        clear.setTextColor(Ui.DANGER);
        clear.setGravity(Gravity.CENTER);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.fancyDialog(a, "清空全部记录？",
                        Ui.tv(a, "这些加分记录都会删掉，删了找不回来。",
                                12.5f, Ui.TEXT_HINT, false),
                        new String[]{"取消", "清空"}, new int[]{0, 2},
                        new View.OnClickListener[]{null, new View.OnClickListener() {
                            @Override
                            public void onClick(View v2) {
                                Behavior.clear(a);
                                again.run();
                                Ui.toast(a, "已清空");
                            }
                        }}).show();
            }
        });
        clrCard.addView(clear);
        TextView note = Ui.tv(a, "只存在这台手机上，不同步、不上传；清空只清这里。",
                11f, Ui.TEXT_HINT, false);
        note.setPadding(0, Ui.dp(a, 10), 0, 0);
        clrCard.addView(note);
        inner.addView(clrCard);

        if (host != null) host.refreshBehaviorTotal();
    }

    /** 一条明细：名称（可空）+ 分值 + 删除。 */
    private static View itemRow(final Activity a, final int index, final Behavior.Item it,
                                final Runnable again) {
        LinearLayout row = Ui.row(a);
        row.setPadding(0, Ui.dp(a, 11), 0, Ui.dp(a, 11));

        String nm = it.name == null || it.name.trim().length() == 0 ? "未命名" : it.name.trim();
        TextView name = Ui.tv(a, nm, 13.5f,
                it.name == null || it.name.trim().length() == 0 ? Ui.TEXT_HINT : Ui.TEXT_MAIN, false);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);

        LinearLayout mid = Ui.column(a);
        mid.addView(name);
        String tm = Behavior.fmtTime(it.at);
        if (tm.length() > 0) {
            TextView time = Ui.tv(a, tm, 11f, Ui.TEXT_HINT, false);
            time.setSingleLine(true);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(a, 3);
            mid.addView(time, tlp);
        }
        if (it.memo != null && it.memo.trim().length() > 0) {
            TextView memo = Ui.tv(a, it.memo.trim(), 11.5f, Ui.TEXT_HINT, false);
            memo.setMaxLines(3);
            memo.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = Ui.dp(a, 4);
            mid.addView(memo, mlp);
        }
        row.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView score = Ui.tv(a, Behavior.fmt(it.score), 14.5f,
                it.score >= 0 ? Ui.OK : Ui.DANGER, true);
        row.addView(score);

        TextView del = Ui.tv(a, "✕", 13f, Ui.TEXT_HINT, false);
        del.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                Ui.dp(a, 40), Ui.dp(a, 40));
        dlp.leftMargin = Ui.dp(a, 6);
        del.setClickable(true);
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final Behavior.Item back = it;
                Behavior.remove(a, index);
                again.run();
                Ui.toastAction(a, "已删除", "撤销", new Runnable() {
                    @Override
                    public void run() {
                        List<Behavior.Item> l = Behavior.list(a);
                        l.add(Math.min(index, l.size()),
                                new Behavior.Item(back.name, back.score, back.memo, back.at));
                        Behavior.save(a, l);
                        again.run();
                    }
                });
            }
        });
        row.addView(del, dlp);
        return row;
    }

    private static TextView pill(Activity a, String text) {
        TextView t = Ui.tv(a, text, 12f, Ui.BRAND, true);
        t.setBackground(Ui.shape(Ui.BRAND_SOFT, 16, a));
        t.setPadding(Ui.dp(a, 12), Ui.dp(a, 6), Ui.dp(a, 12), Ui.dp(a, 6));
        t.setClickable(true);
        return t;
    }

    /** 记一笔：名称选填、分数必填、备注选填。填错时带着已写的内容重开一次，别让人白打。 */
    private static void openAdd(final Activity a, final Runnable after,
                                String name0, String score0, String memo0) {
        LinearLayout body = Ui.column(a);

        body.addView(label(a, "名称（选填）"));
        final EditText name = Ui.input(a, name0, InputType.TYPE_CLASS_TEXT);
        name.setHint("比如：迎新志愿");
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp1.topMargin = Ui.dp(a, 6);
        body.addView(name, lp1);

        body.addView(label(a, "分数（必填）"));
        final EditText score = Ui.input(a, score0,
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        score.setHint("2");
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = Ui.dp(a, 6);
        body.addView(score, lp2);

        body.addView(label(a, "备注（选填）"));
        final EditText memo = Ui.input(a, memo0, InputType.TYPE_CLASS_TEXT);
        memo.setHint("比如：院楼 302 搬桌椅两小时，辅导员签字");
        LinearLayout.LayoutParams lp3 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp3.topMargin = Ui.dp(a, 6);
        body.addView(memo, lp3);

        Ui.fancyDialog(a, "记一笔", body,
                new String[]{"取消", "添加"}, new int[]{0, 1},
                new View.OnClickListener[]{null, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        String nm = name.getText().toString().trim();
                        String sc = score.getText().toString().trim();
                        String mm = memo.getText().toString().trim();
                        double val = Calc.parse(sc);
                        if (sc.length() == 0 || Double.isNaN(val)) {
                            Ui.toast(a, "分数必须填");
                            openAdd(a, after, nm, sc, mm);
                            return;
                        }
                        if (val <= 0) {
                            // 日常行为分是只往上加的，扣分这种「减」的事不在这里记
                            Ui.toast(a, "这里只记加分，填个正数");
                            openAdd(a, after, nm, "", mm);
                            return;
                        }
                        Behavior.add(a, nm, val, mm);
                        after.run();
                        Ui.toast(a, "已记录 " + Behavior.fmt(val) + " 分");
                    }
                }}).show();
    }

    private static TextView label(Activity a, String t) {
        TextView v = Ui.tv(a, t, 11.5f, Ui.TEXT_HINT, true);
        v.setPadding(0, Ui.dp(a, 12), 0, 0);
        return v;
    }
}
