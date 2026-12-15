package dev.jumaoqaq.toolbox.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.TextPaint;

import java.util.HashMap;
import java.util.Map;

/** 把 {@link Tex} 排好的盒子画到 Canvas 上，并提供基于 Paint 的字体度量。 */
public class TexPaint {

    /** 公式颜色，绘制前统一刷。 */
    public static int COLOR = 0xFF2D3748;

    private static final Map<String, TextPaint> CACHE = new HashMap<String, TextPaint>();
    private static Paint FILL, STROKE;

    /** 首次使用前把度量装进 Tex。 */
    public static void init() {
        if (Tex.M == null) Tex.M = new Measure();
    }

    public static class Measure implements Tex.Measurer {
        @Override
        public float width(String s, float size, boolean italic, boolean cjk, boolean bold) {
            return font(size, italic, cjk, bold).measureText(s);
        }

        @Override
        public float ascent(float size, boolean cjk, boolean bold) {
            Paint.FontMetrics fm = font(size, false, cjk, bold).getFontMetrics();
            return -fm.ascent;
        }

        @Override
        public float descent(float size, boolean cjk, boolean bold) {
            Paint.FontMetrics fm = font(size, false, cjk, bold).getFontMetrics();
            return fm.descent;
        }
    }

    static TextPaint font(float size, boolean italic, boolean cjk, boolean bold) {
        int style;
        if (bold && italic && !cjk) style = Typeface.BOLD_ITALIC;
        else if (bold) style = Typeface.BOLD;
        else if (italic && !cjk) style = Typeface.ITALIC;
        else style = Typeface.NORMAL;
        String key = Math.round(size * 64f) + (cjk ? "c" : (italic ? "i" : "n"))
                + (bold ? "b" : "");
        TextPaint p = CACHE.get(key);
        if (p == null) {
            p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            p.setTextSize(size);
            p.setTypeface(Typeface.create(cjk ? Typeface.DEFAULT : Typeface.SERIF, style));
            p.setSubpixelText(true);
            CACHE.put(key, p);
        }
        p.setColor(COLOR);
        return p;
    }

    static Paint fill() {
        if (FILL == null) {
            FILL = new Paint(Paint.ANTI_ALIAS_FLAG);
            FILL.setStyle(Paint.Style.FILL);
        }
        FILL.setColor(COLOR);
        return FILL;
    }

    static Paint stroke(float w) {
        if (STROKE == null) {
            STROKE = new Paint(Paint.ANTI_ALIAS_FLAG);
            STROKE.setStyle(Paint.Style.STROKE);
            STROKE.setStrokeCap(Paint.Cap.ROUND);
            STROKE.setStrokeJoin(Paint.Join.ROUND);
        }
        STROKE.setStrokeWidth(w);
        STROKE.setColor(COLOR);
        return STROKE;
    }

    // ===================== 绘制 =====================

    public static void draw(Canvas c, Tex.Box b, float x, float base) {
        if (b == null) return;

        if (b instanceof Tex.Glyph) {
            Tex.Glyph g = (Tex.Glyph) b;
            c.drawText(g.s, x, base, font(g.size, g.italic, g.cjk, g.bold));
            return;
        }

        if (b instanceof Tex.HBox) {
            Tex.HBox h = (Tex.HBox) b;
            float xx = x;
            for (int i = 0; i < h.kids.size(); i++) {
                Tex.Box k = h.kids.get(i);
                draw(c, k, xx, base);
                xx += k.w;
            }
            return;
        }

        if (b instanceof Tex.Space) return;

        if (b instanceof Tex.Frac) {
            Tex.Frac f = (Tex.Frac) b;
            float pad = f.em * 0.10f;
            draw(c, f.num, x + pad + f.numX, base + f.numBase);
            draw(c, f.den, x + pad + f.denX, base + f.denBase);
            float y = base - f.axis;
            c.drawRect(x + f.em * 0.03f, y - f.th / 2f,
                    x + f.w - f.em * 0.03f, y + f.th / 2f, fill());
            return;
        }

        if (b instanceof Tex.Sqrt) {
            Tex.Sqrt s = (Tex.Sqrt) b;
            float top = base - s.asc;
            float bot = base + s.desc;
            Path p = new Path();
            p.moveTo(x + s.em * 0.05f, base - s.asc * 0.50f);
            p.lineTo(x + s.symW * 0.34f, base - s.asc * 0.42f);
            p.lineTo(x + s.symW * 0.62f, bot);
            p.lineTo(x + s.symW, top + s.th);
            c.drawPath(p, stroke(s.th));
            c.drawRect(x + s.symW * 0.90f, top, x + s.w, top + s.th, fill());
            draw(c, s.body, x + s.symW + s.em * 0.04f, base);
            return;
        }

        if (b instanceof Tex.Script) {
            Tex.Script t = (Tex.Script) b;
            draw(c, t.base, x, base);
            if (t.sup != null) draw(c, t.sup, x + t.scX, base + t.supBase);
            if (t.sub != null) draw(c, t.sub, x + t.scX, base + t.subBase);
            return;
        }

        if (b instanceof Tex.Paren) {
            Tex.Paren p = (Tex.Paren) b;
            if (p.tall) {
                if (!".".equals(p.open)) {
                    bracket(c, x, base, p.ow, p.asc, p.desc, p.th, p.open, true);
                }
                if (!".".equals(p.close)) {
                    bracket(c, x + p.ow + p.body.w, base, p.cw, p.asc, p.desc, p.th, p.close, false);
                }
            } else {
                TextPaint tp = font(p.em, false, false, false);
                if (!".".equals(p.open)) c.drawText(p.open, x + p.em * 0.015f, base, tp);
                if (!".".equals(p.close)) {
                    c.drawText(p.close, x + p.ow + p.body.w + p.em * 0.015f, base, tp);
                }
            }
            draw(c, p.body, x + p.ow, base);
            return;
        }

        if (b instanceof Tex.Bar) {
            Tex.Bar bar = (Tex.Bar) b;
            draw(c, bar.body, x, base);
            float y = base - bar.asc;
            c.drawRect(x + bar.em * 0.02f, y,
                    x + bar.w - bar.em * 0.02f, y + bar.th, fill());
        }
    }

    /** 可伸缩括号 / 方括号 / 竖线。 */
    private static void bracket(Canvas c, float x, float base, float w,
                                float asc, float desc, float th, String d, boolean left) {
        float top = base - asc;
        float bot = base + desc;
        float h = asc + desc;

        if ("|".equals(d)) {
            float cx = x + w / 2f;
            c.drawRect(cx - th / 2f, top, cx + th / 2f, bot, fill());
            return;
        }

        float inner = left ? x + th / 2f : x + w - th / 2f;
        float outer = left ? x + w : x;

        Path p = new Path();
        if ("[".equals(d) || "]".equals(d)) {
            p.moveTo(outer, top + th / 2f);
            p.lineTo(inner, top + th / 2f);
            p.lineTo(inner, bot - th / 2f);
            p.lineTo(outer, bot - th / 2f);
            c.drawPath(p, stroke(th));
            return;
        }

        float curve = Math.min(h * 0.26f, w * 1.5f);
        p.moveTo(outer, top);
        p.quadTo(inner, top + curve * 0.15f, inner, top + curve);
        p.lineTo(inner, bot - curve);
        p.quadTo(inner, bot - curve * 0.15f, outer, bot);
        c.drawPath(p, stroke(th));
    }
}
