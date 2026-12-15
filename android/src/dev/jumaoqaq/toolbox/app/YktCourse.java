package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import android.view.Gravity;
import java.util.Map;

import java.util.List;

/**
 * 雨课堂课程页：列表 + 单课概览。
 *
 * <p>只做已有接口能支撑的部分。章节、课件、作业考试要等抓到网页版接口后再补，
 * 这里不摆空壳，免得看着像做完了其实没通。</p>
 */
public class YktCourse {

    // ================= 列表 =================

    public static View list(final Activity a, final MainActivity host) {
        // 根用 FrameLayout：内容全屏铺，胶囊底栏悬浮叠在底部（与主界面同款结构）
        FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(Ui.PAGE_BG);

        LinearLayout page = Ui.column(a);
        page.setBackgroundColor(Ui.PAGE_BG);
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final FrameLayout content = new FrameLayout(a);
        content.setBackgroundColor(Ui.PAGE_BG);
        // 底部让出悬浮胶囊的高度，列表滚到头不被盖住
        content.setPadding(0, 0, 0, Ui.dp(a, 84));
        page.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 课程 tab：常驻（列表本身是主要入口）
        final View coursePage = courseList(a, host);
        content.addView(coursePage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 作业 tab：懒加载——进去才构建，课程遍历是每门课一个请求，别在打开页面时就发
        // 正在上课 tab：同样懒加载，进去才开始 3 秒一轮的轮询
        final View[] livePage = {null};
        final View[] hwPage = {null};

        // 雨课堂底部栏：与主界面同款悬浮胶囊（课程 / 正在上课 / 作业）
        // 「正在上课」放在中间：上课时是主入口，平时也不会挡着找课程和作业
        View nav = Ui.bottomBar(a, new String[]{"课程", "正在上课", "作业"},
                new int[]{R.drawable.ic_book, R.drawable.ic_live, R.drawable.ic_list},
                0, new Ui.ChipCb() {
                    @Override
                    public void pick(int idx) {
                        if (idx == 1 && livePage[0] == null) {
                            livePage[0] = YktLive.build(a, host);
                            content.addView(livePage[0], new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                        }
                        if (idx == 2 && hwPage[0] == null) {
                            hwPage[0] = YktTodo.build(a, host);
                            content.addView(hwPage[0], new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                        }
                        coursePage.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
                        if (livePage[0] != null) {
                            livePage[0].setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
                        }
                        if (hwPage[0] != null) {
                            hwPage[0].setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
                        }
                        // 「设置截止提醒」已挪到作业页内容区左上角，顶部栏不再放按钮
                        host.setTopRight(null);
                    }
                });
        root.addView(nav, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));

        return root;
    }

    /** 课程 tab 的内容：身份条 + 课程列表（原 list 主体，去掉顶部「待办与截止」入口）。 */
    private static View courseList(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);

        // 身份条：让用户确认现在用的是哪个号，换号也在这
        LinearLayout bar = Ui.row(a);
        bar.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 14));
        String nm = Ykt.name(a);
        String sc = Ykt.school(a);
        String who = nm.length() == 0 ? "已连接" : nm;
        TextView id = Ui.tv(a, who + (sc.length() > 0 ? " · " + sc : ""),
                13f, Ui.TEXT_SUB, false);
        id.setSingleLine(true);
        id.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(id, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView swap = Ui.link(a, "换账号");
        swap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 雨课堂换账号：取消旧账号已排的闹钟，但保留用户的提前量设置
                YktReminder.cancelAll(a);
                Ykt.logout(a);
                host.replace(new MainActivity.Page(YktLogin.build(a, host), "登录雨课堂", true));
            }
        });
        bar.addView(swap);
        inner.addView(bar);

        final LinearLayout body = Ui.column(a);
        inner.addView(body);
        load(a, host, body);

        return Ui.scrollTight(a, inner);
    }

    private static void load(final Activity a, final MainActivity host, final LinearLayout body) {
        body.removeAllViews();
        body.addView(Ui.skeleton(a, 74));
        body.addView(Ui.space(a, 10));
        body.addView(Ui.skeleton(a, 74));
        body.addView(Ui.space(a, 10));
        body.addView(Ui.skeleton(a, 74));

        Ykt.courses(a, new Ykt.Cb() {
            @Override
            public void ok(Object json) {
                if (!body.isAttachedToWindow()) return;
                final List<Ykt.Course> list = Ykt.parseCourses(json);
                body.removeAllViews();
                if (list.isEmpty()) {
                    body.addView(Ui.empty(a, R.drawable.ic_book, "没有课程",
                            "这个账号里还没有课程，或者本学期还没开课。",
                            "重新加载", new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    load(a, host, body);
                                }
                            }));
                    return;
                }
                for (int i = 0; i < list.size(); i++) {
                    final Ykt.Course c = list.get(i);
                    String sub = c.teacher;
                    if (c.className != null && c.className.length() > 0) {
                        sub = sub.length() > 0 ? sub + " · " + c.className : c.className;
                    }
                    final View.OnClickListener open = new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            host.push(new MainActivity.Page(detail(a, host, c), c.name, true));
                        }
                    };
                    if (c.cover.length() > 0 || c.teacher.length() > 0) {
                        // 有头像用头像，没有用姓氏文字头像，连老师名都没有才用书本图标
                        body.addView(Ui.rowItemCustomIcon(a,
                                avatarBox(a, c.cover, c.teacher, c.uid), c.name, sub, null, open));
                    } else {
                        body.addView(Ui.rowItem(a, R.drawable.ic_book, c.name, sub, null, open));
                    }
                }
            }

            @Override
            public void fail(String msg) {
                if (!body.isAttachedToWindow()) return;
                body.removeAllViews();
                // 多数是网络抖一下，给「重试」；真要换账号，顶栏有「换账号」
                body.addView(Ui.empty(a, R.drawable.ic_cloud_off, "没拿到课程", msg,
                        "重试", new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                load(a, host, body);
                            }
                        }));
            }
        });
    }

    // ================= 单课概览 =================

    public static View detail(final Activity a, final MainActivity host, final Ykt.Course c) {
        LinearLayout inner = Ui.column(a);

        LinearLayout head = Ui.card(a);
        TextView tag = Ui.tag(a, "雨课堂", Ui.soft(0xFF2C7A7B), 0xFF2C7A7B);
        head.addView(tag);
        TextView nm = Ui.tv(a, c.name, 19f, Ui.TEXT_MAIN, true);
        nm.setLineSpacing(Ui.dp(a, 4), 1f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(a, 10);
        nm.setLayoutParams(nlp);
        head.addView(nm);

        if (c.teacher.length() > 0) {
            TextView t = Ui.tv(a, c.teacher, 13.5f, Ui.TEXT_SUB, false);
            t.setPadding(0, Ui.dp(a, 6), 0, 0);
            head.addView(t);
        }
        inner.addView(head);

        LinearLayout info = Ui.card(a);
        info.addView(Ui.sectionTitle(a, "课程信息"));
        info.addView(Ui.resultRow(a, "课程名", c.name));
        if (c.className.length() > 0) info.addView(Ui.resultRow(a, "班级", c.className));
        if (c.teacher.length() > 0) info.addView(Ui.resultRow(a, "教师", c.teacher));
        if (c.courseId.length() > 0) info.addView(Ui.resultRow(a, "课程号", c.courseId));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = Ui.dp(a, 12);
        info.setLayoutParams(ilp);
        inner.addView(info);

        // 章节视图还没做，但课件能看了：课堂记录（logs/learn）里有全部课件
        LinearLayout act = Ui.card(a);
        act.addView(Ui.sectionTitle(a, "继续学习"));
        TextView hint = Ui.hint(a, "点「查看课件」看这门课上过的课（每节课的 PPT），"
                + "导出成 PDF。作业和考试在「作业」页里。");
        hint.setLineSpacing(Ui.dp(a, 3), 1f);
        act.addView(hint);

        TextView cw = Ui.button(a, "查看课件", Ui.BRAND);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(a, 14);
        cw.setLayoutParams(clp);
        cw.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(
                        YktCourseware.lessonsPage(a, host, c), c.name + " · 课件", true));
            }
        });
        act.addView(cw);

        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(a, 12);
        act.setLayoutParams(alp);
        inner.addView(act);

        return Ui.scrollTight(a, inner);
    }

    /**
     * 课程列表行的老师头像（40dp 圆形）。
     *
     * <p>按《雨课堂教师头像与课程卡片图片实现说明》：
     * ① 官方默认灰人形（new_defaultuser.png）和空串都视为「没有头像」；
     * ② 没有头像时用老师姓氏 + 按 user_id 稳定取模的色块（同一老师永远同色）；
     * ③ 头像 URL 规范化：// 和 http:// 都升 https（targetSdk 28+ 禁明文）；
     * ④ 网络加载失败保持文字头像，不白屏。</p>
     */
    static View avatarBox(final Activity a, final String rawUrl,
                          final String teacherName, final String uid) {
        final int S = Ui.dp(a, 40);
        final FrameLayout box = new FrameLayout(a);
        box.setLayoutParams(new LinearLayout.LayoutParams(S, S));

        // 文字头像打底：姓氏首字 + 稳定色
        TextView letter = new TextView(a);
        letter.setTextSize(15f);
        letter.setTypeface(null, android.graphics.Typeface.BOLD);
        letter.setTextColor(0xFFFFFFFF);
        letter.setGravity(android.view.Gravity.CENTER);
        letter.setText(avatarLetter(teacherName));
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        bg.setColor(avatarColor(uid.length() > 0 ? uid : teacherName));
        letter.setBackground(bg);
        box.addView(letter, new FrameLayout.LayoutParams(S, S));

        final String url = normalizeAvatar(rawUrl);
        if (url == null) return box;

        // 图片层盖在文字头像上面，加载成功才露出来
        final ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        android.graphics.drawable.GradientDrawable clip =
                new android.graphics.drawable.GradientDrawable();
        clip.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        clip.setColor(0x00000000);
        iv.setBackground(clip);
        iv.setClipToOutline(true);
        iv.setVisibility(View.GONE);
        box.addView(iv, new FrameLayout.LayoutParams(S, S));
        Img.loadYkt(a, url, Ykt.BASE + "/", new Img.BitmapCb() {
            @Override
            public void ok(Bitmap bm) {
                if (!iv.isAttachedToWindow()) return;
                iv.setImageBitmap(bm);
                iv.setVisibility(View.VISIBLE);
            }

            @Override
            public void fail(String msg) {
                // 保持文字头像，不提示（弱网下 30 门课连环失败会刷屏）
            }
        });
        return box;
    }

    /** 头像 URL 规范化：默认图/非 https 一律返回 null（= 文字头像）。 */
    static String normalizeAvatar(String raw) {
        if (raw == null) return null;
        String u = raw.trim();
        if (u.length() == 0) return null;
        String lower = u.toLowerCase();
        if (lower.contains("new_defaultuser.png") || lower.contains("default_avatar")
                || lower.contains("defaultuser")) return null;
        if (u.startsWith("//")) u = "https:" + u;
        else if (u.startsWith("http://")) u = "https://" + u.substring(7);
        if (!u.startsWith("https://")) return null;
        return u;
    }

    /** 姓氏首字，剥掉工号括号：「张岩（0400026）」→「张」，空名 →「?」。 */
    static String avatarLetter(String name) {
        String n = name == null ? "" : name.trim();
        n = n.replaceAll("[（(][^）)]*[）)]", "").trim();
        if (n.length() == 0) return "?";
        char c = n.charAt(0);
        return String.valueOf(Character.toUpperCase(c));
    }

    /** 8 色调色板按 seed 取模：同一老师跨页面、跨重启永远同色。 */
    static int avatarColor(String seed) {
        int[] palette = {0xFF5B8DEF, 0xFF54B989, 0xFFE0A03A, 0xFFD86B6B,
                0xFF8E7CC3, 0xFF4FA8B8, 0xFFC77B4F, 0xFF7A8FA6};
        int h = 0;
        for (int i = 0; i < seed.length(); i++) h = (h * 31 + seed.charAt(i)) & 0x7fffffff;
        return palette[h % palette.length];
    }
}
