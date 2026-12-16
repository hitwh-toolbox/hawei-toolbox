package dev.jumaoqaq.toolbox.app;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.View;


/**
 * 版本号与网页版同步：直接读 https://jumaoqaq.pages.dev/ 里 index.html 的 DW_UPDATE。
 * 网页端一改 DW_UPDATE.ver，手机端下次打开就会弹提示（同一个版本只提示一次）。
 */
public class Version {

    /** 站点根地址。注意不能写 /index.html —— Pages 会返回空内容。 */
    public static final String HOME = "https://jumaoqaq.pages.dev/";

    /** 与网页版 DW_UPDATE.ver 保持一致的当前版本。网页端改版时同步改这里并重新打包。 */
    public static final String APP_VER = "2.13.0";

    private static final String PREF = "dw_app";
    /** 自动检查的节流（10 分钟），避免每次切回前台都请求一次。 */
    private static long lastAutoCheck = 0L;
    private static final long AUTO_GAP = 10 * 60 * 1000L;
    private static boolean updateDialogShowing = false;

    /** 更新弹窗正在显示时，公告弹窗先让路，避免两个弹窗叠在一起。 */
    public static boolean isUpdateDialogShowing() {
        return updateDialogShowing;
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 当前安装的版本（中文串，与网页版一致）。 */
    public static String localVer(Context c) {
        return APP_VER;
    }

    /** 最近一次从网页端拿到的版本；没检查成功过就显示本地版本。 */
    public static String latestVer(Context c) {
        String v = sp(c).getString("web_ver", "");
        return v.length() == 0 ? APP_VER : v;
    }

    /** 网页端是否有比当前 App 更新的版本（已成功检查过才可信）。 */
    /** 语义化版本比较：a>b 返回 1，相等 0，a 旧返回 -1；解析失败按字符串处理。 */
    public static int cmpVer(String a, String b) {
        int[] x = verParts(a);
        int[] y = verParts(b);
        if (x == null || y == null) {
            return a == null ? 0 : (a.equals(b) ? 0 : 1);
        }
        for (int i = 0; i < 3; i++) {
            if (x[i] != y[i]) return x[i] > y[i] ? 1 : -1;
        }
        return 0;
    }

    private static int[] verParts(String s) {
        if (s == null) return null;
        String[] p = s.trim().replaceAll("^[vV]", "").split("[.\\-_]");
        if (p.length < 2) return null;
        int[] r = new int[3];
        for (int i = 0; i < 3; i++) {
            if (i >= p.length) { r[i] = 0; continue; }
            String num = p[i].replaceAll("[^0-9].*$", "");
            if (num.length() == 0) return null;
            try {
                r[i] = Integer.parseInt(num);
            } catch (Exception e) {
                return null;
            }
        }
        return r;
    }
    public static boolean hasNewer(Context c) {
        String v = sp(c).getString("web_ver", "");
        return v.length() > 0 && cmpVer(v, APP_VER) > 0;
    }

    public static String lastSeenVer(Context c) {
        return latestVer(c);
    }

    // ================= 检查 =================

    /**
     * 拉一次网页端版本。
     *
     * @param manual 用户手动点的「检查更新」——无论有没有新版都回一句话
     * @param done   结束回调（用于恢复按钮状态），可为 null
     */
    public static void check(final Context c, final boolean manual, final Runnable done) {
        Net.getText(HOME + "?t=" + System.currentTimeMillis(), new Net.CbText() {
            @Override
            public void ok(String html) {
                String v = parseVer(html);
                String b = parseBody(html);
                if (v.length() == 0) {
                    if (manual) Ui.toast(c, "没读到网页版版本号，可能站点改版了");
                    if (done != null) done.run();
                    return;
                }
                SharedPreferences.Editor e = sp(c).edit();
                e.putString("web_ver", v);
                if (b.length() > 0) e.putString("web_body", b);
                e.apply();

                String seen = sp(c).getString("seen_ver", "");
                boolean newer = cmpVer(v, APP_VER) > 0;   // 语义化比较：网页版旧了不算"有新版"
                if (newer) {
                    // 手动点「检查更新」时，只要有新版本就弹窗（哪怕之前提示过）
                    if (manual || !v.equals(seen)) {
                        show(c, v, b);   // 统一弹窗，更新与否由用户决定
                    }
                } else if (manual) {
                    Ui.toast(c, "已是最新版本（" + APP_VER + "）");
                }
                // App 已经跟网页版同步，直接把这次的版本记为已读，免得下次误弹
                if (!newer) e.putString("seen_ver", v).apply();
                if (done != null) done.run();
            }

            @Override
            public void fail(String msg) {
                if (manual) Ui.toast(c, "检查失败：" + msg);
                if (done != null) done.run();
            }
        });
    }

    /** 启动 / 切回前台时静默检查一次，10 分钟内不重复请求。 */
    public static void autoCheck(Context c) {
        long now = System.currentTimeMillis();
        if (now - lastAutoCheck < AUTO_GAP) return;
        lastAutoCheck = now;
        check(c, false, null);
    }

    private static void show(final Context c, final String ver, String body) {
        String text = "网页版已更新到「" + ver + "」。\n"
                + "当前 App 内置版本为「" + APP_VER + "」。\n"
                + "点「下载安装包」直接下载，下载完自动进入安装界面。";
        if (body != null && body.length() > 0) text = text + "\n\n本次更新：\n" + body;

        final Dialog d = Ui.fancyDialog((android.app.Activity) c, "发现新版本 " + ver, Ui.tv(c, text, 13.5f,
                        Ui.TEXT_SUB, false),
                new String[]{"知道了", "下载安装包"}, new int[]{0, 1},
                new View.OnClickListener[]{
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                markSeen(c, ver);
                            }
                        },
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                markSeen(c, ver);
                                String url = HOME + "app.apk?t=" + System.currentTimeMillis();
                                // App 自己下载，下完直接拉起安装界面；不碰系统 DownloadManager
                                Net.downloadAndInstall((android.app.Activity) c, url,
                                        "哈威工具箱-" + ver + ".apk");
                            }
                        }
                });
        updateDialogShowing = true;
        d.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface dialog) {
                updateDialogShowing = false;
            }
        });
    }

    private static void markSeen(Context c, String ver) {
        sp(c).edit().putString("seen_ver", ver).apply();
    }

    public static void openHome(Context c) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(HOME));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception e) {
            Ui.toast(c, "没有可用的浏览器");
        }
    }

    // ================= 解析 index.html =================

    static String parseVer(String html) {
        return VerParse.ver(html);
    }

    static String parseBody(String html) {
        return VerParse.body(html);
    }
}
