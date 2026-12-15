package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** 在线图片：占位 → 后台下载 → 按宽度自适应显示，点一下全屏看。 */
public class Img {

    /**
     * 内存缓存：同一张板书图在页面重建/再展开时不重新解码。
     * 板书图按屏宽采样后 RGB_565 约 1~2 MB/张，24 MB 能兜住十几张常用图。
     */
    static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(24 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap v) {
            return v.getByteCount();
        }
    };

    /** 磁盘缓存目录上限：超了就按最后修改时间删最旧的一半。 */
    static final long DISK_CAP = 64L * 1024 * 1024;

    /**
     * 用浏览器 UA。Cloudflare 的 Bot Fight Mode 会把
     * {@code Dalvik/2.x} 这类非浏览器 UA 判成机器人直接 403。
     */
    static final String UA = "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    /** 图片在服务器上的位置（相对 Version.HOME）；已是完整 http(s) 地址时原样返回。 */
    public static String url(String path) {
        if (path != null && (path.startsWith("http://") || path.startsWith("https://"))) return path;
        return Version.HOME + path;
    }

    /**
     * 造一个会自动加载的图片框。失败时会给出原因，并带「重试 / 浏览器打开」。
     *
     * @param heightDp 未加载完时的占位高度
     */
    public static View auto(final Activity a, final String path, int heightDp) {
        final int ph = heightDp;

        final ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(0xFFEDF2F7);
        iv.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, ph)));
        iv.setVisibility(View.GONE);

        final TextView tip = new TextView(a);
        tip.setGravity(Gravity.CENTER);
        tip.setTextColor(Ui.TEXT_HINT);
        tip.setTextSize(11.5f);
        tip.setText("加载中…");
        tip.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, ph)));
        tip.setBackgroundColor(0xFFEDF2F7);

        final LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 6);
        bar.setLayoutParams(blp);

        final LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(tip);
        box.addView(iv);
        box.addView(bar);

        final Runnable[] go = new Runnable[1];
        go[0] = new Runnable() {
            @Override
            public void run() {
                tip.setText("加载中…");
                tip.setTextSize(11.5f);
                tip.setVisibility(View.VISIBLE);
                iv.setVisibility(View.GONE);
                bar.setVisibility(View.GONE);
                bar.removeAllViews();

                load(a, url(path), new BitmapCb() {
                    @Override
                    public void ok(final Bitmap bm) {
                        tip.setVisibility(View.GONE);
                        iv.setImageBitmap(bm);
                        iv.setVisibility(View.VISIBLE);

                        DisplayMetrics m = a.getResources().getDisplayMetrics();
                        int w = m.widthPixels - Ui.dp(a, 36);
                        int h = (int) (w * (double) bm.getHeight() / bm.getWidth());
                        int cap = (int) (m.heightPixels * 0.72f);
                        if (h > cap) h = cap;
                        if (h < Ui.dp(a, 80)) h = Ui.dp(a, 80);
                        ViewGroup.LayoutParams lp = iv.getLayoutParams();
                        lp.height = h;
                        iv.setLayoutParams(lp);
                        iv.setBackgroundColor(0x00000000);

                        iv.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                full(a, bm);
                            }
                        });
                    }

                    @Override
                    public void fail(String msg) {
                        tip.setVisibility(View.VISIBLE);
                        tip.setText("图片没加载出来\n" + msg);
                        tip.setTextSize(11.5f);
                        iv.setVisibility(View.GONE);

                        bar.addView(small(a, "重试", new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                go[0].run();
                            }
                        }));
                        bar.addView(small(a, "用浏览器打开", new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                Docs.open(a, url(path));
                            }
                        }));
                        bar.setVisibility(View.VISIBLE);
                    }
                });
            }
        };
        go[0].run();

        return box;
    }

    /** 方形缩略图（反馈配图用）：加载完点一下全屏看；失败就显示一个灰色占位。 */
    public static View thumb(final Activity a, final String path, int sizeDp) {
        int size = Ui.dp(a, sizeDp);
        final ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(0xFFEDF2F7);
        iv.setClipToOutline(true);
        iv.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        iv.setContentDescription("反馈图片");
        load(a, url(path), new BitmapCb() {
            @Override
            public void ok(final Bitmap bm) {
                iv.setImageBitmap(bm);
                iv.setBackgroundColor(0x00000000);
                iv.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        full(a, bm);
                    }
                });
            }

            @Override
            public void fail(String msg) {
                // 缩略图失败不占大块提示，避免反馈卡片被错误文案撑高
                iv.setBackgroundColor(0xFFE2E8F0);
            }
        });
        return iv;
    }

    static TextView small(Activity a, String text, View.OnClickListener click) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(Ui.BRAND);
        t.setPadding(Ui.dp(a, 12), Ui.dp(a, 6), Ui.dp(a, 12), Ui.dp(a, 6));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(0xFFEBF8FF);
        g.setCornerRadius(Ui.dp(a, 14));
        t.setBackground(g);
        t.setClickable(true);
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(a, 8);
        lp.rightMargin = Ui.dp(a, 8);
        t.setLayoutParams(lp);
        return t;
    }

    /**
     * 全屏看图，点一下关闭。横图（板书图基本全是）自动转横屏看，
     * 关掉时恢复原方向。manifest 已声明 configChanges orientation，
     * 转屏不会重建页面、输入不会丢。
     */
    public static void full(final Activity a, Bitmap bm) {
        try {
            final int orig = a.getRequestedOrientation();
            final boolean wide = bm.getWidth() > bm.getHeight();
            if (wide) {
                a.setRequestedOrientation(
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            }
            final Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageBitmap(bm);
            iv.setBackgroundColor(0xFF000000);
            iv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                }
            });
            d.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override
                public void onDismiss(DialogInterface di) {
                    if (wide) a.setRequestedOrientation(orig);
                }
            });
            d.setContentView(iv);
            d.show();
        } catch (Throwable t) {
            Ui.toast(a, "打不开大图：" + t.getClass().getSimpleName());
        }
    }

    public interface BitmapCb {
        void ok(Bitmap bm);

        void fail(String msg);
    }

    /**
     * 雨课堂图片统一入口：优先走自家 Cloudflare 后端代理（/api/imgproxy），
     * 代理失败自动回退直连。
     *
     * <p>为什么要代理：真机实测同一张网下，API 走 WebView（Chromium 网络栈）
     * 毫秒级返回，而 HttpURLConnection 直连雨课堂 CDN 经常整批卡死在
     * 「加载中」——运营商到 CDN 的直连路径不稳定。自家后端在 Cloudflare
     * 边缘上，到 CDN 的路径干净，还能顺带边缘缓存（题图是静态资源，
     * 缓存命中后比直连更快）。</p>
     */
    public static void loadYkt(final Activity a, final String url,
                               final String referer, final BitmapCb cb) {
        if (url == null || url.startsWith("data:")) {
            load(a, url, referer, cb);
            return;
        }
        String purl;
        try {
            purl = Net.API + "/api/imgproxy?u=" + java.net.URLEncoder.encode(url, "UTF-8");
        } catch (Exception e) {
            purl = null;
        }
        if (purl == null) {
            load(a, url, referer, cb);
            return;
        }
        load(a, purl, null, new BitmapCb() {
            @Override
            public void ok(Bitmap bm) {
                cb.ok(bm);
            }

            @Override
            public void fail(String msg) {
                // 代理没部署/限流/上游拒绝 → 回退直连一次，别把图一起带走
                load(a, url, referer, new BitmapCb() {
                    @Override
                    public void ok(Bitmap bm) {
                        cb.ok(bm);
                    }

                    @Override
                    public void fail(String msg2) {
                        cb.fail(msg2);
                    }
                });
            }
        });
    }

    /**
     * 后台下载整张图（只连一次），再用 decodeByteArray 量尺寸 + 采样解码。
     *
     * <p>之前是「连两次」：一遍读尺寸一遍读数据。移动网络下两次连接更容易
     * 超时或握手失败，现在合并成一次。</p>
     */
    public static void load(final Activity a, final String url, final BitmapCb cb) {
        load(a, url, Version.HOME, cb);
    }

    /**
     * 带 Referer 的加载。雨课堂的卷面图挂在 CDN 上，Referer 不对会 403，
     * 而 403 在图片控件里就是「什么都没有」，看着像没渲染 —— 排查过很久。
     *
     * <p>三层取图：内存 → 磁盘缓存 → 网络。板书图是静态资源，
     * 下载一次后重开页面/再展开都是秒出，不再碰网。</p>
     */
    public static void load(final Activity a, final String url, final String referer,
                            final BitmapCb cb) {
        if (url == null || url.length() == 0) {
            cb.fail("空地址");
            return;
        }
        Bitmap hit = MEM.get(url);
        if (hit != null) {
            cb.ok(hit);
            return;
        }
        final Handler h = new Handler(Looper.getMainLooper());
        final boolean dataUri = url.startsWith("data:image");
        // 同一 URL 的并发请求合并成一次下载（题干和选项经常引用同一张图）
        synchronized (INFLIGHT) {
            java.util.List<BitmapCb> list = INFLIGHT.get(url);
            if (list != null) {
                list.add(cb);
                return;
            }
            list = new java.util.ArrayList<BitmapCb>();
            list.add(cb);
            INFLIGHT.put(url, list);
        }
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bm = null;
                String err;
                try {
                    byte[] data;
                    File f = dataUri ? null : diskFile(a, url);
                    if (f != null && f.exists() && f.length() > 0) {
                        data = readAll(f);
                    } else if (dataUri) {
                        // 题面内嵌 base64 图：不落盘，直接解
                        int comma = url.indexOf(',');
                        data = android.util.Base64.decode(
                                url.substring(comma + 1), android.util.Base64.DEFAULT);
                    } else {
                        // 网络下载带自动重试：移动网络抖一下就整页失败太脆，
                        // 失败重试 2 次（间隔递增），都挂了才把失败交给 UI
                        data = null;
                        IOException last = null;
                        for (int attempt = 0; attempt < 3; attempt++) {
                            try {
                                data = download(url, referer);
                                break;
                            } catch (IOException e) {
                                last = e;
                                if (attempt < 2) {
                                    try {
                                        Thread.sleep(600L * (attempt + 1));
                                    } catch (InterruptedException ie) {
                                        Thread.currentThread().interrupt();
                                        break;
                                    }
                                }
                            }
                        }
                        if (data == null) throw (last != null ? last : new IOException("下载失败"));
                        // 确认是图片再落盘，别把 403 的 HTML 缓存下来
                        BitmapFactory.Options chk = new BitmapFactory.Options();
                        chk.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(data, 0, data.length, chk);
                        if (chk.outWidth <= 0) {
                            throw new IOException("返回的不是图片（" + data.length + " 字节）");
                        }
                        if (f != null) saveTo(f, data);
                    }

                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    if (o.outWidth <= 0) throw new IOException("返回的不是图片（" + data.length + " 字节）");

                    DisplayMetrics m = a.getResources().getDisplayMetrics();
                    int reqW = Math.max(480, m.widthPixels);
                    int sample = 1;
                    while (o.outWidth / (sample * 2) >= reqW) sample *= 2;

                    BitmapFactory.Options o2 = new BitmapFactory.Options();
                    o2.inSampleSize = sample;
                    o2.inPreferredConfig = Bitmap.Config.RGB_565;
                    bm = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
                    if (bm == null) throw new IOException("解码失败");

                    MEM.put(url, bm);
                    err = null;
                } catch (Throwable t) {
                    // 磁盘缓存坏了（截断/损坏）就删掉重走网络
                    if (!dataUri) {
                        File f = diskFile(a, url);
                        if (f != null && f.exists()) f.delete();
                    }
                    err = describe(t);
                }

                final java.util.List<BitmapCb> cbs;
                synchronized (INFLIGHT) {
                    cbs = INFLIGHT.remove(url);
                }
                if (cbs == null) return;
                final Bitmap fbm = bm;
                final String ferr = err;
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        for (int i = 0; i < cbs.size(); i++) {
                            BitmapCb c = cbs.get(i);
                            if (fbm != null) c.ok(fbm);
                            else c.fail(ferr);
                        }
                    }
                });
            }
        });
    }

    /**
     * 下载线程池。之前每张图各开一个线程 + 一条新 HTTPS 连接，
     * 整页十几张图同时握手互相挤，移动网络下谁都出不来 —— 这就是
     * 「题目图片加载慢」的主因。限并发排队下载，反而更快出图。
     * 4 → 8：题图多的页（一页 10+ 张）排队等太久，带宽允许就多开。
     */
    static final java.util.concurrent.ExecutorService POOL =
            java.util.concurrent.Executors.newFixedThreadPool(8);

    /** 正在下载的请求表：key=URL，value=等这张图的回调列表。 */
    static final java.util.HashMap<String, java.util.List<BitmapCb>> INFLIGHT =
            new java.util.HashMap<String, java.util.List<BitmapCb>>();

    /** 磁盘缓存文件：<cacheDir>/imgcache/<md5(url)>。拿不到目录或 md5 失败时返回 null（只是不缓存）。 */
    static File diskFile(Activity a, String url) {
        try {
            File dir = new File(a.getCacheDir(), "imgcache");
            if (!dir.exists()) dir.mkdirs();
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < d.length; i++) {
                sb.append(Integer.toHexString((d[i] >> 4) & 0xF));
                sb.append(Integer.toHexString(d[i] & 0xF));
            }
            return new File(dir, sb.toString());
        } catch (Throwable t) {
            return null;
        }
    }

    static void saveTo(File f, byte[] data) {
        try {
            FileOutputStream fo = new FileOutputStream(f);
            fo.write(data);
            fo.close();
            trimDisk(f.getParentFile());
        } catch (Throwable ignored) {
            // 缓存写失败无所谓，下次再下
        }
    }

    /** 目录超限时按最后修改时间删最旧的一半，给新图腾地方。 */
    static void trimDisk(File dir) {
        try {
            File[] fs = dir.listFiles();
            if (fs == null) return;
            long total = 0;
            for (int i = 0; i < fs.length; i++) total += fs[i].length();
            if (total <= DISK_CAP) return;
            // 简单选择排序出最旧的，删到总量过半为止
            java.util.Arrays.sort(fs, new java.util.Comparator<File>() {
                @Override
                public int compare(File x, File y) {
                    long d = x.lastModified() - y.lastModified();
                    return d < 0 ? -1 : (d > 0 ? 1 : 0);
                }
            });
            long need = total / 2;
            for (int i = 0; i < fs.length && need > 0; i++) {
                need -= fs[i].length();
                fs[i].delete();
            }
        } catch (Throwable ignored) {
        }
    }

    static byte[] readAll(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream((int) f.length());
            byte[] b = new byte[16384];
            int r;
            while ((r = in.read(b)) > 0) bo.write(b, 0, r);
            return bo.toByteArray();
        } finally {
            in.close();
        }
    }

    /** 把异常翻成人能看懂的一句话。 */
    static String describe(Throwable t) {
        String n = t.getClass().getSimpleName();
        String m = t.getMessage();
        if (n.contains("UnknownHost")) return "域名解析失败（" + m + "）";
        if (n.contains("SSL") || n.contains("Cert")) return "HTTPS 握手失败（" + n + "）";
        if (n.contains("Timeout")) return "连接超时（" + n + "）";
        if (n.contains("Socket")) return "网络中断（" + n + "）";
        if (t instanceof IOException) return m == null ? n : m;
        return n + (m == null ? "" : "：" + m);
    }

    /** 一次连接，把字节全部读进来。 */
    static byte[] download(String url) throws IOException {
        return download(url, Version.HOME);
    }

    static byte[] download(String url, String referer) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            // 连接超时 20s → 12s：卡死的请求会一直占着线程池坑位，越早失败
            // 越早腾位置给排队的图（配合自动重试，早失败不等于最终失败）
            c.setConnectTimeout(12000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "image/avif,image/webp,image/*,*/*;q=0.8");
            c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            c.setRequestProperty("Referer", referer == null ? Version.HOME : referer);

            int code = c.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }

            int len = c.getContentLength();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(len > 0 ? len : 65536);
            InputStream in = c.getInputStream();
            byte[] b = new byte[16384];
            int r;
            while ((r = in.read(b)) > 0) bo.write(b, 0, r);
            in.close();
            return bo.toByteArray();
        } finally {
            if (c != null) c.disconnect();
        }
    }

}
