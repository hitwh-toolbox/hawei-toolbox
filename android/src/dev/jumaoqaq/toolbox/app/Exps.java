package dev.jumaoqaq.toolbox.app;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * 15 个大物实验的计算定义。
 * 每个实验只描述输入字段、输出项和算法，界面由 {@link ExpPage} 统一渲染。
 * 公式与 lab.html 中的 calcXxx() 一一对应，数值逐位对齐。
 */
public class Exps {

    /** 惠斯通电桥四档倍率的参考值（Ω），必须先于 ALL 的静态初始化完成赋值。 */
    private static final int[] WS_REF = {510, 820, 3000, 51000};

    public static final List<ExpDef> ALL = new ArrayList<ExpDef>();

    static {
        ALL.add(wheatstone());
        ALL.add(youngs());
        ALL.add(thermal());
        ALL.add(millikan());
        ALL.add(galvanometer());
        ALL.add(photoresistor());
        ALL.add(rlc());
        ALL.add(electron());
        ALL.add(dynamics());
        ALL.add(stringWave());
        ALL.add(inertia());
        ALL.add(sound());
        ALL.add(grating());
        ALL.add(magnetic());
        ALL.add(labview());
    }

    public static ExpDef byId(String id) {
        for (int i = 0; i < ALL.size(); i++) {
            if (ALL.get(i).id.equals(id)) return ALL.get(i);
        }
        return null;
    }

    public static List<String> categories() {
        List<String> cs = new ArrayList<String>();
        for (int i = 0; i < ALL.size(); i++) {
            String c = ALL.get(i).category;
            if (!cs.contains(c)) cs.add(c);
        }
        return cs;
    }

    public static List<ExpDef> inCategory(String cat) {
        List<ExpDef> r = new ArrayList<ExpDef>();
        for (int i = 0; i < ALL.size(); i++) {
            if (ALL.get(i).category.equals(cat)) r.add(ALL.get(i));
        }
        return r;
    }

    // ---------------- 数值小工具 ----------------

    static String f(double v, int d) {
        return Calc.fixed(v, d);
    }

    static String num(double v) {
        return Calc.num(v);
    }

    static boolean ok(double v) {
        return !Double.isNaN(v) && v > 0;
    }

    /**
     * JS: v.toExponential(n)。
     * 按精确十进制值保留 n+1 位有效数字，指数去掉前导 0（1.234e+5 而不是 1.234e+05）。
     */
    static String ex(double v, int n) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "-";
        if (v == 0) {
            StringBuilder z = new StringBuilder("0");
            if (n > 0) {
                z.append('.');
                for (int i = 0; i < n; i++) z.append('0');
            }
            return z + "e+0";
        }
        BigDecimal bd = new BigDecimal(v);
        BigDecimal r = bd.round(new MathContext(n + 1, RoundingMode.HALF_UP));
        int exp = r.precision() - r.scale() - 1;
        BigDecimal mant = r.movePointLeft(exp).setScale(n, RoundingMode.HALF_UP);
        return mant.toPlainString() + "e" + (exp >= 0 ? "+" : "-") + Math.abs(exp);
    }

    /** 科学计数法写成 LaTeX：1.685e+11 → 1.685\times10^{11}。 */
    static String sciTex(double v) {
        return sciTex(v, 3);
    }

    static String sciTex(double v, int n) {
        String s = ex(v, n);
        int i = s.indexOf('e');
        if (i < 0) return s;
        return s.substring(0, i) + "\\times10^{" + s.substring(i + 1) + "}";
    }

    /** y = a + bx 最小二乘，返回 {a, b, r, n}；点数不足返回 null。 */
    static double[] linFit(double[] xs, double[] ys) {
        int n = xs.length;
        if (n < 2) return null;
        double sx = 0, sy = 0, sxy = 0, sxx = 0, syy = 0;
        for (int i = 0; i < n; i++) {
            sx += xs[i];
            sy += ys[i];
            sxy += xs[i] * ys[i];
            sxx += xs[i] * xs[i];
            syy += ys[i] * ys[i];
        }
        double den = n * sxx - sx * sx;
        if (den == 0) return null;
        double b = (n * sxy - sx * sy) / den;
        double a = (sy - b * sx) / n;
        double rd = Math.sqrt((n * sxx - sx * sx) * (n * syy - sy * sy));
        double r = rd > 0 ? (n * sxy - sx * sy) / rd : Double.NaN;
        return new double[]{a, b, r, n};
    }

    static double mean(List<Double> a) {
        if (a.isEmpty()) return Double.NaN;
        double s = 0;
        for (int i = 0; i < a.size(); i++) s += a.get(i);
        return s / a.size();
    }

    /** roundValue 结果字符串的小数位数。 */
    private static int decOf(String s) {
        int p = s.indexOf('.');
        return p < 0 ? 0 : s.length() - p - 1;
    }

    // =====================================================================
    // 1. 惠斯通电桥测电阻
    // =====================================================================


    private static ExpDef wheatstone() {
        ExpDef d = new ExpDef("wheatstone", "惠斯通电桥测电阻", "电磁学");
        d.note = "每组先测第一次平衡（R₀、ΔR、ΔI、I_m），再把 R₀ 与 Rₓ 对调测第二次"
                + "（R₀′、ΔR′、ΔI′、I_m′）；$R_x=\\sqrt{R_0R_0^{\\prime}}$。\n"
                + "ΔR₀ 按逐位仪器误差限累加后加残余误差；E_R 由四个分量合成。";
        d.fin("各组测量结果");

        d.group("系统参数", 1).f("W_b", "残差系数 b (Ω)", "0.03");

        String[] lab = {"R₀ (Ω)", "ΔR₀ (Ω)", "ΔI₀ (μA)", "Im₀ (μA)",
                "R₀′ (Ω)", "ΔR₀′ (Ω)", "ΔI₀′ (μA)", "Im₀′ (μA)"};
        String[] key = {"R0", "dR0", "dI0", "Im0", "R0p", "dR0p", "dI0p", "Im0p"};
        String[][] defs = {
                {"525.3", "5", "6.41", "0.01", "494.5", "5", "6.8", "0.01"},
                {"840.9", "5", "2.78", "0.01", "792.3", "5", "3.01", "0.01"},
                {"3053", "10", "0.43", "0.01", "2869", "10", "0.52", "0.01"},
                {"52211", "200", "0.166", "0.001", "49049", "200", "0.36", "0.001"}};

        for (int g = 0; g < 4; g++) {
            ExpDef.Group gr = d.group("第 " + (g + 1) + " 组 · 参考 " + WS_REF[g] + " Ω", 2);
            for (int k = 0; k < 8; k++) gr.f("W" + (g + 1) + "_" + key[k], lab[k], defs[g][k]);
        }
        for (int g = 0; g < 4; g++) d.out("w" + (g + 1), "参考 " + WS_REF[g] + " Ω");

        d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double b = in.d("W_b", 0.03);
                StringBuilder fin = new StringBuilder();
                int cnt = 0;
                for (int g = 1; g <= 4; g++) {
                    double R0 = in.d("W" + g + "_R0");
                    double dR0 = in.d("W" + g + "_dR0");
                    double dI0 = in.d("W" + g + "_dI0");
                    double Im0 = in.d("W" + g + "_Im0");
                    double R0p = in.d("W" + g + "_R0p");
                    double dR0p = in.d("W" + g + "_dR0p");
                    double dI0p = in.d("W" + g + "_dI0p");
                    double Im0p = in.d("W" + g + "_Im0p");

                    if (!(ok(R0) && ok(R0p) && ok(dR0) && ok(dR0p) && ok(dI0) && ok(dI0p))) {
                        o.v("w" + g, "数据不完整");
                        o.p("w" + g, "需要 R₀、R₀′、ΔR₀、ΔR₀′、ΔI₀、ΔI₀′ 全部填写。");
                        continue;
                    }
                    double rA = Calc.deltaR0Val(R0, b);
                    double rB = Calc.deltaR0Val(R0p, b);
                    double S = dI0 * R0 / dR0;
                    double Sp = dI0p * R0p / dR0p;
                    double imm = Double.isNaN(Im0) ? 0 : Im0;
                    double immp = Double.isNaN(Im0p) ? 0 : Im0p;

                    double sumSq = Math.pow(rA / (Math.sqrt(3) * R0), 2)
                            + Math.pow(rB / (Math.sqrt(3) * R0p), 2)
                            + Math.pow(imm / S, 2) + Math.pow(immp / Sp, 2);
                    double ER = 0.5 * Math.sqrt(sumSq);
                    double Rx = Math.sqrt(R0 * R0p);
                    double UR = Rx * ER;
                    String us = Calc.roundValue(UR);
                    int dec = decOf(us);

                    o.v("w" + g, "(" + f(Rx, dec) + " ± " + us + ") Ω");
                    o.p("w" + g,
                            "$\\textbf{◆ 参考 " + WS_REF[g - 1] + " Ω}$\n"
                                    + "ΔR₀：\n" + Calc.deltaR0Proc(R0, b) + "\n"
                                    + "ΔR₀′：\n" + Calc.deltaR0Proc(R0p, b) + "\n"
                                    + "$S=\\frac{\\Delta I\\cdot R_0}{\\Delta R}=\\frac{" + num(dI0)
                                    + "\\times" + num(R0) + "}{" + num(dR0) + "}=" + f(S, 2)
                                    + "\\ \\mathrm{\\mu A/\\Omega}$\n"
                                    + "$S^{\\prime}=\\frac{\\Delta I^{\\prime}\\cdot R_0^{\\prime}}"
                                    + "{\\Delta R^{\\prime}}=\\frac{" + num(dI0p) + "\\times" + num(R0p)
                                    + "}{" + num(dR0p) + "}=" + f(Sp, 2) + "\\ \\mathrm{\\mu A/\\Omega}$\n"
                                    + "$E_R=\\frac{1}{2}\\sqrt{\\left(\\frac{\\Delta R_0}{\\sqrt{3}R_0}\\right)^2"
                                    + "+\\left(\\frac{\\Delta R_0^{\\prime}}{\\sqrt{3}R_0^{\\prime}}\\right)^2"
                                    + "+\\left(\\frac{I_m}{S}\\right)^2+\\left(\\frac{I_m^{\\prime}}{S^{\\prime}}\\right)^2}$\n"
                                    + "$=" + f(ER * 100, 4) + "\\%$\n"
                                    + "$R_x=\\sqrt{R_0R_0^{\\prime}}=\\sqrt{" + num(R0) + "\\times"
                                    + num(R0p) + "}=" + f(Rx, 2) + "\\ \\Omega$\n"
                                    + "$U_R=R_xE_R=" + f(UR, 4) + "\\ \\Omega$ → 修约 $" + us
                                    + "\\ \\Omega$\n"
                                    + "结果：$R_x=(" + f(Rx, dec) + "\\pm" + us + ")\\ \\Omega$");

                    if (cnt > 0) fin.append("；");
                    fin.append(WS_REF[g - 1]).append(" Ω → (").append(f(Rx, dec)).append(" ± ")
                            .append(us).append(") Ω");
                    cnt++;
                }
                o.fin = cnt == 0 ? "等待输入..." : fin.toString();
            }
        };
        return d;
    }

    // =====================================================================
    // 2. 拉伸法测杨氏模量
    // =====================================================================

    private static ExpDef youngs() {
        ExpDef d = new ExpDef("youngs", "拉伸法测杨氏模量", "力学");
        d.note = "光杠杆法：逐差求 Δx，再合成 Y 的相对不确定度。钢丝直径 d = 6 次读数的平均值减零差 d₀。";
        d.fin("杨氏模量 Y");

        d.group("固定参数", 1)
                .f("Y_L", "L 钢丝原长 (m)", "0.7995")
                .f("Y_D", "D 镜面到标尺距离 (m)", "3.5165")
                .f("Y_b", "b 光杠杆臂长 (m)", "0.0553")
                .f("Y_dz", "螺旋测微器零差 d₀ (mm)", "0.007");

        ExpDef.Group gd = d.group("钢丝直径 d (mm，6 次)", 3);
        String[] dd = {"0.598", "0.585", "0.6", "0.611", "0.596", "0.592"};
        for (int i = 1; i <= 6; i++) gd.f("Y_d" + i, "d" + i, dd[i - 1]);

        ExpDef.Group gn = d.group("标尺读数 (mm，1~6 kg 各 2 次)", 2);
        String[][] nd = {
                {"168.7", "169.6"}, {"191.2", "193.2"}, {"212.5", "213.3"},
                {"232.9", "234.1"}, {"253.8", "254.2"}, {"272.2", "272.8"}};
        for (int i = 1; i <= 6; i++) {
            gn.f("Y_n" + i + "_1", i + "kg 第一次", nd[i - 1][0]);
            gn.f("Y_n" + i + "_2", i + "kg 第二次", nd[i - 1][1]);
        }

        d.out("y_d", "1. 钢丝直径 d");
        d.out("y_dx", "2. 长度变化 Δx");
        d.out("y_single", "3. 单次测量量");
        d.out("y_Y", "4. 杨氏模量 Y");
        d.out("y_er", "5. E_Y 与 U_Y");

                ExpDef.ChartDef yc = d.chart("载荷-伸长 拟合", "砝码质量 m (kg)", "标尺读数 x (mm)");
        yc.add("实测");
        yc.add("拟合直线");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                double[] xs = {1, 2, 3, 4, 5, 6};
                double[] ys = new double[6];
                for (int k = 6; k >= 1; k--) {
                    ys[k - 1] = (in.d("Y_n" + k + "_1") + in.d("Y_n" + k + "_2")) / 2.0;
                }
                double sx = 0, sy = 0, sxx = 0, sxy = 0;
                int n = 0;
                for (int k = 0; k < 6; k++) {
                    sx += xs[k]; sy += ys[k];
                    sxx += xs[k] * xs[k]; sxy += xs[k] * ys[k];
                    n++;
                }
                double b = (n * sxy - sx * sy) / (n * sxx - sx * sx);
                double a = (sy - b * sx) / n;
                for (int k = 0; k < 6; k++) {
                    d.charts.get(0).series.get(0).p(xs[k], ys[k]);
                }
                d.charts.get(0).series.get(1).p(1, a + b * 1);
                d.charts.get(0).series.get(1).p(6, a + b * 6);
            }
        };
d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double L = in.d("Y_L"), D = in.d("Y_D"), b = in.d("Y_b"), dz = in.d("Y_dz");
                double[] dv = new double[6];
                double[][] xr = new double[6][2];
                boolean bad = !(L > 0 && D > 0 && b > 0);
                for (int i = 0; i < 6; i++) {
                    dv[i] = in.d("Y_d" + (i + 1));
                    xr[i][0] = in.d("Y_n" + (i + 1) + "_1");
                    xr[i][1] = in.d("Y_n" + (i + 1) + "_2");
                    if (!(dv[i] > 0) || !(xr[i][0] > 0) || !(xr[i][1] > 0)) bad = true;
                }
                if (bad) {
                    o.fin = "请填完所有参数与读数";
                    return;
                }

                double dSum = 0;
                for (int i = 0; i < 6; i++) dSum += dv[i];
                double dBar = dSum / 6 - dz;
                double dSq = 0;
                for (int i = 0; i < 6; i++) dSq += Math.pow(dv[i] - dSum / 6, 2);
                double dUA = Math.sqrt(dSq / (6 * 5));
                double dUB = 0.005 / Math.sqrt(3);
                double dU = Math.sqrt(dUA * dUA + dUB * dUB);

                o.v("y_d", "= " + f(dBar, 4) + " ± " + f(dU, 4) + " mm");
                o.p("y_d", "$\\bar d=\\frac{\\sum d_i}{6}-d_0=\\frac{" + f(dSum, 4) + "}{6}"
                        + (dz >= 0 ? "-" : "+") + num(Math.abs(dz)) + "=" + f(dBar, 4) + "\\ \\mathrm{mm}$\n"
                        + "$U_A=" + f(dUA, 4) + "\\ \\mathrm{mm}$\n"
                        + "$U_B=\\frac{0.005}{\\sqrt{3}}=" + f(dUB, 4) + "\\ \\mathrm{mm}$\n"
                        + "$U_d=\\sqrt{U_A^2+U_B^2}=" + f(dU, 4) + "\\ \\mathrm{mm}$");

                double[] xAvg = new double[6];
                for (int i = 0; i < 6; i++) xAvg[i] = (xr[i][0] + xr[i][1]) / 2;
                double dx1 = xAvg[3] - xAvg[0];
                double dx2 = xAvg[4] - xAvg[1];
                double dx3 = xAvg[5] - xAvg[2];
                double dxBar = (dx1 + dx2 + dx3) / 3;
                double dxSq = Math.pow(dx1 - dxBar, 2) + Math.pow(dx2 - dxBar, 2) + Math.pow(dx3 - dxBar, 2);
                double dxUA = Math.sqrt(dxSq / (3 * 2));
                double dxUB = 0.5 / Math.sqrt(3);
                double dxU = Math.sqrt(dxUA * dxUA + dxUB * dxUB);

                o.v("y_dx", "= " + f(dxBar, 2) + " ± " + f(dxU, 3) + " mm");
                StringBuilder px = new StringBuilder("各组平均（mm）：");
                for (int i = 0; i < 6; i++) {
                    if (i > 0) px.append(", ");
                    px.append(f(xAvg[i], 1));
                }
                px.append("\n$\\Delta x_1=x_3-x_0=").append(f(dx1, 2)).append("\\ \\mathrm{mm}$\n")
                        .append("$\\Delta x_2=x_4-x_1=").append(f(dx2, 2)).append("\\ \\mathrm{mm}$\n")
                        .append("$\\Delta x_3=x_5-x_2=").append(f(dx3, 2)).append("\\ \\mathrm{mm}$\n")
                        .append("$\\overline{\\Delta x}=\\frac{\\Delta x_1+\\Delta x_2+\\Delta x_3}{3}=")
                        .append(f(dxBar, 2)).append("\\ \\mathrm{mm}$\n")
                        .append("$U_A=").append(f(dxUA, 4)).append("\\ \\mathrm{mm}$\n")
                        .append("$U_B=\\frac{0.5}{\\sqrt{3}}=").append(f(dxUB, 4)).append("\\ \\mathrm{mm}$\n")
                        .append("$U_{\\Delta x}=\\sqrt{U_A^2+U_B^2}=").append(f(dxU, 3)).append("\\ \\mathrm{mm}$");
                o.p("y_dx", px.toString());

                double U_D = 0.005, U_L = 0.005, U_b = 0.00002 / Math.sqrt(3);
                o.v("y_single", "D = " + num(D) + "±0.005 m，L = " + num(L) + "±0.005 m，b = " + num(b) + "±" + f(U_b, 7) + " m");
                o.p("y_single", "$D=" + num(D) + "\\pm0.005\\ \\mathrm{m}$\n"
                        + "$L=" + num(L) + "\\pm0.005\\ \\mathrm{m}$\n"
                        + "$b=" + num(b) + "\\pm" + f(U_b, 6) + "\\ \\mathrm{m}$");

                double dm = dBar / 1000, dxm = dxBar / 1000;
                double m = 3, g = 9.7988;
                double Y = (8 * m * g * L * D) / (Math.PI * dm * dm * b * dxm);
                o.v("y_Y", "= " + ex(Y, 3) + " N/m²");
                o.p("y_Y", "$Y=\\frac{8mgLD}{\\pi d^2b\\Delta x}"
                        + "=\\frac{8\\times3\\times9.7988\\times" + num(L) + "\\times" + num(D) + "}"
                        + "{\\pi\\times" + num(dm) + "^2\\times" + num(b) + "\\times" + num(dxm) + "}"
                        + "=" + sciTex(Y) + "\\ \\mathrm{N/m^2}$");

                double relD = U_D / D, relL = U_L / L, relb = U_b / b;
                double reld = 2 * (dU / dBar), reldx = dxU / dxBar;
                double EY = Math.sqrt(relD * relD + relL * relL + relb * relb + reld * reld + reldx * reldx);
                double UY = Y * EY;
                o.v("y_er", "E_Y = " + f(EY * 100, 2) + " %，U_Y = " + ex(UY, 3) + " N/m²");
                o.p("y_er", "$E_Y=\\sqrt{\\left(\\frac{U_D}{D}\\right)^2+\\left(\\frac{U_L}{L}\\right)^2"
                        + "+\\left(\\frac{U_b}{b}\\right)^2+\\left(\\frac{2U_d}{\\bar d}\\right)^2"
                        + "+\\left(\\frac{U_{\\Delta x}}{\\overline{\\Delta x}}\\right)^2}"
                        + "=" + f(EY * 100, 2) + "\\%$"
                        + "\n$U_Y=Y\\cdot E_Y=" + sciTex(Y) + "\\times" + f(EY * 100, 2) + "\\%="
                        + sciTex(UY) + "\\ \\mathrm{N/m^2}$");

                o.fin = "Y = (" + ex(Y, 3) + " ± " + ex(UY, 2) + ") N/m²";
            }
        };
        return d;
    }

    // =====================================================================
    // 3. 导热系数
    // =====================================================================

    private static ExpDef thermal() {
        ExpDef d = new ExpDef("thermal", "导热系数的测定", "热学");
        d.note = "拟合方程 $T_2=a+bt$（数据点每 20 s 一个，斜率 $b$ 即冷却速率 "
                + "$\\frac{dT}{dt}$）。\n冷却曲线线性拟合求 dT/dt，再代入圆盘导热公式。";
        d.fin("导热系数 λ");

        d.group("系统参数", 1)
                .f("T_c", "铜比热容 c (J/kg·K)", "385")
                .f("T_std", "标准导热系数 λ标", "0.23");

        d.group("尺寸与仪器参数", 1)
                .f("T_R", "样品半径 R (mm)", "64.71")
                .f("T_h", "样品厚度 h (mm)", "7.7")
                .f("T_Rp", "下铜板半径 R_P (mm)", "64.98")
                .f("T_hp", "下铜板厚度 h_P (mm)", "7.42")
                .f("T_m", "下铜板质量 m (g)", "824");

        d.group("稳态电压", 1)
                .f("T_T1", "上板电压 T₁ (mV)", "4.03")
                .f("T_T2", "下板电压 T₂ (mV)", "3.38");

        double[] ct = {3.88, 3.81, 3.75, 3.70, 3.64, 3.59, 3.53, 3.48, 3.43, 3.39,
                3.34, 3.29, 3.24, 3.20, 3.16, 3.12, 3.08, 3.04, 3.00, 2.96, 2.92, 2.88, 2.85, 2.81, 2.78};
        ExpDef.Group gc = d.group("冷却过程 T₂ (mV，每 20 s 一点，可留空)", 3);
        gc.dynamic = true;         // 与网页端一致的 +/- 增减
        gc.dynDefault = 25;
        gc.dynMin = 2;
        gc.dynMax = 40;
        for (int i = 1; i <= 40; i++) gc.f("T_ct" + i, ((i - 1) * 20) + "s", i <= ct.length ? num(ct[i - 1]) : "");

        d.out("t_dTdt", "1. 冷却速率 dT/dt");
        d.out("t_lam", "2. 导热系数 λ");
        d.out("t_err", "3. 相对误差 δ");

                ExpDef.ChartDef tc = d.chart("冷却曲线（每 20 s 一点）", "时间 t (s)", "温度 T (℃)");
        tc.add("实测");
        tc.add("拟合直线");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                // 和 calc 用同一套横坐标（第 1 个点 t=0），否则拟合线和点会错开
                java.util.List<Double> xs = new ArrayList<Double>();
                java.util.List<Double> ys = new ArrayList<Double>();
                for (int k = 1; k <= 40; k++) {
                    double v = in.d("T_ct" + k);
                    if (Double.isNaN(v) || v <= 0) continue;
                    double t = (k - 1) * 20.0;
                    xs.add(t);
                    ys.add(v);
                    d.charts.get(0).series.get(0).p(t, v);
                }
                // 拟合直线：最小二乘，跟结果区里 dT/dt 是同一套数
                int n = xs.size();
                if (n < 2) return;
                double sx = 0, sy = 0, sxx = 0, sxy = 0;
                for (int i = 0; i < n; i++) {
                    sx += xs.get(i); sy += ys.get(i);
                    sxx += xs.get(i) * xs.get(i); sxy += xs.get(i) * ys.get(i);
                }
                double den = n * sxx - sx * sx;
                if (Math.abs(den) < 1e-12) return;
                double b = (n * sxy - sx * sy) / den;
                double a = (sy - b * sx) / n;
                d.charts.get(0).series.get(1).p(xs.get(0), a + b * xs.get(0));
                d.charts.get(0).series.get(1).p(xs.get(n - 1), a + b * xs.get(n - 1));
                d.charts.get(0).note = "拟合方程 T = " + Calc.fixed(a, 4)
                        + (b < 0 ? " − " : " + ") + Calc.fixed(Math.abs(b), 5)
                        + " t（数据点每 20 s 一个，斜率 b 即冷却速率 dT/dt）";
            }
        };
d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double cVal = in.d("T_c", 385);
                double std = in.d("T_std", 0.23);
                double R = in.d("T_R"), h = in.d("T_h"), Rp = in.d("T_Rp"), hp = in.d("T_hp");
                double m = in.d("T_m"), T1 = in.d("T_T1"), T2 = in.d("T_T2");

                List<Double> xs = new ArrayList<Double>();
                List<Double> ys = new ArrayList<Double>();
                for (int i = 1; i <= 40; i++) {
                    double v = in.d("T_ct" + i);
                    if (!Double.isNaN(v) && v > 0) {
                        xs.add((i - 1) * 20.0);
                        ys.add(v);
                    }
                }
                if (!(R > 0 && h > 0 && Rp > 0 && hp > 0 && m > 0 && T1 > 0 && T2 > 0) || ys.size() < 2) {
                    o.fin = "请填完参数，并至少给 2 个冷却点";
                    return;
                }

                int n = ys.size();
                double sumX = 0, sumY = 0, sumXY = 0, sumX2 = 0;
                for (int i = 0; i < n; i++) {
                    double x = xs.get(i), y = ys.get(i);
                    sumX += x;
                    sumY += y;
                    sumXY += x * y;
                    sumX2 += x * x;
                }
                double slope = (n * sumXY - sumX * sumY) / (n * sumX2 - sumX * sumX);
                double icpt = (sumY - slope * sumX) / n;

                o.v("t_dTdt", "= " + f(slope, 5) + " mV/s");
                o.p("t_dTdt", "线性拟合 $T_2=a+bt$（每 20 s 一点，n = " + n + "）\n"
                        + "$b=\\frac{dT}{dt}=" + f(slope, 5) + "\\ \\mathrm{mV/s}$\n"
                        + "$a=" + f(icpt, 4) + "\\ \\mathrm{mV}$\n"
                        + "拟合方程：$T_2=" + f(icpt, 4) + (slope < 0 ? "-" : "+")
                        + f(Math.abs(slope), 5) + "t$");

                double Rm = R / 1000, hm = h / 1000, Rpm = Rp / 1000, hpm = hp / 1000, mkg = m / 1000;
                double c1 = (2 * hpm + Rpm) / (2 * hpm + 2 * Rpm);
                double c2 = 1 / (Math.PI * Rm * Rm);
                double c3 = hm / (T1 - T2);
                double lambda = -mkg * cVal * c1 * c2 * c3 * slope;
                double delta = Math.abs(lambda - std) / std * 100;

                o.v("t_lam", "= " + f(lambda, 3) + " W/(m·K)");
                o.p("t_lam", "$\\lambda=-mc\\cdot\\frac{2h_P+R_P}{2h_P+2R_P}\\cdot\\frac{1}{\\pi R^2}"
                        + "\\cdot\\frac{h}{T_1-T_2}\\cdot\\frac{dT}{dt}$\n"
                        + "$=-" + num(mkg) + "\\times" + num(cVal) + "\\times" + f(c1, 4)
                        + "\\times" + f(c2, 4) + "\\times" + f(c3, 4)
                        + "\\times(" + f(slope, 5) + ")=" + f(lambda, 3) + "\\ \\mathrm{W/(m\\cdot K)}$");

                o.v("t_err", "= " + f(delta, 2) + " %");
                o.p("t_err", "$\\delta=\\frac{|\\lambda-\\lambda_{标}|}{\\lambda_{标}}\\times100\\%"
                        + "=\\frac{|" + f(lambda, 3) + "-" + num(std) + "|}{" + num(std) + "}\\times100\\%"
                        + "=" + f(delta, 2) + "\\%$");

                o.fin = "λ = " + f(lambda, 3) + " W/(m·K)";
            }
        };
        return d;
    }

    // =====================================================================
    // 4. 密立根油滴
    // =====================================================================

    private static ExpDef millikan() {
        ExpDef d = new ExpDef("millikan", "密立根油滴实验", "电磁学");
        d.note = "填每个油滴的平衡电压 U 与下落时间 t（最多 8 个，留空跳过），自动算电荷量并按 e₀ 取整。";
        d.fin("基本电荷 e");

        d.group("系统参数（取自实验书）", 1)
                .f("M_g", "重力加速度 g (m/s²)", "9.7988")
                .f("M_eta", "空气黏度 η (kg/m·s)", "1.83e-5")
                .f("M_l", "下落距离 l (m)", "1.6e-3")
                .f("M_b", "修正常数 b", "0.00823")
                .f("M_p", "大气压强 p (Pa)", "101325")
                .f("M_d", "极板距离 d (m)", "5.00e-3")
                .f("M_rho", "油滴密度 ρ (kg/m³)", "979")
                .f("M_e0", "基本电荷 e₀ (C)", "1.602e-19");

        ExpDef.Group go = d.group("油滴数据（最多 8 个；U 单位 V，t 单位 s；留空跳过）", 2);
        String[][] od = {{"189", "18.52"}, {"245", "16.30"}, {"230", "11.57"}, {"163", "14.16"},
                {"", ""}, {"", ""}, {"", ""}, {"", ""}};
        for (int i = 1; i <= 8; i++) {
            go.f("M_u" + i, "油滴 " + i + " · U", od[i - 1][0]);
            go.f("M_t" + i, "油滴 " + i + " · t", od[i - 1][1]);
        }

        d.out("m_cnt", "有效油滴数");
        d.out("m_bar", "平均电荷量 ē");
        d.out("m_de", "偏差 Δe");
        d.out("m_E", "相对误差 E");

        d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double g = in.d("M_g", 9.7988);
                double eta = in.d("M_eta", 1.83e-5);
                double l = in.d("M_l", 1.6e-3);
                double b = in.d("M_b", 0.00823);
                double p = in.d("M_p", 101325);
                double dd = in.d("M_d", 5.00e-3);
                double rho = in.d("M_rho", 979);
                double e0 = in.d("M_e0", 1.602e-19);

                List<Double> es = new ArrayList<Double>();
                StringBuilder proc = new StringBuilder();
                for (int i = 1; i <= 8; i++) {
                    double U = in.d("M_u" + i), t = in.d("M_t" + i);
                    if (Double.isNaN(U) || Double.isNaN(t) || U <= 0 || t <= 0) continue;
                    double v = l / t;
                    double r = Math.sqrt((9 * eta * v) / (2 * rho * g));
                    double pa = 1 + (b / (p * r));
                    double t1 = (18 * Math.PI) / Math.sqrt(2 * rho * g);
                    double t2 = Math.pow((eta * l) / (t * pa), 1.5);
                    double t3 = dd / U;
                    double Q = t1 * t2 * t3;
                    double nn = Math.round(Q / e0);
                    double e = Q / nn;
                    es.add(e);

                    if (proc.length() > 0) proc.append("\n\n");
                    proc.append("油滴 ").append(i).append("：$U=").append(num(U))
                            .append("\\ \\mathrm{V}$，$t=").append(num(t)).append("\\ \\mathrm{s}$\n")
                            .append("$v=\\frac{l}{t}=").append(sciTex(v)).append("\\ \\mathrm{m/s}$\n")
                            .append("$r=\\sqrt{\\frac{9\\eta v}{2\\rho g}}=").append(sciTex(r))
                            .append("\\ \\mathrm{m}$\n")
                            .append("$Q=").append(sciTex(Q)).append("\\ \\mathrm{C}$，$n=")
                            .append((long) nn).append("$\n")
                            .append("$e=\\frac{Q}{n}=").append(sciTex(e)).append("\\ \\mathrm{C}$");
                }

                if (es.isEmpty()) {
                    o.fin = "请至少填一个油滴的 U 与 t";
                    return;
                }

                double sum = 0;
                for (int i = 0; i < es.size(); i++) sum += es.get(i);
                double ebar = sum / es.size();
                double de = Math.abs(ebar - e0);
                double rel = de / e0 * 100;

                o.v("m_cnt", "共 " + es.size() + " 个油滴");
                o.p("m_cnt", proc.toString());

                o.v("m_bar", "= " + ex(ebar, 3) + " C");
                StringBuilder pb = new StringBuilder("各油滴电量（C）：");
                for (int i = 0; i < es.size(); i++) {
                    if (i > 0) pb.append("、");
                    pb.append(ex(es.get(i), 3));
                }
                pb.append("\n$\\bar e=\\frac{\\sum e_i}{n}=").append(sciTex(ebar))
                        .append("\\ \\mathrm{C}$");
                o.p("m_bar", pb.toString());

                o.v("m_de", "= " + ex(de, 3) + " C");
                o.p("m_de", "$\\Delta e=|\\bar e-e_0|=|" + sciTex(ebar) + "-" + sciTex(e0)
                        + "|=" + sciTex(de) + "\\ \\mathrm{C}$");

                o.v("m_E", "= " + f(rel, 2) + " %");
                o.p("m_E", "$E=\\frac{\\Delta e}{e_0}\\times100\\%=\\frac{" + sciTex(de) + "}{"
                        + sciTex(e0) + "}\\times100\\%=" + f(rel, 2) + "\\%$");

                o.fin = "e = (" + ex(ebar, 3) + " ± " + ex(de, 2) + ") C";
            }
        };
        return d;
    }

    // =====================================================================
    // 5. 电表改装与校准
    // =====================================================================

    private static ExpDef galvanometer() {
        ExpDef d = new ExpDef("galvanometer", "电表改装与校准", "电磁学");
        d.note = "替代法保持电路电流不变，电阻箱读数即为表头内阻 $R_g$。\n"
                + "电源电压调至 1.5 V 并调零；ab 端接入标准电阻 $R_x$，记录指针位置（格）。"
                + "满偏 0 Ω 对应 100 格，$R_x\\to\\infty$ 时指针回到 0 格。\n"
                + "测完表头内阻后，把 1 mA 表头改装成 5 mA 电流表与 1.5 V 电压表并校准。";
        d.fin("改装结果");

        d.group("系统参数", 1)
                .f("G_Ig", "表头满偏电流 I_g (mA)", "1")
                .f("G_a", "表盘刻度总数 a (格)", "100")
                .f("G_Ks", "标准表准确度等级 K_s", "0.5")
                .f("G_E", "欧姆表电源电动势 E (V)", "1.5")
                .f("G_Is", "标准表电流量程 I_s (mA)", "20")
                .f("G_Us", "标准表电压量程 U_s (V)", "2");

        d.group("表1 · 替代法测表头内阻", 1).f("G_Rbox", "电阻箱读数 R_盒 (Ω)", "156.5");

        double[] ical = {0, 0.5, 0.99, 1.48, 1.98, 2.48, 2.97, 3.48, 4.01, 4.5, 5};
        ExpDef.Group gi = d.group("表2 · 电流表校准（I 标′，mA）", 3);
        for (int i = 0; i < 11; i++) gi.f("G_Ical" + i, "改 " + f(i * 0.5, 1), num(ical[i]));
        d.group("表2 补充", 1).f("G_R2real", "实测分流电阻 R₂ (Ω)", "39.3");

        double[] ucal = {0, 0.15, 0.298, 0.446, 0.595, 0.74, 0.89, 1.043, 1.203, 1.349, 1.5};
        ExpDef.Group gu = d.group("表3 · 电压表校准（U 标′，V）", 3);
        for (int i = 0; i < 11; i++) gu.f("G_Ucal" + i, "改 " + f(Math.round(i * 0.15 * 100) / 100.0, 2), num(ucal[i]));
        d.group("表3 补充", 1).f("G_RMreal", "实测分压电阻 R_M (Ω)", "1336.8");

        int[] rs = {0, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000,
                2000, 3000, 4000, 5000, 6000, 7000, 8000, 9000, 10000, -1};
        double[] dvals = {100, 94, 88, 83, 79, 75, 71, 68, 65, 63, 60, 43, 33, 27, 23, 20, 18, 16, 14, 13, 0};
        ExpDef.Group gd = d.group("表4 · 欧姆表刻度（指针格数）", 3);
        for (int i = 0; i < 21; i++) gd.f("G_d" + i, (rs[i] < 0 ? "∞" : rs[i] + "Ω"), num(dvals[i]));

        d.out("g_R2", "分流电阻 R₂");
        d.out("g_RM", "分压电阻 R_M");
        d.out("g_Rz", "中值电阻 R中");
        d.out("g_ith", "电流表 R₂ 实测 / 理论");
        d.out("g_uth", "电压表 R_M 实测 / 理论");
        d.out("g_Im", "电流表校准");
        d.out("g_Um", "电压表校准");
        d.out("g_Rzm", "欧姆表实测中值电阻");

                ExpDef.ChartDef gci = d.chart("电流表校正曲线", "I 改 (mA)", "ΔI (mA)");
        gci.add("ΔI");
        ExpDef.ChartDef gcu = d.chart("电压表校正曲线", "U 改 (V)", "ΔU (V)");
        gcu.add("ΔU");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                for (int k = 0; k < 11; k++) {
                    double iv = in.d("G_Ical" + k);
                    if (!Double.isNaN(iv)) {
                        double xi = k * 0.5;
                        d.charts.get(0).series.get(0).p(xi, xi - iv);
                    }
                    double uv = in.d("G_Ucal" + k);
                    if (!Double.isNaN(uv)) {
                        double xu = k * 0.15;
                        d.charts.get(1).series.get(0).p(xu, xu - uv);
                    }
                }
            }
        };
d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double IgmA = in.d("G_Ig", 1);
                double Ig = IgmA / 1000;
                double Ks = in.d("G_Ks", 0.5);
                double a = in.d("G_a", 100);
                double E = in.d("G_E", 1.5);
                double Is = in.d("G_Is", 20);
                double Us = in.d("G_Us", 2);
                double IRANGE = 5, URANGE = 1.5;

                double Rbox = in.d("G_Rbox");
                double Rg = Double.isNaN(Rbox) ? Double.NaN : Rbox;
                double n = IRANGE / IgmA;

                double R2 = Double.NaN, RM = Double.NaN, Rz = E / Ig;
                if (!Double.isNaN(Rg) && n > 1) {
                    R2 = Rg / (n - 1);
                    RM = URANGE / Ig - Rg;
                }

                o.v("g_Rz", "= " + f(Rz, 2) + " Ω");
                o.p("g_Rz", "$R_{中}=\\frac{E}{I_g}=\\frac{" + num(E) + "}{" + sciTex(Ig, 4)
                        + "}=" + f(Rz, 2) + "\\ \\Omega$\n"
                        + "满偏时外电阻为 0，指针满偏 $a=" + num(a) + "$ 格");

                if (Double.isNaN(R2)) {
                    o.v("g_R2", "-");
                    o.p("g_R2", "请先在表1填入电阻箱读数");
                    o.v("g_RM", "-");
                    o.p("g_RM", "-");
                } else {
                    o.v("g_R2", "= " + f(R2, 2) + " Ω");
                    o.p("g_R2", "$n=\\frac{I}{I_g}=\\frac{" + num(IRANGE) + "}{" + num(IgmA)
                            + "}=" + f(n, 2) + "$\n"
                            + "$R_2=\\frac{R_g}{n-1}=\\frac{" + f(Rg, 1) + "}{" + f(n - 1, 2)
                            + "}=" + f(R2, 2) + "\\ \\Omega$");
                    o.v("g_RM", "= " + f(RM, 2) + " Ω");
                    o.p("g_RM", "$R_M=\\frac{U}{I_g}-R_g=\\frac{" + num(URANGE) + "}{" + sciTex(Ig, 4)
                            + "}-" + f(Rg, 1) + "=" + f(RM, 2) + "\\ \\Omega$");
                }

                double R2real = in.d("G_R2real");
                double RMreal = in.d("G_RMreal");
                double R2th = Double.isNaN(Rg) ? Double.NaN : Rg / (n - 1);
                double RMth = Double.isNaN(Rg) ? Double.NaN : (URANGE / Ig - Rg);
                o.v("g_ith", Double.isNaN(R2th) ? "—" : "实测 " + num(R2real) + " / 理论 " + f(R2th, 2) + " Ω");
                o.p("g_ith", "理论 $R_2=\\frac{R_g}{n-1}="
                        + (Double.isNaN(R2th) ? "-" : f(R2th, 2)) + "\\ \\Omega$\n"
                        + "实测 $R_2=" + num(R2real) + "\\ \\Omega$");
                o.v("g_uth", Double.isNaN(RMth) ? "—" : "实测 " + num(RMreal) + " / 理论 " + f(RMth, 2) + " Ω");
                o.p("g_uth", "理论 $R_M=\\frac{U}{I_g}-R_g="
                        + (Double.isNaN(RMth) ? "-" : f(RMth, 2)) + "\\ \\Omega$\n"
                        + "实测 $R_M=" + num(RMreal) + "\\ \\Omega$");

                double Imax = 0, Umax = 0;
                int Icnt = 0, Ucnt = 0;
                StringBuilder ip = new StringBuilder();
                StringBuilder up = new StringBuilder();

                for (int i = 0; i <= 10; i++) {
                    double Ical = i * 0.5;
                    double Istd = in.d("G_Ical" + i);
                    if (Double.isNaN(Istd)) continue;
                    double dv = Ical - Istd;
                    Imax = Math.max(Imax, Math.abs(dv));
                    Icnt++;
                    if (ip.length() > 0) ip.append("\n");
                    ip.append("点").append(i + 1).append("：$\\Delta I=").append(f(Ical, 1))
                            .append("-").append(f(Istd, 3)).append("=").append(f(dv, 3))
                            .append("\\ \\mathrm{mA}$");
                }

                double KIv = 0;
                if (Icnt > 0) {
                    double dIp = Ks * Is / 100;
                    double dIpp = Math.sqrt(dIp * dIp + Imax * Imax);
                    KIv = dIpp / IRANGE * 100;
                    double SI = a / IRANGE;
                    o.v("g_Im", "ΔI′ = " + f(dIp, 3) + " mA，ΔI″ = " + f(dIpp, 3)
                            + " mA，K′ = " + f(KIv, 2) + " 级（" + grade(KIv) + " 级）");
                    o.p("g_Im", ip + "\n\n$\\Delta I^{\\prime}=\\frac{K_s\\cdot I_s}{100}=\\frac{"
                            + num(Ks) + "\\times" + num(Is) + "}{100}=" + f(dIp, 3)
                            + "\\ \\mathrm{mA}$\n"
                            + "$\\Delta I^{\\prime\\prime}=\\sqrt{\\Delta I^{\\prime 2}+\\Delta I_{max}^{2}}"
                            + "=\\sqrt{" + f(dIp, 3) + "^2+" + f(Imax, 3) + "^2}=" + f(dIpp, 3)
                            + "\\ \\mathrm{mA}$\n"
                            + "$K^{\\prime}=\\frac{\\Delta I^{\\prime\\prime}}{I}\\times100="
                            + f(KIv, 2) + "$ 级（标准等级 " + grade(KIv) + " 级）\n"
                            + "$S_I=\\frac{a}{I}=\\frac{" + num(a) + "}{" + num(IRANGE) + "}="
                            + f(SI, 1) + "$ 格/mA");
                } else {
                    o.v("g_Im", "-");
                    o.p("g_Im", "请输入表2的 I 标′ 校准数据");
                }

                for (int i = 0; i <= 10; i++) {
                    double Ucal = Math.round(i * 0.15 * 100) / 100.0;
                    double Ustd = in.d("G_Ucal" + i);
                    if (Double.isNaN(Ustd)) continue;
                    double dv = Ucal - Ustd;
                    Umax = Math.max(Umax, Math.abs(dv));
                    Ucnt++;
                    if (up.length() > 0) up.append("\n");
                    up.append("点").append(i + 1).append("：$\\Delta U=").append(f(Ucal, 2))
                            .append("-").append(f(Ustd, 3)).append("=").append(f(dv, 3))
                            .append("\\ \\mathrm{V}$");
                }

                double KUv = 0;
                if (Ucnt > 0) {
                    double dUp = Ks * Us / 100;
                    double dUpp = Math.sqrt(dUp * dUp + Umax * Umax);
                    KUv = dUpp / URANGE * 100;
                    double SV = a / URANGE;
                    o.v("g_Um", "ΔU′ = " + f(dUp, 4) + " V，ΔU″ = " + f(dUpp, 4)
                            + " V，K′ = " + f(KUv, 2) + " 级（" + grade(KUv) + " 级）");
                    o.p("g_Um", up + "\n\n$\\Delta U^{\\prime}=\\frac{K_s\\cdot U_s}{100}="
                            + f(dUp, 4) + "\\ \\mathrm{V}$\n"
                            + "$\\Delta U^{\\prime\\prime}=\\sqrt{\\Delta U^{\\prime 2}+\\Delta U_{max}^{2}}"
                            + "=\\sqrt{" + f(dUp, 4) + "^2+" + f(Umax, 4) + "^2}=" + f(dUpp, 4)
                            + "\\ \\mathrm{V}$\n"
                            + "$K^{\\prime}=\\frac{\\Delta U^{\\prime\\prime}}{U}\\times100="
                            + f(KUv, 2) + "$ 级（标准等级 " + grade(KUv) + " 级）\n"
                            + "$S_V=\\frac{a}{U}=\\frac{" + num(a) + "}{" + num(URANGE) + "}="
                            + f(SV, 1) + "$ 格/V");
                } else {
                    o.v("g_Um", "-");
                    o.p("g_Um", "请输入表3的 U 标′ 校准数据");
                }

                List<Double> rzs = new ArrayList<Double>();
                for (int i = 0; i < 21; i++) {
                    double dv = in.d("G_d" + i);
                    int R = rs[i];
                    if (Double.isNaN(dv) || !(a > 0)) continue;
                    double pp = Math.min(1, Math.max(0, dv / a));
                    if (R > 0 && pp > 0.001 && pp < 0.999) rzs.add(R * pp / (1 - pp));
                }
                if (rzs.isEmpty()) {
                    o.v("g_Rzm", "—");
                    o.p("g_Rzm", "填入表4的指针格数后自动反算");
                } else {
                    java.util.Collections.sort(rzs);
                    double mid = rzs.get(rzs.size() / 2);
                    o.v("g_Rzm", "= " + f(mid, 1) + " Ω（" + rzs.size() + " 点中位数）");
                    StringBuilder pz = new StringBuilder(
                            "由各点 $R_{中}=\\frac{R_x\\cdot p}{1-p}$（$p=d/a$）反算：\n(");
                    for (int i = 0; i < rzs.size(); i++) {
                        if (i > 0) pz.append(", ");
                        pz.append(f(rzs.get(i), 0));
                    }
                    pz.append(") $\\Omega$\n取中位数 $=").append(f(mid, 1)).append("\\ \\Omega$");
                    o.p("g_Rzm", pz.toString());
                }

                if (Icnt > 0 || Ucnt > 0) {
                    o.fin = "改装完成：电流表 " + (Icnt > 0 ? f(KIv, 2) + " 级" : "—")
                            + "，电压表 " + (Ucnt > 0 ? f(KUv, 2) + " 级" : "—");
                } else {
                    o.fin = "等待输入...";
                }
            }
        };
        return d;
    }

    private static String grade(double k) {
        double[] gs = {0.1, 0.2, 0.5, 1, 1.5, 2.5, 5};
        for (int i = 0; i < gs.length; i++) if (k <= gs[i]) return num(gs[i]);
        return "5";
    }

    // =====================================================================
    // 6. 光敏电阻与光敏三极管
    // =====================================================================

    private static ExpDef photoresistor() {
        ExpDef d = new ExpDef("photoresistor", "光敏电阻与光敏三极管特性", "光学");
        d.note = "① 光电流　取样电阻上的电压 $U_R$ 与阻值 $R$ 求光电流："
                + "$I_{ph}=\\frac{U_R}{R}$（本页 $R=1\\ \\mathrm{k\\Omega}$，结果单位 mA）。\n"
                + "② 光照特性　改变光源与元件的距离，记录照度 $E$ 与对应光电流，"
                + "作 $I_{ph}\\text{–}E$ 曲线，检验线性/非线性区间。\n"
                + "③ 伏安特性　固定照度，改变外加电压 $U$，记录 $U_R$ 并算 $I_{ph}$，"
                + "作 $I_{ph}\\text{–}U$ 曲线。\n"
                + "④ 光敏三极管　与光敏电阻同样的处理方法，比较两者的灵敏度"
                + "（同一照度下的光电流大小）。";
        d.fin("特性汇总");

        d.group("光敏电阻 LDR", 2)
                .f("L_R", "取样电阻 R (kΩ)", "1.00")
                .f("L_Up", "固定 U′ (V)", "4");

        double[] lv5 = {0.062, 0.12, 0.2, 0.282, 0.367};
        ExpDef.Group g1 = d.group("LDR · 5 cm 处 U_R 读数 (V)", 3);
        for (int i = 0; i < 5; i++) g1.f("P_lva5_" + i, (2 + i * 2) + "V", num(lv5[i]));

        double[] lv10 = {0.031, 0.063, 0.096, 0.135, 0.18};
        ExpDef.Group g2 = d.group("LDR · 10 cm 处 U_R 读数 (V)", 3);
        for (int i = 0; i < 5; i++) g2.f("P_lva10_" + i, (2 + i * 2) + "V", num(lv10[i]));

        double[] le = {1129, 423, 261, 202, 159};
        ExpDef.Group g3 = d.group("LDR · 光照特性 光强 E (lx)", 3);
        for (int i = 0; i < 5; i++) g3.f("P_lile_" + i, "点" + (i + 1), num(le[i]));

        double[] lr = {0.136, 0.065, 0.045, 0.039, 0.033};
        ExpDef.Group g4 = d.group("LDR · 光照特性 U_R (V)", 3);
        for (int i = 0; i < 5; i++) g4.f("P_lilr_" + i, "点" + (i + 1), num(lr[i]));

        d.group("光敏三极管", 2)
                .f("P_R", "取样电阻 R (kΩ)", "1.00")
                .f("P_Up", "固定 U′ (V)", "4");

        double[] pv5 = {1.814, 3.508, 3.869, 4.128, 4.377};
        ExpDef.Group g5 = d.group("三极管 · 5 cm 处 U_R 读数 (V)", 3);
        for (int i = 0; i < 5; i++) g5.f("P_pva5_" + i, (2 + i * 2) + "V", num(pv5[i]));

        double[] pv10 = {1.786, 2.463, 2.637, 2.792, 2.949};
        ExpDef.Group g6 = d.group("三极管 · 10 cm 处 U_R 读数 (V)", 3);
        for (int i = 0; i < 5; i++) g6.f("P_pva10_" + i, (2 + i * 2) + "V", num(pv10[i]));

        ExpDef.Group g7 = d.group("三极管 · 光照特性 光强 E (lx)", 3);
        for (int i = 0; i < 5; i++) g7.f("P_pile_" + i, "点" + (i + 1), num(le[i]));

        double[] pr = {3.98, 2.57, 2.452, 2.148, 1.765};
        ExpDef.Group g8 = d.group("三极管 · 光照特性 U_R (V)", 3);
        for (int i = 0; i < 5; i++) g8.f("P_pilr_" + i, "点" + (i + 1), num(pr[i]));

        d.out("p_l5", "LDR 5 cm 光电流 (mA)");
        d.out("p_l10", "LDR 10 cm 光电流 (mA)");
        d.out("p_pl5", "三极管 5 cm 光电流 (mA)");
        d.out("p_pl10", "三极管 10 cm 光电流 (mA)");
        d.out("p_lil", "LDR 光照特性 E→I");
        d.out("p_pil", "三极管 光照特性 E→I");

        final ExpDef.ChartDef chP5 = d.chart("LDR 伏安特性（5 cm）", "U / V", "U_R / V");
        final ExpDef.SeriesDef seP5 = chP5.add("5 cm");
        final ExpDef.ChartDef chP10 = d.chart("LDR 伏安特性（10 cm）", "U / V", "U_R / V");
        final ExpDef.SeriesDef seP10 = chP10.add("10 cm");
        final ExpDef.ChartDef chPe = d.chart("LDR 光照特性", "E / lx", "U_R / V");
        final ExpDef.SeriesDef sePe = chPe.add("LDR");
        final ExpDef.ChartDef chT5 = d.chart("三极管 伏安特性（5 cm）", "U / V", "U_R / V");
        final ExpDef.SeriesDef seT5 = chT5.add("5 cm");
        final ExpDef.ChartDef chT10 = d.chart("三极管 伏安特性（10 cm）", "U / V", "U_R / V");
        final ExpDef.SeriesDef seT10 = chT10.add("10 cm");
        final ExpDef.ChartDef chTe = d.chart("三极管 光照特性", "E / lx", "U_R / V");
        final ExpDef.SeriesDef seTe = chTe.add("三极管");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                for (int i = 0; i < 5; i++) {
                    double u = 2 + i * 2;
                    seP5.p(u, in.d("P_lva5_" + i));
                    seP10.p(u, in.d("P_lva10_" + i));
                    sePe.p(in.d("P_lile_" + i), in.d("P_lilr_" + i));
                    seT5.p(u, in.d("P_pva5_" + i));
                    seT10.p(u, in.d("P_pva10_" + i));
                    seTe.p(in.d("P_pile_" + i), in.d("P_pilr_" + i));
                }
            }
        };

        d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double LR = in.d("L_R", 1);
                double PR = in.d("P_R", 1);
                va(in, o, "P_lva5_", LR, "p_l5", "LDR 5 cm");
                va(in, o, "P_lva10_", LR, "p_l10", "LDR 10 cm");
                va(in, o, "P_pva5_", PR, "p_pl5", "三极管 5 cm");
                va(in, o, "P_pva10_", PR, "p_pl10", "三极管 10 cm");
                il(in, o, "P_lile_", "P_lilr_", LR, "p_lil", "LDR");
                il(in, o, "P_pile_", "P_pilr_", PR, "p_pil", "三极管");

                double l5 = in.d("P_lva5_4", 0), p5 = in.d("P_pva5_4", 0);
                o.fin = "10 V 时：LDR " + f(l5 / LR, 3) + " mA，三极管 " + f(p5 / PR, 3) + " mA";
            }
        };
        return d;
    }

    private static void va(ExpDef.In in, ExpDef.Res o, String pre, double R, String id, String name) {
        double[] U = {2, 4, 6, 8, 10};
        StringBuilder cur = new StringBuilder();
        StringBuilder pro = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            double v = in.d(pre + i);
            if (cur.length() > 0) cur.append(" / ");
            if (Double.isNaN(v)) {
                cur.append("—");
                continue;
            }
            double c = v / R;
            cur.append(f(c, 3));
            pro.append("$U=").append(U[i]).append("\\ \\mathrm{V}$：$U_R=").append(f(v, 3))
                    .append("\\ \\mathrm{V}$，$U-U_R=").append(f(U[i] - v, 3))
                    .append("\\ \\mathrm{V}\\rightarrow I=\\frac{U_R}{R}=").append(f(c, 3))
                    .append("\\ \\mathrm{mA}$\n");
        }
        o.v(id, cur.toString());
        o.p(id, name + " 伏安特性 $I_{ph}=\\frac{U_R}{R}$（$R=" + num(R)
                + "\\ \\mathrm{k\\Omega}$）\n" + pro);
    }

    private static void il(ExpDef.In in, ExpDef.Res o, String preE, String preR, double R, String id, String name) {
        StringBuilder cur = new StringBuilder();
        List<double[]> pts = new ArrayList<double[]>();
        for (int i = 0; i < 5; i++) {
            double ev = in.d(preE + i), ur = in.d(preR + i);
            if (cur.length() > 0) cur.append(" / ");
            if (Double.isNaN(ur)) {
                cur.append("—");
                continue;
            }
            double c = ur / R;
            cur.append(f(c, 3));
            if (!Double.isNaN(ev)) pts.add(new double[]{ev, c});
        }
        java.util.Collections.sort(pts, new java.util.Comparator<double[]>() {
            @Override
            public int compare(double[] x, double[] y) {
                return Double.compare(x[0], y[0]);
            }
        });
        StringBuilder pro = new StringBuilder();
        for (int i = 0; i < pts.size(); i++) {
            pro.append("$E=").append(f(pts.get(i)[0], 0)).append("\\ \\mathrm{lx}\\rightarrow I=")
                    .append(f(pts.get(i)[1], 3)).append("\\ \\mathrm{mA}$\n");
        }
        o.v(id, cur.toString());
        o.p(id, name + " 光照特性 $I_{ph}=\\frac{U_R}{R}$（$R=" + num(R)
                + "\\ \\mathrm{k\\Omega}$）\n" + pro);
    }

    // =====================================================================
    // 7. RC / RLC 电路
    // =====================================================================

    private static ExpDef rlc() {
        ExpDef d = new ExpDef("rlc", "RLC 串联电路稳态特性的研究", "电磁学");
        d.note = "注：原报告最后一列仪器在高频下幅值衰减（$U_S\\approx8\\ \\mathrm{V}$），"
                + "故该列 $U_R/U_S$ 偏低。\n"
                + "用半功率点（$U_R/U_S=0.707$）确定谐振频率，再与理论值比较。";
        d.fin("谐振参数");

        d.group("RC 串联电路参数", 3)
                .f("RC_R", "R (Ω)", "1000")
                .f("RC_C", "C (μF)", "0.1")
                .f("RC_Us", "U_S (V)", "10");

        double[] rcf = {300, 500, 1000, 1600, 3000, 5000};
        double[] rcur = {0.9, 3.0, 5.3, 7.07, 8.9, 9.4};
        double[] rcdt = {-380, -200, -80, -35, -14, -6};
        ExpDef.Group grc = d.group("RC 测量数据（f / U_R / Δt）", 3);
        for (int i = 0; i < 6; i++) {
            grc.f("RC_F" + (i + 1), "f" + (i + 1) + " (Hz)", num(rcf[i]));
            grc.f("RC_UR" + (i + 1), "U_R" + (i + 1) + " (V)", num(rcur[i]));
            grc.f("RC_dt" + (i + 1), "Δt" + (i + 1) + " (μs)", num(rcdt[i]));
        }

        d.group("RLC 串联电路参数", 4)
                .f("RLC2_R", "R (Ω)", "1000")
                .f("RLC2_L", "L (mH)", "10")
                .f("RLC2_C", "C (μF)", "0.01")
                .f("RLC2_Us", "U_S (V)", "10");

        double[] rf = {1588, 7232, 9815, 15590, 23247, 29619, 68008};
        double[] rur = {1, 5, 7.07, 10, 7.07, 5, 0.6};
        double[] rdt = {-50, -8, -4, 0, 2, 2, 1.2};
        ExpDef.Group grl = d.group("RLC 测量数据（f / U_R / Δt）", 3);
        for (int i = 0; i < 7; i++) {
            grl.f("RLC_F" + (i + 1), "f" + (i + 1) + " (Hz)", num(rf[i]));
            grl.f("RLC_UR" + (i + 1), "U_R" + (i + 1) + " (V)", num(rur[i]));
            grl.f("RLC_dt" + (i + 1), "Δt" + (i + 1) + " (μs)", num(rdt[i]));
        }

        d.out("rc_f0", "RC 理论 f₀");
        d.out("rc_f0m", "RC 实测 f₀′");
        d.out("rc_err", "RC 相对误差 E");
        d.out("rl_f0", "RLC 理论 f₀");
        d.out("rl_f0m", "RLC 实测 f₀′");
        d.out("rl_err", "RLC 相对误差 E");
        d.out("rl_q", "品质因数 Q");
        d.out("rl_bw", "理论通频带 2Δf");
        d.out("rl_bwm", "实测通频带");
        d.out("rl_bwe", "通频带误差");

        final ExpDef.ChartDef chRc = d.chart("RC 幅频特性", "f / Hz", "U_R / V");
        final ExpDef.SeriesDef seRc = chRc.add("RC");
        final ExpDef.ChartDef chRl = d.chart("RLC 幅频特性", "f / Hz", "U_R / V");
        final ExpDef.SeriesDef seRl = chRl.add("RLC");
        // 相频：φ = 2πf·Δt（Δt 单位 μs）
        final ExpDef.ChartDef chRcp = d.chart("RC 相频特性", "f / Hz", "φ / rad");
        final ExpDef.SeriesDef seRcp = chRcp.add("RC");
        final ExpDef.ChartDef chRlp = d.chart("RLC 相频特性", "f / Hz", "φ / rad");
        final ExpDef.SeriesDef seRlp = chRlp.add("RLC");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                for (int i = 1; i <= 6; i++) {
                    double f = in.d("RC_F" + i), u = in.d("RC_UR" + i), dt = in.d("RC_dt" + i);
                    seRc.p(f, u);
                    if (!Double.isNaN(f) && !Double.isNaN(dt)) seRcp.p(f, 2 * Math.PI * f * dt * 1e-6);
                }
                for (int i = 1; i <= 7; i++) {
                    double f = in.d("RLC_F" + i), u = in.d("RLC_UR" + i), dt = in.d("RLC_dt" + i);
                    seRl.p(f, u);
                    if (!Double.isNaN(f) && !Double.isNaN(dt)) seRlp.p(f, 2 * Math.PI * f * dt * 1e-6);
                }
            }
        };

        d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double R1 = in.d("RC_R", 1000);
                if (R1 <= 0) R1 = 1000;
                double C1 = in.d("RC_C", 0.1);
                if (C1 <= 0) C1 = 0.1;
                C1 = C1 * 1e-6;
                double Us1 = in.d("RC_Us", 10);
                if (Us1 <= 0) Us1 = 10;

                double f0m1 = Double.NaN, best1 = Double.POSITIVE_INFINITY;
                StringBuilder p1 = new StringBuilder();
                for (int i = 1; i <= 6; i++) {
                    double fq = in.d("RC_F" + i), ur = in.d("RC_UR" + i);
                    if (Double.isNaN(fq) || fq <= 0 || Double.isNaN(ur) || ur < 0) continue;
                    double ratio = ur / Us1;
                    p1.append("$f=").append(num(fq)).append("\\ \\mathrm{Hz}$：$U_R/U_S=")
                            .append(f(ratio, 3)).append("$\n");
                    double dd = Math.abs(ratio - 0.707);
                    if (dd < best1) {
                        best1 = dd;
                        f0m1 = fq;
                    }
                }

                double f0a = 1 / (2 * Math.PI * R1 * C1);
                o.v("rc_f0", "= " + f(f0a, 2) + " Hz");
                o.p("rc_f0", "$f_0=\\frac{1}{2\\pi RC}=\\frac{1}{2\\pi\\times" + num(R1)
                        + "\\ \\Omega\\times" + f(C1 * 1e6, 2) + "\\ \\mu\\mathrm{F}}="
                        + f(f0a, 2) + "\\ \\mathrm{Hz}$\n（$U_R/U_S=0.707$ 处）\n\n" + p1);

                if (Double.isNaN(f0m1)) {
                    o.v("rc_f0m", "-");
                    o.p("rc_f0m", "填入 U_R 后自动确定");
                    o.v("rc_err", "-");
                    o.p("rc_err", "-");
                } else {
                    o.v("rc_f0m", "= " + num(f0m1) + " Hz");
                    o.p("rc_f0m", "取 $|U_R/U_S-0.707|$ 最小的测量点：$f_0^{\\prime}="
                            + num(f0m1) + "\\ \\mathrm{Hz}$");
                    double e1 = Math.abs(f0a - f0m1) / f0a * 100;
                    o.v("rc_err", "= " + f(e1, 2) + " %");
                    o.p("rc_err", "$E=\\frac{|f_0-f_0^{\\prime}|}{f_0}\\times100\\%"
                            + "=\\frac{|" + f(f0a, 2) + "-" + num(f0m1) + "|}{" + f(f0a, 2)
                            + "}\\times100\\%=" + f(e1, 2) + "\\%$");
                }

                double R2 = in.d("RLC2_R", 1000);
                if (R2 <= 0) R2 = 1000;
                double L2 = in.d("RLC2_L", 10);
                if (L2 <= 0) L2 = 10;
                L2 = L2 * 1e-3;
                double C2 = in.d("RLC2_C", 0.01);
                if (C2 <= 0) C2 = 0.01;
                C2 = C2 * 1e-6;
                double Us2 = in.d("RLC2_Us", 10);
                if (Us2 <= 0) Us2 = 10;

                double fpeak = Double.NaN, ratioPeak = -1;
                StringBuilder p2 = new StringBuilder();
                for (int i = 1; i <= 7; i++) {
                    double fq = in.d("RLC_F" + i), ur = in.d("RLC_UR" + i);
                    if (Double.isNaN(fq) || fq <= 0 || Double.isNaN(ur) || ur < 0) continue;
                    double ratio = ur / Us2;
                    p2.append("$f=").append(num(fq)).append("\\ \\mathrm{Hz}$：$U_R/U_S=")
                            .append(f(ratio, 3)).append("$\n");
                    if (ratio > ratioPeak) {
                        ratioPeak = ratio;
                        fpeak = fq;
                    }
                }

                double f1m = Double.NaN, f2m = Double.NaN;
                double below = Double.POSITIVE_INFINITY, above = Double.POSITIVE_INFINITY;
                for (int i = 1; i <= 7; i++) {
                    double fq = in.d("RLC_F" + i), ur = in.d("RLC_UR" + i);
                    if (Double.isNaN(fq) || fq <= 0 || Double.isNaN(ur) || ur < 0) continue;
                    double ratio = ur / Us2;
                    if (!Double.isNaN(fpeak) && fq < fpeak) {
                        double dd = Math.abs(ratio - 0.707);
                        if (dd < below) {
                            below = dd;
                            f1m = fq;
                        }
                    } else if (!Double.isNaN(fpeak) && fq > fpeak) {
                        double dd = Math.abs(ratio - 0.707);
                        if (dd < above) {
                            above = dd;
                            f2m = fq;
                        }
                    }
                }

                double f0b = 1 / (2 * Math.PI * Math.sqrt(L2 * C2));
                double Q = (1 / R2) * Math.sqrt(L2 / C2);
                double bwT = f0b / Q;

                o.v("rl_f0", "= " + f(f0b, 2) + " Hz");
                o.p("rl_f0", "$f_0=\\frac{1}{2\\pi\\sqrt{LC}}=\\frac{1}{2\\pi\\sqrt{"
                        + f(L2 * 1000, 2) + "\\ \\mathrm{mH}\\times" + f(C2 * 1e6, 2)
                        + "\\ \\mu\\mathrm{F}}}=" + f(f0b, 2) + "\\ \\mathrm{Hz}$"
                        + "\n（$U_R/U_S$ 最大处）\n\n" + p2);

                if (Double.isNaN(fpeak)) {
                    o.v("rl_f0m", "-");
                    o.p("rl_f0m", "填入 U_R 后自动确定");
                    o.v("rl_err", "-");
                    o.p("rl_err", "-");
                } else {
                    o.v("rl_f0m", "= " + num(fpeak) + " Hz");
                    o.p("rl_f0m", "谐振时 $U_R/U_S$ 最大：$f_0^{\\prime}=" + num(fpeak)
                            + "\\ \\mathrm{Hz}$");
                    double e2 = Math.abs(f0b - fpeak) / f0b * 100;
                    o.v("rl_err", "= " + f(e2, 2) + " %");
                    o.p("rl_err", "$E=\\frac{|f_0-f_0^{\\prime}|}{f_0}\\times100\\%"
                            + "=\\frac{|" + f(f0b, 2) + "-" + num(fpeak) + "|}{" + f(f0b, 2)
                            + "}\\times100\\%=" + f(e2, 2) + "\\%$");
                }

                o.v("rl_q", "= " + f(Q, 4));
                o.p("rl_q", "$Q=\\frac{1}{R}\\sqrt{\\frac{L}{C}}=\\frac{1}{" + num(R2)
                        + "}\\sqrt{\\frac{" + f(L2 * 1000, 2) + "\\times10^{-3}}{"
                        + f(C2 * 1e6, 2) + "\\times10^{-6}}}=" + f(Q, 4) + "$");

                o.v("rl_bw", "= " + f(bwT, 2) + " Hz");
                o.p("rl_bw", "$2\\Delta f_{0.7}=\\frac{f_0}{Q}=\\frac{" + f(f0b, 2) + "}{"
                        + f(Q, 4) + "}=" + f(bwT, 2) + "\\ \\mathrm{Hz}$");

                if (!Double.isNaN(f1m) && !Double.isNaN(f2m)) {
                    double bwm = f2m - f1m;
                    o.v("rl_bwm", "= " + f(bwm, 0) + " Hz（f₁ = " + num(f1m) + "，f₂ = " + num(f2m) + "）");
                    o.p("rl_bwm", "半功率点：取 $U_R/U_S$ 最接近 0.707 的左右两点\n"
                            + "$2\\Delta f_{0.7}^{\\prime}=f_2-f_1=" + num(f2m) + "-"
                            + num(f1m) + "=" + f(bwm, 0) + "\\ \\mathrm{Hz}$");
                    double e3 = Math.abs(bwT - bwm) / bwT * 100;
                    o.v("rl_bwe", "= " + f(e3, 2) + " %");
                    o.p("rl_bwe", "$E=\\frac{|2\\Delta f_{0.7}-2\\Delta f_{0.7}^{\\prime}|}{2\\Delta f_{0.7}}"
                            + "\\times100\\%=\\frac{|" + f(bwT, 2) + "-" + f(bwm, 0) + "|}{"
                            + f(bwT, 2) + "}\\times100\\%=" + f(e3, 2) + "\\%$");
                } else {
                    o.v("rl_bwm", "-");
                    o.p("rl_bwm", "通频带需谐振峰两侧各至少一个测量点");
                    o.v("rl_bwe", "-");
                    o.p("rl_bwe", "-");
                }

                o.fin = "RC f₀ = " + f(f0a, 2) + " Hz；RLC f₀ = " + f(f0b, 2) + " Hz，Q = " + f(Q, 2);
            }
        };
        return d;
    }

    // =====================================================================
    // 8. 电子荷质比（电磁偏转）
    // =====================================================================

    private static ExpDef electron() {
        ExpDef d = new ExpDef("em", "电子荷质比测定", "电磁学");
        d.note = "读数 D₁、D₂ 时注意估读，实验结果（$D=D_2-D_1$）保留 4 位有效数字。\n"
                + "误差主要原因：电子在加速电压作用下做高速运动，由相对论效应其质量大于静止质量，"
                + "故实测 $e/m$ 通常略小于标准值 $1.759\\times10^{11}\\ \\mathrm{C\\cdot kg^{-1}}$。\n"
                + "固定加速电压改变励磁电流，或固定电流改变电压，由偏转直径求 e/m。";
        d.fin("e/m");

        d.group("系统参数", 1)
                .f("EM_N", "励磁线圈匝数 N (匝)", "140")
                .f("EM_r", "线圈半径 r (m)", "0.140")
                .f("EM_mu", "真空磁导率 μ₀ (T·m/A)", "1.2566e-6")
                .f("EM_std", "标准值 (e/m)标 (C/kg)", "1.759e11");

        d.group("表1 · 固定加速电压 U，改变励磁电流 I", 2)
                .f("EM_Ufix", "固定阳极电压 U (V)", "150")
                .f("EM_I1", "I₁ (A)", "0.81")
                .f("EM_a1", "a₁ (mm)", "40.2")
                .f("EM_b1", "b₁ (mm)", "169.1")
                .f("EM_I2", "I₂ (A)", "0.88")
                .f("EM_a2", "a₂ (mm)", "44.5")
                .f("EM_b2", "b₂ (mm)", "156.4")
                .f("EM_I3", "I₃ (A)", "0.93")
                .f("EM_a3", "a₃ (mm)", "48.2")
                .f("EM_b3", "b₃ (mm)", "152.1")
                .f("EM_I4", "I₄ (A)", "1.00")
                .f("EM_a4", "a₄ (mm)", "50")
                .f("EM_b4", "b₄ (mm)", "147.3");

        d.group("表2 · 固定励磁电流 I，改变加速电压 U", 2)
                .f("EM_Ifix", "固定励磁电流 I (A)", "0.80")
                .f("EM_u1", "U₁ (V)", "110")
                .f("EM_c1", "c₁ (mm)", "47")
                .f("EM_d1", "d₁ (mm)", "151")
                .f("EM_u2", "U₂ (V)", "124")
                .f("EM_c2", "c₂ (mm)", "45.2")
                .f("EM_d2", "d₂ (mm)", "155.6")
                .f("EM_u3", "U₃ (V)", "135")
                .f("EM_c3", "c₃ (mm)", "41")
                .f("EM_d3", "d₃ (mm)", "161.9")
                .f("EM_u4", "U₄ (V)", "150")
                .f("EM_c4", "c₄ (mm)", "40.2")
                .f("EM_d4", "d₄ (mm)", "169.1");

        d.out("e_avg", "平均 e/m");
        d.out("e_err", "相对误差 E");

        d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double N = in.d("EM_N"), r = in.d("EM_r"), mu = in.d("EM_mu"), std = in.d("EM_std");
                double K = (Double.isNaN(N) || N <= 0 || Double.isNaN(r) || r <= 0
                        || Double.isNaN(mu) || mu <= 0) ? 9.0e-4 : 0.716 * mu * N / r;
                double STD = (Double.isNaN(std) || std <= 0) ? 1.759e11 : std;
                double Ufv = in.d("EM_Ufix");
                double Ufix = (Double.isNaN(Ufv) || Ufv <= 0) ? 150 : Ufv;
                double Ifv = in.d("EM_Ifix");
                double Ifix = (Double.isNaN(Ifv) || Ifv <= 0) ? 0.80 : Ifv;

                List<Double> vals = new ArrayList<Double>();
                StringBuilder proc = new StringBuilder();
                proc.append("$K=0.716\\mu_0N/r=").append(sciTex(K))
                        .append("\\ \\mathrm{T/A}$\n\n");

                for (int i = 1; i <= 4; i++) {
                    double I = in.d("EM_I" + i), a = in.d("EM_a" + i), b = in.d("EM_b" + i);
                    if (Double.isNaN(I) || I <= 0 || Double.isNaN(a) || a <= 0
                            || Double.isNaN(b) || b <= 0 || Math.abs(b - a) <= 0) continue;
                    double Dmm = Math.abs(b - a), D = Dmm / 1000;
                    double em = 8 * Ufix / (K * K * I * I * D * D);
                    vals.add(em);
                    proc.append("表1-").append(i).append("：$U=").append(num(Ufix))
                            .append("\\ \\mathrm{V}$，$I=").append(num(I)).append("\\ \\mathrm{A}$，$B=")
                            .append(sciTex(K * I)).append("\\ \\mathrm{T}$，$D=").append(f(Dmm, 1))
                            .append("\\ \\mathrm{mm}$\n$e/m=\\frac{8U}{B^2D^2}=")
                            .append(f(em / 1e11, 3)).append("\\times10^{11}\\ \\mathrm{C/kg}$\n\n");
                }
                for (int i = 1; i <= 4; i++) {
                    double U = in.d("EM_u" + i), a = in.d("EM_c" + i), b = in.d("EM_d" + i);
                    if (Double.isNaN(U) || U <= 0 || Double.isNaN(a) || a <= 0
                            || Double.isNaN(b) || b <= 0 || Math.abs(b - a) <= 0) continue;
                    double Dmm = Math.abs(b - a), D = Dmm / 1000;
                    double em = 8 * U / (K * K * Ifix * Ifix * D * D);
                    vals.add(em);
                    proc.append("表2-").append(i).append("：$U=").append(num(U))
                            .append("\\ \\mathrm{V}$，$I=").append(num(Ifix)).append("\\ \\mathrm{A}$，$B=")
                            .append(sciTex(K * Ifix)).append("\\ \\mathrm{T}$，$D=").append(f(Dmm, 1))
                            .append("\\ \\mathrm{mm}$\n$e/m=\\frac{8U}{B^2D^2}=")
                            .append(f(em / 1e11, 3)).append("\\times10^{11}\\ \\mathrm{C/kg}$\n\n");
                }

                if (vals.isEmpty()) {
                    o.v("e_avg", "-");
                    o.v("e_err", "-");
                    o.p("e_avg", "填入各组 D₁、D₂ 后自动计算");
                    o.fin = "等待输入...";
                    return;
                }

                double sum = 0;
                for (int i = 0; i < vals.size(); i++) sum += vals.get(i);
                double avg = sum / vals.size();
                double err = Math.abs(avg - STD) / STD * 100;

                o.v("e_avg", "= " + f(avg / 1e11, 3) + " ×10¹¹ C/kg（" + vals.size() + " 组平均）");
                StringBuilder pa = new StringBuilder(proc.toString());
                pa.append("平均：$\\overline{e/m}=\\frac{");
                for (int i = 0; i < vals.size(); i++) {
                    if (i > 0) pa.append(" + ");
                    pa.append(f(vals.get(i) / 1e11, 3));
                }
                pa.append("}{").append(vals.size()).append("}=").append(f(avg / 1e11, 3))
                        .append("\\times10^{11}\\ \\mathrm{C/kg}$");
                o.p("e_avg", pa.toString());

                o.v("e_err", "= " + f(err, 2) + " %");
                o.p("e_err", "$E=\\frac{|e/m-(e/m)_{标}|}{(e/m)_{标}}\\times100\\%"
                        + "=\\frac{|" + f(avg / 1e11, 3) + "-" + f(STD / 1e11, 3) + "|}{"
                        + f(STD / 1e11, 3) + "}\\times100\\%=" + f(err, 2) + "\\%$");

                o.fin = "e/m ≈ " + f(avg / 1e11, 3) + " ×10¹¹ C/kg，相对误差 " + f(err, 2) + " %";
            }
        };
        return d;
    }

    // =====================================================================
    // 9. 动力学（气垫导轨）
    // =====================================================================

    private static ExpDef dynamics() {
        ExpDef d = new ExpDef("dynamics", "经典动力学实验", "力学");
        d.note = "滑块每次从导轨同一位置释放；$s_i=P_i-P_0$ 为两光电门间距，"
                + "$v_0$、$v_i$、$t_i$、$a_i$ 由测试仪读出"
                + "（每测一次前按「开始」，显示 t₁→v₁→t₂→v₂→t₃→ā）。\n"
                + "m标 见滑块标签；各量化为国际单位；测试仪勿更改「功能」参数；"
                + "实验完成后滑块从导轨取出。\n"
                + "表1 用 v–t 与 S/t–t 两种拟合求加速度；表2 用逐差法求 g 并拟合滑块质量。";
        d.fin("实验结果");

        d.group("系统参数", 2)
                .f("DYN_m", "滑块标准质量 m标 (g)", "449")
                .f("DYN_g", "当地重力加速度 g标 (m/s²)", "9.7988");

        double[] s1 = {20, 30, 40, 50, 60, 70};
        double[] v0 = {36.33, 36.37, 36.25, 36.5, 35.86, 36.57};
        double[] v1 = {56.63, 63.97, 70.38, 75.94, 81.3, 86.93};
        double[] t1 = {437.42, 603.51, 755.05, 884.41, 1013, 1125.72};
        double[] a1 = {46.4, 45.73, 45.2, 44.6, 44.85, 44.73};
        ExpDef.Group g1 = d.group("表1 · 匀变速直线运动（s / v₀ / v / t / a）", 2);
        for (int i = 0; i < 6; i++) {
            g1.f("DYN_s" + (i + 1), "s" + (i + 1) + " (cm)", num(s1[i]));
            g1.f("DYN_v0" + (i + 1), "v₀" + (i + 1) + " (cm/s)", num(v0[i]));
            g1.f("DYN_v" + (i + 1), "v" + (i + 1) + " (cm/s)", num(v1[i]));
            g1.f("DYN_t" + (i + 1), "t" + (i + 1) + " (ms)", num(t1[i]));
            g1.f("DYN_a" + (i + 1), "a" + (i + 1) + " (cm/s²)", num(a1[i]));
        }

        double[] th = {1.5, 1.8, 2.1, 2.4, 2.7, 3.0};
        double[] A = {21.57, 27.1, 31.97, 36.06, 41.51, 45.2};
        ExpDef.Group g2 = d.group("表2 · 重力加速度测量（θ / a）", 2);
        for (int i = 0; i < 6; i++) {
            g2.f("DYN_th" + (i + 1), "θ" + (i + 1) + " (°)", num(th[i]));
            g2.f("DYN_A" + (i + 1), "a" + (i + 1) + " (cm/s²)", num(A[i]));
        }

        d.out("dyn_v0bar", "v̄₀");
        d.out("dyn_abar", "ā");
        d.out("dyn_vt", "v–t 拟合");
        d.out("dyn_st", "S/t–t 拟合");
        d.out("dyn_g", "逐差法 ḡ");
        d.out("dyn_Eg", "E_g");
        d.out("dyn_m", "滑块质量 m");
        d.out("dyn_r", "相关系数 r");

                ExpDef.ChartDef dpt = d.chart("位移 - 时间", "时间 t (ms)", "位移 s (cm)");
        dpt.add("实测");
        ExpDef.ChartDef dvt = d.chart("速度 - 时间", "时间 t (ms)", "速度 v (cm/s)");
        dvt.add("实测");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                for (int k = 1; k <= 6; k++) {
                    double t = in.d("DYN_t" + k);
                    double s = in.d("DYN_s" + k);
                    double v = in.d("DYN_v" + k);
                    if (!Double.isNaN(t) && t > 0) {
                        if (!Double.isNaN(s) && s > 0) d.charts.get(0).series.get(0).p(t, s);
                        if (!Double.isNaN(v) && v > 0) d.charts.get(1).series.get(0).p(t, v);
                    }
                }
            }
        };
d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double gv = in.d("DYN_g");
                double gstd = (Double.isNaN(gv) || gv <= 0) ? 9.7988 : gv;
                double mv = in.d("DYN_m");
                double mstd = (Double.isNaN(mv) || mv <= 0) ? 449 : mv;

                List<Double> v0s = new ArrayList<Double>();
                List<Double> as = new ArrayList<Double>();
                List<double[]> vtp = new ArrayList<double[]>();
                List<double[]> stp = new ArrayList<double[]>();

                for (int i = 1; i <= 6; i++) {
                    double s = in.d("DYN_s" + i), vv0 = in.d("DYN_v0" + i);
                    double vv = in.d("DYN_v" + i), t = in.d("DYN_t" + i), a = in.d("DYN_a" + i);
                    if (!Double.isNaN(s) && s > 0 && !Double.isNaN(t) && t > 0) {
                        stp.add(new double[]{t, s / t * 1000});
                    }
                    if (!Double.isNaN(t) && t > 0 && !Double.isNaN(vv) && vv > 0) {
                        vtp.add(new double[]{t, vv});
                    }
                    if (!Double.isNaN(vv0) && vv0 > 0) v0s.add(vv0);
                    if (!Double.isNaN(a) && a > 0) as.add(a);
                }

                double v0bar = v0s.isEmpty() ? Double.NaN : mean(v0s);
                double abar = as.isEmpty() ? Double.NaN : mean(as);
                o.v("dyn_v0bar", Double.isNaN(v0bar) ? "-" : "= " + f(v0bar, 2) + " cm/s（" + v0s.size() + " 组）");
                o.v("dyn_abar", Double.isNaN(abar) ? "-" : "= " + f(abar, 2) + " cm/s²（" + as.size() + " 组）");

                if (!Double.isNaN(v0bar)) {
                    StringBuilder sv = new StringBuilder(
                            "$\\bar v_0=\\frac{1}{n}\\sum v_{0i}=\\frac{");
                    for (int i = 0; i < v0s.size(); i++) {
                        if (i > 0) sv.append("+");
                        sv.append(f(v0s.get(i), 2));
                    }
                    sv.append("}{").append(v0s.size()).append("}=").append(f(v0bar, 2))
                            .append("\\ \\mathrm{cm/s}$");
                    o.p("dyn_v0bar", sv.toString());
                }
                if (!Double.isNaN(abar)) {
                    StringBuilder sa = new StringBuilder(
                            "$\\bar a=\\frac{1}{n}\\sum a_i=\\frac{");
                    for (int i = 0; i < as.size(); i++) {
                        if (i > 0) sa.append("+");
                        sa.append(f(as.get(i), 2));
                    }
                    sa.append("}{").append(as.size()).append("}=").append(f(abar, 2))
                            .append("\\ \\mathrm{cm/s^2}$");
                    o.p("dyn_abar", sa.toString());
                }

                double[] ft = fitOf(vtp);
                if (ft != null) {
                    double aVt = ft[1] * 1000;
                    o.v("dyn_vt", "a = " + f(aVt, 2) + " cm/s²，v₀ = " + f(ft[0], 2) + " cm/s，r = " + f(ft[2], 5));
                    double ea = (!Double.isNaN(abar) && abar > 0) ? Math.abs(aVt - abar) / abar * 100 : Double.NaN;
                    double ev = (!Double.isNaN(v0bar) && v0bar > 0) ? Math.abs(ft[0] - v0bar) / v0bar * 100 : Double.NaN;
                    o.p("dyn_vt", "最小二乘拟合 $v=v_0+at$（$x=t/\\mathrm{ms}$，$y=v/(\\mathrm{cm/s})$，"
                            + "n = " + (int) ft[3] + "）\n"
                            + "$b=" + f(ft[1], 5) + "\\ \\mathrm{cm/(s\\cdot ms)}$，"
                            + "$a=1000b=" + f(aVt, 2) + "\\ \\mathrm{cm/s^2}$\n"
                            + "$v_0=" + f(ft[0], 2) + "\\ \\mathrm{cm/s}$，$r=" + f(ft[2], 5) + "$\n"
                            + "$E_a=" + (Double.isNaN(ea) ? "\\text{—}" : f(ea, 2) + "\\%")
                            + "$，$E_{v_0}=" + (Double.isNaN(ev) ? "\\text{—}" : f(ev, 2) + "\\%") + "$");
                } else {
                    o.v("dyn_vt", "-");
                    o.p("dyn_vt", "在表1填入至少 2 组 vᵢ、tᵢ 后自动拟合");
                }

                double[] fs = fitOf(stp);
                if (fs != null) {
                    double aSt = fs[1] * 2000;
                    o.v("dyn_st", "a = " + f(aSt, 2) + " cm/s²，v₀ = " + f(fs[0], 2) + " cm/s，r = " + f(fs[2], 5));
                    double ea = (!Double.isNaN(abar) && abar > 0) ? Math.abs(aSt - abar) / abar * 100 : Double.NaN;
                    double ev = (!Double.isNaN(v0bar) && v0bar > 0) ? Math.abs(fs[0] - v0bar) / v0bar * 100 : Double.NaN;
                    o.p("dyn_st", "$\\frac{S}{t}=v_0+\\frac{1}{2}at$，拟合 $y=a+bx$"
                            + "（$x=t/\\mathrm{ms}$，$y=s/t/(\\mathrm{cm/s})$，n = " + (int) fs[3] + "）\n"
                            + "$b=\\frac{1}{2}a=" + f(fs[1], 5) + "\\ \\mathrm{cm/(s\\cdot ms)}$，"
                            + "$a=2000b=" + f(aSt, 2) + "\\ \\mathrm{cm/s^2}$\n"
                            + "$v_0=" + f(fs[0], 2) + "\\ \\mathrm{cm/s}$，$r=" + f(fs[2], 5) + "$\n"
                            + "$E_a=" + (Double.isNaN(ea) ? "\\text{—}" : f(ea, 2) + "\\%")
                            + "$，$E_{v_0}=" + (Double.isNaN(ev) ? "\\text{—}" : f(ev, 2) + "\\%") + "$");
                } else {
                    o.v("dyn_st", "-");
                    o.p("dyn_st", "在表1填入 sᵢ 与至少 2 组 tᵢ 后自动拟合");
                }

                List<Double> ths = new ArrayList<Double>();
                List<Double> ams = new ArrayList<Double>();
                List<Double> Fs = new ArrayList<Double>();
                for (int i = 1; i <= 6; i++) {
                    double tv = in.d("DYN_th" + i), av = in.d("DYN_A" + i);
                    if (Double.isNaN(tv) || tv <= 0 || Double.isNaN(av) || av <= 0) continue;
                    double sv = Math.sin(tv * Math.PI / 180);
                    ths.add(sv);
                    ams.add(av / 100);
                    Fs.add(mstd / 1000 * gstd * sv);
                }

                int n2 = ths.size();
                double gbar = Double.NaN, eg = Double.NaN, mbar = Double.NaN, rr = Double.NaN;
                if (n2 == 6) {
                    double num1 = (ams.get(5) + ams.get(4) + ams.get(3)) - (ams.get(2) + ams.get(1) + ams.get(0));
                    double den = (ths.get(5) + ths.get(4) + ths.get(3)) - (ths.get(2) + ths.get(1) + ths.get(0));
                    gbar = num1 / den;
                    o.v("dyn_g", "= " + f(gbar, 4) + " m/s²");
                    o.p("dyn_g", "$\\bar g=\\frac{(a_6+a_5+a_4)-(a_3+a_2+a_1)}"
                            + "{(\\sin\\theta_6+\\sin\\theta_5+\\sin\\theta_4)-(\\sin\\theta_3+\\sin\\theta_2+\\sin\\theta_1)}$\n"
                            + "$=\\frac{(" + f(ams.get(5), 4) + "+" + f(ams.get(4), 4) + "+"
                            + f(ams.get(3), 4) + ")-(" + f(ams.get(2), 4) + "+" + f(ams.get(1), 4)
                            + "+" + f(ams.get(0), 4) + ")}{(" + f(ths.get(5), 4) + "+"
                            + f(ths.get(4), 4) + "+" + f(ths.get(3), 4) + ")-(" + f(ths.get(2), 4)
                            + "+" + f(ths.get(1), 4) + "+" + f(ths.get(0), 4) + ")}"
                            + "=" + f(gbar, 4) + "\\ \\mathrm{m/s^2}$");
                    eg = Math.abs(gbar - gstd) / gstd * 100;
                    o.v("dyn_Eg", "= " + f(eg, 2) + " %");
                    o.p("dyn_Eg", "$E_g=\\frac{|\\bar g-g_{标}|}{g_{标}}\\times100\\%=\\frac{|"
                            + f(gbar, 4) + "-" + num(gstd) + "|}{" + num(gstd)
                            + "}\\times100\\%=" + f(eg, 2) + "\\%$");
                } else {
                    o.v("dyn_g", "需 6 组");
                    o.v("dyn_Eg", "-");
                    o.p("dyn_g", "表2 需填满 6 组 θᵢ、aᵢ 后按逐差法计算");
                    o.p("dyn_Eg", "-");
                }

                if (n2 >= 2) {
                    double ab = 0, Fb = 0;
                    for (int i = 0; i < n2; i++) {
                        ab += ams.get(i);
                        Fb += Fs.get(i);
                    }
                    ab /= n2;
                    Fb /= n2;
                    double saF = 0, sa2 = 0, sF2 = 0;
                    for (int i = 0; i < n2; i++) {
                        saF += ams.get(i) * Fs.get(i);
                        sa2 += ams.get(i) * ams.get(i);
                        sF2 += Fs.get(i) * Fs.get(i);
                    }
                    double EaF = saF / n2, Ea2 = sa2 / n2, EF2 = sF2 / n2;
                    double numM = ab * Fb - EaF, denM = ab * ab - Ea2;
                    mbar = denM != 0 ? numM / denM : Double.NaN;
                    double rDen = Math.sqrt((Ea2 - ab * ab) * (EF2 - Fb * Fb));
                    rr = rDen > 0 ? (EaF - ab * Fb) / rDen : Double.NaN;

                    o.v("dyn_m", Double.isNaN(mbar) ? "-" : "= " + f(mbar, 4) + " kg（" + f(mbar * 1000, 1) + " g）");
                    o.p("dyn_m", "最小二乘拟合 $F=ma$（a 已化为 $\\mathrm{m/s^2}$，n = " + n2 + "）\n"
                            + "$\\bar a=" + f(ab, 4) + "\\ \\mathrm{m/s^2}$，$\\bar F=" + f(Fb, 4)
                            + "\\ \\mathrm{N}$\n"
                            + "$m=\\frac{\\bar a\\bar F-\\overline{aF}}{\\bar a^2-\\overline{a^2}}"
                            + "=\\frac{" + f(ab * Fb, 5) + "-" + f(EaF, 5) + "}{" + f(ab * ab, 5)
                            + "-" + f(Ea2, 5) + "}=" + f(mbar, 4) + "\\ \\mathrm{kg}$\n"
                            + "滑块标签 $m_{标}=" + num(mstd) + "\\ \\mathrm{g}$");
                    o.v("dyn_r", Double.isNaN(rr) ? "-" : "= " + f(rr, 5));
                    if (!Double.isNaN(rr)) {
                        o.p("dyn_r", "$r=\\frac{\\overline{aF}-\\bar a\\bar F}"
                                + "{\\sqrt{(\\overline{a^2}-\\bar a^2)(\\overline{F^2}-\\bar F^2)}}"
                                + "=\\frac{" + f(EaF, 5) + "-" + f(ab * Fb, 5) + "}{\\sqrt{("
                                + f(Ea2, 5) + "-" + f(ab * ab, 5) + ")("
                                + f(EF2, 5) + "-" + f(Fb * Fb, 5) + ")}}=" + f(rr, 5) + "$");
                    }
                } else {
                    o.v("dyn_m", "-");
                    o.v("dyn_r", "-");
                    o.p("dyn_m", "表2 至少填 2 组 θᵢ、aᵢ 后自动拟合");
                }

                if (!Double.isNaN(gbar) || !Double.isNaN(mbar)) {
                    StringBuilder sb = new StringBuilder();
                    if (!Double.isNaN(gbar)) {
                        sb.append("ḡ = ").append(f(gbar, 4)).append(" m/s²");
                        if (!Double.isNaN(eg)) sb.append("（E_g = ").append(f(eg, 2)).append(" %）");
                    }
                    if (!Double.isNaN(mbar)) {
                        if (sb.length() > 0) sb.append("；");
                        sb.append("m̄ ≈ ").append(f(mbar * 1000, 1)).append(" g（r = ")
                                .append(Double.isNaN(rr) ? "—" : f(rr, 4)).append("）");
                    }
                    o.fin = sb.toString();
                } else {
                    o.fin = "等待输入...";
                }
            }
        };
        return d;
    }

    private static double[] fitOf(List<double[]> pts) {
        int n = pts.size();
        if (n < 2) return null;
        double[] xs = new double[n], ys = new double[n];
        for (int i = 0; i < n; i++) {
            xs[i] = pts.get(i)[0];
            ys[i] = pts.get(i)[1];
        }
        return linFit(xs, ys);
    }

    // =====================================================================
    // 10. 弦振动（驻波）
    // =====================================================================

    private static ExpDef stringWave() {
        ExpDef d = new ExpDef("string", "弦振动研究", "力学");
        d.note = "弦线张力 $T=k(M+m_0)g$。\n"
                + "移动支撑板改变弦长，每次重新调频找到驻波；$v=\\frac{2Lf}{n}$。\n"
                + "改变砝码质量或槽位即改变张力；$v_测=\\frac{2Lf}{n}$，"
                + "$v_理=\\sqrt{T/\\rho}$。"
                + "\n（网页版这个实验的脚本绑错了变量，填了不会出结果，这里是按物理公式重写的。）";
        d.fin("弦振动结果");

        d.group("系统参数", 2)
                .f("STR_g", "重力加速度 g (m/s²)", "9.7988")
                .f("STR_m0", "挂钩质量 m₀ (g)", "3")
                .f("STR_k", "张力杆槽位倍数 k", "3")
                .f("STR_rho", "弦线静态线密度 ρ (g/m)", "1.030");

        d.group("表1 · 固定 L、M，改变驱动频率找 4 个共振", 2)
                .f("STR_L", "弦长 L (m)", "0.600")
                .f("STR_M", "砝码质量 M (g)", "50")
                .f("STR_f1", "f₁ (Hz)", "32.4")
                .f("STR_f2", "f₂ (Hz)", "64.9")
                .f("STR_f3", "f₃ (Hz)", "97.2")
                .f("STR_f4", "f₄ (Hz)", "129.7");

        d.group("表2 · 固定 T，n=1，改变弦长", 2);
        double[] Ls = {40, 50, 60, 70, 80};
        double[] Lf = {48.6, 38.9, 32.4, 27.8, 24.3};
        for (int i = 0; i < 5; i++) {
            d.groups.get(d.groups.size() - 1).f("STR_L" + (i + 1), "L" + (i + 1) + " (cm)", num(Ls[i]));
            d.groups.get(d.groups.size() - 1).f("STR_Lf" + (i + 1), "f" + (i + 1) + " (Hz)", num(Lf[i]));
        }

        d.group("表3 · 固定 L，n=1，改变张力", 2);
        double[] Ts = {0.8, 1.2, 1.6, 2.0, 2.4};
        double[] Tf = {23.2, 28.4, 32.8, 36.7, 40.2};
        for (int i = 0; i < 5; i++) {
            d.groups.get(d.groups.size() - 1).f("STR_T" + (i + 1), "T" + (i + 1) + " (N)", num(Ts[i]));
            d.groups.get(d.groups.size() - 1).f("STR_Tf" + (i + 1), "f" + (i + 1) + " (Hz)", num(Tf[i]));
        }

        d.out("s_T", "弦线张力 T");
        d.out("s_v1", "表1 各阶波速");
        d.out("s_vth", "理论波速 √(T/ρ)");
        d.out("s_rho", "反算线密度 ρ");
        d.out("s_v2", "表2 波速（变弦长）");
        d.out("s_v3", "表3 波速（变张力）");

                ExpDef.ChartDef scl = d.chart("弦长 - 共振频率", "弦长 L (cm)", "共振频率 f (Hz)");
        scl.add("实测");
        ExpDef.ChartDef sct = d.chart("张力 - 共振频率", "张力 T (N)", "共振频率 f (Hz)");
        sct.add("实测");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                double[] Ls = {40, 50, 60, 70, 80};
                double[] Ts = {0.8, 1.2, 1.6, 2.0, 2.4};
                for (int k = 1; k <= 5; k++) {
                    double lf = in.d("STR_Lf" + k);
                    if (!Double.isNaN(lf)) d.charts.get(0).series.get(0).p(Ls[k - 1], lf);
                    double tf = in.d("STR_Tf" + k);
                    if (!Double.isNaN(tf)) d.charts.get(1).series.get(0).p(Ts[k - 1], tf);
                }
            }
        };
d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double g = in.d("STR_g", 9.7988);
                double m0 = in.d("STR_m0", 3);
                double k = in.d("STR_k", 3);
                double rhoG = in.d("STR_rho", 1.030);
                double L = in.d("STR_L", 0.600);
                double M = in.d("STR_M", 50);

                double T = k * (M + m0) / 1000 * g;
                o.v("s_T", "= " + f(T, 4) + " N");
                o.p("s_T", "$T=\\frac{k(M+m_0)g}{1000}=\\frac{" + num(k) + "\\times("
                        + num(M) + "+" + num(m0) + ")\\times" + num(g) + "}{1000}="
                        + f(T, 4) + "\\ \\mathrm{N}$");

                double rho = rhoG / 1000;
                double vth = Math.sqrt(T / rho);

                StringBuilder p1 = new StringBuilder(
                        "$n=1\\dots4$ 对应 4 个共振频率，$v=\\frac{2Lf}{n}$：\n");
                double sum = 0;
                int cnt = 0;
                for (int i = 1; i <= 4; i++) {
                    double fv = in.d("STR_f" + i);
                    if (Double.isNaN(fv) || fv <= 0) continue;
                    double v = 2 * L * fv / i;
                    sum += v;
                    cnt++;
                    p1.append("$n=").append(i).append("$：$f=").append(num(fv))
                            .append("\\ \\mathrm{Hz}\\rightarrow v=\\frac{2Lf}{n}=\\frac{2\\times")
                            .append(num(L)).append("\\times").append(num(fv)).append("}{").append(i)
                            .append("}=").append(f(v, 3)).append("\\ \\mathrm{m/s}$\n");
                }
                if (cnt > 0) {
                    double vbar = sum / cnt;
                    o.v("s_v1", "= " + f(vbar, 2) + " m/s（" + cnt + " 阶平均）");
                    p1.append("\n$\\bar v=").append(f(vbar, 3))
                            .append("\\ \\mathrm{m/s}$，理论 $\\sqrt{T/\\rho}=").append(f(vth, 3))
                            .append("\\ \\mathrm{m/s}$\n相对偏差 $=")
                            .append(f(Math.abs(vbar - vth) / vth * 100, 2)).append("\\%$");
                } else {
                    o.v("s_v1", "-");
                }
                o.p("s_v1", p1.toString());

                o.v("s_vth", "= " + f(vth, 2) + " m/s");
                o.p("s_vth", "$v=\\sqrt{\\frac{T}{\\rho}}=\\sqrt{\\frac{" + f(T, 4) + "}{"
                        + sciTex(rho) + "}}=" + f(vth, 3) + "\\ \\mathrm{m/s}$");

                double rhoCalc = T / (vth * vth);
                o.v("s_rho", "= " + f(rhoCalc * 1000, 4) + " g/m");
                o.p("s_rho", "$\\rho=\\frac{T}{v^2}=\\frac{" + f(T, 4) + "}{" + f(vth, 2)
                        + "^2}=" + sciTex(rhoCalc) + "\\ \\mathrm{kg/m}=" + f(rhoCalc * 1000, 4)
                        + "\\ \\mathrm{g/m}$");

                StringBuilder p2 = new StringBuilder("$n=1$，$v=2Lf$：\n");
                double s2 = 0;
                int c2 = 0;
                for (int i = 1; i <= 5; i++) {
                    double Li = in.d("STR_L" + i), fi = in.d("STR_Lf" + i);
                    if (Double.isNaN(Li) || Li <= 0 || Double.isNaN(fi) || fi <= 0) continue;
                    double v = 2 * (Li / 100) * fi;
                    s2 += v;
                    c2++;
                    p2.append("$L=").append(num(Li)).append("\\ \\mathrm{cm}$，$f=")
                            .append(num(fi)).append("\\ \\mathrm{Hz}\\rightarrow v=2Lf=")
                            .append(f(v, 3)).append("\\ \\mathrm{m/s}$\n");
                }
                if (c2 > 0) {
                    double v2 = s2 / c2;
                    o.v("s_v2", "= " + f(v2, 2) + " m/s（" + c2 + " 组平均）");
                    p2.append("\n$\\bar v=").append(f(v2, 3)).append("\\ \\mathrm{m/s}$");
                } else {
                    o.v("s_v2", "-");
                }
                o.p("s_v2", p2.toString());

                StringBuilder p3 = new StringBuilder("$n=1$，$v=2Lf$（L 取表1弦长）：\n");
                double s3 = 0;
                int c3 = 0;
                for (int i = 1; i <= 5; i++) {
                    double Ti = in.d("STR_T" + i), fi = in.d("STR_Tf" + i);
                    if (Double.isNaN(Ti) || Ti <= 0 || Double.isNaN(fi) || fi <= 0) continue;
                    double v = 2 * L * fi;
                    s3 += v;
                    c3++;
                    p3.append("$T=").append(num(Ti)).append("\\ \\mathrm{N}$，$f=")
                            .append(num(fi)).append("\\ \\mathrm{Hz}\\rightarrow v=2Lf=")
                            .append(f(v, 3)).append("\\ \\mathrm{m/s}$（$\\rho=\\frac{T}{v^2}=")
                            .append(f(Ti / (v * v) * 1000, 4)).append("\\ \\mathrm{g/m}$）\n");
                }
                if (c3 > 0) {
                    double v3 = s3 / c3;
                    o.v("s_v3", "= " + f(v3, 2) + " m/s（" + c3 + " 组平均）");
                    p3.append("\n$\\bar v=").append(f(v3, 3)).append("\\ \\mathrm{m/s}$");
                } else {
                    o.v("s_v3", "-");
                }
                o.p("s_v3", p3.toString());

                o.fin = "v(表1) ≈ " + (cnt > 0 ? f(sum / cnt, 2) : "—") + " m/s，理论 " + f(vth, 2) + " m/s";
            }
        };
        return d;
    }

    // =====================================================================
    // 11. 刚体转动惯量
    // =====================================================================

    private static ExpDef inertia() {
        ExpDef d = new ExpDef("inertia", "刚体转动惯量的测定", "力学");
        d.note = "两圆柱体对称插入载物台距中心 $d$ 的插孔。每个位置取 3 组砝码"
                + "（5 / 20 / 20 g），塔轮半径统一 20 mm。测得系统 $J$ 扣除空台 $J_0$ 后"
                + "与理论值 $J_理=m_cr_c^2+2m_cd^2$ 比较，用 $J$ 的相对误差 $E$ 判定，"
                + "$E<10\\%$ 即验证成立。\n"
                + "$J=mR\\cdot\\frac{g-R\\beta_1}{\\beta_1-\\beta_2}$，β₁ 为正、β₂ 为负。";
        d.fin("验证结果");

        d.group("仪器与几何参数", 3)
                .f("IN_g", "g (m/s²)", "9.7988")
                .f("IN_RB", "圆盘半径 R_B (mm)", "100")
                .f("IN_Rin", "圆环内半径 R_in (mm)", "90")
                .f("IN_Rout", "圆环外半径 R_out (mm)", "100")
                .f("IN_rc", "圆柱半径 r_c (mm)", "15");

        d.group("器件质量", 2)
                .f("IN_m0", "挂钩质量 m₀ (g)", "43")
                .f("IN_MB", "圆盘质量 M_B (g)", "485")
                .f("IN_MR", "圆环质量 M_R (g)", "367")
                .f("IN_mc", "圆柱质量 m_c (g)", "150");

        double[] am = {5, 10, 20};
        double[] ab1 = {1.767, 1.975, 2.353};
        ExpDef.Group g1 = d.group("第1组 · 空载转台（R = 20 mm）", 3);
        for (int i = 0; i < 3; i++) {
            g1.f("IN_am" + (i + 1), "砝码 m" + (i + 1) + " (g)", num(am[i]));
            g1.f("IN_ab1" + (i + 1), "β₁" + (i + 1), num(ab1[i]));
            g1.f("IN_ab2" + (i + 1), "β₂" + (i + 1), "-0.100");
        }

        double[] bm = {5, 10, 20, 5, 10, 20};
        double[] bb1 = {1.159, 1.299, 1.554, 1.470, 1.645, 1.966};
        ExpDef.Group g2 = d.group("第2组 · 圆盘（20 mm 三档 + 25 mm 三档）", 3);
        for (int i = 0; i < 6; i++) {
            g2.f("IN_bm" + (i + 1), "m" + (i + 1) + " (g)", num(bm[i]));
            g2.f("IN_bb1" + (i + 1), "β₁·" + (i + 1), num(bb1[i]));
            g2.f("IN_bb2" + (i + 1), "β₂·" + (i + 1), "-0.100");
        }

        double[] bb1c = {1.045, 1.170, 1.397, 1.322, 1.479, 1.765};
        ExpDef.Group g3 = d.group("第3组 · 圆环（20 mm 三档 + 25 mm 三档）", 3);
        for (int i = 0; i < 6; i++) {
            g3.f("IN_cm" + (i + 1), "m" + (i + 1) + " (g)", num(bm[i]));
            g3.f("IN_cb1" + (i + 1), "β₁·" + (i + 1), num(bb1c[i]));
            g3.f("IN_cb2" + (i + 1), "β₂·" + (i + 1), "-0.080");
        }

        double[] dd = {50, 50, 50, 75, 75, 75};
        double[] dm = {5, 20, 20, 5, 20, 20};
        double[] db1 = {1.512, 2.034, 2.020, 1.289, 1.736, 1.727};
        ExpDef.Group g4 = d.group("第4组 · 验证平行轴定理（d = 50 / 75 mm）", 3);
        for (int i = 0; i < 6; i++) {
            g4.f("IN_dd" + (i + 1), "d" + (i + 1) + " (mm)", num(dd[i]));
            g4.f("IN_dm" + (i + 1), "m" + (i + 1) + " (g)", num(dm[i]));
            g4.f("IN_db1" + (i + 1), "β₁·" + (i + 1), num(db1[i]));
        }
        ExpDef.Group g4b = d.group("第4组 · β₂", 3);
        for (int i = 0; i < 6; i++) g4b.f("IN_db2" + (i + 1), "β₂·" + (i + 1), "-0.100");

        d.out("i_J0", "空台 J₀");
        d.out("i_bavg", "圆盘系统平均 J̄");
        d.out("i_bJ", "圆盘 J盘 = J̄ − J₀");
        d.out("i_bth", "圆盘理论值");
        d.out("i_berr", "E₁");
        d.out("i_cavg", "圆环系统平均 J̄");
        d.out("i_cJ", "圆环 J环 = J̄ − J₀");
        d.out("i_cth", "圆环理论值");
        d.out("i_cerr", "E₂");
        d.out("i_d1", "d = 50 mm 测得 J");
        d.out("i_d2", "d = 75 mm 测得 J");
        d.out("i_dth", "平行轴理论值");
        d.out("i_dE", "相对误差 E");

        d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double gv = in.d("IN_g");
                double g = (Double.isNaN(gv) || gv <= 0) ? 9.7988 : gv;
                double m0v = in.d("IN_m0");
                double m0 = (Double.isNaN(m0v) || m0v < 0) ? 43 : m0v;
                double MBv = in.d("IN_MB");
                double MB = (Double.isNaN(MBv) || MBv <= 0) ? 485 : MBv;
                double RBv = in.d("IN_RB");
                double RB = (Double.isNaN(RBv) || RBv <= 0) ? 100 : RBv;
                double MRv = in.d("IN_MR");
                double MR = (Double.isNaN(MRv) || MRv <= 0) ? 367 : MRv;
                double Riv = in.d("IN_Rin");
                double Rin = (Double.isNaN(Riv) || Riv <= 0) ? 90 : Riv;
                double Rov = in.d("IN_Rout");
                double Rout = (Double.isNaN(Rov) || Rov <= 0) ? 100 : Rov;
                double mcv = in.d("IN_mc");
                double mc = (Double.isNaN(mcv) || mcv <= 0) ? 150 : mcv;
                double rcv = in.d("IN_rc");
                double rc = (Double.isNaN(rcv) || rcv <= 0) ? 15 : rcv;

                // 第1组
                List<Double> ja = new ArrayList<Double>();
                StringBuilder p0 = new StringBuilder();
                for (int i = 1; i <= 3; i++) {
                    double mf = in.d("IN_am" + i), b1 = in.d("IN_ab1" + i), b2 = in.d("IN_ab2" + i);
                    double J = jof(mf + m0, 20, b1, b2, g);
                    if (Double.isNaN(J)) continue;
                    ja.add(J);
                    p0.append("第").append(i).append("次（$m_总=").append(f(mf + m0, 1))
                            .append("\\ \\mathrm{g}$，$R=20\\ \\mathrm{mm}$）：$").append(scx(J))
                            .append("$\n");
                }
                double J0 = mean(ja);
                if (!ja.isEmpty()) {
                    o.v("i_J0", "= " + scr(J0) + "（" + ja.size() + " 次平均）");
                    p0.append("\n$J_0=\\frac{").append(f(ja.get(0) * 1e3, 4));
                    for (int i = 1; i < ja.size(); i++) p0.append("+").append(f(ja.get(i) * 1e3, 4));
                    p0.append("}{").append(ja.size()).append("}=").append(f(J0 * 1e3, 4))
                            .append("\\times10^{-3}\\ \\mathrm{kg\\cdot m^2}$");
                    o.p("i_J0", p0.toString());
                } else {
                    o.v("i_J0", "-");
                    o.p("i_J0", "填入砝码质量、β₁（正）、β₂（负）后自动计算");
                }

                // 第2组
                List<Double> jb = new ArrayList<Double>();
                for (int i = 1; i <= 6; i++) {
                    double Rmm = i <= 3 ? 20 : 25;
                    double J = jof(in.d("IN_bm" + i) + m0, Rmm, in.d("IN_bb1" + i), in.d("IN_bb2" + i), g);
                    if (!Double.isNaN(J)) jb.add(J);
                }
                double bTh = 0.5 * (MB / 1000) * Math.pow(RB / 1000, 2);
                o.v("i_bth", "= " + scr(bTh));
                o.p("i_bth", "$J_盘=\\frac{1}{2}M_BR_B^2=\\frac{1}{2}\\times" + f(MB / 1000, 3)
                        + "\\times(" + f(RB / 1000, 3) + ")^2=" + f(bTh * 1e3, 4)
                        + "\\times10^{-3}\\ \\mathrm{kg\\cdot m^2}$");

                if (!jb.isEmpty()) {
                    double Jbb = mean(jb);
                    o.v("i_bavg", "= " + scr(Jbb) + "（" + jb.size() + " 次平均）");
                    o.p("i_bavg", "$\\bar J=" + f(Jbb * 1e3, 4)
                        + "\\times10^{-3}\\ \\mathrm{kg\\cdot m^2}$");
                    if (!Double.isNaN(J0)) {
                        double Jb2 = Jbb - J0;
                        o.v("i_bJ", "= " + scr(Jb2));
                        o.p("i_bJ", "$J_盘=\\bar J-J_0=" + scx(Jbb) + "-" + scx(J0) + "="
                        + scx(Jb2) + "$");
                        double e1 = Math.abs(Jb2 - bTh) / bTh * 100;
                        o.v("i_berr", "= " + f(e1, 2) + " %");
                        o.p("i_berr", "$E_1=\\frac{|J_盘-J_理|}{J_理}\\times100\\%"
                        + "=\\frac{|" + f(Jb2 * 1e3, 4) + "-" + f(bTh * 1e3, 4) + "|}{"
                        + f(bTh * 1e3, 4) + "}\\times100\\%=" + f(e1, 2) + "\\%$");
                    } else {
                        o.v("i_bJ", "需先完成第1组");
                        o.p("i_bJ", "-");
                        o.v("i_berr", "-");
                        o.p("i_berr", "-");
                    }
                } else {
                    o.v("i_bavg", "-");
                    o.v("i_bJ", "-");
                    o.v("i_berr", "-");
                    o.p("i_bavg", "填入 β₁、β₂ 后自动计算");
                }

                // 第3组
                List<Double> jc = new ArrayList<Double>();
                for (int i = 1; i <= 6; i++) {
                    double Rmm = i <= 3 ? 20 : 25;
                    double J = jof(in.d("IN_cm" + i) + m0, Rmm, in.d("IN_cb1" + i), in.d("IN_cb2" + i), g);
                    if (!Double.isNaN(J)) jc.add(J);
                }
                double cTh = 0.5 * (MR / 1000) * (Math.pow(Rin / 1000, 2) + Math.pow(Rout / 1000, 2));
                o.v("i_cth", "= " + scr(cTh));
                o.p("i_cth", "$J_环=\\frac{1}{2}M_R(R_{in}^2+R_{out}^2)"
                        + "=\\frac{1}{2}\\times" + f(MR / 1000, 3) + "\\times[(" + f(Rin / 1000, 3)
                        + ")^2+(" + f(Rout / 1000, 3) + ")^2]=" + f(cTh * 1e3, 4)
                        + "\\times10^{-3}\\ \\mathrm{kg\\cdot m^2}$");

                if (!jc.isEmpty()) {
                    double Jcb = mean(jc);
                    o.v("i_cavg", "= " + scr(Jcb) + "（" + jc.size() + " 次平均）");
                    o.p("i_cavg", "$\\bar J=" + f(Jcb * 1e3, 4)
                        + "\\times10^{-3}\\ \\mathrm{kg\\cdot m^2}$");
                    if (!Double.isNaN(J0)) {
                        double Jc = Jcb - J0;
                        o.v("i_cJ", "= " + scr(Jc));
                        o.p("i_cJ", "$J_环=\\bar J-J_0=" + scx(Jcb) + "-" + scx(J0) + "="
                        + scx(Jc) + "$");
                        double e2 = Math.abs(Jc - cTh) / cTh * 100;
                        o.v("i_cerr", "= " + f(e2, 2) + " %");
                        o.p("i_cerr", "$E_2=\\frac{|J_环-J_理|}{J_理}\\times100\\%"
                        + "=\\frac{|" + f(Jc * 1e3, 4) + "-" + f(cTh * 1e3, 4) + "|}{"
                        + f(cTh * 1e3, 4) + "}\\times100\\%=" + f(e2, 2) + "\\%$");
                    } else {
                        o.v("i_cJ", "需先完成第1组");
                        o.v("i_cerr", "-");
                        o.p("i_cJ", "-");
                    }
                } else {
                    o.v("i_cavg", "-");
                    o.v("i_cJ", "-");
                    o.v("i_cerr", "-");
                    o.p("i_cavg", "填入 β₁、β₂ 后自动计算");
                }

                // 第4组
                List<Double>[] jd = new List[]{new ArrayList<Double>(), new ArrayList<Double>()};
                List<Double>[] dl = new List[]{new ArrayList<Double>(), new ArrayList<Double>()};
                for (int i = 1; i <= 6; i++) {
                    int gi = i <= 3 ? 0 : 1;
                    double dv = in.d("IN_dd" + i);
                    double J = jof(in.d("IN_dm" + i) + m0, 20, in.d("IN_db1" + i), in.d("IN_db2" + i), g);
                    if (!Double.isNaN(dv) && dv > 0) dl[gi].add(dv);
                    if (!Double.isNaN(J)) jd[gi].add(J);
                }
                double[] dJ = new double[2];
                double[] dTh = new double[2];
                double[] dE = new double[2];
                boolean both = true;
                for (int k = 0; k < 2; k++) {
                    if (jd[k].isEmpty() || dl[k].isEmpty() || Double.isNaN(J0)) {
                        both = false;
                        continue;
                    }
                    double Jbar = mean(jd[k]);
                    double dbar = mean(dl[k]);
                    dJ[k] = Jbar - J0;
                    dTh[k] = (mc / 1000) * Math.pow(rc / 1000, 2) + 2 * (mc / 1000) * Math.pow(dbar / 1000, 2);
                    dE[k] = Math.abs(dJ[k] - dTh[k]) / dTh[k] * 100;
                    o.v("i_d" + (k + 1), "= " + scr(dJ[k]) + "（d = " + f(dbar, 0) + " mm）");
                    o.p("i_d" + (k + 1), "该位置 " + jd[k].size() + " 次：$\\bar J="
                            + f(Jbar * 1e3, 4) + "\\times10^{-3}\\ \\mathrm{kg\\cdot m^2}$\n"
                            + "$J_测=\\bar J-J_0=" + scx(Jbar) + "-" + scx(J0) + "="
                            + scx(dJ[k]) + "$");
                }
                if (both) {
                    o.v("i_dth", "d=50：" + scr(dTh[0]) + "，d=75：" + scr(dTh[1]));
                    o.p("i_dth", "$J_理=m_cr_c^2+2m_cd^2$\n"
                            + "$d=50\\ \\mathrm{mm}$：$" + scx(dTh[0]) + "$"
                            + "\n$d=75\\ \\mathrm{mm}$：$" + scx(dTh[1]) + "$\n"
                            + "（$m_c=" + f(mc / 1000, 3) + "\\ \\mathrm{kg}$，$r_c="
                            + f(rc / 1000, 3) + "\\ \\mathrm{m}$）");
                    o.v("i_dE", "= " + f(dE[0], 2) + " %（50）／" + f(dE[1], 2) + " %（75）");
                    o.p("i_dE", "$E=\\frac{|J_测-J_理|}{J_理}\\times100\\%$\n"
                            + "$d=50\\ \\mathrm{mm}$：" + f(dE[0], 2) + "\\%\n"
                            + "$d=75\\ \\mathrm{mm}$：" + f(dE[1], 2) + "\\%");
                    boolean pass = dE[0] < 10 && dE[1] < 10;
                    o.fin = "E(50) = " + f(dE[0], 2) + " %，E(75) = " + f(dE[1], 2) + " % —— "
                            + (pass ? "均小于 10 %，平行轴定理得到验证" : "超过 10 %，请检查数据");
                } else {
                    o.v("i_dth", "-");
                    o.p("i_dth", "两个位置各需 3 次数据");
                    o.v("i_dE", "-");
                    o.p("i_dE", "-");
                    o.fin = "等待输入...";
                }
            }
        };
        return d;
    }

    private static double jof(double mG, double Rmm, double b1, double b2, double g) {
        if (!isFin(mG) || mG <= 0 || !isFin(b1) || b1 <= 0 || !isFin(b2) || b2 >= 0) return Double.NaN;
        return (mG / 1000) * (Rmm / 1000) * (g - (Rmm / 1000) * b1) / (b1 - b2);
    }

    private static boolean isFin(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }

    /** 转动惯量统一用 ×10⁻³ kg·m² 表示。 */
    private static String scr(double J) {
        return f(J * 1e3, 4) + "×10⁻³ kg·m²";
    }

    /** 转动惯量的 LaTeX 写法，自带 $ 定界符。 */
    private static String scx(double J) {
        return f(J * 1e3, 4) + "\\times10^{-3}\\ \\mathrm{kg\\cdot m^2}";
    }

    // =====================================================================
    // 12. 声速的测定
    // =====================================================================

    private static ExpDef sound() {
        ExpDef d = new ExpDef("sound", "声速的测定", "声学");
        d.note = "数据按 正₁→反₁→正₂→反₂→… 交替合并为 12 个位置后逐差（与报告处理一致）。\n"
                + "三种方法：驻波法逐差、相位比较法逐差、时差法线性回归。";
        d.fin("声速结果");

        d.group("信号频率", 1).f("SND_f", "超声频率 f (kHz)", "35.530");

        double[] z = {52.633, 57.489, 62.570, 67.428, 72.112, 78.917,
                82.683, 87.519, 92.258, 97.197, 102.159, 107.087};
        ExpDef.Group gz = d.group("方法一 · 共振干涉法（12 个波腹位置，mm）", 3);
        for (int i = 0; i < 12; i++) gz.f("SND_z" + (i + 1), "x" + (i + 1), num(z[i]));

        double[] p = {55.069, 65.009, 75.091, 85.618, 95.163, 105.102};
        double[] pf = {62.663, 72.271, 81.999, 91.913, 101.672, 111.520};
        ExpDef.Group gp = d.group("方法二 · 相位比较法 正相位置 (mm)", 3);
        for (int i = 0; i < 6; i++) gp.f("SND_p" + (i + 1), "正相 " + (i + 1), num(p[i]));
        ExpDef.Group gpf = d.group("方法二 · 相位比较法 反相位置 (mm)", 3);
        for (int i = 0; i < 6; i++) gpf.f("SND_pf" + (i + 1), "反相 " + (i + 1), num(pf[i]));

        double[] sx = {59.385, 65.151, 70.693, 76.959, 83.972, 92.070};
        double[] st = {316, 330, 348, 372, 386, 407};
        ExpDef.Group gt = d.group("方法三 · 时差法（x 与对应 t）", 2);
        for (int i = 0; i < 6; i++) {
            gt.f("SND_x" + (i + 1), "x" + (i + 1) + " (mm)", num(sx[i]));
            gt.f("SND_t" + (i + 1), "t" + (i + 1) + " (μs)", num(st[i]));
        }

        d.out("snd_z_lam", "驻波法 λ");
        d.out("snd_z_v", "驻波法声速 v");
        d.out("snd_z_u", "驻波法 U_v");
        d.out("snd_p_lam", "相位法 λ");
        d.out("snd_p_v", "相位法声速 v");
        d.out("snd_p_u", "相位法 U_v");
        d.out("snd_t_k", "时差法斜率 K");
        d.out("snd_t_v", "时差法声速 v");
        d.out("snd_t_a", "时差法截距 a");
        d.out("snd_t_r", "相关系数 r");

                ExpDef.ChartDef sc = d.chart("驻波法：波腹位置", "序号 n", "位置 z (mm)");
        sc.add("实测");
        sc.add("拟合直线");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                int n = 0;
                double sx = 0, sy = 0, sxx = 0, sxy = 0;
                double[] xs = new double[12], ys = new double[12];
                for (int k = 1; k <= 12; k++) {
                    double v = in.d("SND_z" + k);
                    if (Double.isNaN(v) || v <= 0) continue;
                    xs[n] = k;
                    ys[n] = v;
                    sx += k; sy += v; sxx += k * k; sxy += k * v;
                    n++;
                }
                if (n < 2) return;
                double b = (n * sxy - sx * sy) / (n * sxx - sx * sx);
                double a = (sy - b * sx) / n;
                for (int k = 0; k < n; k++) {
                    d.charts.get(0).series.get(0).p(xs[k], ys[k]);
                }
                d.charts.get(0).series.get(1).p(1, a + b);
                d.charts.get(0).series.get(1).p(12, a + b * 12);
            }
        };
d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double fv = in.d("SND_f");
                double f = (Double.isNaN(fv) || fv <= 0) ? 35.530 : fv;

                List<Double> zl = new ArrayList<Double>();
                for (int i = 1; i <= 12; i++) {
                    double x = in.d("SND_z" + i);
                    if (!Double.isNaN(x) && x > 0) zl.add(x);
                }
                if (zl.size() == 12) {
                    chafia(o, zl, f, "snd_z_lam", "snd_z_v", "snd_z_u", "驻波法");
                } else {
                    o.v("snd_z_lam", zl.isEmpty() ? "-" : "已填 " + zl.size() + "/12");
                    o.v("snd_z_v", "-");
                    o.v("snd_z_u", "-");
                    o.p("snd_z_lam", "填满 12 个波腹位置后自动逐差");
                }

                List<Double> pl = new ArrayList<Double>();
                for (int i = 1; i <= 6; i++) {
                    double a = in.d("SND_p" + i), b = in.d("SND_pf" + i);
                    if (!Double.isNaN(a) && a > 0) pl.add(a);
                    if (!Double.isNaN(b) && b > 0) pl.add(b);
                }
                if (pl.size() == 12) {
                    chafia(o, pl, f, "snd_p_lam", "snd_p_v", "snd_p_u", "相位法");
                } else {
                    o.v("snd_p_lam", pl.isEmpty() ? "-" : "已填 " + pl.size() + "/12");
                    o.v("snd_p_v", "-");
                    o.v("snd_p_u", "-");
                    o.p("snd_p_lam", "正相、反相各 6 个位置填满后自动逐差");
                }

                List<double[]> pts = new ArrayList<double[]>();
                for (int i = 1; i <= 6; i++) {
                    double x = in.d("SND_x" + i), t = in.d("SND_t" + i);
                    if (!Double.isNaN(x) && !Double.isNaN(t) && x > 0 && t > 0) pts.add(new double[]{t, x});
                }
                double[] ft = fitOf(pts);
                if (ft != null) {
                    o.v("snd_t_k", "= " + f(ft[1], 5) + " mm/μs");
                    o.v("snd_t_v", "= " + f(ft[1] * 1000, 2) + " m/s");
                    o.v("snd_t_a", "= " + f(ft[0], 2) + " mm");
                    o.v("snd_t_r", "= " + f(ft[2], 6));

                    int n = pts.size();
                    double st_ = 0, sx_ = 0, stt = 0, stx = 0, sxx = 0;
                    for (int i = 0; i < n; i++) {
                        double t = pts.get(i)[0], x = pts.get(i)[1];
                        st_ += t;
                        sx_ += x;
                        stt += t * t;
                        stx += t * x;
                        sxx += x * x;
                    }
                    double den = n * stt - st_ * st_;
                    double K = (n * stx - st_ * sx_) / den;
                    double A = (sx_ - K * st_) / n;
                    double r = (n * stx - st_ * sx_) / Math.sqrt(den * (n * sxx - sx_ * sx_));
                    o.p("snd_t_k", "最小二乘拟合 $x=a+Kt$（$x/\\mathrm{mm}$，$t/\\mathrm{\\mu s}$，n = "
                            + n + "）\n"
                            + "$\\sum t_i=" + f(st_, 0) + "$，$\\sum x_i=" + f(sx_, 3)
                            + "$，$\\sum t_i^2=" + f(stt, 0) + "$，$\\sum t_ix_i=" + f(stx, 1)
                            + "$，$\\sum x_i^2=" + f(sxx, 3) + "$\n"
                            + "$K=\\frac{n\\sum t_ix_i-\\sum t_i\\sum x_i}{n\\sum t_i^2-(\\sum t_i)^2}"
                            + "=\\frac{" + n + "\\times" + f(stx, 1) + "-" + f(st_, 0) + "\\times"
                            + f(sx_, 3) + "}{" + n + "\\times" + f(stt, 0) + "-" + f(st_, 0)
                            + "^2}=" + f(K, 5) + "\\ \\mathrm{mm/\\mu s}$\n"
                            + "$a=\\bar x-K\\bar t=" + f(A, 2) + "\\ \\mathrm{mm}$，$r="
                            + f(r, 6) + "$\n"
                            + "$v=K=" + f(K * 1000, 2) + "\\ \\mathrm{m/s}$");

                    o.p("snd_t_v", "$v=K\\times1000=" + f(ft[1], 5) + "\\times1000="
                            + f(ft[1] * 1000, 2) + "\\ \\mathrm{m/s}$");
                    o.p("snd_t_a", "$a=\\bar x-K\\bar t=\\frac{\\sum x_i-K\\sum t_i}{n}"
                            + "=\\frac{" + f(sx_, 3) + "-" + f(K, 5) + "\\times" + f(st_, 0)
                            + "}{" + n + "}=" + f(A, 2) + "\\ \\mathrm{mm}$");
                    o.p("snd_t_r", "$r=\\frac{n\\sum t_ix_i-\\sum t_i\\sum x_i}"
                            + "{\\sqrt{[n\\sum t_i^2-(\\sum t_i)^2][n\\sum x_i^2-(\\sum x_i)^2]}}"
                            + "=\\frac{" + n + "\\times" + f(stx, 1) + "-" + f(st_, 0)
                            + "\\times" + f(sx_, 3) + "}{\\sqrt{[" + n + "\\times" + f(stt, 0)
                            + "-" + f(st_, 0) + "^2][" + n + "\\times" + f(sxx, 3) + "-"
                            + f(sx_, 3) + "^2]}}=" + f(r, 6) + "$");
                    o.fin = "v(驻波) " + (zl.size() == 12 ? "见上" : "—")
                            + " ／ v(相位) " + (pl.size() == 12 ? "见上" : "—")
                            + " ／ v(时差) = " + f(ft[1] * 1000, 2) + " m/s，r = " + f(ft[2], 6);
                } else {
                    o.v("snd_t_k", "-");
                    o.v("snd_t_v", "-");
                    o.v("snd_t_a", "-");
                    o.v("snd_t_r", "-");
                    o.p("snd_t_k", "至少填 2 组 x、t 后自动拟合");
                    o.fin = "等待输入...";
                }
            }
        };
        return d;
    }

    private static void chafia(ExpDef.Res o, List<Double> arr, double f, String idLam, String idV, String idU, String tag) {
        double[] pairs = new double[6];
        double sum = 0;
        for (int k = 0; k < 6; k++) {
            pairs[k] = arr.get(k + 6) - arr.get(k);
            sum += pairs[k];
        }
        double dbar = sum / 6;
        double lam = dbar / 3;
        double v = lam * f;

        double ss = 0;
        for (int k = 0; k < 6; k++) ss += (pairs[k] - dbar) * (pairs[k] - dbar);
        double Sd = Math.sqrt(ss / 5);
        double Ud = Sd / Math.sqrt(6);
        double Ul = Ud / 3;
        double Uv = f * Ul;

        o.v(idLam, "= " + f(lam, 4) + " mm");
        StringBuilder p1 = new StringBuilder(
                "逐差法（相邻波腹间距 $\\lambda/2$，每组 $x_{i+6}-x_i$ 含 6 个半波长）：\n"
                        + "$\\Delta=\\frac{1}{6}\\sum_{i=1}^{6}(x_{i+6}-x_i)=\\frac{");
        for (int k = 0; k < 6; k++) {
            if (k > 0) p1.append("+");
            p1.append(f(pairs[k], 3));
        }
        p1.append("}{6}=").append(f(dbar, 4)).append("\\ \\mathrm{mm}$\n")
                .append("$\\lambda=\\frac{\\Delta}{3}=").append(f(lam, 4)).append("\\ \\mathrm{mm}$");
        o.p(idLam, p1.toString());

        o.v(idV, "= " + f(v, 2) + " m/s");
        o.p(idV, tag + "：$v=\\lambda f=" + f(lam, 4) + "\\ \\mathrm{mm}\\times" + f(f, 3)
                + "\\ \\mathrm{kHz}=" + f(v, 2) + "\\ \\mathrm{m/s}$");

        o.v(idU, "= " + f(Uv, 2) + " m/s");
        o.p(idU, "$S_\\Delta=\\sqrt{\\frac{\\sum(\\Delta_i-\\bar\\Delta)^2}{n-1}}="
                + f(Sd, 4) + "\\ \\mathrm{mm}$\n"
                + "$U_\\Delta=\\frac{S_\\Delta}{\\sqrt{6}}=" + f(Ud, 4) + "\\ \\mathrm{mm}$\n"
                + "$U_\\lambda=\\frac{U_\\Delta}{3}=" + f(Ul, 4) + "\\ \\mathrm{mm}$\n"
                + "$U_v=fU_\\lambda=" + f(f, 3) + "\\times" + f(Ul, 4) + "=" + f(Uv, 2)
                + "\\ \\mathrm{m/s}$（仅 A 类）\n"
                + "结果：$v=(" + f(v, 1) + "\\pm" + f(Uv, 1) + ")\\ \\mathrm{m/s}$，相对不确定度 $"
                + f(Uv / v * 100, 2) + "\\%$");
    }

    // =====================================================================
    // 13. 光栅衍射
    // =====================================================================

    private static ExpDef grating() {
        ExpDef d = new ExpDef("grating", "用光栅特性测量光谱波长", "光学");
        d.note = "角度按「度」「分」两栏填，程序自动合成 度+分/60。";
        d.fin("光栅结果");

        d.group("系统参数", 2)
                .f("GR_k", "衍射级次 k", "1")
                .f("GR_dy", "游标分度值 Δ仪 (′)", "4")
                .f("GR_lamNa", "钠黄光波长 λ钠 (nm)", "589.3")
                .f("GR_N", "光栅刻线数 N (条/mm)", "300");

        double[] ad = {192, 192, 192, 192, 192};
        double[] am = {0, 0, 0, 0, 4};
        double[] zd = {202, 202, 202, 202, 202};
        double[] zm = {16, 12, 16, 16, 16};
        double[] nd = {212, 212, 212, 212, 212};
        double[] nm = {20, 24, 20, 20, 16};
        ExpDef.Group ga = d.group("实验一 · 钠灯（求光栅常数 d）", 3);
        for (int i = 0; i < 5; i++) {
            ga.f("GR_a" + (i + 1) + "pd", "α₊₁ 度 " + (i + 1), num(ad[i]));
            ga.f("GR_a" + (i + 1) + "pm", "α₊₁ 分 " + (i + 1), num(am[i]));
            ga.f("GR_a" + (i + 1) + "zd", "α₀ 度 " + (i + 1), num(zd[i]));
            ga.f("GR_a" + (i + 1) + "zm", "α₀ 分 " + (i + 1), num(zm[i]));
            ga.f("GR_a" + (i + 1) + "nd", "α₋₁ 度 " + (i + 1), num(nd[i]));
            ga.f("GR_a" + (i + 1) + "nm", "α₋₁ 分 " + (i + 1), num(nm[i]));
        }

        double[] bpd = {192, 192, 192, 192, 192};
        double[] bpm = {44, 44, 44, 44, 44};
        double[] bzd = {202, 202, 202, 202, 202};
        double[] bzm = {16, 12, 16, 16, 16};
        double[] bnd = {211, 211, 211, 211, 211};
        double[] bnm = {36, 40, 36, 40, 36};
        ExpDef.Group gb = d.group("实验二 · 汞灯（已知 d，求波长 λ）", 3);
        for (int i = 0; i < 5; i++) {
            gb.f("GR_b" + (i + 1) + "pd", "α₊₁ 度 " + (i + 1), num(bpd[i]));
            gb.f("GR_b" + (i + 1) + "pm", "α₊₁ 分 " + (i + 1), num(bpm[i]));
            gb.f("GR_b" + (i + 1) + "zd", "α₀ 度 " + (i + 1), num(bzd[i]));
            gb.f("GR_b" + (i + 1) + "zm", "α₀ 分 " + (i + 1), num(bzm[i]));
            gb.f("GR_b" + (i + 1) + "nd", "α₋₁ 度 " + (i + 1), num(bnd[i]));
            gb.f("GR_b" + (i + 1) + "nm", "α₋₁ 分 " + (i + 1), num(bnm[i]));
        }

        d.out("gr_a_th", "实验一 衍射角 θ̄");
        d.out("gr_a_u", "实验一 U_θ");
        d.out("gr_a_d", "光栅常数 d");
        d.out("gr_a_ud", "U_d");
        d.out("gr_a_E", "E_d");
        d.out("gr_b_th", "实验二 衍射角 θ̄");
        d.out("gr_b_u", "实验二 U_θ");
        d.out("gr_b_lam", "汞灯波长 λ");
        d.out("gr_b_ul", "U_λ");
        d.out("gr_b_E", "E_λ");

        d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double kv = in.d("GR_k");
                double k = (Double.isNaN(kv) || kv <= 0) ? 1 : kv;
                double dyv = in.d("GR_dy");
                double dy = (Double.isNaN(dyv) || dyv <= 0) ? 4 : dyv;
                double lnv = in.d("GR_lamNa");
                double lamNa = (Double.isNaN(lnv) || lnv <= 0) ? 589.3 : lnv;
                double Nv = in.d("GR_N");
                double N = (Double.isNaN(Nv) || Nv <= 0) ? 300 : Nv;

                double dB = 1e6 / N;
                double UB = (dy / 60) * (Math.PI / 180) / Math.sqrt(3);

                project(in, o, "a", k, dB, UB, lamNa, N, dy, true);
                project(in, o, "b", k, dB, UB, lamNa, N, dy, false);

                o.fin = "d = " + (o.vals.containsKey("gr_a_d") ? o.vals.get("gr_a_d").replace("= ", "") : "—")
                        + "，λ = " + (o.vals.containsKey("gr_b_lam") ? o.vals.get("gr_b_lam").replace("= ", "") : "—");
            }
        };
        return d;
    }

    private static void project(ExpDef.In in, ExpDef.Res o, String pre, double k,
                                double dB, double UB, double lamNa, double N, double dy, boolean modeD) {
        List<Double> th = new ArrayList<Double>();
        StringBuilder pt = new StringBuilder(
                "$\\theta_{+1}=|\\alpha_0-\\alpha_{+1}|$，$\\theta_{-1}=|\\alpha_0-\\alpha_{-1}|$，"
                        + "$\\theta=\\frac{\\theta_{+1}+\\theta_{-1}}{2}$：\n");
        for (int i = 1; i <= 5; i++) {
            double ap = grDeg(in, "GR_" + pre + i + "p");
            double az = grDeg(in, "GR_" + pre + i + "z");
            double an = grDeg(in, "GR_" + pre + i + "n");
            if (Double.isNaN(ap) || Double.isNaN(az) || Double.isNaN(an)) continue;
            double tp = Math.abs(az - ap);
            double tn = Math.abs(az - an);
            double t = (tp + tn) / 2;
            th.add(t);
            pt.append("第").append(i).append("次：$\\theta_{+1}=").append(grTex(tp))
                    .append("$，$\\theta_{-1}=").append(grTex(tn))
                    .append("$，$\\theta=").append(grTex(t)).append("$\n");
        }

        String sid = "gr_" + pre + "_";
        int n = th.size();
        if (n < 2) {
            o.v(sid + "th", n == 0 ? "-" : "已填 " + n + "/5 次");
            o.p(sid + "th", "5 次测量中至少填 2 组 α₊₁、α₀、α₋₁");
            o.v(sid + "u", "-");
            o.p(sid + "u", "-");
            o.v(sid + "E", "-");
            o.p(sid + "E", "-");
            if (modeD) {
                o.v(sid + "d", "-");
                o.p(sid + "d", "-");
                o.v(sid + "ud", "-");
                o.p(sid + "ud", "-");
            } else {
                o.v(sid + "lam", "-");
                o.p(sid + "lam", "-");
                o.v(sid + "ul", "-");
                o.p(sid + "ul", "-");
            }
            return;
        }

        double sum = 0;
        for (int i = 0; i < n; i++) sum += th.get(i);
        double thbar = sum / n;
        double s2 = 0;
        for (int i = 0; i < n; i++) s2 += Math.pow(th.get(i) - thbar, 2);
        double UA = Math.sqrt(s2 / (n * (n - 1))) * Math.PI / 180;
        double Uth = Math.sqrt(UA * UA + UB * UB);
        double thRad = thbar * Math.PI / 180;

        o.v(sid + "th", "= " + grFmt(thbar) + "（" + f(thbar, 4) + "°）");
        pt.append("\n$\\bar\\theta=").append(grTex(thbar)).append("$（$")
                .append(f(thbar, 4)).append("^{\\circ}$）");
        o.p(sid + "th", pt.toString());

        o.v(sid + "u", "= " + ex(Uth, 3) + " rad");
        o.p(sid + "u", "$U_A=\\sqrt{\\frac{\\sum(\\theta_i-\\bar\\theta)^2}{n(n-1)}}="
                + f(Math.sqrt(s2 / (n * (n - 1))), 5) + "^{\\circ}=" + sciTex(UA)
                + "\\ \\mathrm{rad}$\n"
                + "$U_B=\\frac{\\Delta_{仪}}{\\sqrt{3}}=\\frac{" + num(dy) + "^{\\prime}}{\\sqrt{3}}="
                + sciTex(UB) + "\\ \\mathrm{rad}$\n"
                + "$U_\\theta=\\sqrt{U_A^2+U_B^2}=" + sciTex(Uth) + "\\ \\mathrm{rad}$");

        if (modeD) {
            double dd = k * lamNa / Math.sin(thRad);
            double Ud = dd * (Math.cos(thRad) / Math.sin(thRad)) * Uth;
            o.v(sid + "d", "= " + f(dd, 2) + " nm");
            o.p(sid + "d", "$d=\\frac{k\\lambda_{钠}}{\\sin\\bar\\theta}=\\frac{" + num(k)
                    + "\\times" + num(lamNa) + "\\ \\mathrm{nm}}{\\sin " + grTex(thbar) + "}="
                    + f(dd, 2) + "\\ \\mathrm{nm}$");
            o.v(sid + "ud", "= " + f(Ud, 2) + " nm");
            o.p(sid + "ud", "$U_d=d\\cot\\bar\\theta\\,U_\\theta=" + f(dd, 2) + "\\times"
                    + f(Math.cos(thRad) / Math.sin(thRad), 4) + "\\times" + sciTex(Uth) + "="
                    + f(Ud, 2) + "\\ \\mathrm{nm}$");
            double Ed = Math.abs(dd) > 0 ? Ud / dd * 100 : Double.NaN;
            o.v(sid + "E", Double.isNaN(Ed) ? "-" : "= " + f(Ed, 2) + " %");
            o.p(sid + "E", "$E_d=\\frac{U_d}{d}\\times100\\%=\\frac{" + f(Ud, 2) + "}{"
                    + f(dd, 2) + "}\\times100\\%=" + f(Ed, 2) + "\\%$");
        } else {
            double lam = dB * Math.sin(thRad) / k;
            double Ulam = (dB / k) * Math.cos(thRad) * Uth;
            o.v(sid + "lam", "= " + f(lam, 2) + " nm");
            o.p(sid + "lam", "$d=\\frac{1}{N}=\\frac{1}{" + num(N)
                    + "}\\ \\mathrm{mm}=" + f(dB, 2) + "\\ \\mathrm{nm}$\n"
                    + "$\\lambda=\\frac{d\\sin\\bar\\theta}{k}=\\frac{" + f(dB, 2)
                    + "\\times\\sin " + grTex(thbar) + "}{" + num(k) + "}=" + f(lam, 2)
                    + "\\ \\mathrm{nm}$");
            o.v(sid + "ul", "= " + f(Ulam, 2) + " nm");
            o.p(sid + "ul", "$U_\\lambda=\\frac{d}{k}\\cos\\bar\\theta\\,U_\\theta=\\frac{"
                    + f(dB, 2) + "}{" + num(k) + "}\\times" + f(Math.cos(thRad), 4) + "\\times"
                    + sciTex(Uth) + "=" + f(Ulam, 2) + "\\ \\mathrm{nm}$");
            double El = Math.abs(lam) > 0 ? Ulam / lam * 100 : Double.NaN;
            o.v(sid + "E", Double.isNaN(El) ? "-" : "= " + f(El, 2) + " %");
            o.p(sid + "E", "$E_\\lambda=\\frac{U_\\lambda}{\\lambda}\\times100\\%=\\frac{"
                    + f(Ulam, 2) + "}{" + f(lam, 2) + "}\\times100\\%=" + f(El, 2) + "\\%$");
        }
    }

    private static double grDeg(ExpDef.In in, String pre) {
        double dd = in.d(pre + "d"), mm = in.d(pre + "m");
        if (Double.isNaN(dd) || Double.isNaN(mm)) return Double.NaN;
        return dd + mm / 60;
    }

    /** 角度的 LaTeX 写法：19°12′ → 19^{\circ}12^{\prime}。 */
    private static String grTex(double deg) {
        if (!isFin(d0(deg))) return "-";
        long t = Math.round(deg * 60);
        String sign = t < 0 ? "-" : "";
        t = Math.abs(t);
        return sign + (t / 60) + "^{\\circ}" + (t % 60) + "^{\\prime}";
    }

    private static String grFmt(double deg) {
        if (!isFin(d0(deg))) return "—";
        long t = Math.round(deg * 60);
        String sign = t < 0 ? "−" : "";
        t = Math.abs(t);
        return sign + (t / 60) + "°" + (t % 60) + "′";
    }

    private static double d0(double v) {
        return v;
    }

    // =====================================================================
    // 14. 磁耦合共振（无线输电）
    // =====================================================================

    private static ExpDef magnetic() {
        ExpDef d = new ExpDef("magnetic", "磁耦合谐振式无线电力传输", "电磁学");
        d.note = "取 $f=2.14\\ \\mathrm{MHz}$，线圈 1、3 间距固定 20 cm，改变线圈 1–2 距离。\n"
                + "电容已给定 $C=10\\times10^3\\ \\mathrm{pF}=10000\\ \\mathrm{pF}$，"
                + "用 LC 表测出电感 $L$ 后由 $f_0=\\frac{1}{2\\pi\\sqrt{LC}}$ 算理论共振频率。\n"
                + "再看接收幅度随频率、距离、中继位置的分布。";
        d.fin("谐振与传输");

        d.group("系统参数", 2)
                .f("MG_L", "线圈电感 L (μH)", "3.1")
                .f("MG_C", "谐振电容 C (pF)", "1780");

        double[] fq = {1.74, 1.84, 1.94, 2.04, 2.14, 2.24, 2.34, 2.44, 2.54};
        double[] uu = {2.24, 3.20, 4.40, 6.04, 6.96, 6.08, 5.20, 4.00, 2.80};
        ExpDef.Group g1 = d.group("表1 · 幅度与频率（f / MHz，Vpp / V）", 2);
        for (int i = 0; i < 9; i++) {
            g1.f("MG_f" + (i + 1), "f" + (i + 1) + " (MHz)", num(fq[i]));
            g1.f("MG_u" + (i + 1), "Vpp" + (i + 1) + " (V)", num(uu[i]));
        }

        double[] dd = {15, 16, 17, 18, 19, 20, 21, 22, 23};
        double[] du = {6.96, 6.16, 5.44, 4.96, 4.48, 4.16, 3.76, 3.60, 3.28};
        ExpDef.Group g2 = d.group("表2 · 幅度与距离（d / cm，Vpp / V）", 2);
        for (int i = 0; i < 9; i++) {
            g2.f("MG_d" + (i + 1), "d" + (i + 1) + " (cm)", num(dd[i]));
            g2.f("MG_du" + (i + 1), "Vpp" + (i + 1) + " (V)", num(du[i]));
        }

        double[] rr = {3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14};
        double[] ru = {4.16, 4.56, 4.88, 4.96, 5.12, 5.44, 5.52, 5.60, 5.44, 5.12, 4.96, 4.48};
        ExpDef.Group g3 = d.group("表3 · 幅度与中继位置（cm，Vpp / V）", 2);
        for (int i = 0; i < 12; i++) {
            g3.f("MG_r" + (i + 1), "位置 " + (i + 1) + " (cm)", num(rr[i]));
            g3.f("MG_ru" + (i + 1), "Vpp" + (i + 1) + " (V)", num(ru[i]));
        }

        d.group("表4 · DIY 测电感", 2)
                .f("MG_Ldiy", "测得电感 L (mH)", "1.2")
                .f("MG_Cdiy", "电容 C (pF)", "10000");

        d.out("mg_f0", "理论谐振频率 f₀");
        d.out("mg_peak", "频率扫描峰值");
        d.out("mg_d", "距离衰减（15→23 cm）");
        d.out("mg_r", "中继最优位置");
        d.out("mg_diy", "DIY 理论 f₀");

        final ExpDef.ChartDef chMf = d.chart("幅度与频率", "f / MHz", "Vpp / V");
        final ExpDef.SeriesDef seMf = chMf.add("表1");
        final ExpDef.ChartDef chMd = d.chart("幅度与距离", "d / cm", "Vpp / V");
        final ExpDef.SeriesDef seMd = chMd.add("表2");
        final ExpDef.ChartDef chMr = d.chart("幅度与中继位置", "位置 / cm", "Vpp / V");
        final ExpDef.SeriesDef seMr = chMr.add("表3");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                for (int i = 1; i <= 9; i++) seMf.p(in.d("MG_f" + i), in.d("MG_u" + i));
                for (int i = 1; i <= 9; i++) seMd.p(in.d("MG_d" + i), in.d("MG_du" + i));
                for (int i = 1; i <= 12; i++) seMr.p(in.d("MG_r" + i), in.d("MG_ru" + i));
            }
        };

        d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double L = in.d("MG_L"), C = in.d("MG_C");
                double f0 = (ok(L) && ok(C)) ? 1 / (2 * Math.PI * Math.sqrt(L * 1e-6 * C * 1e-12)) : Double.NaN;
                o.v("mg_f0", isFin(f0) ? "= " + f(f0 / 1e6, 3) + " MHz" : "-");
                o.p("mg_f0", isFin(f0)
                        ? "$f_0=\\frac{1}{2\\pi\\sqrt{LC}}$\n$L=" + sciTex(L * 1e-6)
                        + "\\ \\mathrm{H}$，$C=" + sciTex(C * 1e-12) + "\\ \\mathrm{F}$\n"
                        + "$f_0=" + f(f0 / 1e6, 3) + "\\ \\mathrm{MHz}$"
                        : "-");

                double peakU = -1, peakF = Double.NaN;
                for (int i = 1; i <= 9; i++) {
                    double fv = in.d("MG_f" + i), uv = in.d("MG_u" + i);
                    if (ok(fv) && isFin(uv) && uv >= 0 && uv > peakU) {
                        peakU = uv;
                        peakF = fv;
                    }
                }
                o.v("mg_peak", isFin(peakF) ? "= " + f(peakF, 2) + " MHz 处 Vpp = " + f(peakU, 2) + " V" : "-");
                o.p("mg_peak", isFin(peakF)
                        ? "扫频峰值出现在 $f=" + f(peakF, 2) + "\\ \\mathrm{MHz}$，幅度 $U="
                        + f(peakU, 2) + "\\ \\mathrm{V}$\n与理论 $f_0$ 相差 "
                        + (isFin(f0) ? "$" + f(Math.abs(peakF - f0 / 1e6) / (f0 / 1e6) * 100, 2) + "\\%$" : "—")
                        : "-");

                double d1 = Double.NaN, d2 = Double.NaN;
                for (int i = 1; i <= 9; i++) {
                    double dv = in.d("MG_d" + i), uv = in.d("MG_du" + i);
                    if (!ok(dv) || !isFin(uv)) continue;
                    if (Double.isNaN(d1)) {
                        d1 = dv;
                        d2 = uv;
                    }
                }
                double lastU = Double.NaN;
                for (int i = 9; i >= 1; i--) {
                    double uv = in.d("MG_du" + i);
                    if (isFin(uv)) {
                        lastU = uv;
                        break;
                    }
                }
                o.v("mg_d", isFin(lastU) && isFin(d2)
                        ? "近处 " + f(d2, 2) + " V → 远处 " + f(lastU, 2) + " V" : "-");
                o.p("mg_d", isFin(lastU) && isFin(d2)
                        ? "接收幅度随距离单调下降：最远点衰减到近处的 "
                        + f(lastU / d2 * 100, 1) + " %" : "-");

                double peakR = -1, peakRp = Double.NaN;
                for (int i = 1; i <= 12; i++) {
                    double rv = in.d("MG_r" + i), uv = in.d("MG_ru" + i);
                    if (ok(rv) && isFin(uv) && uv >= 0 && uv > peakR) {
                        peakR = uv;
                        peakRp = rv;
                    }
                }
                o.v("mg_r", isFin(peakRp) ? "= " + f(peakRp, 0) + " cm 处 Vpp = " + f(peakR, 2) + " V" : "-");
                o.p("mg_r", isFin(peakRp)
                        ? "中继线圈放在 " + f(peakRp, 0) + " cm 时接收幅度最大（" + f(peakR, 2) + " V）"
                        : "-");

                double Ld = in.d("MG_Ldiy"), Cd = in.d("MG_Cdiy");
                double fd = (ok(Ld) && ok(Cd)) ? 1 / (2 * Math.PI * Math.sqrt(Ld * 1e-3 * Cd * 1e-12)) : Double.NaN;
                o.v("mg_diy", isFin(fd) ? "= " + f(fd / 1000, 2) + " kHz" : "-");
                o.p("mg_diy", isFin(fd)
                        ? "$f_0=\\frac{1}{2\\pi\\sqrt{LC}}$\n$L=" + sciTex(Ld * 1e-3)
                        + "\\ \\mathrm{H}$，$C=" + sciTex(Cd * 1e-12) + "\\ \\mathrm{F}$\n"
                        + "$f_0=" + f(fd / 1000, 2) + "\\ \\mathrm{kHz}$"
                        : "-");

                StringBuilder sb = new StringBuilder();
                if (isFin(f0)) sb.append("f₀ = ").append(f(f0 / 1e6, 3)).append(" MHz");
                if (isFin(peakF)) {
                    if (sb.length() > 0) sb.append("；");
                    sb.append("峰值 ").append(f(peakF, 2)).append(" MHz（").append(f(peakU, 2)).append(" V）");
                }
                if (isFin(peakRp)) {
                    if (sb.length() > 0) sb.append("；");
                    sb.append("中继最优 ").append(f(peakRp, 0)).append(" cm（").append(f(peakR, 2)).append(" V）");
                }
                if (isFin(fd)) {
                    if (sb.length() > 0) sb.append("；");
                    sb.append("DIY f₀ = ").append(f(fd / 1000, 2)).append(" kHz");
                }
                o.fin = sb.length() == 0 ? "等待输入..." : sb.toString();
            }
        };
        return d;
    }

    // =====================================================================
    // 15. LabVIEW 虚拟仪器测重力加速度
    // =====================================================================

    private static ExpDef labview() {
        ExpDef d = new ExpDef("labview", "Labview虚拟仪器入门", "力学");
        d.note = "第 2 行填程序测得的拉力读数；第 3 行为理论拉力 "
                + "$F_理=m\\cdot g/1000$；图中「实测值」= 测量数据 − 空载读数 $F_0$；"
                + "第 4 行由实测值对砝码质量作最小二乘拟合得到，即实际拉力。\n"
                + "用砝码质量与拉力传感器读数作线性拟合，斜率即 g/1000（g 取 9.7 m/s²）。";
        d.fin("g 测量结果");

        d.group("零点与选项", 1)
                .f("LV_F0", "零点读数 F₀ (N)", "3.9865")
                .t("LV_zero", "扣除零点", true)
                .t("LV_inc0", "零点参与拟合", true);

        double[] meas = {3.9865, 4.4795, 5.4355, 6.4235, 7.3715, 8.3585,
                9.3135, 10.3015, 11.2555, 12.2405, 13.1975};
        int[] ms = {0, 50, 150, 250, 350, 450, 550, 650, 750, 850, 950};
        ExpDef.Group gm = d.group("拉力测量数据（砝码 0~950 g，11 点）", 3);
        for (int i = 0; i < 11; i++) {
            gm.f("LV_m" + (i + 1), ms[i] + " g", num(meas[i]));
        }

        d.out("lv_k", "斜率 k");
        d.out("lv_a", "截距 a");
        d.out("lv_g", "g 测量值");
        d.out("lv_r", "相关系数 r");
        d.out("lv_err", "相对误差");

                ExpDef.ChartDef lvc = d.chart("砝码质量 - 拉力", "砝码质量 m (g)", "拉力 F (N)");
        lvc.add("实测");
        lvc.add("拟合直线");
        d.chartFn = new ExpDef.ChartFn() {
            @Override
            public void run(ExpDef.In in) {
                int[] M = {0, 50, 150, 250, 350, 450, 550, 650, 750, 850, 950};
                double f0 = in.d("LV_F0", 0);
                boolean doZero = in.d("LV_zero", 0) >= 0.5;
                boolean incZero = in.d("LV_inc0", 1) >= 0.5;
                double sx = 0, sy = 0, sxx = 0, sxy = 0;
                int n = 0;
                for (int k = 0; k < 11; k++) {
                    double v = in.d("LV_m" + (k + 1));
                    if (Double.isNaN(v)) continue;
                    double shown = doZero ? (v - f0) : v;
                    d.charts.get(0).series.get(0).p(M[k], shown);
                    if (M[k] > 0 || incZero) {
                        sx += M[k]; sy += shown;
                        sxx += M[k] * M[k]; sxy += M[k] * shown;
                        n++;
                    }
                }
                if (n < 2) return;
                double b = (n * sxy - sx * sy) / (n * sxx - sx * sx);
                double a = (sy - b * sx) / n;
                d.charts.get(0).series.get(1).p(0, a);
                d.charts.get(0).series.get(1).p(950, a + b * 950);
            }
        };
d.calc = new ExpDef.CalcFn() {
            @Override
            public void run(ExpDef.In in, ExpDef.Res o) {
                double G0 = 9.7;
                int[] M = {0, 50, 150, 250, 350, 450, 550, 650, 750, 850, 950};
                double F0 = in.d("LV_F0", 0);
                boolean doZero = in.d("LV_zero", 0) >= 0.5;
                boolean incZero = in.d("LV_inc0", 1) >= 0.5;

                List<double[]> pts = new ArrayList<double[]>();
                List<double[]> fitPts = new ArrayList<double[]>();
                for (int i = 0; i < 11; i++) {
                    double v = in.d("LV_m" + (i + 1));
                    if (Double.isNaN(v)) continue;
                    double shown = doZero ? (v - F0) : v;
                    pts.add(new double[]{M[i], shown});
                    if (M[i] > 0 || incZero) fitPts.add(new double[]{M[i], shown});
                }

                double[] fit = fitOf(fitPts);
                if (fit == null) {
                    o.v("lv_k", "—");
                    o.v("lv_a", "—");
                    o.v("lv_g", "—");
                    o.v("lv_r", "—");
                    o.v("lv_err", "—");
                    o.p("lv_k", "至少填 2 个测量点");
                    o.fin = "等待输入...";
                    return;
                }

                double k = fit[1], b0 = fit[0], gm = k * 1000;
                o.v("lv_k", "= " + f(k, 6) + " N/g");
                o.v("lv_a", "= " + f(b0, 3) + " N");
                o.v("lv_g", "= " + f(gm, 3) + " m/s²");
                o.v("lv_r", "= " + f(fit[2], 6));

                double err = Math.abs(gm - G0) / G0 * 100;
                o.v("lv_err", "= " + f(err, 2) + " %");
                o.p("lv_err", "$E=\\frac{|g_测-9.7|}{9.7}\\times100\\%=\\frac{|" + f(gm, 3)
                        + "-9.7|}{9.7}\\times100\\%=" + f(err, 2) + "\\%$");

                int n = fitPts.size();
                double sm = 0, sF = 0, smm = 0, smF = 0;
                for (int i = 0; i < n; i++) {
                    double mv = fitPts.get(i)[0], fv = fitPts.get(i)[1];
                    sm += mv;
                    sF += fv;
                    smm += mv * mv;
                    smF += mv * fv;
                }
                double A = (sF - k * sm) / n;
                o.p("lv_k", "最小二乘拟合 $F=a+km$（$m/\\mathrm{g}$，$F/\\mathrm{N}$，N = " + n + "）\n"
                        + "$\\sum m_i=" + f(sm, 0) + "$，$\\sum F_i=" + f(sF, 4)
                        + "$，$\\sum m_i^2=" + f(smm, 0) + "$，$\\sum m_iF_i=" + f(smF, 1) + "$\n"
                        + "$k=\\frac{N\\sum m_iF_i-\\sum m_i\\sum F_i}{N\\sum m_i^2-(\\sum m_i)^2}="
                        + f(k, 6) + "\\ \\mathrm{N/g}$\n"
                        + "$a=\\bar F-k\\bar m=" + f(A, 3) + "\\ \\mathrm{N}$\n"
                        + "$g_测=1000k=" + f(gm, 3) + "\\ \\mathrm{m/s^2}$");

                o.p("lv_a", "$a=\\bar F-k\\bar m=\\frac{\\sum F_i-k\\sum m_i}{N}"
                        + "=\\frac{" + f(sF, 4) + "-" + f(k, 6) + "\\times" + f(sm, 0)
                        + "}{" + n + "}=" + f(A, 3) + "\\ \\mathrm{N}$");
                o.p("lv_r", "$r=\\frac{N\\sum m_iF_i-\\sum m_i\\sum F_i}"
                        + "{\\sqrt{[N\\sum m_i^2-(\\sum m_i)^2]\\cdot"
                        + "[N\\sum F_i^2-(\\sum F_i)^2]}}=\\mathbf{" + f(fit[2], 6) + "}$\n"
                        + "（$|r|\\to1$ 表示 m 与 F 高度线性，拟合可靠）");

                double th = 0;
                for (int i = 0; i < 11; i++) th += M[i] * G0 / 1000;
                o.p("lv_g", "理论值：g 取 $9.7\\ \\mathrm{m/s^2}$，$F=mg$\n"
                        + "$g_测=1000k=" + f(gm, 3) + "\\ \\mathrm{m/s^2}$\n"
                        + "拟合点数 " + n + (doZero
                        ? "，已扣除零点 $F_0=" + f(F0, 4) + "\\ \\mathrm{N}$" : "，未扣零点"));

                o.fin = "g测 = " + f(gm, 3) + " m/s²（真值 9.7，误差 " + f(err, 2) + " %）"
                        + (doZero ? "，已扣零点 " + f(F0, 4) + " N" : "");
            }
        };
        return d;
    }
}
