package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** 实验内 FAQ：只放“怎么填、为什么结果不对、数据在哪”这类会反复问的问题。 */
final class LabFaq {

    private LabFaq() {
    }

    static View build(Activity a, ExpDef def) {
        LinearLayout inner = Ui.column(a);

        LinearLayout top = Ui.card(a);
        top.addView(Ui.sectionTitle(a, "怎么填 · " + topName(def)));
        TextView intro = Ui.tv(a, "先看这页，再回去填数据。下面的提示不会改你的输入。",
                13, Ui.TEXT_SUB, false);
        intro.setLineSpacing(0, 1.45f);
        top.addView(intro);
        inner.addView(top);

        String[][] tips = tips(def);
        for (int i = 0; i < tips.length; i++) {
            LinearLayout card = Ui.card(a);
            TextView q = Ui.tv(a, (i + 1) + ". " + tips[i][0], 14, Ui.TEXT_MAIN, true);
            q.setLineSpacing(0, 1.25f);
            card.addView(q);
            TextView body = Ui.tv(a, tips[i][1], 13, Ui.TEXT_SUB, false);
            body.setLineSpacing(0, 1.65f);
            body.setPadding(0, Ui.dp(a, 8), 0, 0);
            card.addView(body);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(a, 10);
            card.setLayoutParams(lp);
            inner.addView(card);
        }

        LinearLayout foot = Ui.card(a);
        TextView ft = Ui.tv(a, "还是不对？在实验页下方点「问题反馈」，把实验名和现象写清楚；"
                + "反馈里可以附上本机操作记录，方便定位。", 12.5f, Ui.TEXT_HINT, false);
        ft.setLineSpacing(0, 1.55f);
        foot.addView(ft);
        inner.addView(foot);
        return Ui.scroll(a, inner);
    }

    private static String topName(ExpDef d) {
        return d == null || d.name == null ? "这个实验" : d.name;
    }

    private static String[][] tips(ExpDef d) {
        String[][] common = {
                {"数字怎么填？", "直接填测量值，不用带单位；科学计数法可以写 1.6e-3。\n"
                        + "空着的输入会按“没测/跳过”处理，不会强行当成 0。"},
                {"数据会自动保存吗？", "会。每次输入停下约 0.1 秒就保存到本机，下次打开自动恢复。\n"
                        + "换手机、清数据或卸载 App 不会带走这些数据；需要长期保存请用右上角分享生成长图。"},
                {"结果和手算差一点？", "先看结果下面的「展开查看过程」，确认代入了哪些数。\n"
                        + "平台按实验常用的修约规则显示，中间过程不修约；手算时过早四舍五入就会差一点。"},
                {"离线能用吗？", "可以。大物实验的输入、计算和曲线都在本机完成，不联网也能算。\n"
                        + "只有下载课本 PDF、看板书原图、同步和反馈需要网络。"}
        };

        String[][] own;
        if ("thermal".equals(d.id)) {
            own = new String[][]{
                    {"冷却数据怎么排？", "从 0 s 开始，每隔 20 s 一个 T₂ 读数，一行一个。\n"
                            + "至少保留 5 个有效点；温度应整体下降，拟合只用填了数的点。"},
                    {"为什么 λ 偏大/偏小？", "优先检查 T₁、T₂ 是否填反，样品厚度 h 是否用了 mm 却当成 m，"
                            + "以及冷却曲线有没有混入升温段。平台只做提示，最终以实验报告要求为准。"}
            };
        } else if ("millikan".equals(d.id)) {
            own = new String[][]{
                    {"油滴留空可以吗？", "可以。U 和 t 必须成对填；只填一个或留空都会跳过这颗油滴。\n"
                            + "建议至少 3 颗有效油滴，取平均更稳。"},
                    {"U 和 t 的单位？", "U 填 V，t 填 s。下落距离 l 在系统参数里，单位是 m；"
                            + "不要把 mm 直接填进 l。"}
            };
        } else if ("labview".equals(d.id)) {
            own = new String[][]{
                    {"两个开关是什么意思？", "「扣除零点」= 实测拉力先减去空载读数 F₀；"
                            + "「零点参与拟合」= 拟合时把 0 g 那个点也算进去。\n"
                            + "两个开关互不影响，可以分别开关看结果变化。"},
                    {"F₀ 应该填什么？", "填砝码托盘空载时传感器的读数，不是理论 0 N。\n"
                            + "如果 F₀ 和第 1 个测量值差很多，先确认是不是没归零。"}
            };
        } else if ("wheatstone".equals(d.id)) {
            own = new String[][]{
                    {"交换法两次测量怎么对应？", "同一组里 R₀/ΔR/ΔI/I_m 是第一次，带 ′ 的是把 R₀ 与 Rₓ 对调后的第二次。\n"
                            + "两组不要交叉填，否则 Rₓ 会明显偏离参考值。"},
                    {"灵敏度 S 为什么很小？", "S 与检流计电流变化、电阻改变量有关；先确认 ΔI 和 ΔR 的单位与表格一致，"
                            + "再检查 I_m 是否填成了 μA。"}
            };
        } else if ("youngs".equals(d.id)) {
            own = new String[][]{
                    {"逐差法要填几组？", "标尺读数按 1~6 kg 每档两次填，平台会按逐差法配对。\n"
                            + "两次读数差通常很小；如果某一组明显跳变，先检查是不是看错标尺。"},
                    {"直径 d 要填 mm 还是 m？", "按表格填 mm（例如 0.598），平台内部会换算。\n"
                            + "千分尺零差 d₀ 也按 mm 填，带正负号；修正方式是 d = 六次读数的平均值 − d₀。"}
            };
        } else if ("galvanometer".equals(d.id)) {
            own = new String[][]{
                    {"校准表的 Δ 是哪个减哪个？", "Δ = 改装表读数 − 标准表读数，平台按这个方向算。\n"
                            + "如果整列符号反了，先检查是不是把标准表填到了改装表那一行。"},
                    {"欧姆表刻度为什么是反的？", "欧姆表满偏对应 0 Ω，指针越小电阻越大；"
                            + "按实验台刻度从左到右填格数即可，不要自己换算成电阻。"}
            };
        } else if ("photoresistor".equals(d.id)) {
            own = new String[][]{
                    {"伏安和光照两组数据要全填吗？", "不用。只填做过的那组，另一组留空即可；"
                            + "两张曲线会各自按有效点绘制。"},
                    {"光敏电阻和光敏三极管怎么切换？", "在页面顶部切换器件，两个器件的默认参数和表格是分开的，"
                            + "切换不会覆盖另一组数据。"}
            };
        } else if ("rlc".equals(d.id)) {
            own = new String[][]{
                    {"RC 和 RLC 怎么选？", "先选电路类型，表格会切换成对应的测量项。\n"
                            + "切换类型后请重新核对频率点，不要拿 RC 的数据算 RLC 的截止频率。"},
                    {"截止频率/通频带为什么对不上？", "确认频率单位是 Hz、幅值单位一致；"
                            + "平台按半功率点找截止频率，和目测曲线会有差别。"}
            };
        } else if ("em".equals(d.id)) {
            own = new String[][]{
                    {"两组数据怎么填？", "固定电压变电流、固定电流变电压是两张表，分别填。\n"
                            + "只做一组也能算，但平均结果只统计有效组。"},
                    {"e/m 的数量级？", "电子荷质比约 1.76×10¹¹ C/kg。\n"
                            + "如果结果差好几个数量级，先检查加速电压、线圈电流和半径的单位。"}
            };
        } else if ("dynamics".equals(d.id)) {
            own = new String[][]{
                    {"v-t 和 S/t-t 两张图分别看什么？", "v-t 图看加速度，S/t-t 图看初速度；"
                            + "两张图用的是同一组打点数据，填一次即可。"},
                    {"逐差法为什么要求偶数段？", "逐差法需要成对相减，段数不够时会自动少取；"
                            + "建议按实验指导书的段数填完整。"}
            };
        } else if ("string".equals(d.id)) {
            own = new String[][]{
                    {"共振频率怎么找？", "改变弦长或张力，记录每次共振时的频率；"
                            + "平台用 f-1/L 或 f-√T 关系拟合波速。"},
                    {"线密度结果偏大？", "先确认张力单位是 N、弦长单位是 m；"
                            + "如果用的是砝码质量，记得乘 g。"}
            };
        } else if ("inertia".equals(d.id)) {
            own = new String[][]{
                    {"空台、圆盘、圆环要分别填吗？", "要。每组都有自己的质量和尺寸参数，"
                            + "平台用同一套公式算转动惯量再对比理论值。"},
                    {"平行轴定理怎么验证？", "填圆环/圆盘在不同轴距下的周期，平台会画 I-d² 关系；"
                            + "轴距要从转轴中心量到质心。"}
            };
        } else if ("sound".equals(d.id)) {
            own = new String[][]{
                    {"驻波法和相位法要都填吗？", "不用，做哪种填哪种。\n"
                            + "驻波法填位置读数，相位法填时差和距离，两张表互不影响。"},
                    {"波长结果差很多？", "先确认位置读数是 mm 还是 m，以及逐差法是否按相邻波节配对；"
                            + "声速室温下约 340 m/s，可用来快速判断数量级。"}
            };
        } else if ("grating".equals(d.id)) {
            own = new String[][]{
                    {"钠灯和汞灯数据怎么分？", "先用钠灯求光栅常数 d，再用汞灯求各级波长；"
                            + "两组数据分开填，不要混用。"},
                    {"角度单位？", "填度（°），不是弧度；"
                            + "如果用了分光计的双游标，先按实验要求取平均再填。"}
            };
        } else if ("magnetic".equals(d.id)) {
            own = new String[][]{
                    {"频率/距离/中继位置三组数据都要填吗？", "不用，做哪组填哪组；"
                            + "每组会单独画曲线，互不覆盖。"},
                    {"谐振频率为什么和计算值不同？", "线圈电感、分布电容和介质都会影响；"
                            + "平台只按你填的参数算理想 LC 谐振，实测偏移是正常的。"}
            };
        } else if ("average".equals(d.id) || "tools".equals(d.id)) {
            own = new String[][]{
                    {"这页的数据会保存吗？", "会，和实验页一样按本机自动保存；"
                            + "工具页的结果也可以直接复制。"}
            };
        } else {
            own = new String[][]{
                    {"这个实验的输入顺序？", "按页面上从上到下的顺序填即可；"
                            + "带“可留空”的分组可以只填做过的那部分。"}
            };
        }

        String[][] all = new String[common.length + own.length][];
        System.arraycopy(common, 0, all, 0, common.length);
        System.arraycopy(own, 0, all, common.length, own.length);
        return all;
    }
}
