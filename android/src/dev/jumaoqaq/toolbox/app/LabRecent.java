package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** 最近打开的大物实验：只存实验 id，不存任何实验数据。 */
final class LabRecent {

    private static final String KEY = "lab_recent_v1";
    private static final int MAX = 5;

    private LabRecent() {
    }

    static void mark(Context c, String id) {
        if (id == null || id.length() == 0) return;
        List<String> ids = ids(c);
        ids.remove(id);
        ids.add(0, id);
        while (ids.size() > MAX) ids.remove(ids.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ids.get(i));
        }
        sp(c).edit().putString(KEY, sb.toString()).apply();
    }

    static List<String> ids(Context c) {
        List<String> out = new ArrayList<String>();
        String raw = sp(c).getString(KEY, "");
        if (raw == null || raw.length() == 0) return out;
        String[] parts = raw.split(",");
        for (int i = 0; i < parts.length; i++) {
            String id = parts[i].trim();
            if (id.length() > 0 && Exps.byId(id) != null && !out.contains(id)) out.add(id);
        }
        return out;
    }

    static String last(Context c) {
        List<String> ids = ids(c);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("dw_app", Context.MODE_PRIVATE);
    }
}
