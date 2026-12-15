package dev.jumaoqaq.toolbox.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.provider.MediaStore;

import androidx.core.content.FileProvider;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.util.Map;

/**
 * 视频下载前台服务：解析链接、下载、B站 DASH 合并、写入相册。
 *
 * <p>同一时间只跑一个任务；退出页面后下载继续，通知栏有进度和取消。</p>
 */
public class VideoDownloadService extends Service {

    public static final String ACTION_START = "dev.jumaoqaq.toolbox.app.VIDEO_START";
    public static final String ACTION_CANCEL = "dev.jumaoqaq.toolbox.app.VIDEO_CANCEL";
    public static final String EXTRA_URL = "url";

    public static final int IDLE = 0;
    public static final int PARSING = 1;
    public static final int DOWNLOADING = 2;
    public static final int MERGING = 3;
    public static final int SAVING = 4;
    public static final int DONE = 5;
    public static final int ERROR = 6;
    public static final int CANCELLED = 7;

    private static final String CHANNEL = "video_download";
    private static final int NOTIF = 0x8A21;
    private static final int NOTIF_DONE = 0x8A22;
    private static final int NOTIF_ERR = 0x8A23;

    public static class Snapshot {
        public int state = IDLE;
        public String message = "";
        public String title = "";
        public String platform = "";
        public String quality = "";
        public float progress;
        public String outputUri = "";
        public String outputName = "";
        public boolean canCancel;

        Snapshot copy() {
            Snapshot s = new Snapshot();
            s.state = state;
            s.message = message;
            s.title = title;
            s.platform = platform;
            s.quality = quality;
            s.progress = progress;
            s.outputUri = outputUri;
            s.outputName = outputName;
            s.canCancel = canCancel;
            return s;
        }
    }

    public interface Listener {
        void onState(Snapshot s);
    }

    private static final Object LOCK = new Object();
    private static Snapshot state = new Snapshot();
    private static Listener listener;

    private volatile boolean cancelled;
    private volatile HttpURLConnection active;
    private Worker worker;

    public static void start(Context c, String text) {
        Intent i = new Intent(c, VideoDownloadService.class);
        i.setAction(ACTION_START);
        i.putExtra(EXTRA_URL, text);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    public static void cancel(Context c) {
        Intent i = new Intent(c, VideoDownloadService.class);
        i.setAction(ACTION_CANCEL);
        try {
            c.startService(i);
        } catch (Exception ignored) {
        }
    }

    public static Snapshot snapshot() {
        synchronized (LOCK) {
            return state.copy();
        }
    }

    public static void setListener(Listener l) {
        Snapshot now;
        synchronized (LOCK) {
            listener = l;
            now = state.copy();
        }
        if (l != null) l.onState(now);
    }

    public static void clearListener(Listener l) {
        synchronized (LOCK) {
            if (listener == l) listener = null;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? "" : intent.getAction();
        if (ACTION_CANCEL.equals(action)) {
            cancelled = true;
            HttpURLConnection c = active;
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Exception ignored) {
                }
            }
            if (worker != null) worker.interrupt();
            update(CANCELLED, "已取消", 0f, false);
            if (worker == null) {
                stopForeground(true);
                stopSelf();
            }
            return START_NOT_STICKY;
        }

        if (!ACTION_START.equals(action)) {
            return START_NOT_STICKY;
        }
        String text = intent.getStringExtra(EXTRA_URL);
        if (text == null || text.trim().length() == 0) {
            return START_NOT_STICKY;
        }
        if (worker != null && worker.isAlive()) {
            return START_NOT_STICKY;
        }
        cancelled = false;
        state = new Snapshot();
        update(PARSING, "正在解析链接…", 0f, false);
        startForegroundCompat("正在解析链接…", "", true, 0);
        worker = new Worker(text.trim());
        worker.start();
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        cancelled = true;
        HttpURLConnection c = active;
        if (c != null) {
            try {
                c.disconnect();
            } catch (Exception ignored) {
            }
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ===================== 状态 / 通知 =====================

    private void update(int st, String msg, float progress, boolean canCancel) {
        Snapshot s;
        synchronized (LOCK) {
            state.state = st;
            state.message = msg == null ? "" : msg;
            state.progress = Math.max(0f, Math.min(1f, progress));
            state.canCancel = canCancel;
            s = state.copy();
        }
        Listener l;
        synchronized (LOCK) {
            l = listener;
        }
        if (l != null) {
            try {
                l.onState(s);
            } catch (Exception ignored) {
            }
        }
        if (st == PARSING || st == DOWNLOADING || st == MERGING || st == SAVING) {
            String title = s.title.length() > 0 ? s.title : "视频下载";
            startForegroundCompat(title, s.message, st == PARSING, (int) (s.progress * 100));
        }
    }

    private void updateMeta(VideoParser.Result r) {
        synchronized (LOCK) {
            state.title = r.title;
            state.platform = r.platform;
            state.quality = r.quality;
            state.outputName = r.fileName;
        }
        Listener l;
        synchronized (LOCK) {
            l = listener;
        }
        if (l != null) {
            try {
                l.onState(snapshot());
            } catch (Exception ignored) {
            }
        }
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "视频下载",
                NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("视频链接下载进度");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
    }

    private Notification.Builder builder(String title, String text, boolean indeterminate, int progress) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title == null ? "视频下载" : title)
                .setContentText(text == null ? "" : text)
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .setShowWhen(false);
        if (indeterminate) b.setProgress(100, 0, true);
        else b.setProgress(100, Math.max(0, Math.min(100, progress)), false);
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        b.setContentIntent(PendingIntent.getActivity(this, 20, open, pendingFlags()));
        Intent cancel = new Intent(this, VideoDownloadService.class).setAction(ACTION_CANCEL);
        b.addAction(0, "取消", PendingIntent.getService(this, 21, cancel, pendingFlags()));
        return b;
    }

    private int pendingFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
    }

    private void startForegroundCompat(String title, String text, boolean indeterminate, int progress) {
        Notification n = builder(title, text, indeterminate, progress).build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIF, n);
        }
    }

    private void finishNotification(int stateCode, String title, String text, Uri openUri) {
        stopForeground(true);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_download)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(true);
        if (openUri != null) {
            // 直接拉起 App 内置播放器；不再发 ACTION_VIEW 跳系统播放器。
            Intent i = new Intent(this, MainActivity.class);
            i.putExtra(MainActivity.EXTRA_VIDEO_URI, openUri.toString());
            i.putExtra(MainActivity.EXTRA_VIDEO_TITLE, title);
            i.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(this, 22, i, pendingFlags());
            b.setContentIntent(pi);
            b.addAction(0, "打开", pi);
        }
        nm.notify(stateCode == DONE ? NOTIF_DONE : NOTIF_ERR, b.build());
        stopSelf();
    }

    // ===================== 任务 =====================

    private final class Worker extends Thread {
        private final String raw;

        Worker(String raw) {
            this.raw = raw;
        }

        @Override
        public void run() {
            File dir = new File(getExternalFilesDir(null), "video_tmp");
            if (!dir.exists()) dir.mkdirs();
            File video = null;
            File audio = null;
            File merged = null;
            try {
                update(PARSING, "正在解析链接…", 0f, true);
                VideoParser.Result r = VideoParser.parse(raw);
                if (cancelled) throw new Cancelled();
                updateMeta(r);
                update(DOWNLOADING, "准备下载 " + r.quality, 0.01f, true);

                String tag = String.valueOf(System.currentTimeMillis());
                video = new File(dir, "v_" + tag + ".part");
                audio = new File(dir, "a_" + tag + ".part");
                merged = new File(dir, "m_" + tag + ".mp4");

                long vs = probe(r.videoUrl, r.userAgent, r.referer);
                long as = r.audioUrl == null || r.audioUrl.length() == 0 ? 0
                        : probe(r.audioUrl, r.userAgent, r.referer);
                long total = Math.max(0, vs) + Math.max(0, as);

                final long fTotal = total;
                final long fVs = vs;
                final long fAs = as;
                final boolean hasAudio = r.audioUrl != null && r.audioUrl.length() > 0;
                download(r.videoUrl, r.backupVideoUrl, video, r.userAgent, r.referer,
                        new Progress() {
                            @Override
                            public void on(long done, long size) {
                                float end = hasAudio ? 0.72f : 0.90f;
                                float base = 0.02f;
                                if (fTotal > 0) {
                                    update(DOWNLOADING, "下载视频 " + pct(done, size),
                                            base + (end - base) * ratio(done, size), true);
                                } else {
                                    update(DOWNLOADING, "下载视频 " + pct(done, size),
                                            base + (end - base) * 0.5f, true);
                                }
                            }
                        });

                if (cancelled) throw new Cancelled();

                if (hasAudio) {
                    download(r.audioUrl, r.backupAudioUrl, audio, r.userAgent, r.referer,
                            new Progress() {
                                @Override
                                public void on(long done, long size) {
                                    if (fTotal > 0 && size > 0) {
                                        float p = 0.72f + 0.20f * ratio(done, size);
                                        update(DOWNLOADING, "下载音频 " + pct(done, size), p, true);
                                    } else {
                                        update(DOWNLOADING, "下载音频 " + pct(done, size), 0.82f, true);
                                    }
                                }
                            });
                }

                if (cancelled) throw new Cancelled();
                update(MERGING, "正在合并音视频…", 0.94f, true);

                if (hasAudio) {
                    try {
                        mux(video, audio, merged);
                    } catch (Exception e) {
                        // B站 DASH 在个别机型上解不开时，退回 720P 渐进 MP4。
                        if (r.fallbackMuxedUrl != null && r.fallbackMuxedUrl.length() > 0) {
                            update(MERGING, "合并失败，改用 " + r.fallbackQuality + "…", 0.94f, true);
                            delete(merged);
                            download(r.fallbackMuxedUrl, "", merged, r.userAgent, r.referer,
                                    new Progress() {
                                        @Override
                                        public void on(long done, long size) {
                                            update(DOWNLOADING, "备用 " + pct(done, size),
                                                    0.94f, true);
                                        }
                                    });
                        } else {
                            throw e;
                        }
                    }
                } else {
                    copy(video, merged);
                }

                if (cancelled) throw new Cancelled();
                update(SAVING, "正在保存到相册…", 0.98f, true);
                Uri uri = save(merged, r.fileName);
                String out = uri == null ? "" : uri.toString();
                synchronized (LOCK) {
                    state.outputUri = out;
                    state.outputName = r.fileName;
                    state.state = DONE;
                    state.message = "已保存到相册";
                    state.progress = 1f;
                    state.canCancel = false;
                }
                Listener l;
                synchronized (LOCK) {
                    l = listener;
                }
                if (l != null) {
                    try {
                        l.onState(snapshot());
                    } catch (Exception ignored) {
                    }
                }
                finishNotification(DONE, "视频已保存", r.fileName, uri);
            } catch (Cancelled e) {
                update(CANCELLED, "已取消", 0f, false);
                finishNotification(ERROR, "已取消下载", "", null);
            } catch (Throwable e) {
                String msg = e.getMessage();
                if (msg == null || msg.length() == 0) msg = e.getClass().getSimpleName();
                update(ERROR, msg, 0f, false);
                finishNotification(ERROR, "下载失败", msg, null);
            } finally {
                active = null;
                delete(video);
                delete(audio);
                delete(merged);
                worker = null;
            }
        }
    }

    private interface Progress {
        void on(long done, long size);
    }

    private static class Cancelled extends Exception {
    }

    private static float ratio(long done, long size) {
        if (size <= 0) return 0f;
        return Math.max(0f, Math.min(1f, (float) done / (float) size));
    }

    private static String pct(long done, long size) {
        if (size <= 0) return human(done);
        return (int) (ratio(done, size) * 100) + "%";
    }

    private static String human(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return (n / 1024) + " KB";
        return String.format(java.util.Locale.US, "%.1f MB", n / 1024.0 / 1024.0);
    }

    // ===================== 下载 =====================

    private long probe(String url, String ua, String referer) {
        HttpURLConnection c = null;
        try {
            c = open(url, ua, referer);
            c.setRequestProperty("Range", "bytes=0-0");
            int code = c.getResponseCode();
            String cr = c.getHeaderField("Content-Range");
            if (cr != null) {
                int slash = cr.lastIndexOf('/');
                if (slash >= 0) return Long.parseLong(cr.substring(slash + 1).trim());
            }
            long n = contentLength(c);
            return n > 0 ? n : -1;
        } catch (Exception e) {
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static long contentLength(HttpURLConnection c) {
        String s = c.getHeaderField("Content-Length");
        if (s != null) {
            try {
                return Long.parseLong(s.trim());
            } catch (Exception ignored) {
            }
        }
        // getContentLengthLong 是 API 24 才有的；minSdk 21 只能退回 int 版本。
        int n = c.getContentLength();
        return n > 0 ? n : -1;
    }

    private void download(String url, String backup, File out, String ua, String referer,
                          Progress cb) throws Exception {
        if (url == null || url.length() == 0) throw new Exception("视频地址为空");
        try {
            downloadOne(url, out, ua, referer, cb);
        } catch (Exception first) {
            if (backup != null && backup.length() > 0 && !backup.equals(url)) {
                delete(out);
                downloadOne(backup, out, ua, referer, cb);
            } else {
                throw first;
            }
        }
    }

    private void downloadOne(String url, File out, String ua, String referer, Progress cb)
            throws Exception {
        String cur = url;
        for (int redirect = 0; redirect < 8; redirect++) {
            HttpURLConnection c = open(cur, ua, referer);
            active = c;
            c.setRequestProperty("Accept-Encoding", "identity");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new IOException("下载跳转无地址");
                cur = new URL(new URL(cur), loc).toString();
                continue;
            }
            if (code < 200 || code >= 300) {
                c.disconnect();
                throw new IOException("下载失败 HTTP " + code);
            }
            long size = contentLength(c);
            InputStream in = new BufferedInputStream(c.getInputStream(), 65536);
            OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 65536);
            byte[] buf = new byte[65536];
            long done = 0;
            long last = 0;
            int n;
            try {
                while ((n = in.read(buf)) >= 0) {
                    if (cancelled) throw new Cancelled();
                    os.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - last > 180) {
                        last = now;
                        if (cb != null) cb.on(done, size);
                    }
                }
                os.flush();
            } finally {
                try {
                    os.close();
                } catch (Exception ignored) {
                }
                try {
                    in.close();
                } catch (Exception ignored) {
                }
                c.disconnect();
                active = null;
            }
            if (size > 0 && done < size) {
                throw new IOException("下载不完整，请重试");
            }
            if (cb != null) cb.on(done, size > 0 ? size : done);
            return;
        }
        throw new IOException("下载跳转过多");
    }

    private HttpURLConnection open(String url, String ua, String referer) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", ua == null ? "Mozilla/5.0" : ua);
        if (referer != null && referer.length() > 0) c.setRequestProperty("Referer", referer);
        c.setRequestProperty("Accept", "*/*");
        return c;
    }

    // ===================== 合并 =====================

    private void mux(File video, File audio, File out) throws Exception {
        MediaExtractor ve = new MediaExtractor();
        MediaExtractor ae = new MediaExtractor();
        MediaMuxer mux = null;
        try {
            ve.setDataSource(video.getAbsolutePath());
            ae.setDataSource(audio.getAbsolutePath());
            int vt = firstTrack(ve, "video/");
            int at = firstTrack(ae, "audio/");
            if (vt < 0) throw new Exception("视频流里没有画面");
            if (at < 0) throw new Exception("音频流里没有声音");

            MediaFormat vf = ve.getTrackFormat(vt);
            MediaFormat af = ae.getTrackFormat(at);
            ve.selectTrack(vt);
            ae.selectTrack(at);

            mux = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int vTrack = mux.addTrack(vf);
            int aTrack = mux.addTrack(af);
            if (vf.containsKey(MediaFormat.KEY_ROTATION)) {
                try {
                    mux.setOrientationHint(vf.getInteger(MediaFormat.KEY_ROTATION));
                } catch (Exception ignored) {
                }
            }
            mux.start();
            copyTrack(ve, vTrack, mux);
            copyTrack(ae, aTrack, mux);
            mux.stop();
        } finally {
            try {
                if (mux != null) mux.release();
            } catch (Exception ignored) {
            }
            try {
                ve.release();
            } catch (Exception ignored) {
            }
            try {
                ae.release();
            } catch (Exception ignored) {
            }
        }
    }

    private static int firstTrack(MediaExtractor ex, String prefix) {
        for (int i = 0; i < ex.getTrackCount(); i++) {
            String mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) return i;
        }
        return -1;
    }

    private static void copyTrack(MediaExtractor ex, int outTrack, MediaMuxer mux) {
        ByteBuffer buf = ByteBuffer.allocateDirect(4 * 1024 * 1024);
        android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();
        while (true) {
            int size = ex.readSampleData(buf, 0);
            if (size < 0) break;
            info.offset = 0;
            info.size = size;
            info.presentationTimeUs = ex.getSampleTime();
            info.flags = ex.getSampleFlags();
            mux.writeSampleData(outTrack, buf, info);
            if (!ex.advance()) break;
        }
    }

    // ===================== 保存 =====================

    private Uri save(File src, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            cv.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            cv.put(MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/哈威工具箱");
            cv.put(MediaStore.Video.Media.IS_PENDING, 1);
            Uri uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new Exception("相册不可写");
            OutputStream os = null;
            InputStream in = null;
            try {
                os = cr.openOutputStream(uri);
                if (os == null) throw new Exception("打开相册文件失败");
                in = new BufferedInputStream(new FileInputStream(src), 65536);
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) >= 0) os.write(buf, 0, n);
                os.flush();
            } catch (Exception e) {
                try {
                    cr.delete(uri, null, null);
                } catch (Exception ignored) {
                }
                throw e;
            } finally {
                try {
                    if (in != null) in.close();
                } catch (Exception ignored) {
                }
                try {
                    if (os != null) os.close();
                } catch (Exception ignored) {
                }
            }
            ContentValues fin = new ContentValues();
            fin.put(MediaStore.Video.Media.IS_PENDING, 0);
            cr.update(uri, fin, null, null);
            return uri;
        }

        File dir = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_MOVIES), "哈威工具箱");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建相册目录");
        File dst = unique(dir, name);
        copy(src, dst);
        MediaScannerConnection.scanFile(this, new String[]{dst.getAbsolutePath()},
                new String[]{"video/mp4"}, null);
        // 不能返回 file://：Android 7+ 通过通知/Intent 打开会触发 FileUriExposedException。
        return FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", dst);
    }

    private static File unique(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            File n = new File(dir, base + " (" + i + ")" + ext);
            if (!n.exists()) return n;
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    private static void copy(File src, File dst) throws Exception {
        InputStream in = new BufferedInputStream(new FileInputStream(src), 65536);
        OutputStream os = new BufferedOutputStream(new FileOutputStream(dst), 65536);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) >= 0) os.write(buf, 0, n);
            os.flush();
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            try {
                os.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void delete(File f) {
        if (f == null) return;
        try {
            if (f.exists()) f.delete();
        } catch (Exception ignored) {
        }
    }
}
