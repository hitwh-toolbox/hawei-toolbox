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
 * 考试系统专用通道（学堂在线 examination.xuetangx.com 或学校自建域名）。
 *
 * <p>考试和主站<b>不同源</b>，主站那套隐藏 WebView（{@link YktWeb}）发不过去：
 * fetch 跨域会被 CORS 拦、Cookie 也带不过去。所以这里再开一个 WebView，流程是：</p>
 *
 * <ol>
 * <li><b>真导航登录</b>：loadUrl 到 {exam_host}/login?...，302 链上的 Set-Cookie
 *     会自动落进 CookieManager（WebView 进程内全局共享）；</li>
 * <li><b>换空白宿主页</b>：loadDataWithBaseURL(exam_host, 空白页)，之后所有
 *     /exam_room/* 都是同源 fetch，Cookie 自动带上；</li>
 * <li>xtbz 用 cloud、x-client 用 web，和主站的 ykt/app 不是一套。</li>
 * </ol>
 *
 * <p>注意：CookieManager 是进程级单例，考试域名的 Cookie 和主站互不干扰，
 * 不用担心串号。换学校（exam_host 变了）要重建 WebView。</p>
 */
public class YktExamWeb {

    public interface Cb {
        void ok(String text);

        void fail(String msg);
    }

    private static WebView web;
    private static FrameLayout holder;
    private static Activity host;
    private static String curHost = "";
    private static int phase = 0;   // 0 未初始化 / 1 登录导航中 / 2 宿主页加载中 / 3 可用
    private static int seq;
    private static Runnable loginDone;

    private static final Map<String, Cb> pending = new HashMap<String, Cb>();
    private static final LinkedList<Task> queue = new LinkedList<Task>();

    private static class Task {
        final String method;
        final String path;
        final String body;
        final String ref;
        final Cb cb;

        Task(String m, String p, String b, String r, Cb c) {
            method = m;
            path = p;
            body = b;
            ref = r;
            cb = c;
        }
    }

    private static final String JS_CALL =
            "(function(id,method,path,enc,ref){"
                    + "var opt={method:method,credentials:'same-origin',"
                    + "headers:{'content-type':'application/json','xtbz':'cloud','x-client':'web'}};"
                    + "if(ref&&ref.length){opt.referrer=decodeURIComponent(ref);}"
                    + "if(enc&&enc.length){opt.body=decodeURIComponent(enc);}"
                    + "fetch(path,opt).then(function(r){"
                    + "return r.text().then(function(t){window.YktExamBridge.done(id,r.status,r.url,t);});"
                    + "}).catch(function(e){window.YktExamBridge.error(id,''+e);});"
                    + "})";

    // ================= 生命周期 =================

    /** 确保 WebView 挂在 exam_host 的宿主上。域名变了就重建。 */
    private static void ensure(Activity a, String examHost) {
        if (web != null && examHost.equals(curHost) && web.getParent() != null) return;
        teardown();
        curHost = examHost;
        phase = 0;
        host = a;

        web = new WebView(a);
        WebSettings st = web.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setCacheMode(WebSettings.LOAD_DEFAULT);
        web.addJavascriptInterface(new Bridge(), "YktExamBridge");
        web.setWebViewClient(new WebViewClient() {
            // 登录页一旦开跳就不可控，一律拦住；loadUrl 的程序化导航不受影响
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
                if (phase == 1) {
                    android.util.Log.i("YktExamWeb", "login finished " + url
                            + " cookieLen=" + cookie().length());
                    phase = 2;
                    Runnable done = loginDone;
                    loginDone = null;
                    // 无论如何都切到宿主页，后续 fetch 才有同源上下文
                    v.loadDataWithBaseURL(curHost + "/",
                            "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head>"
                                    + "<body></body></html>", "text/html", "UTF-8", null);
                    if (done != null) done.run();
                } else if (phase == 2) {
                    phase = 3;
                    android.util.Log.i("YktExamWeb", "host ready");
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            drain();
                        }
                    }, 500);
                }
            }

            @Override
            public void onReceivedError(WebView v, int code, String desc, String url) {
                android.util.Log.w("YktExamWeb", "pageError " + code + " " + desc + " " + url);
            }
        });

        holder = new FrameLayout(a);
        holder.setLayoutParams(new ViewGroup.LayoutParams(1, 1));
        holder.setX(0);
        holder.setY(0);
        holder.setAlpha(0.01f);
        holder.addView(web, new FrameLayout.LayoutParams(1, 1));
        ViewGroup root = (ViewGroup) a.getWindow().getDecorView();
        root.addView(holder);
    }

    private static void teardown() {
        teardown(true);
    }

    /** Activity 销毁时用：不再回调已经销毁页面的 Cb，只清 WebView。 */
    public static void release(Activity a) {
        if (host == a) teardown(false);
    }

    private static void teardown(boolean notify) {
        if (web != null) {
            if (notify) {
                for (Cb c : pending.values()) {
                    try {
                        c.fail("考试通道重建，请求作废");
                    } catch (Exception ignored) {
                    }
                }
            }
            pending.clear();
            queue.clear();
            if (holder != null) {
                ViewGroup p = (ViewGroup) holder.getParent();
                if (p != null) p.removeView(holder);
            }
            web.destroy();
            web = null;
            holder = null;
        }
        host = null;
        loginDone = null;
        phase = 0;
    }

    /**
     * 登录考试系统：真导航到 loginUrl，302 的 Set-Cookie 自动落 CookieManager。
     * 落完立刻切宿主页。cookie 为空 = 登录票过期或域名不对。
     */
    public static void login(final Activity a, final String examHost,
                             final String loginUrl, final Cb cb) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                ensure(a, examHost);
                phase = 1;
                loginDone = new Runnable() {
                    @Override
                    public void run() {
                        int n = 0;
                        String ck = cookie();
                        for (int i = 0; i < ck.length(); i++) {
                            if (ck.charAt(i) == '=') n++;
                        }
                        if (n > 0) cb.ok(ck);
                        else cb.fail("登录考试系统没拿到 Cookie，登录票可能过期");
                    }
                };
                // 兜底：页面卡住时 20 秒报错，不能让调用方永远等
                web.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (phase == 1 && loginDone != null) {
                            Runnable done = loginDone;
                            loginDone = null;
                            phase = 2;
                            web.loadDataWithBaseURL(curHost + "/",
                                    "<!DOCTYPE html><html><body></body></html>",
                                    "text/html", "UTF-8", null);
                            done.run();
                        }
                    }
                }, 20000);
                web.loadUrl(loginUrl);
            }
        });
    }

    // ================= fetch =================

    public static void call(final Activity a, final String method, final String path,
                            final String body, final String referrer, final Cb cb) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (web == null || host != a) {
                    cb.fail("考试通道没就绪，先调 login()");
                    return;
                }
                if (phase < 3) {
                    queue.add(new Task(method, path, body, referrer, cb));
                    return;
                }
                fire(method, path, body, referrer, cb);
            }
        });
    }

    private static void drain() {
        while (!queue.isEmpty()) {
            Task t = queue.poll();
            fire(t.method, t.path, t.body, t.ref, t.cb);
        }
    }

    private static void fire(String method, String path, String body, String ref, Cb cb) {
        final String id = "e" + (seq++);
        if (cb != null) pending.put(id, cb);
        // 转义规则和主站一样：URL 编码进 JS，再 decode，不然 JSON 会被二次转义搞坏
        String enc = "";
        if (body != null) {
            try {
                enc = java.net.URLEncoder.encode(body, "UTF-8").replace("+", "%20");
            } catch (Exception e) {
                enc = "";
            }
        }
        String refEnc = "";
        if (ref != null) {
            try {
                refEnc = java.net.URLEncoder.encode(ref, "UTF-8").replace("+", "%20");
            } catch (Exception e) {
                refEnc = "";
            }
        }
        String js = JS_CALL + "('" + id + "','" + method + "','" + path + "','" + enc
                + "','" + refEnc + "');";
        android.util.Log.i("YktExamWeb", "fire " + method + " " + path);
        web.evaluateJavascript(js, null);

        final String tid = id;
        web.postDelayed(new Runnable() {
            @Override
            public void run() {
                Cb c = pending.remove(tid);
                if (c != null) {
                    android.util.Log.w("YktExamWeb", "timeout " + tid);
                    c.fail("请求超时");
                }
            }
        }, 25000);
    }

    /** 桥方法在 WebView 线程回调，转回主线程分发。 */
    private static class Bridge {
        @JavascriptInterface
        public void done(final String id, final int status, final String url, final String text) {
            if (host == null) return;
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Cb cb = pending.remove(id);
                    android.util.Log.i("YktExamWeb", "done " + id + " status=" + status
                            + " body=" + (text == null ? "" : text.substring(0,
                            Math.min(text.length(), 300))));
                    if (cb == null) return;
                    if (status >= 400) cb.fail("HTTP " + status);
                    else cb.ok(text);
                }
            });
        }

        @JavascriptInterface
        public void error(final String id, final String msg) {
            if (host == null) return;
            host.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Cb cb = pending.remove(id);
                    if (cb != null) cb.fail(msg);
                }
            });
        }
    }

    // ================= Cookie =================

    public static String cookie() {
        if (curHost.length() == 0) return "";
        String ck = android.webkit.CookieManager.getInstance().getCookie(curHost);
        return ck == null ? "" : ck;
    }
}
