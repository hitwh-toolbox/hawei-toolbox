package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.navigation.NavigationBarView;
import com.google.android.material.snackbar.Snackbar;

/**
 * 设计令牌 + 通用组件。
 *
 * <p>2026-11-30 起按「UI改造指南」重做：颜色 / 间距 / 字号 / 圆角全部走
 * {@link Tokens}；按钮用 MaterialButton，底栏用 BottomNavigationView，
 * 提示用 Snackbar，图标全部是 Material 矢量图（没有 emoji），
 * 可点元素统一 ripple，列表统一 64dp 行高 + 省略。</p>
 */
public class Ui {

    // ===================== 颜色（Tokens 的别名，旧代码引用点不动） =====================
    public static final int BRAND = Tokens.C.BRAND;
    public static final int BRAND_DARK = Tokens.C.BRAND_DARK;
    public static final int BRAND_GRAD = 0xFF2F74BC;
    public static final int BRAND_SOFT = Tokens.C.BRAND_SOFT;
    public static final int PAGE_BG = Tokens.C.BG;
    public static final int CARD_BG = Tokens.C.CARD;
    public static final int TEXT_MAIN = Tokens.C.INK;
    public static final int TEXT_SUB = Tokens.C.INK2;
    public static final int TEXT_HINT = Tokens.C.MUTED;
    public static final int BORDER = Tokens.C.LINE;
    public static final int STAR = Tokens.C.STAR;
    public static final int STAR_OFF = Tokens.C.STAR_OFF;
    public static final int DANGER = Tokens.C.DANGER;
    public static final int OK = Tokens.C.OK;

    /** 结果值的强调色（2026-12-02 起收编为主品牌蓝，不再单独用橙）。 */
    public static final int ACCENT = Tokens.C.BRAND;

    /** 页边距 20dp。 */
    public static final int PAGE_PAD = Tokens.D.PAGE;

    // ===================== 基础 =====================

    public static int dp(Context c, float v) {
        return Tokens.dp(c, v);
    }

    public static TextView tv(Context c, String text, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** 带字距的标题（设计稿 -0.4 这类）。 */
    public static TextView tvLs(Context c, String text, float sp, int color, boolean bold, float ls) {
        TextView t = tv(c, text, sp, color, bold);
        t.setLetterSpacing(ls / sp);
        return t;
    }

    public static GradientDrawable shape(int color, float radiusDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    /** 虚线描边（网页版最终结果框的那种红虚线）。 */
    public static GradientDrawable strokeDash(int color, float radiusDp, int lineColor, float lineDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(dp(c, lineDp), lineColor, dp(c, 4), dp(c, 3));
        return g;
    }

    public static GradientDrawable stroke(int color, float radiusDp, int lineColor, float lineDp, Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        g.setStroke(Math.max(1, dp(c, lineDp)), lineColor);
        return g;
    }

    /** 矢量图标着色。 */
    public static ImageView icon(Context c, int res, int sizeDp, int tint) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        if (tint != 0) iv.setColorFilter(tint); // tint=0 不染（彩色位图原图标用）
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return iv;
    }

    // ===================== 卡片 =====================

    /** 白卡 R18 + 1dp 描边 + 0 阴影，下间距 12dp。 */
    public static LinearLayout card(Context c) {
        return card(c, Tokens.D.CARD, Tokens.D.GAP);
    }

    public static LinearLayout card(Context c, int padDp, int gapDp) {
        LinearLayout l = column(c);
        l.setBackground(stroke(CARD_BG, Tokens.R.CARD, BORDER, 1, c));
        l.setElevation(dp(c, 3));
        int p = dp(c, padDp);
        l.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, gapDp);
        l.setLayoutParams(lp);
        return l;
    }

    /** 卡片标题 + 右侧小字。 */
    public static LinearLayout cardHead(Context c, String title, String right) {
        LinearLayout r = row(c);
        TextView t = tv(c, title, Tokens.T.BODY, TEXT_MAIN, true);
        t.setLetterSpacing(0.01f);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (right != null && right.length() > 0) {
            TextView s = tv(c, right, Tokens.T.CAPTION, BRAND, true);
            r.addView(s);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 11);
        r.setLayoutParams(lp);
        return r;
    }

    // ===================== 页面容器 =====================

    /** 竖直滚动 + 20dp 页边距 + 页面底色（不纯白）。 */
    public static ScrollView scroll(Context c, LinearLayout inner) {
        ScrollView s = new ScrollView(c);
        s.setFillViewport(true);
        s.setBackgroundColor(PAGE_BG);
        inner.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, Tokens.D.PAGE);
        inner.setPadding(p, dp(c, 4), p, dp(c, 20));
        s.addView(inner, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        s.setClipToPadding(false);
        return s;
    }

    /** 顶部留白的页面（首页用）。 */
    public static ScrollView scrollTight(Context c, LinearLayout inner) {
        ScrollView s = new ScrollView(c);
        s.setFillViewport(true);
        s.setBackgroundColor(PAGE_BG);
        inner.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, Tokens.D.PAGE);
        inner.setPadding(p, dp(c, 6), p, dp(c, 20));
        s.addView(inner, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        s.setClipToPadding(false);
        return s;
    }

    public static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    // ===================== 文字 =====================

    public static TextView title(Context c, String text) {
        TextView t = tv(c, text, 22, TEXT_MAIN, true);
        t.setLetterSpacing(-0.01f);
        t.setPadding(0, dp(c, 2), 0, dp(c, 12));
        return t;
    }

    public static TextView sectionTitle(Context c, String text) {
        // 网页版的区块标题：品牌蓝 + 左侧深蓝竖条
        TextView t = tv(c, text, Tokens.T.BODY, BRAND, true);
        android.text.SpannableString s = new android.text.SpannableString("▍ " + text);
        s.setSpan(new android.text.style.ForegroundColorSpan(BRAND_DARK), 0, 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setText(s);
        t.setPadding(0, 0, 0, dp(c, 8));
        return t;
    }

    public static TextView hint(Context c, String text) {
        TextView t = tv(c, text, Tokens.T.CAPTION, TEXT_HINT, false);
        t.setLineSpacing(dp(c, 4), 1f);
        return t;
    }

    /** 首页大标题（27sp Bold），第二段染品牌色。 */
    public static TextView h1(Context c, String a, String accent, String b) {
        String all = a + accent + b;
        SpannableString s = new SpannableString(all);
        if (accent.length() > 0) {
            s.setSpan(new ForegroundColorSpan(BRAND), a.length(), a.length() + accent.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.T.TITLE);
        t.setTextColor(TEXT_MAIN);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(-0.015f);
        t.setLineSpacing(0, 1.25f);
        return t;
    }

    public static View divider(Context c) {
        View v = new View(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1));
        lp.topMargin = dp(c, 10);
        lp.bottomMargin = dp(c, 10);
        v.setLayoutParams(lp);
        v.setBackgroundColor(BORDER);
        return v;
    }

    public static View space(Context c, int h) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, h)));
        return v;
    }

    /** 横向间隔。 */
    public static View hspace(Context c, int w) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, w), 1));
        return v;
    }

    // ===================== 图标块 =====================

    /** 40dp 圆角图标底（Material 矢量图 + 品牌浅底）。 */
    public static View iconBox(Context c, int res, int sizeDp, int bg, float radiusDp) {
        LinearLayout box = new LinearLayout(c);
        box.setGravity(Gravity.CENTER);
        box.setBackground(shape(bg, radiusDp, c));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        box.addView(icon(c, res, Math.round(sizeDp * 0.5f), BRAND));
        return box;
    }

    // ===================== 输入 =====================

    /** M3 OutlinedBox 风格输入框：圆角 12，focus 描边变 Brand 2dp。 */
    public static EditText input(Context c, String value, int inputType) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.T.BODY);
        e.setTextColor(TEXT_MAIN);
        e.setHintTextColor(TEXT_HINT);
        e.setBackgroundResource(R.drawable.field_outline);
        e.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        e.setInputType(inputType);
        e.setMaxLines(1);
        e.setEllipsize(TextUtils.TruncateAt.END);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
        e.setSelectAllOnFocus(true);
        return e;
    }

    public static EditText numInput(Context c, String value) {
        return input(c, value, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                | InputType.TYPE_NUMBER_FLAG_SIGNED);
    }

    public static LinearLayout fieldRow(Context c, String label, String unit, EditText input) {
        return fieldRow(c, label, unit, (View) input);
    }

    /** 字段行通用版：右侧可以放输入框、开关等任意控件。 */
    public static LinearLayout fieldRow(Context c, String label, String unit, View control) {
        LinearLayout r = row(c);
        TextView l = tv(c, label, Tokens.T.BODY2, TEXT_SUB, false);
        l.setSingleLine(true);
        r.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.15f));
        r.addView(control, new LinearLayout.LayoutParams(0, dp(c, 42), 1f));
        if (unit != null && unit.length() > 0) {
            TextView u = tv(c, unit, Tokens.T.CAPTION, TEXT_HINT, false);
            u.setPadding(dp(c, 6), 0, 0, 0);
            r.addView(u);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 8);
        r.setLayoutParams(lp);
        return r;
    }

    public static LinearLayout fieldStack(Context c, String label, String hint, EditText input) {
        LinearLayout box = column(c);
        TextView l = tv(c, label, Tokens.T.BODY2, TEXT_SUB, false);
        l.setSingleLine(true);
        l.setPadding(0, 0, 0, dp(c, 4));
        box.addView(l);
        input.setHint(hint);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 46)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 10);
        box.setLayoutParams(lp);
        return box;
    }

    // ===================== 结果 =====================

    public static LinearLayout resultRow(Context c, String label, String value) {
        LinearLayout r = row(c);
        TextView l = tv(c, label, Tokens.T.BODY2, TEXT_SUB, false);
        TextView v = tv(c, value, Tokens.T.BODY, ACCENT, true);
        v.setGravity(Gravity.END);
        r.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 8);
        r.setLayoutParams(lp);
        return r;
    }

    /** 最终结果条：浅红底 + 红虚线框 + 红字加粗。 */
    public static TextView finalResult(Context c, String text) {
        TextView t = tv(c, text, Tokens.T.BODY, DANGER, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12));
        t.setBackground(strokeDash(0xFFFFF7F7, 13, 0xFFF3B4B4, 1.5f, c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, Tokens.D.GAP);
        t.setLayoutParams(lp);
        return t;
    }

    // ===================== 按钮 =====================

    /** MaterialButton：高 52dp、圆角 16、inset 0。 */
    public static MaterialButton button(Context c, String text, int bg) {
        MaterialButton b = new MaterialButton(c);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(bg == CARD_BG ? BRAND_DARK : Color.WHITE);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setLetterSpacing(0.02f);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(bg));
        b.setCornerRadius(dp(c, Tokens.R.SM));
        b.setInsetTop(0);
        b.setInsetBottom(0);
        b.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        b.setMinHeight(dp(c, 52));
        b.setGravity(Gravity.CENTER);
        b.setClickable(true);
        b.setAllCaps(false);
        return b;
    }

    /** 浅底次要按钮。 */
    public static MaterialButton buttonSoft(Context c, String text) {
        MaterialButton b = button(c, text, 0xFFF4F8FD);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.T.BODY2);
        b.setTextColor(BRAND);
        b.setStrokeColor(android.content.res.ColorStateList.valueOf(0xFFD6E2F0));
        b.setStrokeWidth(dp(c, 1));
        b.setMinHeight(dp(c, 44));
        return b;
    }

    /**
     * 耗时按钮的忙碌态（防重复点击 + 明确反馈）。
     *
     * <p>on=true：记原文案到 tag，文案改 runningText，禁用并压暗；
     * on=false：恢复原文案、重新可用。成功/失败的区分交给 toast/页面，
     * 这里只负责按钮本身。</p>
     */
    public static void busy(TextView btn, boolean on, String runningText) {
        if (on) {
            if (btn.getTag() == null) btn.setTag(btn.getText().toString());
            btn.setText(runningText);
            btn.setEnabled(false);
            btn.setAlpha(0.6f);
        } else {
            Object old = btn.getTag();
            if (old != null) btn.setText((String) old);
            else if (runningText != null) btn.setText(runningText);
            btn.setTag(null);
            btn.setEnabled(true);
            btn.setAlpha(1f);
        }
    }

    /** ExtendedFAB：「＋ 添加老师」，高 52dp 圆角 26。 */
    public static ExtendedFloatingActionButton fab(Context c, String text, View.OnClickListener click) {
        ExtendedFloatingActionButton f = new ExtendedFloatingActionButton(c);
        f.setText(text);
        f.setIcon(androidx.appcompat.content.res.AppCompatResources.getDrawable(c, R.drawable.ic_add));
        f.setIconTint(android.content.res.ColorStateList.valueOf(Color.WHITE));
        f.setTextColor(Color.WHITE);
        f.setBackgroundTintList(android.content.res.ColorStateList.valueOf(BRAND));
        f.setCornerRadius(dp(c, 26));
        f.setMinHeight(dp(c, 52));
        f.setTextSize(TypedValue.COMPLEX_UNIT_SP, Tokens.T.BODY);
        f.setClickable(true);
        if (click != null) {
            f.setOnClickListener(click);
            Tokens.ripple(f);
        }
        return f;
    }

    /** 文字按钮。 */
    public static TextView link(Context c, String text) {
        TextView t = tv(c, text, Tokens.T.CAPTION, BRAND, true);
        t.setClickable(true);
        return t;
    }

    /** 胶囊标签（主卡上的三个小标签）。 */
    public static TextView tag(Context c, String text, int bg, int fg) {
        TextView t = tv(c, text, Tokens.T.CAPTION, fg, false);
        t.setPadding(dp(c, 9), dp(c, 3), dp(c, 9), dp(c, 3));
        t.setBackground(shape(bg, 9, c));
        return t;
    }

    // ===================== 筛选 =====================

    public interface SegCb {
        void pick(int i);
    }

    public static interface ChipCb {
        void pick(int i);
    }

    /** 横滑 chips；单选。 */
    public static View chipRow(Context c, String[] items, int sel, final ChipCb cb) {
        final android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setClipToPadding(false);
        hs.setHorizontalFadingEdgeEnabled(true);
        hs.setFadingEdgeLength(dp(c, 22));
        final LinearLayout r = row(c);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView t = chip(c, items[i], i == sel);
            if (i > 0) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.leftMargin = dp(c, 8);
                t.setLayoutParams(lp);
            }
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cb != null) cb.pick(idx);
                }
            });
            r.addView(t);
        }
        hs.addView(r);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 12);
        hs.setLayoutParams(lp);
        hs.setPadding(0, 0, dp(c, 22), 0);
        // 重绘后把选中项滚回可见区域，避免点最后一个分类后又被弹回最左边
        if (sel > 0 && sel < r.getChildCount()) {
            hs.post(new Runnable() {
                @Override
                public void run() {
                    View pick = r.getChildAt(sel);
                    if (pick != null) hs.smoothScrollTo(Math.max(0, pick.getLeft() - dp(c, 16)), 0);
                }
            });
        }
        return hs;
    }

    public static TextView chip(Context c, String text, boolean on) {
        TextView t = tv(c, text, Tokens.T.BODY2, on ? Color.WHITE : TEXT_SUB, on);
        t.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        t.setBackground(on ? shape(BRAND, Tokens.R.SM, c) : stroke(CARD_BG, Tokens.R.SM, BORDER, 1, c));
        t.setClickable(true);
        Tokens.ripple(t);
        return t;
    }

    /**
     * 定宽 chips：一行铺满、每枚等分，适合固定几项的筛选项（老师评价排序这种）。
     * 不用横向滚动就不会有右边缘的渐隐遮罩压在最后一枚上。
     */
    public static View chipRowFill(Context c, String[] items, int sel, final ChipCb cb) {
        LinearLayout r = row(c);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView t = tv(c, items[i], 12.5f, i == sel ? Color.WHITE : TEXT_SUB, i == sel);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(dp(c, 2), dp(c, 9), dp(c, 2), dp(c, 9));
            t.setBackground(i == sel ? shape(BRAND, Tokens.R.SM, c)
                    : stroke(CARD_BG, Tokens.R.SM, BORDER, 1, c));
            t.setClickable(true);
            Tokens.ripple(t);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cb != null) cb.pick(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = dp(c, 6);
            r.addView(t, lp);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, 12);
        r.setLayoutParams(lp);
        return r;
    }

    /** 分段控件（老师 / 课程）。 */
    public static LinearLayout segment(Context c, String[] items, int sel, final SegCb cb) {
        LinearLayout box = row(c);
        box.setBackground(shape(BORDER, Tokens.R.PILL, c));
        int p = dp(c, 4);
        box.setPadding(p, p, p, p);
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView t = tv(c, items[i], Tokens.T.BODY2, i == sel ? BRAND : TEXT_SUB, i == sel);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(c, 9), 0, dp(c, 9));
            if (i == sel) {
                t.setBackground(shape(CARD_BG, Tokens.R.PILL, c));
                t.setElevation(dp(c, 1));
            }
            t.setClickable(true);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cb != null) cb.pick(idx);
                }
            });
            box.addView(t, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        return box;
    }

    // ===================== 底栏 =====================

    /** BottomNavigationView：首页 / 我的，高 72dp，选中态 Brand。 */
    public static View bottomBar(Context c, int sel, final ChipCb cb) {
        return bottomBar(c, new String[]{"首页", "我的"},
                new int[]{R.drawable.ic_home, R.drawable.ic_person}, sel, cb);
    }

    /** 通用悬浮胶囊底栏：任意个 tab（名字+图标），样式与主界面完全一致。 */
    public static View bottomBar(Context c, String[] names, int[] icons, int sel, final ChipCb cb) {
        BottomPill pill = new BottomPill(c);
        pill.init(sel, names, icons, cb);
        android.widget.FrameLayout wrap = new android.widget.FrameLayout(c);
        wrap.setBackgroundColor(Color.TRANSPARENT);
        wrap.setPadding(dp(c, 18), dp(c, 4), dp(c, 18), dp(c, 10));
        wrap.addView(pill, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        return wrap;
    }

    /** 悬浮胶囊底栏：白底大胶囊，里面「图标+文字」小 chip，选中实心品牌蓝胶囊。 */
    public static class BottomPill extends LinearLayout {
        private View[] chips = new View[0];
        private ImageView[] ics = new ImageView[0];
        private TextView[] txs = new TextView[0];
        private TextView[] badges = new TextView[0];
        private int sel = 0;
        private ChipCb cb;

        BottomPill(Context c) {
            super(c);
            setOrientation(LinearLayout.HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setBackground(stroke(Tokens.C.CARD, 26, Tokens.C.LINE, 1, c));
            setElevation(dp(c, 6));
            setPadding(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6));
        }

        void init(int sel0, final ChipCb cb) {
            init(sel0, new String[]{"首页", "我的"},
                    new int[]{R.drawable.ic_home, R.drawable.ic_person}, cb);
        }

        void init(int sel0, String[] names, int[] icons, final ChipCb cb) {
            this.cb = cb;
            this.sel = sel0;
            chips = new View[names.length];
            ics = new ImageView[names.length];
            txs = new TextView[names.length];
            badges = new TextView[names.length];
            for (int i = 0; i < names.length; i++) {
                LinearLayout chip = new LinearLayout(getContext());
                chip.setOrientation(LinearLayout.HORIZONTAL);
                chip.setGravity(Gravity.CENTER_VERTICAL);
                chip.setPadding(dp(getContext(), 15), dp(getContext(), 11), dp(getContext(), 15), dp(getContext(), 11));
                chip.setClickable(true);

                ImageView iv = icon(getContext(), icons[i], 18, Tokens.C.MUTED);
                ics[i] = iv;
                chip.addView(iv);
                TextView t = tv(getContext(), names[i], 12.5f, Tokens.C.MUTED, true);
                t.setPadding(dp(getContext(), 6), 0, 0, 0);
                txs[i] = t;
                chip.addView(t);

                // tab 右上角小红点（纯圆点不带数字）：chip 外包一层 FrameLayout，
                // 红点作为 overlay 钉在右上角——LinearLayout 子项 baseline 对齐 +
                // translationY 上浮会被裁一半，这个画法不裁
                final int idx = i;
                chip.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        // 自己先更新选中态再回调——回调方（如雨课堂 tab）不一定
                        // 会调 setSelected，之前只靠回调方同步，胶囊会停在旧 tab
                        if (sel != idx) {
                            sel = idx;
                            apply();
                        }
                        if (cb != null) cb.pick(idx);
                    }
                });

                android.widget.FrameLayout chipWrap = new android.widget.FrameLayout(getContext());
                chipWrap.addView(chip);
                TextView b = tv(getContext(), "", 10, Color.WHITE, true);
                b.setBackground(shape(0xFFE53E3E, 9, getContext()));
                b.setGravity(Gravity.CENTER);
                b.setVisibility(GONE);
                android.widget.FrameLayout.LayoutParams bp = new android.widget.FrameLayout.LayoutParams(
                        dp(getContext(), 9), dp(getContext(), 9),
                        Gravity.TOP | Gravity.END);
                bp.topMargin = dp(getContext(), 3);
                bp.rightMargin = dp(getContext(), 4);
                chipWrap.addView(b, bp);
                badges[i] = b;

                chips[i] = chipWrap;
                if (i > 0) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.leftMargin = dp(getContext(), 2);
                    addView(chipWrap, lp);
                } else {
                    addView(chipWrap);
                }
            }
            apply();
        }

        /** 选中状态切换（MainActivity.switchTab 会被调）。 */
        public void setSelected(int i) {
            if (i == sel) return;
            sel = i;
            apply();
        }

        /** tab 右上角红点：纯圆点不带数字，n>0 显示。 */
        public void setBadge(int i, int n) {
            if (badges == null || i < 0 || i >= badges.length || badges[i] == null) return;
            badges[i].setVisibility(n > 0 ? VISIBLE : GONE);
        }

        public int getSelected() {
            return sel;
        }

        private void apply() {
            for (int i = 0; i < chips.length; i++) {
                boolean on = i == sel;
                chips[i].setBackground(on ? shape(Tokens.C.BRAND, 18, getContext()) : null);
                ics[i].setColorFilter(on ? Color.WHITE : Tokens.C.MUTED);
                txs[i].setTextColor(on ? Color.WHITE : Tokens.C.MUTED);
            }
        }
    }

    // ===================== 门户卡 =====================

    /** 首页渐变主卡：唯一视觉焦点，渐变 + 阴影 + 极淡科技环装饰。 */
    public static android.widget.FrameLayout hero(Context c, int iconRes, String title, String sub,
                                    String[] tags, String goText, View.OnClickListener click) {
        return hero(c, iconRes, title, sub, tags, goText,
                new int[]{0xFF2F74BC, Tokens.C.BRAND_DARK, 0xFF153F6D}, click);
    }

    /** 指定渐变色的版本（雨课堂用青绿系）。 */
    public static android.widget.FrameLayout hero(Context c, int iconRes, String title, String sub,
                                    String[] tags, String goText, final int[] grad,
                                    View.OnClickListener click) {
        return buildHero(c, iconRes, title, sub, tags, goText, grad, false, click);
    }

    /**
     * 带品牌底色的真实 logo 版本：自己就有一块蓝色底，不再套白色半透明底框，
     * 直接按 38dp 原色显示（框大小不变，卡片排版完全一致）。
     */
    public static android.widget.FrameLayout heroLogo(Context c, int logoRes, String title, String sub,
                                    String[] tags, String goText, final int[] grad,
                                    View.OnClickListener click) {
        return buildHero(c, logoRes, title, sub, tags, goText, grad, true, click);
    }

    private static android.widget.FrameLayout buildHero(Context c, int iconRes, String title, String sub,
                                    String[] tags, String goText, final int[] grad, boolean logo,
                                    View.OnClickListener click) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, grad);
        g.setCornerRadius(dp(c, Tokens.R.HERO));

        // 外层 FrameLayout：渐变底 + 圆角裁切（环装饰超出圆角的部分被裁掉）
        android.widget.FrameLayout frame = new android.widget.FrameLayout(c);
        frame.setBackground(g);
        frame.setElevation(dp(c, 8));
        frame.setClipToOutline(true);

        // 科技感装饰：右上径向光晕 + 几道细环 + 亮点，压在渐变上不抢内容
        View deco = new View(c);
        deco.setBackground(new android.graphics.drawable.Drawable() {
            private final android.graphics.Paint p = new android.graphics.Paint(
                    android.graphics.Paint.ANTI_ALIAS_FLAG);

            @Override
            public void draw(android.graphics.Canvas canvas) {
                android.graphics.Rect b = getBounds();
                if (b.isEmpty()) return;
                float cx = b.right - dp(c, 26);
                float cy = -dp(c, 20);

                // 径向光晕：白 14% → 透明，半径 110dp
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setShader(new android.graphics.RadialGradient(
                        cx, cy, dp(c, 110),
                        new int[]{0x24FFFFFF, 0x00000000}, null,
                        android.graphics.Shader.TileMode.CLAMP));
                canvas.drawRect(b, p);
                p.setShader(null);

                // 三道同心细环
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(dp(c, 1.2f));
                p.setColor(0x16FFFFFF);
                canvas.drawCircle(cx, cy, dp(c, 66), p);
                canvas.drawCircle(cx, cy, dp(c, 46), p);
                canvas.drawCircle(cx, cy, dp(c, 92), p);

                // 环上的小亮点（像轨道上的星）
                p.setStyle(android.graphics.Paint.Style.FILL);
                p.setColor(0x4DFFFFFF);
                canvas.drawCircle(cx + dp(c, 46) * 0.707f, cy + dp(c, 46) * 0.707f,
                        dp(c, 2.2f), p);
                canvas.drawCircle(dp(c, 8), b.bottom + dp(c, 8), dp(c, 42), p);
            }

            @Override
            public void setAlpha(int a) {
            }

            @Override
            public void setColorFilter(android.graphics.ColorFilter cf) {
            }

            @Override
            public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }
        });
        frame.addView(deco, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout box = column(c);
        box.setPadding(dp(c, 20), dp(c, 18), dp(c, 20), dp(c, 16));
        if (click != null) {
            box.setClickable(true);
            box.setOnClickListener(click);
            Tokens.ripple(box);   // 主卡按下要有反馈，否则像图片
        }
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.TOP);

        LinearLayout top = row(c);
        top.addView(logo ? iconLogo(c, iconRes, 38) : iconBoxOnDark(c, iconRes, 38));
        LinearLayout col = column(c);
        TextView t = tv(c, title, 17.5f, Color.WHITE, true);
        t.setLetterSpacing(0.01f);
        col.addView(t);
        TextView s = tv(c, sub, Tokens.T.CAPTION, 0xE0FFFFFF, false);
        s.setPadding(0, dp(c, 3), 0, 0);
        col.addView(s);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(c, 10);
        top.addView(col, clp);
        box.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        View flex = new View(c);
        box.addView(flex, new LinearLayout.LayoutParams(1, 0, 1f));

        LinearLayout bottom = row(c);
        LinearLayout tagRow = row(c);
        if (tags != null) {
            for (int i = 0; i < tags.length; i++) {
                TextView tg = tag(c, tags[i], 0x2AFFFFFF, Color.WHITE);
                if (i > 0) {
                    LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tlp.leftMargin = dp(c, 6);
                    tg.setLayoutParams(tlp);
                }
                tagRow.addView(tg);
            }
        }
        bottom.addView(tagRow, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (goText != null) {
            // 白色小胶囊 + 深青字：科技感点缀，只在深色渐变底上出现
            TextView go = tv(c, goText, Tokens.T.CAPTION, 0xFF0891B2, true);
            go.setPadding(dp(c, 13), dp(c, 6), dp(c, 13), dp(c, 6));
            go.setBackground(shape(Color.WHITE, 14, c));
            bottom.addView(go);
        }
        box.addView(bottom, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        frame.addView(box, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return frame;
    }

    /** 深色底上的半透明图标块。 */
    static View iconBoxOnDark(Context c, int res, int sizeDp) {
        LinearLayout box = new LinearLayout(c);
        box.setGravity(Gravity.CENTER);
        box.setBackground(shape(0x2EFFFFFF, 12, c));
        box.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        box.addView(icon(c, res, Math.round(sizeDp * 0.5f), Color.WHITE));
        return box;
    }

    /** 自带底色的品牌 logo：原色、不垫白框、不染色，等比居中。 */
    static View iconLogo(Context c, int res, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return iv;
    }

    /** 首页双卡。 */
    public static LinearLayout miniCard(Context c, int iconRes, String title, String num,
                                        String unit, View.OnClickListener click) {
        return miniCard(c, iconRes, title, num, unit, BRAND, click);
    }

    public static LinearLayout miniCard(Context c, int iconRes, String title, String num,
                                        String unit, int accent, View.OnClickListener click) {
        return miniCard(c, iconRes, title, num, unit, accent, click, null);
    }

    /**
     * out 不为 null 时（长度 ≥2），把卡内「数字 / 单位」两个 TextView 递出去，
     * 调用方之后能就地刷新统计数字——不然卡片内容是构造时拷贝的字符串，
     * 外部拿引用更新的是孤立视图，屏幕上永远显示占位符（2.2.0 复核实锤过的坑）。
     */
    public static LinearLayout miniCard(Context c, int iconRes, String title, String num,
                                        String unit, int accent, View.OnClickListener click,
                                        TextView[] out) {
        return miniCard(c, iconRes, title, num, unit, accent, click, out, null);
    }

    /**
     * sub：卡片底部的一行小灰字（可空）。num 传空串时不出「数字行」，
     * 只剩标题 + 副标题（许愿盒那类纯文案卡用）。调用方可用 LayoutParams
     * 把卡撑高（默认 118dp 装不下副标题，带副标题建议 132dp）。
     */
    public static LinearLayout miniCard(Context c, int iconRes, String title, String num,
                                        String unit, int accent, View.OnClickListener click,
                                        TextView[] out, String sub) {
        return miniCard(c, iconRes, title, num, unit, accent, click, out, sub, false);
    }

    /**
     * rawIcon=true：位图原图标不做单色 tint（哈小工彩色 logo 用），显示 26dp。
     * tint 染色只适合矢量单色图；彩色位图会被 setColorFilter 染成一坨纯色。
     */
    public static LinearLayout miniCard(Context c, int iconRes, String title, String num,
                                        String unit, int accent, View.OnClickListener click,
                                        TextView[] out, String sub, boolean rawIcon) {
        LinearLayout l = column(c);
        // 方案A：淡色同系底 —— 大卡深渐变、小卡同主题色淡染（8% 底 + 25% 描边），视觉上是一家人
        l.setBackground(stroke((accent & 0x00FFFFFF) | 0x14000000, Tokens.R.CARD,
                (accent & 0x00FFFFFF) | 0x40000000, 1, c));
        l.setPadding(dp(c, 14), dp(c, 13), dp(c, 14), dp(c, 13));
        l.setClickable(true);
        l.setOnClickListener(click);
        Tokens.ripple(l);
        l.setElevation(dp(c, 3));

        // 图标放在强调色 10% 透明度的圆角底座上，标题同行右侧、垂直居中
        LinearLayout head = row(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout chip = row(c);
        chip.setGravity(Gravity.CENTER);
        int soft = (accent & 0x00FFFFFF) | 0x29000000;
        chip.setBackground(shape(soft, 10, c));
        chip.addView(icon(c, iconRes, rawIcon ? 26 : 19, rawIcon ? 0 : accent));
        head.addView(chip, new LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)));
        TextView t = tv(c, title, 16f, TEXT_MAIN, true);
        t.setLetterSpacing(0.005f);
        t.setPadding(dp(c, 9), 0, 0, 0);
        head.addView(t, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        l.addView(head);

        boolean hasNum = num != null && num.length() > 0;
        if (hasNum) {
            LinearLayout m = row(c);
            TextView v = tv(c, num, 18f, accent, true);
            m.addView(v);
            TextView u = tv(c, " " + unit, 12.5f, TEXT_HINT, false);
            m.addView(u);
            if (out != null && out.length >= 2) {
                out[0] = v;
                out[1] = u;
            }
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = dp(c, 3);
            l.addView(m, mlp);
        }
        if (sub != null && sub.length() > 0) {
            TextView sv = tv(c, sub, 12.5f, TEXT_HINT, false);
            int explicitLines = 1;
            for (int i = 0; i < sub.length(); i++) {
                if (sub.charAt(i) == '\n') explicitLines++;
            }
            sv.setMaxLines(explicitLines >= 3 ? 3 : 2);
            sv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sv.setPadding(0, dp(c, 5), 0, 0);
            l.addView(sv, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        l.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 118)));
        return l;
    }

    /** 64dp 列表行：40dp 图标底 + 标题 + 副标题（单行省略）+ 右侧 + ripple。 */
    /** 按学科取强调色：让列表不再一片蓝。 */
    public static int catColor(String cat) {
        if (cat == null) return 0xFF2B6CB0;
        if (cat.contains("力")) return 0xFF2B6CB0;   // 蓝
        if (cat.contains("电")) return 0xFFC05621;   // 橙
        if (cat.contains("光")) return 0xFF6B46C1;   // 紫
        if (cat.contains("热")) return 0xFFC53030;   // 红
        if (cat.contains("工具")) return 0xFF2F855A; // 绿
        return 0xFF2C7A7B;                           // 青
    }

    /** 把图标盒里的 ImageView 染成强调色。 */
    static void tintIcon(View box, int color) {
        if (!(box instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) box;
        for (int i = 0; i < g.getChildCount(); i++) {
            View ch = g.getChildAt(i);
            if (ch instanceof android.widget.ImageView) {
                ((android.widget.ImageView) ch).setColorFilter(color);
            }
        }
    }

    /** 由强调色生成很浅的底（12% 色 + 88% 白）。 */
    public static int soft(int color) {
        int r = (int) (((color >> 16) & 0xFF) * 0.12f + 255 * 0.88f);
        int g = (int) (((color >> 8) & 0xFF) * 0.12f + 255 * 0.88f);
        int b = (int) ((color & 0xFF) * 0.12f + 255 * 0.88f);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    public static LinearLayout rowItem(Context c, int iconRes, String title, String sub,
                                       View right, View.OnClickListener click) {
        return rowItem(c, iconRes, title, sub, right, BRAND, click);
    }

    public static LinearLayout rowItem(Context c, int iconRes, String title, String sub,
                                       View right, int accent, View.OnClickListener click) {
        View ib = iconBox(c, iconRes, 40, soft(accent), 12);
        tintIcon(ib, accent);
        return rowItemCustomIcon(c, ib, title, sub, right, click);
    }

    /** 自定义左侧视图（如老师头像）的行，其余布局同 rowItem。 */
    public static LinearLayout rowItemCustomIcon(Context c, View icon, String title, String sub,
                                                 View right, View.OnClickListener click) {
        LinearLayout r = row(c);
        r.setBackground(stroke(CARD_BG, Tokens.R.SM, BORDER, 1, c));
        r.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        r.setMinimumHeight(dp(c, Tokens.D.ITEM));
        r.setClickable(true);
        if (click != null) r.setOnClickListener(click);
        Tokens.ripple(r);

        r.addView(icon);

        LinearLayout tx = column(c);
        TextView t = tv(c, title, Tokens.T.BODY, TEXT_MAIN, true);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        tx.addView(t);
        if (sub != null && sub.length() > 0) {
            TextView s = tv(c, sub, Tokens.T.CAPTION, TEXT_HINT, false);
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            s.setPadding(0, dp(c, 2), 0, 0);
            tx.addView(s);
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(c, 12);
        tlp.rightMargin = dp(c, 8);
        r.addView(tx, tlp);

        if (right != null) {
            r.addView(right);
        } else {
            r.addView(icon(c, R.drawable.ic_chevron, 16, 0xFFC3CCDA));
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(c, 9);
        r.setLayoutParams(lp);
        return r;
    }

    // ===================== 星级 =====================

    /** 五星视图：矢量图标叠层，选中 #F6AD1F / 未选 #DDE3EC；支持半星（4.5 → 4 满 + 1 半）。 */
    public static View starView(Context c, double v, int sizeDp) {
        LinearLayout r = row(c);
        double rounded = Double.isNaN(v) ? 0 : Math.round(v * 2) / 2.0;
        int full = (int) Math.floor(rounded);
        full = Math.max(0, Math.min(5, full));
        boolean half = rounded - full >= 0.5 && full < 5;
        int px = dp(c, sizeDp);
        for (int i = 0; i < 5; i++) {
            FrameLayout cell = new FrameLayout(c);
            ImageView off = new ImageView(c);
            off.setImageResource(R.drawable.ic_star);
            off.setColorFilter(STAR_OFF);
            cell.addView(off, new FrameLayout.LayoutParams(px, px));

            ImageView on = new ImageView(c);
            on.setImageResource(R.drawable.ic_star);
            on.setColorFilter(STAR);
            cell.addView(on, new FrameLayout.LayoutParams(px, px));
            if (i < full) {
                // 整颗
            } else if (i == full && half) {
                // 只露左半颗：用裁剪而不是缩放，星星形状不变
                on.setClipBounds(new android.graphics.Rect(0, 0, px / 2, px));
            } else {
                on.setVisibility(View.INVISIBLE);
            }
            r.addView(cell, new LinearLayout.LayoutParams(px, px));
        }
        return r;
    }

    // ===================== 其他 =====================

    /** 骨架屏：一条灰块，带呼吸动画。 */
    public static View skeleton(Context c, int heightDp) {
        View v = new View(c);
        v.setBackground(shape(0xFFE9EEF5, 16, c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, heightDp));
        lp.bottomMargin = dp(c, 9);
        v.setLayoutParams(lp);
        v.setAlpha(0.9f);
        android.animation.ObjectAnimator a = android.animation.ObjectAnimator.ofFloat(v, "alpha", 0.45f, 0.95f);
        a.setDuration(900);
        a.setRepeatMode(android.animation.ObjectAnimator.REVERSE);
        a.setRepeatCount(android.animation.ObjectAnimator.INFINITE);
        a.start();
        return v;
    }

    /** 2dp 线性进度条（Brand）。 */
    public static View progress(Context c) {
        com.google.android.material.progressindicator.LinearProgressIndicator p =
                new com.google.android.material.progressindicator.LinearProgressIndicator(c);
        p.setTrackThickness(dp(c, 2));
        p.setIndicatorColor(BRAND);
        p.setTrackColor(0x00FFFFFF);
        p.setIndeterminate(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 2));
        lp.topMargin = dp(c, 8);
        lp.bottomMargin = dp(c, 8);
        p.setLayoutParams(lp);
        return p;
    }

    /**
     * 加载失败的卡片内容：一句人话 + 「重试」按钮。
     * 用在卡片/内容区里就地重试，用户不用退出页面再进。
     */
    public static LinearLayout failBox(Context c, String msg, final Runnable retry) {
        LinearLayout l = column(c);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, dp(c, 18), 0, dp(c, 6));

        TextView t = tv(c, "没加载出来", Tokens.T.BODY, TEXT_MAIN, true);
        t.setGravity(Gravity.CENTER);
        l.addView(t);

        TextView s = tv(c, msg == null || msg.length() == 0 ? "网络不太好，点下面的按钮再试一次" : msg,
                Tokens.T.CAPTION, TEXT_HINT, false);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, dp(c, 6), 0, 0);
        l.addView(s);

        if (retry != null) {
            TextView b = button(c, "重试", BRAND);
            b.setMinHeight(0);
            b.setPadding(dp(c, 26), 0, dp(c, 26), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 42));
            lp.topMargin = dp(c, 14);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            b.setLayoutParams(lp);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    retry.run();
                }
            });
            Tokens.ripple(b);
            l.addView(b);
        }
        return l;
    }

    /** 重试时的过渡态：一行灰字，避免点完没反应。 */
    public static void showLoading(ViewGroup host, Context c) {
        if (host == null) return;
        host.removeAllViews();
        TextView t = hint(c, "正在加载…");
        t.setPadding(0, dp(c, 18), 0, dp(c, 18));
        t.setGravity(Gravity.CENTER);
        host.addView(t);
    }

    /** 把失败态塞进某个容器（先清空），容器通常是卡片或列表 host。 */
    public static void showFail(final ViewGroup host, final Context c, String msg, final Runnable retry) {
        if (host == null) return;
        host.removeAllViews();
        host.addView(failBox(c, msg, new Runnable() {
            @Override
            public void run() {
                showLoading(host, c);
                if (retry != null) retry.run();
            }
        }));
    }

    /** 空状态（矢量图标，不再用 emoji）。 */
    public static LinearLayout empty(Context c, int iconRes, String title, String sub,
                                     String btnText, View.OnClickListener click) {
        LinearLayout l = column(c);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, dp(c, 60), 0, dp(c, 60));

        l.addView(icon(c, iconRes, 40, TEXT_HINT));

        TextView t = tv(c, title, Tokens.T.BODY, TEXT_MAIN, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(c, 12), 0, 0);
        l.addView(t);

        if (sub != null && sub.length() > 0) {
            TextView s = tv(c, sub, Tokens.T.CAPTION, TEXT_HINT, false);
            s.setGravity(Gravity.CENTER);
            s.setPadding(0, dp(c, 6), 0, 0);
            l.addView(s);
        }

        if (btnText != null && btnText.length() > 0) {
            TextView b = button(c, btnText, BRAND);
            b.setPadding(dp(c, 26), 0, dp(c, 26), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 44));
            lp.topMargin = dp(c, 18);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            b.setLayoutParams(lp);
            if (click != null) {
              b.setOnClickListener(click);
              Tokens.ripple(b);
          }
            l.addView(b);
        }
        return l;
    }

    /** Snackbar：圆角 12、底部 16dp。 */
    public static void toast(Context c, String msg) {
        toastAction(c, msg, null, null);
    }

    /** 复制到剪贴板；失败时用 Toast 兜底。 */
    public static void copy(Context c, String text) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager)
                    c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) {
                android.widget.Toast.makeText(c, "这台设备不支持复制", android.widget.Toast.LENGTH_SHORT).show();
                return;
            }
            cm.setPrimaryClip(android.content.ClipData.newPlainText("哈威工具箱", text));
            toast(c, "已复制");
        } catch (Exception e) {
            android.widget.Toast.makeText(c, "复制失败，请长按文字选择", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    /** 带一个操作按钮的 Snackbar，例如“已收起 1 项 / 撤销”。 */
    public static void toastAction(Context c, String msg, String action, final Runnable cb) {
        Activity a = act(c);
        View anchor = a != null
                ? a.getWindow().getDecorView().findViewById(android.R.id.content)
                : null;
        if (anchor == null) {
            android.widget.Toast.makeText(c, msg, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        Snackbar s = Snackbar.make(anchor, msg, cb == null ? Snackbar.LENGTH_SHORT : Snackbar.LENGTH_LONG);
        View v = s.getView();
        v.setBackgroundDrawable(shape(0xFF22314A, 12, c));
        TextView t = v.findViewById(com.google.android.material.R.id.snackbar_text);
        if (t != null) t.setTextColor(Color.WHITE);
        ViewGroup.LayoutParams raw = v.getLayoutParams();
          if (raw instanceof ViewGroup.MarginLayoutParams) {
              ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) raw;
              lp.leftMargin = dp(c, 16);
              lp.rightMargin = dp(c, 16);
              lp.bottomMargin = dp(c, 16);
          }
        if (action != null && cb != null) {
            s.setAction(action, new View.OnClickListener() {
                @Override
                public void onClick(View view) {
                    cb.run();
                }
            });
            s.setActionTextColor(Color.WHITE);
        }
        s.show();
    }

    /** 顶部状态栏留白（沉浸式时用）。 */
    public static int statusBar(Context c) {
        int id = c.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? c.getResources().getDimensionPixelSize(id) : dp(c, 24);
    }

    /** 页面底色铺满。 */
    public static void bg(View v) {
        v.setBackgroundColor(PAGE_BG);
    }

    public static Activity act(Context c) {
        return c instanceof Activity ? (Activity) c : null;
    }

    /**
     * 统一美化的弹窗：圆角白卡 + 标题 + 内容 + 底部按钮行（替代 AlertDialog.Builder 的老旧样式）。
     * styles：0=灰字软按钮，1=主题色实心按钮，2=红色软按钮。按钮 ≥3 个时竖排全宽。
     * 回调先自动 dismiss 再触发。某项传 null 表示纯关闭。
     */
    public static android.app.Dialog fancyDialog(Activity a, String title, View body,
            String[] labels, int[] styles, final View.OnClickListener[] cbs) {
        return fancyDialog(a, title, body, labels, styles, cbs, null);
    }

    /**
     * 带校验的弹窗：按钮回调返回 false 时弹窗不关闭，适合「保存前先检查输入」。
     * 回调在弹窗仍显示时执行；返回 true 或 null 才 dismiss。
     */
    public interface GuardedClick {
        boolean onClick(View v);
    }

    public static android.app.Dialog fancyDialog(Activity a, String title, View body,
            String[] labels, int[] styles, final GuardedClick[] cbs) {
        return fancyDialog(a, title, body, labels, styles, null, cbs);
    }

    private static android.app.Dialog fancyDialog(Activity a, String title, View body,
            String[] labels, int[] styles, final View.OnClickListener[] cbs,
            final GuardedClick[] guards) {
        final android.app.Dialog dlg = new android.app.Dialog(a);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        LinearLayout root = column(a);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFFFFFFF);
        g.setCornerRadius(dp(a, 22));
        g.setStroke(dp(a, 1), BORDER);
        root.setBackground(g);
        root.setClipToOutline(true);
        int pad = dp(a, 22);
        root.setPadding(pad, dp(a, 20), pad, dp(a, 16));

        TextView t = tv(a, title, 17f, TEXT_MAIN, true);
        root.addView(t);

        if (body != null) {
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = dp(a, 14);
            root.addView(body, blp);
        }

        boolean vertical = labels.length > 2;
        LinearLayout btns = vertical ? column(a) : row(a);
        if (!vertical) btns.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp2.topMargin = dp(a, 18);
        btns.setLayoutParams(blp2);

        for (int i = 0; i < labels.length; i++) {
            final View.OnClickListener cb = cbs == null ? null : cbs[i];
            final GuardedClick guard = guards == null ? null : guards[i];
            TextView btn;
            if (styles[i] == 1) {
                btn = button(a, labels[i], BRAND);
                btn.setGravity(Gravity.CENTER);
            } else {
                btn = buttonSoft(a, labels[i]);
                if (styles[i] == 2) btn.setTextColor(0xFFC53030);
                btn.setGravity(Gravity.CENTER);
                btn.setPadding(dp(a, 18), dp(a, 12), dp(a, 18), dp(a, 12));
            }
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (guards != null) {
                        // 校验型：先让业务代码检查，false 就保持弹窗不关
                        boolean close = guard == null || guard.onClick(v);
                        if (close && dlg.isShowing()) dlg.dismiss();
                        return;
                    }
                    if (dlg.isShowing()) dlg.dismiss();
                    if (cb != null) cb.onClick(v);
                }
            });
            if (vertical) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        styles[i] == 1 ? dp(a, 44) : ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.topMargin = dp(a, 10);
                btns.addView(btn, lp);
            } else if (styles[i] == 1) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(a, 42));
                lp.leftMargin = dp(a, 10);
                btns.addView(btn, lp);
            } else {
                btns.addView(btn);
            }
        }
        root.addView(btns);

        dlg.setContentView(root);
        dlg.show();
        android.view.Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            win.setGravity(Gravity.CENTER);
            win.setLayout((int) (a.getResources().getDisplayMetrics().widthPixels * 0.88f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return dlg;
    }

    /**
     * 下载进度弹窗：与全 App 一致的圆角白卡 —— 图标 + 标题 + 文件名 + 圆角进度条
     * + 左侧百分比 / 右侧已下载大小。不可取消（下载中关掉会留下半截文件）。
     *
     * <p>用返回的 {@link Dlg#set} 更新进度（主线程调用）。</p>
     */
    public static Dlg progress(Activity a, String title, String fileName) {
        final android.app.Dialog dlg = new android.app.Dialog(a);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dlg.setCancelable(false);

        LinearLayout root = column(a);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(a, Tokens.R.PILL));
        bg.setStroke(dp(a, 1), BORDER);
        root.setBackground(bg);
        root.setClipToOutline(true);
        root.setPadding(dp(a, 20), dp(a, 20), dp(a, 20), dp(a, 18));

        // 头：图标块 + 标题 / 文件名
        LinearLayout head = row(a);
        head.addView(iconBox(a, R.drawable.ic_download, 44, BRAND_SOFT, 14));
        LinearLayout texts = column(a);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(a, 13);
        texts.setLayoutParams(tlp);
        texts.addView(tv(a, title, 15.5f, TEXT_MAIN, true));
        TextView sub = tv(a, fileName, Tokens.T.CAPTION, TEXT_HINT, false);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(a, 3);
        texts.addView(sub, slp);
        head.addView(texts);
        root.addView(head);

        // 圆角细进度条
        android.widget.ProgressBar bar = new android.widget.ProgressBar(a, null,
                android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress(0);
        bar.setProgressDrawable(barDrawable(a));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 7));
        plp.topMargin = dp(a, 18);
        root.addView(bar, plp);

        // 底：百分比 + 已下载 / 总大小
        LinearLayout foot = row(a);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(a, 9);
        foot.setLayoutParams(flp);
        TextView pct = tv(a, "0%", 12f, BRAND, true);
        TextView size = tv(a, "正在连接…", 12f, TEXT_HINT, false);
        size.setGravity(Gravity.END);
        foot.addView(pct);
        foot.addView(size, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(foot);

        dlg.setContentView(root);
        dlg.show();
        android.view.Window win = dlg.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            win.setGravity(Gravity.CENTER);
            win.setLayout((int) (a.getResources().getDisplayMetrics().widthPixels * 0.84f),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        return new Dlg(dlg, bar, pct, size);
    }

    /** 细圆角进度条：浅灰轨道 + 品牌蓝填充。 */
    private static android.graphics.drawable.Drawable barDrawable(Context c) {
        GradientDrawable track = shape(0xFFE9EFF7, 4, c);
        GradientDrawable fill = shape(BRAND, 4, c);
        android.graphics.drawable.ClipDrawable clip = new android.graphics.drawable.ClipDrawable(
                fill, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{track, clip});
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.progress);
        return ld;
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024L * 1024L) return String.format(java.util.Locale.US, "%.0f KB", b / 1024.0);
        return String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0);
    }

    /** 进度弹窗把手：更新进度 / 关闭。 */
    public static class Dlg {
        private final android.app.Dialog dialog;
        private final android.widget.ProgressBar bar;
        private final TextView pctTv;
        private final TextView sizeTv;

        Dlg(android.app.Dialog d, android.widget.ProgressBar b, TextView p, TextView s) {
            dialog = d;
            bar = b;
            pctTv = p;
            sizeTv = s;
        }

        /** done/total 字节数；total<=0 表示服务器没给长度，只显示已下载量。 */
        public void set(long done, long total) {
            if (total > 0) {
                long per = Math.min(100, done * 100 / total);
                bar.setProgress((int) Math.min(1000, done * 1000 / total));
                pctTv.setText(per + "%");
                sizeTv.setText(size(done) + " / " + size(total));
            } else {
                bar.setProgress(0);
                pctTv.setText("下载中");
                sizeTv.setText("已下载 " + size(done));
            }
        }

        public boolean isShowing() {
            return dialog.isShowing();
        }

        public void dismiss() {
            try {
                dialog.dismiss();
            } catch (Exception ignored) {
            }
        }
    }

    /** 昵称首字：按码点取，emoji 这种代理对不会被截成半个乱码。 */
    public static String firstChar(String n) {
        if (n == null || n.length() == 0) return "?";
        int cp = n.codePointAt(0);
        return new String(Character.toChars(cp));
    }

    /** 确认弹窗（fancyDialog 样式）：取消 + 红色确认按钮。确认后（弹窗已关）回调 onOk。 */
    public static void confirm(Activity a, String title, String msg,
                               String okLabel, final Runnable onOk) {
        fancyDialog(a, title, tv(a, msg, 13.5f, TEXT_SUB, false),
                new String[]{"取消", okLabel}, new int[]{0, 2},
                new View.OnClickListener[]{null, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (onOk != null) onOk.run();
                    }
                }});
    }
}
