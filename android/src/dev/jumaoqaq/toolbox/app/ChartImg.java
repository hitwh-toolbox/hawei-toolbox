package dev.jumaoqaq.toolbox.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;

import java.util.List;

/**
 * 把一张 {@link ExpDef.ChartDef} 单独画成 1600 px 宽的打印图（导出 A4 用）。
 *
 * <p>和屏幕上那个 {@link LineChart} 是两个东西：屏幕上只管画得清楚、能看趋势；
 * 打印图要有标题、坐标轴名、图例、拟合方程，字号按 7.85 cm 印出来还看得清。
 * 版式照网页端导出的那张图，两端打出来长得一样。</p>
 */
public final class ChartImg {

    /** 输出宽高（px）。1600 px 印成 7.85 cm ≈ 518 dpi，字号按 pt 换算过。 */
    public static final int W = 1600;
    public static final int H = 1030;

    /** 曲线配色：第一条蓝、第二条红（拟合直线），和网页端一致。 */
    private static final int[] COLORS = {
            0xFF2B6CB0, 0xFFC53030, 0xFF38A169, 0xFF805AD5, 0xFFD53F8C, 0xFF2C7A7B,
    };

    private static final int INK = 0xFF1A202C;
    private static final int INK2 = 0xFF4A5568;
    private static final int GRID = 0xFFEDF2F7;
    private static final int MUTED = 0xFF718096;

    private ChartImg() {
    }

    public static Bitmap draw(ExpDef.ChartDef cd) {
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        cv.drawColor(Color.WHITE);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);

        final float padL = 175, padR = 80, padT = 170, padB = 240;
        final float plotW = W - padL - padR;
        final float plotH = H - padT - padB;
        final float x0 = padL, y0 = padT, x1 = padL + plotW, y1 = padT + plotH;

        // ---- 标题 ----
        if (cd.title != null && cd.title.length() > 0) {
            t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            t.setTextSize(56);
            t.setColor(INK);
            t.setTextAlign(Paint.Align.CENTER);
            cv.drawText(cd.title, W / 2f, 104, t);
        }

        // ---- 求范围 ----
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        int n = 0;
        for (int i = 0; i < cd.series.size(); i++) {
            List<double[]> pts = cd.series.get(i).pts;
            for (int k = 0; k < pts.size(); k++) {
                double[] q = pts.get(k);
                if (Double.isNaN(q[0]) || Double.isNaN(q[1])) continue;
                minX = Math.min(minX, q[0]);
                maxX = Math.max(maxX, q[0]);
                minY = Math.min(minY, q[1]);
                maxY = Math.max(maxY, q[1]);
                n++;
            }
        }
        if (n == 0) {
            t.setTypeface(Typeface.DEFAULT);
            t.setTextSize(44);
            t.setColor(MUTED);
            t.setTextAlign(Paint.Align.CENTER);
            cv.drawText("暂无数据", W / 2f, H / 2f, t);
            return bmp;
        }
        if (maxX == minX) {
            maxX = minX + 1;
            minX = minX - 1;
        }
        if (maxY == minY) {
            maxY = minY + 1;
            minY = minY - 1;
        }
        double span = maxY - minY;
        minY -= span * 0.08;
        maxY += span * 0.08;
        if (minY > 0 && minY < span * 0.5) minY = 0;

        // ---- 网格 + y 刻度 ----
        p.setStrokeWidth(2);
        p.setStyle(Paint.Style.STROKE);
        t.setTypeface(Typeface.DEFAULT);
        t.setTextSize(40);
        t.setTextAlign(Paint.Align.RIGHT);
        for (int i = 0; i <= 4; i++) {
            float y = y0 + plotH * i / 4f;
            p.setColor(GRID);
            cv.drawLine(x0, y, x1, y, p);
            double val = maxY - (maxY - minY) * i / 4.0;
            t.setColor(INK2);
            cv.drawText(LineChart.tick(val), x0 - 20, y + 14, t);
        }

        // ---- 坐标轴 ----
        p.setColor(0xFFCBD5E0);
        p.setStrokeWidth(2.5f);
        cv.drawLine(x0, y0, x0, y1, p);
        cv.drawLine(x0, y1, x1, y1, p);

        // ---- x 刻度（首 / 中 / 尾）----
        t.setTextSize(40);
        t.setColor(INK2);
        String l0 = LineChart.tick(minX), l1 = LineChart.tick((minX + maxX) / 2), l2 = LineChart.tick(maxX);
        t.setTextAlign(Paint.Align.LEFT);
        cv.drawText(l0, x0, y1 + 54, t);
        t.setTextAlign(Paint.Align.CENTER);
        cv.drawText(l1, x0 + plotW / 2, y1 + 54, t);
        t.setTextAlign(Paint.Align.RIGHT);
        cv.drawText(l2, x1, y1 + 54, t);

        // ---- 轴名 ----
        t.setTypeface(Typeface.DEFAULT);
        t.setTextSize(44);
        t.setColor(INK2);
        t.setTextAlign(Paint.Align.CENTER);
        if (cd.xLabel != null && cd.xLabel.length() > 0) {
            cv.drawText(cd.xLabel, x0 + plotW / 2, y1 + 112, t);
        }
        if (cd.yLabel != null && cd.yLabel.length() > 0) {
            cv.save();
            cv.rotate(-90, 56, y0 + plotH / 2);
            cv.drawText(cd.yLabel, 56, y0 + plotH / 2 + 15, t);
            cv.restore();
        }

        // ---- 曲线 + 数据点 ----
        for (int i = 0; i < cd.series.size(); i++) {
            ExpDef.SeriesDef sd = cd.series.get(i);
            if (sd.pts.isEmpty()) continue;
            int color = COLORS[i % COLORS.length];
            p.setColor(color);
            p.setStrokeWidth(6);
            p.setStyle(Paint.Style.STROKE);
            Path path = new Path();
            boolean started = false;
            for (int k = 0; k < sd.pts.size(); k++) {
                double[] q = sd.pts.get(k);
                if (Double.isNaN(q[0]) || Double.isNaN(q[1])) continue;
                float x = (float) (x0 + plotW * (q[0] - minX) / (maxX - minX));
                float y = (float) (y1 - plotH * (q[1] - minY) / (maxY - minY));
                if (!started) {
                    path.moveTo(x, y);
                    started = true;
                } else {
                    path.lineTo(x, y);
                }
            }
            if (started) cv.drawPath(path, p);

            // 拟合直线只画线，不点圆点
            boolean lineOnly = sd.label != null && sd.label.indexOf("拟合") >= 0;
            if (lineOnly) continue;

            p.setStyle(Paint.Style.FILL);
            for (int k = 0; k < sd.pts.size(); k++) {
                double[] q = sd.pts.get(k);
                if (Double.isNaN(q[0]) || Double.isNaN(q[1])) continue;
                float x = (float) (x0 + plotW * (q[0] - minX) / (maxX - minX));
                float y = (float) (y1 - plotH * (q[1] - minY) / (maxY - minY));
                cv.drawCircle(x, y, 11, p);
            }
        }

        // ---- 图例（横向居中）----
        t.setTextSize(40);
        t.setTextAlign(Paint.Align.LEFT);
        t.setTypeface(Typeface.DEFAULT);
        float total = 0;
        int shown = 0;
        for (int i = 0; i < cd.series.size(); i++) {
            if (cd.series.get(i).pts.isEmpty()) continue;
            total += 50 + t.measureText(cd.series.get(i).label) + 60;
            shown++;
        }
        if (shown > 0) {
            float x = (W - (total - 60)) / 2f;
            for (int i = 0; i < cd.series.size(); i++) {
                ExpDef.SeriesDef sd = cd.series.get(i);
                if (sd.pts.isEmpty()) continue;
                p.setColor(COLORS[i % COLORS.length]);
                p.setStyle(Paint.Style.FILL);
                cv.drawRect(x, 930, x + 38, 968, p);
                t.setColor(INK2);
                cv.drawText(sd.label, x + 50, 964, t);
                x += 50 + t.measureText(sd.label) + 60;
            }
        }

        // ---- 底部灰色斜体注释（拟合方程之类），太长就缩字号塞进一行 ----
        if (cd.note != null && cd.note.length() > 0) {
            t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.ITALIC));
            t.setColor(MUTED);
            t.setTextAlign(Paint.Align.LEFT);
            float size = 34;
            t.setTextSize(size);
            while (size > 20 && t.measureText(cd.note) > W - padL - 40) {
                size -= 2;
                t.setTextSize(size);
            }
            cv.drawText(cd.note, x0, 1012, t);
        }
        return bmp;
    }
}
