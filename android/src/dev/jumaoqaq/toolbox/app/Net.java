package dev.jumaoqaq.toolbox.app;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 极简 HTTP 客户端 + JSON 解析，只依赖 framework，不引第三方库。 */
public class Net {

    public static final String API = "https://teacher-rating-api.pages.dev";

    private static android.content.Context appCtx;
    private static AuthExpired authCb;

    /** 401：token 过期/被踢。统一清账号并通知界面，不再让 App 假装还登录着。 */
    public interface AuthExpired {
        void onExpired();
    }

    public static void init(android.content.Context c) {
        appCtx = c == null ? null : c.getApplicationContext();
    }

    public static void setAuthExpired(AuthExpired cb) {
        authCb = cb;
    }

    private static void expire() {
        android.content.Context c = appCtx;
        if (c == null || !Account.loggedIn(c)) return;
        Account.clear(c);
        AuthExpired cb = authCb;
        if (cb != null) {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                @Override
                public void run() {
                    AuthExpired x = authCb;
                    if (x != null) x.onExpired();
                }
            });
        }
    }

    /** 当前有没有可用网络；只用来显示提示，不阻断本地计算。 */
    public static boolean online(android.content.Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    c.getSystemService(android.content.Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            android.net.NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Exception e) {
            return true;
        }
    }

    public interface Cb {
        void ok(Object json);

        void fail(String msg);
    }

    /** 服务端明确回 401：和普通网络错误分开，便于统一清登录态。 */
    static class UnauthorizedException extends IOException {
        UnauthorizedException(String msg) {
            super(msg);
        }
    }

    /** 把异常翻译成用户看得懂的一句话（界面上不再出现 Connection reset 这种原文）。 */
    public static String human(Throwable e, String fallback) {
        if (e == null) return fallback;
        String n = e.getClass().getSimpleName();
        String m = e.getMessage() == null ? "" : e.getMessage();
        if (e instanceof java.net.UnknownHostException
                || m.contains("Unable to resolve host")) {
            return "网络好像没连上，检查一下 Wi-Fi 或流量";
        }
        if (e instanceof java.net.SocketTimeoutException || m.contains("timeout")) {
            return "等太久了，网速有点慢，再试一次";
        }
        if (e instanceof java.net.ConnectException || m.contains("Connection reset")
                || m.contains("failed to connect")) {
            return "连不上服务器，稍后再试";
        }
        if (e instanceof javax.net.ssl.SSLException) {
            return "安全连接失败，换个网络再试";
        }
        if (e instanceof UnauthorizedException) {
            return m.length() > 0 ? m : "登录过期了，重新登录一下";
        }
        if (m.length() > 0 && !m.matches("^[\\x00-\\x7F]*$")) return m;   // 服务端给的中文直接用
        if (m.length() > 0 && m.startsWith("请求失败")) return m;
        if (fallback != null) return fallback;
        return "网络不太顺，点下面重试一下";
    }

    /** 在后台线程发起请求，回到主线程回调。 */
    public static void call(final String method, final String path, final String body,
                            final String token, final Cb cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String txt = request(method, path, body, token);
                    final Object j = Json.parse(txt);
                    android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
                    h.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.ok(j);
                        }
                    });
                } catch (final Exception e) {
                    if (e instanceof UnauthorizedException && token != null && token.length() > 0) {
                        expire();
                    }
                    final String msg = human(e, null);
                    android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
                    h.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.fail(msg);
                        }
                    });
                }
            }
        }).start();
    }

    /** 抓任意 URL 的原始文本（用于读网页版 index.html 里的版本号）。 */
    public interface CbText {
        void ok(String text);

        void fail(String msg);
    }

    public static void getText(final String fullUrl, final CbText cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final String txt = fetchText(fullUrl);
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                        @Override
                        public void run() {
                            cb.ok(txt);
                        }
                    });
                } catch (final Exception e) {
                    final String msg = human(e, null);
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                        @Override
                        public void run() {
                            cb.fail(msg);
                        }
                    });
                }
            }
        }).start();
    }

    public static String fetchText(String fullUrl) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(fullUrl).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(12000);
        c.setReadTimeout(12000);
        c.setRequestProperty("accept", "text/html,*/*");
        c.setRequestProperty("cache-control", "no-cache");
        int code = c.getResponseCode();
        String txt = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
        if (code >= 400) throw new IOException("请求失败（" + code + "）");
        return txt;
    }

    public static String request(String method, String path, String body, String token) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(API + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestProperty("accept", "application/json");
        if (body != null) c.setRequestProperty("content-type", "application/json");
        if (token != null && token.length() > 0) {
            c.setRequestProperty("authorization", "Bearer " + token);
        }
        if (body != null) {
            c.setDoOutput(true);
            OutputStream os = c.getOutputStream();
            os.write(body.getBytes("UTF-8"));
            os.close();
        }
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String txt = read(is);
        if (code >= 400) {
            String msg = "请求失败（" + code + "）";
            try {
                Map<String, Object> m = Json.obj(Json.parse(txt));
                if (m != null && m.containsKey("message")) msg = Json.str(m, "message", msg);
            } catch (Exception ignore) {
            }
            if (code == 401) throw new UnauthorizedException(msg);
            throw new IOException(msg);
        }
        return txt;
    }

    private static String read(InputStream is) throws IOException {
        if (is == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
        is.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    /** 下载进度回调（已下载字节数，总字节数；总长未知时为 -1）。 */
    public interface CbProgress {
        void on(long done, long total);
    }

    /** 后台把 URL 内容下载到文件（App 自动更新拉 apk 用）。ok 回调带字节数。 */
    public static void downloadToFile(final String fullUrl, final java.io.File out,
                                      final CbText cb) {
        downloadToFile(fullUrl, out, null, cb);
    }

    /**
     * 带进度的版本。progress 可为 null；回调已切回主线程且做了 ~50ms 节流，
     * 可以直接在里面刷 UI。
     */
    public static void downloadToFile(final String fullUrl, final java.io.File out,
                                      final CbProgress progress, final CbText cb) {
        downloadToFile(fullUrl, out, null, null, progress, cb);
    }

    /** 部分站点/CDN 会拒绝默认的 Java/xxx UA，统一伪装成 WebView 的浏览器 UA。 */
    private static final String DL_UA = "Mozilla/5.0 (Linux; Android; wv) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 "
            + "Chrome/120.0 Mobile Safari/537.36";

    /**
     * 带登录态与来源页的版本——内嵌站点（哈威文件空间、2ketang）的下载接口都要求登录：
     * 不带 Cookie 会直接回 401，表现出来的就是「网页能登录、点下载却失败」。
     * 跳转到对象存储 / CDN 时 Cookie 与 Referer 会重新带上（HttpURLConnection 自动
     * 跟随跳转时会把这两个头丢掉，所以这里手动跟，最多 5 跳）。
     */
    public static void downloadToFile(final String fullUrl, final java.io.File out,
                                      final String cookie, final String referer,
                                      final CbProgress progress, final CbText cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                Exception err = null;
                long total = 0;
                try {
                    HttpURLConnection c = openFollowing(fullUrl, cookie, referer);
                    InputStream is = c.getInputStream();
                    try {
                        final long len = c.getContentLength();   // -1 表示服务器没给
                        java.io.File dir = out.getParentFile();
                        if (dir != null && !dir.isDirectory()) dir.mkdirs();
                        java.io.BufferedOutputStream fo = new java.io.BufferedOutputStream(
                                new java.io.FileOutputStream(out), 128 * 1024);
                        try {
                            // 2.11.0：8KB 小缓冲在弱网 / 高延迟链路下读得太碎，下载速度上不去；
                            // 改成 128KB 读 + 128KB 缓冲写盘（不改变 Cookie / 跳转 / 进度逻辑）。
                            byte[] buf = new byte[128 * 1024];
                            int n;
                            long lastPush = 0;
                            while ((n = is.read(buf)) > 0) {
                                fo.write(buf, 0, n);
                                total += n;
                                if (progress != null) {
                                    long now = System.currentTimeMillis();
                                    if (now - lastPush >= 50) {   // 节流：别每 8KB 就发一次
                                        lastPush = now;
                                        postProgress(progress, total, len);
                                    }
                                }
                            }
                            fo.flush();
                        } finally {
                            try { fo.close(); } catch (Exception ignored) {}
                        }
                        if (progress != null) postProgress(progress, total, len);
                    } finally {
                        try { is.close(); } catch (Exception ignored) {}
                    }
                    if (total < 1024) throw new IOException("下载内容过小（" + total + " B）");
                } catch (Exception e) {
                    err = e;
                    //noinspection ResultOfMethodCallIgnored
                    out.delete();
                }
                final Exception ferr = err;
                final long ftotal = total;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        if (ferr == null) cb.ok(ftotal + " bytes");
                        else cb.fail(ferr.getMessage() == null
                                ? ferr.getClass().getSimpleName() : ferr.getMessage());
                    }
                });
            }
        }).start();
    }

    /**
     * 手动跟随跳转：HttpURLConnection 自动跟随时会在跨主机跳转里丢掉手工设置的
     * Cookie / Referer，对象存储下载十有八九就挂在这一步。最多跟 5 跳。
     * 返回的连接状态码已保证 &lt; 400。
     */
    private static HttpURLConnection openFollowing(String url, String cookie, String referer)
            throws java.io.IOException {
        String u = url;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
            c.setRequestMethod("GET");
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", DL_UA);
            if (cookie != null && cookie.length() > 0) c.setRequestProperty("Cookie", cookie);
            if (referer != null && referer.length() > 0) c.setRequestProperty("Referer", referer);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || loc.length() == 0) {
                    throw new java.io.IOException("跳转没给地址（HTTP " + code + "）");
                }
                u = new URL(new URL(u), loc).toString();
                continue;
            }
            if (code >= 400) {
                c.disconnect();
                // 401/403 基本都是「登录态没带过去」或会话过期，直接说人话
                throw new java.io.IOException(code == 401 || code == 403
                        ? "登录状态失效（HTTP " + code + "），回文件空间重新登录后再试"
                        : "HTTP " + code);
            }
            return c;
        }
        throw new java.io.IOException("跳转次数过多");
    }

    private static void postProgress(final CbProgress p, final long done, final long total) {        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                p.on(done, total);
            }
        });
    }

    /**
     * 点「下载安装包」后才调用：App 自己下载 apk 到私有目录，下完直接用 FileProvider
     * 拉起安装界面。不碰系统 DownloadManager（部分 ROM 会冻结它，enqueue 不报错却不下）。
     */
    public static void downloadAndInstall(final android.app.Activity a, String url, final String fileName) {
        final Ui.Dlg pd = Ui.progress(a, "正在下载更新", fileName);
        java.io.File base = a.getExternalFilesDir(null);
        if (base == null) base = a.getCacheDir();
        final java.io.File out = new java.io.File(new java.io.File(base, "update"), fileName);
        downloadToFile(url, out, new CbProgress() {
                    @Override
                    public void on(long done, long total) {
                        pd.set(done, total);
                    }
                }, new CbText() {
                    @Override
                    public void ok(String s) {
                        pd.dismiss();
                        try {
                            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                                    a, "dev.jumaoqaq.toolbox.app.fileprovider", out);
                            android.content.Intent i = new android.content.Intent(
                                    android.content.Intent.ACTION_VIEW);
                            i.setDataAndType(uri, "application/vnd.android.package-archive");
                            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                                    | android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            a.startActivity(i);
                        } catch (Exception e) {
                            Ui.toast(a, "安装界面打不开，请到文件管理器找到安装包手动安装");
                        }
                    }

                    @Override
                    public void fail(String msg) {
                        pd.dismiss();
                        Ui.toast(a, "下载失败（" + msg + "）");
                    }
                });
    }

    /**
     * 交给系统 DownloadManager 直接下载到公共「下载」目录，通知栏可见，
     * 完成通知点开即可安装 apk。成功入队返回 true，失败返回 false 由调用方兜底。
     */
    public static boolean downloadToPublic(android.content.Context c, String url, String fileName) {
        try {
            android.app.DownloadManager.Request rq = new android.app.DownloadManager.Request(
                    android.net.Uri.parse(url));
            rq.setNotificationVisibility(
                    android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            rq.setDestinationInExternalPublicDir(
                    android.os.Environment.DIRECTORY_DOWNLOADS, fileName);
            rq.setMimeType("application/vnd.android.package-archive");
            android.app.DownloadManager dm = (android.app.DownloadManager)
                    c.getSystemService(android.content.Context.DOWNLOAD_SERVICE);
            dm.enqueue(rq);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ================= JSON =================

    public static class Json {

        public static Object parse(String s) {
            if (s == null) return null;
            P p = new P(s);
            p.ws();
            Object v = p.val();
            return v;
        }

        @SuppressWarnings("unchecked")
        public static Map<String, Object> obj(Object o) {
            return o instanceof Map ? (Map<String, Object>) o : new LinkedHashMap<String, Object>();
        }

        @SuppressWarnings("unchecked")
        public static List<Object> arr(Object o) {
            return o instanceof List ? (List<Object>) o : new ArrayList<Object>();
        }

        public static List<Object> arr(Map<String, Object> m, String key) {
            Object v = m.get(key);
            return arr(v);
        }

        public static String str(Map<String, Object> m, String key, String def) {
            if (m == null) return def;
            Object v = m.get(key);
            if (v == null) return def;
            if (v instanceof String) return (String) v;
            if (v instanceof Double) return Calc.num((Double) v);
            // Long 不走 Calc.num（double 途径），直接原样输出
            return String.valueOf(v);
        }

        public static double num(Map<String, Object> m, String key, double def) {
            if (m == null) return def;
            Object v = m.get(key);
            if (v instanceof Number) return ((Number) v).doubleValue();
            if (v instanceof String) return Calc.parse((String) v);
            return def;
        }

        public static long lng(Map<String, Object> m, String key, long def) {
            double d = num(m, key, Double.NaN);
            return Double.isNaN(d) ? def : (long) d;
        }

        public static boolean bool(Map<String, Object> m, String key, boolean def) {
            if (m == null) return def;
            Object v = m.get(key);
            if (v instanceof Boolean) return (Boolean) v;
            // 后端 SQLite 的布尔值序列化成 0/1，这里必须兼容，否则管理员永远是 false
            if (v instanceof Number) return ((Number) v).doubleValue() != 0;
            if (v instanceof String) {
                String s = ((String) v).trim();
                return "1".equals(s) || "true".equalsIgnoreCase(s);
            }
            return def;
        }

        /** 把 parse 出来的 Map/List 序列化回 JSON 文本（给本地缓存用，与 parse 配对）。 */
        public static String write(Object v) {
            StringBuilder sb = new StringBuilder();
            wr(v, sb);
            return sb.toString();
        }

        @SuppressWarnings("unchecked")
        private static void wr(Object v, StringBuilder sb) {
            if (v == null) {
                sb.append("null");
            } else if (v instanceof Map) {
                sb.append('{');
                boolean first = true;
                for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) {
                    if (!first) sb.append(',');
                    first = false;
                    wr(e.getKey(), sb);
                    sb.append(':');
                    wr(e.getValue(), sb);
                }
                sb.append('}');
            } else if (v instanceof List) {
                sb.append('[');
                boolean first = true;
                for (Object o : (List<Object>) v) {
                    if (!first) sb.append(',');
                    first = false;
                    wr(o, sb);
                }
                sb.append(']');
            } else if (v instanceof Number || v instanceof Boolean) {
                sb.append(v.toString());
            } else {
                String s = String.valueOf(v);
                sb.append('"');
                for (int i = 0; i < s.length(); i++) {
                    char ch = s.charAt(i);
                    if (ch == '"' || ch == '\\') sb.append('\\').append(ch);
                    else if (ch == '\n') sb.append("\\n");
                    else if (ch == '\r') sb.append("\\r");
                    else if (ch == '\t') sb.append("\\t");
                    else sb.append(ch);
                }
                sb.append('"');
            }
        }

        private static class P {
            private final String s;
            private int i;

            P(String s) {
                this.s = s;
            }

            void ws() {
                while (i < s.length()) {
                    char c = s.charAt(i);
                    if (c == ' ' || c == '\n' || c == '\r' || c == '\t') i++;
                    else break;
                }
            }

            Object val() {
                ws();
                if (i >= s.length()) return null;
                char c = s.charAt(i);
                if (c == '{') return object();
                if (c == '[') return array();
                if (c == '"') return string();
                if (c == 't' && s.startsWith("true", i)) {
                    i += 4;
                    return Boolean.TRUE;
                }
                if (c == 'f' && s.startsWith("false", i)) {
                    i += 5;
                    return Boolean.FALSE;
                }
                if (c == 'n' && s.startsWith("null", i)) {
                    i += 4;
                    return null;
                }
                return number();
            }

            Map<String, Object> object() {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                i++;
                ws();
                if (i < s.length() && s.charAt(i) == '}') {
                    i++;
                    return m;
                }
                while (i < s.length()) {
                    ws();
                    if (i >= s.length() || s.charAt(i) != '"') break;
                    String k = string();
                    ws();
                    if (i < s.length() && s.charAt(i) == ':') i++;
                    Object v = val();
                    m.put(k, v);
                    ws();
                    if (i < s.length() && s.charAt(i) == ',') {
                        i++;
                        continue;
                    }
                    if (i < s.length() && s.charAt(i) == '}') {
                        i++;
                        break;
                    }
                    break;
                }
                return m;
            }

            List<Object> array() {
                List<Object> a = new ArrayList<Object>();
                i++;
                ws();
                if (i < s.length() && s.charAt(i) == ']') {
                    i++;
                    return a;
                }
                while (i < s.length()) {
                    Object v = val();
                    a.add(v);
                    ws();
                    if (i < s.length() && s.charAt(i) == ',') {
                        i++;
                        continue;
                    }
                    if (i < s.length() && s.charAt(i) == ']') {
                        i++;
                        break;
                    }
                    break;
                }
                return a;
            }

            String string() {
                StringBuilder b = new StringBuilder();
                i++;
                while (i < s.length()) {
                    char c = s.charAt(i++);
                    if (c == '"') break;
                    if (c == '\\' && i < s.length()) {
                        char e = s.charAt(i++);
                        switch (e) {
                            case 'n':
                                b.append('\n');
                                break;
                            case 't':
                                b.append('\t');
                                break;
                            case 'r':
                                b.append('\r');
                                break;
                            case 'b':
                                b.append('\b');
                                break;
                            case 'f':
                                b.append('\f');
                                break;
                            case 'u':
                                if (i + 4 <= s.length()) {
                                    try {
                                        b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                                        i += 4;
                                    } catch (Exception ignore) {
                                    }
                                }
                                break;
                            default:
                                b.append(e);
                        }
                    } else {
                        b.append(c);
                    }
                }
                return b.toString();
            }

            Object number() {
                int st = i;
                while (i < s.length()) {
                    char c = s.charAt(i);
                    if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') i++;
                    else break;
                }
                if (st == i) {
                    i++;
                    return null;
                }
                String t = s.substring(st, i);
                // 纯整数优先 Long：雨课堂的 id 是 18-19 位 long，double 只有 15-16 位
                // 有效数字，丢精度会让 leaf_type_id / slideshow_id 直接错掉
                if (t.indexOf('.') < 0 && t.indexOf('e') < 0 && t.indexOf('E') < 0) {
                    try {
                        return Long.valueOf(t);
                    } catch (Exception tooBig) {
                        // 超过 long 范围就退回 double
                    }
                }
                try {
                    return Double.valueOf(t);
                } catch (Exception e) {
                    return null;
                }
            }
        }
    }
}
