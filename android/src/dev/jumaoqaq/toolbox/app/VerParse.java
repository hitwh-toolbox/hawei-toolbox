package dev.jumaoqaq.toolbox.app;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从网页版 index.html 里抠出 DW_UPDATE = { ver: '...', body: '...' }。
 * 不依赖 Android，方便在电脑上单独验证。
 */
public class VerParse {

    /** 找出 var DW_UPDATE = { ... }; 这一段原文。 */
    static String block(String html) {
        if (html == null) return "";
        int k = html.indexOf("var DW_UPDATE");
        if (k < 0) k = html.indexOf("DW_UPDATE");
        if (k < 0) return "";
        int end = html.indexOf("\n};", k);
        if (end < 0) end = html.indexOf("};", k);
        if (end < 0) end = Math.min(html.length(), k + 8000);
        return html.substring(k, end);
    }

    /** 版本号，如 2026-11-29-门户改造；解析不出来返回空串。 */
    public static String ver(String html) {
        Matcher m = Pattern.compile("ver\\s*:\\s*'([^']*)'").matcher(block(html));
        return m.find() ? m.group(1) : "";
    }

    /** 更新内容，已转成纯文本，每行带圆点。 */
    public static String body(String html) {
        String seg = block(html);
        int k = seg.indexOf("body");
        if (k < 0) return "";
        String tail = seg.substring(k);
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < tail.length()) {
            char ch = tail.charAt(i);
            if (ch != '\'') {
                i++;
                continue;
            }
            i++;
            StringBuilder lit = new StringBuilder();
            while (i < tail.length()) {
                char d = tail.charAt(i);
                if (d == '\\' && i + 1 < tail.length()) {
                    char n = tail.charAt(i + 1);
                    if (n == 'n') lit.append('\n');
                    else if (n == 't') lit.append('\t');
                    else lit.append(n);
                    i += 2;
                    continue;
                }
                if (d == '\'') {
                    i++;
                    break;
                }
                lit.append(d);
                i++;
            }
            sb.append(lit);
        }
        return htmlToText(sb.toString());
    }

    /** 把一段 HTML 片段转成适合弹窗阅读的纯文本，每行前加圆点。 */
    static String htmlToText(String html) {
        if (html == null) return "";
        String s = html.replace("\r", "");
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</(div|p|li|h[1-6])>", "\n");
        s = s.replaceAll("<[^>]+>", "");
        // 网页更新弹窗里的下载按钮占位符，App 弹窗不需要，别把 {{DL}} 原样显示出来
        s = s.replace("{{DL}}", "");
        s = s.replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&amp;", "&");
        StringBuilder out = new StringBuilder();
        String[] lines = s.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String ln = lines[i].trim();
            if (ln.length() == 0) continue;
            if (out.length() > 0) out.append('\n');
            out.append("· ").append(ln);
        }
        return out.toString();
    }
}
