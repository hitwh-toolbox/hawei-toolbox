package dev.jumaoqaq.toolbox.app;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 抖音 / 快手 / B站的公开链接解析。
 *
 * <p>只做普通公开视频：抖音、快手免登录；B站免登录、优先 1080P、只取 H.264 + AAC。
 * 不处理图文、直播、番剧、课程、DRM 和需要登录的内容。解析结果是临时的 CDN
 * 地址，服务层应尽快下载，不要缓存。</p>
 */
public final class VideoParser {

    private static final String UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 10; SM-G981B) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36";
    private static final String UA_DESKTOP =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";

    private static volatile String ttwid;

    private VideoParser() {
    }

    public static class Result {
        public String platform = "";
        public String title = "";
        public String author = "";
        public String quality = "";
        public String videoUrl = "";
        public String audioUrl = "";
        /** B站合并失败时的 720P 渐进 MP4，可能为空。 */
        public String fallbackMuxedUrl = "";
        public String fallbackQuality = "";
        public String backupVideoUrl = "";
        public String backupAudioUrl = "";
        public String referer = "";
        public String userAgent = UA_MOBILE;
        public String fileName = "";
        public long durationMs;
        public boolean dash;

        public String display() {
            String q = quality == null || quality.length() == 0 ? "视频" : quality;
            return platform + " · " + q;
        }
    }

    public static Result parse(String raw) throws Exception {
        String url = extractUrl(raw);
        if (url.length() == 0) {
            throw new Exception("没有找到链接，请粘贴抖音 / 快手 / B站分享链接");
        }
        String finalUrl = follow(url, UA_MOBILE, null);
        String host = hostOf(finalUrl).toLowerCase();

        if (host.contains("bilibili.com") || host.contains("b23.tv")
                || host.contains("bili2233.cn") || finalUrl.matches(".*\\bBV[0-9A-Za-z]{10}\\b.*")) {
            return parseBilibili(finalUrl);
        }
        if (host.contains("douyin.com") || host.contains("iesdouyin.com")) {
            return parseDouyin(finalUrl);
        }
        if (host.contains("kuaishou.com") || host.contains("chenzhongtech.com")
                || host.contains("gifshow.com") || host.contains("kwai.com")) {
            return parseKuaishou(finalUrl);
        }
        throw new Exception("只支持抖音、快手、B站，当前链接是 " + host);
    }

    // ===================== 链接 =====================

    private static String extractUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        Matcher direct = Pattern.compile("\\bBV[0-9A-Za-z]{10}\\b").matcher(s);
        if (direct.find() && !s.toLowerCase().contains("http")) {
            return "https://www.bilibili.com/video/" + direct.group();
        }
        Matcher m = Pattern.compile("(?:https?://)?(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,}/[^\\s<>\"']+")
                .matcher(s);
        if (!m.find()) return "";
        String u = m.group();
        while (u.length() > 0 && "，。！？、；：,.!?;:）)】]」』".indexOf(u.charAt(u.length() - 1)) >= 0) {
            u = u.substring(0, u.length() - 1);
        }
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
        return u;
    }

    private static String follow(String url, String ua, String referer) throws Exception {
        String cur = url;
        for (int i = 0; i < 8; i++) {
            HttpURLConnection c = open(cur, ua, referer, null, false);
            c.setInstanceFollowRedirects(false);
            c.setRequestMethod("GET");
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                close(c);
                if (loc == null || loc.length() == 0) throw new Exception("短链接没有跳转地址");
                cur = new URL(new URL(cur), loc).toString();
                continue;
            }
            String finalUrl = c.getURL().toString();
            close(c);
            if (code >= 400) throw new Exception("链接打不开（HTTP " + code + "）");
            return finalUrl;
        }
        throw new Exception("短链接跳转次数太多");
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Exception e) {
            return "";
        }
    }

    // ===================== B站 =====================

    private static Result parseBilibili(String url) throws Exception {
        Matcher bv = Pattern.compile("\\bBV[0-9A-Za-z]{10}\\b").matcher(url);
        Matcher av = Pattern.compile("/av(\\d+)", Pattern.CASE_INSENSITIVE).matcher(url);
        String query = "";
        if (!bv.find() && !av.find()) {
            throw new Exception("没有识别出 B站 BV/av 号");
        }
        if (bv.reset().find()) query = "bvid=" + bv.group();
        else query = "aid=" + av.group(1);

        int page = 1;
        Matcher pm = Pattern.compile("[?&]p=(\\d+)").matcher(url);
        if (pm.find()) {
            try {
                page = Integer.parseInt(pm.group(1));
            } catch (Exception ignored) {
            }
        }

        Map<String, Object> view = getJson("https://api.bilibili.com/x/web-interface/view?" + query,
                UA_DESKTOP, "https://www.bilibili.com/", null);
        if (num(view, "code", -1) != 0) {
            throw new Exception("B站接口：" + str(view, "message", "无法读取视频信息"));
        }
        Map<String, Object> data = map(view.get("data"));
        String bvid = str(data, "bvid", "");
        String title = str(data, "title", "B站视频");
        String author = "";
        Map<String, Object> owner = map(data.get("owner"));
        if (owner != null) author = str(owner, "name", "");

        List<Object> pages = arr(data.get("pages"));
        if (pages.isEmpty()) throw new Exception("B站没有返回分P信息");
        if (page < 1 || page > pages.size()) page = 1;
        Map<String, Object> pg = map(pages.get(page - 1));
        long cid = lng(pg, "cid", 0);
        String part = str(pg, "part", "");
        if (cid <= 0) throw new Exception("B站没有返回 cid");
        if (pages.size() > 1 && part.length() > 0) title = title + " - P" + page + " " + part;

        String basePlay = "https://api.bilibili.com/x/player/playurl?" + query
                + "&cid=" + cid + "&qn=80&fnval=4048&fourk=0";
        Map<String, Object> play = null;
        try {
            play = getJson(basePlay + "&try_look=1", UA_DESKTOP,
                    "https://www.bilibili.com/", null);
        } catch (Exception ignored) {
        }
        if (play == null || num(play, "code", -1) != 0) {
            play = getJson(basePlay, UA_DESKTOP, "https://www.bilibili.com/", null);
        }
        if (play == null || num(play, "code", -1) != 0) {
            throw new Exception("B站播放接口：" + (play == null ? "无响应" : str(play, "message", "失败")));
        }
        Map<String, Object> pdata = map(play.get("data"));

        Map<String, Object> bestVideo = null;
        Map<String, Object> bestAudio = null;
        Map<String, Object> dash = map(pdata.get("dash"));
        if (dash != null) {
            List<Object> vids = arr(dash.get("video"));
            for (Object o : vids) {
                Map<String, Object> v = map(o);
                if (v == null || (int) num(v, "codecid", -1) != 7) continue;
                int h = (int) num(v, "height", 0);
                if (h > 1080) continue;
                if (bestVideo == null
                        || h > (int) num(bestVideo, "height", 0)
                        || (h == (int) num(bestVideo, "height", 0)
                        && num(v, "bandwidth", 0) > num(bestVideo, "bandwidth", 0))) {
                    bestVideo = v;
                }
            }
            // 没有 1080P 时，宁可给 720P/480P，也不要直接失败。
            if (bestVideo == null) {
                for (Object o : vids) {
                    Map<String, Object> v = map(o);
                    if (v == null || (int) num(v, "codecid", -1) != 7) continue;
                    if (bestVideo == null || num(v, "height", 0) > num(bestVideo, "height", 0)) {
                        bestVideo = v;
                    }
                }
            }
            List<Object> auds = arr(dash.get("audio"));
            for (Object o : auds) {
                Map<String, Object> a = map(o);
                if (a == null || (int) num(a, "codecid", -1) != 0) continue;
                if (bestAudio == null || num(a, "bandwidth", 0) > num(bestAudio, "bandwidth", 0)) {
                    bestAudio = a;
                }
            }
            if (bestAudio == null) {
                for (Object o : auds) {
                    Map<String, Object> a = map(o);
                    if (a != null && (bestAudio == null
                            || num(a, "bandwidth", 0) > num(bestAudio, "bandwidth", 0))) {
                        bestAudio = a;
                    }
                }
            }
        }

        Result r = new Result();
        r.platform = "B站";
        r.title = title;
        r.author = author;
        r.referer = "https://www.bilibili.com/";
        r.userAgent = UA_DESKTOP;
        r.durationMs = (long) (num(data, "duration", 0) * 1000);

        if (bestVideo != null && bestAudio != null) {
            r.videoUrl = firstUrl(bestVideo, "baseUrl", "base_url");
            r.audioUrl = firstUrl(bestAudio, "baseUrl", "base_url");
            r.backupVideoUrl = backupUrl(bestVideo);
            r.backupAudioUrl = backupUrl(bestAudio);
            r.quality = ((int) num(bestVideo, "height", 0)) + "P";
            r.dash = true;
        } else {
            // 低清晰度兜底：B站 html5 接口返回音视频合一的 MP4（通常 720P）。
            Map<String, Object> fallback = null;
            try {
                fallback = getJson(basePlay + "&platform=html5&high_quality=1&fnval=16",
                        UA_DESKTOP, "https://www.bilibili.com/", null);
            } catch (Exception ignored) {
            }
            String direct = firstDurl(fallback);
            if (direct.length() == 0) direct = firstDurl(play);
            if (direct.length() == 0) {
                throw new Exception("这个 B站视频没有可用的 H.264/AAC 流");
            }
            r.videoUrl = direct;
            r.audioUrl = "";
            r.quality = biliQuality(pdata, "720P");
            r.dash = false;
        }

        if (r.dash) {
            // 合并失败时，服务层还能退回这个 720P 渐进 MP4。
            try {
                Map<String, Object> fb = getJson(basePlay + "&platform=html5&high_quality=1&fnval=16",
                        UA_DESKTOP, "https://www.bilibili.com/", null);
                r.fallbackMuxedUrl = firstDurl(fb);
                r.fallbackQuality = "720P";
            } catch (Exception ignored) {
            }
        }
        r.fileName = fileName(r.platform, r.title);
        return r;
    }

    private static String firstDurl(Map<String, Object> play) {
        if (play == null) return "";
        Map<String, Object> data = map(play.get("data"));
        List<Object> durl = arr(data == null ? null : data.get("durl"));
        if (durl.isEmpty()) return "";
        return str(map(durl.get(0)), "url", "");
    }

    private static String biliQuality(Map<String, Object> data, String def) {
        int q = (int) num(data, "quality", 0);
        switch (q) {
            case 127: return "8K";
            case 126: return "杜比视界";
            case 125: return "HDR";
            case 120: return "4K";
            case 116: return "1080P60";
            case 80: return "1080P";
            case 74: return "720P60";
            case 64: return "720P";
            case 32: return "480P";
            case 16: return "360P";
            default: return def;
        }
    }

    private static String firstUrl(Map<String, Object> m, String k1, String k2) {
        if (m == null) return "";
        Object v = m.get(k1);
        if (v instanceof List) {
            List<Object> a = arr(v);
            if (!a.isEmpty()) return String.valueOf(a.get(0));
        }
        if (v != null && !(v instanceof List)) {
            String s = String.valueOf(v);
            if (s.length() > 0) return s;
        }
        Object v2 = m.get(k2);
        if (v2 instanceof List) {
            List<Object> a = arr(v2);
            if (!a.isEmpty()) return String.valueOf(a.get(0));
        }
        return v2 == null ? "" : String.valueOf(v2);
    }

    private static String backupUrl(Map<String, Object> m) {
        List<Object> a = arr(m.get("backupUrl"));
        if (a.isEmpty()) a = arr(m.get("backup_url"));
        return a.isEmpty() ? "" : String.valueOf(a.get(0));
    }

    // ===================== 抖音 =====================

    private static Result parseDouyin(String url) throws Exception {
        Matcher idm = Pattern.compile("/(?:video|note|slides)/(\\d+)").matcher(url);
        String awemeId;
        if (idm.find()) {
            awemeId = idm.group(1);
        } else {
            Matcher modal = Pattern.compile("[?&]modal_id=(\\d+)").matcher(url);
            if (!modal.find()) throw new Exception("没有识别出抖音作品 ID");
            awemeId = modal.group(1);
        }

        String cookie = "gfkadpd=1243,16720";
        String tw = ensureTtwid();
        if (tw.length() > 0) cookie += "; ttwid=" + tw;
        String pageUrl = "https://www.iesdouyin.com/share/video/" + awemeId + "/";
        String html = getText(pageUrl, UA_MOBILE, "https://www.douyin.com/", cookie);
        String raw = extractBalanced(html, "window._ROUTER_DATA");
        if (raw.length() == 0) throw new Exception("抖音分享页没有返回数据，可能作品已删除或设为私密");
        Map<String, Object> root = map(Net.Json.parse(raw));
        Object vr = findValue(root, "videoInfoRes");
        Map<String, Object> res = map(vr);
        if (res == null) {
            throw new Exception("抖音没有返回作品数据，可能作品已删除或设为私密");
        }
        List<Object> items = arr(res.get("item_list"));
        if (items.isEmpty()) throw new Exception("抖音没有返回作品数据，可能作品已删除或设为私密");
        Map<String, Object> item = map(items.get(0));
        if (item == null) throw new Exception("抖音作品数据为空");

        List<Object> images = arr(item.get("images"));
        if (!images.isEmpty()) throw new Exception("这是抖音图文作品，当前只支持视频");

        Map<String, Object> video = map(item.get("video"));
        if (video == null) throw new Exception("抖音没有返回视频信息");
        Map<String, Object> playAddr = map(video.get("play_addr"));
        String uri = playAddr == null ? "" : str(playAddr, "uri", "");
        String fallback = "";
        if (playAddr != null) {
            List<Object> urls = arr(playAddr.get("url_list"));
            if (!urls.isEmpty()) {
                fallback = String.valueOf(urls.get(0)).replace("/playwm/", "/play/");
            }
        }

        String videoUrl;
        String quality;
        if (uri.length() > 0) {
            videoUrl = "https://aweme.snssdk.com/aweme/v1/play/?video_id="
                    + URLEncoder.encode(uri, "UTF-8") + "&ratio=1080p&line=0";
            quality = "原画";
        } else if (fallback.length() > 0) {
            videoUrl = fallback;
            quality = "原画";
        } else {
            throw new Exception("抖音没有找到视频地址");
        }

        Result r = new Result();
        r.platform = "抖音";
        r.title = clean(str(item, "desc", "抖音视频"));
        r.author = clean(str(map(item.get("author")), "nickname", ""));
        // 抖音的 height 可能是 4K，但播放接口固定按 1080P 取流，别把分辨率写死成 2160P。
        r.quality = quality;
        r.videoUrl = videoUrl;
        r.backupVideoUrl = fallback;
        r.referer = "https://www.douyin.com/";
        r.userAgent = UA_MOBILE;
        r.durationMs = (long) num(video, "duration", 0);
        r.fileName = fileName(r.platform, r.title);
        return r;
    }

    private static String ensureTtwid() {
        String old = ttwid;
        if (old != null && old.length() > 0) return old;
        synchronized (VideoParser.class) {
            if (ttwid != null && ttwid.length() > 0) return ttwid;
            try {
                String body = "{\"region\":\"cn\",\"aid\":1768,\"needFid\":false,"
                        + "\"service\":\"www.ixigua.com\",\"migrate_info\":{\"ticket\":\"\",\"source\":\"node\"},"
                        + "\"cbUrlProtocol\":\"https\",\"union\":true}";
                HttpURLConnection c = open("https://ttwid.bytedance.com/ttwid/union/register/",
                        UA_DESKTOP, null, null, true);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                OutputStream os = c.getOutputStream();
                os.write(body.getBytes("UTF-8"));
                os.close();
                if (c.getResponseCode() >= 200 && c.getResponseCode() < 300) {
                    Map<String, List<String>> hs = c.getHeaderFields();
                    for (Map.Entry<String, List<String>> e : hs.entrySet()) {
                        if (e.getKey() == null || !"Set-Cookie".equalsIgnoreCase(e.getKey())) continue;
                        for (String v : e.getValue()) {
                            Matcher m = Pattern.compile("ttwid=([^;]+)").matcher(v);
                            if (m.find()) {
                                ttwid = m.group(1);
                                break;
                            }
                        }
                        if (ttwid != null) break;
                    }
                }
                close(c);
            } catch (Exception ignored) {
            }
            return ttwid == null ? "" : ttwid;
        }
    }

    // ===================== 快手 =====================

    private static Result parseKuaishou(String url) throws Exception {
        String html = getText(url, UA_MOBILE, "https://m.gifshow.com/", null);
        String raw = extractBalanced(html, "window.INIT_STATE");
        if (raw.length() == 0) throw new Exception("快手分享页没有返回数据");
        Map<String, Object> root = map(Net.Json.parse(raw));
        Map<String, Object> photo = findPhoto(root);
        if (photo == null) throw new Exception("快手没有返回作品数据，可能作品已删除或设为私密");

        String type = str(photo, "photoType", "");
        if (type.length() > 0 && !"VIDEO".equalsIgnoreCase(type)) {
            throw new Exception("这是快手图文/图集作品，当前只支持视频");
        }
        Map<String, Object> manifest = map(photo.get("manifest"));
        if (manifest == null) throw new Exception("快手没有返回视频清单");

        Map<String, Object> best = null;
        Map<String, Object> bestAny = null;
        List<Object> sets = arr(manifest.get("adaptationSet"));
        for (Object so : sets) {
            Map<String, Object> set = map(so);
            List<Object> reps = arr(set == null ? null : set.get("representation"));
            for (Object ro : reps) {
                Map<String, Object> rep = map(ro);
                if (rep == null) continue;
                String codec = str(rep, "videoCodec", "").toLowerCase();
                int h = (int) num(rep, "height", 0);
                if (bestAny == null || h > (int) num(bestAny, "height", 0)) bestAny = rep;
                if (h > 1080 || !(codec.contains("avc") || codec.contains("h264"))) continue;
                if (best == null || h > (int) num(best, "height", 0)
                        || (h == (int) num(best, "height", 0)
                        && num(rep, "avgBitrate", 0) > num(best, "avgBitrate", 0))) {
                    best = rep;
                }
            }
        }
        if (best == null) best = bestAny;
        if (best == null) throw new Exception("快手没有找到可下载的视频流");

        String videoUrl = "";
        Object uv = best.get("url");
        if (uv instanceof List) {
            List<Object> us = arr(uv);
            if (!us.isEmpty()) videoUrl = String.valueOf(us.get(0));
        } else if (uv != null) {
            videoUrl = String.valueOf(uv);
        }
        if (videoUrl.length() == 0) throw new Exception("快手视频地址为空");
        String backup = "";
        List<Object> backups = arr(best.get("backupUrl"));
        if (!backups.isEmpty()) backup = String.valueOf(backups.get(0));

        Result r = new Result();
        r.platform = "快手";
        r.title = clean(str(photo, "caption", "快手视频"));
        r.quality = str(best, "qualityLabel", "");
        if (r.quality.length() == 0) {
            int h = (int) num(best, "height", 0);
            r.quality = h > 0 ? h + "P" : "视频";
        }
        r.videoUrl = videoUrl;
        r.backupVideoUrl = backup;
        r.referer = "https://www.kuaishou.com/";
        r.userAgent = UA_MOBILE;
        r.durationMs = (long) num(best, "duration", 0);
        r.fileName = fileName(r.platform, r.title);
        return r;
    }

    private static Map<String, Object> findPhoto(Object o) {
        if (o instanceof Map) {
            Map<String, Object> m = map(o);
            Object p = m.get("photo");
            if (p instanceof Map) {
                Map<String, Object> pm = map(p);
                if (pm.containsKey("manifest") || pm.containsKey("photoId")) return pm;
            }
            for (Object v : m.values()) {
                Map<String, Object> f = findPhoto(v);
                if (f != null) return f;
            }
        } else if (o instanceof List) {
            for (Object v : (List<?>) o) {
                Map<String, Object> f = findPhoto(v);
                if (f != null) return f;
            }
        }
        return null;
    }

    // ===================== HTTP / JSON =====================

    private static HttpURLConnection open(String url, String ua, String referer,
                                          String cookie, boolean follow) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(follow);
        c.setRequestProperty("User-Agent", ua == null ? UA_MOBILE : ua);
        c.setRequestProperty("Accept", "text/html,application/json,application/xhtml+xml,*/*");
        c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6");
        if (referer != null && referer.length() > 0) c.setRequestProperty("Referer", referer);
        if (cookie != null && cookie.length() > 0) c.setRequestProperty("Cookie", cookie);
        return c;
    }

    private static String getText(String url, String ua, String referer, String cookie)
            throws Exception {
        HttpURLConnection c = open(url, ua, referer, cookie, true);
        c.setRequestMethod("GET");
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = readAll(in);
        close(c);
        if (code < 200 || code >= 300) {
            throw new Exception("请求失败（HTTP " + code + "）");
        }
        return text;
    }

    private static Map<String, Object> getJson(String url, String ua, String referer, String cookie)
            throws Exception {
        String s = getText(url, ua, referer, cookie);
        try {
            return map(Net.Json.parse(s));
        } catch (Exception e) {
            throw new Exception("接口返回的不是 JSON");
        }
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = r.read(buf)) >= 0) sb.append(buf, 0, n);
        r.close();
        return sb.toString();
    }

    private static void close(HttpURLConnection c) {
        try {
            InputStream in = c.getInputStream();
            if (in != null) in.close();
        } catch (Exception ignored) {
        }
        try {
            InputStream err = c.getErrorStream();
            if (err != null) err.close();
        } catch (Exception ignored) {
        }
        try {
            c.disconnect();
        } catch (Exception ignored) {
        }
    }

    /** 从 HTML 里截取 marker 后的第一个完整 JSON 对象（处理字符串里的括号）。 */
    private static String extractBalanced(String html, String marker) {
        int at = html.indexOf(marker);
        if (at < 0) return "";
        int start = html.indexOf('{', at + marker.length());
        if (start < 0) return "";
        int depth = 0;
        boolean inStr = false;
        boolean esc = false;
        for (int i = start; i < html.length(); i++) {
            char ch = html.charAt(i);
            if (inStr) {
                if (esc) esc = false;
                else if (ch == '\\') esc = true;
                else if (ch == '"') inStr = false;
                continue;
            }
            if (ch == '"') inStr = true;
            else if (ch == '{') depth++;
            else if (ch == '}') {
                depth--;
                if (depth == 0) return html.substring(start, i + 1);
            }
        }
        return "";
    }

    private static Object findValue(Object o, String key) {
        if (o instanceof Map) {
            Map<String, Object> m = map(o);
            if (m.containsKey(key)) return m.get(key);
            for (Object v : m.values()) {
                Object r = findValue(v, key);
                if (r != null) return r;
            }
        } else if (o instanceof List) {
            for (Object v : (List<?>) o) {
                Object r = findValue(v, key);
                if (r != null) return r;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> arr(Object o) {
        return o instanceof List ? (List<Object>) o : new ArrayList<Object>();
    }

    private static String str(Map<String, Object> m, String key, String def) {
        if (m == null) return def;
        Object v = m.get(key);
        if (v == null) return def;
        if (v instanceof String) return (String) v;
        if (v instanceof Double || v instanceof Float) return Calc.num(((Number) v).doubleValue());
        return String.valueOf(v);
    }

    private static double num(Map<String, Object> m, String key, double def) {
        if (m == null) return def;
        Object v = m.get(key);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try {
                return Double.parseDouble((String) v);
            } catch (Exception ignored) {
            }
        }
        return def;
    }

    private static long lng(Map<String, Object> m, String key, long def) {
        double d = num(m, key, Double.NaN);
        return Double.isNaN(d) ? def : (long) d;
    }

    private static String clean(String s) {
        if (s == null) return "";
        return s.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
                .replaceAll("\\s+", " ").trim();
    }

    private static String fileName(String platform, String title) {
        String s = clean(title);
        if (s.length() == 0) s = "视频";
        s = s.replaceAll("[\\\\/:*?\"<>|]", " ");
        s = s.replaceAll("\\s+", " ").trim();
        if (s.length() > 60) s = s.substring(0, 60).trim();
        return "[" + platform + "] " + s + ".mp4";
    }
}
