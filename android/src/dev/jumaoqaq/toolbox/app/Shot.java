package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 生成长图：把整页内容画成一张竖图，存进相册，可以直接分享。
 * 对应网页版的 html2canvas。
 */
public class Shot {

    /** 单张图最多这么多像素，防止超大页面 OOM（8M 像素约 32 MB）。 */
    private static final long MAX_PX = 8000000L;

    private static final int REQ_STORAGE = 1001;

    /**
     * 生成、保存并弹窗预览。
     *
     * @param content 要画的根 View（一般是页面里的 LinearLayout，不含 ScrollView）
     * @param name    文件名，会自动去掉非法字符
     * @param done    结束回调，用来恢复按钮状态，可为 null
     */
    public static void run(final Activity a, final View content, final String name,
                           final Runnable done) {
        if (content == null || content.getWidth() <= 0 || content.getHeight() <= 0) {
            Ui.toast(a, "页面还没铺好，稍等一下再试");
            if (done != null) done.run();
            return;
        }
        if (!canWrite(a)) {
            if (done != null) done.run();
            return;
        }

        Bitmap bmp;
        try {
            bmp = capture(content);
        } catch (Throwable t) {
            Ui.toast(a, "生成失败：" + t.getClass().getSimpleName());
            if (done != null) done.run();
            return;
        }

        final Bitmap shot = bmp;
        final Bitmap thumb = preview(shot);
        final String fname = safe(name) + "-"
                + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.CHINA).format(new Date());
        // 先只预览，用户点「保存到相册」才真正写进相册
        showPreview(a, thumb, shot, fname);
        if (done != null) done.run();
    }

    /** 在页面底部挂一个「生成长图」按钮，自动隐藏自己再拍照。 */
    /** 直接分享长图（不存相册）。 */
    public static void share(final Activity a, final View content, final String name,
                             final Runnable done) {
        if (content == null || content.getWidth() <= 0 || content.getHeight() <= 0) {
            Ui.toast(a, "页面还没铺好，稍等一下再试");
            if (done != null) done.run();
            return;
        }
        Bitmap bmp;
        try {
            bmp = capture(content);
        } catch (Throwable t) {
            Ui.toast(a, "生成失败：" + t.getClass().getSimpleName());
            if (done != null) done.run();
            return;
        }
        try {
            Uri uri = save(a, bmp, name);
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
            i.setType("image/png");
            i.putExtra(android.content.Intent.EXTRA_STREAM, uri);
            i.putExtra(android.content.Intent.EXTRA_TEXT, name);
            i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(android.content.Intent.createChooser(i, "分享实验结果"));
        } catch (Throwable t) {
            Ui.toast(a, "分享失败：" + t.getClass().getSimpleName());
        }
        if (done != null) done.run();
    }
    /**
     * 顶部「分享」入口（2.3.0）：提示将生成实验数据长图，三选——取消 / 保存到相册 / 发送给好友。
     * before 在截图前执行（实验页用它展开全部计算过程折叠条），after 在截图后恢复。
     */
    public static void prompt(final Activity a, final View content, final String name,
                              final Runnable before, final Runnable after) {
        TextView msg = Ui.tv(a, "将生成实验数据长图，包含全部输入、计算过程与曲线。", 13f, Ui.TEXT_SUB, false);
        msg.setLineSpacing(Ui.dp(a, 3), 1f);
        Ui.fancyDialog(a, "分享", msg,
                new String[]{"取消", "保存到相册", "发送给好友"},
                new int[]{0, 1, 1},
                new View.OnClickListener[]{
                        null,
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                captureThen(a, content, name, before, after, false);
                            }
                        },
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                captureThen(a, content, name, before, after, true);
                            }
                        }
                });
    }

    /** 展开计算过程 → 等布局稳定 → 截图 → 存相册或拉起分享。 */
    private static void captureThen(final Activity a, final View content, final String name,
                                    final Runnable before, final Runnable after,
                                    final boolean share) {
        if (content == null || content.getWidth() <= 0) {
            Ui.toast(a, "页面还没铺好，稍等一下再试");
            if (after != null) after.run();
            return;
        }
        if (before != null) before.run();
        // 打开折叠条会改变高度，等一拍布局 + 公式渲染稳定再画
        content.postDelayed(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp;
                try {
                    bmp = capture(content);
                } catch (Throwable t) {
                    Ui.toast(a, "生成失败：" + t.getClass().getSimpleName());
                    if (after != null) after.run();
                    return;
                }
                final Bitmap shot = bmp;
                if (share) {
                    try {
                        Uri uri = save(a, shot, name);
                        Intent i = new Intent(Intent.ACTION_SEND);
                        i.setType("image/png");
                        i.putExtra(Intent.EXTRA_STREAM, uri);
                        i.putExtra(Intent.EXTRA_TEXT, name + " · 实验数据长图");
                        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        a.startActivity(Intent.createChooser(i, "发送给好友"));
                    } catch (Throwable t) {
                        Ui.toast(a, "分享失败：" + (t.getMessage() == null
                                ? t.getClass().getSimpleName() : t.getMessage()));
                    }
                    if (after != null) after.run();
                } else {
                    final Handler h = new Handler(Looper.getMainLooper());
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            String err = null;
                            try {
                                save(a, shot, name);
                            } catch (Throwable t) {
                                err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                            }
                            final String ferr = err;
                            h.post(new Runnable() {
                                @Override
                                public void run() {
                                    if (ferr == null) {
                                        Ui.toast(a, "长图已保存到相册（Pictures/哈威工具箱）");
                                    } else {
                                        Ui.toast(a, "保存失败：" + ferr);
                                    }
                                    if (after != null) after.run();
                                }
                            });
                        }
                    }).start();
                }
            }
        }, 380);
    }

    // ================= 绘制 =================

    static Bitmap capture(View v) {
        long budget = MAX_PX;
        for (int i = 0; i < 3; i++) {
            try {
                return capture(v, budget);
            } catch (OutOfMemoryError e) {
                budget = budget / 2;
                if (budget < 400000L) throw e;
            }
        }
        throw new OutOfMemoryError("图太大");
    }

    private static Bitmap capture(View v, long budget) {
        int w = v.getWidth();
        int h = v.getHeight();
        float scale = 1f;
        long px = (long) w * (long) h;
        if (px > budget) scale = (float) Math.sqrt((double) budget / px);

        int bw = Math.max(1, Math.round(w * scale));
        int bh = Math.max(1, Math.round(h * scale));
        Bitmap bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Ui.PAGE_BG);
        c.scale(bw / (float) w, bh / (float) h);
        v.draw(c);
        return bmp;
    }

    /** 预览用的缩小版，宽度最多 540 px，省内存。 */
    static Bitmap preview(Bitmap src) {
        int w = src.getWidth();
        if (w <= 540) return src;
        float s = 540f / w;
        return Bitmap.createScaledBitmap(src, 540, Math.max(1, Math.round(src.getHeight() * s)), true);
    }

    // ================= 存相册 =================

    static Uri save(Activity a, Bitmap bmp, String name) throws Exception {
        ContentResolver cr = a.getContentResolver();
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Images.Media.DISPLAY_NAME, name + ".png");
        cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        if (Build.VERSION.SDK_INT >= 29) {
            cv.put(MediaStore.Images.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/哈威工具箱");
            cv.put(MediaStore.Images.Media.IS_PENDING, 1);
        }
        Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) throw new Exception("相册不可写");
        OutputStream os = cr.openOutputStream(uri);
        if (os == null) throw new Exception("打开文件失败");
        if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, os)) {
            os.close();
            cr.delete(uri, null, null);
            throw new Exception("图片编码失败");
        }
        os.flush();
        os.close();
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues fin = new ContentValues();
            fin.put(MediaStore.Images.Media.IS_PENDING, 0);
            cr.update(uri, fin, null, null);
        }
        return uri;
    }

    /** 老系统要存储权限；Android 10 起写相册不需要权限。 */
    static boolean canWrite(Activity a) {
        return canWrite(a, "存图");
    }

    /** action 用来拼权限提示，例如「保存视频」。 */
    static boolean canWrite(Activity a, String action) {
        if (Build.VERSION.SDK_INT < 23) return true;
        if (a.checkCallingOrSelfPermission(
                "android.permission.WRITE_EXTERNAL_STORAGE")
                == PackageManager.PERMISSION_GRANTED) return true;
        if (Build.VERSION.SDK_INT >= 29) return true;
        a.requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"},
                REQ_STORAGE);
        Ui.toast(a, "需要存储权限才能" + action + "，允许后再点一次");
        return false;
    }

    // ================= 预览 =================

    static void show(final Activity a, Bitmap bmp, final Uri uri) {
        ScrollView sv = new ScrollView(a);
        ImageView iv = new ImageView(a);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_START);
        iv.setBackgroundColor(Ui.PAGE_BG);
        iv.setImageBitmap(bmp);
        sv.addView(iv, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int h = a.getResources().getDisplayMetrics().heightPixels;
        sv.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, (int) (h * 0.36f)));

        new AlertDialog.Builder(a)
                .setTitle("长图已存到相册")
                .setMessage("在「相册 / Pictures/哈威工具箱」里能找到，也可以直接分享。")
                .setView(sv)
                .setPositiveButton("分享", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        share(a, uri);
                    }
                })
                .setNegativeButton("知道了", null)
                .show();
    }

    /** 预览弹窗：底部「保存到相册」才落盘。 */
static void showPreview(final Activity a, final Bitmap thumb, final Bitmap full,
                              final String fname) {
          int h = a.getResources().getDisplayMetrics().heightPixels;
          int w = a.getResources().getDisplayMetrics().widthPixels;
          int dp = Ui.dp(a, 1);

          ImageView iv = new ImageView(a);
          iv.setAdjustViewBounds(true);
          iv.setScaleType(ImageView.ScaleType.FIT_START);
          iv.setImageBitmap(thumb);
          iv.setBackgroundColor(Ui.PAGE_BG);

          ScrollView sv = new ScrollView(a);
          sv.setBackgroundColor(Ui.PAGE_BG);
          sv.addView(iv, new ViewGroup.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

          // 图片区：占满大部分高度（比屏幕小一点）
          android.widget.FrameLayout holder = new android.widget.FrameLayout(a);
          holder.setBackgroundColor(Ui.PAGE_BG);
          holder.addView(sv, new android.widget.FrameLayout.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

          final android.app.Dialog dlg = new android.app.Dialog(a);
          dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

          LinearLayout root = new LinearLayout(a);
          root.setOrientation(LinearLayout.VERTICAL);
          android.graphics.drawable.GradientDrawable rg = new android.graphics.drawable.GradientDrawable();
          rg.setColor(0xFFFFFFFF);
          rg.setCornerRadius(Ui.dp(a, 22));                 // 圆角再大一点
          rg.setStroke(Ui.dp(a, 1), Ui.BORDER);              // 1dp 描边，和页面卡片一致
          root.setBackground(rg);
          root.setClipToOutline(true);                      // 内容跟着圆角裁切，图片不会溢出去
          root.addView(holder, new LinearLayout.LayoutParams(
                  ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

          // 底部操作条：贴近网页那种白底 + 蓝色主按钮
          LinearLayout bar = new LinearLayout(a);
          bar.setOrientation(LinearLayout.HORIZONTAL);
          bar.setGravity(android.view.Gravity.CENTER_VERTICAL | android.view.Gravity.END);
          bar.setBackgroundColor(0xFFFFFFFF);
          bar.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 12));

          TextView close = Ui.tv(a, "关闭", 14f, Ui.TEXT_SUB, false);
          close.setGravity(android.view.Gravity.CENTER);
          close.setPadding(Ui.dp(a, 20), Ui.dp(a, 12), Ui.dp(a, 20), Ui.dp(a, 12));
          close.setClickable(true);
          close.setOnClickListener(new View.OnClickListener() {
              @Override
              public void onClick(View v) {
                  dlg.dismiss();
              }
          });
          bar.addView(close);

          com.google.android.material.button.MaterialButton saveBtn =
                  Ui.button(a, "保存到相册", Ui.BRAND);
          LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                  ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(a, 44));
          blp.leftMargin = Ui.dp(a, 8);
          saveBtn.setLayoutParams(blp);
          bar.addView(saveBtn);
          root.addView(bar);

          dlg.setContentView(root);
          dlg.show();
          android.view.Window win = dlg.getWindow();
          if (win != null) {
              win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
              // 居中 + 留出边距，否则会被状态栏和手势条切掉
              win.setGravity(android.view.Gravity.CENTER);
              win.setLayout((int) (w * 0.94f), (int) (h * 0.86f));
          }

          saveBtn.setOnClickListener(new View.OnClickListener() {
              @Override
              public void onClick(View v) {
                  final Handler h2 = new Handler(Looper.getMainLooper());
                  new Thread(new Runnable() {
                      @Override
                      public void run() {
                          String err = null;
                          try {
                              save(a, full, fname);
                          } catch (Throwable t) {
                              err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                          }
                          final String ferr = err;
                          h2.post(new Runnable() {
                              @Override
                              public void run() {
                                  if (ferr == null) {
                                      Ui.toast(a, "已保存到相册");
                                      dlg.dismiss();
                                  } else {
                                      Ui.toast(a, "保存失败：" + ferr);
                                  }
                              }
                          });
                      }
                  }).start();
              }
          });
      }

            static void share(Activity a, Uri uri) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("image/png");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(i, "分享长图"));
        } catch (Exception e) {
            Ui.toast(a, "没有可用的分享方式");
        }
    }

    /** 文件名去掉 / \ : * ? " < > | 这些字符。 */
    static String safe(String s) {
        if (s == null || s.length() == 0) return "长图";
        return s.replaceAll("[\\\\/:*?\"<>|\\s]+", "-");
    }
}
