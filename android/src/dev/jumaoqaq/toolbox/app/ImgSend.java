package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;

/**
 * 反馈/许愿配图：相册选图后压成小 JPEG，随文字一起 base64 传给后端。
 *
 * <p>截图动辄 2~4 MB，直接传会超过 D1 单行限制；这里按最长边 1280 缩，
 * 再按 900 KB 的上限逐级降质量。缩略图另走一条更小的采样，不在列表里解码原图。</p>
 */
public class ImgSend {

    public static final int MAX = 3;
    /** 后端单张上限 900 KB（解码后），这里留一点余量。 */
    private static final int MAX_BYTES = 860 * 1024;

    /** 把一张 content:// 图压成 base64 JPEG。会阻塞，调用方放到后台线程。 */
    public static String encode(Activity a, Uri uri) throws Exception {
        int[] size = bounds(a, uri);
        int sample = 1;
        while (Math.max(size[0], size[1]) / sample > 1600) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bm = decode(a, uri, o);
        if (bm == null) throw new Exception("图片读不出来");

        int w = bm.getWidth();
        int h = bm.getHeight();
        int max = Math.max(w, h);
        if (max > 1280) {
            float s = 1280f / max;
            bm = Bitmap.createScaledBitmap(bm,
                    Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
            w = bm.getWidth();
            h = bm.getHeight();
        }

        byte[] data = jpeg(bm, 80);
        // 少数细节特别多的截图 80 质量仍会超；逐级降，仍超就继续缩尺寸
        int q = 72;
        while (data.length > MAX_BYTES && q >= 52) {
            data = jpeg(bm, q);
            q -= 10;
        }
        while (data.length > MAX_BYTES && Math.max(w, h) > 720) {
            float s = 0.82f;
            bm = Bitmap.createScaledBitmap(bm, Math.max(1, Math.round(w * s)),
                    Math.max(1, Math.round(h * s)), true);
            w = bm.getWidth();
            h = bm.getHeight();
            data = jpeg(bm, 66);
        }
        if (data.length > MAX_BYTES) throw new Exception("图片压不小，换一张试试");
        return Base64.encodeToString(data, Base64.NO_WRAP);
    }

    /** 组 images 数组（不含外层字段名）。会阻塞，调用方放到后台线程。 */
    public static String json(Activity a, List<Uri> uris) throws Exception {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < uris.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"mime\":\"image/jpeg\",\"data\":\"")
                    .append(encode(a, uris.get(i))).append("\"}");
        }
        return sb.append(']').toString();
    }

    /** 本地选图缩略图：白底圆角，右上角带移除按钮。 */
    public static View preview(Activity a, final Uri uri, int sizeDp,
                               final View.OnClickListener remove) {
        int size = Ui.dp(a, sizeDp);
        FrameLayout box = new FrameLayout(a);
        box.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        box.setBackground(Ui.shape(0xFFEDF2F7, 10, a));
        box.setClipToOutline(true);

        final ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        box.addView(iv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final TextView tip = Ui.tv(a, "…", 11, Ui.TEXT_HINT, false);
        tip.setGravity(Gravity.CENTER);
        box.addView(tip, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 1;
                    int[] sz = bounds(a, uri);
                    while (Math.max(sz[0], sz[1]) / o.inSampleSize > 360) o.inSampleSize *= 2;
                    final Bitmap bm = decode(a, uri, o);
                    if (bm == null) throw new Exception("decode");
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            tip.setVisibility(View.GONE);
                            iv.setImageBitmap(bm);
                        }
                    });
                } catch (Throwable t) {
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            tip.setText("读图失败");
                        }
                    });
                }
            }
        }).start();

        if (remove != null) {
            TextView x = Ui.tv(a, "✕", 11, 0xFFFFFFFF, true);
            x.setGravity(Gravity.CENTER);
            x.setBackground(Ui.shape(0x99000000, 9, a));
            FrameLayout.LayoutParams xlp = new FrameLayout.LayoutParams(
                    Ui.dp(a, 18), Ui.dp(a, 18));
            xlp.gravity = Gravity.TOP | Gravity.END;
            xlp.topMargin = Ui.dp(a, 3);
            xlp.rightMargin = Ui.dp(a, 3);
            x.setOnClickListener(remove);
            box.addView(x, xlp);
        }
        return box;
    }

    private static int[] bounds(Activity a, Uri uri) throws Exception {
        InputStream in = a.getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("打不开图片");
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(in, null, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) throw new Exception("不是有效图片");
            return new int[]{o.outWidth, o.outHeight};
        } finally {
            in.close();
        }
    }

    private static Bitmap decode(Activity a, Uri uri, BitmapFactory.Options o) throws Exception {
        InputStream in = a.getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("打不开图片");
        try {
            return BitmapFactory.decodeStream(in, null, o);
        } finally {
            in.close();
        }
    }

    private static byte[] jpeg(Bitmap bm, int quality) {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.JPEG, quality, bo);
        return bo.toByteArray();
    }
}
