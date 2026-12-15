package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;

/**
 * 待办与截止。
 *
 * 两条数据源，差别很大：
 * - 考试：有跨课程汇总接口 /v/rain_exam/get_upcoming_exam/，一次请求就够
 * - 试卷：没有汇总接口，只能逐门课拉章节树过滤 leaf_type=9
 *
 * 试卷的截止时间直接取章节树里的 score_deadline，实测与 quiz_info 的 deadline 一致，
 * 所以不用再多查一次 quiz_info。
 */
public class YktTodo {

    /** 章节树并发数。一次全发容易被限流，5 个是实测比较稳的值。 */
    private static final int BATCH = 5;

    /**
     * 两源合并后的全量待办（含已截止、已提交项），给 YktReminder 排闹钟用。
     * 考试和试卷各自完成时就 merge 一次，谁后完成谁触发重排。
     */
    private static final List<Ykt.Todo> ALL =
            Collections.synchronizedList(new ArrayList<Ykt.Todo>());

    /** 退出雨课堂/切账号时清空内存待办，避免旧账号数据被新账号重排成闹钟。 */
    static void reset() {
        synchronized (ALL) {
            ALL.clear();
        }
    }

    private static void mergeAndSchedule(Activity a, String kind, List<Ykt.Todo> part) {
        if (!Ykt.logged(a)) return;
        synchronized (ALL) {
            for (int i = ALL.size() - 1; i >= 0; i--) {
                if (kind.equals(ALL.get(i).kind)) ALL.remove(i);
            }
            ALL.addAll(part);
            YktReminder.schedule(a, ALL);
        }
    }

    /**
     * 用当前内存里的待办快照立即重排闹钟。
     * 给提醒设置弹窗用：保存提前量后立刻生效，不等下次进待办页。
     */
    public static void reschedule(Activity a) {
        List<Ykt.Todo> snapshot;
        synchronized (ALL) {
            snapshot = new ArrayList<Ykt.Todo>(ALL);
        }
        // 还没同步到本机时不要全量重排：schedule() 会先 cancelAll()，
        // 空快照会把之前已经排好的闹钟全清掉。
        if (snapshot.isEmpty()) return;
        YktReminder.schedule(a, snapshot);
    }

    public static View build(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        sHwStatus.clear();
        sHwChecking.clear();
        sQuizStatus.clear();
        sQuizChecking.clear();
        // 2.5.0：进待办页顺手检查一次精确闹钟授权（没授权只弹一次，拒绝了不再烦）
        YktReminder.ensureExact(a);

        // 顶部一个开关管三类：考试本来就只显示未交卷且未截止的，
        // 作业/试卷点开后再逐条核对，默认仍是全显示。
        final FilterState filter = new FilterState();
        LinearLayout filterRow = Ui.row(a);
        filterRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView remind = Ui.tv(a, "设置截止提醒", 11.5f, Ui.TEXT_SUB, true);
        remind.setGravity(android.view.Gravity.CENTER);
        remind.setPadding(Ui.dp(a, 12), Ui.dp(a, 6), Ui.dp(a, 12), Ui.dp(a, 6));
        remind.setBackground(Ui.stroke(0xFFFFFFFF, 13, 0xFFDDE3EA, 0.8f, a));
        remind.setClickable(true);
        remind.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                YktReminder.showSetup(a);
            }
        });
        filterRow.addView(remind);
        View gap = new View(a);
        filterRow.addView(gap, new LinearLayout.LayoutParams(0, 1, 1f));
        filter.button = Ui.tv(a, "只看未完成", 11.5f, Ui.BRAND, true);
        filter.button.setGravity(android.view.Gravity.CENTER);
        filter.button.setPadding(Ui.dp(a, 12), Ui.dp(a, 6), Ui.dp(a, 12), Ui.dp(a, 6));
        filter.button.setBackground(Ui.shape(0xFFEAF2FB, 13, a));
        filter.button.setClickable(true);
        filter.button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                filter.onlyUnfinished = !filter.onlyUnfinished;
                styleTodoFilter(a, filter);
                if (filter.exams != null) {
                    filter.exams.onlyUnsubmitted = filter.onlyUnfinished;
                    renderExams(a, host, filter.exams);
                }
                if (filter.hw != null) {
                    filter.hw.onlyUnsubmitted = filter.onlyUnfinished;
                    renderHomework(a, host, filter.hw,
                            new ArrayList<Ykt.Todo>(filter.hw.all));
                }
                if (filter.quiz != null) {
                    filter.quiz.onlyUnsubmitted = filter.onlyUnfinished;
                    renderQuiz(a, host, filter.quiz,
                            new ArrayList<Ykt.Todo>(filter.quiz.all));
                }
            }
        });
        filterRow.addView(filter.button);
        inner.addView(filterRow);

        inner.addView(Ui.space(a, 8));

        LinearLayout examCard = Ui.card(a);
        examCard.addView(Ui.sectionTitle(a, "考试"));
        LinearLayout examBox = Ui.column(a);
        examCard.addView(examBox);
        TextView examTip = Ui.tv(a, "加载中…", 12f, Ui.TEXT_HINT, false);
        examTip.setPadding(0, Ui.dp(a, 8), 0, 0);
        examCard.addView(examTip);
        inner.addView(examCard);

        inner.addView(Ui.space(a, 12));

        LinearLayout hwCard = Ui.card(a);
        final HwState hw = new HwState();
        hw.act = a;
        hw.host = host;
        hwCard.addView(Ui.sectionTitle(a, "作业"));
        LinearLayout hwBox = Ui.column(a);
        hw.box = hwBox;
        hwCard.addView(hwBox);
        TextView hwTip = Ui.tv(a, "准备同步…", 12f, Ui.TEXT_HINT, false);
        hwTip.setPadding(0, Ui.dp(a, 8), 0, 0);
        hw.tip = hwTip;
        hwCard.addView(hwTip);
        inner.addView(hwCard);

        inner.addView(Ui.space(a, 12));

        LinearLayout quizCard = Ui.card(a);
        final QuizState quiz = new QuizState();
        quiz.act = a;
        quiz.host = host;
        quizCard.addView(Ui.sectionTitle(a, "试卷"));
        LinearLayout quizBox = Ui.column(a);
        quiz.box = quizBox;
        quizCard.addView(quizBox);
        TextView quizTip = Ui.tv(a, "准备同步…", 12f, Ui.TEXT_HINT, false);
        quizTip.setPadding(0, Ui.dp(a, 8), 0, 0);
        quiz.tip = quizTip;
        quizCard.addView(quizTip);
        inner.addView(quizCard);

        filter.hw = hw;
        filter.quiz = quiz;

        final ExamState exams = new ExamState();
        filter.exams = exams;
        loadExams(a, host, exams, examBox, examTip);
        loadTree(a, host, exams, hw, quiz, hwBox, hwTip, quizBox, quizTip);

        return Ui.scrollTight(a, inner);
    }

    // ================= 考试 =================

    /**
     * 考试数据有两个来源，必须合并：
     * - upcoming 汇总接口：一次请求跨课程全出，id 直接是 exam_id；
     *   但它只收「未开始」的考试——做了一半、进行中的考试不返回（2026-12-01 实测漏了
     *   概率论的「2026作业10」，它完成一半，upcoming 没给，官方未完成列表里有）。
     * - 章节树 leaf_type=5：全量，但 id 是 leaf id（进作答页再换票）。
     * 两边按 课程名+标题 去重，upcoming 优先（少一跳）。
     */
    private static class ExamState {
        final List<Ykt.Todo> upcoming = new ArrayList<Ykt.Todo>();
        final List<Ykt.Todo> tree = new ArrayList<Ykt.Todo>();
        LinearLayout box;
        TextView tip;
        Activity act;
        MainActivity host;
        /** 两段式渲染：先查完所有 cover 状态再一次性出列表，避免卡片闪现又消失。 */
        int checksLeft = 0;
        boolean rendered = false;
        boolean onlyUnsubmitted = false;
        boolean timeoutStarted = false;
        List<Ykt.Todo> lastList = new ArrayList<Ykt.Todo>();
    }

    /** 作业列表的状态：默认全显示；打开「只看未完成」后现查提交状态，只留没交且没截止的。 */
    private static class HwState {
        final List<Ykt.Todo> all = new ArrayList<Ykt.Todo>();
        LinearLayout box;
        TextView tip;
        Activity act;
        MainActivity host;
        boolean onlyUnsubmitted = false;
        int pending = 0;
        boolean timeoutStarted = false;
    }

    /** 试卷列表和作业同构：默认全显示，打开筛选后查 quiz_info 判断交没交。 */
    private static class QuizState {
        final List<Ykt.Todo> all = new ArrayList<Ykt.Todo>();
        LinearLayout box;
        TextView tip;
        Activity act;
        MainActivity host;
        boolean onlyUnsubmitted = false;
        int pending = 0;
        boolean timeoutStarted = false;
    }

    /** 顶部「只看未完成」总开关，管作业和试卷；考试本身已只留未交卷未截止的。 */
    private static class FilterState {
        TextView button;
        ExamState exams;
        HwState hw;
        QuizState quiz;
        boolean onlyUnfinished = false;
    }

    private static final int HW_UNKNOWN = 0;
    private static final int HW_PENDING = 1;
    private static final int HW_SUBMITTED = 2;
    private static final int HW_MAYBE = 3;

    /** 按 cid + leaf id 缓存，只在这一次待办页里有效；重开页面会重新查。 */
    private static final Map<String, Integer> sHwStatus =
            new java.util.HashMap<String, Integer>();
    private static final java.util.HashSet<String> sHwChecking =
            new java.util.HashSet<String>();
    private static final Map<String, Integer> sQuizStatus =
            new java.util.HashMap<String, Integer>();
    private static final java.util.HashSet<String> sQuizChecking =
            new java.util.HashSet<String>();

    private static String hwKey(Ykt.Todo t) {
        return t.cid + "|" + t.id;
    }

    private static String quizKey(Ykt.Todo t) {
        return "q|" + t.cid + "|" + t.id;
    }

    private static String dedupeKey(Ykt.Todo t) {
        // 不能拿课程名拼键：upcoming 的 classroom_name 带「2026秋-202601」前缀，
        // 章节树的 c.name 是短名，同一场考试两边名字对不上。cid 是同一个 classroom_id。
        return t.title + "|" + t.cid;
    }

    /**
     * 合并两路考试。默认把全部考试都摆出来（含已截止、已交卷，排在最后）；
     * 打开顶部「只看未完成」后才做 cover 核查，隐藏已截止和已交卷的。
     */
    private static void renderExams(Activity a, MainActivity host, ExamState exams) {
        if (exams.box == null || !exams.box.isAttachedToWindow()) return;
        LinkedHashMap<String, Ykt.Todo> merged = new LinkedHashMap<String, Ykt.Todo>();
        for (int i = 0; i < exams.upcoming.size(); i++) {
            Ykt.Todo t = exams.upcoming.get(i);
            merged.put(dedupeKey(t), t);
        }
        for (int i = 0; i < exams.tree.size(); i++) {
            Ykt.Todo t = exams.tree.get(i);
            if (!merged.containsKey(dedupeKey(t))) merged.put(dedupeKey(t), t);
        }
        exams.lastList = new ArrayList<Ykt.Todo>(merged.values());

        if (!exams.onlyUnsubmitted) {
            exams.checksLeft = 0;
            exams.timeoutStarted = false;
            renderExamAll(a, host, exams);
            return;
        }

        long now = System.currentTimeMillis();
        int expired = 0, submitted = 0;
        List<Ykt.Todo> shown = new ArrayList<Ykt.Todo>();
        for (int i = 0; i < exams.lastList.size(); i++) {
            Ykt.Todo t = exams.lastList.get(i);
            if (t.endMs > 0 && t.endMs < now) {
                expired++;
                continue;
            }
            if (t.submitted) {
                submitted++;
                continue;
            }
            shown.add(t);
        }

        exams.checksLeft = 0;
        for (int i = 0; i < shown.size(); i++) {
            if (startCoverCheck(a, exams, shown.get(i))) exams.checksLeft++;
        }

        if (exams.checksLeft > 0) {
            renderExamFiltered(a, host, exams, shown, expired, submitted, true);
            if (!exams.timeoutStarted) {
                exams.timeoutStarted = true;
                new android.os.Handler().postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!exams.box.isAttachedToWindow()) return;
                        exams.timeoutStarted = false;
                        renderExams(exams.act, exams.host, exams);
                    }
                }, 12000);
            }
            return;
        }
        renderExamFiltered(a, host, exams, shown, expired, submitted, false);
    }

    /** 默认「显示全部」：不查状态，所有考试都摆（已截止的排最后）。 */
    private static void renderExamAll(Activity a, MainActivity host, ExamState exams) {
        if (exams.box == null || !exams.box.isAttachedToWindow()) return;
        exams.rendered = true;
        exams.box.removeAllViews();
        List<Ykt.Todo> list = new ArrayList<Ykt.Todo>(exams.lastList);
        if (list.isEmpty()) {
            exams.tip.setText("没有找到考试。");
            return;
        }
        sort(list);
        int expired = 0;
        long now = System.currentTimeMillis();
        for (int i = 0; i < list.size(); i++) {
            long e = list.get(i).endMs;
            if (e > 0 && e < now) expired++;
        }
        exams.tip.setText("共 " + list.size() + " 项"
                + (expired > 0 ? "（" + expired + " 项已截止，排在最后）" : "")
                + "，点开可在 App 内作答");
        mergeAndSchedule(a, "exam", list);
        for (int i = 0; i < list.size(); i++) {
            exams.box.addView(item(a, host, list.get(i)));
        }
    }

    /** 筛选模式：只留未截止且 cover 没说已交卷的；查不到的保留。 */
    private static void renderExamFiltered(Activity a, MainActivity host, ExamState exams,
                                           List<Ykt.Todo> list, int expired, int submitted,
                                           boolean checking) {
        if (exams.box == null || !exams.box.isAttachedToWindow()) return;
        exams.rendered = !checking;
        exams.box.removeAllViews();
        sort(list);
        for (int i = 0; i < list.size(); i++) {
            exams.box.addView(item(a, host, list.get(i)));
        }
        if (checking) {
            exams.tip.setText("只看未完成：正在核对 " + exams.checksLeft + " 场考试状态…"
                    + (expired > 0 ? "（已隐藏 " + expired + " 项截止）" : ""));
            return;
        }
        int unknown = 0;
        for (int i = 0; i < list.size(); i++) {
            if (!sCoverDone.contains(dedupeKey(list.get(i)))) unknown++;
        }
        if (list.isEmpty()) {
            exams.tip.setText("没有未交卷且未截止的考试。"
                    + (expired > 0 ? " 已隐藏 " + expired + " 项已截止。" : "")
                    + (submitted > 0 ? " " + submitted + " 项已交卷。" : ""));
        } else {
            StringBuilder sb = new StringBuilder("只看未完成：" + list.size() + " 项");
            if (submitted > 0) sb.append(" · 已隐藏 ").append(submitted).append(" 项已交卷");
            if (expired > 0) sb.append(" · 已隐藏 ").append(expired).append(" 项已截止");
            if (unknown > 0) sb.append(" · ").append(unknown).append(" 项状态没查到，先保留");
            exams.tip.setText(sb.toString());
        }
        mergeAndSchedule(a, "exam", list);
    }

    private static void loadExams(final Activity a, final MainActivity host,
                                  final ExamState exams,
                                  LinearLayout box, TextView tip) {
        exams.box = box;
        exams.tip = tip;
        exams.act = a;
        exams.host = host;
        sCoverDone.clear();
        Ykt.upcoming(a, new Ykt.Cb() {
            @Override
            public void ok(Object json) {
                if (!box.isAttachedToWindow()) return;
                tip.setOnClickListener(null);
                exams.upcoming.clear();
                exams.upcoming.addAll(Ykt.parseUpcoming(json));
                renderExams(a, host, exams);
            }

            @Override
            public void fail(String msg) {
                // upcoming 挂了先报错；章节树扫完会兜底渲染合并结果。
                // 提示可点：就地重来，不用退出页面再进。
                tip.setText("考试列表加载失败：" + msg + "（点这里重试）");
                tip.setOnClickListener(new android.view.View.OnClickListener() {
                    @Override
                    public void onClick(android.view.View v) {
                        tip.setText("正在加载考试列表…");
                        tip.setOnClickListener(null);
                        loadExams(a, host, exams, box, tip);
                    }
                });
                exams.upcoming.clear();
            }
        });
    }

    // ================= 考试提交状态过滤 =================
    // is_assessed 是「已批改」不是「已提交」，滤不掉答完的考试。
    // 真字段是 cover.data.result.status（2026-12-02 诊断文档实锤）：
    //   1 = 未交卷（含做一半没交的，如作业10）；4 = 已交卷已出分（如专题一~四）。
    //   阈值取 >=3：4 已证实；2/3 未见（可能「进行中/已交未出分」），保守只滤 3+。
    //   cover 一场一查，查到已交的就把该项从列表摘掉并重渲染。

    private static final java.util.HashSet<String> sCoverDone = new java.util.HashSet<String>();

    /**
     * 起一场考试的 cover 核查。返回 true = 有异步请求在途（调用方计入 checksLeft）；
     * false = 之前查过（结果已在 submitted 标记里），本轮直接算完成。
     */
    private static boolean startCoverCheck(final Activity a, final ExamState st, final Ykt.Todo t) {
        if (!sCoverDone.add(dedupeKey(t))) return false;
        if (st.upcoming.contains(t)) {
            // 待办汇总的 id 就是 exam_id，直接查 cover
            checkCover(a, st, t, t.id);
            return true;
        }
        Ykt.leafInfo(a, t.cid, t.id, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                String biz = Ykt.leafBizId(j);
                checkCover(a, st, t, biz.length() > 0 ? biz : t.id);
            }

            @Override
            public void fail(String msg) {
                // 换不出 exam_id 就保持显示，进页后还有 cover 拦截兜底
                checkCover(a, st, t, t.id);
            }
        });
        return true;
    }

    /** 一场考试核查结束：重算列表，已交卷的马上摘掉。 */
    private static void examCheckDone(Activity a, ExamState st) {
        if (st.box == null || !st.box.isAttachedToWindow()) return;
        renderExams(a, st.host, st);
    }

    private static void checkCover(final Activity a, final ExamState st,
                                   final Ykt.Todo t, final String examId) {
        Ykt.examCover(a, t.cid, examId, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                Map<String, Object> d = Net.Json.obj(Net.Json.obj(j).get("data"));
                Map<String, Object> r = Net.Json.obj(d.get("result"));
                double s = Net.Json.num(r, "status", 1);
                android.util.Log.i("YktTodo", "考试[" + t.title + "] result.status=" + s);
                if (s >= 3) t.submitted = true;
                examCheckDone(a, st);
            }

            @Override
            public void fail(String msg) {
                // cover 查不到不滤，宁多勿漏；进页后 examCover 拦截兜底
                examCheckDone(a, st);
            }
        });
    }

    // ================= 作业与试卷（同一棵章节树，一次扫描两个都出） =================

    private static void loadTree(final Activity a, final MainActivity host,
                                 final ExamState exams, final HwState hw, final QuizState quiz,
                                 final LinearLayout hwBox, final TextView hwTip,
                                 final LinearLayout quizBox, final TextView quizTip) {
        Ykt.courses(a, new Ykt.Cb() {
            @Override
            public void ok(Object json) {
                hwTip.setOnClickListener(null);
                quizTip.setOnClickListener(null);
                List<Ykt.Course> cs = Ykt.parseCourses(json);
                if (cs.isEmpty()) {
                    hwTip.setText("没有课程。");
                    quizTip.setText("没有课程。");
                    return;
                }
                List<Ykt.Todo> outHw = new ArrayList<Ykt.Todo>();
                List<Ykt.Todo> outQuiz = new ArrayList<Ykt.Todo>();
                scanBatch(a, host, cs, 0, exams, hw, quiz, outHw, outQuiz,
                        hwBox, hwTip, quizBox, quizTip);
            }

            @Override
            public void fail(final String msg) {
                // 两条提示都可点重试：课程树拉不到是最常见的失败，别让人退出去再进
                android.view.View.OnClickListener again = new android.view.View.OnClickListener() {
                    @Override
                    public void onClick(android.view.View v) {
                        hwTip.setText("正在加载课程…");
                        quizTip.setText("正在加载课程…");
                        hwTip.setOnClickListener(null);
                        quizTip.setOnClickListener(null);
                        loadTree(a, host, exams, hw, quiz, hwBox, hwTip, quizBox, quizTip);
                    }
                };
                hwTip.setText("课程列表加载失败：" + msg + "（点这里重试）");
                quizTip.setText("课程列表加载失败：" + msg + "（点这里重试）");
                hwTip.setOnClickListener(again);
                quizTip.setOnClickListener(again);
            }
        });
    }

    private static void scanBatch(final Activity a, final MainActivity host,
                                  final List<Ykt.Course> cs, final int from,
                                  final ExamState exams, final HwState hw, final QuizState quiz,
                                  final List<Ykt.Todo> outHw, final List<Ykt.Todo> outQuiz,
                                  final LinearLayout hwBox, final TextView hwTip,
                                  final LinearLayout quizBox, final TextView quizTip) {
        if (from >= cs.size()) {
            renderHomework(a, host, hw, outHw);
            renderQuiz(a, host, quiz, outQuiz);
            // 闹钟照着两份快照重排：作业 kind=hw、试卷 kind=quiz，互不干扰
            mergeAndSchedule(a, "hw", new ArrayList<Ykt.Todo>(hw.all));
            mergeAndSchedule(a, "quiz", new ArrayList<Ykt.Todo>(quiz.all));
            // 树扫完是考试合并渲染的最后一站：upcoming 先到时这里把树里的补进去
            renderExams(a, host, exams);
            return;
        }
        final int to = Math.min(from + BATCH, cs.size());
        hwTip.setOnClickListener(null);
        quizTip.setOnClickListener(null);
        hwTip.setText("正在同步 " + to + " / " + cs.size() + "…");
        quizTip.setText("正在同步 " + to + " / " + cs.size() + "…");
        final int[] left = new int[]{to - from};
        for (int i = from; i < to; i++) {
            final Ykt.Course c = cs.get(i);
            Ykt.chapter(a, c, new Ykt.Cb() {
                @Override
                public void ok(Object json) {
                    List<Ykt.Leaf> ls = Ykt.parseLeaves(json);
                    for (int k = 0; k < ls.size(); k++) {
                        Ykt.Leaf lf = ls.get(k);
                        Ykt.Todo t = new Ykt.Todo();
                        t.title = lf.name;
                        t.courseName = c.name;
                        t.cid = c.classId;
                        t.id = lf.id;
                        t.assessed = lf.assessed;
                        t.endMs = lf.deadlineMs;
                        if (lf.leafType == 9 || lf.leafType == 15) {
                            t.kind = "quiz";
                            outQuiz.add(t);
                        } else if (lf.leafType == 6) {
                            t.kind = "hw";
                            outHw.add(t);
                        } else if (lf.leafType == 5) {
                            // 树里的考试全收：默认「显示全部」要能看见已截止/已交卷的，
                            // 打开筛选后再用 cover 状态把它们隐藏。
                            t.kind = "exam";
                            exams.tree.add(t);
                        }
                    }
                    tick(a, host, cs, to, exams, hw, quiz, left, outHw, outQuiz, hwBox, hwTip, quizBox, quizTip);
                }

                @Override
                public void fail(String msg) {
                    tick(a, host, cs, to, exams, hw, quiz, left, outHw, outQuiz, hwBox, hwTip, quizBox, quizTip);
                }
            });
        }
    }

    /** 默认展示全部：不再按天数丢弃历史项，交给顶部筛选按需隐藏。 */
    private static List<Ykt.Todo> keepCurrent(List<Ykt.Todo> list) {
        return new ArrayList<Ykt.Todo>(list);
    }

    /** 切换顶部「只看未完成」的胶囊样式。 */
    private static void styleTodoFilter(Activity a, FilterState f) {
        if (f.button == null) return;
        boolean on = f.onlyUnfinished;
        f.button.setText(on ? "显示全部" : "只看未完成");
        f.button.setTextColor(on ? 0xFFFFFFFF : Ui.BRAND);
        f.button.setBackground(on
                ? Ui.shape(Ui.BRAND, 13, a)
                : Ui.stroke(0xFFFFFFFF, 13, 0xFFDDE3EA, 0.8f, a));
    }

    /**
     * 作业列表。默认和原来一样全显示；打开顶部「只看未完成」后：
     * 先把已截止的拿掉，再逐条查提交状态，只留没交的。
     *
     * <p>提交状态不靠猜：
     * 1. 章节树 is_assessed=true 的未截止作业直接算已交（已批改一定交过）；
     * 2. 其余未截止的走 leaf_info → get_exercise_list，data 里明确写
     *    submitted / submit_time 的算已交；
     * 3. 没有明确字段时，所有题都有 user.answer 才算整份交完；
     * 4. 查不到就保留（宁可多显示一条，也不把没交的藏了）。</p>
     */
    private static void renderHomework(Activity a, MainActivity host,
                                       HwState st, List<Ykt.Todo> raw) {
        if (st.box == null || !st.box.isAttachedToWindow()) return;
        List<Ykt.Todo> keep = keepCurrent(raw);
        st.all.clear();
        st.all.addAll(keep);
        st.box.removeAllViews();

        if (keep.isEmpty()) {
            st.tip.setOnClickListener(null);
            st.tip.setText("没有找到作业。");
            return;
        }

        if (!st.onlyUnsubmitted) {
            sort(keep);
            int over = 0;
            long now = System.currentTimeMillis();
            for (int i = 0; i < keep.size(); i++) {
                long e = keep.get(i).endMs;
                if (e > 0 && e < now) over++;
            }
            st.tip.setOnClickListener(null);
            st.tip.setText("共 " + keep.size() + " 项"
                    + (over > 0 ? "（" + over + " 项已截止，排在最后）" : "")
                    + "，点开可作答");
            for (int i = 0; i < keep.size(); i++) {
                st.box.addView(item(a, host, keep.get(i)));
            }
            return;
        }

        long now = System.currentTimeMillis();
        int expired = 0, submitted = 0, unknown = 0;
        List<Ykt.Todo> shown = new ArrayList<Ykt.Todo>();
        for (int i = 0; i < keep.size(); i++) {
            Ykt.Todo t = keep.get(i);
            if (t.endMs > 0 && t.endMs < now) {
                expired++;
                continue;
            }
            String key = hwKey(t);
            Integer s = sHwStatus.get(key);
            if (s != null && s == HW_SUBMITTED) {
                submitted++;
                continue;
            }
            shown.add(t);
        }

        // 只查未截止、还未知的；已截止的不浪费请求
        for (int i = 0; i < shown.size(); i++) {
            Ykt.Todo t = shown.get(i);
            if (!sHwStatus.containsKey(hwKey(t))) startHwCheck(a, st, t);
        }

        sort(shown);
        for (int i = 0; i < shown.size(); i++) {
            st.box.addView(item(a, host, shown.get(i)));
        }

        if (st.pending > 0) {
            st.tip.setOnClickListener(null);
            st.tip.setText("只看未完成：正在核对 " + st.pending + " 项提交状态…"
                    + (expired > 0 ? "（已隐藏 " + expired + " 项截止）" : ""));
            if (!st.timeoutStarted) {
                st.timeoutStarted = true;
                new android.os.Handler().postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (st.pending <= 0 || !st.onlyUnsubmitted) return;
                        // 卡住的请求不能把列表永远定在「核对中」：按未交保留，交给人判断
                        java.util.Iterator<String> it = sHwChecking.iterator();
                        while (it.hasNext()) {
                            sHwStatus.put(it.next(), HW_MAYBE);
                            it.remove();
                        }
                        st.pending = 0;
                        st.timeoutStarted = false;
                        renderHomework(st.act, st.host, st,
                                new ArrayList<Ykt.Todo>(st.all));
                    }
                }, 15000);
            }
            return;
        }

        for (int i = 0; i < shown.size(); i++) {
            Integer s = sHwStatus.get(hwKey(shown.get(i)));
            if (s == null || s == HW_MAYBE) unknown++;
        }
        st.tip.setOnClickListener(null);
        if (shown.isEmpty()) {
            st.tip.setText("没有未提交且未截止的作业。"
                    + (expired > 0 ? " 已隐藏 " + expired + " 项已截止。" : "")
                    + (submitted > 0 ? " " + submitted + " 项已提交。" : ""));
        } else {
            StringBuilder sb = new StringBuilder("只看未完成：" + shown.size() + " 项");
            if (submitted > 0) sb.append(" · 已隐藏 ").append(submitted).append(" 项已提交");
            if (expired > 0) sb.append(" · 已隐藏 ").append(expired).append(" 项已截止");
            if (unknown > 0) sb.append(" · ").append(unknown).append(" 项状态没查到，先保留");
            st.tip.setText(sb.toString());
        }
    }

    /** 查一份作业的提交状态；结果写进 sHwStatus，最后统一重渲染。 */
    private static void startHwCheck(final Activity a, final HwState st, final Ykt.Todo t) {
        final String key = hwKey(t);
        if (sHwStatus.containsKey(key) || !sHwChecking.add(key)) return;
        st.pending++;
        Ykt.leafInfo(a, t.cid, t.id, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                String biz = Ykt.leafBizId(j);
                if (biz.length() == 0) {
                    finishHwCheck(a, st, key, HW_MAYBE);
                    return;
                }
                String sku = Net.Json.str(Net.Json.obj(Net.Json.obj(j).get("data")), "sku_id", "");
                if (sku.length() == 0) sku = t.cid;
                final String skuId = sku;
                Ykt.exerciseList(a, biz, skuId, new Ykt.Cb() {
                    @Override
                    public void ok(Object json) {
                        finishHwCheck(a, st, key, hwSubmitted(json) ? HW_SUBMITTED : HW_PENDING);
                    }

                    @Override
                    public void fail(String msg) {
                        finishHwCheck(a, st, key, HW_MAYBE);
                    }
                });
            }

            @Override
            public void fail(String msg) {
                finishHwCheck(a, st, key, HW_MAYBE);
            }
        });
    }

    private static void finishHwCheck(Activity a, HwState st, String key, int status) {
        sHwChecking.remove(key);
        sHwStatus.put(key, status);
        if (st.pending > 0) st.pending--;
        if (st.pending == 0) {
            st.timeoutStarted = false;
            if (st.onlyUnsubmitted) {
                renderHomework(st.act == null ? a : st.act, st.host, st,
                        new ArrayList<Ykt.Todo>(st.all));
            }
        }
    }

    /** 试卷列表：逻辑和作业一致，只是提交状态走 leaf_info → quiz_info。 */
    private static void renderQuiz(Activity a, MainActivity host,
                                   QuizState st, List<Ykt.Todo> raw) {
        if (st.box == null || !st.box.isAttachedToWindow()) return;
        List<Ykt.Todo> keep = keepCurrent(raw);
        st.all.clear();
        st.all.addAll(keep);
        st.box.removeAllViews();

        if (keep.isEmpty()) {
            st.tip.setOnClickListener(null);
            st.tip.setText("没有找到带截止时间的试卷。");
            return;
        }

        if (!st.onlyUnsubmitted) {
            sort(keep);
            long now = System.currentTimeMillis();
            int over = 0;
            for (int i = 0; i < keep.size(); i++) {
                long e = keep.get(i).endMs;
                if (e > 0 && e < now) over++;
            }
            st.tip.setOnClickListener(null);
            st.tip.setText("共 " + keep.size() + " 项"
                    + (over > 0 ? "（" + over + " 项已截止，排在最后）" : "")
                    + "，点开可作答");
            for (int i = 0; i < keep.size(); i++) {
                st.box.addView(item(a, host, keep.get(i)));
            }
            return;
        }

        long now = System.currentTimeMillis();
        int expired = 0, submitted = 0, unknown = 0;
        List<Ykt.Todo> shown = new ArrayList<Ykt.Todo>();
        for (int i = 0; i < keep.size(); i++) {
            Ykt.Todo t = keep.get(i);
            if (t.endMs > 0 && t.endMs < now) {
                expired++;
                continue;
            }
            String key = quizKey(t);
            Integer s = sQuizStatus.get(key);
            if (s != null && s == HW_SUBMITTED) {
                submitted++;
                continue;
            }
            shown.add(t);
        }

        for (int i = 0; i < shown.size(); i++) {
            Ykt.Todo t = shown.get(i);
            if (!sQuizStatus.containsKey(quizKey(t))) startQuizCheck(a, st, t);
        }

        sort(shown);
        for (int i = 0; i < shown.size(); i++) {
            st.box.addView(item(a, host, shown.get(i)));
        }

        if (st.pending > 0) {
            st.tip.setOnClickListener(null);
            st.tip.setText("只看未完成：正在核对 " + st.pending + " 份试卷状态…"
                    + (expired > 0 ? "（已隐藏 " + expired + " 项截止）" : ""));
            if (!st.timeoutStarted) {
                st.timeoutStarted = true;
                new android.os.Handler().postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (st.pending <= 0 || !st.onlyUnsubmitted) return;
                        java.util.Iterator<String> it = sQuizChecking.iterator();
                        while (it.hasNext()) {
                            sQuizStatus.put(it.next(), HW_MAYBE);
                            it.remove();
                        }
                        st.pending = 0;
                        st.timeoutStarted = false;
                        renderQuiz(st.act, st.host, st,
                                new ArrayList<Ykt.Todo>(st.all));
                    }
                }, 15000);
            }
            return;
        }

        for (int i = 0; i < shown.size(); i++) {
            Integer s = sQuizStatus.get(quizKey(shown.get(i)));
            if (s == null || s == HW_MAYBE) unknown++;
        }
        st.tip.setOnClickListener(null);
        if (shown.isEmpty()) {
            st.tip.setText("没有未提交且未截止的试卷。"
                    + (expired > 0 ? " 已隐藏 " + expired + " 项已截止。" : "")
                    + (submitted > 0 ? " " + submitted + " 项已提交。" : ""));
        } else {
            StringBuilder sb = new StringBuilder("只看未完成：" + shown.size() + " 项");
            if (submitted > 0) sb.append(" · 已隐藏 ").append(submitted).append(" 项已交卷");
            if (expired > 0) sb.append(" · 已隐藏 ").append(expired).append(" 项已截止");
            if (unknown > 0) sb.append(" · ").append(unknown).append(" 项状态没查到，先保留");
            st.tip.setText(sb.toString());
        }
    }

    /** 查一份试卷交没交：leaf_info 换 quiz_id，再看 quiz_info 的返回。 */
    private static void startQuizCheck(final Activity a, final QuizState st, final Ykt.Todo t) {
        final String key = quizKey(t);
        if (sQuizStatus.containsKey(key) || !sQuizChecking.add(key)) return;
        st.pending++;
        Ykt.leafInfo(a, t.cid, t.id, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                String quizId = Ykt.leafBizId(j);
                if (quizId.length() == 0) {
                    finishQuizCheck(a, st, key, HW_MAYBE);
                    return;
                }
                Ykt.quizInfo(a, t.cid, quizId, new Ykt.Cb() {
                    @Override
                    public void ok(Object json) {
                        finishQuizCheck(a, st, key,
                                quizSubmitted(json) ? HW_SUBMITTED : HW_PENDING);
                    }

                    @Override
                    public void fail(String msg) {
                        // 已交卷的试卷 quiz_info 会拒绝，文案是最可靠的信号
                        finishQuizCheck(a, st, key,
                                Ykt.alreadySubmitted(msg) ? HW_SUBMITTED : HW_MAYBE);
                    }
                });
            }

            @Override
            public void fail(String msg) {
                finishQuizCheck(a, st, key, HW_MAYBE);
            }
        });
    }

    private static void finishQuizCheck(Activity a, QuizState st, String key, int status) {
        sQuizChecking.remove(key);
        sQuizStatus.put(key, status);
        if (st.pending > 0) st.pending--;
        if (st.pending == 0) {
            st.timeoutStarted = false;
            if (st.onlyUnsubmitted) {
                renderQuiz(st.act == null ? a : st.act, st.host, st,
                        new ArrayList<Ykt.Todo>(st.all));
            }
        }
    }

    /** 整份试卷交没交：显式字段优先，接口拒绝且文案说已交卷也算。 */
    private static boolean quizSubmitted(Object json) {
        Map<String, Object> data = Net.Json.obj(Net.Json.obj(json).get("data"));
        if (!data.isEmpty()) {
            if (isTrue(data.get("is_submitted")) || isTrue(data.get("submitted"))
                    || isTrue(data.get("is_submit")) || isTrue(data.get("is_finish"))) {
                return true;
            }
            if (hasTime(data.get("submit_time"))) return true;
        }
        return Ykt.alreadySubmitted(json);
    }

    /** 整份作业交没交：先看显式字段，再看是不是所有题都有作答记录。 */
    private static boolean hwSubmitted(Object json) {
        if (Ykt.alreadySubmitted(json)) return true;
        Map<String, Object> data = Net.Json.obj(Net.Json.obj(json).get("data"));
        if (data.isEmpty()) return false;
        if (isTrue(data.get("is_submitted")) || isTrue(data.get("submitted"))
                || isTrue(data.get("is_submit"))) {
            return true;
        }
        if (hasTime(data.get("submit_time"))) return true;

        List<Object> probs = Net.Json.arr(data, "problems");
        if (probs.isEmpty()) return false;
        int answered = 0;
        for (int i = 0; i < probs.size(); i++) {
            if (hasAnswer(Net.Json.obj(Net.Json.obj(probs.get(i)).get("user")))) answered++;
        }
        return answered >= probs.size();
    }

    private static boolean isTrue(Object v) {
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).doubleValue() > 0;
        if (v instanceof String) {
            String s = ((String) v).trim().toLowerCase(Locale.US);
            return "true".equals(s) || "yes".equals(s) || "1".equals(s)
                    || "已提交".equals(s) || "已交卷".equals(s);
        }
        return false;
    }

    /** 时间字段常见 0 / "0" / null 占位，这些都不算提交时间。 */
    private static boolean hasTime(Object v) {
        if (v == null) return false;
        String s = String.valueOf(v).trim();
        return s.length() > 0 && !"0".equals(s) && !"null".equals(s)
                && !"false".equals(s.toLowerCase(Locale.US));
    }

    private static boolean hasAnswer(Map<String, Object> user) {
        if (user.isEmpty()) return false;
        if (hasTime(user.get("submit_time"))) return true;
        Map<String, Object> my = Net.Json.obj(user.get("my_answers"));
        for (Map.Entry<String, Object> e : my.entrySet()) {
            if (String.valueOf(e.getValue()).trim().length() > 0) return true;
        }
        Object ans = user.get("answer");
        if (ans instanceof List) return !Net.Json.arr(ans).isEmpty();
        if (ans instanceof Map) {
            Map<String, Object> am = Net.Json.obj(ans);
            if (Net.Json.str(am, "content", "").trim().length() > 0) return true;
            return !Net.Json.arr(am, "pics").isEmpty();
        }
        return ans != null && String.valueOf(ans).trim().length() > 0;
    }

    /** 列表渲染：排序、过期垫底、统计提示、逐条挂点击。emptyHint 是空列表文案。 */
    private static void renderList(Activity a, MainActivity host, List<Ykt.Todo> out,
                                   LinearLayout box, TextView tip, String emptyHint) {
        box.removeAllViews();
        // 过滤过期太久的
        List<Ykt.Todo> keep = keepCurrent(out);
        out.clear();
        out.addAll(keep);
        if (out.isEmpty()) {
            tip.setText(emptyHint);
            return;
        }
        sort(out);
        int over = 0;
        long now = System.currentTimeMillis();
        for (int i = 0; i < out.size(); i++) {
            long e = out.get(i).endMs;
            if (e > 0 && e < now) over++;
        }
        tip.setText("共 " + out.size() + " 项"
                + (over > 0 ? "（" + over + " 项已截止，排在最后）" : "")
                + "，点开可作答");
        for (int i = 0; i < out.size(); i++) {
            box.addView(item(a, host, out.get(i)));
        }
    }

    private static void tick(final Activity a, final MainActivity host,
                             final List<Ykt.Course> cs, final int to,
                             final ExamState exams, final HwState hw, final QuizState quiz,
                             final int[] left,
                             final List<Ykt.Todo> outHw, final List<Ykt.Todo> outQuiz,
                             final LinearLayout hwBox, final TextView hwTip,
                             final LinearLayout quizBox, final TextView quizTip) {
        left[0]--;
        if (left[0] <= 0) {
            scanBatch(a, host, cs, to, exams, hw, quiz, outHw, outQuiz,
                    hwBox, hwTip, quizBox, quizTip);
        }
    }

    // ================= 渲染 =================

    private static View item(final Activity a, final MainActivity host, final Ykt.Todo t) {
        LinearLayout row = Ui.column(a);
        row.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 8));

        TextView title = Ui.tv(a, t.title, 14f, Ui.TEXT_MAIN, true);
        row.addView(title);

        TextView sub = Ui.tv(a, t.courseName, 12f, Ui.TEXT_SUB, false);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(sub);

        boolean over = t.endMs > 0 && t.endMs < System.currentTimeMillis();
        TextView time = Ui.tv(a, left(t.endMs) + "　截止 " + when(t.endMs),
                12f, over ? Ui.DANGER : Ui.TEXT_HINT, false);
        row.addView(time);

        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 三条链路各自进各自的页：kind 只决定去哪个页面，取题和提交在页里做
                if ("hw".equals(t.kind)) {
                    host.push(new MainActivity.Page(
                            YktWork.build(a, host, t.cid, t.id, t.title), t.title, true));
                } else if ("quiz".equals(t.kind)) {
                    host.push(new MainActivity.Page(
                            YktQuiz.build(a, host, t.cid, t.id, t.title), t.title, true));
                } else {
                    // 待办汇总的 id 就是 exam_id；章节树 leaf id 在页内自动换票
                    host.push(new MainActivity.Page(
                            YktExam.build(a, host, t.cid, t.id, t.title), t.title, true));
                }
            }
        });
        return row;
    }

    private static void sort(List<Ykt.Todo> list) {
        final long now = System.currentTimeMillis();
        Collections.sort(list, new Comparator<Ykt.Todo>() {
            @Override
            public int compare(Ykt.Todo x, Ykt.Todo y) {
                long a = key(x, now);
                long b = key(y, now);
                return a < b ? -1 : (a > b ? 1 : 0);
            }
        });
    }

    /**
     * 排序键。learning_list 会把历史学期的课也返回来，那些课的试卷全是过期很久的，
     * 直接按截止时间排会把它们顶到最前面，所以过期的统一垫底。
     */
    private static long key(Ykt.Todo t, long now) {
        if (t.endMs <= 0) return Long.MAX_VALUE - 1;
        if (t.endMs < now) return Long.MAX_VALUE;
        return t.endMs;
    }

    /** 剩余时间。0 表示没有截止时间。 */
    static String left(long endMs) {
        if (endMs <= 0) return "不限时";
        long diff = endMs - System.currentTimeMillis();
        if (diff <= 0) return "已截止";
        long d = diff / 86400000L;
        long h = (diff % 86400000L) / 3600000L;
        long m = (diff % 3600000L) / 60000L;
        if (d > 0) return "还剩 " + d + " 天 " + h + " 小时";
        if (h > 0) return "还剩 " + h + " 小时 " + m + " 分";
        return "还剩 " + m + " 分钟";
    }

    static String when(long ms) {
        if (ms <= 0) return "不限";
        SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);
        return f.format(new Date(ms));
    }

    static void open(Activity a, String url) {
        try {
            Intent it = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            a.startActivity(it);
        } catch (Exception e) {
            Ui.toast(a, "没有可用的浏览器");
        }
    }
}
