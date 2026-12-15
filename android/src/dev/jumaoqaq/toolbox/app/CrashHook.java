package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.StringWriter;

/**
 * 崩溃自收集：默认未捕获异常处理器把堆栈写进本地文件，
 * 下次启动检测到就弹窗询问「上报给开发者」（走反馈接口）。
 *
 * <p>为什么这么设计：没有接入任何崩溃 SDK（国内推送/上报生态复杂，也犯不着），
 * 而用户报问题通常只有截图。堆栈落到本地，重启时一条反馈就能把
 * 「异常类 + 消息 + 关键调用帧 + 版本 + 机型」送到管理员手里。</p>
 *
 * <p>上报依赖登录（/api/feedback 要登录态）。未登录时文件保留，
 * 等登录后的某次启动再问。发送成功就删文件；失败也删——
 * 别让一次网络差就把用户按在弹窗里，堆栈不是非发不可。</p>
 */
public class CrashHook {

    private static final String FILE = "crash_pending.txt";
    private static boolean installed = false;

    /** 在 Application 启动最早处（MainActivity.onCreate 开头）调用一次。 */
    public static void install(final Context c) {
        if (installed) return;
        installed = true;
        final Thread.UncaughtExceptionHandler prev =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new java.io.PrintWriter(sw));
                    StringBuilder sb = new StringBuilder();
                    sb.append("time=").append(System.currentTimeMillis()).append('\n');
                    sb.append("thread=").append(t.getName()).append('\n');
                    sb.append(sw.toString());
                    java.io.FileOutputStream fo = c.openFileOutput(FILE, Context.MODE_PRIVATE);
                    fo.write(sb.toString().getBytes("UTF-8"));
                    fo.close();
                } catch (Throwable ignore) {
                    // 收集失败绝不能挡住原来的崩溃流程
                }
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }

    /** 启动时检查：有未上报的崩溃就弹窗问一次。只在本进程生命周期内问一次。 */
    public static void checkReport(final Activity a) {
        final File f = new File(a.getFilesDir(), FILE);
        if (!f.exists()) return;
        if (!Account.loggedIn(a)) return; // 没登录发不了反馈，留着等下次

        String raw = read(f);
        if (raw.length() == 0) {
            f.delete();
            return;
        }

        new AlertDialog.Builder(a)
                .setTitle("上次异常退出")
                .setMessage("检测到上次有一次异常退出记录。把错误信息发给开发者，"
                        + "能帮我们更快修复。（不会包含你的任何隐私数据）")
                .setPositiveButton("发送", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        send(a, raw);
                        f.delete();
                    }
                })
                .setNegativeButton("不发", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        f.delete();
                    }
                })
                .setCancelable(false)
                .show();
    }

    /** 压缩成 ≤500 字的反馈正文（接口限制），异常头 + 机型 + 关键帧。 */
    private static String compact(String raw) {
        StringBuilder sb = new StringBuilder();
        sb.append("【崩溃】v").append(Version.APP_VER)
                .append(" ").append(android.os.Build.MANUFACTURER)
                .append(" ").append(android.os.Build.MODEL)
                .append(" Android ").append(android.os.Build.VERSION.RELEASE).append(" | ");
        // 堆栈里取异常行 + 前几行 toolbox 包内的调用帧
        String[] lines = raw.split("\n");
        String head = "";
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains("Exception") || lines[i].contains("Error")
                    || lines[i].contains("OutOfMemory")) {
                head = lines[i].trim();
                break;
            }
        }
        if (head.length() == 0 && lines.length > 0) head = lines[0].trim();
        sb.append(head).append(" | ");
        int frames = 0;
        for (int i = 0; i < lines.length && frames < 5; i++) {
            String l = lines[i].trim();
            if (!l.startsWith("at dev.jumaoqaq")) continue;
            sb.append(l.replace("at dev.jumaoqaq.toolbox.app.", "")).append(" ");
            frames++;
        }
        String s = sb.toString();
        if (s.length() > 500) s = s.substring(0, 498) + "…";
        return s;
    }

    private static void send(final Activity a, String raw) {
        String body = compact(raw);
        String js = "{\"body\":\"" + Account.esc(body) + "\"}";
        Net.call("POST", "/api/feedback", js, Account.token(a), new Net.Cb() {
            @Override
            public void ok(Object j) {
                Ui.toast(a, "已发送，谢谢！会尽快修");
            }

            @Override
            public void fail(String m) {
                // 文件已经删了（见 onClick），这次不会再问——文案别说反话
                Ui.toast(a, "发送失败，这次先不上报了");
            }
        });
    }

    private static String read(File f) {
        try {
            FileInputStream fi = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = fi.read(buf)) > 0) bo.write(buf, 0, n);
            fi.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }
}
