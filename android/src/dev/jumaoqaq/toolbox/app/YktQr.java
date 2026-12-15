package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.MediaStore;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.HybridBinarizer;

import java.io.File;
import java.io.InputStream;
import java.util.EnumMap;
import java.util.Map;

/**
 * 扫老师的动态二维码：系统相机拍一张，zxing 本地解。
 *
 * <p>为什么不开 Camera2 做实时预览：那套要自己管预览回调、对焦、码框检测，
 * 一堆机型差异；而动态码是老师屏幕上固定不动的图，拍一张原图解码已经够用，
 * 也不需要在清单里声明 CAMERA 权限（一旦声明又没授权，反而会直接抛异常）。</p>
 *
 * <p>注意必须用 {@code EXTRA_OUTPUT} 走文件：直接拿 {@code data.getExtras().get("data")}
 * 只有 320×240 的缩略图，投在幕布上的二维码根本解不出来。</p>
 */
public class YktQr {

    public static final int REQ_CAMERA = 9104;
    public static final int REQ_GALLERY = 9105;

    /** 解码回调：给二维码原文（整段 URL），失败给可读原因。 */
    public interface Cb {
        void ok(String text);

        void fail(String msg);
    }

    private static File pendingFile;
    private static Cb waiting;

    /** 系统相机拍照。拍完在 onActivityResult 里回到 {@link #handle}。 */
    public static void capture(Activity a, Cb cb) {
        waiting = cb;
        try {
            File dir = new File(a.getCacheDir(), "qr");
            if (!dir.exists() && !dir.mkdirs()) {
                Ui.toast(a, "没建成缓存目录，换个相册选也行");
                return;
            }
            // 每次换新文件名：同名文件被相机覆盖时，某些 ROM 会返回旧图
            pendingFile = new File(dir, "qr_" + System.currentTimeMillis() + ".jpg");
            Uri out = androidx.core.content.FileProvider.getUriForFile(a,
                    "dev.jumaoqaq.toolbox.app.fileprovider", pendingFile);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, out);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // 给相机 App 的 URI 授权：只靠 EXTRA_OUTPUT + flag，部分 ROM（realme 等）
            // 拿不到写权限，会直接返回「没保存」甚至不启动；ClipData 是兼容写法
            i.setClipData(android.content.ClipData.newRawUri("qr", out));
            // 不要用 resolveActivity 先判断：Android 11+ 包可见性下它会返回 null，
            // 明明有相机也会被误判成「没相机」。直接发，真没有再兜底
            try {
                a.startActivityForResult(i, REQ_CAMERA);
            } catch (android.content.ActivityNotFoundException e) {
                Ui.toast(a, "这台手机没有可用的相机应用，用「从相册选」吧");
            }
        } catch (Exception e) {
            Ui.toast(a, "打不开相机：" + Net.human(e, "未知错误"));
        }
    }

    /** 从相册选一张（老师把二维码截图发群里时用得上）。 */
    public static void gallery(Activity a, Cb cb) {
        waiting = cb;
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            a.startActivityForResult(Intent.createChooser(i, "选一张二维码图片"), REQ_GALLERY);
        } catch (Exception e) {
            Ui.toast(a, "打不开相册：" + Net.human(e, "未知错误"));
        }
    }

    /** 主界面 onActivityResult 分发到这里；返回 true 表示是本模块的请求。 */
    public static boolean handle(final Activity a, int req, int res, Intent data) {
        if (req != REQ_CAMERA && req != REQ_GALLERY) return false;
        final Cb cb = waiting;
        waiting = null;
        if (res != Activity.RESULT_OK || cb == null) return true;

        if (req == REQ_CAMERA) {
            final File f = pendingFile;
            pendingFile = null;
            if (f == null || !f.exists() || f.length() == 0) {
                cb.fail("没拍到照片");
                return true;
            }
            decodeFile(a, f, cb);
            return true;
        }

        final Uri uri = data == null ? null : data.getData();
        if (uri == null) {
            cb.fail("没选到图片");
            return true;
        }
        decodeUri(a, uri, cb);
        return true;
    }

    private static void decodeFile(final Activity a, final File f, final Cb cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap bm = null;
                try {
                    bm = decode(f, 2400);
                    final String text = scan(bm);
                    final String err = text == null ? "这张图里没找到二维码，靠近点重拍（别拍虚）" : null;
                    bm = null;
                    post(a, cb, text, err);
                } catch (Exception e) {
                    post(a, cb, null, "读图失败：" + Net.human(e, "未知错误"));
                } catch (OutOfMemoryError e) {
                    post(a, cb, null, "这张照片太大，内存不够，试试相册里裁小一点再选");
                }
            }
        }).start();
    }

    private static void decodeUri(final Activity a, final Uri uri, final Cb cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap bm = null;
                InputStream in = null;
                try {
                    // 两遍：先只读尺寸算采样率，再真解码（相册里 4000px 的原图直接解会 OOM）
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    in = a.getContentResolver().openInputStream(uri);
                    BitmapFactory.decodeStream(in, null, o);
                    close(in);
                    o.inSampleSize = sample(o.outWidth, o.outHeight, 2400);
                    o.inJustDecodeBounds = false;
                    o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    in = a.getContentResolver().openInputStream(uri);
                    bm = BitmapFactory.decodeStream(in, null, o);
                    close(in);
                    final String text = scan(bm);
                    final String err = text == null ? "这张图里没找到二维码，换一张清楚的试试" : null;
                    bm = null;
                    post(a, cb, text, err);
                } catch (Exception e) {
                    post(a, cb, null, "读图失败：" + Net.human(e, "未知错误"));
                } catch (OutOfMemoryError e) {
                    post(a, cb, null, "这张照片太大，内存不够");
                }
            }
        }).start();
    }

    private static void post(final Activity a, final Cb cb, final String text, final String err) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (text != null) cb.ok(text);
                else cb.fail(err == null ? "没解出来" : err);
            }
        });
    }

    private static Bitmap decode(File f, int maxSide) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        o.inSampleSize = sample(o.outWidth, o.outHeight, maxSide);
        o.inJustDecodeBounds = false;
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeFile(f.getAbsolutePath(), o);
    }

    private static int sample(int w, int h, int maxSide) {
        int s = 1;
        if (w <= 0 || h <= 0) return s;
        while (Math.max(w / s, h / s) > maxSide) s *= 2;
        return s;
    }

    /** 解一张图，返回二维码原文；没有就返回 null。 */
    static String scan(Bitmap bm) {
        if (bm == null) return null;
        int w = bm.getWidth();
        int h = bm.getHeight();
        if (w <= 0 || h <= 0) return null;
        int[] px = new int[w * h];
        bm.getPixels(px, 0, w, 0, 0, w, h);
        RGBLuminanceSource src = new RGBLuminanceSource(w, h, px);

        Map<DecodeHintType, Object> hints = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS,
                java.util.Collections.singletonList(com.google.zxing.BarcodeFormat.QR_CODE));
        // 幕布上的码是浅底深码，投影反光有时会反过来，两种都试
        hints.put(DecodeHintType.ALSO_INVERTED, Boolean.TRUE);

        MultiFormatReader reader = new MultiFormatReader();
        reader.setHints(hints);
        try {
            Result r = reader.decodeWithState(new BinaryBitmap(new HybridBinarizer(src)));
            if (r != null && r.getText() != null) return r.getText().trim();
        } catch (Exception ignore) {
        } finally {
            reader.reset();
        }

        // 第二遍：放大一倍再解。幕布拍得远时码只有一百多像素，binarizer 容易糊
        try {
            Bitmap big = Bitmap.createScaledBitmap(bm, w * 2, h * 2, true);
            int w2 = big.getWidth();
            int h2 = big.getHeight();
            int[] px2 = new int[w2 * h2];
            big.getPixels(px2, 0, w2, 0, 0, w2, h2);
            Result r = reader.decodeWithState(new BinaryBitmap(
                    new HybridBinarizer(new RGBLuminanceSource(w2, h2, px2))));
            if (r != null && r.getText() != null) return r.getText().trim();
        } catch (Exception ignore) {
        } catch (OutOfMemoryError ignore) {
        } finally {
            reader.reset();
        }
        return null;
    }

    private static void close(InputStream in) {
        try {
            if (in != null) in.close();
        } catch (Exception ignore) {
        }
    }
}
