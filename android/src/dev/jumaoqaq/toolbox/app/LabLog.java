package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 本机实验操作日志（轻量“观测”）。
 *
 * <p>只记录入口、保存、重置、计算异常等事件，不记录输入的具体数值、账号或网络信息。
 * 用来在用户反馈时附上可复现的上下文，默认不出现在界面上。</p>
 */
final class LabLog {

    private static final String PREF = "dw_app";
    private static final String KEY = "lab_log_v1";
    private static final int MAX = 40;

    private LabLog() {
    }

    static void event(Context c, String text) {
        if (text == null || text.length() == 0) return;
        try {
            SharedPreferences sp = sp(c);
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            JSONObject o = new JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("e", text.length() > 160 ? text.substring(0, 160) : text);
            arr.put(o);
            while (arr.length() > MAX) arr.remove(0);
            sp.edit().putString(KEY, arr.toString()).apply();
        } catch (Exception ignore) {
        }
    }

    static void error(Context c, String expId, Throwable t) {
        String name = t == null ? "unknown" : t.getClass().getSimpleName();
        event(c, "calc_error " + (expId == null ? "" : expId) + " " + name);
    }

    static String dump(Context c, int max) {
        StringBuilder sb = new StringBuilder();
        try {
            JSONArray arr = new JSONArray(sp(c).getString(KEY, "[]"));
            int from = Math.max(0, arr.length() - max);
            SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA);
            for (int i = from; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(f.format(new Date(o.optLong("t")))).append("  ").append(o.optString("e"));
            }
        } catch (Exception ignore) {
        }
        return sb.length() == 0 ? "（暂无本机操作记录）" : sb.toString();
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }
}
