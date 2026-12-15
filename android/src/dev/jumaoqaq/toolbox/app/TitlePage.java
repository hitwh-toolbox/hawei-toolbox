package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 我的称号：兑换券余额、筛选、三列网格、点称号弹出底部操作栏。
 * 后端 /api/titles 返回 title 目录 + 当前用户拥有/佩戴状态；每人最多佩戴 1 个称号。
 */
public class TitlePage {

    public static View build(final Activity a, final MainActivity host) {
        final int[] filter = {0}; // 0 全部 / 1 未拥有 / 2 已拥有
        final Object[] cache = {null};
        final Runnable[] reload = new Runnable[1];
        final Runnable[] repaint = new Runnable[1];

        final LinearLayout inner = Ui.column(a);
        final ScrollView sv = Ui.scroll(a, inner);

        final LinearLayout sheet = Ui.column(a);
        sheet.setVisibility(View.GONE);
        sheet.setBackground(sheetBg(a));
        sheet.setElevation(Ui.dp(a, 10));
        sheet.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 16));

        final LinearLayout root = Ui.column(a);
        root.setBackgroundColor(Ui.PAGE_BG);
        root.addView(sv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(sheet, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        reload[0] = new Runnable() {
            @Override
            public void run() {
                sheet.setVisibility(View.GONE);
                inner.removeAllViews();
                inner.addView(Ui.skeleton(a, 80));
                Net.call("GET", "/api/titles", null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object body) {
                        cache[0] = body;
                        inner.post(repaint[0]);
                    }

                    @Override
                    public void fail(final String msg) {
                        inner.post(new Runnable() {
                            @Override
                            public void run() {
                                inner.removeAllViews();
                                inner.addView(Ui.failBox(a, msg, reload[0]));
                            }
                        });
                    }
                });
            }
        };

        repaint[0] = new Runnable() {
            @Override
            public void run() {
                if (cache[0] == null) return;
                renderPage(a, inner, sheet, cache[0], filter, reload[0], repaint[0]);
            }
        };

        reload[0].run();
        return root;
    }

    private static GradientDrawable sheetBg(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Ui.CARD_BG);
        float r = Ui.dp(c, 18);
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        g.setStroke(Ui.dp(c, 1), 0xFFE7ECF3);
        return g;
    }

    private static void renderPage(final Activity a, final LinearLayout box, final LinearLayout sheet,
                                   Object body, final int[] filter, final Runnable reload,
                                   final Runnable repaint) {
        final Map<String, Object> m = Net.Json.obj(body);
        final List<Object> list = Net.Json.arr(m, "titles");
        final long tickets = (long) Net.Json.num(m, "tickets", 0);

        box.removeAllViews();
        sheet.setVisibility(View.GONE);

        TextView tip = Ui.hint(a, "称号由管理员添加。点称号查看详情；用兑换券解锁后永久拥有，1 张兑换券兑换 1 个称号；\n每人同时只能佩戴 1 个，也可以不佩戴。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 10));
        box.addView(tip);

        LinearLayout balance = Ui.card(a);
        balance.addView(Ui.sectionTitle(a, "我的兑换券"));
        TextView num = Ui.tv(a, tickets + " 张", 26, Ui.BRAND, true);
        num.setPadding(0, Ui.dp(a, 2), 0, Ui.dp(a, 4));
        balance.addView(num);
        balance.addView(Ui.hint(a, "新用户注册送 5 张；还可通过反馈建议或管理员发放获得兑换券。1 张兑换券可解锁 1 个称号。"));
        box.addView(balance);

        if (list.isEmpty()) {
            box.addView(Ui.empty(a, R.drawable.ic_star, "还没有称号", "等管理员添加称号后再来看看", null, null));
            return;
        }

        box.addView(Ui.chipRowFill(a, new String[]{"全部", "未拥有", "已拥有"}, filter[0],
                new Ui.ChipCb() {
                    @Override
                    public void pick(int i) {
                        filter[0] = i;
                        repaint.run();
                    }
                }));

        final List<Map<String, Object>> shown = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            Map<String, Object> t = Net.Json.obj(list.get(i));
            boolean owned = Net.Json.bool(t, "owned", false);
            if (filter[0] == 1 && owned) continue;
            if (filter[0] == 2 && !owned) continue;
            shown.add(t);
        }

        if (shown.isEmpty()) {
            TextView none = Ui.hint(a, filter[0] == 1 ? "没有未拥有的称号" : "还没有已拥有的称号");
            none.setGravity(Gravity.CENTER);
            none.setPadding(0, Ui.dp(a, 32), 0, Ui.dp(a, 32));
            box.addView(none);
            return;
        }

        LinearLayout grid = Ui.column(a);
        for (int i = 0; i < shown.size(); i += 3) {
            LinearLayout row = Ui.row(a);
            row.setGravity(Gravity.TOP);
            for (int j = 0; j < 3; j++) {
                if (i + j < shown.size()) {
                    final Map<String, Object> t = shown.get(i + j);
                    View tile = buildTile(a, t);
                    tile.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            showSheet(a, sheet, t, tickets, reload);
                        }
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            0, Ui.dp(a, 84), 1f);
                    if (j > 0) lp.leftMargin = Ui.dp(a, 8);
                    row.addView(tile, lp);
                } else {
                    row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
                }
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(a, 8);
            grid.addView(row, rlp);
        }
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = Ui.dp(a, 4);
        grid.setLayoutParams(glp);
        box.addView(grid);
    }

    private static View buildTile(Activity a, Map<String, Object> t) {
        boolean owned = Net.Json.bool(t, "owned", false);
        boolean equipped = Net.Json.bool(t, "equipped", false);
        String status = Net.Json.str(t, "status", "active");

        LinearLayout tile = Ui.column(a);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(Ui.dp(a, 5), Ui.dp(a, 10), Ui.dp(a, 5), Ui.dp(a, 10));
        tile.setBackground(owned
                ? Ui.stroke(0xFFFFFFFF, 16, Ui.BORDER, 1, a)
                : Ui.shape(0xFFF0F3F8, 16, a));
        tile.setClickable(true);
        Tokens.ripple(tile);

        TextView chip = makeChip(a, titleName(t),
                owned ? Net.Json.str(t, "color_from", "#2B6CB0") : "#A0AEC0",
                owned ? Net.Json.str(t, "color_to", "#1A4E86") : "#718096",
                owned ? Net.Json.str(t, "text_color", "#FFFFFF") : "#F7FAFC");
        chip.setTextSize(10f);
        chip.setPadding(Ui.dp(a, 5), Ui.dp(a, 2), Ui.dp(a, 5), Ui.dp(a, 3));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tile.addView(chip, clp);

        String state;
        int color;
        if (!"active".equals(status)) {
            state = "已停用";
            color = Ui.DANGER;
        } else if (equipped) {
            state = "佩戴中";
            color = Ui.BRAND;
        } else if (owned) {
            state = "已拥有";
            color = Ui.OK;
        } else {
            state = "未解锁";
            color = Ui.TEXT_HINT;
        }
        TextView st = Ui.tv(a, state, 10f, color, true);
        st.setGravity(Gravity.CENTER);
        st.setPadding(0, Ui.dp(a, 6), 0, 0);
        tile.addView(st);
        return tile;
    }

    private static void showSheet(final Activity a, final LinearLayout sheet, final Map<String, Object> t,
                                  final long tickets, final Runnable reload) {
        final long id = (long) Net.Json.num(t, "id", 0);
        final boolean owned = Net.Json.bool(t, "owned", false);
        final boolean equipped = Net.Json.bool(t, "equipped", false);
        final boolean canRedeem = Net.Json.bool(t, "can_redeem", false);
        final String mode = Net.Json.str(t, "mode", "redeem");
        final String status = Net.Json.str(t, "status", "active");
        final long expires = (long) Net.Json.num(t, "expires_at", 0);
        final String desc = Net.Json.str(t, "description", "");

        sheet.removeAllViews();

        LinearLayout top = Ui.row(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = Ui.tv(a, titleName(t), 13f, Ui.TEXT_MAIN, true);
        top.addView(name);
        String state;
        int stateColor;
        if (!"active".equals(status)) {
            state = "已停用";
            stateColor = Ui.DANGER;
        } else if (equipped) {
            state = "佩戴中";
            stateColor = Ui.BRAND;
        } else if (owned) {
            state = "已拥有";
            stateColor = Ui.OK;
        } else {
            state = "未解锁";
            stateColor = Ui.TEXT_HINT;
        }
        TextView stateTag = tag(a, state, stateColor);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.dp(a, 8);
        top.addView(stateTag, tlp);
        View spacer = new View(a);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        TextView close = Ui.tv(a, "关闭", 12.5f, Ui.TEXT_HINT, true);
        close.setPadding(Ui.dp(a, 10), Ui.dp(a, 4), 0, Ui.dp(a, 4));
        close.setClickable(true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sheet.setVisibility(View.GONE);
            }
        });
        top.addView(close);
        sheet.addView(top);

        if (desc != null && desc.length() > 0) {
            TextView d = Ui.tv(a, desc, 12.5f, Ui.TEXT_SUB, false);
            d.setPadding(0, Ui.dp(a, 7), 0, 0);
            sheet.addView(d);
        }

        String meta = modeText(t);
        if (owned && expires > 0) {
            meta += " · 有效至 " + new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(expires));
        }
        TextView mt = Ui.tv(a, meta, 12, Ui.TEXT_HINT, false);
        mt.setPadding(0, Ui.dp(a, 7), 0, 0);
        sheet.addView(mt);

        if (owned) {
            MaterialButton btn = equipped ? Ui.buttonSoft(a, "卸下") : Ui.button(a, "佩戴", Ui.BRAND);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(a, 10);
            btn.setLayoutParams(lp);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(final View v) {
                    Ui.busy((TextView) v, true, equipped ? "卸下中…" : "佩戴中…");
                    long target = equipped ? 0 : id;
                    Net.call("POST", "/api/me/title", "{\"title_id\":" + target + "}",
                            Account.token(a), new Net.Cb() {
                                @Override
                                public void ok(Object j) {
                                    Ui.toast(a, equipped ? "已卸下" : "已佩戴");
                                    reload.run();
                                }

                                @Override
                                public void fail(String msg) {
                                    Ui.busy((TextView) v, false, null);
                                    Ui.toast(a, msg);
                                }
                            });
                }
            });
            sheet.addView(btn);
        } else if (canRedeem && "active".equals(status)) {
            MaterialButton btn = Ui.button(a, "解锁（消耗 1 张兑换券）", Ui.BRAND);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(a, 10);
            btn.setLayoutParams(lp);
            btn.setEnabled(tickets >= 1);
            if (tickets < 1) btn.setAlpha(0.5f);
            final MaterialButton fbtn = btn;
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.confirm(a, "解锁称号", "用 1 张兑换券解锁这个称号？解锁后永久拥有，不会自动佩戴。", "解锁",
                            new Runnable() {
                                @Override
                                public void run() {
                                    Ui.busy(fbtn, true, "解锁中…");
                                    Net.call("POST", "/api/titles/" + id + "/redeem", null,
                                            Account.token(a), new Net.Cb() {
                                        @Override
                                        public void ok(Object j) {
                                            Ui.toast(a, "解锁成功");
                                            reload.run();
                                        }

                                        @Override
                                        public void fail(String msg) {
                                            Ui.busy(fbtn, false, null);
                                            Ui.toast(a, msg);
                                        }
                                    });
                                }
                            });
                }
            });
            sheet.addView(btn);
            if (tickets < 1) {
                TextView tip = Ui.hint(a, "兑换券不足，还差 1 张。");
                tip.setPadding(0, Ui.dp(a, 8), 0, 0);
                sheet.addView(tip);
            }
        } else {
            String hint;
            if ("exclusive".equals(mode)) {
                hint = "专属称号由管理员发放给个人，不能用兑换券解锁。";
            } else if ("rank".equals(mode)) {
                hint = "贡献榜称号按榜单自动发放与收回，不能用兑换券解锁。";
            } else if (!"active".equals(status)) {
                hint = "这个称号已停用，暂时不能获得。";
            } else {
                hint = "这个称号暂时不能获得。";
            }
            TextView h = Ui.hint(a, hint);
            h.setPadding(0, Ui.dp(a, 10), 0, 0);
            sheet.addView(h);
        }

        sheet.setVisibility(View.VISIBLE);
    }

    private static String titleName(Map<String, Object> t) {
        String name = Net.Json.str(t, "name", "");
        String icon = Net.Json.str(t, "icon", "");
        return ((icon != null && icon.length() > 0) ? icon + " " : "") + (name == null ? "" : name);
    }

    private static String modeText(Map<String, Object> t) {
        String mode = Net.Json.str(t, "mode", "redeem");
        if ("exclusive".equals(mode)) return "专属 · 管理员发放";
        if ("rank".equals(mode)) {
            String board = Net.Json.str(t, "board", "");
            long min = (long) Net.Json.num(t, "rank_min", 0);
            long max = (long) Net.Json.num(t, "rank_max", 0);
            String range = min == max ? ("第 " + min + " 名") : ("第 " + min + "–" + max + " 名");
            return ("month".equals(board) ? "月榜" : "总榜") + " · " + range + " · 按榜单自动结算";
        }
        return "兑换券兑换";
    }

    private static TextView tag(Activity a, String text, int color) {
        TextView t = Ui.tv(a, text, 10, color, true);
        GradientDrawable g = new GradientDrawable();
        g.setColor((color & 0x00FFFFFF) | 0x14000000);
        g.setCornerRadius(Ui.dp(a, 5));
        t.setBackground(g);
        t.setPadding(Ui.dp(a, 7), Ui.dp(a, 2), Ui.dp(a, 7), Ui.dp(a, 3));
        return t;
    }

    /** 评价 / 榜单行上的称号标签：后端 attachTitles 写的 title* 字段。 */
    public static View chip(Context c, Map<String, Object> row) {
        String name = Net.Json.str(row, "title", "");
        if (name == null || name.length() == 0) return null;
        String icon = Net.Json.str(row, "title_icon", "");
        return makeChip(c, (icon != null && icon.length() > 0 ? icon + " " : "") + name,
                Net.Json.str(row, "title_color_from", "#2B6CB0"),
                Net.Json.str(row, "title_color_to", "#1A4E86"),
                Net.Json.str(row, "title_text_color", "#FFFFFF"));
    }

    private static TextView makeChip(Context c, String name, String from, String to, String textColor) {
        TextView v = Ui.tv(c, name, 10.5f, parseColor(textColor, Color.WHITE), true);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{parseColor(from, 0xFF2B6CB0), parseColor(to, 0xFF1A4E86)});
        g.setCornerRadius(Ui.dp(c, 10));
        v.setBackground(g);
        v.setGravity(Gravity.CENTER);
        v.setPadding(Ui.dp(c, 8), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 3));
        v.setMaxLines(1);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return v;
    }

    private static int parseColor(String s, int fallback) {
        try {
            return Color.parseColor(s);
        } catch (Exception e) {
            return fallback;
        }
    }
}
