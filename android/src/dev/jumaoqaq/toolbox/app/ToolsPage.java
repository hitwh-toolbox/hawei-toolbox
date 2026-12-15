package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 平均值与不确定度、线性拟合、不确定度传递、单位换算。 */
public class ToolsPage {

    // ================= 平均值与不确定度 =================

    public static View average(final Activity a) {
        LinearLayout inner = Ui.column(a);

        inner.addView(Ui.title(a, "平均值与不确定度"));

        final LinearLayout inCard = Ui.card(a);
        inCard.addView(Ui.sectionTitle(a, "数据输入"));
        TextView tip = Ui.hint(a, "用空格、逗号或换行分隔，例如：1.234 1.235 1.233");
        tip.setPadding(0, 0, 0, Ui.dp(a, 8));
        inCard.addView(tip);

        final EditText data = Ui.input(a, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        data.setMinLines(4);
        data.setGravity(Gravity.TOP | Gravity.START);
        data.setTextSize(14);
        data.setHint("在这里粘贴或输入数据");
        inCard.addView(data, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final EditText unit = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        inCard.addView(Ui.fieldRow(a, "单位", null, unit));
        final EditText instr = Ui.numInput(a, "");
        inCard.addView(Ui.fieldRow(a, "Δ仪 仪器误差限", null, instr));
        inner.addView(inCard);

        final LinearLayout resCard = Ui.card(a);
        resCard.addView(Ui.sectionTitle(a, "计算结果"));

        final String[] ids = {"mean", "std", "ua", "ub", "uc", "er"};
        final String[] labels = {"N 数据个数", "平均值 x̄", "标准差 S", "U_A", "U_B", "U_C", "相对误差 E"};
        final Map<String, TextView> vals = new LinkedHashMap<String, TextView>();
        final Map<String, TexRich> procs = new LinkedHashMap<String, TexRich>();

        for (int i = 0; i < labels.length; i++) {
            final String key = i == 0 ? "n" : ids[i - 1];
            LinearLayout row = Ui.row(a);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(a, 9);
            row.setLayoutParams(rlp);
            // 和实验页同一处理：label 先占位，值再拿剩余宽度右对齐，别把 label 压成 0 宽
            TextView lab = Ui.tv(a, labels[i], 13, Ui.TEXT_SUB, false);
            lab.setSingleLine(true);
            row.addView(lab, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            final TextView v = Ui.tv(a, "-", 13, Ui.ACCENT, true);
            v.setGravity(Gravity.END);
            v.setTextIsSelectable(true);
            vals.put(key, v);
            row.addView(v, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            final TexRich proc = new TexRich(a, 13.5f, Ui.TEXT_SUB);
            proc.setPadding(Ui.dp(a, 10), Ui.dp(a, 9), Ui.dp(a, 10), Ui.dp(a, 10));
            proc.setBackgroundColor(0xFFF7FAFC);
            proc.setVisibility(View.GONE);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.topMargin = Ui.dp(a, 6);
            proc.setLayoutParams(plp);
            procs.put(key, proc);

            final TexRich fproc = proc;
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View x) {
                    if (!fproc.hasContent()) return;
                    fproc.setVisibility(fproc.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                }
            });

            resCard.addView(row);
            resCard.addView(proc);
        }

        final TextView fin = Ui.finalResult(a, "等待输入...");
        fin.setTextIsSelectable(true);
        resCard.addView(fin);

        final LinearLayout tableCard = Ui.card(a);
        tableCard.addView(Ui.sectionTitle(a, "逐项偏差"));
        final LinearLayout tbody = Ui.column(a);
        tableCard.addView(tbody);

        final TextView note = Ui.tv(a, "", 12.5f, Ui.TEXT_SUB, false);
        note.setLineSpacing(Ui.dp(a, 3), 1f);
        note.setPadding(Ui.dp(a, 2), Ui.dp(a, 10), Ui.dp(a, 2), 0);
        resCard.addView(note);

        inner.addView(resCard);
        inner.addView(tableCard);

        final ScrollView sv = Ui.scroll(a, inner);

        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable[] task = new Runnable[1];
        task[0] = new Runnable() {
            @Override
            public void run() {
                String raw = data.getText().toString();
                String[] toks = raw.split("[\\s,，、;；\\n\\r\\t]+");
                List<String> kept = new ArrayList<String>();
                List<Double> nums = new ArrayList<Double>();
                for (int i = 0; i < toks.length; i++) {
                    if (toks[i].length() == 0) continue;
                    double v = Calc.parse(toks[i]);
                    if (!Double.isNaN(v)) {
                        nums.add(v);
                        kept.add(toks[i]);
                    }
                }
                int n = nums.size();
                String un = unit.getText().toString().trim();
                double ins = Calc.parse(instr.getText().toString());
                boolean hasIns = !Double.isNaN(ins) && ins > 0;

                vals.get("n").setText(String.valueOf(n));
                procs.get("n").setSource(n == 0 ? "" : "共读入 " + n + " 个数据");

                if (n == 0) {
                    for (String k : ids) {
                        vals.get(k).setText("-");
                        procs.get(k).setSource("");
                        procs.get(k).setVisibility(View.GONE);
                    }
                    tbody.removeAllViews();
                    fin.setText("等待输入...");
                    note.setText("输入数据后自动计算。");
                    return;
                }

                double sum = 0;
                for (int i = 0; i < n; i++) sum += nums.get(i);
                double mean = sum / n;

                vals.get("mean").setText("= " + Calc.trim6(mean));
                procs.get("mean").setSource("$\\bar x=\\frac{\\sum x_i}{N}=\\frac{"
                        + Calc.fixed(sum, 6) + "}{" + n + "}=\\mathbf{" + Calc.fixed(mean, 6)
                        + "}$");

                tbody.removeAllViews();
                if (n > 1) {
                    double sq = 0;
                    for (int i = 0; i < n; i++) {
                        double dd = nums.get(i) - mean;
                        sq += dd * dd;

                        LinearLayout row = Ui.row(a);
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        lp.topMargin = Ui.dp(a, 5);
                        row.setLayoutParams(lp);
                        row.addView(cell(a, String.valueOf(i + 1), 0.5f, Ui.TEXT_HINT));
                        row.addView(cell(a, kept.get(i), 1f, Ui.TEXT_MAIN));
                        row.addView(cell(a, Calc.fixed(dd, 4), 1f, Ui.TEXT_SUB));
                        row.addView(cell(a, Calc.fixed(dd * dd, 4), 1f, Ui.TEXT_SUB));
                        tbody.addView(row);
                    }
                    double std = Math.sqrt(sq / (n - 1));
                    double ua = std / Math.sqrt(n);
                    double ub = hasIns ? ins / Math.sqrt(3) : 0;
                    double uc = Math.sqrt(ua * ua + ub * ub);

                    vals.get("std").setText("= " + Calc.trim6(std));
                    procs.get("std").setSource("$S=\\sqrt{\\frac{\\sum(x_i-\\bar x)^2}{N-1}}"
                            + "=\\sqrt{\\frac{" + Calc.fixed(sq, 6) + "}{" + (n - 1) + "}}"
                            + "=\\mathbf{" + Calc.fixed(std, 6) + "}$");

                    vals.get("ua").setText("= " + Calc.trim6(ua));
                    procs.get("ua").setSource("$U_A=\\frac{S}{\\sqrt{N}}=\\frac{"
                            + Calc.fixed(std, 6) + "}{\\sqrt{" + n + "}}=\\mathbf{"
                            + Calc.fixed(ua, 6) + "}$");

                    if (hasIns) {
                        vals.get("ub").setText("= " + Calc.trim6(ub));
                        procs.get("ub").setSource("$U_B=\\frac{\\Delta_{仪}}{\\sqrt{3}}=\\frac{"
                                + Calc.num(ins) + "}{\\sqrt{3}}=\\mathbf{" + Calc.fixed(ub, 6)
                                + "}$");
                    } else {
                        vals.get("ub").setText("-");
                        procs.get("ub").setSource("未填仪器误差限 $\\Delta_{仪}$，按仅有 A 类不确定度处理");
                    }

                    vals.get("uc").setText("= " + Calc.trim6(uc));
                    procs.get("uc").setSource("$U_C=\\sqrt{U_A^2+U_B^2}=\\sqrt{"
                            + Calc.fixed(ua, 6) + "^2+" + Calc.fixed(ub, 6) + "^2}"
                            + "=\\mathbf{" + Calc.fixed(uc, 6) + "}$");

                    boolean erOk = Math.abs(mean) > 0;
                    double er = erOk ? uc / Math.abs(mean) * 100 : Double.NaN;
                    vals.get("er").setText(erOk ? "= " + Calc.fixed(er, 2) + " %" : "-");
                    procs.get("er").setSource(erOk ? "$E_r=\\frac{U_C}{|\\bar x|}\\times100\\%=\\frac{"
                            + Calc.fixed(uc, 6) + "}{" + Calc.fixed(Math.abs(mean), 4)
                            + "}\\times100\\%=\\mathbf{" + Calc.fixed(er, 2) + "\\%}$" : "");

                    double[] r = Calc.roundU(uc);
                    int dec = (int) r[1];
                    fin.setText("x = (" + Calc.fixed(mean, dec) + " ± " + Calc.fixed(r[0], dec) + ")"
                            + (un.length() > 0 ? " " + un : ""));

                    List<String> out = new ArrayList<String>();
                    for (int i = 0; i < n; i++) {
                        if (Math.abs(nums.get(i) - mean) > 3 * std) {
                            out.add("第" + (i + 1) + "个（" + kept.get(i) + "）");
                        }
                    }
                    if (out.isEmpty()) {
                        note.setText("共 " + n + " 个数据，无 3S 异常值。\n修约规则：U 取 1 位有效数字（首位为 1、2 时取 2 位），x̄ 末位与 U 对齐。");
                    } else {
                        StringBuilder sb = new StringBuilder("3S 准则提示：");
                        for (int i = 0; i < out.size(); i++) {
                            if (i > 0) sb.append("、");
                            sb.append(out.get(i));
                        }
                        sb.append(" 偏离超过 3S，建议复查。");
                        note.setText(sb.toString());
                    }
                    note.setTextColor(Ui.TEXT_SUB);
                } else {
                    double dd = 0;
                    LinearLayout row = Ui.row(a);
                    row.addView(cell(a, "1", 0.5f, Ui.TEXT_HINT));
                    row.addView(cell(a, kept.get(0), 1f, Ui.TEXT_MAIN));
                    row.addView(cell(a, "0.0000", 1f, Ui.TEXT_SUB));
                    row.addView(cell(a, "0.0000", 1f, Ui.TEXT_SUB));
                    tbody.addView(row);

                    for (String k : ids) {
                        if (k.equals("mean")) continue;
                        vals.get(k).setText("-");
                        procs.get(k).setSource("");
                        procs.get(k).setVisibility(View.GONE);
                    }
                    fin.setText("x = " + Calc.fixed(mean, 6) + (un.length() > 0 ? " " + un : ""));
                    note.setText("仅 1 个数据，无法计算标准差与不确定度。");
                }
            }
        };

        TextWatcher tw = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                h.removeCallbacks(task[0]);
                h.postDelayed(task[0], 150);
            }
        };
        data.addTextChangedListener(tw);
        unit.addTextChangedListener(tw);
        instr.addTextChangedListener(tw);

        sv.post(task[0]);
        return sv;
    }

    private static TextView cell(Activity a, String t, float w, int color) {
        TextView v = Ui.tv(a, t, 12.5f, color, false);
        v.setSingleLine(true);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w));
        return v;
    }

    // ================= 工具集合 =================

    public static View tools(final Activity a) {
        return tools(a, null);
    }

    public static View tools(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        inner.addView(Ui.title(a, "常用工具"));

        if (host != null) {
            LinearLayout avg = Ui.card(a);
            avg.setClickable(true);
            avg.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(average(a), "平均值与不确定度", true));
                }
            });
            avg.addView(Ui.sectionTitle(a, "平均值与不确定度"));
            TextView d = Ui.tv(a, "粘一串数据，出 x̄、S、U_A、U_B、U_C、E_r 和修约结果",
                    12.5f, Ui.TEXT_SUB, false);
            d.setLineSpacing(Ui.dp(a, 3), 1f);
            d.setPadding(0, Ui.dp(a, 4), 0, 0);
            avg.addView(d);
            inner.addView(avg);
        }

        inner.addView(fitCard(a));
        inner.addView(unitCard(a));

        return Ui.scroll(a, inner);
    }

    // ---- 线性拟合 ----

    private static View fitCard(final Activity a) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "线性最小二乘拟合"));
        TextView tip = Ui.hint(a, "每行一组，格式：x y（逗号或空格分隔）");
        tip.setPadding(0, 0, 0, Ui.dp(a, 8));
        card.addView(tip);

        final EditText data = Ui.input(a, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        data.setMinLines(4);
        data.setGravity(Gravity.TOP | Gravity.START);
        data.setTextSize(14);
        data.setHint("1 2.1\n2 3.9\n3 6.2");
        card.addView(data);

        final CheckBox origin = new CheckBox(a);
        origin.setText("过原点拟合 y = kx");
        origin.setTextSize(13);
        origin.setTextColor(Ui.TEXT_SUB);
        card.addView(origin);

        final EditText unit = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        card.addView(Ui.fieldRow(a, "k 的单位", null, unit));

        final TextView out = Ui.tv(a, "-", 14, Ui.ACCENT, true);
        out.setTextIsSelectable(true);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = Ui.dp(a, 10);
        out.setLayoutParams(olp);
        card.addView(out);

        final TextView proc = Ui.tv(a, "", 12, Ui.TEXT_SUB, false);
        proc.setLineSpacing(Ui.dp(a, 3), 1f);
        proc.setPadding(Ui.dp(a, 9), Ui.dp(a, 9), Ui.dp(a, 9), Ui.dp(a, 9));
        proc.setBackgroundColor(0xFFF7FAFC);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(a, 8);
        proc.setLayoutParams(plp);
        card.addView(proc);

        // 拟合直线图：数据点 + 拟合线（2.3.0 加）
        final ExpDef.ChartDef chart = new ExpDef.ChartDef("拟合直线", "x", "y");
        final ExpDef.SeriesDef sePts = chart.add("数据点");
        final ExpDef.SeriesDef seFit = chart.add("拟合线");
        final LineChart lc = new LineChart(a);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 200));
        clp.topMargin = Ui.dp(a, 12);
        card.addView(lc, clp);

        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable[] task = new Runnable[1];
        task[0] = new Runnable() {
            @Override
            public void run() {
                String raw = data.getText().toString();
                String[] lines = raw.split("[\\n\\r]+");
                List<Double> xs = new ArrayList<Double>(), ys = new ArrayList<Double>();
                for (int i = 0; i < lines.length; i++) {
                    String ln = lines[i].trim();
                    if (ln.length() == 0) continue;
                    String[] p = ln.split("[\\s,，、;；\\t]+");
                    if (p.length < 2) continue;
                    double x = Calc.parse(p[0]), y = Calc.parse(p[1]);
                    if (!Double.isNaN(x) && !Double.isNaN(y)) {
                        xs.add(x);
                        ys.add(y);
                    }
                }
                int n = xs.size();
                String u = unit.getText().toString().trim();
                if (n < 2) {
                    out.setText("-");
                    proc.setText("请至少输入 2 组数据，每行格式：x y");
                    return;
                }
                double sx = 0, sy = 0, sxx = 0, sxy = 0, syy = 0;
                for (int i = 0; i < n; i++) {
                    sx += xs.get(i);
                    sy += ys.get(i);
                    sxx += xs.get(i) * xs.get(i);
                    sxy += xs.get(i) * ys.get(i);
                    syy += ys.get(i) * ys.get(i);
                }
                boolean through = origin.isChecked();
                if (through) {
                    double k = sxy / sxx;
                    double ssr = 0;
                    for (int i = 0; i < n; i++) {
                        double e = ys.get(i) - k * xs.get(i);
                        ssr += e * e;
                    }
                    double sd = Math.sqrt(ssr / (n - 1));
                    double uk = sd / Math.sqrt(sxx);
                    out.setText(Calc.trimZeros("k = " + prec(k) + (isFin(uk) ? " ± " + prec2(uk) : "")
                            + (u.length() > 0 ? " " + u : "")));
                    proc.setText(Calc.trimZeros("过原点最小二乘：k = Σ(xy) / Σ(x²)\n"
                            + "= " + prec(sxy) + " / " + prec(sxx) + " = " + prec(k) + "\n"
                            + "剩余标准差 s = " + prec(sd) + "\n"
                            + "u_k = s/√(Σx²) = " + prec4(uk) + "\n"
                            + "数据点数 n = " + n));
                } else {
                    double den = n * sxx - sx * sx;
                    if (Math.abs(den) < 1e-15) {
                        out.setText("-");
                        proc.setText("所有 x 相同，无法拟合直线");
                        return;
                    }
                    double k = (n * sxy - sx * sy) / den;
                    double b = (sy - k * sx) / n;
                    double denr = Math.sqrt(den * (n * syy - sy * sy));
                    double r = denr > 0 ? ((n * sxy - sx * sy) / denr) : Double.NaN;
                    double r2 = r * r;
                    double xbar = sx / n, xdev = 0, ssr2 = 0;
                    for (int i = 0; i < n; i++) {
                        double e2 = ys.get(i) - k * xs.get(i) - b;
                        ssr2 += e2 * e2;
                        xdev += Math.pow(xs.get(i) - xbar, 2);
                    }
                    double s2 = n > 2 ? Math.sqrt(ssr2 / (n - 2)) : Double.NaN;
                    double uk = Double.NaN, ub = Double.NaN;
                    if (isFin(s2)) {
                        uk = s2 / Math.sqrt(xdev);
                        ub = s2 * Math.sqrt(1.0 / n + xbar * xbar / xdev);
                    }
                    out.setText(Calc.trimZeros("k = " + prec(k) + (isFin(uk) ? " ± " + prec2(uk) : "")
                            + (u.length() > 0 ? " " + u : "") + "\nb = " + prec(b)
                            + (isFin(ub) ? " ± " + prec2(ub) : "")));
                    proc.setText(Calc.trimZeros("普通最小二乘：\n"
                            + "k = (nΣxy − ΣxΣy) / (nΣx² − (Σx)²) = " + prec(k) + "\n"
                            + "b = (Σy − kΣx) / n = " + prec(b) + "\n"
                            + "r = " + (isFin(r) ? Calc.fixed(r, 6) : "-")
                            + "，R² = " + (isFin(r2) ? Calc.fixed(r2, 6) : "-") + "\n"
                            + (isFin(s2) ? ("剩余标准差 s = " + prec(s2) + "\n"
                            + "u_k = s/√(Σ(x−x̄)²) = " + prec4(uk) + "\n"
                            + "u_b = s·√(1/n + x̄²/Σ(x−x̄)²) = " + prec4(ub))
                            : "数据点太少（n≤2），未给出斜率/截距不确定度")
                            + "\n数据点数 n = " + n));
                }

                // 拟合直线图：数据点 + 拟合线（2.3.0 加）
                chart.clear();
                if (n >= 2) {
                    double kk = through ? sxy / sxx : Double.NaN;
                    double bb = 0;
                    if (!through) {
                        double den2 = n * sxx - sx * sx;
                        if (Math.abs(den2) > 1e-15) {
                            kk = (n * sxy - sx * sy) / den2;
                            bb = (sy - kk * sx) / n;
                        }
                    }
                    if (isFin(kk)) {
                        double xmin = Double.MAX_VALUE, xmax = -Double.MAX_VALUE;
                        for (int i = 0; i < n; i++) {
                            double x = xs.get(i);
                            sePts.p(x, ys.get(i));
                            if (x < xmin) xmin = x;
                            if (x > xmax) xmax = x;
                        }
                        seFit.p(xmin, kk * xmin + bb);
                        seFit.p(xmax, kk * xmax + bb);
                    }
                }
                lc.setData(chart);
            }
        };
        TextWatcher tw = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                h.removeCallbacks(task[0]);
                h.postDelayed(task[0], 160);
            }
        };
        data.addTextChangedListener(tw);
        unit.addTextChangedListener(tw);
        origin.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean v) {
                task[0].run();
            }
        });
        card.post(task[0]);
        return card;
    }

    private static boolean isFin(double v) {
        return !Double.isNaN(v) && !Double.isInfinite(v);
    }

    /** JS: toPrecision(6) 的近似。 */
    private static String prec(double v) {
        if (!isFin(v)) return "-";
        if (v == 0) return "0";
        double abs = Math.abs(v);
        if (abs >= 1e-4 && abs < 1e6) {
            int digits = (int) Math.floor(Math.log10(abs));
            int dec = Math.max(0, 5 - digits);
            return Calc.fixed(v, dec);
        }
        return Exps.ex(v, 5);
    }

    private static String prec4(double v) {
        if (!isFin(v)) return "-";
        if (v == 0) return "0";
        double abs = Math.abs(v);
        if (abs >= 1e-4 && abs < 1e6) {
            int digits = (int) Math.floor(Math.log10(abs));
            int dec = Math.max(0, 3 - digits);
            return Calc.fixed(v, dec);
        }
        return Exps.ex(v, 3);
    }

    private static String prec2(double v) {
        if (!isFin(v)) return "-";
        if (v == 0) return "0";
        double abs = Math.abs(v);
        if (abs >= 1e-4 && abs < 1e6) {
            int digits = (int) Math.floor(Math.log10(abs));
            int dec = Math.max(0, 1 - digits);
            return Calc.fixed(v, dec);
        }
        return Exps.ex(v, 1);
    }

    // ---- 不确定度传递 ----

    private static View uncCard(final Activity a) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "不确定度传递"));

        final Spinner sp = new Spinner(a);
        final String[] ops = {"加：y = x₁ + x₂", "减：y = x₁ − x₂", "乘：y = x₁·x₂",
                "除：y = x₁ / x₂", "幂：y = x₁ⁿ", "系数：y = k·x₁"};
        ArrayAdapter<String> ad = new ArrayAdapter<String>(a,
                android.R.layout.simple_spinner_item, ops);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(a, 4);
        card.addView(sp, slp);

        final EditText x1 = Ui.numInput(a, "");
        final EditText u1 = Ui.numInput(a, "");
        final EditText x2 = Ui.numInput(a, "");
        final EditText u2 = Ui.numInput(a, "");
        final EditText nn = Ui.numInput(a, "");
        final EditText kk = Ui.numInput(a, "");

        card.addView(Ui.fieldRow(a, "x₁", null, x1));
        card.addView(Ui.fieldRow(a, "u₁", null, u1));
        card.addView(Ui.fieldRow(a, "x₂", null, x2));
        card.addView(Ui.fieldRow(a, "u₂", null, u2));
        card.addView(Ui.fieldRow(a, "n（幂次）", null, nn));
        card.addView(Ui.fieldRow(a, "k（系数）", null, kk));

        final TextView out = Ui.tv(a, "-", 14, Ui.ACCENT, true);
        out.setTextIsSelectable(true);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = Ui.dp(a, 10);
        out.setLayoutParams(olp);
        card.addView(out);

        final TextView proc = Ui.tv(a, "", 12, Ui.TEXT_SUB, false);
        proc.setLineSpacing(Ui.dp(a, 3), 1f);
        proc.setPadding(Ui.dp(a, 9), Ui.dp(a, 9), Ui.dp(a, 9), Ui.dp(a, 9));
        proc.setBackgroundColor(0xFFF7FAFC);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(a, 8);
        proc.setLayoutParams(plp);
        card.addView(proc);

        final Runnable calc = new Runnable() {
            @Override
            public void run() {
                int f = sp.getSelectedItemPosition();
                double v1 = Calc.parse(x1.getText().toString());
                double e1 = Calc.or(Calc.parse(u1.getText().toString()), 0);
                double v2 = Calc.parse(x2.getText().toString());
                double e2 = Calc.or(Calc.parse(u2.getText().toString()), 0);
                double nv = Calc.parse(nn.getText().toString());
                double kv = Calc.parse(kk.getText().toString());

                double y = Double.NaN, uy = Double.NaN;
                String txt = "";
                if (f == 0 || f == 1) {
                    if (Double.isNaN(v1) || Double.isNaN(v2)) {
                        out.setText("-");
                        proc.setText("请输入 x₁、x₂");
                        return;
                    }
                    y = f == 0 ? v1 + v2 : v1 - v2;
                    uy = Math.sqrt(e1 * e1 + e2 * e2);
                    txt = "y = x₁ " + (f == 0 ? "+" : "−") + " x₂ = " + prec(y) + "\n"
                            + "u_y = √(u₁² + u₂²) = " + prec4(uy) + "\n（加减法用绝对不确定度合成）";
                } else if (f == 2 || f == 3) {
                    if (Double.isNaN(v1) || Double.isNaN(v2) || v1 == 0 || v2 == 0) {
                        out.setText("-");
                        proc.setText("x₁、x₂ 不能为 0");
                        return;
                    }
                    y = f == 2 ? v1 * v2 : v1 / v2;
                    double rel = Math.sqrt(Math.pow(e1 / v1, 2) + Math.pow(e2 / v2, 2));
                    uy = Math.abs(y) * rel;
                    txt = "y = " + (f == 2 ? "x₁·x₂" : "x₁/x₂") + " = " + prec(y) + "\n"
                            + "u_y/|y| = √[(u₁/x₁)² + (u₂/x₂)²] = " + prec4(rel * 100) + " %\n"
                            + "u_y = " + prec4(uy) + "\n（乘除法用相对不确定度合成）";
                } else if (f == 4) {
                    if (Double.isNaN(v1) || Double.isNaN(nv) || v1 == 0) {
                        out.setText("-");
                        proc.setText("请输入 x₁ 与幂次 n");
                        return;
                    }
                    y = Math.pow(v1, nv);
                    double rel2 = Math.abs(nv) * Math.abs(e1 / v1);
                    uy = Math.abs(y) * rel2;
                    txt = "y = x₁^" + Calc.num(nv) + " = " + prec(y) + "\n"
                            + "u_y/|y| = |n|·(u₁/|x₁|) = " + prec4(rel2 * 100) + " %\n"
                            + "u_y = " + prec4(uy);
                } else {
                    if (Double.isNaN(v1) || Double.isNaN(kv)) {
                        out.setText("-");
                        proc.setText("请输入系数 k 与 x₁");
                        return;
                    }
                    y = kv * v1;
                    uy = Math.abs(kv) * e1;
                    txt = "y = k·x₁ = " + prec(y) + "\n"
                            + "u_y = |k|·u₁ = " + prec4(uy) + "\n（未计入 k 自身的不确定度）";
                }
                out.setText(Calc.trimZeros("y = " + prec(y) + "，u_y = " + prec4(uy)));
                proc.setText(Calc.trimZeros(txt));
            }
        };

        TextWatcher tw = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                calc.run();
            }
        };
        x1.addTextChangedListener(tw);
        u1.addTextChangedListener(tw);
        x2.addTextChangedListener(tw);
        u2.addTextChangedListener(tw);
        nn.addTextChangedListener(tw);
        kk.addTextChangedListener(tw);
        sp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                calc.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        return card;
    }

    // ---- 单位换算 ----

    private static final String[][] UNIT_CATS = {
            {"长度", "m:1", "cm:0.01", "mm:0.001", "μm:0.000001", "nm:0.000000001", "km:1000"},
            {"质量", "kg:1", "g:0.001", "mg:0.000001", "t:1000"},
            {"时间", "s:1", "ms:0.001", "min:60", "h:3600"},
            {"电压", "V:1", "mV:0.001", "kV:1000", "μV:0.000001"},
            {"电流", "A:1", "mA:0.001", "μA:0.000001"},
            {"电阻", "Ω:1", "kΩ:1000", "MΩ:1000000"},
            {"压强", "Pa:1", "kPa:1000", "MPa:1000000", "atm:101325", "mmHg:133.322"},
            {"能量", "J:1", "kJ:1000", "cal:4.184", "eV:0.0000000000000000001602176634"}
    };

    private static View unitCard(final Activity a) {
        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "单位换算"));

        final Spinner cat = new Spinner(a);
        final List<String> cats = new ArrayList<String>();
        for (int i = 0; i < UNIT_CATS.length; i++) cats.add(UNIT_CATS[i][0]);
        ArrayAdapter<String> ca = new ArrayAdapter<String>(a,
                android.R.layout.simple_spinner_item, cats);
        ca.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        cat.setAdapter(ca);
        card.addView(cat);

        final Spinner from = new Spinner(a);
        final Spinner to = new Spinner(a);
        LinearLayout r1 = Ui.row(a);
        r1.setPadding(0, Ui.dp(a, 8), 0, 0);
        r1.addView(from, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r1.addView(Ui.tv(a, " → ", 14, Ui.TEXT_HINT, false));
        r1.addView(to, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(r1);

        final EditText val = Ui.numInput(a, "");
        card.addView(Ui.fieldRow(a, "数值", null, val));

        final TextView out = Ui.tv(a, "-", 15, Ui.ACCENT, true);
        out.setTextIsSelectable(true);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = Ui.dp(a, 12);
        out.setLayoutParams(olp);
        out.setGravity(Gravity.CENTER);
        card.addView(out);

        final Runnable fill = new Runnable() {
            @Override
            public void run() {
                int ci = cat.getSelectedItemPosition();
                String[] defs = UNIT_CATS[ci];
                List<String> names = new ArrayList<String>();
                for (int i = 1; i < defs.length; i++) names.add(defs[i].split(":")[0]);
                ArrayAdapter<String> ad1 = new ArrayAdapter<String>(a,
                        android.R.layout.simple_spinner_item, names);
                ad1.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                from.setAdapter(ad1);
                ArrayAdapter<String> ad2 = new ArrayAdapter<String>(a,
                        android.R.layout.simple_spinner_item, names);
                ad2.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                to.setAdapter(ad2);
                if (names.size() > 1) to.setSelection(1);
            }
        };
        cat.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                fill.run();
                doUnit(a, cat, from, to, val, out);
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });
        AdapterView.OnItemSelectedListener ls = new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                doUnit(a, cat, from, to, val, out);
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        };
        from.setOnItemSelectedListener(ls);
        to.setOnItemSelectedListener(ls);
        val.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                doUnit(a, cat, from, to, val, out);
            }
        });
        return card;
    }

    private static void doUnit(Activity a, Spinner cat, Spinner from, Spinner to,
                               EditText val, TextView out) {
        int ci = cat.getSelectedItemPosition();
        if (ci < 0 || ci >= UNIT_CATS.length) return;
        String[] defs = UNIT_CATS[ci];
        int fi = from.getSelectedItemPosition();
        int ti = to.getSelectedItemPosition();
        if (fi < 0 || ti < 0) return;
        if (fi + 1 >= defs.length || ti + 1 >= defs.length) return;
        String[] fps = defs[fi + 1].split(":");
        String[] tps = defs[ti + 1].split(":");
        double fv = Double.parseDouble(fps[1]);
        double tv = Double.parseDouble(tps[1]);
        double v = Calc.parse(val.getText().toString());
        if (Double.isNaN(v)) {
            out.setText("请输入数值");
            return;
        }
        double res = v * fv / tv;
        out.setText(Calc.trimZeros(Calc.num(v) + " " + fps[0] + " = "
                + (Math.abs(res) >= 1e-4 && Math.abs(res) < 1e7
                ? Calc.num(roundSig(res, 8)) : Exps.ex(res, 7))
                + " " + tps[0]));
    }

    private static double roundSig(double v, int sig) {
        if (v == 0) return 0;
        double abs = Math.abs(v);
        int order = (int) Math.floor(Math.log10(abs));
        double step = Math.pow(10, order - sig + 1);
        return Math.round(v / step) * step;
    }
}
