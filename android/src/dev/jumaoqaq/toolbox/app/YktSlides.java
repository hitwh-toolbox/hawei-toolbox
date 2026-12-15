package dev.jumaoqaq.toolbox.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 课件取图核心：四个接口依次回退，响应结构不统一，靠结构特征识别。
 *
 * <p>雨课堂不下发 pptx 原文件，学生端能拿到的只有服务端渲染好的每页 PNG。
 * ①review 给 timeline 截图 + presentationId → ②ppt 给高清分片（首选）
 * → ③lessonafter 详情兜底 → ④replay 回放截图兜底。</p>
 *
 * <p>启发式解析参考 course_helper 的实现说明（2026-12-01 版）：字段名有十几种
 * 变体（cover/coverAlt/thumbnail/img...），写死必然漏，所以按「结构打分」找
 * 最像幻灯片列表的数组。代价是理论上可能误判（比如把推荐课程列表当课件），
 * 靠 key 名加分（slides +1000）把真课件顶到第一。</p>
 */
public class YktSlides {

    /** 取图结果。fromTimeline=true 说明走的是回放截图，清晰度低，UI 要提示。 */
    public static class Result {
        public List<String> urls = new ArrayList<String>();
        public boolean fromTimeline;
        public List<String> logs = new ArrayList<String>();
        public String rawBody = "";
        public boolean isEmpty() { return urls.isEmpty(); }
    }

    public interface Cb {
        void ok(Result r);

        void fail(String msg);
    }

    /** 完整取图流程。lessonIds 是「courseware_id, lesson_id」候选列表，循环试。 */
    public static void fetch(final android.app.Activity a, final List<String> lessonIds,
                             final Cb cb) {
        fetchStep(a, lessonIds, 0, null, null, new ArrayList<String>(),
                new ArrayList<String>(), "", cb);
    }

    // 递归四步，每步一个接口；用内部回调串起来，避免嵌套地狱

    private static void fetchStep(final android.app.Activity a, final List<String> lessonIds,
                                  final int idx, final String workingId, final String pidIn,
                                  final List<String> timeline, final List<String> logs,
                                  final String rawBody, final Cb cb) {
        // ---- 第①步：review 循环试所有 id ----
        if (idx < lessonIds.size()) {
            final String id = lessonIds.get(idx);
            Ykt.review(a, id, new Ykt.Cb() {
                @Override
                public void ok(Object json) {
                    Map<String, Object> data = dataOf(json);
                    List<String> covers = extractTimeline(data);
                    String pid = findPresentationId(data, lessonIds);
                    logs.add("课堂回顾 #" + (idx + 1) + " · " + covers.size() + " 页 · "
                            + (pid == null ? "无课件ID" : "课件ID已取到"));
                    if (!covers.isEmpty() || pid != null) {
                        nextPpt(a, lessonIds, id, pid, covers, logs, rawBody, cb);
                        return;
                    }
                    fetchStep(a, lessonIds, idx + 1, workingId, pidIn, timeline, logs,
                            snippet(json, rawBody), cb);
                }

                @Override
                public void fail(String msg) {
                    logs.add("课堂回顾 #" + (idx + 1) + " 失败：" + msg);
                    fetchStep(a, lessonIds, idx + 1, workingId, pidIn, timeline, logs,
                            rawBody, cb);
                }
            });
            return;
        }

        // ---- 第③步：lessonafter 兜底 ----
        if (workingId != null) {
            final String id = lessonIds.get(0); // courseware_id（文档注明这里本来就不严谨）
            Ykt.lessonAfter(a, id, new Ykt.Cb() {
                @Override
                public void ok(Object json) {
                    List<String> slides = extractSlides(dataOf(json));
                    logs.add("课堂详情 · " + slides.size() + " 页");
                    if (!slides.isEmpty()) {
                        done(slides, false, logs, "", cb);
                        return;
                    }
                    nextReplay(a, lessonIds, workingId, timeline, logs, rawBody, cb);
                }

                @Override
                public void fail(String msg) {
                    logs.add("课堂详情失败：" + msg);
                    nextReplay(a, lessonIds, workingId, timeline, logs, rawBody, cb);
                }
            });
            return;
        }

        // ---- 全空：回诊断 ----
        Result r = new Result();
        r.logs.addAll(logs);
        r.rawBody = rawBody;
        cb.ok(r);
    }

    // ---- 第②步：ppt 高清分片（presentationId 有才试） ----
    private static void nextPpt(final android.app.Activity a, final List<String> lessonIds,
                                final String workingId, final String pid,
                                final List<String> timeline, final List<String> logs,
                                final String rawBody, final Cb cb) {
        if (pid == null) {
            nextReplay(a, lessonIds, workingId, timeline, logs, rawBody, cb);
            return;
        }
        Ykt.ppt(a, workingId, pid, new Ykt.Cb() {
            @Override
            public void ok(Object json) {
                List<String> slides = extractSlides(dataOf(json));
                logs.add("课件分片 · " + slides.size() + " 页");
                if (!slides.isEmpty()) {
                    done(slides, false, logs, "", cb);
                    return;
                }
                nextReplay(a, lessonIds, workingId, timeline, logs,
                        snippet(json, rawBody), cb);
            }

            @Override
            public void fail(String msg) {
                logs.add("课件分片失败：" + msg);
                nextReplay(a, lessonIds, workingId, timeline, logs, rawBody, cb);
            }
        });
    }

    // timeline 有图就直接用（review 成功的兜底），没有才走 replay
    private static void nextReplay(final android.app.Activity a, final List<String> lessonIds,
                                   final String workingId, final List<String> timeline,
                                   final List<String> logs, final String rawBody, final Cb cb) {
        if (!timeline.isEmpty()) {
            done(timeline, true, logs, rawBody, cb);
            return;
        }
        Ykt.replay(a, workingId, new Ykt.Cb() {
            @Override
            public void ok(Object json) {
                List<String> covers = extractTimeline(dataOf(json));
                logs.add("课堂回放 · " + covers.size() + " 页");
                done(covers, true, logs, snippet(json, rawBody), cb);
            }

            @Override
            public void fail(String msg) {
                logs.add("课堂回放失败：" + msg);
                done(new ArrayList<String>(), true, logs, rawBody, cb);
            }
        });
    }

    private static void done(List<String> urls, boolean fromTimeline,
                             List<String> logs, String rawBody, Cb cb) {
        Result r = new Result();
        r.urls.addAll(urls);
        r.fromTimeline = fromTimeline;
        r.logs.addAll(logs);
        r.rawBody = rawBody;
        cb.ok(r);
    }

    private static Map<String, Object> dataOf(Object json) {
        return Net.Json.obj(Net.Json.obj(json).get("data"));
    }

    private static String snippet(Object json, String prev) {
        String s = json == null ? "" : String.valueOf(json);
        return s.length() > 400 ? s.substring(0, 400) : s;
    }

    // ================= URL 归一化 =================

    static String normalizeUrl(String url) {
        String v = url == null ? "" : url.trim();
        if (v.startsWith("//")) return "https:" + v;
        if (v.startsWith("/")) return "https://changjiang.yuketang.cn" + v;
        if (v.startsWith("http://")) return v.replaceFirst("http://", "https://");
        return v;
    }

    // ================= 幻灯片数组识别（结构打分） =================

    /** 封面类字段：值是 URL 字符串就算命中。 */
    private static final String[] COVER_KEYS = {
            "cover", "coveralt", "cover_alt", "thumbnail", "img", "image",
            "imageurl", "image_url", "coverurl", "cover_url", "url", "src", "path",
    };
    /** 索引类字段。 */
    private static final String[] INDEX_KEYS = {
            "index", "si", "page", "pageno", "page_no", "order", "seq",
    };

    private static String coverOf(Map<String, Object> m) {
        for (int i = 0; i < COVER_KEYS.length; i++) {
            Object v = m.get(COVER_KEYS[i]);
            if (v instanceof String && ((String) v).contains("/")) return (String) v;
        }
        return null;
    }

    private static Long indexOf(Map<String, Object> m) {
        for (int i = 0; i < INDEX_KEYS.length; i++) {
            Object v = m.get(INDEX_KEYS[i]);
            if (v instanceof Long) return (Long) v;
        }
        return null;
    }

    private static class Candidate {
        List<Object> items;
        int score;
        boolean loose; // true = 宽松匹配（url/src/path + index）
    }

    /** 递归收集所有「像幻灯片列表」的数组，key 名是 slides/slideList 等的加分。 */
    private static void collect(Object node, int depth, int bonus, List<Candidate> out) {
        if (depth > 8) return;
        if (node instanceof List) {
            List<Object> arr = (List<Object>) node;
            int maps = 0;
            for (Object o : arr) if (o instanceof Map) maps++;
            if (maps >= 2) {
                int strict = 0;
                int indexed = 0;
                int loose = 0;
                for (Object o : arr) {
                    if (!(o instanceof Map)) continue;
                    Map<String, Object> m = Net.Json.obj(o);
                    if (coverOf(m) != null) strict++;
                    if (indexOf(m) != null) indexed++;
                    Object u = m.get("url");
                    Object s = m.get("src");
                    if (u instanceof String && indexOf(m) != null) loose++;
                    else if (s instanceof String && indexOf(m) != null) loose++;
                }
                if (strict >= 2) {
                    Candidate c = new Candidate();
                    c.items = arr;
                    c.score = strict * 10 + bonus;
                    out.add(c);
                } else if (loose >= 2) {
                    Candidate c = new Candidate();
                    c.items = arr;
                    c.score = loose + bonus;
                    c.loose = true;
                    out.add(c);
                } else if (indexed >= 2 && strict >= 1) {
                    // 部分项有 cover：仍按 strict 试，让 toUrls 跳过坏项
                    Candidate c = new Candidate();
                    c.items = arr;
                    c.score = strict * 10 + bonus;
                    out.add(c);
                }
            }
            for (Object o : arr) collect(o, depth + 1, bonus, out);
        } else if (node instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) node;
            for (Map.Entry<String, Object> e : m.entrySet()) {
                String k = e.getKey().toLowerCase();
                int kb = 0;
                if (k.equals("slides") || k.equals("slide") || k.equals("slidelist")
                        || k.equals("coverlist")) kb = 1000;
                else if (k.equals("pages") || k.equals("presentationlist")) kb = 800;
                collect(e.getValue(), depth + 1, bonus + kb, out);
            }
        }
    }

    /**
     * 从候选里取幻灯片 URL 列表：按分数降序试，第一个解出非空结果的用。
     * 只有所有项都带 index 时才按 index 排序（部分缺 index 时按原顺序，页序才不乱）。
     */
    public static List<String> extractSlides(Object data) {
        List<Candidate> out = new ArrayList<Candidate>();
        collect(data, 0, 0, out);
        java.util.Collections.sort(out, new java.util.Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                return b.score - a.score;
            }
        });
        for (int i = 0; i < out.size(); i++) {
            Candidate c = out.get(i);
            TreeMap<Long, String> byIndex = new TreeMap<Long, String>();
            List<String> ordered = new ArrayList<String>();
            int withIndex = 0;
            for (int k = 0; k < c.items.size(); k++) {
                Map<String, Object> m = Net.Json.obj(c.items.get(k));
                String url = c.loose ? looseUrl(m) : coverOf(m);
                if (url == null) continue;
                url = normalizeUrl(url);
                Long idx = indexOf(m);
                if (idx != null) withIndex++;
                if (idx != null) byIndex.put(idx, url);
                if (!ordered.contains(url)) ordered.add(url);
            }
            List<String> urls = withIndex == ordered.size() && ordered.size() > 0
                    ? new ArrayList<String>(byIndex.values()) : ordered;
            if (!urls.isEmpty()) return urls;
        }
        return new ArrayList<String>();
    }

    private static String looseUrl(Map<String, Object> m) {
        Object u = m.get("url");
        if (u instanceof String) return (String) u;
        Object s = m.get("src");
        if (s instanceof String) return (String) s;
        return null;
    }

    // ================= timeline（回放截图，按 si 去重） =================

    /**
     * 递归找 {cover: URL, si: int, type: null|"slide"} 的节点，同一 si 只留
     * 第一条（早期记录通常是原始截图）。四条件缺一不可。
     */
    public static List<String> extractTimeline(Object data) {
        final TreeMap<Long, String> found = new TreeMap<Long, String>();
        walk(data, 0, found);
        return new ArrayList<String>(found.values());
    }

    private static void walk(Object node, int depth, TreeMap<Long, String> found) {
        if (depth > 10) return;
        if (node instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) node;
            Object type = m.get("type");
            Object cover = m.get("cover");
            if (cover == null) cover = m.get("Cover");
            Object si = m.get("si");
            if (si == null) si = m.get("index");
            if (cover instanceof String && si instanceof Long
                    && (type == null || "slide".equals(type))
                    && ((String) cover).contains("/")) {
                if (!found.containsKey(si)) found.put((Long) si, normalizeUrl((String) cover));
            }
            for (Object v : m.values()) walk(v, depth + 1, found);
        } else if (node instanceof List) {
            List<Object> arr = (List<Object>) node;
            for (Object v : arr) walk(v, depth + 1, found);
        }
    }

    // ================= presentationId（19 位课件 ID） =================

    /**
     * 递归找 presentationId / presId / presentation(String)。三重校验：
     * 长度 ≥10、纯数字、不能是本课的 lesson_id（否则第②步必然 404）。
     */
    public static String findPresentationId(Object node, List<String> lessonIds) {
        return findPid(node, lessonIds, 0);
    }

    private static String findPid(Object node, List<String> lessonIds, int depth) {
        if (depth > 8) return null;
        if (node instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) node;
            for (Map.Entry<String, Object> e : m.entrySet()) {
                String k = e.getKey().toLowerCase().replace("_", "");
                Object v = e.getValue();
                if (k.equals("presentationid") || k.equals("presid")
                        || (k.equals("presentation") && v instanceof String)) {
                    String id = asId(v, lessonIds);
                    if (id != null) return id;
                }
                if (k.equals("presentation") && v instanceof Map) {
                    Map<String, Object> pm = (Map<String, Object>) v;
                    String id = asId(pm.get("id") != null ? pm.get("id")
                            : pm.get("presentation_id") != null ? pm.get("presentation_id")
                            : pm.get("presentationId"), lessonIds);
                    if (id != null) return id;
                }
            }
            for (Object v : m.values()) {
                String id = findPid(v, lessonIds, depth + 1);
                if (id != null) return id;
            }
        } else if (node instanceof List) {
            List<Object> arr = (List<Object>) node;
            for (Object v : arr) {
                String id = findPid(v, lessonIds, depth + 1);
                if (id != null) return id;
            }
        }
        return null;
    }

    private static String asId(Object v, List<String> lessonIds) {
        String t = v == null ? "" : String.valueOf(v);
        if (t.length() < 10) return null;
        for (int i = 0; i < t.length(); i++) {
            char ch = t.charAt(i);
            if (ch < '0' || ch > '9') return null;
        }
        if (lessonIds.contains(t)) return null;
        return t;
    }
}
