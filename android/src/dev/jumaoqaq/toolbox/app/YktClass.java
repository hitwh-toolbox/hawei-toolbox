package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 课中课堂（正在上课）的接口层。
 *
 * <p>链路（抓包 + 参考实现 course_helper 验证过）：</p>
 * <pre>
 * GET  /api/v3/classroom/on-lesson            → 这门课正在上（lessonId 拿得到才进得去）
 * POST /api/v3/lesson/checkin                 → 0 拿到 set-auth(Bearer) + lessonToken
 *                                               50070 = 老师开了动态二维码，得先扫码
 * POST /api/v3/app/scan {url}                 → 扫出来的地址换 lessonId
 * GET  /api/v3/lesson/presentation/fetch      → 当前这次放映的课件（timeline / slides / problems）
 * POST /api/v3/lesson/problem/answer          → 交答案（字段驼峰，result 是原生 JSON）
 * POST /api/v3/lesson/problem/retry           → 补交
 * wss://changjiang.yuketang.cn/wsapp/         → hello / slide / timeline / problem / 下课
 * </pre>
 *
 * <p>Bearer 和 lessonToken 是同一堂课重进的凭证：内存里存一份，同时存到
 * 应用私有 SharedPreferences，退出 App 再进来不用重新扫码；换课会覆盖，
 * 登出会连存盘的一起清掉。</p>
 */
public class YktClass {

    /** on-lesson 里的一堂课。 */
    public static class Live {
        public String lessonId = "";
        public String courseName = "";
        public String classroomName = "";
        public String courseId = "";
        public String teacherAvatar = "";

        public String title() {
            if (courseName.length() > 0) return courseName;
            return classroomName;
        }

        public String sub() {
            if (classroomName.length() > 0 && !classroomName.equals(courseName)) {
                return classroomName;
            }
            return "正在上课";
        }
    }

    /** 一次签到换来的凭证。 */
    public static class Tok {
        public final String bearer;
        public final String lesson;
        public final String lessonId;

        Tok(String b, String l, String id) {
            bearer = b;
            lesson = l;
            lessonId = id;
        }
    }

    private static final Map<String, Tok> toks = new HashMap<String, Tok>();

    /** 签到凭证存一份到私有存储：退出 App 再进来，同一堂课不用重新扫码。 */
    private static final String TOK_PREF = "ykt_tok";
    /** 课堂一般两小时以内；超过 4 小时就当过期，别拿旧凭证去连。 */
    private static final long TOK_TTL = 4 * 60 * 60 * 1000L;

    private static SharedPreferences tokSp(Context c) {
        return c.getSharedPreferences(TOK_PREF, Context.MODE_PRIVATE);
    }

    private static void saveTok(Context c, Tok t) {
        tokSp(c).edit()
                .putString("lessonId", t.lessonId)
                .putString("bearer", t.bearer)
                .putString("lesson", t.lesson)
                .putLong("savedAt", System.currentTimeMillis())
                .apply();
    }

    /** 回调里直接给解析好的 JSON，调用方不用再 parse 一遍。 */
    public interface Cb {
        void ok(Object json);

        void fail(String msg);
    }

    private static YktWeb.Cb wrap(final Cb cb) {
        return new YktWeb.Cb() {
            @Override
            public void ok(String text) {
                cb.ok(Net.Json.parse(text));
            }

            @Override
            public void fail(String msg) {
                cb.fail(msg);
            }
        };
    }

    public static Tok tok(Context c, String lessonId) {
        Tok t = toks.get(lessonId);
        if (t != null) return t;
        SharedPreferences p = tokSp(c);
        if (!lessonId.equals(p.getString("lessonId", ""))) return null;
        long at = p.getLong("savedAt", 0L);
        if (at <= 0L || System.currentTimeMillis() - at > TOK_TTL) {
            p.edit().clear().apply();
            return null;
        }
        String b = p.getString("bearer", "");
        String l = p.getString("lesson", "");
        if (b.length() == 0 || l.length() == 0) return null;
        t = new Tok(b, l, lessonId);
        toks.put(lessonId, t);
        return t;
    }

    public static void forget(Context c, String lessonId) {
        toks.remove(lessonId);
        SharedPreferences p = tokSp(c);
        if (lessonId.equals(p.getString("lessonId", ""))) p.edit().clear().apply();
    }

    /** 换账号/登出时清空：Bearer 和 lessonToken 都是这个账号的，不能留给下一个。 */
    public static void clearAll(Context c) {
        toks.clear();
        tokSp(c).edit().clear().apply();
    }

    // ================= 接口 =================

    public static void onLesson(Activity a, Cb cb) {
        YktWeb.call(a, "GET", "/api/v3/classroom/on-lesson", null, wrap(cb));
    }

    public static List<Live> parseOnLesson(Object json) {
        List<Live> out = new ArrayList<Live>();
        Map<String, Object> root = Net.Json.obj(json);
        Map<String, Object> data = Net.Json.obj(root.get("data"));
        for (Object o : Net.Json.arr(data, "onLessonClassrooms")) {
            Map<String, Object> m = Net.Json.obj(o);
            Live l = new Live();
            l.lessonId = Net.Json.str(m, "lessonId", "");
            if (l.lessonId.length() == 0) l.lessonId = Net.Json.str(m, "lesson_id", "");
            l.courseName = Net.Json.str(m, "courseName", "");
            if (l.courseName.length() == 0) l.courseName = Net.Json.str(m, "course_name", "");
            l.classroomName = Net.Json.str(m, "classroomName", "");
            if (l.classroomName.length() == 0) l.classroomName = Net.Json.str(m, "classroom_name", "");
            l.courseId = Net.Json.str(m, "courseId", "");
            l.teacherAvatar = Net.Json.str(m, "teacherAvatar", "");
            if (l.teacherAvatar.length() == 0) l.teacherAvatar = Net.Json.str(m, "teacher_avatar", "");
            if (l.lessonId.length() > 0) out.add(l);
        }
        return out;
    }

    /** 签到的结果：code + 凭证。50070 = 要扫码。 */
    public interface CheckCb {
        void done(int code, String bearer, String lessonToken);

        void fail(String msg);
    }

    public static void checkin(final Activity a, final String lessonId, final CheckCb cb) {
        String body = "{\"source\":21,\"lessonId\":\"" + esc(lessonId) + "\",\"joinIfNotIn\":true}";
        YktWeb.callH(a, "POST", "/api/v3/lesson/checkin", body, null, null, new YktWeb.CbH() {
            @Override
            public void ok(String text, Map<String, String> headers) {
                Map<String, Object> m = Net.Json.obj(Net.Json.parse(text));
                int code = (int) Net.Json.num(m, "code", -1);
                String bearer = pick(headers, "set-auth", "set-auth-token", "authorization");
                if (bearer != null && bearer.toLowerCase().startsWith("bearer ")) {
                    bearer = bearer.substring(7).trim();
                }
                Map<String, Object> data = Net.Json.obj(m.get("data"));
                String lt = Net.Json.str(data, "lessonToken", "");
                if (lt.length() == 0) lt = Net.Json.str(data, "lesson_token", "");
                if (code == 0 && bearer != null && bearer.length() > 0 && lt.length() > 0) {
                    Tok t = new Tok(bearer, lt, lessonId);
                    toks.put(lessonId, t);
                    saveTok(a, t);
                }
                cb.done(code, bearer == null ? "" : bearer, lt);
            }

            @Override
            public void fail(String msg) {
                cb.fail(msg);
            }
        });
    }

    /** 扫出来的二维码地址换真实 lessonId（返回空串 = 这个码不认识）。 */
    public static void scan(Activity a, String url, Cb cb) {
        String body = "{\"url\":\"" + esc(url) + "\"}";
        YktWeb.call(a, "POST", "/api/v3/app/scan", body, wrap(cb));
    }

    public static String parseScan(Object json) {
        Map<String, Object> m = Net.Json.obj(json);
        Map<String, Object> data = Net.Json.obj(m.get("data"));
        Object v = data.get("value");
        if (v == null) v = m.get("value");
        return v == null ? "" : String.valueOf(v);
    }

    public static void presentation(Activity a, String bearer, String pid, Cb cb) {
        Map<String, String> h = new HashMap<String, String>();
        h.put("authorization", "Bearer " + bearer);
        YktWeb.callH(a, "GET", "/api/v3/lesson/presentation/fetch?presentation_id="
                + enc(pid), null, null, h, wrapH(cb));
    }

    /**
     * 交答案。result 是一段**原生 JSON**（选择题是 ["A"]，主观题是 {"content":..,"pics":[..],"videos":[]}），
     * 直接拼进请求体，不能再套一层引号——套了就变成字符串，服务端回 50400 BAD_REQUEST。
     * 字段名是驼峰 problemId，不是 problem_id。
     */
    public static void answer(Activity a, String bearer, String problemId, long dt,
                              int problemType, String result, Cb cb) {
        Map<String, String> h = new HashMap<String, String>();
        h.put("authorization", "Bearer " + bearer);
        String res = (result == null || result.length() == 0) ? "[]" : result;
        String body = "{\"problemId\":\"" + esc(problemId) + "\""
                + ",\"dt\":" + dt
                + ",\"problemType\":" + problemType
                + ",\"result\":" + res + "}";
        YktWeb.callH(a, "POST", "/api/v3/lesson/problem/answer", body, null, h, wrapH(cb));
    }

    /** 补交（超时后再交，或换页丢了答案）。problems 是 [{"problemId":"..","dt":..,"problemType":..,"result":..}]。 */
    public static void retry(Activity a, String bearer, String problemsJson, Cb cb) {
        Map<String, String> h = new HashMap<String, String>();
        h.put("authorization", "Bearer " + bearer);
        YktWeb.callH(a, "POST", "/api/v3/lesson/problem/retry",
                "{\"problems\":" + problemsJson + "}", null, h, wrapH(cb));
    }

    private static YktWeb.CbH wrapH(final Cb cb) {
        return new YktWeb.CbH() {
            @Override
            public void ok(String text, Map<String, String> headers) {
                cb.ok(Net.Json.parse(text));
            }

            @Override
            public void fail(String msg) {
                cb.fail(msg);
            }
        };
    }

    // ================= 工具 =================

    private static String pick(Map<String, String> h, String... keys) {
        if (h == null) return null;
        for (String k : keys) {
            String v = h.get(k);
            if (v != null && v.length() > 0) return v;
        }
        return null;
    }

    /** JSON 字符串值转义（只处理引号/反斜杠/换行，够用）。 */
    public static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }

    private static String enc(String s) {
        try {
            return java.net.URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** 老师/学生光标坐标 [x, y]（0..1）。 */
    public static double[] cursor(Map<String, Object> c) {
        if (c == null) return null;
        double x = Net.Json.num(c, "x", -1);
        double y = Net.Json.num(c, "y", -1);
        if (x < 0 || y < 0) return null;
        return new double[]{x, y};
    }

    /** WebSocket 地址；课堂内所有事件都走它。 */
    public static final String WS_URL = "wss://changjiang.yuketang.cn/wsapp/";

    /**
     * hello 帧。userid 必须是雨课堂 user_id（不是 Cookie 里的 uid，也不是学号），
     * 服务端只认它，填 0 或填错都回 `authorize failed`。
     *
     * <p>来源顺序：登录时存的 user_profile.user_id → 签到发的 lessonToken 里的
     * `userId`（JWT 明文载荷，同一个号）→ 0（当游客，只能看不能答）。</p>
     */
    public static String hello(Context c, Tok t) {
        String uid = Ykt.uid(c);
        if (uid.length() == 0) uid = jwtStr(t.lesson, "userId");
        if (uid.length() > 0 && !uid.matches("\\d+")) uid = "";
        if (uid.length() > 0) Ykt.saveUid(c, uid);
        String id = uid.length() > 0 ? uid : "0";
        // 不要带 classroomid：参考实现只发这几个字段，多塞字段会被判成身份不符
        return "{\"op\":\"hello\",\"userid\":" + id + ",\"role\":\"student\""
                + ",\"auth\":\"" + esc(t.lesson) + "\""
                + ",\"lessonid\":\"" + esc(t.lessonId) + "\"}";
    }

    /** 取 JWT 明文载荷里的一个字符串字段（不验签，只用来读服务端自己发的 id）。 */
    public static String jwtStr(String jwt, String key) {
        if (jwt == null) return "";
        String[] p = jwt.split("\\.");
        if (p.length < 2) return "";
        try {
            byte[] raw = android.util.Base64.decode(p[1],
                    android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP
                            | android.util.Base64.NO_PADDING);
            Map<String, Object> m = Net.Json.obj(Net.Json.parse(new String(raw, "UTF-8")));
            Object v = m.get(key);
            return v == null ? "" : String.valueOf(v);
        } catch (Exception e) {
            return "";
        }
    }
}
