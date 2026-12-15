package dev.jumaoqaq.toolbox.app;

import java.util.ArrayList;
import java.util.List;

/**
 * 轻量 LaTeX 排版器。
 *
 * <p>只实现网页版 lab.html 里实际用到的那一小撮命令：\frac \sqrt \left \right \sum
 * \bar \overline \mathrm \text \prime，加希腊字母与常见运算符号。目标是让「计算过程」里的公式
 * 排成 MathJax 那个样子，而不是退化成 a/b 这种斜杠写法。
 *
 * <p>刻意不依赖 Android：字体度量走 {@link Measurer}，绘制在 TexPaint 里，
 * 这样排版逻辑可以单独在 JVM 上跑自检。
 */
public class Tex {

    /** 字体度量。Android 侧用 Paint 实现。 */
    public interface Measurer {
        float width(String s, float size, boolean italic, boolean cjk, boolean bold);

        float ascent(float size, boolean cjk, boolean bold);

        float descent(float size, boolean cjk, boolean bold);
    }

    /** 由 UI 侧注入；JVM 自检时换成估算值。 */
    public static Measurer M;

    // ======================= 盒子模型 =======================

    /** 一个可排版的盒子：宽 w，基线以上 asc，基线以下 desc。 */
    public static abstract class Box {
        public float w, asc, desc;
    }

    /** 单个可见字符（或一小段同字体的文字）。 */
    public static class Glyph extends Box {
        public final String s;
        public final float size;
        public final boolean italic, cjk, bold;
        /** \sum 这类大算子：上下限走「右侧叠放」而不是紧贴右上右下。 */
        public boolean big;

        Glyph(String s, float size, boolean italic, boolean cjk, boolean bold) {
            this.s = s;
            this.size = size;
            this.italic = italic;
            this.cjk = cjk;
            this.bold = bold;
            w = M.width(s, size, italic, cjk, bold);
            asc = M.ascent(size, cjk, bold);
            desc = M.descent(size, cjk, bold);
        }
    }

    /** 横向排列。 */
    public static class HBox extends Box {
        public final List<Box> kids = new ArrayList<Box>();

        public HBox add(Box b) {
            if (b == null) return this;
            kids.add(b);
            w += b.w;
            if (b.asc > asc) asc = b.asc;
            if (b.desc > desc) desc = b.desc;
            return this;
        }
    }

    /** 定宽空白。 */
    public static class Space extends Box {
        public Space(float w) {
            this.w = w;
        }
    }

    /** 分式：分子分母各缩到 0.82 倍，中间一条横线。 */
    public static class Frac extends Box {
        public final Box num, den;
        public final float em, axis, th, numX, denX, numBase, denBase;

        Frac(Box num, Box den, float em) {
            this.num = num;
            this.den = den;
            this.em = em;
            axis = em * 0.26f;
            th = Math.max(1f, em * 0.055f);
            float gap = em * 0.14f;
            float dw = Math.max(num.w, den.w);
            numX = (dw - num.w) / 2f;
            denX = (dw - den.w) / 2f;
            w = dw + em * 0.20f;
            numBase = -axis - th / 2f - gap - num.desc;
            denBase = -axis + th / 2f + gap + den.asc;
            asc = -numBase + num.asc;
            desc = denBase + den.desc;
        }
    }

    /** 根号：手绘折线 + 上划线，宽度随内容高度略增。 */
    public static class Sqrt extends Box {
        public final Box body;
        public final float em, th, symW;

        Sqrt(Box body, float em) {
            this.body = body;
            this.em = em;
            th = Math.max(1f, em * 0.06f);
            float gap = em * 0.13f;
            symW = em * 0.64f;
            w = symW + body.w + em * 0.05f;
            asc = body.asc + gap + th;
            desc = body.desc + em * 0.03f;
        }
    }

    /** 上标 / 下标。 */
    public static class Script extends Box {
        public Box base, sup, sub;
        public final float em;
        public final boolean limits;
        public float supBase, subBase, scX;

        Script(Box base, Box sup, Box sub, float em) {
            this.base = base;
            this.sup = sup;
            this.sub = sub;
            this.em = em;
            limits = base instanceof Glyph && ((Glyph) base).big;
            reflow();
        }

        void reflow() {
            float supW = sup == null ? 0 : sup.w;
            float subW = sub == null ? 0 : sub.w;
            float sw = Math.max(supW, subW);
            scX = base.w + em * 0.05f;
            if (limits) {
                supBase = -em * 0.60f;
                subBase = em * 0.40f;
            } else {
                supBase = -Math.max(base.asc - em * 0.30f, em * 0.42f);
                subBase = Math.max(base.desc + em * 0.10f, em * 0.22f);
            }
            w = scX + sw;
            asc = Math.max(base.asc, sup == null ? 0 : -supBase + sup.asc);
            desc = Math.max(base.desc, sub == null ? 0 : subBase + sub.desc);
        }
    }

    /** \left( ... \right) —— 内容高时手绘可伸缩括号。 */
    public static class Paren extends Box {
        public final String open, close;
        public final Box body;
        public final float em, th, ow, cw, mid;
        public final boolean tall;

        Paren(String open, Box body, String close, float em) {
            this.open = open;
            this.close = close;
            this.body = body;
            this.em = em;
            float h = body.asc + body.desc;
            tall = h > em * 1.30f;
            th = Math.max(1.2f, em * 0.055f);
            float pw = Math.min(em * 0.70f, h * 0.26f + em * 0.10f);
            boolean dotOpen = ".".equals(open);
            boolean dotClose = ".".equals(close);
            ow = dotOpen ? em * 0.06f : (tall ? pw : M.width(open, em, false, false, false) + em * 0.03f);
            cw = dotClose ? em * 0.06f : (tall ? pw : M.width(close, em, false, false, false) + em * 0.03f);
            w = ow + body.w + cw;
            asc = Math.max(body.asc, em * 0.78f);
            desc = Math.max(body.desc, em * 0.24f);
            mid = -asc + (asc + desc) / 2f;
        }
    }

    /** \bar / \overline：上划线。 */
    public static class Bar extends Box {
        public final Box body;
        public final float em, th, gap;

        Bar(Box body, float em) {
            this.body = body;
            this.em = em;
            th = Math.max(1f, em * 0.065f);
            gap = em * 0.13f;
            w = body.w;
            asc = body.asc + gap + th;
            desc = body.desc;
        }
    }

    // ======================= 排版入口 =======================

    public static Box box(String src, float em) {
        if (M == null) throw new IllegalStateException("Tex.M 未设置");
        Parser p = new Parser(src == null ? "" : src, em);
        return p.parse();
    }

    // ======================= 解析 =======================

    static final int ORD = 0, BIN = 1, REL = 2, PUNCT = 3, OPEN = 4, CLOSE = 5, OP = 6;

    static class Atom {
        Box box;
        int cat;

        Atom(Box b, int c) {
            box = b;
            cat = c;
        }
    }

    static class Parser {
        final String s;
        int i;
        float em;
        boolean roman, bold;

        Parser(String s, float em) {
            this.s = s;
            this.em = em;
        }

        Box parse() {
            HBox h = new HBox();
            list(h);
            return h;
        }

        // ---- 列表：一直解析到 } 或 \right 或结尾 ----
        void list(HBox out) {
            List<Atom> atoms = new ArrayList<Atom>();
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '}') break;
                if (isRight()) break;
                if (c == ' ' || c == '\n' || c == '\t' || c == '\r') {
                    i++;
                    continue;
                }
                Atom a = atomScript();
                if (a != null) atoms.add(a);
            }
            for (int k = 0; k < atoms.size(); k++) {
                if (k > 0) {
                    float sp = gap(atoms, k);
                    if (sp > 0f) out.add(new Space(sp));
                }
                out.add(atoms.get(k).box);
            }
        }

        /** TeX 的简单间距表。 */
        float gap(List<Atom> a, int k) {
            int prev = a.get(k - 1).cat;
            int cur = a.get(k).cat;
            int next = k + 1 < a.size() ? a.get(k + 1).cat : ORD;
            // 二项运算符出现在行首 / 关系符前 / 括号前后时退化成普通符号
            if (cur == BIN && (prev == BIN || prev == REL || prev == OPEN || prev == PUNCT)) cur = ORD;
            if (cur == BIN && (next == REL || next == CLOSE || next == PUNCT)) cur = ORD;
            if (prev == BIN && (k - 2 >= 0 && a.get(k - 2).cat == BIN)) prev = ORD;

            if (cur == BIN || prev == BIN) return em * 0.21f;
            if (cur == REL || prev == REL) return em * 0.25f;
            if (prev == PUNCT) return em * 0.16f;
            if (prev == OP) return em * 0.14f;
            return 0f;
        }

        Atom atomScript() {
            Atom a = atom();
            if (a == null) return null;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c != '^' && c != '_') break;
                i++;
                Box sc = scriptArg();
                a = new Atom(scriptOf(a.box, c == '^' ? sc : null, c == '_' ? sc : null), ORD);
            }
            return a;
        }

        Box scriptOf(Box base, Box sup, Box sub) {
            if (base instanceof Script) {
                Script t = (Script) base;
                if (sup != null && t.sup == null) {
                    t.sup = sup;
                    t.reflow();
                    return t;
                }
                if (sub != null && t.sub == null) {
                    t.sub = sub;
                    t.reflow();
                    return t;
                }
            }
            return new Script(base, sup, sub, em);
        }

        Box scriptArg() {
            float old = em;
            em = old * 0.70f;
            Atom a = atom();
            em = old;
            return a == null ? new HBox() : a.box;
        }

        Atom atom() {
            if (i >= s.length()) return null;
            char c = s.charAt(i);
            if (c == '{') {
                i++;
                HBox h = new HBox();
                boolean oldR = roman;
                list(h);
                roman = oldR;
                if (i < s.length() && s.charAt(i) == '}') i++;
                return new Atom(h, ORD);
            }
            if (c == '\\') return command();
            if (c == '^' || c == '_' || c == '}' || c == '$') {
                i++;
                return null;
            }
            i++;
            return charAtom(c);
        }

        Atom charAtom(char c) {
            return charAtom(String.valueOf(c));
        }

        Atom charAtom(String s) {
            char c = s.charAt(0);
            boolean cj = cjk(c);
            boolean it = !roman && !cj && Character.isLetter(c);
            Glyph g = new Glyph(s, em, it, cj, bold);
            return new Atom(g, catOf(c));
        }

        Atom command() {
            i++;
            if (i >= s.length()) return null;
            char c = s.charAt(i);
            if (!Character.isLetter(c)) {
                i++;
                if (c == ' ') return new Atom(new Space(em * 0.30f), ORD);
                if (c == ',') return new Atom(new Space(em * 0.17f), ORD);
                if (c == ';') return new Atom(new Space(em * 0.27f), ORD);
                if (c == ':') return new Atom(new Space(em * 0.20f), ORD);
                if (c == '!') return new Atom(new Space(-em * 0.17f), ORD);
                if (c == '%') return charAtom('%');
                if (c == '&') return charAtom('&');
                if (c == '#') return charAtom('#');
                if (c == '_') return charAtom('_');
                if (c == '{') return new Atom(new Glyph("{", em, false, false, false), OPEN);
                if (c == '}') return new Atom(new Glyph("}", em, false, false, false), CLOSE);
                if (c == '|') return new Atom(new Glyph("|", em, false, false, false), OPEN);
                if (c == '\\') return new Atom(new Space(em * 0.1f), ORD);
                return charAtom(c);
            }
            int st = i;
            while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
            String name = s.substring(st, i);
            return named(name);
        }

        // ---- 具名命令 ----
        Atom named(String n) {
            // --- 结构 ---
            if (n.equals("frac") || n.equals("dfrac") || n.equals("tfrac")) {
                float old = em;
                em = old * 0.82f;
                Box a = arg();
                Box b = arg();
                em = old;
                return new Atom(new Frac(a, b, old), ORD);
            }
            if (n.equals("sqrt")) {
                if (i < s.length() && s.charAt(i) == '[') {
                    int k = s.indexOf(']', i);
                    if (k > 0) i = k + 1;
                }
                return new Atom(new Sqrt(arg(), em), ORD);
            }
            if (n.equals("left")) {
                String open = delim();
                HBox body = new HBox();
                list(body);
                String close = ".";
                if (isRight()) {
                    i += 6;
                    close = delim();
                }
                return new Atom(new Paren(open, body, close, em), ORD);
            }
            if (n.equals("right")) {
                return new Atom(new HBox(), ORD);
            }
            if (n.equals("bar") || n.equals("overline")) {
                return new Atom(new Bar(arg(), em), ORD);
            }
            if (n.equals("mathrm") || n.equals("text") || n.equals("textrm")
                    || n.equals("operatorname")) {
                boolean old = roman;
                roman = true;
                Box b = arg();
                roman = old;
                return new Atom(b, ORD);
            }
            if (n.equals("mathbf") || n.equals("textbf") || n.equals("bm")) {
                boolean oldR = roman, oldB = bold;
                roman = true;
                bold = true;
                Box b = arg();
                roman = oldR;
                bold = oldB;
                return new Atom(b, ORD);
            }
            if (n.equals("mathit")) {
                boolean old = roman;
                roman = false;
                Box b = arg();
                roman = old;
                return new Atom(b, ORD);
            }

            // --- 大算子 ---
            if (n.equals("sum") || n.equals("prod") || n.equals("int") || n.equals("iint")) {
                String ch = n.equals("sum") ? "\u2211" : n.equals("prod") ? "\u220F"
                        : n.equals("iint") ? "\u222C" : "\u222B";
                Glyph g = new Glyph(ch, em * 1.32f, false, false, false);
                g.big = true;
                return new Atom(g, OP);
            }

            // --- 函数名 ---
            String fn = fnName(n);
            if (fn != null) {
                Glyph g = new Glyph(fn, em, false, false, false);
                return new Atom(g, OP);
            }

            // --- 希腊字母 ---
            String gk = greek(n);
            if (gk != null) return charAtom(gk);

            // --- 符号 ---
            String sym = symbol(n);
            if (sym != null) return charAtom(sym);

            if (n.equals("quad")) return new Atom(new Space(em), ORD);
            if (n.equals("qquad")) return new Atom(new Space(em * 2f), ORD);
            if (n.equals("prime")) return charAtom('\u2032');
            if (n.equals("circ")) return charAtom('\u00B0');
            if (n.equals("degree")) return charAtom('\u00B0');

            // 未知命令：把名字原样显示出来，方便一眼看出漏了什么
            return new Atom(new Glyph(n, em * 0.9f, false, false, false), ORD);
        }

        // ---- 参数 ----
        Box arg() {
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == ' ' || c == '\n' || c == '\t' || c == '\r') i++;
                else break;
            }
            if (i >= s.length()) return new HBox();
            if (s.charAt(i) == '{') {
                i++;
                HBox h = new HBox();
                boolean oldR = roman;
                list(h);
                roman = oldR;
                if (i < s.length() && s.charAt(i) == '}') i++;
                return h;
            }
            Atom a = atom();
            return a == null ? new HBox() : a.box;
        }

        // ---- \left \right ----
        boolean isRight() {
            if (!s.startsWith("\\right", i)) return false;
            int k = i + 6;
            return k >= s.length() || !Character.isLetter(s.charAt(k));
        }

        String delim() {
            while (i < s.length() && s.charAt(i) == ' ') i++;
            if (i >= s.length()) return ".";
            char c = s.charAt(i);
            if (c == '\\') {
                i++;
                if (i >= s.length()) return ".";
                if (!Character.isLetter(s.charAt(i))) {
                    char d = s.charAt(i++);
                    if (d == '{') return "{";
                    if (d == '}') return "}";
                    return String.valueOf(d);
                }
                int st = i;
                while (i < s.length() && Character.isLetter(s.charAt(i))) i++;
                String nm = s.substring(st, i);
                if (nm.equals("langle")) return "\u27E8";
                if (nm.equals("rangle")) return "\u27E9";
                if (nm.equals("lvert") || nm.equals("rvert") || nm.equals("vert")) return "|";
                return ".";
            }
            i++;
            return String.valueOf(c);
        }
    }

    // ======================= 字符分类 =======================

    static boolean cjk(char c) {
        return (c >= 0x2E80 && c <= 0x9FFF) || (c >= 0xF900 && c <= 0xFAFF)
                || (c >= 0xFF00 && c <= 0xFFEF) || (c >= 0x3000 && c <= 0x303F);
    }

    static int catOf(char c) {
        if (c == '+' || c == '-' || c == '\u00D7' || c == '\u00B7' || c == '\u00B1'
                || c == '\u2213' || c == '\u00F7' || c == '\u2217') return BIN;
        if (c == '=' || c == '<' || c == '>' || c == '\u2248' || c == '\u2264'
                || c == '\u2265' || c == '\u2260' || c == '\u2261' || c == '\u2192') return REL;
        if (c == ',' || c == ';') return PUNCT;
        if (c == '(' || c == '[' || c == '|') return OPEN;
        if (c == ')' || c == ']') return CLOSE;
        return ORD;
    }

    static String fnName(String n) {
        if (n.length() < 2) return null;
        if (n.equals("sin") || n.equals("cos") || n.equals("tan") || n.equals("cot")
                || n.equals("sec") || n.equals("csc") || n.equals("arcsin")
                || n.equals("arccos") || n.equals("arctan") || n.equals("sinh")
                || n.equals("cosh") || n.equals("tanh")) return n;
        if (n.equals("lg") || n.equals("ln") || n.equals("log") || n.equals("exp")) return n;
        if (n.equals("max") || n.equals("min") || n.equals("lim") || n.equals("det")) return n;
        return null;
    }

    static String greek(String n) {
        if (n.equals("alpha")) return "\u03B1";
        if (n.equals("beta")) return "\u03B2";
        if (n.equals("gamma")) return "\u03B3";
        if (n.equals("Gamma")) return "\u0393";
        if (n.equals("delta")) return "\u03B4";
        if (n.equals("Delta")) return "\u0394";
        if (n.equals("epsilon")) return "\u03B5";
        if (n.equals("varepsilon")) return "\u03B5";
        if (n.equals("zeta")) return "\u03B6";
        if (n.equals("eta")) return "\u03B7";
        if (n.equals("theta")) return "\u03B8";
        if (n.equals("Theta")) return "\u0398";
        if (n.equals("iota")) return "\u03B9";
        if (n.equals("kappa")) return "\u03BA";
        if (n.equals("lambda")) return "\u03BB";
        if (n.equals("Lambda")) return "\u039B";
        if (n.equals("mu")) return "\u03BC";
        if (n.equals("nu")) return "\u03BD";
        if (n.equals("xi")) return "\u03BE";
        if (n.equals("pi")) return "\u03C0";
        if (n.equals("Pi")) return "\u03A0";
        if (n.equals("rho")) return "\u03C1";
        if (n.equals("sigma")) return "\u03C3";
        if (n.equals("Sigma")) return "\u03A3";
        if (n.equals("tau")) return "\u03C4";
        if (n.equals("phi")) return "\u03C6";
        if (n.equals("varphi")) return "\u03C6";
        if (n.equals("Phi")) return "\u03A6";
        if (n.equals("chi")) return "\u03C7";
        if (n.equals("psi")) return "\u03C8";
        if (n.equals("Psi")) return "\u03A8";
        if (n.equals("omega")) return "\u03C9";
        if (n.equals("Omega")) return "\u03A9";
        return null;
    }

    static String symbol(String n) {
        if (n.equals("times")) return "\u00D7";
        if (n.equals("cdot")) return "\u00B7";
        if (n.equals("pm")) return "\u00B1";
        if (n.equals("mp")) return "\u2213";
        if (n.equals("div")) return "\u00F7";
        if (n.equals("ast")) return "\u2217";
        if (n.equals("approx")) return "\u2248";
        if (n.equals("neq")) return "\u2260";
        if (n.equals("le") || n.equals("leq")) return "\u2264";
        if (n.equals("ge") || n.equals("geq")) return "\u2265";
        if (n.equals("ll")) return "\u226A";
        if (n.equals("gg")) return "\u226B";
        if (n.equals("to") || n.equals("rightarrow")) return "\u2192";
        if (n.equals("leftarrow")) return "\u2190";
        if (n.equals("Rightarrow")) return "\u21D2";
        if (n.equals("infty")) return "\u221E";
        if (n.equals("partial")) return "\u2202";
        if (n.equals("nabla")) return "\u2207";
        if (n.equals("angle")) return "\u2220";
        if (n.equals("perp")) return "\u22A5";
        if (n.equals("parallel")) return "\u2225";
        if (n.equals("ldots") || n.equals("dots")) return "\u2026";
        if (n.equals("cdots")) return "\u22EF";
        if (n.equals("in")) return "\u2208";
        if (n.equals("propto")) return "\u221D";
        return null;
    }
}
