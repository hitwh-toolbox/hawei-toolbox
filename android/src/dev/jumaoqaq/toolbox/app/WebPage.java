package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * App 内嵌网页（2.3.0）：给「哈小工」和「哈威日常行为分网站」用。
 * WebView 自持返回历史：页面在栈顶时按返回键先走网页后退。
 *
 * <p>登录状态：CookieManager 默认会把带有效期的 cookie 落到磁盘，但「会话 cookie」
 * （没有 expires 的，CAS/老系统常见）进程一死就没了。这里额外把页面能读到的
 * document.cookie 按域名存进 SharedPreferences，下次进站前塞回去。</p>
 */
public class WebPage {

    private static WebView active;

    private static final String PREF = "dw_web";
    private static final String CK = "ck_";

    public static View build(final Activity a, final String url, String title) {
        return build(a, url, title, 0);
    }

    /**
     * @param fitWidth 大于 0 时按这个桌面宽度重新排版再整体缩进屏幕（老系统不写 viewport，
     *                 手机上右边一栏会被切掉）；0 表示不动，交给页面自己的 viewport。
     */
    public static View build(final Activity a, final String url, String title, final int fitWidth) {
        final LinearLayout inner = Ui.column(a);
        final TextView tip = Ui.tv(a, "正在加载 " + title + "…", 13, Ui.TEXT_HINT, false);
        tip.setGravity(android.view.Gravity.CENTER);
        tip.setPadding(0, Ui.dp(a, 24), 0, 0);
        inner.addView(tip);

        // 打不开时的兜底：校园站点（如 2ketang）只在校内网能连，Chromium 那张英文报错页
        // 看着像 App 崩了。这里换成人话 + 重试 / 复制链接。
        final LinearLayout errBox = Ui.column(a);
        errBox.setVisibility(View.GONE);
        errBox.setPadding(Ui.dp(a, 20), Ui.dp(a, 24), Ui.dp(a, 20), 0);
        TextView errT = Ui.tv(a, "这个页面打不开", 18, Ui.TEXT_MAIN, true);
        errBox.addView(errT);
        final TextView errD = Ui.tv(a, "", 13, Ui.TEXT_HINT, false);
        errD.setLineSpacing(Ui.dp(a, 3), 1f);
        errD.setPadding(0, Ui.dp(a, 8), 0, 0);
        errBox.addView(errD);
        LinearLayout errBtns = Ui.row(a);
        errBtns.setPadding(0, Ui.dp(a, 16), 0, 0);
        TextView retry = Ui.buttonSoft(a, "重试");
        errBtns.addView(retry);
        TextView copy = Ui.buttonSoft(a, "复制链接");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.dp(a, 10);
        errBtns.addView(copy, clp);
        errBox.addView(errBtns);
        inner.addView(errBox);

        final WebView wv = new WebView(a);
        android.webkit.WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        // 老站点（2ketang 那套加分系统）不写 viewport，桌面两栏布局会右侧截断。
        // 开「宽视口 + 概览」让它按桌面宽度排版再整体缩进屏幕，另配双指放大看细节。
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setTextZoom(100);
        wv.setBackgroundColor(0xFFFFFFFF);

        // 站点自己的弹窗：WebView 默认把 alert / confirm 丢掉，页面上点「确定」会像没反应。
        // 统一用系统对话框转一手，确定 / 取消再回给页面。
        // 文件选择同理：不实现 onShowFileChooser，<input type=file> 点上传什么都不发生。
        wv.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView view, String url, String message,
                                     final android.webkit.JsResult result) {
                new android.app.AlertDialog.Builder(a)
                        .setTitle("提示")
                        .setMessage(message)
                        .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int w) {
                                result.confirm();
                            }
                        })
                        .setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                            @Override
                            public void onCancel(android.content.DialogInterface d) {
                                result.confirm();
                            }
                        })
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message,
                                       final android.webkit.JsResult result) {
                new android.app.AlertDialog.Builder(a)
                        .setTitle("提示")
                        .setMessage(message)
                        .setPositiveButton("确定", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int w) {
                                result.confirm();
                            }
                        })
                        .setNegativeButton("取消", new android.content.DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(android.content.DialogInterface d, int w) {
                                result.cancel();
                            }
                        })
                        .setOnCancelListener(new android.content.DialogInterface.OnCancelListener() {
                            @Override
                            public void onCancel(android.content.DialogInterface d) {
                                result.cancel();
                            }
                        })
                        .show();
                return true;
            }

            @Override
            public boolean onShowFileChooser(WebView view,
                                             android.webkit.ValueCallback<android.net.Uri[]> cb,
                                             FileChooserParams params) {
                if (fileCb != null) {
                    fileCb.onReceiveValue(null);
                }
                fileCb = cb;
                android.content.Intent i = new android.content.Intent(
                        android.content.Intent.ACTION_GET_CONTENT);
                i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
                // accept 可能是 ".pdf" 扩展名，也可能是 "application/pdf"，统一转成 MIME
                String type = "*/*";
                java.util.ArrayList<String> more = new java.util.ArrayList<String>();
                String[] accepts = params == null ? null : params.getAcceptTypes();
                if (accepts != null) {
                    for (String s : accepts) {
                        if (s == null) continue;
                        s = s.trim();
                        if (s.length() == 0) continue;
                        if (s.startsWith(".")) {
                            String m = mimeOf("x" + s);
                            if (m != null && !more.contains(m)) more.add(m);
                        } else if (s.indexOf('/') > 0) {
                            if (s.indexOf('*') < 0 && type.equals("*/*")) type = s;
                            else if (!more.contains(s)) more.add(s);
                        }
                    }
                }
                if (type.equals("*/*") && more.size() > 0) type = more.get(0);
                i.setType(type);
                if (more.size() > 1) {
                    i.putExtra(android.content.Intent.EXTRA_MIME_TYPES,
                            more.toArray(new String[more.size()]));
                }
                if (params != null
                        && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                    i.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
                }
                try {
                    a.startActivityForResult(
                            android.content.Intent.createChooser(i, "选择文件"), REQ_FILE);
                } catch (Exception e) {
                    fileCb = null;
                    cb.onReceiveValue(null);
                    Ui.toast(a, "打不开文件选择器");
                }
                return true;
            }
        });

        // 会话 cookie 跨进程不保留：先把上次存下来的塞回去，再加载
        final android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(wv, true);
        restoreCookies(a, url);

        // 不再依赖系统 DownloadManager：部分国产 ROM 会冻结/禁用它，enqueue() 不抛异常
        // 却根本不执行，表现为「点了下载没反应」。改成 App 自己下载到私有目录：
        // 安装包进 update/，下完拉起安装界面；资料文件进 download/，下完交给能打开它的应用。
        final android.webkit.DownloadListener downloader = new android.webkit.DownloadListener() {
            @Override
            public void onDownloadStart(final String url, String userAgent,
                    String contentDisposition, String mimeType, long length) {
                // 文件名优先取 Content-Disposition（很多下载接口的 URL 是 ?id=123），
                // 再退回 URL 末段；没有后缀就按 MIME 补一个，否则系统不知道该用什么打开。
                final String fileName = pickFileName(url, contentDisposition, mimeType);
                final boolean apk = fileName.toLowerCase().endsWith(".apk");
                // 很多对象存储统一回 application/octet-stream，按后缀再猜一次，
                // 否则系统不知道 PDF / Word 该用什么打开。
                String mt = mimeType == null ? "" : mimeType.trim().toLowerCase();
                if (mt.length() == 0 || mt.equals("application/octet-stream")
                        || mt.startsWith("binary/")) {
                    mt = mimeOf(fileName);
                }
                final String mime = mt;
                // 下载不触发 WebView 导航，撤掉「正在加载」提示
                if (tip.getParent() instanceof ViewGroup) {
                    ((ViewGroup) tip.getParent()).removeView(tip);
                }
                final Ui.Dlg pd = Ui.progress(a, apk ? "正在下载更新" : "正在下载", fileName);
                java.io.File base = a.getExternalFilesDir(null);
                if (base == null) base = a.getCacheDir();
                final java.io.File out = new java.io.File(
                        new java.io.File(base, apk ? "update" : "download"), fileName);
                // 文件空间 / 2ketang 的下载接口都要求登录：把 WebView 里现在这份 cookie
                // 带给下载请求，不带就是 401——这正是「网页能登录、点下载没反应/失败」的原因。
                // Referer 一起带：部分站点会校验来源页。
                String ck = null;
                try { ck = cm.getCookie(url); } catch (Throwable ignored) {}
                final String referer = wv.getUrl();
                Net.downloadToFile(url, out, ck, referer, new Net.CbProgress() {
                    @Override
                    public void on(long done, long total) {
                        pd.set(done, total);
                    }
                }, new Net.CbText() {
                    @Override
                    public void ok(String s) {
                        pd.dismiss();
                        if (!apk) {
                            Ui.toast(a, "已保存，可在「我的 → 下载管理」查看");
                        }
                        if (apk) {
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
                                android.widget.Toast.makeText(a, "安装界面打不开，请到浏览器下载",
                                        android.widget.Toast.LENGTH_LONG).show();
                            }
                        } else {
                            openFile(a, out, mime);
                        }
                    }

                    @Override
                    public void fail(String msg) {
                        pd.dismiss();
                        android.widget.Toast.makeText(a, "下载失败（" + msg + "），改用浏览器打开",
                                android.widget.Toast.LENGTH_LONG).show();
                        try {
                            a.startActivity(new android.content.Intent(
                                    android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)));
                        } catch (Exception e2) { /* 浏览器也没有，算了 */ }
                    }
                });
            }
        };

        wv.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String u) {
                if (tip.getParent() instanceof ViewGroup) {
                    ((ViewGroup) tip.getParent()).removeView(tip);
                }
                // 每个页面都来一遍：站内跳转后是新文档，单次标记会让后面的表格页又挤成一列字
                if (fitWidth > 0) view.evaluateJavascript(fitScript(fitWidth), null);
                // 文件空间自己带「添加到桌面」引导——已经在 App 里了，再弹这个只会让人困惑，藏掉
                if (u != null && u.indexOf("hitwh.space") >= 0) {
                    view.evaluateJavascript("(function(){try{"
                            + "var s=document.createElement('style');"
                            + "s.textContent='[data-act=\"install-app\"]{display:none !important;}';"
                            + "document.head.appendChild(s);"
                            + "}catch(e){}})()", null);
                }
                saveCookies(a, view);
            }

            @Override
            public void onPageStarted(WebView view, String u, Bitmap favicon) {
                errBox.setVisibility(View.GONE);
                wv.setVisibility(View.VISIBLE);
                tip.setText("正在加载…");
                if (tip.getParent() == null) inner.addView(tip, 0);
            }

            @Override
            public void onReceivedError(WebView view, int code, String desc, String failingUrl) {
                // 老接口没有「是不是主文档」的判断，只能用 URL 猜；子资源失败不弹兜底页
                if (failingUrl != null && failingUrl.equals(view.getUrl())) showErr(view, desc);
            }

            @Override
            public void onReceivedError(WebView view, android.webkit.WebResourceRequest req,
                                        android.webkit.WebResourceError e) {
                if (req != null && req.isForMainFrame()) {
                    showErr(view, e == null ? "" : String.valueOf(e.getDescription()));
                }
            }

            private void showErr(WebView view, String reason) {
                if (tip.getParent() instanceof ViewGroup) {
                    ((ViewGroup) tip.getParent()).removeView(tip);
                }
                String host = url.replaceFirst("^https?://", "").replaceAll("/.*$", "");
                String why = reason == null ? "" : reason.trim();
                if (why.indexOf("NAME_NOT_RESOLVED") >= 0 || why.indexOf("CONNECTION") >= 0
                        || why.indexOf("TIMED_OUT") >= 0) {
                    errD.setText(host + " 连不上。校内站点（比如 2ketang）只在校内网能访问，"
                            + "先连上校园网或校园 VPN，再点「重试」。");
                } else {
                    errD.setText(host + " 没打开，可能是网络断了。" + (why.length() > 0 ? "\n" + why : ""));
                }
                errBox.setVisibility(View.VISIBLE);
                wv.setVisibility(View.GONE);
            }

            // 少数老 WebView 不触发 DownloadListener，而是把 .apk 当普通链接导航——
            // 这里兜住，走同一个下载流程。
            // 非 http(s)（mailto: / tel: / intent: / 网盘 scheme）WebView 自己打不开，交给系统。
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String u) {
                if (u == null) return false;
                String low = u.toLowerCase();
                if (!low.startsWith("http://") && !low.startsWith("https://")) {
                    // blob: / data: / about: 是页面自己的内容，交回 WebView 处理，
                    // 不能当外部链接扔给系统，否则点一下只会弹「打不开」。
                    if (low.startsWith("blob:") || low.startsWith("data:")
                            || low.startsWith("about:") || low.startsWith("javascript:")) {
                        return false;
                    }
                    try {
                        android.content.Intent i = new android.content.Intent(
                                android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u));
                        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                        a.startActivity(i);
                    } catch (Exception e) {
                        Ui.toast(a, "打不开这个链接");
                    }
                    return true;
                }
                if (u.split("\\?")[0].toLowerCase().endsWith(".apk")) {
                    downloader.onDownloadStart(u, "", "", "application/vnd.android.package-archive", 0);
                    return true;
                }
                return false;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                                                    android.webkit.WebResourceRequest req) {
                return shouldOverrideUrlLoading(view, req.getUrl().toString());
            }
        });
        wv.setDownloadListener(downloader);

        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                errBox.setVisibility(View.GONE);
                wv.setVisibility(View.VISIBLE);
                tip.setText("正在加载…");
                wv.loadUrl(url);
            }
        });
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) a.getSystemService(Activity.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("链接", url));
                    Ui.toast(a, "链接已复制");
                } catch (Exception ignored) {
                }
            }
        });

        inner.addView(wv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        wv.loadUrl(url);

        // 挂在窗口上才算当前页，返回键才归它管
        wv.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                active = wv;
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (active == wv) active = null;
            }
        });
        return inner;
    }

    /**
     * 让不写 viewport 的老页面按 W 宽排版，再整体缩进屏幕；页面自己的 meta 不认账时
     * 退回 CSS zoom。两条都不改页面本身的布局逻辑，双指照旧能放大。
     */
    private static String fitScript(int W) {
        return "(function(){try{"
                + "var W=" + W + ";"
                + "var h=document.head||document.documentElement;"
                + "var m=document.querySelector('meta[name=viewport]');"
                + "if(!m){m=document.createElement('meta');m.setAttribute('name','viewport');h.appendChild(m);}"
                + "m.setAttribute('content','width='+W+', user-scalable=yes');"
                + "var de=document.documentElement;"
                + "var need=Math.max(de.scrollWidth, document.body?document.body.scrollWidth:0);"
                + "var w=(need>W?need:W);"
                + "if(window.innerWidth>0 && w>window.innerWidth+4){de.style.zoom=(window.innerWidth/w);}"
                + "return 'fit '+w;"
                + "}catch(e){return 'err '+e;}})()";
    }

    /** 把页面的登录 cookie 按域名存一份；CookieManager 能读到 HttpOnly，比 document.cookie 更完整。 */
    private static void saveCookies(final Activity a, final WebView wv) {
        final String pageUrl = wv.getUrl() == null ? "" : wv.getUrl();
        final String host = hostOf(pageUrl);
        if (host.length() == 0) return;

        String managed = null;
        try {
            managed = android.webkit.CookieManager.getInstance().getCookie(pageUrl);
        } catch (Throwable ignored) {
        }
        if (managed != null && managed.length() > 0) {
            a.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE).edit()
                    .putString(CK + host, managed).apply();
            android.webkit.CookieManager.getInstance().flush();
            return;
        }

        // 老站点偶尔把 cookie 只暴露给 JS；CookieManager 读不到时再兜一层。
        wv.evaluateJavascript("(function(){try{return document.cookie||'';}catch(e){return '';}})()",
                new android.webkit.ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String v) {
                        if (v == null) return;
                        String s = v;
                        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
                            s = s.substring(1, s.length() - 1);
                        }
                        s = s.replace("\\\"", "\"").replace("\\\\", "\\");
                        android.content.SharedPreferences.Editor ed = a.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE).edit();
                        if (s.length() == 0) {
                            // 页面上已经没有 cookie：多半是点了「登出」，别把旧态留着下次硬登回去
                            ed.remove(CK + host).apply();
                        } else {
                            ed.putString(CK + host, s).apply();
                        }
                        android.webkit.CookieManager.getInstance().flush();
                    }
                });
    }

    /** 进站前把上次存的 cookie 还给 CookieManager，再 flush 让它落盘。 */
    private static void restoreCookies(Activity a, String url) {
        String host = hostOf(url);
        if (host.length() == 0) return;
        String saved = a.getSharedPreferences(PREF, android.content.Context.MODE_PRIVATE)
                .getString(CK + host, "");
        if (saved == null || saved.length() == 0) return;
        for (String pair : saved.split(";")) {
            String kv = pair.trim();
            int eq = kv.indexOf('=');
            if (eq <= 0) continue;
            android.webkit.CookieManager.getInstance().setCookie(url, kv + "; path=/");
        }
        android.webkit.CookieManager.getInstance().flush();
    }

    private static String hostOf(String url) {
        String s = url == null ? "" : url;
        int i = s.indexOf("://");
        if (i >= 0) s = s.substring(i + 3);
        int j = s.indexOf('/');
        if (j >= 0) s = s.substring(0, j);
        return s;
    }

    // ================= 文件选择 / 下载 =================

    /** <input type=file> 的选择结果要回给页面；同一时间只可能有一个。 */
    private static android.webkit.ValueCallback<android.net.Uri[]> fileCb;

    /** MainActivity 的 onActivityResult 认识这个 requestCode。 */
    public static final int REQ_FILE = 9103;

    /** 处理文件选择结果；不是网页的请求返回 false，交回 Activity 自己处理。 */
    public static boolean handleActivityResult(int req, int res, android.content.Intent data) {
        if (req != REQ_FILE) return false;
        android.webkit.ValueCallback<android.net.Uri[]> cb = fileCb;
        fileCb = null;
        if (cb == null) return true;
        android.net.Uri[] uris = null;
        if (res == android.app.Activity.RESULT_OK && data != null) {
            android.content.ClipData clip = data.getClipData();
            if (clip != null) {
                uris = new android.net.Uri[clip.getItemCount()];
                for (int i = 0; i < clip.getItemCount(); i++) {
                    uris[i] = clip.getItemAt(i).getUri();
                }
            } else if (data.getData() != null) {
                uris = new android.net.Uri[]{data.getData()};
            }
        }
        cb.onReceiveValue(uris);
        return true;
    }

    /** 下载完的资料交给别的应用打开；没人接就告诉用户文件存哪了。 */
    private static void openFile(Activity a, java.io.File f, String mime) {
        try {
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    a, "dev.jumaoqaq.toolbox.app.fileprovider", f);
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
            i.setDataAndType(uri, mime == null || mime.length() == 0
                    ? "application/octet-stream" : mime);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    | android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(i);
        } catch (Exception e) {
            Ui.toast(a, "已下载「" + f.getName() + "」，但没有能打开它的应用");
        }
    }

    /** 文件名：Content-Disposition → URL 末段 → 按 MIME 补后缀。 */
    private static String pickFileName(String url, String cd, String mime) {
        String name = null;
        if (cd != null && cd.length() > 0) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "filename\\*?\\s*=\\s*(?:\"([^\"]+)\"|([^;\\s]+))",
                    java.util.regex.Pattern.CASE_INSENSITIVE).matcher(cd);
            if (m.find()) name = m.group(1) != null ? m.group(1) : m.group(2);
            // RFC 5987：filename*=UTF-8''%E7%94%B5... 前面那截 charset 与语言要剥掉，
            // 否则会存成「UTF-8''电路与电子技术…」这种名字（文件空间实测踩到）
            if (name != null) {
                java.util.regex.Matcher rm = java.util.regex.Pattern
                        .compile("^[A-Za-z0-9_.-]+'[A-Za-z0-9_.-]*'").matcher(name);
                if (rm.find()) name = name.substring(rm.end());
            }
        }
        if (name == null || name.trim().length() == 0) {
            String s = url == null ? "" : url;
            int q = s.indexOf('?');
            if (q >= 0) s = s.substring(0, q);
            int slash = s.lastIndexOf('/');
            name = slash >= 0 ? s.substring(slash + 1) : s;
        }
        try {
            name = java.net.URLDecoder.decode(name, "UTF-8");
        } catch (Exception ignored) {
        }
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (name.length() == 0) name = "download";
        String low = name.toLowerCase();
        if (!low.matches(".*\\.(apk|pdf|zip|rar|7z|doc|docx|xls|xlsx|ppt|pptx|txt|md|csv|"
                + "jpg|jpeg|png|gif|webp|mp3|mp4|wav|epub|dwg|caj)")) {
            String ext = extOf(mime);
            if (ext != null) name = name + "." + ext;
        }
        return name;
    }

    /** MIME → 扩展名（只认常见的，认不出返回 null）。 */
    private static String extOf(String mime) {
        if (mime == null) return null;
        String m = mime.toLowerCase();
        if (m.indexOf("android.package") >= 0) return "apk";
        if (m.indexOf("pdf") >= 0) return "pdf";
        if (m.indexOf("zip") >= 0) return "zip";
        if (m.indexOf("word") >= 0) return "docx";
        if (m.indexOf("presentation") >= 0 || m.indexOf("powerpoint") >= 0) return "pptx";
        if (m.indexOf("sheet") >= 0 || m.indexOf("excel") >= 0) return "xlsx";
        if (m.startsWith("image/")) return m.substring(6);
        if (m.startsWith("video/")) return m.substring(6);
        if (m.startsWith("audio/")) return m.substring(6);
        if (m.startsWith("text/")) return "txt";
        return null;
    }

    /** 扩展名 → MIME（下载接口不给 Content-Type 时兜底，系统才知道用什么打开）。 */
    private static String mimeOf(String name) {
        if (name == null) return "application/octet-stream";
        String n = name.toLowerCase();
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".rar")) return "application/vnd.rar";
        if (n.endsWith(".7z")) return "application/x-7z-compressed";
        if (n.endsWith(".doc")) return "application/msword";
        if (n.endsWith(".docx")) {
            return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        }
        if (n.endsWith(".xls")) return "application/vnd.ms-excel";
        if (n.endsWith(".xlsx")) {
            return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        }
        if (n.endsWith(".ppt")) return "application/vnd.ms-powerpoint";
        if (n.endsWith(".pptx")) {
            return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
        }
        if (n.endsWith(".txt") || n.endsWith(".md")) return "text/plain";
        if (n.endsWith(".csv")) return "text/csv";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".epub")) return "application/epub+zip";
        return "application/octet-stream";
    }

    /** 应用退到后台时调一次，保证带有效期的 cookie 真的写进磁盘。 */
    public static void flushCookies() {
        try {
            android.webkit.CookieManager.getInstance().flush();
        } catch (Exception ignored) {
        }
    }

    /** 返回键处理：当前页是 WebView 且有历史时走网页后退。 */
    public static boolean back() {
        WebView wv = active;
        if (wv != null && wv.isAttachedToWindow() && wv.canGoBack()) {
            wv.goBack();
            return true;
        }
        return false;
    }
}
