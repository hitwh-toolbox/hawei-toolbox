package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 日常行为分记录：本机存一串加分项，随时看总分。
 *
 * <p>纯本地（SharedPreferences + JSON），不登录、不同步、不上传——这就是个记事本，
 * 换手机不带走，卸载也没了。想长期留就自己截图。</p>
 */
public final class Behavior {

    private static final String PREF = "dw_behavior";
    private static final String KEY = "items";

    private Behavior() {
    }

    /** 一条记录：名称可空、分数必填、备注可空，时间用来排序和显示。 */
    public static final class Item {
        public String name;
        public double score;
        public String memo;
        public long at;

        public Item(String name, double score, long at) {
            this(name, score, "", at);
        }

        public Item(String name, double score, String memo, long at) {
            this.name = name;
            this.score = score;
            this.memo = memo == null ? "" : memo;
            this.at = at;
        }
    }

    public static List<Item> list(Context c) {
        List<Item> out = new ArrayList<Item>();
        String raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                out.add(new Item(o.optString("n", ""), o.optDouble("s", 0),
                        o.optString("m", ""), o.optLong("t", 0)));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void save(Context c, List<Item> items) {
        JSONArray arr = new JSONArray();
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            try {
                JSONObject o = new JSONObject();
                o.put("n", it.name == null ? "" : it.name);
                o.put("s", it.score);
                o.put("m", it.memo == null ? "" : it.memo);
                o.put("t", it.at);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(KEY, arr.toString()).apply();
    }

    /** 新记录插到最上面。 */
    public static void add(Context c, String name, double score, String memo) {
        List<Item> l = list(c);
        l.add(0, new Item(name == null ? "" : name.trim(), score,
                memo == null ? "" : memo.trim(), System.currentTimeMillis()));
        save(c, l);
    }

    public static void remove(Context c, int index) {
        List<Item> l = list(c);
        if (index < 0 || index >= l.size()) return;
        l.remove(index);
        save(c, l);
    }

    public static void clear(Context c) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY).apply();
    }

    public static double total(Context c) {
        return total(list(c));
    }

    public static double total(List<Item> items) {
        double s = 0;
        for (int i = 0; i < items.size(); i++) s += items.get(i).score;
        return s;
    }

    /** +2 / −1.5 / 0，正数带加号，负数用长一点的减号。 */
    public static String fmt(double v) {
        String n = Calc.num(Math.abs(v));
        if (v > 0) return "+" + n;
        if (v < 0) return "−" + n;
        return "0";
    }

    /** 记下的时间，看到分钟就行：今天 21:35 / 昨天 09:02 / 12-03 21:35 / 2025-12-03 21:35。 */
    public static String fmtTime(long at) {
        if (at <= 0) return "";
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.util.Calendar t = java.util.Calendar.getInstance();
        t.setTimeInMillis(at);
        String hm = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA).format(new java.util.Date(at));
        if (now.get(java.util.Calendar.YEAR) == t.get(java.util.Calendar.YEAR)) {
            int d = now.get(java.util.Calendar.DAY_OF_YEAR) - t.get(java.util.Calendar.DAY_OF_YEAR);
            if (d == 0) return "今天 " + hm;
            if (d == 1) return "昨天 " + hm;
            return new java.text.SimpleDateFormat("MM-dd", java.util.Locale.CHINA).format(new java.util.Date(at)) + " " + hm;
        }
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA).format(new java.util.Date(at)) + " " + hm;
    }
}
