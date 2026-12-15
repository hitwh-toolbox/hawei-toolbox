package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 把若干张 1600 px 的曲线图排成 A4 PDF，再弹系统面板让用户自己选发到哪里。
 *
 * <p>尺寸照学校样张：A4 595×842 pt，上/下边距 72 pt（2.54 cm）、左/右边距 89.8 pt（3.17 cm），
 * 图宽 222.5 pt（7.85 cm），图间距 14.2 pt。和网页端导出的 PDF 是同一套数。</p>
 */
public final class ChartPdf {

    private static final float PW = 595f;
    private static final float PH = 842f;
    private static final float ML = 89.8f;
    private static final float MT = 72f;
    private static final float MB = 72f;
    private static final float IW = 222.5f;
    private static final float GAP = 14.2f;

    private ChartPdf() {
    }

    /**
     * @param name 文件名（不带扩展名），一般传「实验名-曲线」
     * @param imgs 每张图一页/一栏，按顺序往下排，排满一页自动换页
     */
    public static void export(final Activity a, final String name, final List<Bitmap> imgs) {
        export(a, name, imgs, null);
    }

    /** 带完成回调：成功分享/失败提示后都会在主线程回调，供按钮解除 busy。 */
    public static void export(final Activity a, final String name, final List<Bitmap> imgs,
                              final Runnable done) {
        if (imgs == null || imgs.isEmpty()) {
            Ui.toast(a, "先算出结果，图上有点才能导出");
            if (done != null) done.run();
            return;
        }
        final List<Bitmap> bitmaps = new ArrayList<Bitmap>(imgs);
        Ui.toast(a, "正在生成 PDF…");
        try {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        final File out = build(a, name, bitmaps);
                        a.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    share(a, out);
                                } finally {
                                    if (done != null) done.run();
                                }
                            }
                        });
                    } catch (final Throwable t) {
                        a.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    Ui.toast(a, "生成失败：" + (t.getMessage() == null
                                            ? t.getClass().getSimpleName() : t.getMessage()));
                                } finally {
                                    if (done != null) done.run();
                                }
                            }
                        });
                    }
                }
            }, "chart-pdf").start();
        } catch (Throwable t) {
            Ui.toast(a, "生成失败：" + t.getClass().getSimpleName());
            if (done != null) done.run();
        }
    }

    /** 后台线程执行：分页、绘制、写 PDF、回收位图；不碰 UI。 */
    private static File build(Activity a, String name, List<Bitmap> imgs) throws Exception {
        try {
            // ---- 分页 ----
            List<List<float[]>> pages = new ArrayList<List<float[]>>();
            List<float[]> cur = new ArrayList<float[]>();
            float y = PH - MT;
            for (int i = 0; i < imgs.size(); i++) {
                Bitmap b = imgs.get(i);
                if (b == null || b.getWidth() <= 0) continue;
                float h = IW * b.getHeight() / b.getWidth();
                if (!cur.isEmpty() && y - h < MB) {
                    pages.add(cur);
                    cur = new ArrayList<float[]>();
                    y = PH - MT;
                }
                y -= h;
                cur.add(new float[]{i, ML, y, IW, h});
                y -= GAP;
            }
            if (!cur.isEmpty()) pages.add(cur);

            PdfDocument doc = new PdfDocument();
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            for (int pi = 0; pi < pages.size(); pi++) {
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                        Math.round(PW), Math.round(PH), pi + 1).create();
                PdfDocument.Page page = doc.startPage(info);
                Canvas c = page.getCanvas();
                c.drawColor(Color.WHITE);
                List<float[]> rects = pages.get(pi);
                for (int k = 0; k < rects.size(); k++) {
                    float[] r = rects.get(k);
                    Bitmap b = imgs.get((int) r[0]);
                    c.drawBitmap(b, null,
                            new RectF(r[1], r[2], r[1] + r[3], r[2] + r[4]), paint);
                }
                doc.finishPage(page);
            }

            File dir = new File(a.getExternalFilesDir(null), "导出");
            if (!dir.exists()) dir.mkdirs();
            File out = new File(dir, safe(name) + ".pdf");
            FileOutputStream fo = new FileOutputStream(out);
            try {
                doc.writeTo(fo);
                fo.flush();
            } finally {
                fo.close();
                doc.close();
            }
            return out;
        } finally {
            // 1600 px 的图一张 6 MB 多，写完就回收，别等 GC
            for (int i = 0; i < imgs.size(); i++) {
                Bitmap b = imgs.get(i);
                if (b != null && !b.isRecycled()) b.recycle();
            }
        }
    }

    /** 系统面板：发到微信 / QQ / 邮箱，或者用阅读器打开去打印。 */
    private static void share(Activity a, File f) {
        try {
            Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    a, a.getPackageName() + ".fileprovider", f);

            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/pdf");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, "application/pdf");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent chooser = Intent.createChooser(send, "发送到哪里");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{view});
            a.startActivity(chooser);
        } catch (android.content.ActivityNotFoundException e) {
            Ui.toast(a, "手机上还没有能处理 PDF 的应用，文件在：" + f.getAbsolutePath());
        } catch (Throwable t) {
            Ui.toast(a, "分享失败：" + t.getClass().getSimpleName() + "，文件在：" + f.getAbsolutePath());
        }
    }

    private static String safe(String s) {
        if (s == null || s.length() == 0) return "曲线";
        String r = s.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
        return r.length() > 60 ? r.substring(0, 60) : r;
    }
}
