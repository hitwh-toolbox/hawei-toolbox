package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * 用户头像（2.5.9）：服务端 /api/avatar/&lt;uid&gt;?v=&lt;ver&gt; 出图，本地按 版本号 缓存。
 * 没设过头像的人继续用彩色首字，观感和评价列表原来一致。
 */
public class Avatars {

    /** key = uid + ":" + ver；一个版本号只会解码一次。 */
    private static final android.util.LruCache<String, Bitmap> MEM =
            new android.util.LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override
                protected int sizeOf(String k, Bitmap b) {
                    return b == null ? 0 : b.getByteCount();
                }
            };

    /** 圆形头像框：先放首字，图下来后盖上去（不闪白块）。 */
    static View view(Activity a, int sizeDp, long uid, long ver, String nick) {
        int size = Ui.dp(a, sizeDp);
        FrameLayout box = new FrameLayout(a);
        String n = (nick == null || nick.trim().length() == 0) ? "匿" : nick.trim();

        TextView tv = new TextView(a);
        tv.setText(Ui.firstChar(n));
        tv.setTextSize(sizeDp >= 48 ? 20 : (sizeDp >= 34 ? 15 : 11));
        tv.setTextColor(0xFFFFFFFF);
        tv.setGravity(Gravity.CENTER);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(EvalPage.avatarColor(n));
        tv.setBackground(g);
        box.addView(tv, new FrameLayout.LayoutParams(size, size));

        if (uid > 0 && ver > 0) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setVisibility(View.GONE);
            box.addView(iv, new FrameLayout.LayoutParams(size, size));
            fill(a, iv, uid, ver);
        }
        return box;
    }

    /** 把某个版本的头像填进 iv：内存 → 磁盘 → 网络，失败就保持隐身（露出下面的首字）。 */
    static void fill(final Activity a, final ImageView iv, final long uid, final long ver) {
        if (uid <= 0 || ver <= 0 || a == null || iv == null) return;
        final String key = uid + ":" + ver;
        Bitmap mem = MEM.get(key);
        if (mem != null) {
            put(iv, mem);
            return;
        }
        final java.io.File f = new java.io.File(a.getCacheDir(), "av_" + uid + "_" + ver + ".img");
        if (f.exists()) {
            Bitmap disk = BitmapFactory.decodeFile(f.getPath());
            if (disk != null) {
                MEM.put(key, disk);
                put(iv, disk);
                return;
            }
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap got = null;
                java.net.HttpURLConnection c = null;
                try {
                    c = (java.net.HttpURLConnection) new java.net.URL(
                            Net.API + "/api/avatar/" + uid + "?v=" + ver).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    if (c.getResponseCode() == 200) {
                        java.io.InputStream in = c.getInputStream();
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                        in.close();
                        byte[] by = bo.toByteArray();
                        got = BitmapFactory.decodeByteArray(by, 0, by.length);
                        if (got != null) {
                            try {
                                java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
                                fo.write(by);
                                fo.close();
                            } catch (Exception ignored) {
                            }
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (c != null) c.disconnect();
                }
                if (got == null) return;
                MEM.put(key, got);
                final Bitmap show = got;
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        put(iv, show);
                    }
                });
            }
        }).start();
    }

    private static void put(ImageView iv, Bitmap bm) {
        try {
            androidx.core.graphics.drawable.RoundedBitmapDrawable rd =
                    androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                            .create(iv.getResources(), bm);
            rd.setCircular(true);
            iv.setImageDrawable(rd);
            iv.setVisibility(View.VISIBLE);
        } catch (Throwable ignored) {
        }
    }

    /** 退出/切换账号：内存和磁盘里的旧头像一起清掉，别让新账号看到上一个账号的图。 */
    static void clearCache(android.content.Context c) {
        MEM.evictAll();
        try {
            java.io.File[] fs = c.getCacheDir().listFiles();
            if (fs == null) return;
            for (java.io.File f : fs) {
                if (f != null && f.getName().startsWith("av_")) f.delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 本地图（自己刚换的那张）直接画成圆，用在「我的」和编辑资料页。 */
    static void putLocal(ImageView iv, Bitmap bm, int cornerPx) {
        if (bm == null) return;
        androidx.core.graphics.drawable.RoundedBitmapDrawable rd =
                androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                        .create(iv.getResources(), bm);
        rd.setCornerRadius(cornerPx);
        iv.setImageDrawable(rd);
    }
}
