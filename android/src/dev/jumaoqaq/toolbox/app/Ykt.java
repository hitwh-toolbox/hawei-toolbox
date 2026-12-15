package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Context;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 长江雨课堂协议层。
 *
 * <p>所有请求都走 {@link YktWeb} 的隐藏 WebView。原因写在那个类里：
 * HttpURLConnection 在本机网络下会被中间层拦成 404，浏览器和 curl 却正常。
 * 会话 Cookie 由 WebView 的 CookieManager 管理，这里只记「已登录」和昵称学校。</p>
 *
 * <p>域名必须是 changjiang 子域。标准版 www.yuketang.cn 是另一套账号体系，登不进去。</p>
 */
public class Ykt {

    public static final String BASE = "https://changjiang.yuketang.cn";

    private static final String PREF = "ykt";

    public interface Cb {
        void ok(Object json);

        void fail(String msg);
    }

    public interface LoginCb {
        void ok(Object json);

        void fail(String msg);
    }

    // ================= 登录态 =================

    private static android.content.SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String cookie(Context c) {
        return YktWeb.cookie();
    }

    public static String name(Context c) {
        return sp(c).getString("name", "");
    }

    public static String school(Context c) {
        return sp(c).getString("school", "");
    }

    public static boolean logged(Context c) {
        return sp(c).getBoolean("logged", false);
    }

    public static void saveProfile(Context c, String name, String school) {
        sp(c).edit().putBoolean("logged", true)
                .putString("name", name == null ? "" : name)
                .putString("school", school == null ? "" : school).apply();
    }

    public static void logout(Context c) {
        // 存的 cookie 也要清，否则换账号时会把它恢复回来，等于没登出
        sp(c).edit().remove("logged").remove("name").remove("school").remove("uid")
                .remove("cookie").apply();
        YktWeb.clearCookie();
        // 旧账号的待办快照不能留给新账号；否则保存提醒设置时会把旧作业重排成闹钟
        YktTodo.reset();
        // 课中课堂的 Bearer 是跟账号绑的，换号必须一起丢掉（连存盘的一起清）
        YktClass.clearAll(c);
    }

    /**
     * 登录用的设备号。服务端会拿它做风控，每次登录都变容易被判成异常设备，
     * 所以生成一次就存下来。
     */
    public static String deviceId(Context c) {
        String v = sp(c).getString("device", "");
        if (v.length() == 0) {
            v = java.util.UUID.randomUUID().toString().replace("-", "");
            sp(c).edit().putString("device", v).apply();
        }
        return v;
    }

    // ================= 请求 =================

    /**
     * CookieManager 里的 Cookie 不会跨进程存活（应用被杀掉后 getCookie 返回空），
     * 所以登录成功后必须自己存一份，见 restoreCookie。
     */
    public static void persistCookie(Context c) {
        String ck = YktWeb.cookie();
        if (ck != null && ck.length() > 0) {
            sp(c).edit().putString("cookie", ck).apply();
        }
    }

    /** 请求前调用：CookieManager 空的话，把上次存的那份写回去。 */
    public static void restoreCookie(Context c) {
        if (YktWeb.cookie().length() > 0) return;
        String ck = sp(c).getString("cookie", "");
        if (ck.length() > 0) {
            android.util.Log.i("Ykt", "restoreCookie len=" + ck.length());
            YktWeb.setCookie(ck);
        }
    }

    public static void get(Activity a, String path, final Cb cb) {
        restoreCookie(a);
        YktWeb.call(a, "GET", path, null, new YktWeb.Cb() {
            @Override
            public void ok(String text) {
                cb.ok(Net.Json.parse(text));
            }

            @Override
            public void fail(String msg) {
                cb.fail(msg);
            }
        });
    }

    public static void post(Activity a, String path, String body, final Cb cb) {
        postRef(a, path, body, null, cb);
    }

    /** 带 Referer 的 GET（考试 cover 要校验来路，不带会被拒）。 */
    public static void getRef(Activity a, String path, String referrer, final Cb cb) {
        restoreCookie(a);
        YktWeb.call(a, "GET", path, null, referrer, new YktWeb.Cb() {
            @Override
            public void ok(String text) {
                cb.ok(Net.Json.parse(text));
            }

            @Override
            public void fail(String msg) {
                cb.fail(msg);
            }
        });
    }

    /** 带 Referer 的 POST（考试 gen_token 同上）。 */
    public static void postRef(Activity a, String path, String body, String referrer, final Cb cb) {
        YktWeb.call(a, "POST", path, body, referrer, new YktWeb.Cb() {
            @Override
            public void ok(String text) {
                cb.ok(Net.Json.parse(text));
            }

            @Override
            public void fail(String msg) {
                cb.fail(msg);
            }
        });
    }

    // ================= 接口 =================

    /**
     * 发短信验证码。
     *
     * <p>ticket 和 rand 必须来自一次真实的腾讯验证码：服务端会校验，
     * 传空或随便填都会返回 {"code":50046,"msg":"验证码错误"}。</p>
     */
    public static void sendCode(Activity a, String phone, String ticket, String rand, Cb cb) {
        String body = "{\"phoneNumber\":\"" + esc(phone) + "\",\"email\":\"\",\"ticket\":\""
                + esc(ticket) + "\",\"rand\":\"" + esc(rand) + "\"}";
        post(a, "/api/v3/user/code/send", body, cb);
    }

    /** 用短信验证码登录。登录这一跳同样要一次新的验证码，旧的 ticket 用不了。 */
    public static void loginByCode(final Activity a, String phone, String code,
                                   String ticket, String rand, final LoginCb cb) {
        // type 是登录方式：1 密码、2 邮箱、3 短信验证码。
        // 传 1 等于说"这是密码登录"，password 却是空的，过了 ticket 校验就会掉进不存在的分支返回 404。
        String body = "{\"type\":3,\"phoneNumber\":\"" + esc(phone) + "\",\"password\":\"\","
                + "\"email\":\"\",\"code\":\"" + esc(code) + "\",\"pushDeviceId\":\""
                + esc(deviceId(a)) + "\",\"ticket\":\"" + esc(ticket) + "\",\"rand\":\""
                + esc(rand) + "\"}";
        YktWeb.call(a, "POST", "/api/v3/user/login/app", body, new YktWeb.Cb() {
            @Override
            public void ok(String text) {
                Object json = Net.Json.parse(text);
                boolean ok = okCode(json) || hasSession(a);
                android.util.Log.i("Ykt", "login ok=" + ok);
                if (ok) {
                    sp(a).edit().putBoolean("logged", true).apply();
                    persistCookie(a);
                }
                cb.ok(json);
            }

            @Override
            public void fail(String msg) {
                // 登录成功后服务端会 302，fetch 跟到一个不存在的页面就会报 4xx。
                // 这时候 body 是废的，但会话 Cookie 已经落地了，以它为准。
                if (hasSession(a)) {
                    android.util.Log.i("Ykt", "login 4xx but session alive: " + msg);
                    sp(a).edit().putBoolean("logged", true).apply();
                    persistCookie(a);
                    cb.ok(Net.Json.parse("{\"code\":0}"));
                    return;
                }
                cb.fail(msg);
            }
        });
    }

    /** 全部课程。字段已在参考实现里验证过，见 parseCourses。 */
    public static void courses(Activity a, Cb cb) {
        // 诊断用：列表拿不到时，先分清是会话没了还是接口报错
        String ck = YktWeb.cookie();
        int n = 0;
        for (int i = 0; i < ck.length(); i++) if (ck.charAt(i) == ';') n++;
        android.util.Log.i("Ykt", "courses cookie len=" + ck.length()
                + " pairs=" + (n + 1)
                + " hasSession=" + ck.toLowerCase().contains("sessionid")
                + " hasCsrf=" + ck.toLowerCase().contains("csrftoken"));
        get(a, "/v/course_meta/learning_list/", cb);
    }

    /** 当前登录用户。登录后用它确认会话真的可用，并取昵称和学校。 */
    public static void me(Activity a, Cb cb) {
        get(a, "/v/course_meta/user_info", cb);
    }

    /** 会话是否已落地。雨课堂是 Django，认 sessionid 这个 Cookie。 */
    private static boolean hasSession(Context c) {
        String ck = YktWeb.cookie().toLowerCase();
        return ck.contains("sessionid") || ck.contains("session_id");
    }

    /** 接口业务码：0 才算成功。 */
    public static boolean okCode(Object json) {
        return Net.Json.num(Net.Json.obj(json), "code", -1) == 0;
    }

    public static String msg(Object json, String def) {
        return Net.Json.str(Net.Json.obj(json), "msg", def);
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String clip(String s) {
        if (s == null) return "";
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }

    // ================= 解析 =================

    public static class Course {
        public String courseId = "";
        public String classId = "";
        public String name = "";
        public String teacher = "";
        public String uid = "";      // teacher.user_id，文字头像按它配色
        public String className = "";
        public String cover = "";    // teacher.avatar，老师头像（无课程封面这回事）
    }

    public static List<Course> parseCourses(Object json) {
        List<Course> out = new ArrayList<Course>();
        Map<String, Object> root = Net.Json.obj(json);
        List<Object> arr = Net.Json.arr(root, "data");
        for (int i = 0; i < arr.size(); i++) {
            Map<String, Object> m = Net.Json.obj(arr.get(i));
            Course c = new Course();
            c.courseId = Net.Json.str(m, "course_id", "");
            c.classId = Net.Json.str(m, "classroom_id", "");
            c.name = Net.Json.str(m, "course_name", "");
            c.className = Net.Json.str(m, "classroom_name", "");
            Map<String, Object> t = Net.Json.obj(m.get("teacher"));
            c.teacher = Net.Json.str(t, "name", "");
            c.uid = idOf(t.get("user_id"));
            c.cover = Net.Json.str(t, "avatar", "");
            // 没名字的条目是没有真实课程的占位，跳过
            if (c.name.length() > 0) out.add(c);
        }
        return out;
    }

    /** 从 user_info 的返回里取昵称和学校；结构不对就返回 null。 */
    public static String[] parseProfile(Object json) {
        Map<String, Object> root = Net.Json.obj(json);
        Map<String, Object> data = Net.Json.obj(root.get("data"));
        Map<String, Object> p = Net.Json.obj(data.get("user_profile"));
        if (p.isEmpty()) return null;
        String name = Net.Json.str(p, "name", "");
        if (name.length() == 0) name = Net.Json.str(p, "nickname", "");
        String school = Net.Json.str(p, "school", "");
        if (name.length() == 0) return null;
        // 第 3 位是雨课堂 user_id：课中课堂的 WebSocket hello 要把它当 userid 发，
        // 和 Cookie 里的 uid 不是一回事，只能在登录时顺手存下来。
        String uid = Net.Json.str(p, "user_id", "");
        if (uid.length() == 0) uid = Net.Json.str(p, "userid", "");
        return new String[]{name, school, uid};
    }

    public static void saveUid(Context c, String uid) {
        sp(c).edit().putString("uid", uid == null ? "" : uid).apply();
    }

    /** 雨课堂 user_id（WebSocket hello 用）；没存到就返回空串。 */
    public static String uid(Context c) {
        return sp(c).getString("uid", "");
    }

    // ================= 二期：待办提醒 与 试卷 =================

    /** 待办项。考试和试卷共用一个结构，用 kind 区分。 */
    public static class Todo {
        public String title = "";
        public String courseName = "";
        public String kind = "";     // exam（考试）/ quiz（试卷）
        public String cid = "";      // classroom_id
        public String id = "";       // exam_id 或 quiz_id
        public long startMs = 0;
        public long endMs = 0;       // 截止，0 表示不限
        public int problemCount = 0;
        public double totalScore = 0;
        /** cover.data.result.status >= 3 = 已交卷（实测 1=未交/做一半没交，4=已出分）。 */
        public boolean submitted = false;
        /** 章节树 is_assessed：已批改/已结束。作业拿它快速判断「肯定交过」。 */
        public boolean assessed = false;
    }

    /** 章节树里的一个节点。 */
    public static class Leaf {
        public String id = "";
        public int leafType = 0;     // 5 考试 / 6 作业 / 8 课堂 / 9 试卷
        public String name = "";
        public String chapterName = "";
        public long deadlineMs = 0;
        /** 考试节点专用：true=已交卷/已结束（官方未完成列表不收它）。 */
        public boolean assessed = false;
    }

    /**
     * 时间字段单位不统一，必须先统一成毫秒：
     * get_upcoming_exam 给秒（10 位），quiz_info / exam cover 给毫秒（13 位）。
     * 判据用 1e11，秒级时间戳要到 5138 年才会超过它。
     */
    public static long ms(Object v) {
        if (v == null) return 0;
        double d;
        if (v instanceof Number) {
            d = ((Number) v).doubleValue();
        } else {
            try {
                d = Double.parseDouble(String.valueOf(v));
            } catch (Exception e) {
                return 0;
            }
        }
        if (d <= 0) return 0;
        return d > 1.0E11 ? (long) d : (long) (d * 1000);
    }

    /** id 字段常是 Double，直接 toString 会得到 2.5E7，必须转成整数串。 */
    public static String idOf(Object v) {
        if (v == null) return "";
        if (v instanceof Long) return String.valueOf(v); // 18-19 位 id，不能走 double
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (Math.abs(d - Math.rint(d)) < 0.001) return String.valueOf((long) d);
            return String.valueOf(d);
        }
        return String.valueOf(v);
    }

    /** 跨课程待考。实测只含考试（type=exam），不含试卷。 */
    public static void upcoming(Activity a, Cb cb) {
        get(a, "/v/rain_exam/get_upcoming_exam/", cb);
    }

    public static List<Todo> parseUpcoming(Object json) {
        List<Todo> out = new ArrayList<Todo>();
        Map<String, Object> root = Net.Json.obj(json);
        List<Object> arr = Net.Json.arr(root, "data");
        for (int i = 0; i < arr.size(); i++) {
            Map<String, Object> m = Net.Json.obj(arr.get(i));
            Todo t = new Todo();
            t.title = Net.Json.str(m, "title", "");
            t.courseName = Net.Json.str(m, "classroom_name", "");
            t.kind = Net.Json.str(m, "type", "exam");
            t.cid = idOf(m.get("classroom_id"));
            t.id = idOf(m.get("id"));
            t.startMs = ms(m.get("start_time"));
            t.endMs = ms(m.get("end_time"));
            if (t.title.length() > 0) out.add(t);
        }
        return out;
    }

    /** 课程章节树。参数是 cid（=classroom_id）加 sku_id（=course_id），不是 classroom_id。 */
    public static void chapter(Activity a, Course c, Cb cb) {
        get(a, "/mooc-api/v1/lms/learn/course/chapter?cid=" + c.classId
                + "&sku_id=" + c.courseId, cb);
    }

    public static List<Leaf> parseLeaves(Object json) {
        List<Leaf> out = new ArrayList<Leaf>();
        Map<String, Object> root = Net.Json.obj(json);
        Map<String, Object> data = Net.Json.obj(root.get("data"));
        List<Object> chapters = Net.Json.arr(data, "course_chapter");
        for (int i = 0; i < chapters.size(); i++) {
            Map<String, Object> ch = Net.Json.obj(chapters.get(i));
            String chName = Net.Json.str(ch, "name", "");
            List<Object> leaves = Net.Json.arr(ch, "section_leaf_list");
            for (int k = 0; k < leaves.size(); k++) {
                Map<String, Object> lf = Net.Json.obj(leaves.get(k));
                Leaf l = new Leaf();
                l.id = idOf(lf.get("id"));
                l.leafType = (int) Net.Json.num(lf, "leaf_type", 0);
                l.name = Net.Json.str(lf, "name", "");
                l.chapterName = chName;
                l.deadlineMs = ms(lf.get("score_deadline"));
                // 章节树实测：交过卷/已结束的考试 is_assessed=true（作业9、阶段小测），
                // 未完成的（含做了一半的作业10、没做的必练）全是 false —— 待办页拿它过滤
                Object as = lf.get("is_assessed");
                l.assessed = (as instanceof Boolean) && (Boolean) as;
                out.add(l);
            }
        }
        return out;
    }

    /** 节点详情。路径里带了 classroom_id 仍会报 CLASSROOM ID IS REQUIRED，query 必须再带一次。 */
    public static void leafInfo(Activity a, String cid, String leafId, Cb cb) {
        get(a, "/mooc-api/v1/lms/learn/leaf_info/" + cid + "/" + leafId
                + "/?classroom_id=" + cid, cb);
    }

    /** 从 leaf_info 里取业务 id：考试是 exam_id、试卷是 quiz_id、作业是 exercise_id。 */
    public static String leafBizId(Object json) {
        Map<String, Object> root = Net.Json.obj(json);
        Map<String, Object> data = Net.Json.obj(root.get("data"));
        Map<String, Object> info = Net.Json.obj(data.get("content_info"));
        String id = idOf(info.get("leaf_type_id"));
        if (id.length() == 0 || "0".equals(id)) id = idOf(info.get("courseware_id"));
        return id;
    }

    /** 试卷详情（标题、题数、总分、截止）。 */
    public static void quizInfo(Activity a, String cid, String quizId, Cb cb) {
        get(a, "/v2/api/web/quiz/quiz_info?classroom_id=" + cid + "&quiz_id=" + quizId, cb);
    }

    /** 试卷题目，返回 PPT 形状结构。只取题，不调 start_quiz（那个会真的开始计时）。 */
    public static void quizShapes(Activity a, String cid, String quizId, Cb cb) {
        get(a, "/v2/api/web/quiz/shapes?classroom_id=" + cid + "&quiz_id=" + quizId, cb);
    }

    /** 已答回填。返回 {data:{problemId: result}}，有的版本会套两层 data。 */
    public static void quizCache(Activity a, String cid, String quizId, Cb cb) {
        get(a, "/v2/api/web/quiz/get_result_cache?classroom_id=" + cid
                + "&quiz_id=" + quizId, cb);
    }

    /**
     * 开始计时。不限时的卷子（quiz_info 里 limit=0）调它没有副作用。
     * 放在第一次作答时懒调用，不在加载时调 —— 一进页面就开始倒计时不合理。
     */
    public static void quizStart(Activity a, String cid, String quizId, Cb cb) {
        post(a, "/v2/api/web/quiz/start_quiz",
                "{\"classroom_id\":\"" + esc(cid) + "\",\"quiz_id\":\"" + esc(quizId) + "\"}", cb);
    }

    /** 整卷提交。path 由调用方决定（正常是 entire_quiz_submit，兜底是 retry_quiz_submit）。 */
    public static void quizSubmit(Activity a, String path, String body, Cb cb) {
        post(a, path, body, cb);
    }

    /**
     * 交卷失败的最后一层兜底：把答案存进服务端缓存，至少不白做。
     * 注意字段是大写 problemID、时间单位是秒，和 entire_quiz_submit 不是一套。
     */
    public static void quizCacheEach(Activity a, String body, Cb cb) {
        post(a, "/v2/api/web/quiz/cache_each_result", body, cb);
    }

    /** 试卷类接口的成功判据：errcode==0，或者 success==true，两种都出现过。 */
    public static boolean okQuiz(Object json) {
        Map<String, Object> m = Net.Json.obj(json);
        return Net.Json.num(m, "errcode", -1) == 0 || Net.Json.bool(m, "success", false);
    }

    /**
     * 回执是否说明「之前已经交过卷」。errcode 完全不可信 —— 重复交卷也返回
     * errcode:0，唯一线索是 errmsg 的中文文案（实测过试卷链路）。
     * 正则故意宽松：服务端文案会随版本变，误判成「已交卷」比谎报「交卷成功」安全。
     */
    public static boolean alreadySubmitted(Object json) {
        String t;
        if (json instanceof Map) {
            Map<String, Object> m = Net.Json.obj(json);
            t = Net.Json.str(m, "errmsg", Net.Json.str(m, "msg",
                    Net.Json.str(m, "message", ""))).trim();
        } else if (json instanceof String) {
            t = ((String) json).trim();
        } else {
            return false;
        }
        if (t.length() == 0) return false;
        return t.matches("(?i).*(已交卷|已提交|已经交|交过卷|重复提交|不可重复|submitted).*");
    }

    /** 万金油空对象判断：解析失败时不要抛，界面要能给出人话。 */
    public static String bodyText(Object json) {
        return json == null ? "" : String.valueOf(json);
    }

    // ================= 课件（课次维度，不是章节树） =================

    /** 一节课的记录：courseware_id 和 lesson_id 是两个不同的 ID，接口各认各的。 */
    public static class LessonLog {
        public List<String> ids = new ArrayList<String>(); // courseware_id 优先，lesson_id 兜底
        public int type;
        public String title = "";
        public long timeMs;
    }

    /**
     * 课次列表（课堂记录）。课件不在章节树的 leaf 里（那边 download 是空的），
     * 在这里的 activities 里：type 2=课件 / 3,14,15=课堂 / 4=测验，跟 leaf_type 是两套枚举。
     */
    public static void lessonLogs(Activity a, String classroomId, Cb cb) {
        get(a, "/v2/api/web/logs/learn/" + classroomId
                + "?actype=-1&page=0&offset=40&sort=-1", cb);
    }

    /** 课堂回顾：给 timeline 截图 + presentationId（高清分片要用它）。 */
    public static void review(Activity a, String lessonId, Cb cb) {
        get(a, "/api/v3/classroom-report/student/review?lesson_id=" + lessonId
                + "&front_time=" + System.currentTimeMillis(), cb);
    }

    /** 课件高清分片：每页一张 PNG，是首选数据源。 */
    public static void ppt(Activity a, String lessonId, String presentationId, Cb cb) {
        get(a, "/api/v3/classroom-report/student/ppt?lesson_id=" + lessonId
                + "&presentationId=" + presentationId
                + "&front_time=" + System.currentTimeMillis(), cb);
    }

    /** 课堂详情兜底（响应里可能直接带课件图）。 */
    public static void lessonAfter(Activity a, String lessonId, Cb cb) {
        get(a, "/v2/api/web/lessonafter/" + lessonId, cb);
    }

    /** 课堂回放兜底（截图，清晰度低）。 */
    public static void replay(Activity a, String lessonId, Cb cb) {
        get(a, "/api/v3/lesson-summary/replay?lesson_id=" + lessonId, cb);
    }

    /**
     * 解析课次列表。只认 data.activities[]；每条存 ids（courseware_id 排第一），
     * 过滤空串/"0"/"null"，两个 ID 都没有的整条丢弃 —— review 认前者，replay 认后者。
     */
    public static List<LessonLog> parseLessonLogs(Object json) {
        List<LessonLog> out = new ArrayList<LessonLog>();
        Map<String, Object> root = Net.Json.obj(json);
        Map<String, Object> data = Net.Json.obj(root.get("data"));
        List<Object> acts = Net.Json.arr(data, "activities");
        for (int i = 0; i < acts.size(); i++) {
            Map<String, Object> m = Net.Json.obj(acts.get(i));
            LessonLog l = new LessonLog();
            String[] keys = {"courseware_id", "coursewareId", "lesson_id", "lessonId"};
            for (int k = 0; k < keys.length; k++) {
                String v = idOf(m.get(keys[k]));
                if (v.length() == 0 || "0".equals(v) || "null".equals(v)) continue;
                if (!l.ids.contains(v)) l.ids.add(v);
            }
            if (l.ids.isEmpty()) continue;
            l.type = (int) Net.Json.num(m, "type", 0);
            l.title = titleOf(m);
            l.timeMs = logTime(m);
            out.add(l);
        }
        return out;
    }

    /** 课次标题四级回退：title → name → lesson_name → content。 */
    private static String titleOf(Map<String, Object> m) {
        String t = Net.Json.str(m, "title", "");
        if (t.length() > 0) return t;
        t = Net.Json.str(m, "name", "");
        if (t.length() > 0) return t;
        t = Net.Json.str(m, "lesson_name", "");
        if (t.length() > 0) return t;
        Object c = m.get("content");
        if (c instanceof Map) return Net.Json.str((Map<String, Object>) c, "title", "");
        if (c instanceof String) return (String) c;
        return "";
    }

    /** 课次时间：兼容 5 个字段和秒/毫秒两种单位（1e12 是 2001 年，差三个数量级，阈值安全）。 */
    private static long logTime(Map<String, Object> m) {
        String[] keys = {"create_time", "begin_time", "start_time", "lesson_time", "dt"};
        for (int i = 0; i < keys.length; i++) {
            Object v = m.get(keys[i]);
            if (v == null) continue;
            double d = v instanceof Number ? ((Number) v).doubleValue() : Double.NaN;
            if (Double.isNaN(d)) {
                String s = String.valueOf(v).trim();
                if (s.matches("\\d{10,13}")) d = Double.parseDouble(s);
                else return 0;
            }
            if (d <= 0) continue;
            return d > 1e12 ? (long) d : (long) (d * 1000);
        }
        return 0;
    }

    // ================= 三期：作业 / 考试 / 主观题传图 =================

    /**
     * 作业题目列表。exercise_id 必须是 leaf_info 换出来的 leaf_type_id，
     * 直接拿章节树的 leaf id 会 404。sku_id 同样来自 leaf_info 的 data.sku_id。
     */
    public static void exerciseList(Activity a, String exerciseId, String skuId, Cb cb) {
        get(a, "/mooc-api/v1/lms/exercise/get_exercise_list/" + exerciseId + "/" + skuId + "/", cb);
    }

    /** 作业逐题提交。classroom_id 必须是数字、problem_id 是字符串，见组装方。 */
    public static void problemApply(Activity a, String body, Cb cb) {
        post(a, "/mooc-api/v1/lms/exercise/problem_apply/", body, cb);
    }

    /**
     * mooc-api 的成功判据。和 /v2/api 不一套：code==0 或 success==true；
     * 有的版本连 code 都不给，那就看 data 是否非空兜一下。
     */
    public static boolean okLms(Object json) {
        Map<String, Object> m = Net.Json.obj(json);
        double code = Net.Json.num(m, "code", -1);
        if (code >= 0) return code == 0;
        return Net.Json.bool(m, "success", false)
                || !Net.Json.obj(m.get("data")).isEmpty();
    }

    /** 考试封面（时间/监考标记）。服务端校验 Referer，必须带。 */
    public static void examCover(Activity a, String cid, String examId, Cb cb) {
        getRef(a, "/v/exam/cover?exam_id=" + examId + "&classroom_id=" + cid,
                BASE + "/v2/web/exam/" + cid + "/" + examId, cb);
    }

    /** 考试换票。返回 data.token / data.user_id / data.exam_host。 */
    public static void examToken(Activity a, String cid, String examId, Cb cb) {
        String ref = BASE + "/v2/web/exam/" + cid + "/" + examId;
        postRef(a, "/v/exam/gen_token", "{\"exam_id\":\"" + esc(examId)
                + "\",\"classroom_id\":\"" + esc(cid) + "\"}", ref, cb);
    }

    /** 考试系统默认域名。学校自建的用 gen_token 返回的 exam_host。 */
    public static final String EXAM_HOST_DEFAULT = "https://examination.xuetangx.com";

    /** 七牛凭证缓存 50 分钟（有效期 60 分钟，留边界）。 */
    private static String qiniuToken = "";
    private static long qiniuTokenAt = 0;

    /**
     * 主观题图片上传。先换凭证，再七牛直传（HttpURLConnection，不经过 WebView——
     * 七牛是跨域的第三方，走 WebView 同源通道反而绕）。
     * 成功回调返回 https://qn-scd1.yuketang.cn/<key>。
     */
    public static void uploadImage(final Activity a, final String classroomId,
                                   final byte[] bytes, final String ext, final Cb cb) {
        if (bytes == null || bytes.length == 0) {
            cb.fail("图片是空的");
            return;
        }
        long now = System.currentTimeMillis();
        if (qiniuToken.length() > 0 && now - qiniuTokenAt < 50L * 60000L) {
            doQiniuUpload(a, classroomId, bytes, ext, cb);
            return;
        }
        post(a, "/v2/api/web/generate_qiniu_token",
                "{\"bucket_name\":\"cms-attachment\",\"expired_time\":3600}", new Cb() {
                    @Override
                    public void ok(Object j) {
                        String t = Net.Json.str(Net.Json.obj(
                                Net.Json.obj(j).get("data")), "token", "");
                        if (t.length() == 0) {
                            cb.fail("没拿到上传凭证：" + clip(String.valueOf(j)));
                            return;
                        }
                        qiniuToken = t;
                        qiniuTokenAt = System.currentTimeMillis();
                        doQiniuUpload(a, classroomId, bytes, ext, cb);
                    }

                    @Override
                    public void fail(String msg) {
                        cb.fail("上传凭证获取失败：" + msg);
                    }
                });
    }

    private static void doQiniuUpload(final Activity a, final String classroomId,
                                      final byte[] bytes, final String ext, final Cb cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // key 只留扩展名：中文名、空格、括号进 key 会出各种问题
                    long ms = System.currentTimeMillis();
                    String key = "subject_file/" + ms + "/" + classroomId + "_"
                            + (ms * 1000L + (ms % 997)) + "." + ext;
                    String boundary = "----ykt" + ms;
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    field(bos, boundary, "token", qiniuToken);
                    field(bos, boundary, "key", key);
                    bos.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"u."
                            + ext + "\"\r\nContent-Type: application/octet-stream\r\n\r\n")
                            .getBytes("UTF-8"));
                    bos.write(bytes);
                    bos.write(("\r\n--" + boundary + "--\r\n").getBytes("UTF-8"));

                    java.net.URL u = new java.net.URL("https://upload.qiniup.com");
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) u.openConnection();
                    c.setRequestMethod("POST");
                    c.setDoOutput(true);
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(60000);
                    c.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
                    java.io.OutputStream os = c.getOutputStream();
                    os.write(bos.toByteArray());
                    os.close();
                    int code = c.getResponseCode();
                    java.io.InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    java.io.ByteArrayOutputStream rb = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while (in != null && (n = in.read(buf)) > 0) rb.write(buf, 0, n);
                    if (in != null) in.close();
                    String body = rb.toString("UTF-8");
                    c.disconnect();
                    final Object j = Net.Json.parse(body);
                    final String k = Net.Json.str(Net.Json.obj(j), "key", "");
                    if (code >= 400 || k.length() == 0) {
                        postFail(a, cb, "上传失败 HTTP " + code + " " + clip(body));
                        return;
                    }
                    final String url = "https://qn-scd1.yuketang.cn/" + k;
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            cb.ok(url);
                        }
                    });
                } catch (Exception e) {
                    postFail(a, cb, "上传异常：" + e);
                }
            }
        }).start();
    }

    private static void field(java.io.ByteArrayOutputStream bos, String boundary,
                              String name, String value) throws java.io.IOException {
        bos.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\""
                + name + "\"\r\n\r\n" + value + "\r\n").getBytes("UTF-8"));
    }

    private static void postFail(final Activity a, final Cb cb, final String msg) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                cb.fail(msg);
            }
        });
    }
}
