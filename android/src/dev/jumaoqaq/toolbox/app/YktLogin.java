package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 长江雨课堂登录页：手机号 + 短信验证码。
 *
 * <p>为什么要弹腾讯验证码：服务端对「发码」和「登录」两步都校验 ticket / rand，
 * 传空直接回 50046「验证码错误」。ticket 只能由 TCaptcha 的 H5 产出，
 * 所以只能在需要时内嵌一个小 WebView 专门跑它，而不是把整个网页版塞进来。</p>
 */
public class YktLogin {

    /** 长江雨课堂绑定在腾讯验证码上的 appid，参考实现里同值。 */
    private static final String TCAPTCHA_APPID = "2091064951";

    private static final String CAP_HTML =
            "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                    + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,user-scalable=no\">"
                    + "<style>html,body{margin:0;padding:0;height:100%;background:transparent;"
                    + "font-family:-apple-system,'PingFang SC',sans-serif;color:#5A6474}"
                    + "#tip{padding:60px 28px;text-align:center;font-size:14px;line-height:1.8}</style>"
                    + "<script src=\"https://turing.captcha.qcloud.com/TCaptcha.js\"></script>"
                    + "</head><body><div id=\"tip\">正在加载安全验证…</div><script>"
                    + "(function(){"
                    + "if(!window.TencentCaptcha){"
                    + "document.getElementById('tip').textContent='安全验证组件没加载出来，检查网络后重试';return;}"
                    + "document.getElementById('tip').style.display='none';"
                    + "var cap=new TencentCaptcha('" + TCAPTCHA_APPID + "',function(res){"
                    + "if(res&&res.ret===0){window.YktCap.ok(res.ticket,res.randstr);}"
                    + "else{window.YktCap.cancel();}});"
                    + "cap.show();"
                    + "})();"
                    + "</script></body></html>";

    public interface CapCb {
        void ok(String ticket, String rand);

        void cancel();
    }

    /** 弹一次腾讯验证码，成功给出 ticket 和 randstr。 */
    public static void captcha(final Activity a, final CapCb cb) {
        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final boolean[] done = new boolean[]{false};

        final WebView w = new WebView(a);
        WebSettings st = w.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setCacheMode(WebSettings.LOAD_DEFAULT);
        w.setBackgroundColor(Color.TRANSPARENT);
        w.setVerticalScrollBarEnabled(false);
        w.setHorizontalScrollBarEnabled(false);
        w.addJavascriptInterface(new Bridge(a, d, cb, done), "YktCap");

        // baseUrl 必须给雨课堂域名：TCaptcha 会校验来源，origin 不对就不给 ticket
        w.loadDataWithBaseURL(Ykt.BASE + "/", CAP_HTML, "text/html", "UTF-8", null);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(w, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        d.setContentView(box);
        d.setCanceledOnTouchOutside(false);
        d.show();

        Window win = d.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(0x00000000));
            win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
    }

    /** JS 桥：TCaptcha 的回调只能在 WebView 线程里来，转回主线程再动 UI。 */
    private static class Bridge {
        private final Activity act;
        private final Dialog dialog;
        private final CapCb cb;
        private final boolean[] done;

        Bridge(Activity act, Dialog dialog, CapCb cb, boolean[] done) {
            this.act = act;
            this.dialog = dialog;
            this.cb = cb;
            this.done = done;
        }

        @android.webkit.JavascriptInterface
        public void ok(final String ticket, final String rand) {
            act.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (done[0]) return;
                    done[0] = true;
                    dialog.dismiss();
                    cb.ok(ticket, rand);
                }
            });
        }

        @android.webkit.JavascriptInterface
        public void cancel() {
            act.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (done[0]) return;
                    done[0] = true;
                    dialog.dismiss();
                    cb.cancel();
                }
            });
        }
    }

    // ================= 登录页 =================

    public static View build(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        // 顶栏已经有标题，页内不再重复一遍

        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "用手机号登录"));
        TextView tip = Ui.hint(a, "只用来读取你的课程和作业。App 不保存密码，登录状态由雨课堂服务器签发。");
        tip.setLineSpacing(Ui.dp(a, 3), 1f);
        tip.setPadding(0, 0, 0, Ui.dp(a, 8));
        card.addView(tip);

        final EditText phone = Ui.input(a, "", InputType.TYPE_CLASS_PHONE);
        phone.setHint("手机号");
        card.addView(Ui.fieldRow(a, "手机号", null, phone));

        final EditText code = Ui.input(a, "", InputType.TYPE_CLASS_NUMBER);
        code.setHint("短信验证码");
        card.addView(Ui.fieldRow(a, "验证码", null, code));

        final TextView err = Ui.tv(a, "", 12.5f, Ui.DANGER, false);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = Ui.dp(a, 8);
        err.setLayoutParams(elp);
        card.addView(err);

        final TextView send = Ui.buttonSoft(a, "发送验证码");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(a, 12);
        send.setLayoutParams(slp);
        card.addView(send);

        final TextView login = Ui.button(a, "登录", Ui.BRAND);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 10);
        login.setLayoutParams(blp);
        card.addView(login);

        inner.addView(card);



        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String p = phone.getText().toString().trim();
                err.setText("");
                if (p.length() != 11) {
                    err.setText("手机号要 11 位");
                    return;
                }
                Ui.busy(send, true, "正在验证…");
                captcha(a, new CapCb() {
                    @Override
                    public void ok(String ticket, String rand) {
                        send.setText("发送中…");
                        Ykt.sendCode(a, p, ticket, rand, new Ykt.Cb() {
                            @Override
                            public void ok(Object json) {
                                if (Ykt.okCode(json)) {
                                    Ui.toast(a, "验证码已发送");
                                    countdown(send, 60);
                                } else {
                                    err.setText(Ykt.msg(json, "发送失败"));
                                    reset(send, "发送验证码");
                                }
                            }

                            @Override
                            public void fail(String msg) {
                                err.setText("发送失败：" + msg);
                                reset(send, "发送验证码");
                            }
                        });
                    }

                    @Override
                    public void cancel() {
                        reset(send, "发送验证码");
                    }
                });
            }
        });

        login.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String p = phone.getText().toString().trim();
                final String cd = code.getText().toString().trim();
                err.setText("");
                if (p.length() != 11) {
                    err.setText("手机号要 11 位");
                    return;
                }
                if (cd.length() < 4) {
                    err.setText("先填短信验证码");
                    return;
                }
                Ui.busy(login, true, "正在验证…");
                captcha(a, new CapCb() {
                    @Override
                    public void ok(String ticket, String rand) {
                        login.setText("登录中…");
                        Ykt.loginByCode(a, p, cd, ticket, rand, new Ykt.LoginCb() {
                            @Override
                            public void ok(Object json) {
                                if (!Ykt.okCode(json)) {
                                    err.setText(Ykt.msg(json, "登录失败"));
                                    reset(login, "登录");
                                    return;
                                }
                                Ykt.me(a, new Ykt.Cb() {
                                    @Override
                                    public void ok(Object j) {
                                        String[] pr = Ykt.parseProfile(j);
                                        if (pr != null) {
                                            Ykt.saveProfile(a, pr[0], pr[1]);
                                            if (pr.length > 2) Ykt.saveUid(a, pr[2]);
                                        }
                                        // 登录雨课堂后把该主账号之前存档的提醒挂回来
                                        YktReminder.restore(a);
                                        reset(login, "登录");
                                        Ui.toast(a, pr == null ? "已登录" : "欢迎回来，" + pr[0]);
                                        host.replace(new MainActivity.Page(
                                                YktCourse.list(a, host), "我的课程", true));
                                    }

                                    @Override
                                    public void fail(String msg) {
                                        reset(login, "登录");
                                        err.setText("登录过了，但读身份失败：" + msg + "。退出重登一次试试。");
                                    }
                                });
                            }

                            @Override
                            public void fail(String msg) {
                                err.setText("登录失败：" + msg);
                                reset(login, "登录");
                            }
                        });
                    }

                    @Override
                    public void cancel() {
                        reset(login, "登录");
                    }
                });
            }
        });

        return Ui.scrollTight(a, inner);
    }

    private static void reset(TextView b, String text) {
        Ui.busy(b, false, null);
    }

    /** 发码成功后锁 60 秒，避免被当成刷短信。 */
    private static void countdown(final TextView b, final int sec) {
        final Handler h = new Handler();
        Ui.busy(b, false, null); // 先退出忙碌态（恢复亮度），倒计时文案随后覆盖
        b.setEnabled(false);
        h.post(new Runnable() {
            int left = sec;

            @Override
            public void run() {
                left--;
                if (left <= 0) {
                    b.setEnabled(true);
                    b.setText("重新发送");
                    return;
                }
                b.setText(left + " 秒后重发");
                h.postDelayed(this, 1000);
            }
        });
    }
}
