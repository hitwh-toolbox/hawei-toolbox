package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 课本 PDF：先下载到 App 私有目录，再弹系统「选择应用打开」。
 *
 * <p>以前是直接把远程 URL 丢给浏览器（ACTION_VIEW），会被浏览器接管、跳走、体验割裂。
 * 现在改成：App 内下载 → FileProvider 分享 → createChooser 让用户挑用哪个阅读器打开。</p>
 */
public final class Pdf {

    private Pdf() {
    }

    private static final AtomicBoolean busy = new AtomicBoolean(false);

    public static void open(final Activity a, final String url, final String name) {
        open(a, url, name, null);
    }

    /**
     * @param done 下载结束（无论成败）回调，用于恢复调用方的按钮状态，可为 null
     */
    public static void open(final Activity a, final String url, final String name,
                            final Runnable done) {
        if (busy.get()) {
            Ui.toast(a, "上一个文件还在下载");
            return;
        }
        busy.set(true);

        final Handler h = new Handler(Looper.getMainLooper());
        Ui.toast(a, "正在下载…");

        new Thread(new Runnable() {
            @Override
            public void run() {
                String err = null;
                File out = null;
                try {
                    File dir = new File(a.getExternalFilesDir(null), "books");
                    if (!dir.exists()) dir.mkdirs();
                    String file = safe(name) + ".pdf";
                    out = new File(dir, file);
                    // 已经下过就不再重复下载
                    if (!out.exists() || out.length() < 1024) {
                        download(url, out);
                    }
                } catch (Throwable t) {
                    err = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                    out = null;
                }

                final File fout = out;
                final String ferr = err;
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        busy.set(false);
                        if (done != null) done.run();
                        if (fout == null) {
                            Ui.toast(a, "下载失败：" + ferr);
                            return;
                        }
                        choose(a, fout);
                    }
                });
            }
        }).start();
    }

    private static void download(String url, File out) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        try {
            int code = conn.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            InputStream in = conn.getInputStream();
            FileOutputStream fo = new FileOutputStream(out);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                fo.write(buf, 0, n);
            }
            fo.flush();
            fo.close();
            in.close();
            if (out.length() < 1024) throw new Exception("文件异常");
        } finally {
            conn.disconnect();
        }
    }

    /** 弹系统选择器：用户自己挑用哪个应用打开。 */
    private static void choose(Activity a, File f) {
        try {
            Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    a, a.getPackageName() + ".fileprovider", f);
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, "application/pdf");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/pdf");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent chooser = Intent.createChooser(view, "用其他应用打开");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(chooser);
        } catch (android.content.ActivityNotFoundException e) {
            Ui.toast(a, "手机上还没有能打开 PDF 的应用");
        } catch (Throwable t) {
            Ui.toast(a, "打开失败：" + t.getClass().getSimpleName());
        }
    }

    private static String safe(String s) {
        if (s == null || s.length() == 0) return "课本";
        return s.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
    }
}