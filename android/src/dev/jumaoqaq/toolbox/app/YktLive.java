package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * 雨课堂底栏「正在上课」页。
 *
 * <p>数据源只有一条：`GET /api/v3/classroom/on-lesson`。它返回的就是「这个学生
 * 此刻能进的课堂」，老师没开课就是空数组 —— 所以这里每 3 秒问一次，出现新课就
 * 直接摆出来，不做任何本地推断（课程表、时间、上过哪些课都推不出老师现在在讲哪一页）。</p>
 */
public class YktLive {

    private static final int POLL_MS = 3000;

    public static View build(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        inner.setPadding(Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 12),
                Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 12));

        LinearLayout head = Ui.row(a);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.addView(Ui.iconBox(a, R.drawable.ic_live, 38, Ui.BRAND_SOFT, 12));
        LinearLayout ht = Ui.column(a);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hlp.leftMargin = Ui.dp(a, 12);
        ht.setLayoutParams(hlp);
        ht.addView(Ui.tv(a, "正在上课", 17f, Ui.TEXT_MAIN, true));
        final TextView sub = Ui.tv(a, "每 3 秒自动看一下有没有课", 12.5f, Ui.TEXT_HINT, false);
        sub.setPadding(0, Ui.dp(a, 2), 0, 0);
        ht.addView(sub);
        head.addView(ht);
        inner.addView(head);
        inner.addView(Ui.space(a, 12));

        final LinearLayout body = Ui.column(a);
        inner.addView(body);

        final ScrollView sv = Ui.scrollTight(a, inner);

        // 首屏先摆骨架，别让空白页看着像坏了
        body.addView(Ui.skeleton(a, 66));

        final Handler h = new Handler(Looper.getMainLooper());
        final boolean[] busy = {false};
        final String[] sig = {""};

        // tick 要能在自己内部 postDelay 自己，Java 的 final 局部变量不能自引用，
        // 用一个单元素数组兜一层
        final Runnable[] tick = new Runnable[1];
        tick[0] = new Runnable() {
            @Override
            public void run() {
                if (!sv.isShown() || !Ykt.logged(a)) {
                    if (!Ykt.logged(a)) render(a, host, body, null, sub, tick[0]);
                    h.postDelayed(tick[0], POLL_MS);
                    return;
                }
                if (busy[0]) {
                    h.postDelayed(tick[0], POLL_MS);
                    return;
                }
                busy[0] = true;
                YktClass.onLesson(a, new YktClass.Cb() {
                    @Override
                    public void ok(Object json) {
                        busy[0] = false;
                        if (!sv.isShown()) {
                            h.postDelayed(tick[0], POLL_MS);
                            return;
                        }
                        List<YktClass.Live> list = YktClass.parseOnLesson(json);
                        String s = sig(list);
                        if (!s.equals(sig[0])) {
                            sig[0] = s;
                            render(a, host, body, list, sub, tick[0]);
                        }
                        h.postDelayed(tick[0], POLL_MS);
                    }

                    @Override
                    public void fail(String msg) {
                        busy[0] = false;
                        if (!sig[0].equals("err:" + msg)) {
                            sig[0] = "err:" + msg;
                            body.removeAllViews();
                            body.addView(Ui.failBox(a, msg, new Runnable() {
                                @Override
                                public void run() {
                                    sig[0] = "";
                                    body.removeAllViews();
                                    body.addView(Ui.progress(a));
                                    h.post(tick[0]);
                                }
                            }));
                        }
                        h.postDelayed(tick[0], POLL_MS);
                    }
                });
            }
        };

        sv.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                sig[0] = "";
                h.removeCallbacksAndMessages(null);
                if (!Ykt.logged(a)) {
                    render(a, host, body, null, sub, tick[0]);
                    return;
                }
                body.removeAllViews();
                body.addView(Ui.progress(a));
                h.post(tick[0]);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                h.removeCallbacksAndMessages(null);
                busy[0] = false;
            }
        });

        return sv;
    }

    private static String sig(List<YktClass.Live> list) {
        StringBuilder sb = new StringBuilder();
        for (YktClass.Live l : list) sb.append(l.lessonId).append('|').append(l.title()).append(';');
        return sb.toString();
    }

    private static void render(final Activity a, final MainActivity host,
                               final LinearLayout body, final List<YktClass.Live> list,
                               final TextView sub, final Runnable tick) {
        body.removeAllViews();

        if (!Ykt.logged(a)) {
            sub.setText("每 3 秒自动看一下有没有课");
            body.addView(Ui.empty(a, R.drawable.ic_live, "还没登录雨课堂",
                    "登录之后，这里会自动显示你正在上的课。", null, null));
            return;
        }

        final Runnable again = new Runnable() {
            @Override
            public void run() {
                body.removeAllViews();
                body.addView(Ui.progress(a));
                sub.setText("正在查…");
                tick.run();
            }
        };

        if (list == null || list.isEmpty()) {
            sub.setText("刚刚看过，现在没有课");
            body.addView(Ui.empty(a, R.drawable.ic_live, "现在没有正在上的课",
                    "老师开始上课后，这里会出现「正在上课」的课堂，点进来就能跟着看课件、答题。",
                    "再检查一次", new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            again.run();
                        }
                    }));
            return;
        }

        sub.setText("每 3 秒自动刷新");
        for (int i = 0; i < list.size(); i++) {
            final YktClass.Live l = list.get(i);
            View icon;
            if (l.teacherAvatar.length() > 0) {
                icon = YktCourse.avatarBox(a, l.teacherAvatar, l.courseName, l.courseId);
            } else {
                icon = Ui.iconBox(a, R.drawable.ic_live, 40, Ui.BRAND_SOFT, 12);
            }
            body.addView(Ui.rowItemCustomIcon(a, icon, l.title(), l.sub(), null,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            YktRoom.begin(a, host, l);
                        }
                    }));
        }

        body.addView(Ui.space(a, 4));
        body.addView(Ui.hint(a, "点一门课自动进：老师翻页你跟着翻，老师发题这里会弹出题目，"
                + "题目可以当场交。老师开动态码时会提示去微信扫码。"));
    }
}
