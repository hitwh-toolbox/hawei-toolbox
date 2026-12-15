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
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 把 {@link ExpDef} 渲染成可用的实验页。
 *
 * <p>结构照网页版：顶部一个「📸 点击查看板书公式与原始数据」折叠面板，中间输入区，
 * 结果区每项下面一个「▸ 展开查看过程」折叠条。</p>
 */
public class ExpPage {

    public static MainActivity.Page build(final Activity a, final MainActivity host, final ExpDef def) {
        ExpStore.migrateDefaults(a);
        LabRecent.mark(a, def.id);
        LabLog.event(a, "open " + def.id);
        final List<EditText> inputs = new ArrayList<EditText>();
        final List<String> keys = new ArrayList<String>();
        final List<String> defaults = new ArrayList<String>();
        final List<Runnable> dynResets = new ArrayList<Runnable>();
        final List<Runnable> fieldResets = new ArrayList<Runnable>();
        final Map<String, TextView> valView = new LinkedHashMap<String, TextView>();
        final Map<String, TexRich> procView = new LinkedHashMap<String, TexRich>();
        final Map<String, Collapse> procBox = new LinkedHashMap<String, Collapse>();
        final List<EditText> invalidInputs = new ArrayList<EditText>();
        // 动态行加减后要重新算：先把“重算入口”留出来，calc 绑定好之后填进去
        final Runnable[] recalc = new Runnable[1];

        LinearLayout inner = Ui.column(a);

        // ---- 顶部：标题、说明、板书 ----
        LinearLayout head = Ui.column(a);
        head.setPadding(0, 0, 0, Ui.dp(a, 12));
        // 标题已在顶栏显示，这里不再重复（避免一屏两个同名大标题）

        if (def.note.length() > 0) {
            // 说明放进独立卡片：正文直接铺在页面底色上又长又散，很难读
            LinearLayout noteCard = Ui.card(a, 14, 0);
            TextView nl = Ui.tv(a, "实验说明", 11.5f, Ui.TEXT_HINT, true);
            noteCard.addView(nl);
            TexRich n = new TexRich(a, 13.5f, Ui.TEXT_SUB);
            n.setSource(def.note);
            n.setPadding(0, Ui.dp(a, 8), 0, 0);
            noteCard.addView(n);
            head.addView(noteCard, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        final Collapse doc = new Collapse(a, "点击查看板书公式与原始数据", false, 0xFFFFF4E5, 0xFFC05621);
        final LinearLayout docBody = Ui.column(a);
        doc.add(docBody);
        doc.onOpen(new Runnable() {
            @Override
            public void run() {
                fillDocs(a, docBody, def);
            }
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(a, 10);
        head.addView(doc, dlp);

        // 课本 PDF / 怎么填 / 问题反馈：三个等宽按钮并排一行，比原来一大两小堆三行整齐
        LinearLayout docRow = Ui.row(a);
        LinearLayout.LayoutParams drlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drlp.topMargin = Ui.dp(a, 10);
        docRow.setLayoutParams(drlp);

        final TextView pdfBtn = Ui.buttonSoft(a, "课本 PDF");
        TextView faqBtn = Ui.buttonSoft(a, "怎么填 · FAQ");
        TextView fbBtn = Ui.buttonSoft(a, "问题反馈");
        TextView[] docBtns = {pdfBtn, faqBtn, fbBtn};
        for (int i = 0; i < docBtns.length; i++) {
            TextView b = docBtns[i];
            b.setTextSize(12.5f);
            b.setMaxLines(1);
            b.setMinHeight(Ui.dp(a, 40));
            b.setPadding(Ui.dp(a, 2), 0, Ui.dp(a, 2), 0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.dp(a, 40), 1f);
            if (i > 0) lp.leftMargin = Ui.dp(a, 8);
            docRow.addView(b, lp);
        }
        head.addView(docRow);

        pdfBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.busy(pdfBtn, true, "正在下载…");
                Pdf.open(a, Version.HOME + "books/" + def.id + ".pdf", def.name,
                        new Runnable() {
                            @Override
                            public void run() {
                                Ui.busy(pdfBtn, false, null);
                            }
                        });
            }
        });
        faqBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(LabFaq.build(a, def), "怎么填 · " + topTitle(def), true));
            }
        });
        fbBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String preset = "【实验反馈】\n实验：" + def.name
                        + "\n版本：" + Version.APP_VER
                        + "\nAndroid：" + android.os.Build.VERSION.RELEASE
                        + "\n问题描述：";
                host.push(new MainActivity.Page(EvalPage.feedback(a, preset), "意见反馈", true));
            }
        });

        // 本机保存状态：让用户一眼知道“填的东西不会丢”，而不是悄悄存
        LinearLayout saveBar = Ui.column(a);
        final TextView saveStatus = Ui.tv(a, "输入自动保存到本机 · 离线可算", 11.5f, Ui.TEXT_HINT, false);
        saveStatus.setPadding(0, 0, 0, 0);
        saveBar.addView(saveStatus);
        final TextView restoreTip = Ui.tv(a, "", 11.5f, Ui.BRAND, true);
        restoreTip.setPadding(0, Ui.dp(a, 5), 0, 0);
        restoreTip.setVisibility(View.GONE);
        saveBar.addView(restoreTip);
        final TextView warnHint = Ui.tv(a, "", 12f, 0xFFB7791F, true);
        warnHint.setPadding(Ui.dp(a, 10), Ui.dp(a, 7), Ui.dp(a, 10), Ui.dp(a, 7));
        warnHint.setBackground(Ui.stroke(0xFFFFFAF0, 10, 0xFFF6AD55, 1, a));
        warnHint.setVisibility(View.GONE);
        LinearLayout.LayoutParams whlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        whlp.topMargin = Ui.dp(a, 7);
        saveBar.addView(warnHint, whlp);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.topMargin = Ui.dp(a, 6);
        sblp.bottomMargin = Ui.dp(a, 2);
        inner.addView(saveBar, sblp);
        inner.addView(head);

        // ---- 输入区 ----
        for (ExpDef.Group g : def.groups) {
            LinearLayout card = Ui.card(a);
            card.addView(Ui.sectionTitle(a, g.title));

            if (g.cols <= 1) {
                for (ExpDef.Field f : g.fields) {
                    if (f.toggle) {
                        final android.widget.Switch sw = new android.widget.Switch(a);
                        final EditText hidden = Ui.numInput(a, saved(a, def.id, f.id, f.def));
                        inputs.add(hidden);
                        keys.add(f.id);
                        defaults.add(f.def);
                        sw.setChecked(onVal(hidden.getText().toString()));
                        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
                            @Override
                            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                                String v = isChecked ? "1" : "0";
                                if (!v.equals(hidden.getText().toString())) hidden.setText(v);
                            }
                        });
                        hidden.addTextChangedListener(new TextWatcher() {
                            @Override
                            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
                            }

                            @Override
                            public void onTextChanged(CharSequence s, int st, int b, int c) {
                            }

                            @Override
                            public void afterTextChanged(Editable s) {
                                boolean on = onVal(s.toString());
                                if (sw.isChecked() != on) sw.setChecked(on);
                            }
                        });
                        final String dv = f.def;
                        fieldResets.add(new Runnable() {
                            @Override
                            public void run() {
                                hidden.setText(dv);
                                sw.setChecked(onVal(dv));
                            }
                        });
                        LinearLayout toggleRow = Ui.fieldRow(a, f.label, null, sw);
                        toggleRow.setClickable(true);
                        toggleRow.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                sw.toggle();
                            }
                        });
                        card.addView(toggleRow);
                        continue;
                    }
                    EditText e = Ui.numInput(a, saved(a, def.id, f.id, f.def));
                    inputs.add(e);
                    keys.add(f.id);
                    defaults.add(f.def);
                    card.addView(Ui.fieldRow(a, f.label, null, e));
                }
            } else {
                List<ExpDef.Field> fs = g.fields;
                final java.util.List<View> dynCells = new java.util.ArrayList<View>();
                final java.util.List<LinearLayout> dynRows = new java.util.ArrayList<LinearLayout>();
                for (int i = 0; i < fs.size(); i += g.cols) {
                    LinearLayout row = Ui.row(a);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rlp.topMargin = Ui.dp(a, 8);
                    row.setLayoutParams(rlp);
                    for (int c = 0; c < g.cols; c++) {
                        int idx = i + c;
                        if (idx >= fs.size()) {
                            View blank = new View(a);
                            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0,
                                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                            blp.rightMargin = Ui.dp(a, 8);
                            row.addView(blank, blp);
                            continue;
                        }
                        ExpDef.Field f = fs.get(idx);
                        LinearLayout cell = Ui.column(a);
                        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                        clp.rightMargin = Ui.dp(a, 8);
                        cell.setLayoutParams(clp);

                        TextView lab = Ui.tv(a, f.label, 11.5f, Ui.TEXT_HINT, false);
                        lab.setSingleLine(true);
                        cell.addView(lab);
                        EditText e = Ui.numInput(a, saved(a, def.id, f.id, f.def));
                        e.setTextSize(14);
                        inputs.add(e);
                        keys.add(f.id);
                        defaults.add(f.def);
                        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        elp.topMargin = Ui.dp(a, 3);
                        cell.addView(e, elp);
                        row.addView(cell);
                        dynCells.add(cell);
                    }
                    card.addView(row);
                    dynRows.add(row);
                }
                // 动态分组：+/- 增减显示数量
                if (g.dynamic) dynControl(a, def.id, g, card, dynCells, dynRows, dynResets, recalc);
            }
            inner.addView(card);
        }

        // ---- 结果区 ----
        LinearLayout resCard = Ui.card(a);
        resCard.addView(Ui.sectionTitle(a, "计算结果"));
        final TextView errorBar = Ui.tv(a, "", 12.5f, 0xFFC53030, true);
        errorBar.setPadding(Ui.dp(a, 10), Ui.dp(a, 7), Ui.dp(a, 10), Ui.dp(a, 7));
        errorBar.setBackground(Ui.stroke(0xFFFFF5F5, 10, 0xFFFEB2B2, 1, a));
        errorBar.setClickable(true);
        errorBar.setVisibility(View.GONE);
        resCard.addView(errorBar);

        final TextView warnBar = Ui.tv(a, "", 12.5f, 0xFF7B341E, false);
        warnBar.setPadding(Ui.dp(a, 10), Ui.dp(a, 7), Ui.dp(a, 10), Ui.dp(a, 7));
        warnBar.setBackground(Ui.stroke(0xFFFFFAF0, 10, 0xFFF6AD55, 1, a));
        warnBar.setTextIsSelectable(true);
        warnBar.setVisibility(View.GONE);
        resCard.addView(warnBar);

        for (ExpDef.Out o : def.outs) {
            LinearLayout block = Ui.column(a);
            block.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));

            LinearLayout row = Ui.row(a);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(a, 5);
            row.setLayoutParams(rlp);

            TextView lab = Ui.tv(a, o.label, 13, Ui.TEXT_SUB, false);
            final TextView val = Ui.tv(a, "-", 13, Ui.ACCENT, true);
            val.setGravity(Gravity.END);
            val.setTextIsSelectable(true);
            valView.put(o.id, val);

            // label 先拿自己的宽度再给值让位：反过来（值 wrap_content 抢宽）会把 label 压成 0 宽，
            // TextView 在 0 宽里一字一行往上摞，页面中间就出现一大块空白，label 也看不见了
            lab.setSingleLine(true);
            row.addView(lab, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.addView(val, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            block.addView(row);

            // 过程折叠条：和网页版的 <details><summary>展开查看过程</summary> 一致
            TexRich proc = new TexRich(a, 13.5f, Ui.TEXT_SUB);
            proc.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 10));
            proc.setBackgroundColor(0xFFF7FAFC);
            procView.put(o.id, proc);

            Collapse c = new Collapse(a, "展开查看过程", false).compact();
            c.add(proc);
            c.setVisibility(View.GONE);
            procBox.put(o.id, c);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.topMargin = Ui.dp(a, 5);
            block.addView(c, clp);

            resCard.addView(block);
        }

        final TextView fin = Ui.finalResult(a, "等待输入...");
        fin.setTextIsSelectable(true);
        resCard.addView(fin);

        LinearLayout copyRow = Ui.row(a);
        copyRow.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crlp.topMargin = Ui.dp(a, 8);
        copyRow.setLayoutParams(crlp);
        TextView copyBtn = Ui.buttonSoft(a, "复制结果");
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                StringBuilder sb = new StringBuilder();
                sb.append(def.name).append('\n');
                for (ExpDef.Out o : def.outs) {
                    TextView tv = valView.get(o.id);
                    sb.append(o.label).append("：").append(tv == null ? "-" : tv.getText()).append('\n');
                }
                sb.append(def.finalLabel).append("：").append(fin.getText());
                Ui.copy(a, sb.toString());
                LabLog.event(a, "copy " + def.id);
            }
        });
        copyRow.addView(copyBtn);
        resCard.addView(copyRow);
        inner.addView(resCard);

        // ---- 曲线 ----
        final List<LineChart> chartViews = new ArrayList<LineChart>();
        if (!def.charts.isEmpty()) {
            LinearLayout chartCard = Ui.card(a);
            final boolean[] a4Busy = {false};
            // 标题行右侧挂「导出 A4」：把这一卡里的曲线按 7.85 cm 宽排到 A4 上，生成 PDF 后弹分享面板
            LinearLayout chartHead = Ui.row(a);
            chartHead.addView(Ui.sectionTitle(a, "曲线"),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            final TextView a4Btn = Ui.tv(a, "导出 A4", 12f, Ui.BRAND, true);
            a4Btn.setBackground(Ui.shape(Ui.BRAND_SOFT, 16, a));
            a4Btn.setPadding(Ui.dp(a, 13), Ui.dp(a, 7), Ui.dp(a, 13), Ui.dp(a, 7));
            a4Btn.setClickable(true);
            chartHead.addView(a4Btn);
            chartCard.addView(chartHead);
            for (int i = 0; i < def.charts.size(); i++) {
                ExpDef.ChartDef cd = def.charts.get(i);
                TextView t = Ui.tv(a, cd.title, 12.5f, Ui.TEXT_SUB, false);
                t.setPadding(0, Ui.dp(a, i == 0 ? 4 : 12), 0, 0);
                chartCard.addView(t);
                LineChart lc = new LineChart(a);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 168));
                lp.topMargin = Ui.dp(a, 4);
                lc.setLayoutParams(lp);
                chartCard.addView(lc);
                chartViews.add(lc);
            }
            a4Btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (a4Busy[0]) return;
                    boolean any = false;
                    for (int i = 0; i < def.charts.size(); i++) {
                        for (int k = 0; k < def.charts.get(i).series.size(); k++) {
                            if (!def.charts.get(i).series.get(k).pts.isEmpty()) any = true;
                        }
                    }
                    if (!any) {
                        Ui.toast(a, "先算出结果，图上有点才能导出");
                        return;
                    }
                    a4Busy[0] = true;
                    a4Btn.setEnabled(false);
                    a4Btn.setAlpha(0.45f);
                    Ui.toast(a, "正在生成 A4…");
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            final List<android.graphics.Bitmap> imgs =
                                    new ArrayList<android.graphics.Bitmap>();
                            try {
                                for (int i = 0; i < def.charts.size(); i++) {
                                    ExpDef.ChartDef cd = def.charts.get(i);
                                    boolean has = false;
                                    for (int k = 0; k < cd.series.size(); k++) {
                                        if (!cd.series.get(k).pts.isEmpty()) has = true;
                                    }
                                    if (has) imgs.add(ChartImg.draw(cd));
                                }
                                a.runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        ChartPdf.export(a, def.name, imgs, new Runnable() {
                                            @Override
                                            public void run() {
                                                a4Busy[0] = false;
                                                a4Btn.setEnabled(true);
                                                a4Btn.setAlpha(1f);
                                            }
                                        });
                                    }
                                });
                            } catch (final Throwable t) {
                                for (int i = 0; i < imgs.size(); i++) {
                                    android.graphics.Bitmap b = imgs.get(i);
                                    if (b != null && !b.isRecycled()) b.recycle();
                                }
                                a.runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        a4Busy[0] = false;
                                        a4Btn.setEnabled(true);
                                        a4Btn.setAlpha(1f);
                                        Ui.toast(a, "生成失败：" + (t.getMessage() == null
                                                ? t.getClass().getSimpleName() : t.getMessage()));
                                    }
                                });
                            }
                        }
                    }).start();
                }
            });
            inner.addView(chartCard);
        }

        final ScrollView sv = Ui.scroll(a, inner);

        // 错误条：点一下直接定位到第一个格式不对的输入框
        errorBar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (invalidInputs.isEmpty()) return;
                EditText first = invalidInputs.get(0);
                int[] p = new int[2];
                first.getLocationOnScreen(p);
                int[] s = new int[2];
                sv.getLocationOnScreen(s);
                first.requestFocus();
                sv.smoothScrollTo(0, Math.max(0, sv.getScrollY() + p[1] - s[1] - Ui.dp(a, 28)));
            }
        });

        // 长页面悬浮「查看结果」：结果在屏幕下方时出现，点击滚到结果卡
        final TextView jump = Ui.tv(a, "查看结果", 12.5f, 0xFFFFFFFF, true);
        jump.setGravity(Gravity.CENTER);
        jump.setPadding(Ui.dp(a, 14), Ui.dp(a, 9), Ui.dp(a, 14), Ui.dp(a, 9));
        jump.setBackground(Ui.shape(Ui.BRAND, 22, a));
        jump.setElevation(Ui.dp(a, 4));
        jump.setVisibility(View.GONE);
        jump.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sv.smoothScrollTo(0, Math.max(0, resCard.getTop() - Ui.dp(a, 8)));
            }
        });
        warnHint.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sv.smoothScrollTo(0, Math.max(0, resCard.getTop() - Ui.dp(a, 8)));
            }
        });

        FrameLayout shell = new FrameLayout(a);
        shell.setBackgroundColor(Ui.PAGE_BG);
        shell.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams jlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        jlp.gravity = Gravity.BOTTOM | Gravity.END;
        jlp.rightMargin = Ui.dp(a, 16);
        jlp.bottomMargin = Ui.dp(a, 88);
        shell.addView(jump, jlp);

        final Runnable syncJump = new Runnable() {
            @Override
            public void run() {
                if (sv.getHeight() <= 0) return;
                int bottom = sv.getScrollY() + sv.getHeight() - Ui.dp(a, 96);
                jump.setVisibility(resCard.getTop() > bottom ? View.VISIBLE : View.GONE);
            }
        };
        sv.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener() {
            @Override
            public void onScrollChanged() {
                syncJump.run();
            }
        });
        sv.post(syncJump);

        // ---- 计算绑定 ----
        final boolean[] touched = {false};   // 默认示例数据不弹“数据提醒”，用户真正改过才提示
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable[] task = new Runnable[1];
        task[0] = new Runnable() {
            @Override
            public void run() {
                ExpDef.In in = new ExpDef.In();
                for (int i = 0; i < inputs.size(); i++) {
                    // 动态行「−」收起来的格子：值还留着（+ 回来能接着用），但不参与计算，
                    // 不然删了几项结果还是按原来的点拟合，看着像没删。
                    EditText e = inputs.get(i);
                    in.v.put(keys.get(i),
                            shown(e) ? Calc.parse(e.getText().toString()) : Double.NaN);
                }
                ExpDef.Res res = new ExpDef.Res();
                try {
                    def.calc.run(in, res);
                } catch (Throwable t) {
                    res.fin = "计算出错：" + t.getClass().getSimpleName();
                    LabLog.error(a, def.id, t);
                }
                for (ExpDef.Out o : def.outs) {
                    String v = res.vals.get(o.id);
                    valView.get(o.id).setText(v == null || v.length() == 0 ? "-" : v);

                    String p = res.procs.get(o.id);
                    boolean has = p != null && p.length() > 0;
                    procView.get(o.id).setSource(has ? p : "");
                    Collapse c = procBox.get(o.id);
                    c.setVisibility(has ? View.VISIBLE : View.GONE);
                    if (!has) c.setOpen(false);
                }
                fin.setText(res.fin == null || res.fin.length() == 0 ? "等待输入..." : res.fin);
                updateInputErrors(a, inputs, invalidInputs, errorBar);

                List<String> warns = touched[0]
                        ? LabWarn.check(def, in, res)
                        : new ArrayList<String>();
                if (warns.isEmpty()) {
                    warnBar.setVisibility(View.GONE);
                    warnHint.setVisibility(View.GONE);
                } else {
                    warnBar.setText("数据提醒\n" + LabWarn.allText(warns));
                    warnBar.setVisibility(View.VISIBLE);
                    warnHint.setText("有 " + warns.size() + " 条数据提醒，点这里看");
                    warnHint.setVisibility(View.VISIBLE);
                }

                if (def.chartFn != null && !def.charts.isEmpty()) {
                    for (int i = 0; i < def.charts.size(); i++) def.charts.get(i).clear();
                    def.chartFn.run(in);
                    for (int i = 0; i < chartViews.size(); i++) {
                        chartViews.get(i).setData(def.charts.get(i));
                    }
                }

                // 记住填过的数，下次进来不用重填（统一存储：exp.<id> 一个 JSON 文档）
                // 默认示例没有用户输入时不写，避免刚打开就显示“已保存”
                if (touched[0]) {
                    String[] flds = new String[keys.size()];
                    String[] vals = new String[inputs.size()];
                    for (int i = 0; i < inputs.size(); i++) {
                        flds[i] = keys.get(i);
                        vals[i] = inputs.get(i).getText().toString();
                    }
                    ExpStore.put(a, def.id, flds, vals);
                    saveStatus.setText("已保存到本机 · " + clock(System.currentTimeMillis()) + " · 离线可算");
                }
            }
        };
        recalc[0] = task[0];

        final boolean[] resetting = {false};
        TextWatcher tw = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (resetting[0]) return;
                // 用户真实输入：busy 保护 + 标脏推送（数据同步）
                touched[0] = true;
                saveStatus.setText("正在保存…");
                restoreTip.setVisibility(View.GONE);
                DataSync.markInput();
                DataSync.dirty(a, def.id);
                h.removeCallbacks(task[0]);
                h.postDelayed(task[0], 130);
            }
        };
        for (EditText e : inputs) e.addTextChangedListener(tw);

        // 注册同步刷新回调：远端合并到本页数据后把值写回输入框（主线程）
        final DataSync.Watch syncWatch = new DataSync.Watch() {
            @Override
            public void onData(org.json.JSONObject doc) {
                // 远端墓碑/空文档：当前页必须恢复默认值，不能继续显示旧输入后又被下一次保存“复活”。
                if (doc.length() == 0) {
                    resetting[0] = true;
                    h.removeCallbacks(task[0]);
                    for (int i = 0; i < inputs.size(); i++) {
                        inputs.get(i).setText(defaults.get(i));
                    }
                    for (Runnable r : fieldResets) r.run();
                    for (Runnable r : dynResets) r.run();
                    resetting[0] = false;
                    touched[0] = false;
                    saveStatus.setText("已按云端恢复默认值");
                    restoreTip.setVisibility(View.GONE);
                    h.post(task[0]);
                    return;
                }
                for (int i = 0; i < inputs.size(); i++) {
                    String key = keys.get(i);
                    // 远端文档里没有这个字段：可能是旧版本文档，不能当成“清空”。
                    if (!doc.has(key)) continue;
                    // 远端把字段清成空串：本地也清掉。否则用户改别的字段保存时会把旧值写回并
                    // 推回服务器，等于把远端的清空操作“复活”。
                    String v = doc.isNull(key) ? "" : doc.optString(key, "");
                    EditText e = inputs.get(i);
                    if (!v.equals(e.getText().toString())) e.setText(v);
                }
            }
        };
        DataSync.watch(def.id, syncWatch);

        // 重置：和网页「♻ 重置本页」一致，恢复当前实验的默认输入、动态项数量，并重算
        final Runnable doReset = new Runnable() {
            @Override
            public void run() {
                resetting[0] = true;
                h.removeCallbacks(task[0]);
                for (int i = 0; i < inputs.size(); i++) {
                    inputs.get(i).setText(defaults.get(i));
                }
                for (Runnable r : fieldResets) r.run();
                for (Runnable r : dynResets) r.run();
                resetting[0] = false;
                touched[0] = false;
                ExpStore.remove(a, def.id);
                saveStatus.setText("已恢复默认值 · 下次输入会重新保存");
                restoreTip.setVisibility(View.GONE);
                LabLog.event(a, "reset " + def.id);
                h.post(task[0]);
                DataSync.markInput();
                DataSync.dirty(a, def.id);
                Ui.toast(a, "已恢复默认数据");
            }
        };
        final Runnable askReset = new Runnable() {
            @Override
            public void run() {
                Ui.confirm(a, "重置「" + def.name + "」",
                        "本页所有输入将恢复为初始值，当前填写的数据会被覆盖，确定吗？",
                        "恢复默认", doReset);
            }
        };

        // 有非默认值时，明确告诉用户“这是上次填的”，并给一个回默认值的出口
        boolean changed = false;
        for (int i = 0; i < inputs.size(); i++) {
            if (!defaults.get(i).equals(inputs.get(i).getText().toString())) {
                changed = true;
                break;
            }
        }
        long lastSaved = ExpStore.lastSaved(a, def.id);
        boolean oldDraft = lastSaved <= 0 && ExpStore.hasDraft(a, def.id);
        if (changed && (lastSaved > 0 || oldDraft)) {
            restoreTip.setText(lastSaved > 0
                    ? "已恢复上次填写 · " + clock(lastSaved) + " · 点此用默认值"
                    : "已恢复上次填写 · 点此用默认值");
            restoreTip.setVisibility(View.VISIBLE);
            restoreTip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    askReset.run();
                }
            });
        }

        touched[0] = changed;
        sv.post(task[0]);

        // 顶部栏「分享」：生成实验数据长图（保存到相册 / 发送给好友），截图前展开全部计算过程
        MainActivity.Page page = new MainActivity.Page(shell, topTitle(def), true);
        // 从 FAQ/反馈等子页返回，或从后台回前台后，MainActivity 可能已注销 watcher；
        // 页面重新显示时重新挂上，否则收不到远端合并。
        page.onShow = new Runnable() {
            @Override
            public void run() {
                DataSync.watch(def.id, syncWatch);
            }
        };
        page.rightLabel = "";
        page.rightIcon = R.drawable.ic_share;
        page.right2 = askReset;
        page.right2Label = "重置";
        page.right = new Runnable() {
            @Override
            public void run() {
                // 记录折叠条原状态（可见性 + 开合），截图前全展开，截完恢复
                final java.util.List<Collapse> opened = new ArrayList<Collapse>();
                final java.util.List<Boolean> wasOpen = new ArrayList<Boolean>();
                for (Map.Entry<String, Collapse> e : procBox.entrySet()) {
                    Collapse c = e.getValue();
                    if (c.getVisibility() == View.VISIBLE) {
                        opened.add(c);
                        wasOpen.add(c.isOpen());
                    }
                }
                Runnable openAll = new Runnable() {
                    @Override
                    public void run() {
                        for (Collapse c : opened) c.setOpen(true);
                    }
                };
                Runnable restore = new Runnable() {
                    @Override
                    public void run() {
                        for (int i = 0; i < opened.size(); i++) {
                            opened.get(i).setOpen(wasOpen.get(i));
                        }
                    }
                };
                Shot.prompt(a, inner, def.name, openAll, restore);
            }
        };
        return page;
    }

    /** 展开时才建图片，避免一进页面就下载几十张。课本 PDF 下载已挪到折叠面板外面。 */
    static void fillDocs(final Activity a, LinearLayout body, ExpDef def) {
        String[] imgs = Docs.imagesOf(def.id);
        for (int i = 0; i < imgs.length; i++) {
            TextView t = Ui.tv(a, Docs.imgLabel(imgs[i]), 12, Ui.TEXT_HINT, false);
            if (i > 0) t.setPadding(0, Ui.dp(a, 12), 0, 0);
            body.addView(t);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(a, 6);
            body.addView(Img.auto(a, "images/" + imgs[i], 170), lp);
        }

        if (imgs.length == 0) {
            body.addView(Ui.hint(a, "这个实验没有板书图片。"));
        } else {
            TextView tip = Ui.hint(a, "点图片可以全屏看细节。");
            tip.setPadding(0, Ui.dp(a, 8), 0, 0);
            body.addView(tip);
        }
    }

    /** 只在页面逻辑上判断这个控件是否真的露在外面（父链上有收起的就不算）。 */
    static boolean shown(View v) {
        View cur = v;
        while (cur != null) {
            if (cur.getVisibility() != View.VISIBLE) return false;
            android.view.ViewParent p = cur.getParent();
            cur = p instanceof View ? (View) p : null;
        }
        return true;
    }

    /** 只标“非空且不是数字”的可见输入；空值算未填，不当成格式错误。 */
    static void updateInputErrors(Activity a, List<EditText> inputs, List<EditText> invalid, TextView bar) {
        invalid.clear();
        for (EditText e : inputs) {
            if (!shown(e)) continue;
            String s = e.getText().toString().trim();
            boolean bad = s.length() > 0 && Double.isNaN(Calc.parse(s));
            if (bad) {
                invalid.add(e);
                e.setBackground(Ui.stroke(0xFFFFF5F5, 12, 0xFFE53E3E, 1, a));
            } else {
                e.setBackgroundResource(R.drawable.field_outline);
            }
        }
        if (invalid.isEmpty()) {
            bar.setVisibility(View.GONE);
        } else {
            bar.setText("有 " + invalid.size() + " 个输入不是有效数字，点这里定位");
            bar.setVisibility(View.VISIBLE);
        }
    }

    /** 上次填过的数值，没有就用默认值。 */
    /** 动态分组的 +/- 控件：只改可见性，不重建视图，输入不会丢。 */
    static void dynControl(Activity a, String expId, ExpDef.Group g, LinearLayout card,
                           final java.util.List<View> cells, final java.util.List<LinearLayout> rows,
                           final java.util.List<Runnable> resets, final Runnable[] recalc) {
        final String key = "__dyn_" + g.title.hashCode();
        final int base = g.dynDefault > 0 ? g.dynDefault : g.fields.size();
        int init = base;
        String stored = ExpStore.get(a, expId, key);
        if (stored != null) {
            try { init = Integer.parseInt(stored.trim()); } catch (Exception ignored) { }
        }
        final int total = g.fields.size();
        final int hi = g.dynMax > 0 ? Math.min(g.dynMax, total) : total;
        final int defCount = Math.max(g.dynMin, Math.min(hi, base));
        final int[] cur = {Math.max(g.dynMin, Math.min(hi, init))};

        LinearLayout ctl = Ui.row(a);
        ctl.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(a, 12);
        ctl.setLayoutParams(clp);

        // 左边一个「− 共 N 项 ＋」步进器，右边单独一枚「批量粘贴」，两边各干各的事
        final int hgt = Ui.dp(a, 38);
        LinearLayout step = Ui.row(a);
        step.setGravity(Gravity.CENTER_VERTICAL);
        step.setBackground(Ui.stroke(0xFFF4F8FD, 19, 0xFFD6E2F0, 1, a));

        TextView minus = Ui.tv(a, "−", 17, Ui.BRAND, true);
        minus.setGravity(Gravity.CENTER);
        TextView info = Ui.tv(a, "", 12.5f, Ui.TEXT_SUB, false);
        info.setGravity(Gravity.CENTER);
        info.setSingleLine(true);
        TextView plus = Ui.tv(a, "＋", 17, Ui.BRAND, true);
        plus.setGravity(Gravity.CENTER);

        step.addView(minus, new LinearLayout.LayoutParams(Ui.dp(a, 46), hgt));
        step.addView(info, new LinearLayout.LayoutParams(Ui.dp(a, 76), hgt));
        step.addView(plus, new LinearLayout.LayoutParams(Ui.dp(a, 46), hgt));
        ctl.addView(step, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, hgt));
        ctl.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));

        TextView paste = Ui.tv(a, "批量粘贴", 12.5f, Ui.BRAND, true);
        paste.setGravity(Gravity.CENTER);
        paste.setSingleLine(true);
        paste.setPadding(Ui.dp(a, 14), 0, Ui.dp(a, 14), 0);
        paste.setBackground(Ui.stroke(0xFFF4F8FD, 19, 0xFFD6E2F0, 1, a));
        ctl.addView(paste, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, hgt));
        card.addView(ctl, 1);

        applyDyn(cells, rows, cur[0], info);
        final Runnable apply = new Runnable() {
            @Override
            public void run() {
                applyDyn(cells, rows, cur[0], info);
                // 收起/展开会改变参与拟合的点数，必须马上重算，否则结果还是旧数据
                if (recalc[0] != null) recalc[0].run();
            }
        };
        resets.add(new Runnable() {
            @Override
            public void run() {
                cur[0] = defCount;
                apply.run();
            }
        });
        paste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final EditText area = Ui.input(a, "", InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                area.setHint("每行一个数，也支持逗号、空格、制表符分隔\n例如：3.88 3.81 3.75");
                area.setMinLines(5);
                area.setSingleLine(false);
                area.setGravity(Gravity.TOP);
                area.setTextSize(14);
                LinearLayout body = Ui.column(a);
                body.addView(area, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 140)));
                TextView hint = Ui.tv(a, "会从第 1 项开始按顺序填入，最多 " + total + " 个位置；多出的数会被忽略。",
                        11.5f, Ui.TEXT_HINT, false);
                hint.setPadding(0, Ui.dp(a, 8), 0, 0);
                body.addView(hint);
                Ui.fancyDialog(a, "批量粘贴数据", body, new String[]{"取消", "填入"},
                        new int[]{0, 1}, new View.OnClickListener[]{null, new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                List<String> nums = parsePaste(area.getText().toString());
                                if (nums.isEmpty()) {
                                    Ui.toast(a, "没识别到数字，检查一下格式");
                                    return;
                                }
                                int n = Math.min(nums.size(), total);
                                int old = cur[0];
                                if (n > cur[0]) {
                                    cur[0] = Math.min(hi, n);
                                    apply.run();
                                    ExpStore.put(a, expId, new String[]{key},
                                            new String[]{String.valueOf(cur[0])});
                                }
                                for (int i = 0; i < n; i++) {
                                    EditText e = inputIn(cells.get(i));
                                    if (e != null) e.setText(nums.get(i));
                                }
                                // 粘贴的数据比原来少：把多出来的旧行清空，不能继续参与拟合
                                for (int i = n; i < old; i++) clearInputs(cells.get(i));
                                Ui.toast(a, old > n ? "已填入 " + n + " 个数，多余旧行已清空" : "已填入 " + n + " 个数");
                                LabLog.event(a, "paste " + expId + " " + n);
                            }
                        }});
            }
        });
        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cur[0] > g.dynMin) {
                    final int old = cur[0];
                    cur[0]--;
                    ExpStore.put(a, expId, new String[]{key}, new String[]{String.valueOf(cur[0])});
                    apply.run();
                    Ui.toastAction(a, "已收起 1 项", "撤销", new Runnable() {
                        @Override
                        public void run() {
                            if (cur[0] != old - 1) return;
                            cur[0] = old;
                            ExpStore.put(a, expId, new String[]{key}, new String[]{String.valueOf(cur[0])});
                            apply.run();
                        }
                    });
                } else {
                    Ui.toast(a, "最少 " + g.dynMin + " 项");
                }
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (cur[0] < hi) {
                    cur[0]++;
                    ExpStore.put(a, expId, new String[]{key}, new String[]{String.valueOf(cur[0])});
                    apply.run();
                } else {
                    Ui.toast(a, "最多 " + hi + " 项");
                }
            }
        });
    }

    /** 从一行文本里提取数字；支持换行、逗号、空格、Tab 分隔和科学计数法。 */
    static List<String> parsePaste(String raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null) return out;
        String s = raw.replace('−', '-').replace('，', ',').replace('、', ',')
                .replace('；', ',').replace(';', ',');
        String[] parts = s.split("[\\s,]+");
        java.util.regex.Pattern p = java.util.regex.Pattern.compile(
                "[-+]?\\d+(?:\\.\\d+)?(?:[eE][-+]?\\d+)?");
        for (int i = 0; i < parts.length; i++) {
            String t = parts[i].trim();
            if (t.length() == 0) continue;
            java.util.regex.Matcher m = p.matcher(t);
            if (m.find()) out.add(m.group());
        }
        return out;
    }

    static EditText inputIn(View v) {
        if (v instanceof EditText) return (EditText) v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                EditText e = inputIn(g.getChildAt(i));
                if (e != null) return e;
            }
        }
        return null;
    }

    static void clearInputs(View v) {
        if (v instanceof EditText) {
            ((EditText) v).setText("");
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) clearInputs(g.getChildAt(i));
        }
    }

    /** 只显示前 n 个格子；整行都空的行直接收起来。 */
    static void applyDyn(java.util.List<View> cells, java.util.List<LinearLayout> rows, int n, TextView info) {        for (int i = 0; i < cells.size(); i++) {
            cells.get(i).setVisibility(i < n ? View.VISIBLE : View.INVISIBLE);
        }
        for (int r = 0; r < rows.size(); r++) {
            LinearLayout row = rows.get(r);
            boolean any = false;
            for (int i = 0; i < row.getChildCount(); i++) {
                View ch = row.getChildAt(i);
                if (ch instanceof LinearLayout && ch.getVisibility() == View.VISIBLE) { any = true; break; }
            }
            row.setVisibility(any ? View.VISIBLE : View.GONE);
        }
        if (info != null) info.setText("共 " + n + " 项");
    }
    static String saved(Activity a, String expId, String field, String def) {
        String v = ExpStore.get(a, expId, field);
        return v == null ? def : v;
    }

    /** 开关字段内部仍按 1/0 存储；这里统一解析，兼容旧存档里的 0.5 之类。 */
    static boolean onVal(String s) {
        try {
            return Double.parseDouble(s.trim()) >= 0.5;
        } catch (Exception e) {
            return false;
        }
    }

    static String clock(long t) {
        try {
            return new java.text.SimpleDateFormat("HH:mm", Locale.CHINA).format(new java.util.Date(t));
        } catch (Exception e) {
            return "";
        }
    }

    /** 顶栏空间有限，长实验名用短名；列表、确认弹窗仍用完整名称。 */
    static String topTitle(ExpDef d) {
        if ("rlc".equals(d.id)) return "RLC 稳态特性";
        if ("photoresistor".equals(d.id)) return "光敏电阻特性";
        if ("grating".equals(d.id)) return "光栅测波长";
        if ("magnetic".equals(d.id)) return "磁耦合无线传输";
        return d.name;
    }
}
