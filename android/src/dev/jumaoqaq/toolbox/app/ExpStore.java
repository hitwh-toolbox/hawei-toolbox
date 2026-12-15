package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONObject;

/**
 * 实验数据统一存储（数据同步第一步：本地结构统一）。
 *
 * <p>每个实验一份文档：key = {@code "exp.<实验id>"}，value = {@code {"字段名":"值",...}} 的 JSON。
 * 与网页端 {@code localStorage['dw_platform_state_v1'][实验id]} 的逻辑结构一致，
 * 字段名两端同源（同一套输入定义），为后续网页↔手机同步铺路。</p>
 *
 * <p>旧版散键 {@code exp_<id>_<字段>} 在首次读取该实验时自动归并进文档并删除，
 * 老用户升级不丢数据。</p>
 */
final class ExpStore {

    private static final String PREF = "dw_app";
    /** 旧散键前缀。 */
    private static final String LEGACY = "exp_";
    /** 新文档 key 前缀：exp.<id>。 */
    private static final String DOC = "exp.";
    /** 最近一次保存时间（毫秒），只用于显示“已保存”，不参与同步。 */
    private static final String SAVED = "exp_saved.";
    /** 内置默认数据版本：改了默认值就改这里，旧存档只做一次针对性迁移。 */
    private static final String DEFAULTS_VER = "2.5.5";
    private static final String DEFAULTS_KEY = "exp_defaults_ver";
    /** 老版本没有账号命名空间；升级后只把旧文档归给“第一次打开时的当前账号”，之后不再迁移。 */
    private static final String OWNER_MIGRATED_KEY = "exp_owner_migrated_v1";

    private ExpStore() {
    }

    /**
     * 把旧版本留下的、仍是旧默认值的字段迁到新默认值。
     * 只改“值碰巧等于旧默认值”的字段；用户自己改过的值不动。
     */
    static void migrateDefaults(Context c) {
        SharedPreferences sp = sp(c);
        if (DEFAULTS_VER.equals(sp.getString(DEFAULTS_KEY, ""))) return;
        SharedPreferences.Editor ed = sp.edit();
        migrateDefault(c, ed, "labview", "LV_zero", "0", "1");
        migrateDefault(c, ed, "labview", "LV_inc0", "0", "1");
        migrateDefault(c, ed, "magnetic", "MG_f8", "2.94", "2.44");
        ed.putString(DEFAULTS_KEY, DEFAULTS_VER).apply();
    }

    private static void migrateDefault(Context c, SharedPreferences.Editor ed,
                                       String expId, String field, String oldVal, String newVal) {
        JSONObject obj = doc(c, expId);
        if (!oldVal.equals(obj.optString(field, null))) return;
        try {
            obj.put(field, newVal);
            ed.putString(key(c, DOC + expId), obj.toString());
        } catch (Exception ignore) {
        }
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 实验文档按账号隔离；未登录时用无前缀的本地空间。 */
    private static String ns(Context c) {
        long uid = Account.uid(c);
        return uid > 0 ? "u" + uid + "." : "";
    }

    private static String key(Context c, String base) {
        return ns(c) + base;
    }

    /**
     * 2.6.1：账号命名空间上线前，实验文档是无前缀的 exp.*。
     * 第一次以登录态读取时把它们归给当前账号；只做一次，之后切换账号不会互相继承。
     */
    private static void migrateLegacyOwner(Context c) {
        if (ns(c).length() == 0) return;
        SharedPreferences sp = sp(c);
        if (sp.getBoolean(OWNER_MIGRATED_KEY, false)) return;
        SharedPreferences.Editor ed = sp.edit();
        for (java.util.Map.Entry<String, ?> e : sp.getAll().entrySet()) {
            String k = e.getKey();
            if (k == null) continue;
            if (!k.startsWith(DOC) && !k.startsWith(SAVED)) continue;
            Object v = e.getValue();
            String nk = ns(c) + k;
            // 文档是 String，保存时间是 Long；不能一律按 String 读，
            // 否则 getAll 里的 exp_saved.* 会抛 ClassCastException。
            if (v instanceof String) ed.putString(nk, (String) v);
            else if (v instanceof Long) ed.putLong(nk, (Long) v);
            else if (v instanceof Integer) ed.putInt(nk, (Integer) v);
            else if (v instanceof Float) ed.putFloat(nk, (Float) v);
            else if (v instanceof Boolean) ed.putBoolean(nk, (Boolean) v);
            else if (v instanceof java.util.Set) {
                //noinspection unchecked
                ed.putStringSet(nk, (java.util.Set<String>) v);
            }
        }
        ed.putBoolean(OWNER_MIGRATED_KEY, true).apply();
    }

    /**
     * 读取该实验整份文档。文档不存在时尝试从旧散键迁移（一次性）。
     * 永不返回 null；解析失败按空文档处理，不影响页面。
     */
    static JSONObject doc(Context c, String expId) {
        SharedPreferences sp = sp(c);
        migrateLegacyOwner(c);
        String docKey = key(c, DOC + expId);
        String raw = sp.getString(docKey, null);
        JSONObject obj = new JSONObject();
        if (raw != null) {
            try {
                return new JSONObject(raw);
            } catch (Exception e) {
                Log.d("ExpStore", "文档解析失败，按空处理: " + docKey);
            }
        }
        // 迁移：旧散键 exp_<id>_<字段> → 文档。只迁移未登录的本地空间，
        // 登录后不把无归属的旧数据自动塞进当前账号，避免跨账号污染。
        if (ns(c).length() > 0) return obj;
        String head = LEGACY + expId + "_";
        java.util.Map<String, ?> all = sp.getAll();
        boolean found = false;
        SharedPreferences.Editor ed = sp.edit();
        for (java.util.Map.Entry<String, ?> e : all.entrySet()) {
            String k = e.getKey();
            if (k == null || !k.startsWith(head)) continue;
            Object v = e.getValue();
            if (v == null) continue;
            try {
                obj.put(k.substring(head.length()), String.valueOf(v));
                found = true;
                ed.remove(k);
            } catch (Exception ignore) {
            }
        }
        if (found) {
            ed.putString(docKey, obj.toString());
            ed.apply();
            Log.d("ExpStore", "已迁移 " + obj.length() + " 个字段到 " + docKey);
        }
        return obj;
    }

    /** 读单个字段；不存在返回 null（调用方用默认值兜底）。 */
    static String get(Context c, String expId, String field) {
        String v = doc(c, expId).optString(field, null);
        return v == null || v.length() == 0 ? null : v;
    }

    /** 把该实验的全部输入写回文档（覆盖式，字段集合固定）。 */
    static void put(Context c, String expId, String[] fields, String[] values) {
        JSONObject obj = doc(c, expId);
        for (int i = 0; i < fields.length; i++) {
            try {
                obj.put(fields[i], values[i] == null ? "" : values[i]);
            } catch (Exception ignore) {
            }
        }
        sp(c).edit().putString(key(c, DOC + expId), obj.toString())
                .putLong(key(c, SAVED + expId), System.currentTimeMillis()).apply();
    }

    /** 最近一次本机保存时间；从未保存返回 0。 */
    static long lastSaved(Context c, String expId) {
        migrateLegacyOwner(c);
        return sp(c).getLong(key(c, SAVED + expId), 0L);
    }

    /** 是否存在“用户填过”的草稿（至少有一个非空值）。 */
    static boolean hasDraft(Context c, String expId) {
        JSONObject obj = doc(c, expId);
        java.util.Iterator<String> it = obj.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (k.startsWith("__dyn_")) continue;
            String v = obj.optString(k, "");
            if (v != null && v.trim().length() > 0) return true;
        }
        return false;
    }

    // ---- 以下供数据同步（DataSync）使用 ----

    /** 原样覆盖整份文档（远端合并用），不做迁移。 */
    static void putRaw(Context c, String expId, JSONObject obj) {
        sp(c).edit().putString(key(c, DOC + expId), obj.toString())
                .putLong(key(c, SAVED + expId), System.currentTimeMillis()).apply();
    }

    /** 是否有一份本地文档（空文档也算存在；用于区分“没填过”和“重置后待删”）。 */
    static boolean exists(Context c, String expId) {
        migrateLegacyOwner(c);
        return sp(c).contains(key(c, DOC + expId));
    }

    /** 删除该实验文档；确实删了返回 true（供墓碑合并判断）。 */
    static boolean remove(Context c, String expId) {
        SharedPreferences sp = sp(c);
        if (sp.getString(key(c, DOC + expId), null) == null) return false;
        sp.edit().remove(key(c, DOC + expId)).remove(key(c, SAVED + expId)).apply();
        return true;
    }

    /** 本地已有文档的全部实验 id。 */
    static java.util.List<String> ids(Context c) {
        migrateLegacyOwner(c);
        java.util.List<String> out = new java.util.ArrayList<String>();
        String prefix = key(c, DOC);
        for (String k : sp(c).getAll().keySet()) {
            if (k != null && k.startsWith(prefix)) out.add(k.substring(prefix.length()));
        }
        return out;
    }
}
