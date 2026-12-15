package dev.jumaoqaq.toolbox.app;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 实验数据的轻量异常检查：只提示“可能填错/可能不适用”的情况，不阻止计算。
 * 每条提示都尽量给用户一个可执行的检查方向，避免只报“数据异常”。
 */
final class LabWarn {

    private LabWarn() {
    }

    static List<String> check(ExpDef def, ExpDef.In in, ExpDef.Res res) {
        List<String> out = new ArrayList<String>();

        // 1) 结果计算失败 / 非有限值
        for (Map.Entry<String, String> e : res.vals.entrySet()) {
            String v = e.getValue();
            if (v != null && (v.contains("NaN") || v.contains("Infinity") || v.contains("计算出错"))) {
                out.add("有一项结果没有算出来，通常是某个输入为 0、为空或单位填错。");
                break;
            }
        }
        if (res.fin != null && (res.fin.contains("NaN") || res.fin.contains("Infinity")
                || res.fin.contains("计算出错"))) {
            String msg = "最终结果没有算出来，请检查关键输入是否漏填或为 0。";
            if (!out.contains(msg)) out.add(msg);
        }

        // 2) 数量级异常（不拦 1e9 以内的正常大数，比如大气压 101325）
        for (Map.Entry<String, Double> e : in.v.entrySet()) {
            double v = e.getValue() == null ? Double.NaN : e.getValue().doubleValue();
            if (Double.isNaN(v) || Double.isInfinite(v)) continue;
            if (Math.abs(v) > 1e9) {
                out.add("输入里有超过 10⁹ 的数，确认一下是不是单位或小数点填错了。");
                break;
            }
        }

        // 3) 实验专属的“常见填反/漏填”
        if ("thermal".equals(def.id)) {
            double t1 = in.d("T_T1"), t2 = in.d("T_T2");
            if (ok(t1) && ok(t2) && t1 <= t2) {
                out.add("上板电压 T₁ 通常应高于下板电压 T₂，现在看起来填反了。");
            }
            int n = 0;
            double first = Double.NaN, last = Double.NaN;
            for (int i = 1; i <= 40; i++) {
                double v = in.d("T_ct" + i);
                if (!ok(v)) continue;
                if (Double.isNaN(first)) first = v;
                last = v;
                n++;
            }
            if (n >= 5 && last > first) {
                out.add("冷却过程温度整体在上升，检查一下是不是把升温数据填进来了。");
            }
            if (n > 0 && n < 5) {
                out.add("有效冷却数据少于 5 个，拟合结果会不太稳，建议至少填 5 个点。");
            }
        }

        if ("millikan".equals(def.id)) {
            String cnt = res.vals.get("m_cnt");
            if (cnt != null && "1".equals(cnt.trim())) {
                out.add("目前只有 1 个有效油滴，多测几颗再取平均会更稳。");
            }
        }

        if ("labview".equals(def.id)) {
            double f0 = in.d("LV_F0");
            double first = in.d("LV_m1");
            if (ok(f0) && ok(first) && Math.abs(first - f0) > Math.max(0.5, Math.abs(f0) * 0.2)) {
                out.add("零点读数与第 1 个测量值差距较大，确认零点是否在空载时读取。");
            }
        }

        // 4) 相对误差类结果过大，给一个温和提醒
        String[] errKeys = {"t_err", "m_E", "lv_err"};
        for (int i = 0; i < errKeys.length; i++) {
            String key = errKeys[i];
            String v = res.vals.get(key);
            double pct = percent(v);
            if (!Double.isNaN(pct) && Math.abs(pct) > 20) {
                out.add("相对误差超过 20%，先核对单位、零点和数据顺序，再判断结果是否可用。");
                break;
            }
        }

        return out;
    }

    private static boolean ok(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v) && v > 0;
    }

    /** 从 "12.3 %" / "E = 12.3%" 里提取百分数。 */
    private static double percent(String s) {
        if (s == null || s.length() == 0) return Double.NaN;
        String t = s.replace('％', '%');
        int p = t.indexOf('%');
        if (p < 0) return Double.NaN;
        int i = p - 1;
        while (i >= 0 && (Character.isDigit(t.charAt(i)) || t.charAt(i) == '.'
                || t.charAt(i) == '-' || t.charAt(i) == '+' || t.charAt(i) == ' ')) {
            i--;
        }
        String num = t.substring(i + 1, p).trim();
        try {
            return Double.parseDouble(num);
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    static String shortText(List<String> list) {
        if (list == null || list.isEmpty()) return "";
        if (list.size() == 1) return list.get(0);
        return list.get(0) + "（另有 " + (list.size() - 1) + " 条提醒）";
    }

    static String allText(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append("• ").append(list.get(i));
        }
        return sb.toString();
    }
}
