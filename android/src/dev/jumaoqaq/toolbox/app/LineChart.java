package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.List;

/** 极简折线图，纯 Canvas 绘制，不引第三方库。 */
public class LineChart extends View {

    private static final int[] COLORS = {
            0xFF2B6CB0, 0xFFC53030, 0xFF38A169, 0xFF805AD5, 0xFFD53F8C, 0xFF2C7A7B,
    };

    private ExpDef.ChartDef data;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;

    public LineChart(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        text.setTextSize(9.5f * d);
        text.setColor(Ui.TEXT_HINT);
        paint.setStrokeWidth(1.6f * d);
        paint.setStyle(Paint.Style.STROKE);
    }

    public void setData(ExpDef.ChartDef cd) {
        data = cd;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        int w = getWidth(), h = getHeight();
        if (w < 40 || h < 40) return;

        float padL = 46 * d, padR = 10 * d, padT = 26 * d, padB = 26 * d;   // 顶部留出纵轴标题的位置
        float plotW = w - padL - padR, plotH = h - padT - padB;
        if (plotW <= 10 || plotH <= 10) return;

        // 坐标轴
        paint.setColor(Ui.BORDER);
        cv.drawLine(padL, padT, padL, padT + plotH, paint);
        cv.drawLine(padL, padT + plotH, padL + plotW, padT + plotH, paint);

        if (data == null) {
            cv.drawText("暂无数据", padL + plotW / 2 - 20 * d, padT + plotH / 2, text);
            return;
        }

        // 求范围
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        int n = 0;
        for (int i = 0; i < data.series.size(); i++) {
            List<double[]> pts = data.series.get(i).pts;
            for (int k = 0; k < pts.size(); k++) {
                double[] p = pts.get(k);
                if (Double.isNaN(p[0]) || Double.isNaN(p[1])) continue;
                minX = Math.min(minX, p[0]);
                maxX = Math.max(maxX, p[0]);
                minY = Math.min(minY, p[1]);
                maxY = Math.max(maxY, p[1]);
                n++;
            }
        }
        if (n == 0) {
            cv.drawText("暂无数据", padL + plotW / 2 - 20 * d, padT + plotH / 2, text);
            return;
        }
        if (maxX == minX) {
            maxX = minX + 1;
            minX = minX - 1;
        }
        if (maxY == minY) {
            maxY = minY + 1;
            minY = minY - 1;
        }
        // y 轴留一点余量，曲线不贴边
        double span = maxY - minY;
        minY -= span * 0.08;
        maxY += span * 0.08;
        if (minY > 0 && minY < span * 0.5) minY = 0;

        // 横向网格 + y 刻度
        paint.setColor(Tokens.C.LINE);
        for (int i = 0; i <= 4; i++) {
            float y = padT + plotH * i / 4f;
            cv.drawLine(padL, y, padL + plotW, y, paint);
            double val = maxY - (maxY - minY) * i / 4.0;
            String lab = tick(val);
            cv.drawText(lab, padL - 6 * d - text.measureText(lab), y + 3.5f * d, text);
        }

        // x 刻度（首 / 中 / 尾）
        String l0 = tick(minX), l1 = tick((minX + maxX) / 2), l2 = tick(maxX);
        cv.drawText(l0, padL, padT + plotH + 13 * d, text);
        cv.drawText(l1, padL + plotW / 2 - text.measureText(l1) / 2, padT + plotH + 13 * d, text);
        cv.drawText(l2, padL + plotW - text.measureText(l2), padT + plotH + 13 * d, text);

        // 轴名
        if (data.xLabel != null && data.xLabel.length() > 0) {
            cv.drawText(data.xLabel, padL + plotW - text.measureText(data.xLabel),
                    padT + plotH + 24 * d, text);
        }
        if (data.yLabel != null && data.yLabel.length() > 0) {
            cv.drawText(data.yLabel, 2 * d, padT - 10 * d, text);   // 放到刻度上方，别压住最高刻度
        }

        // 折线
        for (int i = 0; i < data.series.size(); i++) {
            ExpDef.SeriesDef sd = data.series.get(i);
            int color = COLORS[i % COLORS.length];
            paint.setColor(color);
            paint.setStrokeWidth(1.8f * d);
            Path path = new Path();
            boolean started = false;
            for (int k = 0; k < sd.pts.size(); k++) {
                double[] p = sd.pts.get(k);
                if (Double.isNaN(p[0]) || Double.isNaN(p[1])) continue;
                float x = (float) (padL + plotW * (p[0] - minX) / (maxX - minX));
                float y = (float) (padT + plotH * (maxY - p[1]) / (maxY - minY));
                if (!started) {
                    path.moveTo(x, y);
                    started = true;
                } else {
                    path.lineTo(x, y);
                }
            }
            if (started) cv.drawPath(path, paint);

            // 拟合直线只画线，不点圆点（两个端点画成点会被当成实测数据）
            boolean lineOnly = sd.label != null && sd.label.indexOf("拟合") >= 0;
            if (lineOnly) {
                paint.setStyle(Paint.Style.STROKE);
                continue;
            }

            // 数据点
            paint.setStyle(Paint.Style.FILL);
            for (int k = 0; k < sd.pts.size(); k++) {
                double[] p = sd.pts.get(k);
                if (Double.isNaN(p[0]) || Double.isNaN(p[1])) continue;
                float x = (float) (padL + plotW * (p[0] - minX) / (maxX - minX));
                float y = (float) (padT + plotH * (maxY - p[1]) / (maxY - minY));
                cv.drawCircle(x, y, 2.6f * d, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
        }
    }

    /** 刻度文字：最多 3 位有效数字。 */
    static String tick(double v) {
        double a = Math.abs(v);
        if (a >= 1000) return Calc.fixed(v, 0);
        if (a >= 100) return Calc.fixed(v, 0);
        if (a >= 10) return Calc.fixed(v, 1);
        if (a >= 1) return Calc.fixed(v, 2);
        if (a == 0) return "0";
        return Exps.ex(v, 2);
    }
}
