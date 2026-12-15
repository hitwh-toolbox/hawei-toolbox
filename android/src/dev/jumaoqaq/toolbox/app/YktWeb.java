package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;

/**
 * 用一个隐藏的 WebView 发雨课堂请求。
 *
 * <p>为什么不用 HttpURLConnection：在这台机器上 POST /api/v3/user/login/app 会收到一个
 * 没有 Server 头、Content-Length 为 0 的 404，而同一个请求用浏览器和 curl 都是正常的 200。
 * 那个 404 是中间层（CDN / 网关）吐的，改请求头改不掉。WebView 走的是 Chromium 的网络栈，
 * 和浏览器行为一致，能绕开这一层；顺带 Cookie 由 CookieManager 自己管，不用手拼。</p>
 *
 * <p>约束：只能在主线程调用，WebView 必须挂到窗口上才会真的加载页面。</p>
 */
public class YktWeb {

    public interface Cb {
        void ok(String text);

        void fail(String msg);
    }

    /**
     * 要读响应头的请求（课中签到要看 `set-auth` 里的一次性 Bearer）。
     * 头名统一小写，由 Chromium 的 Headers 给成小写。
     */
    public interface CbH {
        void ok(String text, Map<String, String> headers);

        void fail(String msg);
    }

    /** 课中课堂的 WebSocket 回调。页面里的原生 WebSocket，省掉自己实现 RFC6455。 */
    public interface WsCb {
        void onOpen();

        void onMessage(String text);

        void onClosed(String reason);
    }

    private static WebView web;
    private static FrameLayout holder;
    private static Activity host;
    private static boolean ready;
    private static int seq;

    private static final Map<String, Object> pending = new HashMap<String, Object>();
    private static final LinkedList<Task> queue = new LinkedList<Task>();

    private static class Task {
        final String method;
        final String path;
        final String body;
        final String ref;
        final Map<String, String> head;
        final Object cb;

        Task(String m, String p, String b, String r, Map<String, String> h, Object c) {
            method = m;
            path = p;
            body = b;
            ref = r;
            head = h;
            cb = c;
        }
    }

    /**
     * 页面里的 fetch 通道。凭据用 same-origin，Cookie 会自己带上。
     *
     * <p>第 4 参 ref 是 Referer：fetch 不允许手动设 Referer 头，但允许 referrer 选项
     * （须和页面同源）。考试 cover/gen_token 服务端校验来路，不带会被拒。</p>
     *
     * <p>第 5 参 hdr 是额外请求头（课中课堂的 Authorization: Bearer），
     * 第 6 参把响应头整个回传给 Java——`set-auth` 只出现在响应头里。</p>
     */
    private static final String JS_CALL =
            "(function(id,method,path,enc,ref,hdr){"
                    + "var opt={method:method,credentials:'same-origin',"
                    + "headers:{'content-type':'application/json','xtbz':'ykt','x-client':'app'}};"
                    + "if(ref&&ref.length){opt.referrer=decodeURIComponent(ref);}"
                    + "if(hdr&&hdr.length){try{var H=JSON.parse(decodeURIComponent(hdr));"
                    + "for(var k in H){opt.headers[k]=H[k];}}catch(e){}}"
                    // csrftoken 不是 HttpOnly，JS 能读到；Django 只比对 header 和 Cookie 是否一致
                    + "var m=document.cookie.match(/csrftoken=([^;]+)/);"
                    + "if(m){opt.headers['x-csrftoken']=m[1];}"
                    + "if(enc&&enc.length){opt.body=decodeURIComponent(enc);}"
                    + "fetch(path,opt).then(function(r){"
                    + "var hs={};try{r.headers.forEach(function(v,k){hs[k]=v;});}catch(e){}"
                    + "return r.text().then(function(t){"
                    + "window.YktBridge.done(id,r.status,r.url,t,JSON.stringify(hs));});"
                    + "}).catch(function(e){window.YktBridge.error(id,''+e);});"
                    + "})";

    // ================= 通道 =================

    public static void call(final Activity a, final String method, final String path,
                            final String body, final Cb cb) {
        call(a, method, path, body, null, cb);
    }

    /** 带 Referer 的请求（考试 cover/gen_token 要校验来路）。 */
    public static void call(final Activity a, final String method, final String path,
                            final String body, final String referrer, final Cb cb) {
        callH(a, method, path, body, referrer, null, new CbH() {
            @Override
            public void ok(String text, Map<String, String> headers) {
                cb.ok(text);
            }

            @Override
            public void fail(String msg) {
                cb.fail(msg);
            }
        });
    }

    /** 完整版：额外请求头 + 响应头。 */
    public static void callH(final Activity a, final String method, final String path,
                             final String body, final String referrer,
                             final Map<String, String> head, final CbH cb) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web == null || host != a) init(a);
                if (!ready) {
                    queue.add(new Task(method, path, body, referrer, head, cb));
                    return;
                }
                fire(method, path, body, referrer, head, cb);
            }
        });
    }

    private static void init(Activity a) {
        destroy();
        host = a;
        ready = false;

        web = new WebView(a);
        WebSettings st = web.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setCacheMode(WebSettings.LOAD_DEFAULT);
        web.addJavascriptInterface(new Bridge(), "YktBridge");
        web.setWebViewClient(new WebViewClient() {
            /**
             * 这个页面未登录时会不停跳到移动版登录页（/m/v2 和 /web/?next=... 来回踢），
             * 每跳一次 JS 上下文就被销毁一次，发出去的 fetch 永远回不来。
             * 所以这里一律拦下，让文档停在原地，只当一个同源的宿主页面用。
             */
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return true;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v,
                                                    android.webkit.WebResourceRequest req) {
                return true;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                super.onPageFinished(v, url);
                if (ready) return;
                android.util.Log.i("YktWeb", "pageFinished " + url);
                ready = true;
                // 等首屏脚本跑完再发，太早的话页面还没稳定
                v.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        drain();
                    }
                }, 600);
            }

            @Override
            public void onReceivedError(WebView v, int code, String desc, String url) {
                android.util.Log.w("YktWeb", "pageError " + code + " " + desc + " " + url);
            }
        });

        // 必须留在可视区域内：放到屏幕外会被 Chromium 当成后台页，JS 和 fetch 会被节流到不执行。
        // 用 1x1 + 近乎全透明放在左上角，用户看不见，但页面仍算可见。
        holder = new FrameLayout(a);
        holder.setLayoutParams(new ViewGroup.LayoutParams(1, 1));
        holder.setX(0);
        holder.setY(0);
        holder.setAlpha(0.01f);
        holder.addView(web, new FrameLayout.LayoutParams(1, 1));
        ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
        root.addView(holder);

        // 不加载远端页面：那个页面未登录会 302 到移动版登录页，跳一次 JS 上下文就没了。
        // 用一个本地空白页，把 baseUrl 设成雨课堂域名 —— origin 对了，相对路径的 fetch
        // 就是同源请求，Cookie 也会自动带上。
        web.loadDataWithBaseURL(Ykt.BASE + "/",
                "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head><body></body></html>",
                "text/html", "UTF-8", null);

        // 页面要是加载不出来（断网、被拦），队伍会永远堵着，这里兜一个上限
        web.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (ready) return;
                ready = true;
                drain();
            }
        }, 8000);
    }

    private static void drain() {
        while (!queue.isEmpty()) {
            Task t = queue.poll();
            fire(t.method, t.path, t.body, t.ref, t.head, t.cb);
        }
        if (pendingWs != null) {
            PendingWs w = pendingWs;
            pendingWs = null;
            fireWs(w.url, w.hello, w.cb);
        }
    }

    /** Activity 销毁时释放隐藏 WebView，避免静态字段把 Activity/整棵视图树一直攥住。 */
    public static void release(Activity a) {
        if (host == a) destroy();
    }

    private static void destroy() {
        if (web != null) {
            try {
                web.stopLoading();
                web.removeJavascriptInterface("YktBridge");
            } catch (Exception ignore) {
            }
            if (holder != null) {
                ViewGroup p = (ViewGroup) holder.getParent();
                if (p != null) p.removeView(holder);
                holder.removeAllViews();
            }
            try {
                web.destroy();
            } catch (Exception ignore) {
            }
        }
        web = null;
        holder = null;
        host = null;
        ready = false;
        queue.clear();
        pending.clear();
        wsCb = null;
        pendingWs = null;
    }

    private static void fire(String method, String path, String body, String ref,
                             Map<String, String> head, Object cb) {
        final String id = "r" + (seq++);
        if (cb != null) pending.put(id, cb);
        // body 里全是引号和反斜杠，直接拼进 JS 字符串会被二次转义，JSON 当场就坏了
        // （假 ticket 没特殊字符所以看不出来，真 ticket 一上就 404）。
        // 走 URL 编码再由 JS 解码，是唯一不踩转义坑的传法。
        String enc = enc(body);
        String refEnc = enc(ref);
        // 额外请求头同理：JSON 里全是引号，一律编码后传
        String hdrEnc = "";
        if (head != null && !head.isEmpty()) {
            StringBuilder sb = new StringBuilder("{");
            for (Map.Entry<String, String> e : head.entrySet()) {
                if (sb.length() > 1) sb.append(',');
                sb.append(quote(e.getKey())).append(':').append(quote(e.getValue()));
            }
            sb.append('}');
            hdrEnc = enc(sb.toString());
        }
        String js = JS_CALL + "('" + id + "','" + method + "','" + path + "','" + enc
                + "','" + refEnc + "','" + hdrEnc + "');";
        android.util.Log.i("YktWeb", "fire " + method + " " + path + " enc=" + enc);
        web.evaluateJavascript(js, new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                android.util.Log.i("YktWeb", "eval-> " + value);
            }
        });

        // fetch 要是被 CORS 或网络卡住，回调永远不来，这里兜个底
        final String tid = id;
        web.postDelayed(new Runnable() {
            @Override
            public void run() {
                Object c = pending.remove(tid);
                if (c != null) {
                    android.util.Log.w("YktWeb", "timeout " + tid);
                    failOf(c, "请求超时");
                }
            }
        }, 25000);
    }

    private static void failOf(Object cb, String msg) {
        if (cb instanceof CbH) ((CbH) cb).fail(msg);
        else if (cb instanceof Cb) ((Cb) cb).fail(msg);
    }

    private static String quote(String s) {
        if (s == null) s = "";
        return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String enc(String s) {
        if (s == null) return "";
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            return "";
        }
    }

    // ================= WebSocket（课中课堂） =================

    private static WsCb wsCb;
    private static PendingWs pendingWs;

    private static class PendingWs {
        final String url;
        final String hello;
        final WsCb cb;

        PendingWs(String u, String h, WsCb c) {
            url = u;
            hello = h;
            cb = c;
        }
    }

    /**
     * 在宿主页里开一个原生 WebSocket。
     *
     * <p>为什么不自己写 RFC6455：WebView 里 `new WebSocket` 直接复用 Chromium 的
     * 网络栈和 TLS，省掉握手、掩码、分片一大堆容易写错的东西；页面 origin 就是
     * changjiang.yuketang.cn，同源也没有 CORS 问题。</p>
     */
    public static void wsOpen(final Activity a, final String url, final String hello, final WsCb cb) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                closeWsQuiet();
                wsCb = cb;
                if (web == null || host != a) init(a);
                if (!ready) {
                    pendingWs = new PendingWs(url, hello, cb);
                    return;
                }
                fireWs(url, hello, cb);
            }
        });
    }

    private static void fireWs(String url, String hello, WsCb cb) {
        if (web == null) return;
        String js = "(function(url,hello){"
                + "try{if(window.__yktWs){try{window.__yktWs.close();}catch(e){}}}catch(e){}"
                + "var w=new WebSocket(url);window.__yktWs=w;"
                + "w.onopen=function(){try{window.YktBridge.wsOpen();}catch(e){}"
                + "if(hello&&hello.length){try{w.send(decodeURIComponent(hello));}catch(e){}}};"
                + "w.onmessage=function(e){try{window.YktBridge.wsMsg(String(e.data));}catch(x){}};"
                + "w.onclose=function(e){try{window.YktBridge.wsClosed(''+(e.code||0));}catch(x){}};"
                + "w.onerror=function(e){try{window.YktBridge.wsClosed('error');}catch(x){}};"
                + "})('" + url + "','" + enc(hello) + "');";
        android.util.Log.i("YktWeb", "wsOpen " + url);
        web.evaluateJavascript(js, null);
    }

    public static void wsSend(final Activity a, final String text) {
        if (text == null) return;
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web == null) return;
                web.evaluateJavascript("(function(t){try{if(window.__yktWs"
                        + "&&window.__yktWs.readyState===1)window.__yktWs.send(t);}catch(e){}})('"
                        + escJs(text) + "');", null);
            }
        });
    }

    public static void wsClose(final Activity a) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                closeWsQuiet();
            }
        });
    }

    private static void closeWsQuiet() {
        wsCb = null;
        pendingWs = null;
        if (web == null) return;
        try {
            web.evaluateJavascript("(function(){try{if(window.__yktWs)window.__yktWs.close();}"
                    + "catch(e){}window.__yktWs=null;})()", null);
        } catch (Exception ignore) {
        }
    }

    /** 发进 JS 前把换行和引号处理掉（send 里的内容可能带 JSON 转义）。 */
    private static String escJs(String s) {
        return s.replace("\\", "\\\\").replace("'", "\\'")
                .replace("\n", "\\n").replace("\r", "\\r");
    }

    /** 桥方法只能在 WebView 线程回调，转回主线程再分发。 */
    private static class Bridge {
        @JavascriptInterface
        public void done(final String id, final int status, final String url, final String text,
                         final String heads) {
            if (host == null) return;
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Object cb = pending.remove(id);
                    android.util.Log.i("YktWeb", "done " + id + " status=" + status
                            + " url=" + url + " body=" + text);
                    if (heads != null && heads.length() > 2) {
                        android.util.Log.i("YktWeb", "heads " + id + " " + heads);
                    }
                    if (cb == null) return;
                    if (status >= 400) {
                        failOf(cb, "HTTP " + status);
                        return;
                    }
                    if (cb instanceof CbH) {
                        ((CbH) cb).ok(text, heads(heads));
                    } else if (cb instanceof Cb) {
                        ((Cb) cb).ok(text);
                    }
                }
            });
        }

        @JavascriptInterface
        public void error(final String id, final String msg) {
            if (host == null) return;
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Object cb = pending.remove(id);
                    if (cb != null) failOf(cb, msg);
                }
            });
        }

        @JavascriptInterface
        public void wsOpen() {
            if (host == null) return;
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (wsCb != null) wsCb.onOpen();
                }
            });
        }

        @JavascriptInterface
        public void wsMsg(final String text) {
            if (host == null) return;
            android.util.Log.i("YktWeb", "ws<- "
                    + (text != null && text.length() > 1200 ? text.substring(0, 1200) : text));
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (wsCb != null) wsCb.onMessage(text);
                }
            });
        }

        @JavascriptInterface
        public void wsClosed(final String reason) {
            if (host == null) return;
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (wsCb != null) wsCb.onClosed(reason);
                }
            });
        }
    }

    /** 响应头 JSON → 小写键 Map。取不到就返回空表，调用方自己判空。 */
    private static Map<String, String> heads(String json) {
        Map<String, String> out = new HashMap<String, String>();
        if (json == null || json.length() < 2) return out;
        Object o = Net.Json.parse(json);
        if (o instanceof Map) {
            for (Object e0 : ((Map<?, ?>) o).entrySet()) {
                Map.Entry<?, ?> e = (Map.Entry<?, ?>) e0;
                String k = String.valueOf(e.getKey()).toLowerCase();
                String v = e.getValue() == null ? "" : String.valueOf(e.getValue());
                out.put(k, v);
            }
        }
        return out;
    }

    // ================= Cookie =================

    public static String cookie() {
        String ck = android.webkit.CookieManager.getInstance().getCookie(Ykt.BASE);
        return ck == null ? "" : ck;
    }

    /**
     * 把持久化的 "k=v; k2=v2" 写回 CookieManager。
     * 为什么需要：WebView 的 Cookie 不会跨进程存活，应用被杀掉后 getCookie 返回空，
     * 表现就是「明明登录过，重开却拉不到数据」。
     */
    public static void setCookie(String raw) {
        if (raw == null || raw.length() == 0) return;
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        cm.setAcceptCookie(true);
        for (String kv : raw.split(";")) {
            String s = kv.trim();
            if (s.length() > 2 && s.indexOf('=') > 0) {
                cm.setCookie(Ykt.BASE + "/", s);
            }
        }
        cm.flush();
    }

    public static void clearCookie() {
        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        cm.removeAllCookies(null);
        cm.flush();
    }
}
