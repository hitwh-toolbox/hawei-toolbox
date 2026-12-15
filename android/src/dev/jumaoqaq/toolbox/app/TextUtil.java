package dev.jumaoqaq.toolbox.app;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 纯文本化工具。
 *
 * <p>实验说明里混有 LaTeX（$...$、\(...\)），在列表副标题这种放不下公式的地方
 * 直接显示会露出 \sqrt、\mathrm 这类源码。</p>
 *
 * <p>策略：**保留公式里的内容，只剥掉排版命令和花括号**。
 * 例如 {@code 取 $f=2.14\mathrm{MHz}$，线圈…} → {@code 取 f=2.14MHz，线圈…}。
 * 这样比「整段删掉公式」可读，也不会留下「取 ，」这种残缺。</p>
 */
public final class TextUtil {

    private TextUtil() {
    }

    private static final Pattern DOLLAR = Pattern.compile("\\$([^$]*)\\$");
    private static final Pattern PAREN = Pattern.compile("\\\\\\((.*?)\\\\\\)", Pattern.DOTALL);
    private static final Pattern BRACKET = Pattern.compile("\\\\\\[(.*?)\\\\\\]", Pattern.DOTALL);
    private static final Pattern COMMAND = Pattern.compile("\\\\[a-zA-Z]+\\s*");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final Pattern EMPTY_BRACKET = Pattern.compile("[（(]\\s*[）)]");
    private static final Pattern DANGLING = Pattern.compile("([，。、；：])\\s*(?=[，。、；：])");
    private static final Pattern LEAD_PUNCT = Pattern.compile("^[，。、；：\\s]+");

    /** 去掉一个公式片段里的排版符号，保留可读内容。 */
    private static String stripMath(String tex) {
        String r = COMMAND.matcher(tex).replaceAll("");
        r = r.replace("{", "").replace("}", "").replace("\\", "");
        r = r.replace("_", "").replace("^", "");
        return r.trim();
    }

    private static String replaceAllGroups(String s, Pattern p) {
        Matcher m = p.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(sb, Matcher.quoteReplacement(stripMath(m.group(1))));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** 把一段可能含 LaTeX 的文本转成适合列表展示的纯文本。 */
    public static String plain(String s) {
        if (s == null || s.length() == 0) {
            return "";
        }
        String t = replaceAllGroups(s, DOLLAR);
        t = replaceAllGroups(t, PAREN);
        t = replaceAllGroups(t, BRACKET);
        t = t.replace("$", "");
        t = EMPTY_BRACKET.matcher(t).replaceAll("");
        t = DANGLING.matcher(t).replaceAll("$1");
        t = SPACES.matcher(t).replaceAll(" ");
        t = LEAD_PUNCT.matcher(t).replaceAll("");
        return t.trim();
    }
}