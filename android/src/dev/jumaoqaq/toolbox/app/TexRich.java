package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

import java.util.ArrayList;
import java.util.List;

/**
 * 文字与公式混排的 View。
 *
 * <p>用 {@code $...$} 包起来的片段按 LaTeX 排版（分式、根号、上下标都会真正画出来），
 * 其余按普通文本画；{@code \n} 强制换行，超宽的行自动折行。
 *
 * <p>公式比一行还宽时，以前是一路等比缩小塞进一行——缩到 0.3 倍基本就看不清了，
 * 用户的感觉就是「显示不全」。现在改成：能缩到 {@link #MIN_SHRINK} 以上才缩，
 * 再长的公式不缩，单独占一整行，这一行可以左右滑（行底有滚动条，两端有淡出），
 * 竖着滑仍然交给外面的 ScrollView。
 */
public class TexRich extends View {

    /** 允许自动缩小的下限；比这更宽就改横向滑动，不硬缩。 */
    private static final float MIN_SHRINK = 0.82f;
    /** 两侧淡出的宽度。 */
    private static final float FADE_DP = 22f;

    static class Tok {
        String text;
        String tex;
        Tex.Box math;
        float w, asc, desc;
        boolean br;
    }

    static class Row {
        final List<Tok> toks = new ArrayList<Tok>();
        float w, asc, desc;
        /** 整行比可视宽度还宽：这一行可以左右滑。 */
        boolean over;
        /** 横向滚动偏移。 */
        float off;
    }

    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fade = new Paint();
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float size;
    private final float lineGap;
    private final int color;
    private final int slop;
    private final float fadeW;

    private String src = "";
    private final List<Tok> toks = new ArrayList<Tok>();
    private final List<Row> rows = new ArrayList<Row>();
    private float laidWidth = -1;
    private float availW = 0;

    // ---- 横滑手势 ----
    private int dragRow = -1;
    private int dragState;      // 0 还没定方向，1 横向，2 让给父容器
    private float downX, downY, lastX;

    // ---- 淡出用的缓存 ----
    private Drawable fadeBgRef;
    private int fadeBg = -1;
    private Shader fadeLeft, fadeRight;

    public TexRich(Context c, float sp, int color) {
        super(c);
        TexPaint.init();
        this.color = color;
        tp.setColor(color);
        tp.setSubpixelText(true);
        tp.setTypeface(Typeface.DEFAULT);
        size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp,
                c.getResources().getDisplayMetrics());
        tp.setTextSize(size);
        lineGap = size * 0.68f;
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        fadeW = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, FADE_DP,
                c.getResources().getDisplayMetrics());
    }

    public void setSource(String s) {
        String v = s == null ? "" : s;
        if (v.equals(src)) return;
        src = v;
        tokenize();
        laidWidth = -1;
        requestLayout();
        invalidate();
    }

    /** 当前内容，用来跳过重复排版。 */
    public String source() {
        return src;
    }

    public boolean hasContent() {
        return src.length() > 0;
    }

    public float fontSize() {
        return size;
    }

    // ===================== 拆词 =====================

    private void tokenize() {
        toks.clear();
        StringBuilder buf = new StringBuilder();
        int i = 0, n = src.length();
        while (i < n) {
            char c = src.charAt(i);
            if (c == '$') {
                int j = src.indexOf('$', i + 1);
                if (j < 0) {
                    buf.append(src.substring(i));
                    i = n;
                    break;
                }
                flush(buf);
                String tex = src.substring(i + 1, j);
                Tok t = new Tok();
                t.tex = tex;
                t.math = safe(tex, size);
                if (t.math != null) {
                    t.w = t.math.w;
                    t.asc = t.math.asc;
                    t.desc = t.math.desc;
                } else {
                    t.text = tex;
                    measureText(t);
                }
                toks.add(t);
                i = j + 1;
            } else {
                buf.append(c);
                i++;
            }
        }
        flush(buf);
    }

    private void flush(StringBuilder buf) {
        if (buf.length() == 0) return;
        String s = buf.toString();
        buf.setLength(0);
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '\n') {
                Tok t = new Tok();
                t.br = true;
                t.asc = size * 0.72f;
                toks.add(t);
                i++;
                continue;
            }
            int j;
            if (c == ' ') {
                j = i + 1;
            } else if (Tex.cjk(c)) {
                j = i + 1;
            } else {
                j = i;
                while (j < n && !Tex.cjk(s.charAt(j)) && s.charAt(j) != ' '
                        && s.charAt(j) != '\n') {
                    j++;
                }
                if (j == i) j = i + 1;
            }
            Tok t = new Tok();
            t.text = s.substring(i, j);
            measureText(t);
            toks.add(t);
            i = j;
        }
    }

    private void measureText(Tok t) {
        t.w = tp.measureText(t.text);
        Paint.FontMetrics fm = tp.getFontMetrics();
        t.asc = -fm.ascent;
        t.desc = fm.descent;
    }

    private Tex.Box safe(String tex, float em) {
        try {
            return Tex.box(tex, em);
        } catch (Throwable e) {
            return null;
        }
    }

    // ===================== 排版 =====================

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int wMode = MeasureSpec.getMode(wSpec);
        int wSize = MeasureSpec.getSize(wSpec);
        float avail;
        if (wMode == MeasureSpec.UNSPECIFIED) {
            avail = Math.max(1f, widest());
        } else {
            avail = wSize - getPaddingLeft() - getPaddingRight();
            if (avail < 1f) avail = 1f;
        }
        if (Math.abs(avail - laidWidth) > 0.5f) {
            laidWidth = avail;
            layout(avail);
        }
        availW = avail;
        float h = getPaddingTop() + getPaddingBottom();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            h += r.asc + r.desc + lineGap;
        }
        int width = wMode == MeasureSpec.UNSPECIFIED
                ? (int) Math.ceil(widest()) + getPaddingLeft() + getPaddingRight()
                : wSize;
        setMeasuredDimension(width, Math.max(1, (int) Math.ceil(h)));
    }

    private float widest() {
        float m = 0;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).w > m) m = rows.get(i).w;
        }
        if (m > 0) return m;
        float w = 0;
        for (int i = 0; i < toks.size(); i++) {
            Tok t = toks.get(i);
            if (t.w > m) m = t.w;
            w += t.w;
        }
        return Math.max(m, w);
    }

    private void layout(float avail) {
        rows.clear();
        Row cur = new Row();
        for (int k = 0; k < toks.size(); k++) {
            Tok t = toks.get(k);
            if (t.br) {
                rows.add(cur);
                cur = new Row();
                continue;
            }
            Tok use = t;
            boolean wide = t.w > avail + 0.5f;
            if (wide && t.math != null) {
                // 先试着等比缩小；只缩一点点还能读，缩太多不如让它滑
                float ratio = avail / t.w * 0.96f;
                if (ratio >= MIN_SHRINK) {
                    Tex.Box small = safe(t.tex, size * ratio);
                    if (small != null) {
                        use = new Tok();
                        use.tex = t.tex;
                        use.math = small;
                        use.w = small.w;
                        use.asc = small.asc;
                        use.desc = small.desc;
                        wide = false;
                    }
                }
            }
            if (wide) {
                // 太长：不硬缩，自己占满一整行，允许左右滑
                if (!cur.toks.isEmpty()) {
                    rows.add(cur);
                    cur = new Row();
                }
                cur.toks.add(use);
                cur.w = use.w;
                cur.asc = use.asc;
                cur.desc = use.desc;
                rows.add(cur);
                cur = new Row();
                continue;
            }
            if (!cur.toks.isEmpty() && cur.w + use.w > avail) {
                rows.add(cur);
                cur = new Row();
                if (" ".equals(use.text)) continue;
            }
            cur.toks.add(use);
            cur.w += use.w;
            if (use.asc > cur.asc) cur.asc = use.asc;
            if (use.desc > cur.desc) cur.desc = use.desc;
        }
        if (!cur.toks.isEmpty()) rows.add(cur);

        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            r.over = r.w > avail + 0.5f;
            float max = Math.max(0f, r.w - avail);
            if (r.off > max) r.off = max;
            if (r.off < 0f) r.off = 0f;
            if (!r.over) r.off = 0f;
        }
        if (dragRow >= rows.size()) {
            dragRow = -1;
            dragState = 0;
        }
    }

    // ===================== 绘制 =====================

    @Override
    protected void onDraw(Canvas c) {
        TexPaint.COLOR = color;
        tp.setColor(color);
        float y = getPaddingTop();
        float pl = getPaddingLeft();
        float right = pl + availW;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            float top = y;
            float bottom = y + r.asc + r.desc;
            float base = y + r.asc;

            int save = c.save();
            c.clipRect(pl, top, right, bottom + lineGap * 0.5f);
            float x = pl - r.off;
            for (int k = 0; k < r.toks.size(); k++) {
                Tok t = r.toks.get(k);
                if (t.math != null) {
                    TexPaint.draw(c, t.math, x, base);
                } else if (t.text != null) {
                    c.drawText(t.text, x, base, tp);
                }
                x += t.w;
            }
            c.restoreToCount(save);

            if (r.over) drawEdgeFade(c, r, top, bottom, right);
            if (r.over) drawScrollBar(c, r, bottom, right);

            y += r.asc + r.desc + lineGap;
        }
    }

    /** 左右两侧的淡出，提示「这边还有内容」。 */
    private void drawEdgeFade(Canvas c, Row r, float top, float bottom, float right) {
        float max = Math.max(0f, r.w - availW);
        if (max <= 1f) return;
        float pl = getPaddingLeft();
        float w = Math.min(fadeW, availW * 0.35f);
        ensureFade(right);
        if (r.off > 1f) {
            fade.setShader(fadeLeft);
            c.drawRect(pl, top, pl + w, bottom, fade);
        }
        if (r.off < max - 1f) {
            fade.setShader(fadeRight);
            c.drawRect(right - w, top, right, bottom, fade);
        }
        fade.setShader(null);
    }

    private void ensureFade(float right) {
        Drawable d = getBackground();
        int bg;
        if (d instanceof ColorDrawable) {
            bg = ((ColorDrawable) d).getColor();
        } else {
            bg = 0xFFFFFFFF;
        }
        if (d == fadeBgRef && bg == fadeBg) return;
        fadeBgRef = d;
        fadeBg = bg;
        float pl = getPaddingLeft();
        float w = Math.min(fadeW, availW * 0.35f);
        fadeLeft = new LinearGradient(pl, 0, pl + w, 0,
                new int[]{bg, bg & 0x00FFFFFF}, null, Shader.TileMode.CLAMP);
        fadeRight = new LinearGradient(right - w, 0, right, 0,
                new int[]{bg & 0x00FFFFFF, bg}, null, Shader.TileMode.CLAMP);
    }

    /** 行底的细滚动条：长度按可视比例，位置跟着偏移走。 */
    private void drawScrollBar(Canvas c, Row r, float bottom, float right) {
        float max = Math.max(0f, r.w - availW);
        if (max <= 1f) return;
        float pl = getPaddingLeft();
        float h = Math.max(2f, size * 0.16f);
        float thumbW = Math.max(availW * 0.12f, availW * (availW / r.w));
        if (thumbW > availW) thumbW = availW;
        float t = max > 0f ? r.off / max : 0f;
        float bx = pl + (availW - thumbW) * t;
        float by = bottom + Math.max(1f, lineGap - h) * 0.5f;
        bar.setColor(0x14000000);
        c.drawRoundRect(pl, by, right, by + h, h / 2f, h / 2f, bar);
        bar.setColor(0x4D000000);
        c.drawRoundRect(bx, by, bx + thumbW, by + h, h / 2f, h / 2f, bar);
    }

    // ===================== 横滑手势 =====================

    private int rowAt(float y) {
        float t = getPaddingTop();
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            float h = r.asc + r.desc;
            if (y >= t - lineGap * 0.5f && y <= t + h + lineGap * 0.5f) return i;
            t += h + lineGap;
        }
        return -1;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                int ri = rowAt(e.getY());
                if (ri < 0) return false;
                Row r = rows.get(ri);
                if (!r.over || r.w - availW < slop) return false;
                dragRow = ri;
                dragState = 0;
                downX = lastX = e.getX();
                downY = e.getY();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (dragRow < 0) return false;
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (dragState == 0) {
                    if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                        dragState = 1;
                        ViewParent p = getParent();
                        if (p != null) p.requestDisallowInterceptTouchEvent(true);
                    } else if (Math.abs(dy) > slop) {
                        // 竖着滑就让给外面的 ScrollView
                        dragState = 2;
                        dragRow = -1;
                        ViewParent p = getParent();
                        if (p != null) p.requestDisallowInterceptTouchEvent(false);
                        return false;
                    }
                }
                if (dragState == 1 && dragRow >= 0) {
                    Row r = rows.get(dragRow);
                    float max = Math.max(0f, r.w - availW);
                    float want = r.off - (e.getX() - lastX);
                    if (want < 0f) want = 0f;
                    if (want > max) want = max;
                    if (want != r.off) {
                        r.off = want;
                        invalidate();
                    }
                    lastX = e.getX();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                ViewParent p = getParent();
                if (p != null) p.requestDisallowInterceptTouchEvent(false);
                dragRow = -1;
                dragState = 0;
                return true;
            }
            default:
                return super.onTouchEvent(e);
        }
    }
}
