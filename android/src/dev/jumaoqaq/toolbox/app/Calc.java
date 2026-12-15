package dev.jumaoqaq.toolbox.app;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/** 数值工具，尽量对齐网页里 JS 的输出格式。 */
public class Calc {

    /** 去掉多余的 0，等价于 JS 的 Number.toString()。 */
    public static String num(double v) {
        if (Double.isNaN(v)) return "NaN";
        if (Double.isInfinite(v)) return v > 0 ? "Infinity" : "-Infinity";
        if (v == 0d) return "0";
        double abs = Math.abs(v);
        // JS 对 |x| >= 1e21 或 < 1e-6 用指数写法
        if (abs >= 1e21 || abs < 1e-6) {
            String s = Double.toString(abs);
            int e = s.indexOf('E');
            if (e < 0) return (v < 0 ? "-" : "") + s;
            String mant = s.substring(0, e);
            if (mant.endsWith(".0")) mant = mant.substring(0, mant.length() - 2);
            int exp = Integer.parseInt(s.substring(e + 1));
            return (v < 0 ? "-" : "") + mant + "e" + (exp >= 0 ? "+" : "-") + Math.abs(exp);
        }
        BigDecimal b = BigDecimal.valueOf(v).stripTrailingZeros();
        return b.toPlainString();
    }

    /** JS: String(parseFloat(v.toFixed(6))) */
    public static String trim6(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "-";
        return num(new BigDecimal(v).setScale(6, RoundingMode.HALF_UP).doubleValue());
    }

    /**
     * JS: v.toFixed(dec)。
     * 必须按 double 的<b>精确十进制值</b>四舍五入，否则 2.675 会被 format 成 2.68，
     * 而 JS 给的是 2.67（2.675 实际是 2.67499999...）。
     */
    public static String fixed(double v, int dec) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "-";
        if (Math.abs(v) >= 1e21) return num(v);
        try {
            return new BigDecimal(v).setScale(dec, RoundingMode.HALF_UP).toPlainString();
        } catch (Exception e) {
            return String.format(Locale.US, "%." + dec + "f", v);
        }
    }

    /**
     * 修约不确定度：U 取 1 位有效数字，首位是 1 或 2 时取 2 位。
     * 返回 {修约后的值, 小数位数}
     */
    public static double[] roundU(double u) {
        if (Double.isNaN(u) || Double.isInfinite(u) || u <= 0) return new double[]{u, 0};
        double e = Math.floor(Math.log10(u));
        double f = Math.floor(u / Math.pow(10, e) + 1e-9);
        int sig = (f == 1 || f == 2) ? 2 : 1;
        double step = Math.pow(10, e - (sig - 1));
        double v = Math.round(u / step) * step;
        int dec = (int) Math.max(0, -(e - (sig - 1)));
        return new double[]{v, Math.min(dec, 10)};
    }

    /** JS: roundValue(val) —— 结果位数随首位决定，返回字符串。 */
    public static String roundValue(double val) {
        if (val == 0) return "0";
        double abs = Math.abs(val);
        int order = (int) Math.floor(Math.log10(abs));
        long firstDigit = (long) Math.floor(abs / Math.pow(10, order));
        int decimals = (firstDigit == 1 || firstDigit == 2) ? 1 : 0;
        int targetPower = order - decimals;
        double factor = Math.pow(10, -targetPower);
        double r = Math.round(val * factor) / factor;
        return num(r);
    }

    /** JS: dwTrimZeros —— 去掉小数末尾多余的 0。 */
    public static String trimZeros(String s) {
        if (s == null) return "";
        return s.replaceAll("(\\d+\\.\\d*?)0+(?=\\D|$)", "$1")
                .replaceAll("(\\d)\\.(?=\\D|$)", "$1");
    }

    public static double parse(String s) {
        if (s == null) return Double.NaN;
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    public static double or(double v, double fallback) {
        return Double.isNaN(v) ? fallback : v;
    }

    /**
     * 惠斯通电桥的 ΔR₀：逐位按仪器误差限累加，再加残余误差。
     * 返回过程文本（末行含结果）。
     */
    public static String deltaR0Proc(double R, double b) {
        if (Double.isNaN(R) || R <= 0) return "";
        String str = String.format(Locale.US, "%.1f", R);
        String[] parts = str.split("\\.");
        String intPart = parts[0];
        String decPart = parts.length > 1 ? parts[1] : "0";

        double s = 0;
        int m = 0;
        StringBuilder proc = new StringBuilder();

        int dec = (int) parse(decPart);
        if (decPart.length() > 0 && !decPart.equals("0")) {
            double v = dec * 0.005;
            s += v;
            m++;
            proc.append("十分位 ").append(dec).append(" × 0.005 = ").append(fixed(v, 4)).append("\n");
        }

        int len = intPart.length();
        double[] weights = {1, 10, 100, 1000, 10000};
        double[] rates = {0.005, 0.002, 0.001, 0.001, 0.001};
        String[] names = {"个位", "十位", "百位", "千位", "万位"};
        for (int i = 0; i < 5; i++) {
            int idx = len - 1 - i;
            if (idx < 0) break;
            char ch = intPart.charAt(idx);
            if (ch == '0') continue;
            int d = ch - '0';
            double v = d * weights[i] * rates[i];
            s += v;
            m++;
            proc.append(names[i]).append(" ").append((int) (d * weights[i]))
                    .append(" × ").append(rates[i]).append(" = ").append(fixed(v, 4)).append("\n");
        }
        if (m == 0) m = 1;
        double res = s + m * b;
        proc.append("残余误差: ").append(m).append(" × ").append(num(b))
                .append(" = ").append(fixed(m * b, 4)).append("\n");
        proc.append("ΔR₀ = 基础误差和 + 残余误差 = ").append(fixed(res, 4)).append(" Ω");
        return proc.toString();
    }

    /** 同 deltaR0Proc，只取数值。 */
    public static double deltaR0Val(double R, double b) {
        if (Double.isNaN(R) || R <= 0) return 0;
        String str = String.format(Locale.US, "%.1f", R);
        String[] parts = str.split("\\.");
        String intPart = parts[0];
        String decPart = parts.length > 1 ? parts[1] : "0";

        double s = 0;
        int m = 0;
        int dec = (int) parse(decPart);
        if (decPart.length() > 0 && !decPart.equals("0")) {
            s += dec * 0.005;
            m++;
        }
        int len = intPart.length();
        double[] weights = {1, 10, 100, 1000, 10000};
        double[] rates = {0.005, 0.002, 0.001, 0.001, 0.001};
        for (int i = 0; i < 5; i++) {
            int idx = len - 1 - i;
            if (idx < 0) break;
            char ch = intPart.charAt(idx);
            if (ch == '0') continue;
            s += (ch - '0') * weights[i] * rates[i];
            m++;
        }
        if (m == 0) m = 1;
        return s + m * b;
    }
}
