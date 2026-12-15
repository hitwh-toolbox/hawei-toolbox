package dev.jumaoqaq.toolbox.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一个实验的完整描述：输入字段 + 输出项 + 计算函数。
 * 界面由 {@link ExpPage} 统一渲染，各实验只描述"要填什么、怎么算"。
 */
public class ExpDef {

    public String id;
    public String name;
    public String category;
    public String note = "";
    public String finalLabel = "最终结果";

    public final List<Group> groups = new ArrayList<Group>();
    public final List<Out> outs = new ArrayList<Out>();
    public final List<ChartDef> charts = new ArrayList<ChartDef>();
    public CalcFn calc;
    public ChartFn chartFn;

    public ExpDef(String id, String name, String category) {
        this.id = id;
        this.name = name;
        this.category = category;
    }

    public Group group(String title, int cols) {
        Group g = new Group(title, cols);
        groups.add(g);
        return g;
    }

    public Group group(String title) {
        return group(title, 1);
    }

    /** 一项输出：标题 + 值 + 可展开的过程。 */
    public ExpDef out(String id, String label) {
        outs.add(new Out(id, label));
        return this;
    }

    public ExpDef fin(String label) {
        finalLabel = label;
        return this;
    }

    public interface CalcFn {
        void run(In in, Res out);
    }

    /** 每次计算后刷新曲线上的点。 */
    public interface ChartFn {
        void run(In in);
    }

    /** 一张折线图的说明与数据。 */
    public static class ChartDef {
        public String title;
        public String xLabel;
        public String yLabel;
        /** 导出 A4 时印在图底下的灰色小字（拟合方程之类），空串就不印。 */
        public String note = "";
        public final List<SeriesDef> series = new ArrayList<SeriesDef>();

        public ChartDef(String title, String xLabel, String yLabel) {
            this.title = title;
            this.xLabel = xLabel;
            this.yLabel = yLabel;
        }

        public SeriesDef add(String label) {
            SeriesDef s = new SeriesDef(label);
            series.add(s);
            return s;
        }

        public void clear() {
            for (int i = 0; i < series.size(); i++) series.get(i).pts.clear();
        }
    }

    /** 一条曲线。 */
    public static class SeriesDef {
        public String label;
        public final List<double[]> pts = new ArrayList<double[]>();

        public SeriesDef(String label) {
            this.label = label;
        }

        public void p(double x, double y) {
            if (Double.isNaN(x) || Double.isNaN(y)) return;
            pts.add(new double[]{x, y});
        }
    }

    public ChartDef chart(String title, String xLabel, String yLabel) {
        ChartDef c = new ChartDef(title, xLabel, yLabel);
        charts.add(c);
        return c;
    }

    /** 输入取值容器。取不到时返回 NaN，和网页 parseFloat 的行为一致。 */
    public static class In {
        public final Map<String, Double> v = new HashMap<String, Double>();

        public double d(String k) {
            Double x = v.get(k);
            return x == null ? Double.NaN : x.doubleValue();
        }

        /** 取不到或 NaN 时用默认值（对应网页的 `|| 默认值`）。 */
        public double d(String k, double def) {
            Double x = v.get(k);
            return (x == null || x.isNaN()) ? def : x.doubleValue();
        }

        /** 大于 0 才算有效。 */
        public boolean pos(String k) {
            double x = d(k);
            return !Double.isNaN(x) && x > 0;
        }

        public boolean has(String k) {
            Double x = v.get(k);
            return x != null && !x.isNaN();
        }

        /** 批量取，只保留有效正值，用于逐差/平均这类场景。 */
        public List<Double> posList(String prefix, int from, int to) {
            List<Double> out = new ArrayList<Double>();
            for (int i = from; i <= to; i++) {
                double x = d(prefix + i);
                if (!Double.isNaN(x) && x > 0) out.add(x);
            }
            return out;
        }
    }

    /** 输出容器：值是必须的，过程可选。 */
    public static class Res {
        public final LinkedHashMap<String, String> vals = new LinkedHashMap<String, String>();
        public final LinkedHashMap<String, String> procs = new LinkedHashMap<String, String>();
        public String fin = "";

        public void v(String id, String text) {
            vals.put(id, text);
        }

        public void p(String id, String text) {
            procs.put(id, text);
        }
    }

    public static class Group {
        public final String title;
        public final int cols;
        public final List<Field> fields = new ArrayList<Field>();
        /** 动态分组：字段数量可由用户增减（网页端导热温度列表就是这种）。 */
        public boolean dynamic;
        public int dynDefault;
        public int dynMin = 2;
        public int dynMax;

        public Group(String title, int cols) {
            this.title = title;
            this.cols = cols;
        }

        public Group f(String id, String label, String def) {
            fields.add(new Field(id, label, def));
            return this;
        }

        public Group f(String id, String label, double def) {
            return f(id, label, Calc.num(def));
        }

        /** 布尔开关：界面用 Switch 展示，内部仍按 "1"/"0" 存取，计算逻辑不变。 */
        public Group t(String id, String label, boolean def) {
            Field f = new Field(id, label, def ? "1" : "0");
            f.toggle = true;
            fields.add(f);
            return this;
        }
    }

    public static class Field {
        public final String id;
        public final String label;
        public final String def;
        /** true：界面用开关展示，值仍存 "1"/"0"。 */
        public boolean toggle;

        public Field(String id, String label, String def) {
            this.id = id;
            this.label = label;
            this.def = def;
        }
    }

    public static class Out {
        public final String id;
        public final String label;

        public Out(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }
}
