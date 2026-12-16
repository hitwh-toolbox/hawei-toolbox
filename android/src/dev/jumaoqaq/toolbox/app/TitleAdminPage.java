package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.Map;

/**
 * 管理员 / 运营管理员的「称号管理」页：展示现有称号，并支持新增、编辑、停用和删除。
 * 使用登录会话调用 /api/staff/titles 与 /api/staff/title，不依赖网页后台口令。
 */
public class TitleAdminPage {

    private static final String[] MODE_LABELS = {"兑换券兑换", "专属称号", "贡献榜称号"};
    private static final String[] MODE_VALUES = {"redeem", "exclusive", "rank"};
    private static final String[] BOARD_LABELS = {"总榜", "月榜"};
    private static final String[] BOARD_VALUES = {"total", "month"};
    private static final String[] COLOR_LABELS = {"绿", "蓝", "紫", "金", "红"};
    private static final String[] COLOR_FROM = {"#38A169", "#2B6CB0", "#6B46C1", "#D69E2E", "#C53030"};
    private static final String[] COLOR_TO = {"#2C7A7B", "#1A4E86", "#B83280", "#DD6B20", "#742A2A"};
    private static final String[] STATUS_LABELS = {"启用", "停用"};
    private static final String[] STATUS_VALUES = {"active", "disabled"};

    public static MainActivity.Page page(final Activity a, final MainActivity host) {
        final LinearLayout inner = Ui.column(a);
        final ScrollView sv = Ui.scroll(a, inner);
        final LinearLayout list = Ui.column(a);
        final Runnable[] load = new Runnable[1];

        LinearLayout top = Ui.card(a);
        top.addView(Ui.sectionTitle(a, "称号管理"));
        TextView tip = Ui.hint(a, "显示当前所有称号。添加后用户可在「我的称号」中按获取方式兑换或佩戴；本页只对管理员和运营管理员显示。");
        tip.setLineSpacing(Ui.dp(a, 3), 1f);
        top.addView(tip);

        LinearLayout acts = Ui.row(a);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        al.topMargin = Ui.dp(a, 10);
        acts.setLayoutParams(al);
        TextView add = Ui.button(a, "＋ 添加称号", Ui.BRAND);
        TextView refresh = Ui.buttonSoft(a, "刷新");
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        acts.addView(add, addLp);
        LinearLayout.LayoutParams refLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        refLp.leftMargin = Ui.dp(a, 8);
        acts.addView(refresh, refLp);
        top.addView(acts);
        inner.addView(top);
        inner.addView(list);

        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(form(a, host, null), "添加称号", true));
            }
        });
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (load[0] != null) load[0].run();
            }
        });

        load[0] = new Runnable() {
            @Override
            public void run() {
                list.removeAllViews();
                LinearLayout loading = Ui.card(a);
                loading.addView(Ui.progress(a));
                list.addView(loading);
                Net.call("GET", "/api/staff/titles", null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object body) {
                        renderList(a, list, body, host, load[0]);
                    }

                    @Override
                    public void fail(final String msg) {
                        list.removeAllViews();
                        LinearLayout card = Ui.card(a);
                        card.addView(Ui.sectionTitle(a, "称号管理"));
                        card.addView(Ui.failBox(a, msg, new Runnable() {
                            @Override
                            public void run() {
                                load[0].run();
                            }
                        }));
                        list.addView(card);
                    }
                });
            }
        };

        MainActivity.Page p = new MainActivity.Page(sv, "称号管理", true);
        p.onShow = load[0];
        return p;
    }

    private static void renderList(Activity a, LinearLayout box, Object body,
                                   MainActivity host, Runnable reload) {
        Map<String, Object> root = Net.Json.obj(body);
        java.util.List<Object> titles = Net.Json.arr(root, "titles");
        Map<String, Object> stats = Net.Json.obj(root.get("stats"));
        box.removeAllViews();

        LinearLayout summary = Ui.card(a);
        summary.addView(Ui.sectionTitle(a, "现有称号"));
        long total = (long) Net.Json.num(stats, "total", titles.size());
        long active = (long) Net.Json.num(stats, "active", 0);
        long disabled = (long) Net.Json.num(stats, "disabled", 0);
        summary.addView(Ui.tv(a, "共 " + total + " 个 · 启用 " + active + " · 停用 " + disabled,
                13, Ui.TEXT_SUB, false));
        TextView hint = Ui.hint(a, "点「添加称号」可以新建；点每条称号下面的「编辑 / 删除」可以修改、停用或删除。个人定制称号需要填写收件人用户编号。");
        hint.setPadding(0, Ui.dp(a, 6), 0, 0);
        summary.addView(hint);
        box.addView(summary);

        if (titles.isEmpty()) {
            LinearLayout empty = Ui.card(a);
            empty.addView(Ui.empty(a, R.drawable.ic_star, "还没有称号",
                    "点上面的「添加称号」新建一个。", null, null));
            box.addView(empty);
            return;
        }
        for (int i = 0; i < titles.size(); i++) {
            final Map<String, Object> t = Net.Json.obj(titles.get(i));
            box.addView(titleCard(a, t, host, reload));
        }
    }

    private static View titleCard(Activity a, final Map<String, Object> t,
                                  final MainActivity host, final Runnable reload) {
        String name = Net.Json.str(t, "name", "未命名称号");
        String icon = Net.Json.str(t, "icon", "");
        String mode = Net.Json.str(t, "mode", "redeem");
        String board = Net.Json.str(t, "board", "");
        String status = Net.Json.str(t, "status", "active");
        String description = Net.Json.str(t, "description", "");
        long owners = (long) Net.Json.num(t, "owners", 0);
        long ownerId = (long) Net.Json.num(t, "owner_id", 0);
        long ownerSeq = (long) Net.Json.num(t, "owner_seq", 0);
        String ownerName = Net.Json.str(t, "owner_nickname", "");
        long rankMin = (long) Net.Json.num(t, "rank_min", 0);
        long rankMax = (long) Net.Json.num(t, "rank_max", 0);

        LinearLayout card = Ui.card(a);
        LinearLayout head = Ui.row(a);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView chip = Ui.tv(a, (icon.length() > 0 ? icon + " " : "") + name,
                14, color(Net.Json.str(t, "text_color", "#FFFFFF"), Color.WHITE), true);
        chip.setPadding(Ui.dp(a, 12), Ui.dp(a, 6), Ui.dp(a, 12), Ui.dp(a, 6));
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{
                        color(Net.Json.str(t, "color_from", "#2B6CB0"), 0xFF2B6CB0),
                        color(Net.Json.str(t, "color_to", "#1A4E86"), 0xFF1A4E86)
                });
        g.setCornerRadius(Ui.dp(a, 9));
        chip.setBackground(g);
        head.addView(chip, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView st = Ui.tv(a, "active".equals(status) ? "启用" : "停用", 11,
                "active".equals(status) ? 0xFF2F855A : 0xFFC53030, true);
        st.setPadding(Ui.dp(a, 7), Ui.dp(a, 3), Ui.dp(a, 7), Ui.dp(a, 3));
        st.setBackground(Ui.shape("active".equals(status) ? 0xFFE6FFFA : 0xFFFED7D7, 8, a));
        head.addView(st);
        card.addView(head);

        StringBuilder meta = new StringBuilder(modeText(mode, board, rankMin, rankMax));
        meta.append(" · 拥有者 ").append(owners).append(" 人");
        if (ownerId > 0) {
            meta.append(" · 定制给 ");
            if (ownerSeq > 0) meta.append("#").append(ownerSeq).append(" ");
            meta.append(ownerName.length() > 0 ? ownerName : "用户 " + ownerId);
        }
        TextView ml = Ui.tv(a, meta.toString(), 12, Ui.TEXT_SUB, false);
        ml.setPadding(0, Ui.dp(a, 7), 0, 0);
        card.addView(ml);
        if (description.length() > 0) {
            TextView desc = Ui.hint(a, description);
            desc.setPadding(0, Ui.dp(a, 4), 0, 0);
            card.addView(desc);
        }

        final long titleId = (long) Net.Json.num(t, "id", 0);
        LinearLayout acts = Ui.row(a);
        acts.setGravity(Gravity.END);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(a, 8);
        acts.setLayoutParams(alp);
        TextView edit = Ui.tv(a, "编辑", 12.5f, Ui.BRAND, true);
        edit.setPadding(Ui.dp(a, 10), Ui.dp(a, 4), Ui.dp(a, 10), Ui.dp(a, 4));
        edit.setClickable(true);
        edit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(form(a, host, t), "编辑称号", true));
            }
        });
        acts.addView(edit);
        TextView del = Ui.tv(a, "删除", 12.5f, 0xFFC53030, true);
        del.setPadding(Ui.dp(a, 10), Ui.dp(a, 4), Ui.dp(a, 10), Ui.dp(a, 4));
        del.setClickable(true);
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.confirm(a, "删除称号「" + name + "」？",
                        "普通专属称号还有用户拥有时不能删除，可以改成停用；个人定制称号会连同拥有记录一起删除。",
                        "删除", new Runnable() {
                            @Override
                            public void run() {
                                Net.call("POST", "/api/staff/title",
                                        "{\"id\":" + titleId + ",\"action\":\"delete\"}",
                                        Account.token(a), new Net.Cb() {
                                            @Override
                                            public void ok(Object j) {
                                                Ui.toast(a, "称号已删除");
                                                if (reload != null) reload.run();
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
        acts.addView(del);
        card.addView(acts);
        return card;
    }

    private static String modeText(String mode, String board, long rankMin, long rankMax) {
        if ("exclusive".equals(mode)) return "专属称号";
        if ("rank".equals(mode)) {
            String b = "month".equals(board) ? "月榜" : "总榜";
            return "贡献榜称号 · " + b + " 第 " + rankMin + "-" + rankMax + " 名";
        }
        return "兑换券兑换";
    }

    private static int color(String s, int fallback) {
        try {
            return Color.parseColor(s);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static int valueIndex(String[] values, String value, int fallback) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) return i;
        }
        return fallback;
    }

    private static int colorIndex(Map<String, Object> t) {
        if (t == null) return 1;
        String from = Net.Json.str(t, "color_from", "");
        String to = Net.Json.str(t, "color_to", "");
        for (int i = 0; i < COLOR_FROM.length; i++) {
            if (COLOR_FROM[i].equalsIgnoreCase(from) && COLOR_TO[i].equalsIgnoreCase(to)) return i;
        }
        return 1;
    }

    private static View form(final Activity a, final MainActivity host,
                             final Map<String, Object> edit) {
        final boolean editing = edit != null;
        final long editId = editing ? (long) Net.Json.num(edit, "id", 0) : 0;
        final boolean editPersonal = editing && (long) Net.Json.num(edit, "owner_id", 0) > 0;
        final LinearLayout inner = Ui.column(a);

        LinearLayout basic = Ui.card(a);
        basic.addView(Ui.sectionTitle(a, editing ? "编辑称号" : "称号信息"));
        final EditText name = Ui.input(a, editing ? Net.Json.str(edit, "name", "") : "",
                InputType.TYPE_CLASS_TEXT);
        name.setHint("名称，例如：雨课堂达人");
        basic.addView(name);
        final EditText icon = Ui.input(a, editing ? Net.Json.str(edit, "icon", "") : "",
                InputType.TYPE_CLASS_TEXT);
        icon.setHint("图标（可选），例如 🎓");
        basic.addView(icon);
        final EditText desc = Ui.input(a, editing ? Net.Json.str(edit, "description", "") : "",
                InputType.TYPE_CLASS_TEXT);
        desc.setHint("说明（可选）");
        basic.addView(desc);
        inner.addView(basic);

        LinearLayout modeCard = Ui.card(a);
        modeCard.addView(Ui.sectionTitle(a, "获取方式"));
        final Spinner mode = new Spinner(a);
        ArrayAdapter<String> ma = new ArrayAdapter<String>(a,
                android.R.layout.simple_spinner_item, MODE_LABELS);
        ma.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mode.setAdapter(ma);
        mode.setSelection(editPersonal ? 1 : valueIndex(MODE_VALUES,
                editing ? Net.Json.str(edit, "mode", "redeem") : "redeem", 0));
        if (editPersonal) mode.setEnabled(false);
        modeCard.addView(mode);

        final Spinner board = new Spinner(a);
        ArrayAdapter<String> ba = new ArrayAdapter<String>(a,
                android.R.layout.simple_spinner_item, BOARD_LABELS);
        ba.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        board.setAdapter(ba);
        board.setSelection(editing && "month".equals(Net.Json.str(edit, "board", "")) ? 1 : 0);
        modeCard.addView(Ui.hint(a, "贡献榜称号才使用下面两项："));
        modeCard.addView(board);
        long min0 = editing ? (long) Net.Json.num(edit, "rank_min", 1) : 1;
        long max0 = editing ? (long) Net.Json.num(edit, "rank_max", 10) : 10;
        if (min0 <= 0) min0 = 1;
        if (max0 <= 0) max0 = 10;
        final EditText rankMin = Ui.numInput(a, String.valueOf(min0));
        rankMin.setHint("起始名次 1-10");
        final EditText rankMax = Ui.numInput(a, String.valueOf(max0));
        rankMax.setHint("结束名次 1-10");
        LinearLayout rankRow = Ui.row(a);
        rankRow.addView(rankMin, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams rmlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rmlp.leftMargin = Ui.dp(a, 8);
        rankRow.addView(rankMax, rmlp);
        modeCard.addView(rankRow);

        final CheckBox personal = new CheckBox(a);
        personal.setText("个人定制称号（仅专属称号）");
        personal.setTextColor(Ui.TEXT_MAIN);
        personal.setTextSize(13.5f);
        personal.setChecked(editPersonal);
        if (editing) personal.setEnabled(false);
        modeCard.addView(personal);
        long seq0 = editPersonal ? (long) Net.Json.num(edit, "owner_seq", 0) : 0;
        final EditText ownerSeq = Ui.numInput(a, seq0 > 0 ? String.valueOf(seq0) : "");
        ownerSeq.setHint("收件人用户编号，例如 00012");
        if (editing) ownerSeq.setEnabled(false);
        modeCard.addView(ownerSeq);
        TextView customHint = Ui.hint(a, editing
                ? "编辑时不能更换收件人或切换定制属性；个人定制称号只可修改名称、图标、说明、颜色和状态。"
                : "开启个人定制后，称号会立即发给填写用户编号的同学，创建后不能更换收件人。");
        customHint.setPadding(0, 0, 0, Ui.dp(a, 6));
        modeCard.addView(customHint);
        inner.addView(modeCard);

        LinearLayout colorCard = Ui.card(a);
        colorCard.addView(Ui.sectionTitle(a, "颜色"));
        final Spinner color = new Spinner(a);
        ArrayAdapter<String> ca = new ArrayAdapter<String>(a,
                android.R.layout.simple_spinner_item, COLOR_LABELS);
        ca.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        color.setAdapter(ca);
        color.setSelection(colorIndex(edit));
        colorCard.addView(Ui.hint(a, "与网页后台一致，只能从五种预设渐变里选：绿 / 蓝 / 紫 / 金 / 红。"));
        colorCard.addView(color);
        inner.addView(colorCard);

        LinearLayout statusCard = Ui.card(a);
        statusCard.addView(Ui.sectionTitle(a, "状态"));
        final Spinner status = new Spinner(a);
        ArrayAdapter<String> sa = new ArrayAdapter<String>(a,
                android.R.layout.simple_spinner_item, STATUS_LABELS);
        sa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        status.setAdapter(sa);
        status.setSelection(editing && "disabled".equals(Net.Json.str(edit, "status", "active")) ? 1 : 0);
        statusCard.addView(status);
        inner.addView(statusCard);

        final TextView err = Ui.tv(a, "", 12.5f, 0xFFC53030, false);
        err.setPadding(0, Ui.dp(a, 8), 0, 0);
        inner.addView(err);
        final String submitLabel = editing ? "保存修改" : "添加称号";
        final TextView submit = Ui.button(a, submitLabel, Ui.BRAND);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(a, 10);
        submit.setLayoutParams(slp);
        inner.addView(submit);

        submit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String nm = name.getText().toString().trim();
                String ic = icon.getText().toString().trim();
                String ds = desc.getText().toString().trim();
                int mIdx = mode.getSelectedItemPosition();
                String md = MODE_VALUES[Math.max(0, Math.min(MODE_VALUES.length - 1, mIdx))];
                String bd = BOARD_VALUES[Math.max(0, Math.min(BOARD_VALUES.length - 1,
                        board.getSelectedItemPosition()))];
                boolean isPersonal = personal.isChecked();
                int cIdx = Math.max(0, Math.min(COLOR_LABELS.length - 1, color.getSelectedItemPosition()));
                String cf = COLOR_FROM[cIdx];
                String ct = COLOR_TO[cIdx];
                int statusIdx = Math.max(0, Math.min(STATUS_VALUES.length - 1,
                        status.getSelectedItemPosition()));
                String statusValue = STATUS_VALUES[statusIdx];
                if (nm.length() == 0) { err.setText("先填称号名称"); return; }
                if (isPersonal && !"exclusive".equals(md)) {
                    err.setText("个人定制只能用于专属称号"); return;
                }
                long min = 1, max = 10, seq = 0;
                if ("rank".equals(md)) {
                    try {
                        min = Long.parseLong(rankMin.getText().toString().trim());
                        max = Long.parseLong(rankMax.getText().toString().trim());
                    } catch (Exception e) {
                        err.setText("名次要填 1-10 的整数"); return;
                    }
                    if (min < 1 || max > 10 || min > max) {
                        err.setText("名次要填 1-10，且起始不能大于结束"); return;
                    }
                }
                if (isPersonal && !editing) {
                    try {
                        seq = Long.parseLong(ownerSeq.getText().toString().trim());
                    } catch (Exception e) {
                        seq = 0;
                    }
                    if (seq <= 0) { err.setText("个人定制要填收件人的用户编号"); return; }
                }

                StringBuilder js = new StringBuilder();
                js.append("{");
                if (editing) js.append("\"id\":").append(editId).append(",");
                js.append("\"name\":\"").append(Account.esc(nm))
                        .append("\",\"icon\":\"").append(Account.esc(ic))
                        .append("\",\"description\":\"").append(Account.esc(ds))
                        .append("\",\"mode\":\"").append(md)
                        .append("\",\"color_from\":\"").append(Account.esc(cf))
                        .append("\",\"color_to\":\"").append(Account.esc(ct))
                        .append("\",\"status\":\"").append(statusValue)
                        .append("\",\"personal\":").append(isPersonal);
                if ("rank".equals(md)) {
                    js.append(",\"board\":\"").append(bd)
                            .append("\",\"rank_min\":").append(min)
                            .append(",\"rank_max\":").append(max);
                }
                if (isPersonal && !editing) {
                    js.append(",\"owner_seq\":").append(seq);
                }
                js.append("}");
                submit.setEnabled(false);
                submit.setText("提交中...");
                Net.call("POST", "/api/staff/title", js.toString(), Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object j) {
                        Ui.toast(a, editing ? "称号已保存" : "称号已添加");
                        host.pop();
                    }

                    @Override
                    public void fail(String msg) {
                        submit.setEnabled(true);
                        submit.setText(submitLabel);
                        err.setText(msg);
                    }
                });
            }
        });
        return Ui.scroll(a, inner);
    }
}
