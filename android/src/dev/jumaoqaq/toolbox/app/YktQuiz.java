package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 试卷作答页（leaf_type=9）。
 *
 * <p>链路：leaf_info 换 quiz_id → quiz_info 拿元信息 → shapes 拿题 → get_result_cache 回填
 * → start_quiz 开始计时。</p>
 *
 * <p><b>这批卷子没有文字层。</b>实测 7 份卷 114 页：{@code Shapes[]} 里每个形状都带 URL
 * （一张张切好的 PNG），{@code Paragraphs} 全为空，一个字都抽不出来。所以渲染只能按坐标贴图。
 * 文字卷的分支留着没删，但本校卷子从未走到过。</p>
 *
 * <p>画布是 450×720 的竖版，按屏宽等比缩放。选项热区要单独处理：服务端给的 Bullets
 * 只有 43.2×43.2，贴在选项图左侧（Left=42.48，选项图从 90 开始），点图本身没反应，
 * 必须扩到整行。选项图里<b>不带</b> A./B. 字母（114 页实测全无，之前注释写反了），
 * 标号要按 Bullet 坐标自己画。</p>
 *
 * <p>一次只渲染一页。50 页全渲染是 200 多个 ImageView，手机扛不住。</p>
 */
public class YktQuiz {

    /** 卷面图都不大，但一页几张、50 页下来也有十几 MB，必须缓存，否则翻页会反复下载。 */
    private static final android.util.LruCache<String, Bitmap> CACHE =
            new android.util.LruCache<String, Bitmap>(24 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };

    /** 卷面图挂 CDN，Referer 不对会 403，而不带 Referer 是最常见的 403 原因。 */
    private static final String IMG_REFERER = Ykt.BASE + "/";

    private final Activity a;
    private final MainActivity host;
    private final String cid;
    private final String leafId;
    private final String fallbackTitle;

    private final LinearLayout root;
    private final TextView head;
    private final TextView meta;
    private final TextView pager;
    private final TextView status;
    private final FrameLayout canvas;
    private final LinearLayout blankBox;
    private final TextView submit;

    private String quizId = "";
    private List<Object> slides = new ArrayList<Object>();
    private final List<Page> pages = new ArrayList<Page>();
    private double cw = 450;
    private double ch = 720;
    private int cur = 0;
    private long deadline = 0;
    private boolean submitting = false;
    private String lastError = "";

    /** pid -> 选项字母串，按字母序拼，多选是 "AC"。 */
    private final Map<String, String> choiceAns = new HashMap<String, String>();
    /** pid -> (空号 -> 内容)，空号从 1 开始。 */
    private final Map<String, Map<String, String>> blankAns =
            new HashMap<String, Map<String, String>>();

    // ================= 数据 =================

    /** 一个要贴的图形或一段文字。坐标都是画布逻辑坐标（450×720）。 */
    private static class Item {
        double l, t, w, h;
        String url = "";
        String text = "";
    }

    private static class Opt {
        String label = "";
        double l, t, w, h;      // 扩过的点击区
        double bx, by, bw, bh;  // Bullet 原始位置，画字母标号用
    }

    private static class Page {
        String pid = "";
        String type = "";
        double score = 1;
        final List<Item> items = new ArrayList<Item>();
        final List<Opt> opts = new ArrayList<Opt>();
        int blanks = 0;
    }

    public static View build(Activity a, MainActivity host, String cid,
                             String leafId, String title) {
        YktQuiz q = new YktQuiz(a, host, cid, leafId, title);
        q.load();
        return Ui.scrollTight(a, q.root);
    }

    private YktQuiz(Activity a, MainActivity host, String cid, String leafId, String title) {
        this.a = a;
        this.host = host;
        this.cid = cid;
        this.leafId = leafId;
        this.fallbackTitle = title;
        this.root = Ui.column(a);

        LinearLayout card = Ui.card(a);
        head = Ui.tv(a, title, 15f, Ui.TEXT_MAIN, true);
        card.addView(head);
        meta = Ui.tv(a, "加载中…", 12f, Ui.TEXT_HINT, false);
        meta.setPadding(0, Ui.dp(a, 6), 0, 0);
        card.addView(meta);
        root.addView(card);

        root.addView(Ui.space(a, 12));

        LinearLayout body = Ui.card(a);
        LinearLayout bar = Ui.row(a);
        pager = Ui.tv(a, "", 12f, Ui.TEXT_SUB, true);
        bar.addView(pager, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView sheet = Ui.link(a, "答题卡");
        sheet.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSheet();
            }
        });
        bar.addView(sheet);
        body.addView(bar);

        canvas = new FrameLayout(a);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(a, 280));
        clp.topMargin = Ui.dp(a, 10);
        body.addView(canvas, clp);

        blankBox = Ui.column(a);
        body.addView(blankBox);

        status = Ui.tv(a, "", 12f, Ui.TEXT_HINT, false);
        status.setPadding(0, Ui.dp(a, 10), 0, 0);
        body.addView(status);

        LinearLayout nav = Ui.row(a);
        nav.setPadding(0, Ui.dp(a, 12), 0, 0);
        TextView prev = Ui.buttonSoft(a, "上一题");
        prev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                go(cur - 1);
            }
        });
        nav.addView(prev, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        // 横向行里必须用 hspace：space 是 MATCH_PARENT 宽，会把 weight 按钮挤成 0 宽
        nav.addView(Ui.hspace(a, 10));
        TextView next = Ui.buttonSoft(a, "下一题");
        next.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                go(cur + 1);
            }
        });
        nav.addView(next, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        body.addView(nav);

        root.addView(body);
        root.addView(Ui.space(a, 12));

        submit = Ui.button(a, "提交试卷", Ui.BRAND);
        submit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmSubmit();
            }
        });
        root.addView(submit);
    }

    // ================= 加载 =================

    private void load() {
        Ykt.leafInfo(a, cid, leafId, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                quizId = Ykt.leafBizId(j);
                if (quizId.length() == 0) {
                    meta.setText("取不到这份试卷的编号。");
                    return;
                }
                Ykt.quizInfo(a, cid, quizId, new Ykt.Cb() {
                    @Override
                    public void ok(Object j2) {
                        if (!Ykt.okQuiz(j2) && Ykt.alreadySubmitted(j2)) {
                            settledAlready();
                            return;
                        }
                        readInfo(j2);
                        loadShapes();
                    }

                    @Override
                    public void fail(String msg) {
                        // 已交卷的试卷 quiz_info 会拒绝 —— 别误报「加载失败」
                        if (Ykt.alreadySubmitted(msg)) {
                            settledAlready();
                            return;
                        }
                        meta.setText("试卷信息加载失败：" + msg);
                        retryTip(new Runnable() {
                            @Override
                            public void run() {
                                load();
                            }
                        });
                    }
                });
            }

            @Override
            public void fail(String msg) {
                meta.setText("节点信息加载失败：" + msg);
                retryTip(new Runnable() {
                    @Override
                    public void run() {
                        load();
                    }
                });
            }
        });
    }

    /** 失败时在提示后面挂一句，点一下原地重来（已答的答案按本地草稿保留）。 */
    private void retryTip(final Runnable again) {
        meta.setText(meta.getText() + "（点这里重试）");
        meta.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                meta.setOnClickListener(null);
                meta.setText("正在重新加载…");
                again.run();
            }
        });
    }

    private void readInfo(Object j) {
        Map<String, Object> d = Net.Json.obj(Net.Json.obj(j).get("data"));
        String t = Net.Json.str(d, "title", fallbackTitle);
        int n = (int) Net.Json.num(d, "problem_count", 0);
        double s = Net.Json.num(d, "total_score", 0);
        deadline = Ykt.ms(d.get("deadline"));
        head.setText(t.length() > 0 ? t : fallbackTitle);
        meta.setText(n + " 题 · 总分 " + trim(s) + " · "
                + YktTodo.left(deadline) + "（截止 " + YktTodo.when(deadline) + "）");
    }

    private void loadShapes() {
        Ykt.quizShapes(a, cid, quizId, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                Map<String, Object> d = Net.Json.obj(Net.Json.obj(j).get("data"));
                Map<String, Object> c = Net.Json.obj(d.get("content"));
                cw = Net.Json.num(c, "Width", 450);
                ch = Net.Json.num(c, "Height", 720);
                // 宽高取到 0 会让整页算成 0 高，什么都不显示 —— 兜到 450×720
                if (cw <= 0) cw = 450;
                if (ch <= 0) ch = 720;
                slides = Net.Json.arr(c, "Slides");
                if (slides.isEmpty()) {
                    meta.setText(meta.getText() + "\n没有取到题目。");
                    return;
                }
                parsePages();
                cur = 0;
                renderPage();
                loadSaved();
                // 文档 4.1：start_quiz 必须放在解析出题之后，否则卷子没打开就先开始计时。
                // 不限时的卷子（limit=0）调它没有副作用，返回非 0 也不管。
                Ykt.quizStart(a, cid, quizId, new Ykt.Cb() {
                    @Override
                    public void ok(Object ignored) {
                    }

                    @Override
                    public void fail(String msg) {
                        android.util.Log.w("YktQuiz", "start_quiz " + msg);
                    }
                });
            }

            @Override
            public void fail(String msg) {
                if (Ykt.alreadySubmitted(msg)) {
                    settledAlready();
                    return;
                }
                meta.setText(meta.getText() + "\n题目加载失败：" + msg);
                retryTip(new Runnable() {
                    @Override
                    public void run() {
                        loadShapes();
                    }
                });
            }
        });
    }

    // ================= 解析 =================

    private void parsePages() {
        pages.clear();
        for (int i = 0; i < slides.size(); i++) {
            Map<String, Object> sl = Net.Json.obj(slides.get(i));
            Map<String, Object> prob = Net.Json.obj(sl.get("Problem"));
            Page p = new Page();
            p.pid = Ykt.idOf(prob.get("ProblemID"));
            p.type = Net.Json.str(prob, "Type", "");
            p.score = Net.Json.num(prob, "Score", 1);

            List<Object> shapes = Net.Json.arr(sl, "Shapes");
            // Shapes 数组顺序不一定等于 ZOrderPosition，不排序会盖错
            List<Map<String, Object>> sorted = new ArrayList<Map<String, Object>>();
            for (int k = 0; k < shapes.size(); k++) {
                sorted.add(Net.Json.obj(shapes.get(k)));
            }
            Collections.sort(sorted, new Comparator<Map<String, Object>>() {
                @Override
                public int compare(Map<String, Object> x, Map<String, Object> y) {
                    double ax = Net.Json.num(x, "ZOrderPosition", 0);
                    double ay = Net.Json.num(y, "ZOrderPosition", 0);
                    return ax < ay ? -1 : (ax > ay ? 1 : 0);
                }
            });
            for (int k = 0; k < sorted.size(); k++) {
                Map<String, Object> sp = sorted.get(k);
                Item it = new Item();
                it.l = Net.Json.num(sp, "Left", 0);
                it.t = Net.Json.num(sp, "Top", 0);
                it.w = Net.Json.num(sp, "Width", 0);
                it.h = Net.Json.num(sp, "Height", 0);
                it.url = Net.Json.str(sp, "URL", "");
                it.text = textOf(sp);
                if (it.url.length() > 0 || it.text.length() > 0) p.items.add(it);
            }

            buildOpts(p, Net.Json.arr(prob, "Bullets"));
            p.blanks = blankCount(prob);
            pages.add(p);
        }
    }

    /**
     * 选项热区。
     *
     * <p>图片卷里 Bullets 只有 43×43、贴在选项图左边，点图不动。所以先找这一行的选项
     * 形状：bullet 竖直中心落在形状范围内、且在 bullet 右侧的，取<b>形状中心离 bullet
     * 中心最近</b>的那个。只按「中心落在里面」不够——实测图论卷第一页的题干图 bbox
     * 大到罩住了 bullet，热区会错抓题干、高亮框把题干一起框住。匹配到后热区扩成
     * 整行，左右留到画布边缘，横着怎么点都能中。</p>
     */
    private void buildOpts(Page p, List<Object> bullets) {
        for (int i = 0; i < bullets.size(); i++) {
            Map<String, Object> b = Net.Json.obj(bullets.get(i));
            String label = Net.Json.str(b, "Label", "");
            if (label.length() == 0) continue;
            Opt o = new Opt();
            o.label = label;
            double bx = Net.Json.num(b, "Left", 0);
            double by = Net.Json.num(b, "Top", 0);
            double bw = Net.Json.num(b, "Width", 43.2);
            double bh = Net.Json.num(b, "Height", 43.2);

            Item row = null;
            double cy = by + bh / 2;
            double best = 0;
            for (int k = 0; k < p.items.size(); k++) {
                Item it = p.items.get(k);
                if (it.url.length() == 0) continue;
                if (cy >= it.t && cy <= it.t + it.h && it.l >= bx) {
                    double d = Math.abs(it.t + it.h / 2 - cy);
                    if (row == null || d < best) {
                        row = it;
                        best = d;
                    }
                }
            }

            if (row != null) {
                o.l = Math.min(bx, row.l);
                o.t = row.t;
                o.w = cw - o.l;
                o.h = row.h;
            } else {
                double right = bx + (bw > 60 ? bw : 360) + 18;
                double bottom = by + (bh > 24 ? bh : 30) + 8;
                for (int k = 0; k < bullets.size(); k++) {
                    double oy = Net.Json.num(Net.Json.obj(bullets.get(k)), "Top", 0);
                    if (oy > by + 1 && oy < bottom) bottom = oy - 1;
                }
                o.l = bx;
                o.t = by;
                o.w = Math.max(60, Math.min(right, cw) - bx);
                o.h = Math.max(24, bottom - by);
            }
            o.bx = bx;
            o.by = by;
            o.bw = bw;
            o.bh = bh;
            p.opts.add(o);
        }
    }

    /** 空的个数。Blanks[].Num 从 1 开始编号，取最大值；没有就 1 个。 */
    private static int blankCount(Map<String, Object> prob) {
        List<Object> bs = Net.Json.arr(prob, "Blanks");
        int max = 0;
        for (int i = 0; i < bs.size(); i++) {
            int n = (int) Net.Json.num(Net.Json.obj(bs.get(i)), "Num", 0);
            if (n > max) max = n;
        }
        if (max == 0 && !bs.isEmpty()) max = bs.size();
        return max;
    }

    /**
     * 文字形状的文本。图片卷里 Paragraphs 全空，这里基本走不到；
     * 真遇到文字卷时至少能显示出来，不至于整页空白。
     */
    private static String textOf(Map<String, Object> sp) {
        List<Object> ps = Net.Json.arr(sp, "Paragraphs");
        if (ps.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ps.size(); i++) {
            List<Object> lines = Net.Json.arr(Net.Json.obj(ps.get(i)), "Lines");
            for (int k = 0; k < lines.size(); k++) {
                Map<String, Object> ln = Net.Json.obj(lines.get(k));
                String s = Net.Json.str(ln, "Html", "");
                if (s.length() == 0) s = Net.Json.str(ln, "Text", "");
                s = stripHtml(s).trim();
                if (s.length() == 0) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(s);
            }
        }
        return sb.toString();
    }

    private static String stripHtml(String s) {
        String t = s.replaceAll("<[^>]*>", "");
        t = t.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&").replace("&quot;", "\"");
        return t;
    }

    // ================= 已答回填 =================

    private void loadSaved() {
        Ykt.quizCache(a, cid, quizId, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                Map<String, Object> root = Net.Json.obj(j);
                Map<String, Object> d1 = Net.Json.obj(root.get("data"));
                // 有的版本是 {data:{pid:r}}，有的套两层 {data:{data:{pid:r}}}
                Map<String, Object> saved = Net.Json.obj(d1.get("data"));
                if (saved.isEmpty()) saved = d1;
                int n = 0;
                for (int i = 0; i < pages.size(); i++) {
                    Page p = pages.get(i);
                    Object v = saved.get(p.pid);
                    if (v == null) v = saved.get(String.valueOf(p.pid));
                    if (v == null) continue;
                    if (applySaved(p, v)) n++;
                }
                if (n > 0) {
                    renderPage();
                    Ui.toast(a, "已回填上次作答的 " + n + " 题");
                }
            }

            @Override
            public void fail(String msg) {
                android.util.Log.w("YktQuiz", "get_result_cache " + msg);
            }
        });
    }

    private boolean applySaved(Page p, Object v) {
        if (v == null) return false;
        if (v instanceof Map) {
            Map<String, Object> m = Net.Json.obj(v);
            if (m.isEmpty()) return false;
            Map<String, String> bm = new HashMap<String, String>();
            for (Map.Entry<String, Object> e : m.entrySet()) {
                String k = e.getKey();
                if (!k.matches("[0-9]+")) continue;
                String s = String.valueOf(e.getValue());
                if (s.length() > 0 && !"null".equals(s)) bm.put(k, s);
            }
            if (!bm.isEmpty()) {
                blankAns.put(p.pid, bm);
                return true;
            }
            String c = Net.Json.str(m, "content", "");
            if (c.length() > 0) {
                Map<String, String> one = new HashMap<String, String>();
                one.put("1", c);
                blankAns.put(p.pid, one);
                return true;
            }
            return false;
        }
        String s = String.valueOf(v);
        s = s.replace("[", "").replace("]", "").replace("\"", "")
                .replace(",", "").replace(" ", "").toUpperCase();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') sb.append(c);
        }
        if (sb.length() == 0) return false;
        char[] cs = sb.toString().toCharArray();
        java.util.Arrays.sort(cs);
        choiceAns.put(p.pid, new String(cs));
        return true;
    }

    // ================= 渲染 =================

    private void go(int i) {
        if (pages.isEmpty()) return;
        if (i < 0 || i >= pages.size()) return;
        cur = i;
        renderPage();
    }

    private void renderPage() {
        if (pages.isEmpty()) return;
        final Page p = pages.get(cur);
        pager.setText("第 " + (cur + 1) + " / " + pages.size() + " 题　"
                + typeName(p.type) + " · " + trim(p.score) + " 分");
        status.setText("已作答 " + answered() + " / " + pages.size()
                + "　点选项作答，多选可再点取消");

        canvas.removeAllViews();
        blankBox.removeAllViews();

        int w = canvas.getWidth() > 0 ? canvas.getWidth() : widthGuess();
        final double scale = (double) w / cw;
        int h = (int) Math.round(ch * scale);
        LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) canvas.getLayoutParams();
        clp.height = h;
        canvas.setLayoutParams(clp);

        for (int i = 0; i < p.items.size(); i++) {
            Item it = p.items.get(i);
            if (it.url.length() > 0) addImage(it, scale);
            else addText(it, scale);
        }

        String sel = choiceAns.get(p.pid);
        for (int i = 0; i < p.opts.size(); i++) {
            addOpt(p, p.opts.get(i), scale, sel != null && sel.indexOf(p.opts.get(i).label) >= 0);
        }
        // 字母标号最后画，压在热区上面；不可点击，不会挡住选项
        for (int i = 0; i < p.opts.size(); i++) {
            addLabel(p.opts.get(i), scale,
                    sel != null && sel.indexOf(p.opts.get(i).label) >= 0);
        }

        if (p.blanks > 0) buildBlanks(p);
    }

    private void addImage(Item it, double scale) {
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.FIT_XY);
        int w = clamp((int) Math.round(it.w * scale), 1, 4000);
        int h = clamp((int) Math.round(it.h * scale), 1, 4000);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.leftMargin = Math.max(0, (int) Math.round(it.l * scale));
        lp.topMargin = Math.max(0, (int) Math.round(it.t * scale));
        canvas.addView(iv, lp);
        putImage(iv, it.url);
    }

    private void addText(Item it, double scale) {
        TextView tv = Ui.tv(a, it.text, (float) Math.max(10, it.h * scale * 0.32),
                Ui.TEXT_MAIN, false);
        tv.setPadding(0, 0, 0, 0);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Math.max(1, (int) Math.round(it.w * scale)), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Math.max(0, (int) Math.round(it.l * scale));
        lp.topMargin = Math.max(0, (int) Math.round(it.t * scale));
        canvas.addView(tv, lp);
    }

    /** 选项热区。选中就在整行上描边 + 右侧打勾；字母标号由 {@link #addLabel} 另画。 */
    private void addOpt(final Page p, final Opt o, double scale, boolean on) {
        FrameLayout hit = new FrameLayout(a);
        int w = clamp((int) Math.round(o.w * scale), 1, 4000);
        int h = clamp((int) Math.round(o.h * scale), 1, 4000);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.leftMargin = Math.max(0, (int) Math.round(o.l * scale));
        lp.topMargin = Math.max(0, (int) Math.round(o.t * scale));

        if (on) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(Ui.dp(a, 6));
            g.setColor(0x1A2B6CB0);
            g.setStroke(Ui.dp(a, 2), Ui.BRAND);
            hit.setBackground(g);

            TextView tick = Ui.tv(a, "✓", 13f, 0xFFFFFFFF, true);
            tick.setGravity(Gravity.CENTER);
            GradientDrawable cg = new GradientDrawable();
            cg.setShape(GradientDrawable.OVAL);
            cg.setColor(Ui.BRAND);
            tick.setBackground(cg);
            int d = Ui.dp(a, 20);
            FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(d, d);
            tlp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
            tlp.rightMargin = Ui.dp(a, 4);
            hit.addView(tick, tlp);
        }

        hit.setClickable(true);
        hit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggle(p, o.label);
                renderPage();
            }
        });
        canvas.addView(hit, lp);
    }

    /**
     * 选项字母标号。卷面图里没有 A./B.（114 页实测全无，形状只是一张张切好的 PNG），
     * 不画的话用户看不出选项顺序。位置取 Bullet 原始方块，选中变实心主题色。
     */
    private void addLabel(Opt o, double scale, boolean on) {
        TextView tv = new TextView(a);
        tv.setText(o.label);
        tv.setGravity(Gravity.CENTER);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setTextColor(on ? 0xFFFFFFFF : Ui.TEXT_MAIN);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(on ? Ui.BRAND : 0xFFEDF0F4);
        tv.setBackground(g);
        tv.setClickable(false);
        int d = clamp((int) Math.round(Math.max(o.bw, 26) * scale), Ui.dp(a, 22), Ui.dp(a, 44));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(d, d);
        lp.leftMargin = Math.max(0, (int) Math.round((o.bx + o.bw / 2) * scale) - d / 2);
        lp.topMargin = Math.max(0, (int) Math.round((o.by + o.bh / 2) * scale) - d / 2);
        canvas.addView(tv, lp);
    }

    /** 填空题：每空一个输入框，直接写进 blankAns，翻页不丢。 */
    private void buildBlanks(final Page p) {
        blankBox.addView(Ui.space(a, 10));
        Map<String, String> saved = blankAns.get(p.pid);
        for (int i = 1; i <= p.blanks; i++) {
            LinearLayout row = Ui.row(a);
            row.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
            TextView label = Ui.tv(a, "空 " + i, 12f, Ui.TEXT_SUB, false);
            label.setWidth(Ui.dp(a, 44));
            row.addView(label);
            final String key = String.valueOf(i);
            String v = saved == null ? "" : saved.get(key);
            final EditText et = Ui.input(a, v == null ? "" : v, InputType.TYPE_CLASS_TEXT);
            et.setHint("第 " + i + " 空");
            et.addTextChangedListener(new SimpleWatcher(p.pid, key));
            row.addView(et, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            blankBox.addView(row);
        }
    }

    private class SimpleWatcher implements TextWatcher {
        private final String pid;
        private final String key;

        SimpleWatcher(String pid, String key) {
            this.pid = pid;
            this.key = key;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int st, int c, int a) {
        }

        @Override
        public void onTextChanged(CharSequence s, int st, int b, int c) {
        }

        @Override
        public void afterTextChanged(Editable e) {
            Map<String, String> m = blankAns.get(pid);
            if (m == null) {
                m = new HashMap<String, String>();
                blankAns.put(pid, m);
            }
            String v = e.toString().trim();
            if (v.length() == 0) m.remove(key);
            else m.put(key, v);
        }
    }

    private int widthGuess() {
        int s = a.getResources().getDisplayMetrics().widthPixels;
        return Math.max(200, s - Ui.dp(a, 72));
    }

    // ================= 作答 =================

    private void toggle(Page p, String label) {
        String cur = choiceAns.get(p.pid);
        List<String> sel = new ArrayList<String>();
        if (cur != null) {
            for (int i = 0; i < cur.length(); i++) sel.add(String.valueOf(cur.charAt(i)));
        }
        if (sel.contains(label)) sel.remove(label);
        else sel.add(label);
        Collections.sort(sel);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sel.size(); i++) sb.append(sel.get(i));
        if (sb.length() == 0) choiceAns.remove(p.pid);
        else choiceAns.put(p.pid, sb.toString());
    }

    private int countOf(Page p) {
        if (choiceAns.containsKey(p.pid)) return 1;
        Map<String, String> m = blankAns.get(p.pid);
        return m == null || m.isEmpty() ? 0 : 1;
    }

    private int answered() {
        int n = 0;
        for (int i = 0; i < pages.size(); i++) {
            if (countOf(pages.get(i)) > 0) n++;
        }
        return n;
    }

    /** 答题卡：50 题靠翻页太慢，给个总览直接跳。 */
    private void showSheet() {
        if (pages.isEmpty()) return;
        ScrollView sv = new ScrollView(a);
        LinearLayout box = Ui.column(a);
        box.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 4));
        int perRow = 8;
        LinearLayout row = null;
        final AlertDialog dlg = new AlertDialog.Builder(a).setTitle("答题卡")
                .setView(sv).setNegativeButton("关闭", null).create();
        for (int i = 0; i < pages.size(); i++) {
            if (i % perRow == 0) {
                row = Ui.row(a);
                row.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
                box.addView(row);
            }
            final int idx = i;
            boolean on = countOf(pages.get(i)) > 0;
            TextView cell = Ui.tv(a, String.valueOf(i + 1), 13f,
                    on ? 0xFFFFFFFF : Ui.TEXT_SUB, true);
            cell.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(Ui.dp(a, 8));
            g.setColor(on ? Ui.BRAND : 0xFFF0F2F5);
            cell.setBackground(g);
            cell.setClickable(true);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dlg.dismiss();
                    go(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.dp(a, 38), 1f);
            lp.rightMargin = Ui.dp(a, 6);
            row.addView(cell, lp);
        }
        sv.addView(box);
        dlg.show();
    }

    // ================= 提交 =================

    private void confirmSubmit() {
        if (pages.isEmpty() || submitting) return;
        if (deadline > 0 && deadline < System.currentTimeMillis()) {
            told("已经过了截止时间", "截止 " + YktTodo.when(deadline) + "，交卷会被拒。");
            return;
        }
        int done = answered();
        if (done == 0) {
            Ui.toast(a, "还没有作答");
            return;
        }
        String msg = "已作答 " + done + " / " + pages.size() + " 题";
        if (done < pages.size()) msg += "，还有 " + (pages.size() - done) + " 题没答";
        msg += "。\n\n提交后答案会送到雨课堂，App 里不能撤回。";
        new AlertDialog.Builder(a).setTitle("确认交卷")
                .setMessage(msg)
                .setPositiveButton("交卷", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        doSubmit();
                    }
                })
                .setNegativeButton("再检查一下", null)
                .show();
    }

    private void doSubmit() {
        submitting = true;
        submit.setEnabled(false);
        submit.setText("正在交卷…");

        final long sec = System.currentTimeMillis() / 1000;
        Ykt.quizSubmit(a, "/v2/api/web/quiz/entire_quiz_submit", submitBody(sec, false),
                new Ykt.Cb() {
                    @Override
                    public void ok(Object j) {
                        // 重复交卷也返回 errcode:0 + errmsg「已交卷」——先判这个，
                        // 别当成失败去换接口重试（文档 §2.3/§2.4）
                        if (okSubmit(j)) settled();
                        else if (Ykt.alreadySubmitted(j)) settledAlready();
                        else retry(sec, String.valueOf(j));
                    }

                    @Override
                    public void fail(String msg) {
                        retry(sec, msg);
                    }
                });
    }

    /** 第二层：部分学校的版本用 retry_quiz_submit 收卷，body 一样。 */
    private void retry(final long sec, final String why) {
        android.util.Log.w("YktQuiz", "entire_quiz_submit 未成功：" + why);
        submit.setText("换接口重试…");
        Ykt.quizSubmit(a, "/v2/api/web/quiz/retry_quiz_submit", submitBody(sec, false),
                new Ykt.Cb() {
                    @Override
                    public void ok(Object j) {
                        if (okSubmit(j)) settled();
                        else if (Ykt.alreadySubmitted(j)) settledAlready();
                        else cacheEach(sec, why + " / " + String.valueOf(j));
                    }

                    @Override
                    public void fail(String msg) {
                        cacheEach(sec, why + " / " + msg);
                    }
                });
    }

    /**
     * 第三层：把答案存进服务端缓存，至少不白做。
     * 字段是大写 problemID、时间单位秒，和上面两个接口不是一套。
     */
    private void cacheEach(final long sec, final String why) {
        submit.setText("保存答案…");
        StringBuilder sb = new StringBuilder();
        sb.append("{\"classroom_id\":\"").append(esc(cid)).append("\",\"quiz_id\":\"")
                .append(esc(quizId)).append("\",\"results\":[");
        boolean first = true;
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            String r = resultOf(p);
            if (r == null) continue;
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"problemID\":\"").append(esc(p.pid)).append("\",\"result\":")
                    .append(r).append(",\"time\":").append(sec).append('}');
        }
        sb.append("]}");
        if (first) {
            resetButton();
            told("交卷失败", "没有任何作答可提交。");
            return;
        }
        Ykt.quizCacheEach(a, sb.toString(), new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                // 前两层返回里若出现过「已交卷」，这里也别再报「没交成」
                if (Ykt.alreadySubmitted(why)) {
                    settledAlready();
                    return;
                }
                resetButton();
                boolean saved = Ykt.okQuiz(j);
                told(saved ? "没交成，答案已暂存" : "交卷失败",
                        (saved ? "整卷提交被拒，答案已经存到雨课堂的缓存里。\n"
                                : "三层接口都没走通。\n")
                                + "建议到网页端确认后再交一次。\n\n返回：" + clip(why));
            }

            @Override
            public void fail(String msg) {
                resetButton();
                told("交卷失败", "三层接口都没走通，答案只存在这台手机上。\n\n"
                        + clip(why) + "\n" + clip(msg));
            }
        });
    }

    private void resetButton() {
        submitting = false;
        submit.setEnabled(true);
        submit.setText("提交试卷");
    }

    private String submitBody(long sec, boolean withNulls) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"quiz_id\":\"").append(esc(quizId)).append("\",\"classroom_id\":\"")
                .append(esc(cid)).append("\",\"data\":[");
        boolean first = true;
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            String r = resultOf(p);
            if (r == null) {
                if (!withNulls) continue;
                r = "null";
            }
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"problem_id\":\"").append(esc(p.pid)).append("\",\"result\":")
                    .append(r).append(",\"submit_time\":").append(sec).append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    /** 选择题是 "A"/"AC" 字符串，填空题是 {"1":"x"} 对象，没答返回 null。 */
    private String resultOf(Page p) {
        String s = choiceAns.get(p.pid);
        if (s != null && s.length() > 0) return "\"" + s + "\"";
        Map<String, String> m = blankAns.get(p.pid);
        if (m != null && !m.isEmpty()) {
            List<String> keys = new ArrayList<String>(m.keySet());
            Collections.sort(keys, new Comparator<String>() {
                @Override
                public int compare(String x, String y) {
                    return Integer.parseInt(x) - Integer.parseInt(y);
                }
            });
            StringBuilder sb = new StringBuilder("{");
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(keys.get(i)).append("\":\"")
                        .append(esc(m.get(keys.get(i)))).append('"');
            }
            return sb.append('}').toString();
        }
        return null;
    }

    /**
     * 交卷成功判据。只看 errcode 会被坑：服务端可能返回 errcode=0 但 errmsg 写
     * 「已交卷，不能重复提交」，那种其实是没交上。
     */
    private boolean okSubmit(Object j) {
        if (!Ykt.okQuiz(j)) return false;
        Map<String, Object> m = Net.Json.obj(j);
        String msg = Net.Json.str(m, "errmsg", "");
        if (msg.length() == 0) msg = Net.Json.str(m, "msg", "");
        return !(msg.contains("已交") || msg.contains("重复") || msg.contains("不能"));
    }

    private void settled() {
        submitting = false;
        submit.setEnabled(true);
        submit.setText("已提交");
        submit.setClickable(false);
        new AlertDialog.Builder(a).setTitle("交卷成功")
                .setMessage("答案已经交上去了。")
                .setPositiveButton("返回", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        if (host != null) host.pop();
                    }
                })
                .setCancelable(false)
                .show();
    }

    /**
     * 「之前已经交过卷」：提示后直接退出。
     * 绝对不能重新取卷 —— 已交卷的试卷 quiz_info 取不到题，
     * 会把「已交卷」变成「取卷失败」（文档 §2.4）。
     */
    private void settledAlready() {
        submitting = false;
        submit.setEnabled(false);
        submit.setText("已提交");
        new AlertDialog.Builder(a).setTitle("已交卷")
                .setMessage("这份试卷之前已经交过卷，不需要再作答。")
                .setPositiveButton("返回", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        if (host != null) host.pop();
                    }
                })
                .setCancelable(false)
                .show();
    }

    /** 失败时把原始返回摆出来，还带复制 —— 报错文案会变，别只看翻译。 */
    private void told(String title, String msg) {
        lastError = title + "\n" + msg;
        new AlertDialog.Builder(a).setTitle(title).setMessage(msg)
                .setPositiveButton("知道了", null)
                .setNeutralButton("复制详情", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        copy();
                    }
                })
                .show();
    }

    private void copy() {
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Activity.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("ykt-quiz", lastError));
            Ui.toast(a, "已复制");
        } catch (Exception e) {
            Ui.toast(a, "复制失败");
        }
    }

    // ================= 杂项 =================

    private static String typeName(String type) {
        if ("SingleChoice".equals(type)) return "单选";
        if ("MultipleChoice".equals(type)) return "多选";
        if ("FillBlank".equals(type)) return "填空";
        if ("ShortAnswer".equals(type) || "Subject".equals(type)) return "主观";
        if ("Judgement".equals(type)) return "判断";
        return type.length() == 0 ? "题目" : type;
    }

    private static String trim(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.001) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    private static String clip(String s) {
        if (s == null) return "";
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }

    private static int clamp(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }

    /** 图片失败要看得见。静默留白会让人以为是没渲染，排查过一次。 */
    private void putImage(final ImageView iv, final String url) {
        Bitmap b = CACHE.get(url);
        if (b != null) {
            iv.setImageBitmap(b);
            return;
        }
        Img.loadYkt(a, url, IMG_REFERER, new Img.BitmapCb() {
            @Override
            public void ok(Bitmap bm) {
                CACHE.put(url, bm);
                iv.setImageBitmap(bm);
            }

            @Override
            public void fail(String msg) {
                android.util.Log.w("YktQuiz", "图挂了 " + url + " " + msg);
                GradientDrawable g = new GradientDrawable();
                g.setColor(0xFFF2F3F5);
                g.setStroke(Ui.dp(a, 1), 0xFFE0E3E8);
                iv.setBackground(g);
            }
        });
    }
}
