package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 考试作答页（leaf_type=5）。学堂在线考试系统，独立于主站的另一套协议。
 *
 * <p>链路（顺序不能乱）：</p>
 * <ol>
 * <li>leaf_info 换 exam_id（列表里传来的可能是 leaf id）；</li>
 * <li>cover 拿时间/监考标记 —— 未开考/已结束/监考三种直接拦截，不取卷；</li>
 * <li>gen_token 换票（token 同时就是登录 URL 里的 crypt）；</li>
 * <li>{@link YktExamWeb} 真导航 loginUrl 拿考试系统 Cookie；</li>
 * <li>show_paper 取卷，空卷先 start_paper 再取一次；</li>
 * <li>cache_results 回填已答；</li>
 * <li>提交：<b>先</b> answer_problem（result 是<b>数组</b>、time 是<b>毫秒</b>、
 *     problem_id 能转数字就转数字），<b>再</b> submit_paper。
 *     交卷被拒时答案已在服务端，只能提示「答案已保存」，不能谎报成功。</li>
 * </ol>
 */
public class YktExam {

    private final Activity a;
    private final MainActivity host;
    private final String cid;
    private final String idFromList;
    private final String fallbackTitle;

    private final LinearLayout root;
    private final LinearLayout header;
    private final TextView head;
    private final TextView meta;
    private final LinearLayout body;
    private final TextView submit;

    private final Handler clock = new Handler();
    private final List<Q> qs = new ArrayList<Q>();
    private final List<String> rawJsons = new ArrayList<String>();

    private String examId = "";
    private String examHost = "";
    private long deadlineMs = 0;
    private long startMs = 0;
    private boolean submitting = false;
    private boolean loaded = false;
    /** 「开始考试」在途标记，防止按钮连点造成重复 start_paper。 */
    private boolean startingExam = false;

    /** 自动保存：作答后 1.5 秒静默存到考试系统（真雨课堂客户端同款），退出重进靠 cache_results 恢复。 */
    private boolean dirty = false;
    private boolean saving = false;
    private TextView savedTip;

    /** 卷面图挂 CDN，Referer 不对会 403（和试卷页同一套）。 */
    private static final String IMG_REFERER = Ykt.BASE + "/";

    private static class Q {
        String id = "";
        String type = "";
        String typeName = "";
        double score = 1;
        String stem = "";
        String section = "";        // 大题标题，只挂块内第一题

        final List<String[]> opts = new ArrayList<String[]>();  // [key, html]
        int blanks = 0;

        final List<String> sel = new ArrayList<String>();
        final Map<String, String> blankVals = new LinkedHashMap<String, String>();
        String text = "";
        final List<String> pics = new ArrayList<String>();
        boolean answered;

        LinearLayout card;
        TextView tag;
        final List<View> optRows = new ArrayList<View>();
        LinearLayout picRow;
    }

    public static View build(Activity a, MainActivity host, String cid,
                             String id, String title) {
        YktExam e = new YktExam(a, host, cid, id, title);
        e.load();
        // 必须包一层滚动容器：卷面几十道题 + 大图，不包根本滑不动
        return Ui.scrollTight(a, e.root);
    }

    private YktExam(Activity a, MainActivity host, String cid, String id, String title) {
        this.a = a;
        this.host = host;
        this.cid = cid;
        this.idFromList = id;
        this.fallbackTitle = title;
        this.root = Ui.column(a);

        header = Ui.card(a);
        head = Ui.tv(a, title, 15f, Ui.TEXT_MAIN, true);
        header.addView(head);
        meta = Ui.tv(a, "加载中…", 12f, Ui.TEXT_HINT, false);
        meta.setPadding(0, Ui.dp(a, 6), 0, 0);
        header.addView(meta);
        savedTip = Ui.tv(a, "做题时会自动保存进度，中途退出再进来不丢", 11f, Ui.TEXT_HINT, false);
        savedTip.setPadding(0, Ui.dp(a, 3), 0, 0);
        header.addView(savedTip);
        root.addView(header);
        root.addView(Ui.space(a, 12));

        body = Ui.column(a);
        root.addView(body);
        root.addView(Ui.space(a, 12));

        submit = Ui.button(a, "保存并交卷", Ui.BRAND);
        submit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmSubmit();
            }
        });
        submit.setEnabled(false);
        submit.setAlpha(0.5f);
        root.addView(submit);
    }

    // ================= 加载 =================

    private void load() {
        setMeta("解析考试编号…");
        // 列表可能传 exam_id（待办汇总接口）也可能传 leaf id（章节树），统一先换一次
        Ykt.leafInfo(a, cid, idFromList, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                String biz = Ykt.leafBizId(j);
                examId = biz.length() > 0 ? biz : idFromList;
                loadCover();
            }

            @Override
            public void fail(String msg) {
                // 换不出来就当传入的本来就是 exam_id（待办汇总就是它）
                examId = idFromList;
                loadCover();
            }
        });
    }

    private void setMeta(String s) {
        meta.setText(s);
    }

    private void loadCover() {
        setMeta("读取考试信息…");
        Ykt.examCover(a, cid, examId, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                Map<String, Object> root = Net.Json.obj(j);
                Map<String, Object> d = Net.Json.obj(root.get("data"));
                rawJsons.add(clip(String.valueOf(j)));
                if (d.isEmpty()) {
                    blocked("考试信息没取到", "cover 没返回数据。\n" + clip(String.valueOf(j)));
                    return;
                }
                // result.status：1=未交卷（含做一半没交），3+=已交卷（实测 4=已出分）。
                // 已交卷的考试 deadline 可能是 0/已过，必须放在时间检查前面
                Map<String, Object> res = Net.Json.obj(d.get("result"));
                if (Net.Json.num(res, "status", 1) >= 3) {
                    alreadyDone("这场考试之前已经交过卷");
                    return;
                }
                startMs = Ykt.ms(d.get("start_time"));
                deadlineMs = Ykt.ms(d.get("deadline"));

                long now = System.currentTimeMillis();
                if (startMs > now + 60000) {
                    blocked("还没到开考时间",
                            YktTodo.when(startMs) + " 开考，现在进去也取不到卷子。");
                    return;
                }
                if (deadlineMs > 0 && deadlineMs < now) {
                    blocked("这场考试已经结束", "截止 " + YktTodo.when(deadlineMs) + "。");
                    return;
                }
                Map<String, Object> face = Net.Json.obj(d.get("face_auth_status"));
                // page_switch_detection 只是切屏统计，普通小测也开，算进去会误杀
                boolean proctored = Net.Json.num(face, "online_proctor", 0) == 1
                        || Net.Json.num(d, "online_proctor", 0) == 1
                        || Net.Json.num(face, "web_random_take_face_photo", 0) == 1
                        || Net.Json.num(face, "screen_capture", 0) == 1
                        || Net.Json.num(d, "web_random_take_face_photo", 0) == 1;
                if (proctored) {
                    blocked("开了在线监考/人脸核验",
                            "这场考试要求身份核验或防作弊监控，App 里交不上去，"
                                    + "只能在考试系统的网页里完成。");
                    return;
                }
                loadToken();
            }

            @Override
            public void fail(String msg) {
                blocked("考试信息加载失败", msg);
            }
        });
    }

    private void loadToken() {
        setMeta("换取考试凭证…");
        Ykt.examToken(a, cid, examId, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                Map<String, Object> d = Net.Json.obj(Net.Json.obj(j).get("data"));
                String token = Net.Json.str(d, "token", "");
                String userId = Net.Json.str(d, "user_id", "");
                String host = Net.Json.str(d, "exam_host", Ykt.EXAM_HOST_DEFAULT);
                if (host.endsWith("/")) host = host.substring(0, host.length() - 1);
                if (token.length() == 0) {
                    blocked("换票失败", "gen_token 没返回 token。\n" + clip(String.valueOf(j)));
                    return;
                }
                examHost = host;
                login(token, userId);
            }

            @Override
            public void fail(String msg) {
                blocked("换票失败", msg);
            }
        });
    }

    private void login(String token, String userId) {
        setMeta("登录考试系统…");
        // crypt 就是 token；next 必须整串 URL 编码，考试系统拿它当回跳地址
        String next = examHost + "/exam/" + examId + "?isFrom=2";
        String loginUrl;
        try {
            loginUrl = examHost + "/login?exam_id=" + java.net.URLEncoder.encode(examId, "UTF-8")
                    + "&user_id=" + java.net.URLEncoder.encode(userId, "UTF-8")
                    + "&crypt=" + java.net.URLEncoder.encode(token, "UTF-8")
                    + "&next=" + java.net.URLEncoder.encode(next, "UTF-8")
                    + "&language=zh";
        } catch (Exception e) {
            loginUrl = examHost + "/login?exam_id=" + examId + "&user_id=" + userId
                    + "&crypt=" + token + "&next=" + next + "&language=zh";
        }
        YktExamWeb.login(a, examHost, loginUrl, new YktExamWeb.Cb() {
            @Override
            public void ok(String cookie) {
                fetchPaper(0);
            }

            @Override
            public void fail(String msg) {
                blocked("登录考试系统失败", msg + "\n\n也可以直接在网页里作答。");
            }
        });
    }

    /** 取卷。第一次返回空卷 → start_paper → 再取一次。attempt 防死循环。 */
    private void fetchPaper(final int attempt) {
        setMeta(attempt == 0 ? "取卷中…" : "开卷重试…");
        YktExamWeb.call(a, "GET", "/exam_room/show_paper?exam_id=" + examId, null, referer(),
                new YktExamWeb.Cb() {
                    @Override
                    public void ok(String text) {
                        Object j = Net.Json.parse(text);
                        rawJsons.add(clip(text));
                        if (!okExam(j)) {
                            // 已交卷的考试 show_paper 会拒绝 —— 别误报「取卷失败」
                            if (Ykt.alreadySubmitted(j)) {
                                alreadyDone("这场考试之前已经交过卷");
                                return;
                            }
                            // 「考试尚未开始」是可引导的状态，单独给开始按钮，别甩原始 JSON
                            if (looksNotStarted(text)) {
                                notStartedCard();
                                return;
                            }
                            blocked("取卷失败", clip(text));
                            return;
                        }
                        Map<String, Object> d = Net.Json.obj(Net.Json.obj(j).get("data"));
                        List<Object> problems = Net.Json.arr(d, "problems");
                        if (problems.isEmpty() && attempt == 0) {
                            // 空卷：有的学校版本要先 start_paper 才给题
                            YktExamWeb.call(a, "POST", "/exam_room/start_paper",
                                    "{\"exam_id\":\"" + esc(examId) + "\"}", referer(),
                                    new YktExamWeb.Cb() {
                                        @Override
                                        public void ok(String t2) {
                                            Object j2 = Net.Json.parse(t2);
                                            if (okExam(j2)) fetchPaper(1);
                                            else if (Ykt.alreadySubmitted(j2))
                                                alreadyDone("这场考试之前已经交过卷");
                                            else if (looksNotStarted(t2)) notStartedCard();
                                            else blocked("开卷失败", clip(t2));
                                        }

                                        @Override
                                        public void fail(String msg) {
                                            if (Ykt.alreadySubmitted(msg))
                                                alreadyDone("这场考试之前已经交过卷");
                                            else if (looksNotStarted(msg)) notStartedCard();
                                            else blocked("开卷失败", msg);
                                        }
                                    });
                            return;
                        }
                        if (problems.isEmpty()) {
                            blocked("卷子是空的", "两次取卷都没有题目。\n" + clip(text));
                            return;
                        }
                        parsePaper(d);
                        loadCache();
                    }

                    @Override
                    public void fail(String msg) {
                        if (attempt == 0) {
                            // 网络抖动先重试一次再报错
                            fetchPaper(1);
                            return;
                        }
                        if (Ykt.alreadySubmitted(msg)) {
                            alreadyDone("这场考试之前已经交过卷");
                            return;
                        }
                        if (looksNotStarted(msg)) {
                            notStartedCard();
                            return;
                        }
                        blocked("取卷失败", msg);
                    }
                });
    }

    private void parsePaper(Map<String, Object> paper) {
        qs.clear();
        String t = Net.Json.str(paper, "title", "");
        head.setText(t.length() > 0 ? t : fallbackTitle);
        boolean hasDict = Net.Json.bool(paper, "has_problem_dict", false);
        List<Object> problems = Net.Json.arr(paper, "problems");
        List<Object> blocks = new ArrayList<Object>();
        if (hasDict) {
            blocks.addAll(problems);
        } else {
            Map<String, Object> one = new LinkedHashMap<String, Object>();
            one.put("problems", problems);
            blocks.add(one);
        }
        for (int b = 0; b < blocks.size(); b++) {
            Map<String, Object> blk = Net.Json.obj(blocks.get(b));
            String bTitle = hasDict ? Net.Json.str(blk, "title", "") : "";
            List<Object> arr = hasDict ? Net.Json.arr(blk, "problems") : problems;
            boolean first = true;
            for (int i = 0; i < arr.size(); i++) {
                Q q = parseQ(Net.Json.obj(arr.get(i)));
                if (q == null) continue;
                // 大题标题只挂块内第一题，每题都挂会重复一屏
                if (first && bTitle.length() > 0) {
                    q.section = bTitle;
                    first = false;
                }
                qs.add(q);
            }
        }
    }

    private Q parseQ(Map<String, Object> pm) {
        String id = idOf(pm.get("ProblemID"));
        if (id.length() == 0) id = idOf(pm.get("problem_id"));
        if (id.length() == 0) id = idOf(pm.get("id"));
        if (id.length() == 0 || "0".equals(id)) return null;

        Q q = new Q();
        q.id = id;
        Object pt = pm.get("ProblemType");
        q.type = examType(pt);
        q.typeName = Net.Json.str(pm, "TypeRenameText", typeName(q.type));
        q.score = Net.Json.num(pm, "Score", Net.Json.num(pm, "score", 1));
        // 考试卷面里的 <img> 常是相对路径，默认补的是主站域名（changjiang.yuketang.cn）
        // 但考试内容全在 examHost 上，域名补错就是 404 —— 必须在解析时就换成考试域名
        q.stem = absImg(Net.Json.str(pm, "Body", ""));

        List<Object> opts = Net.Json.arr(pm, "Options");
        for (int i = 0; i < opts.size(); i++) {
            Map<String, Object> o = Net.Json.obj(opts.get(i));
            String key = Net.Json.str(o, "key", Net.Json.str(o, "Key", ""));
            String val = Net.Json.str(o, "value", Net.Json.str(o, "Value", ""));
            if (key.length() > 0) q.opts.add(new String[]{key, absImg(val)});
        }
        // 判断题没给选项时补「正确/错误」，提交按 A/B 传
        if ("6".equals(q.type) && q.opts.isEmpty()) {
            q.opts.add(new String[]{"A", "正确"});
            q.opts.add(new String[]{"B", "错误"});
        }

        Object bl = pm.get("Blanks");
        if (bl instanceof List) q.blanks = Net.Json.arr(bl).size();
        else q.blanks = (int) Net.Json.num(pm, "Blanks", q.blanks);
        return q;
    }

    /** 考试题型可能是数字 1-6，也可能是字符串（和试卷那套词），统一映射。 */
    private static String examType(Object pt) {
        if (pt instanceof Number) {
            int n = (int) ((Number) pt).doubleValue();
            if (n >= 1 && n <= 6) return String.valueOf(n);
            return "?";
        }
        String s = pt == null ? "1" : String.valueOf(pt);
        if (s.contains("Single")) return "1";
        if (s.contains("Multiple") || s.contains("Polling")) return "2";
        if (s.contains("Fill") || s.contains("Blank")) return "4";
        if (s.contains("Short") || s.contains("Subject")) return "5";
        if (s.contains("Judge") || s.contains("True")) return "6";
        if (s.matches("[1-6]")) return s;
        return "?";
    }

    private void loadCache() {
        setMeta("回填已答题目…");
        YktExamWeb.call(a, "GET", "/exam_room/cache_results?exam_id=" + examId, null,
                referer(), new YktExamWeb.Cb() {
                    @Override
                    public void ok(String text) {
                        Object j = Net.Json.parse(text);
                        Map<String, Object> d = Net.Json.obj(Net.Json.obj(j).get("data"));
                        List<Object> results = Net.Json.arr(d, "results");
                        if (results.isEmpty()) results = Net.Json.arr(d, "result");
                        int n = 0;
                        for (int i = 0; i < results.size(); i++) {
                            Map<String, Object> r = Net.Json.obj(results.get(i));
                            String pid = idOf(r.get("problem_id"));
                            if (pid.length() == 0) pid = idOf(r.get("ProblemID"));
                            if (applySaved(pid, r.get("result"))) n++;
                        }
                        render(n);
                    }

                    @Override
                    public void fail(String msg) {
                        // 回填失败不拦着做题，空着答就行
                        android.util.Log.w("YktExam", "cache_results " + msg);
                        render(0);
                    }
                });
    }

    private boolean applySaved(String pid, Object v) {
        if (pid.length() == 0 || v == null) return false;
        for (int i = 0; i < qs.size(); i++) {
            Q q = qs.get(i);
            if (!q.id.equals(pid)) continue;
            if (v instanceof List) {
                for (int k = 0; k < Net.Json.arr(v).size(); k++) {
                    String s = String.valueOf(Net.Json.arr(v).get(k)).trim();
                    if (s.matches("[A-Ha-h]")) q.sel.add(s.toUpperCase());
                }
                if (!q.sel.isEmpty()) {
                    q.answered = true;
                    return true;
                }
                return false;
            }
            if (v instanceof Map) {
                Map<String, Object> m = Net.Json.obj(v);
                if (m.containsKey("content")) {
                    q.text = Net.Json.str(m, "content", "");
                    List<Object> ps = Net.Json.arr(m, "pics");
                    for (int k = 0; k < ps.size(); k++) {
                        String u = picUrl(ps.get(k));
                        if (u.length() > 0) q.pics.add(u);
                    }
                    if (q.text.length() > 0 || !q.pics.isEmpty()) {
                        q.answered = true;
                        return true;
                    }
                    return false;
                }
                int filled = 0;
                for (Map.Entry<String, Object> e : m.entrySet()) {
                    if (!e.getKey().matches("[0-9]+")) continue;
                    String s = String.valueOf(e.getValue());
                    if (s.length() > 0 && !"null".equals(s)) {
                        q.blankVals.put(e.getKey(), s);
                        filled++;
                    }
                }
                if (filled > 0) {
                    q.answered = true;
                    return true;
                }
                return false;
            }
            String s = String.valueOf(v).trim();
            if (s.matches("[A-Ha-hA-Ha-h,\\s]+") && s.length() > 0) {
                for (int k = 0; k < s.length(); k++) {
                    char c = s.charAt(k);
                    if (c >= 'A' && c <= 'H') q.sel.add(String.valueOf(c));
                    else if (c >= 'a' && c <= 'h') q.sel.add(String.valueOf((char) (c - 32)));
                }
                if (!q.sel.isEmpty()) {
                    q.answered = true;
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    /**
     * 考试卷面图片 URL 修正：src="/xxx" 这类相对路径补 <b>examHost</b> 域名
     * （默认渲染层会补主站域名，考试图在考试域名上，补错就是 404）；
     * 协议相对 "//x" 保持；明文 http:// 升 https（targetSdk 28+ 拒载明文流量）。
     */
    private String absImg(String html) {
        if (html == null || html.length() == 0) return html;
        if (examHost.length() > 0) {
            html = html.replaceAll("(?i)(<img[^>]+src\\s*=\\s*[\"']?)/(?!/)",
                    "$1" + examHost + "/");
        }
        return html.replace("http://", "https://");
    }

    private static String picUrl(Object v) {
        if (v == null) return "";
        if (v instanceof Map) {
            return Net.Json.str(Net.Json.obj(v), "pic",
                    Net.Json.str(Net.Json.obj(v), "thumb", ""));
        }
        return String.valueOf(v);
    }

    // ================= 渲染 =================

    private void render(int backfilled) {
        body.removeAllViews();
        for (int i = 0; i < qs.size(); i++) {
            body.addView(cardOf(i, qs.get(i)));
            if (i < qs.size() - 1) body.addView(Ui.space(a, 12));
        }
        submit.setEnabled(true);
        submit.setAlpha(1f);
        setMeta(qs.size() + " 题 · 已答 " + answered() + " 题"
                + (backfilled > 0 ? "（已回填 " + backfilled + " 题）" : ""));
        startClock();
        loaded = true;
    }

    private int answered() {
        int n = 0;
        for (int i = 0; i < qs.size(); i++) {
            if (qs.get(i).answered) n++;
        }
        return n;
    }

    /** 倒计时只刷 meta 一行文字，每秒一次，不重建页面（输入框不掉焦点）。 */
    private void startClock() {
        clock.removeCallbacks(tick);
        clock.postDelayed(tick, 1000);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!loaded) return;
            StringBuilder sb = new StringBuilder();
            sb.append(qs.size()).append(" 题 · 已答 ").append(answered()).append(" 题");
            if (deadlineMs > 0) {
                long diff = deadlineMs - System.currentTimeMillis();
                sb.append(" · 剩余 ");
                if (diff <= 0) sb.append("已结束");
                else {
                    long h = diff / 3600000L;
                    long m = (diff % 3600000L) / 60000L;
                    long s = (diff % 60000L) / 1000L;
                    if (h > 0) sb.append(h).append(':');
                    sb.append(String.format(java.util.Locale.US, "%02d:%02d", m, s));
                }
            }
            meta.setText(sb.toString());
            clock.postDelayed(this, 1000);
        }
    };

    private View cardOf(final int idx, final Q q) {
        LinearLayout card = Ui.card(a);
        q.card = card;

        if (q.section.length() > 0) {
            TextView sec = Ui.tv(a, q.section, 13.5f, Ui.BRAND, true);
            sec.setPadding(0, 0, 0, Ui.dp(a, 4));
            card.addView(sec);
        }

        LinearLayout headRow = Ui.row(a);
        headRow.addView(Ui.tv(a, "第 " + (idx + 1) + " 题 · " + q.typeName
                + (q.score > 0 ? " · " + trim(q.score) + " 分" : ""), 14f, Ui.TEXT_MAIN, true),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        q.tag = Ui.tag(a, q.answered ? "已答" : "未答",
                Ui.soft(q.answered ? Ui.OK : Ui.TEXT_HINT),
                q.answered ? Ui.OK : Ui.TEXT_HINT);
        headRow.addView(q.tag);
        card.addView(headRow);
        card.addView(Ui.space(a, 8));

        if (q.stem.length() > 0) card.addView(YktHtml.stem(a, q.stem, 14f, IMG_REFERER));

        for (int k = 0; k < q.opts.size(); k++) {
            final String[] o = q.opts.get(k);
            LinearLayout row = Ui.row(a);
            row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
            TextView badge = letterBadge(o[0], q.sel.contains(o[0]));
            row.addView(badge);
            row.addView(Ui.hspace(a, 10));
            row.addView(YktHtml.text(a, o[1], 14f, Ui.TEXT_MAIN, IMG_REFERER),
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if ("1".equals(q.type) || "6".equals(q.type)) {
                        q.sel.clear();
                        q.sel.add(o[0]);
                    } else if (q.sel.contains(o[0])) {
                        q.sel.remove(o[0]);
                    } else {
                        q.sel.add(o[0]);
                    }
                    refreshOpts(q);
                    markDirty();
                }
            });
            q.optRows.add(row);
            card.addView(row);
        }

        for (int k = 1; k <= q.blanks; k++) {
            LinearLayout row = Ui.row(a);
            row.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
            TextView lb = Ui.tv(a, "空 " + k, 12f, Ui.TEXT_SUB, false);
            lb.setWidth(Ui.dp(a, 44));
            row.addView(lb);
            final String key = String.valueOf(k);
            String v = q.blankVals.get(key);
            EditText et = Ui.input(a, v == null ? "" : v, InputType.TYPE_CLASS_TEXT);
            et.setHint("第 " + k + " 空");
            et.addTextChangedListener(new BlankWatcher(q, key));
            row.addView(et, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(row);
        }

        if ("5".equals(q.type)) {
            final EditText et = Ui.input(a, q.text, InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            et.setMinLines(3);
            et.setGravity(Gravity.TOP);
            et.setHint("写下你的答案…");
            et.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int x, int y, int z) {
                }

                @Override
                public void onTextChanged(CharSequence s, int x, int y, int z) {
                }

                @Override
                public void afterTextChanged(Editable e) {
                    q.text = e.toString().trim();
                    markDirty();
                }
            });
            card.addView(et);
            q.picRow = Ui.column(a);
            card.addView(q.picRow);
            TextView addPic = Ui.link(a, "＋ 添加图片（选完自动上传）");
            addPic.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    addPic(q);
                }
            });
            card.addView(addPic);
            renderPics(q);
        }

        return card;
    }

    private TextView letterBadge(String key, boolean on) {
        TextView tv = Ui.tv(a, key, 13f, on ? 0xFFFFFFFF : Ui.TEXT_MAIN, true);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(on ? Ui.BRAND : 0xFFEDF0F4);
        tv.setBackground(g);
        int d = Ui.dp(a, 28);
        tv.setLayoutParams(new LinearLayout.LayoutParams(d, d));
        return tv;
    }

    private void refreshOpts(Q q) {
        int oi = 0;
        for (int i = 0; i < q.card.getChildCount(); i++) {
            View v = q.card.getChildAt(i);
            if (!(v instanceof LinearLayout) || !q.optRows.contains(v)) continue;
            LinearLayout row = (LinearLayout) v;
            String[] o = q.opts.get(oi++);
            boolean on = q.sel.contains(o[0]);
            TextView badge = (TextView) row.getChildAt(0);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(on ? Ui.BRAND : 0xFFEDF0F4);
            badge.setBackground(g);
            badge.setTextColor(on ? 0xFFFFFFFF : Ui.TEXT_MAIN);
            row.setBackgroundColor(on ? 0x1A2B6CB0 : 0x00000000);
        }
        q.answered = isAnswered(q);
        refreshTag(q);
    }

    private boolean isAnswered(Q q) {
        if (q.opts.size() > 0) return !q.sel.isEmpty();
        if (q.blanks > 0) return !q.blankVals.isEmpty();
        if ("5".equals(q.type)) return q.text.length() > 0 || !q.pics.isEmpty();
        return false;
    }

    private void refreshTag(Q q) {
        if (q.tag == null) return;
        q.tag.setText(q.answered ? "已答" : "未答");
        q.tag.setTextColor(q.answered ? Ui.OK : Ui.TEXT_HINT);
    }

    private void renderPics(final Q q) {
        if (q.picRow == null) return;
        q.picRow.removeAllViews();
        if (q.pics.isEmpty()) return;
        LinearLayout row = Ui.row(a);
        row.setPadding(0, Ui.dp(a, 8), 0, 0);
        for (int i = 0; i < q.pics.size() && i < 6; i++) {
            final ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Ui.dp(a, 64), Ui.dp(a, 64));
            if (i > 0) lp.leftMargin = Ui.dp(a, 6);
            row.addView(iv, lp);
            Img.loadYkt(a, q.pics.get(i), Ykt.BASE + "/", new Img.BitmapCb() {
                @Override
                public void ok(Bitmap bm) {
                    if (iv.isAttachedToWindow()) iv.setImageBitmap(bm);
                }

                @Override
                public void fail(String msg) {
                    if (iv.isAttachedToWindow()) iv.setBackgroundColor(0xFFF2F3F5);
                }
            });
        }
        q.picRow.addView(row);
    }

    private void addPic(final Q q) {
        host.pickImage(new MainActivity.PickCb() {
            @Override
            public void pick(Uri uri) {
                readAndUpload(q, uri);
            }
        });
    }

    private void readAndUpload(final Q q, final Uri uri) {
        Ui.toast(a, "正在上传图片…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    java.io.InputStream in = a.getContentResolver().openInputStream(uri);
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    in.close();
                    final byte[] bytes = bos.toByteArray();
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Ykt.uploadImage(a, cid, bytes, "jpg", new Ykt.Cb() {
                                @Override
                                public void ok(Object url) {
                                    q.pics.add(String.valueOf(url));
                                    renderPics(q);
                                    Ui.toast(a, "图片已上传");
                                    markDirty();
                                }

                                @Override
                                public void fail(String msg) {
                                    told("图片上传失败", msg);
                                }
                            });
                        }
                    });
                } catch (Exception e) {
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            told("图片读取失败", String.valueOf(e));
                        }
                    });
                }
            }
        }).start();
    }

    // ================= 提交 =================

    private void confirmSubmit() {
        if (!loaded || submitting) return;
        int done = answered();
        if (done == 0) {
            Ui.toast(a, "还没有作答");
            return;
        }
        if (deadlineMs > 0 && deadlineMs < System.currentTimeMillis()) {
            told("已过截止时间", "截止 " + YktTodo.when(deadlineMs) + "，交卷会被拒。");
            return;
        }
        String msg = "已答 " + done + " / " + qs.size() + " 题。\n\n"
                + "流程是：先把答案存到考试系统，再交卷。交卷后不能撤回。";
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

    /** 已答题目拼成 answer_problem 的 results 载荷；一题都没答返回 null。 */
    private String resultsPayload() {
        long ms = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        sb.append("{\"exam_id\":\"").append(esc(examId)).append("\",\"record\":[],\"results\":[");
        boolean first = true;
        for (int i = 0; i < qs.size(); i++) {
            Q q = qs.get(i);
            String r = resultOf(q);
            if (r == null) continue;
            if (!first) sb.append(',');
            first = false;
            sb.append("{\"problem_id\":").append(pidJson(q.id))
                    .append(",\"result\":").append(r)
                    .append(",\"time\":").append(ms).append('}');
        }
        return first ? null : sb.append("]}").toString();
    }

    /** 作答有变化：1.5 秒后自动保存（连续改只存最后一次）。 */
    private void markDirty() {
        if (!loaded || submitting) return;
        dirty = true;
        clock.removeCallbacks(saveRun);
        clock.postDelayed(saveRun, 1500);
    }

    private final Runnable saveRun = new Runnable() {
        @Override
        public void run() {
            autoSaveNow();
        }
    };

    /** 静默自动保存。失败不打扰做题，20 秒后悄悄重试。 */
    private void autoSaveNow() {
        if (!dirty || submitting || saving || !loaded) return;
        final String payload = resultsPayload();
        if (payload == null) {
            dirty = false;
            return;
        }
        dirty = false;
        saving = true;
        YktExamWeb.call(a, "POST", "/exam_room/answer_problem", payload, referer(),
                new YktExamWeb.Cb() {
                    @Override
                    public void ok(String text) {
                        saving = false;
                        Object j = Net.Json.parse(text);
                        if (!okExam(j)) {
                            if (Ykt.alreadySubmitted(j)) {
                                alreadyDone("这场考试之前已经交过卷");
                                return;
                            }
                            // 被拒就别再自动重试，避免死循环请求
                            dirty = false;
                            savedTip.setText("自动保存被拒，请检查后手动交卷");
                            return;
                        }
                        savedTip.setText("进度已自动保存 "
                                + new java.text.SimpleDateFormat("HH:mm",
                                        java.util.Locale.CHINA).format(new java.util.Date()));
                        if (dirty) clock.postDelayed(saveRun, 1500);
                    }

                    @Override
                    public void fail(String msg) {
                        saving = false;
                        dirty = true;
                        clock.postDelayed(saveRun, 20000);
                        savedTip.setText("自动保存失败，稍后自动重试");
                    }
                });
    }

    private void doSubmit() {
        submitting = true;
        Ui.busy(submit, true, "保存答案…");

        String payload = resultsPayload();
        if (payload == null) {
            resetBtn();
            Ui.toast(a, "没有可保存的答案");
            return;
        }
        YktExamWeb.call(a, "POST", "/exam_room/answer_problem", payload, referer(),
                new YktExamWeb.Cb() {
                    @Override
                    public void ok(String text) {
                        Object j = Net.Json.parse(text);
                        if (!okExam(j)) {
                            // 对已交卷的考试存答案会被服务端拒 —— 先判这个，
                            // 别把「已交卷」误报成「答案保存失败」（文档 §2.2）
                            if (Ykt.alreadySubmitted(j)) {
                                alreadyDone("这场考试之前已经交过卷");
                                return;
                            }
                            resetBtn();
                            told("答案保存失败", "先存答案这一步被拒，交卷停止。\n" + clip(text));
                            return;
                        }
                        handIn();
                    }

                    @Override
                    public void fail(String msg) {
                        resetBtn();
                        told("答案保存失败", msg);
                    }
                });
    }

    /** 第二步：交卷。只有存答案成功才走到这；被拒时答案已经在服务端。 */
    private void handIn() {
        submit.setText("正在交卷…");
        YktExamWeb.call(a, "POST", "/exam_room/submit_paper",
                "{\"exam_id\":\"" + esc(examId) + "\"}", referer(), new YktExamWeb.Cb() {
                    @Override
                    public void ok(String text) {
                        Object j = Net.Json.parse(text);
                        submitting = false;
                        if (j == null || !(j instanceof Map)) {
                            // 回执都解析不出来（HTML 错误页 / 网关 502 / 空 body）：
                            // 绝不能当成功 —— 用户会以为交上了
                            android.util.Log.w("YktExam", "交卷回执不可解析：" + text);
                            told("交卷没拿到回执",
                                    "考试系统的返回没法解析，无法确认是否交卷成功。\n"
                                            + "请到网页端确认一下，别重复作答。\n" + clip(text));
                            return;
                        }
                        // 重复交卷也返回 errcode:0，必须先看 errmsg（文档 §0）
                        if (Ykt.alreadySubmitted(j)) {
                            alreadyDone("之前已经交过卷");
                            return;
                        }
                        if (okExam(j)) {
                            submit.setEnabled(false);
                            submit.setText("已交卷");
                            new AlertDialog.Builder(a).setTitle("交卷成功")
                                    .setMessage("答案和交卷都已送到考试系统。")
                                    .setPositiveButton("返回",
                                            new android.content.DialogInterface.OnClickListener() {
                                                @Override
                                                public void onClick(android.content.DialogInterface d,
                                                                    int w) {
                                                    if (host != null) host.pop();
                                                }
                                            })
                                    .setCancelable(false)
                                    .show();
                        } else {
                            // 关键：不能提示「交卷失败」就完事 —— 答案已经存上了
                            told("答案已保存，但交卷被拒",
                                    "答案已经存到考试系统，请稍后在网页端点一次交卷。\n"
                                            + clip(text));
                        }
                    }

                    @Override
                    public void fail(String msg) {
                        submitting = false;
                        // 网络断在交卷这步：答案已存上，但回执没拿到，不能说成功
                        told("答案已保存，但交卷没送出去",
                                "答案已经存到考试系统，交卷请求没有收到回执。\n"
                                        + "请到网页端确认是否已交卷。\n" + msg);
                    }
                });
    }

    private void resetBtn() {
        submitting = false;
        Ui.busy(submit, false, null);
        submit.setText("保存并交卷");
    }

    /**
     * 「之前已交过卷」的收尾：提示后直接退出答题页。
     * 绝对不能重新取卷 —— 已交卷的考试 show_paper 会失败，
     * 会把「已交卷」变成「取卷失败」（文档 §2.4）。
     */
    private void alreadyDone(String msg) {
        submitting = false;
        submit.setEnabled(false);
        submit.setText("已交卷");
        new AlertDialog.Builder(a).setTitle("已交卷")
                .setMessage(msg + "，不需要再作答。")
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
     * 考试的 result 形态（和试卷不同！）：
     * 选择题是<b>数组</b> ["A","C"]；填空是 {"1":"x"}；主观是 {content,pics,…}。
     */
    private String resultOf(Q q) {
        if (q.opts.size() > 0) {
            if (q.sel.isEmpty()) return null;
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < q.sel.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(esc(q.sel.get(i))).append('"');
            }
            return sb.append(']').toString();
        }
        if (q.blanks > 0) {
            if (q.blankVals.isEmpty()) return null;
            List<String> keys = new ArrayList<String>(q.blankVals.keySet());
            java.util.Collections.sort(keys);
            StringBuilder sb = new StringBuilder("{");
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(esc(keys.get(i))).append("\":\"")
                        .append(esc(q.blankVals.get(keys.get(i)))).append('"');
            }
            return sb.append('}').toString();
        }
        if ("5".equals(q.type)) {
            if (q.text.length() == 0 && q.pics.isEmpty()) return null;
            StringBuilder sb = new StringBuilder("{\"content\":\"").append(esc(q.text))
                    .append("\",\"pics\":[");
            for (int i = 0; i < q.pics.size(); i++) {
                if (i > 0) sb.append(',');
                String u = q.pics.get(i);
                sb.append("{\"pic\":\"").append(esc(u)).append("\",\"thumb\":\"")
                        .append(esc(u)).append("\"}");
            }
            sb.append("],\"audios\":[],\"attachments\":{\"filelist\":[]}}");
            return sb.toString();
        }
        return null;
    }

    /** 考试的 problem_id 能转数字就转数字（服务端按 int 比对）。 */
    private static String pidJson(String id) {
        return id.matches("\\d+") ? id : "\"" + esc(id) + "\"";
    }

    private String referer() {
        return examHost + "/exam/" + examId + "?isFrom=2";
    }

    private static boolean okExam(Object j) {
        Map<String, Object> m = Net.Json.obj(j);
        return Net.Json.num(m, "errcode", -1) == 0 || Net.Json.bool(m, "success", false);
    }

    // ================= 拦截页 / 杂项 =================

    /**
     * 判断取卷失败是不是「考试尚未开始」。
     * cover 的 start_time 拦不住所有情况（有的考试 start_time 是 0 但实际没开考），
     * 只能从 show_paper / start_paper 的返回文案里认。
     */
    private static boolean looksNotStarted(String s) {
        if (s == null) return false;
        String t = s.toLowerCase();
        return t.contains("未开始") || t.contains("尚未开始") || t.contains("没有开始")
                || t.contains("未开考") || t.contains("还没开始") || t.contains("未到开考")
                || t.contains("not_start") || t.contains("not start")
                || t.contains("尚未生成") || t.contains("not generated");
    }

    /**
     * 「考试尚未开始」引导卡：先讲清楚状态和点按钮的后果，再给「开始考试」。
     * 点一次就进 start_paper → 取卷，全程只有这一张卡，不会重复弹。
     */
    private void notStartedCard() {
        body.removeAllViews();
        LinearLayout card = Ui.card(a);
        card.addView(Ui.tv(a, "考试尚未开始", 15f, Ui.TEXT_MAIN, true));
        StringBuilder sb = new StringBuilder();
        if (startMs > 0 && startMs > System.currentTimeMillis()) {
            sb.append("计划开考时间：").append(YktTodo.when(startMs))
                   .append("，现在还没到。\n\n");
        }
        sb.append("这场考试还没有开始（或试卷尚未生成）。\n\n")
                .append("点击下面的「开始考试」，App 会帮你开始这场考试并加载试卷，")
                .append("开始后即可正常作答。");
        TextView m = Ui.tv(a, sb.toString(), 13f, Ui.TEXT_HINT, false);
        m.setPadding(0, Ui.dp(a, 8), 0, 0);
        m.setLineSpacing(Ui.dp(a, 3), 1f);
        card.addView(m);

        TextView go = Ui.button(a, "开始考试", Ui.BRAND);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 14);
        go.setLayoutParams(lp);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startExamNow();
            }
        });
        card.addView(go);

        TextView copy = Ui.link(a, "复制原始数据");
        copy.setPadding(0, Ui.dp(a, 12), 0, 0);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyRaw();
            }
        });
        card.addView(copy);
        body.addView(card);

        meta.setText("考试尚未开始");
        submit.setEnabled(false);
        submit.setAlpha(0.5f);
        loaded = false;
        clock.removeCallbacks(tick);
    }

    /**
     * 点「开始考试」：start_paper 开卷，成功直接取卷进考试。
     * startingExam 防连点；期间把引导卡换成「正在开始」，不会出现两个按钮。
     */
    private void startExamNow() {
        if (startingExam) return;
        startingExam = true;
        setMeta("正在开始考试…");
        body.removeAllViews();
        LinearLayout card = Ui.card(a);
        card.addView(Ui.tv(a, "正在开始考试并加载试卷…", 14f, Ui.TEXT_MAIN, false));
        body.addView(card);
        YktExamWeb.call(a, "POST", "/exam_room/start_paper",
                "{\"exam_id\":\"" + esc(examId) + "\"}", referer(),
                new YktExamWeb.Cb() {
                    @Override
                    public void ok(String t2) {
                        startingExam = false;
                        Object j2 = Net.Json.parse(t2);
                        if (okExam(j2)) {
                            fetchPaper(1);
                        } else if (looksNotStarted(t2)) {
                            notStartedCard();
                        } else {
                            blocked("开卷失败", clip(t2));
                        }
                    }

                    @Override
                    public void fail(String msg) {
                        startingExam = false;
                        if (looksNotStarted(msg)) notStartedCard();
                        else blocked("开卷失败", msg);
                    }
                });
    }

    /** 四类拦截（未开考/已结束/监考/失败）统一摆法：原因 + 网页入口 + 重试。 */
    private void blocked(String title, String msg) {
        body.removeAllViews();
        LinearLayout card = Ui.card(a);
        TextView t = Ui.tv(a, title, 15f, Ui.TEXT_MAIN, true);
        card.addView(t);
        TextView m = Ui.tv(a, msg, 13f, Ui.TEXT_HINT, false);
        m.setPadding(0, Ui.dp(a, 8), 0, 0);
        m.setLineSpacing(Ui.dp(a, 3), 1f);
        card.addView(m);

        TextView webBtn = Ui.button(a, "用网页打开", Ui.BRAND);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 14);
        webBtn.setLayoutParams(lp);
        webBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                YktTodo.open(a, Ykt.BASE + "/exam/" + cid + "/" + examId);
            }
        });
        card.addView(webBtn);

        TextView retry = Ui.buttonSoft(a, "重试");
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = Ui.dp(a, 8);
        retry.setLayoutParams(lp2);
        retry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                examId = "";
                rawJsons.clear();
                load();
            }
        });
        card.addView(retry);
        body.addView(card);

        TextView copy = Ui.link(a, "复制原始数据");
        copy.setPadding(0, Ui.dp(a, 12), 0, 0);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyRaw();
            }
        });
        card.addView(copy);

        meta.setText(title);
        submit.setEnabled(false);
        submit.setAlpha(0.5f);
        loaded = false;
        clock.removeCallbacks(tick);
    }

    private void copyRaw() {
        try {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < rawJsons.size(); i++) sb.append(rawJsons.get(i)).append("\n\n");
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Activity.CLIPBOARD_SERVICE);
            String s = sb.toString();
            cm.setPrimaryClip(ClipData.newPlainText("ykt-exam",
                    s.length() > 12000 ? s.substring(0, 12000) : s));
            Ui.toast(a, "原始数据已复制");
        } catch (Exception e) {
            Ui.toast(a, "复制失败");
        }
    }

    private void told(String title, String msg) {
        new AlertDialog.Builder(a).setTitle(title).setMessage(msg)
                .setPositiveButton("知道了", null)
                .setNeutralButton("复制详情", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        copyRaw();
                    }
                })
                .show();
    }

    private static String trim(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.001) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private static String typeName(String t) {
        if ("1".equals(t)) return "单选题";
        if ("2".equals(t)) return "多选题";
        if ("4".equals(t)) return "填空题";
        if ("5".equals(t)) return "主观题";
        if ("6".equals(t)) return "判断题";
        return "题目";
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
                .replace("\r", "");
    }

    private static String clip(String s) {
        if (s == null) return "";
        return s.length() > 600 ? s.substring(0, 600) + "…" : s;
    }

    private static String idOf(Object v) {
        return Ykt.idOf(v);
    }

    private class BlankWatcher implements TextWatcher {
        private final Q q;
        private final String key;

        BlankWatcher(Q q, String key) {
            this.q = q;
            this.key = key;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int x, int y, int z) {
        }

        @Override
        public void onTextChanged(CharSequence s, int x, int y, int z) {
        }

        @Override
        public void afterTextChanged(Editable e) {
            String v = e.toString().trim();
            if (v.length() == 0) q.blankVals.remove(key);
            else q.blankVals.put(key, v);
            markDirty();
        }
    }
}
