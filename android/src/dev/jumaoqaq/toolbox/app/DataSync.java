package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Map;

/**
 * 网页↔手机数据同步（数据同步第四步：安卓端接入，交接文档 6.4）。
 *
 * <p>数据范围：ExpStore 里的实验文档（kind='exp'，key='exp.&lt;实验id&gt;'），与网页端一致。
 * 拉取：进入前台时增量拉取；推送：用户改动输入后防抖 2 秒、切后台立即推；
 * 离线：dirty 清单持久化，30 秒补传；冲突：逐条 LWW，本地未推送且更新则保留，
 * 推送被服务端拒绝时采纳服务端版本。server_time 用于校正本机时钟偏移。</p>
 *
 * <p>网络回调都在主线程（Net.call 保证），与 ExpStore 的读写天然串行；
 * 响应解析统一走 Net.Json（Map/List），文档存储用 org.json，两者互转边界只在 value 字符串。</p>
 */
public final class DataSync {

    /** 当前实验页的刷新回调：远端合并到本页数据后把值写回输入框。 */
    public interface Watch {
        void onData(JSONObject doc);
    }

    private static final String PREF = "dw_sync";
    private static final long PUSH_DEBOUNCE = 2000;
    private static final long RETRY_DELAY = 30000;
    /** 用户正在输入的页面在 5 秒内不接受远端覆盖。 */
    private static final long BUSY_MS = 5000;

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static long clockOff = 0;           // server_time - 本机时间
    private static long lastInputAt = 0;
    private static String visibleExpId = null;
    private static Watch watcher = null;
    private static Runnable pushTask = null;
    private static Runnable retryTask = null;
    private static boolean pulling = false;
    /** 账号切换代次：旧账号还在飞的拉取/推送回调不能改到新账号的状态。 */
    private static long epoch = 0;

    private DataSync() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static long now() {
        return System.currentTimeMillis() + clockOff;
    }

    private static JSONObject dirtyObj(Context c) {
        try {
            return new JSONObject(sp(c).getString("dirty", "{}"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    // ---------------- 对 ExpPage 的接口 ----------------

    /** 用户改动了 expId 的输入（TextWatcher 里调）。未登录也记录，登录后自动补传。 */
    static void dirty(Context c, String expId) {
        try {
            JSONObject d = dirtyObj(c);
            d.put(expId, now());
            sp(c).edit().putString("dirty", d.toString()).apply();
        } catch (Exception ignore) {
        }
        schedulePush(c);
    }

    /** 用户正在输入（busy 保护计时）。 */
    static void markInput() {
        lastInputAt = System.currentTimeMillis();
    }

    /** 实验页打开时注册；合并到该页数据后回调 onData（主线程）。 */
    public static void watch(String expId, Watch w) {
        visibleExpId = expId;
        watcher = w;
    }

    /** 页面离开时注销，防止回调写到已分离的输入框。 */
    public static void unwatch() {
        visibleExpId = null;
        watcher = null;
    }

    // ---------------- 生命周期（MainActivity 调） ----------------

    /** 回到前台：拉取远端增量。 */
    public static void onResume(Context c) {
        pull(c);
    }

    /** 退到后台：把未推送的改动立即推上去。watcher 留着，回前台还能继续接收合并。 */
    public static void onPause(Context c) {
        flushPush(c);
    }

    /**
     * 退出登录 / 切换账号时清空同步状态。
     * 必须同时清脏队列和 lastSync：否则旧账号没推完的实验会被推到新账号，
     * 新账号也会因为沿用旧游标而漏拉数据。epoch 让还在路上的回调直接作废。
     */
    static void reset(Context c) {
        epoch++;
        if (pushTask != null) {
            H.removeCallbacks(pushTask);
            pushTask = null;
        }
        if (retryTask != null) {
            H.removeCallbacks(retryTask);
            retryTask = null;
        }
        pulling = false;
        unwatch();
        clockOff = 0;
        lastInputAt = 0;
        sp(c).edit().clear().apply();
    }

    // ---------------- 拉取 ----------------

    private static void pull(final Context c) {
        final String tk = Account.token(c);
        if (tk.length() == 0 || pulling) return;
        pulling = true;
        final long ep = epoch;
        final long since = sp(c).getLong("lastSync", 0);
        Net.call("GET", "/api/data?since=" + since, null, tk, new Net.Cb() {
            @Override
            public void ok(Object json) {
                if (ep != epoch) return;
                pulling = false;
                try {
                    Map<String, Object> d = Net.Json.obj(json);
                    if (!Net.Json.bool(d, "ok", false)) return;
                    clockOff = Net.Json.lng(d, "server_time", 0) - System.currentTimeMillis();
                    List<Object> items = Net.Json.arr(d, "items");
                    JSONObject dirty = dirtyObj(c);
                    final java.util.List<String> changed = new java.util.ArrayList<String>();
                    // 首次全量：本地有而服务器没有的实验 → 标脏上传（验收用例 6：上传不清空）
                    if (since == 0) {
                        java.util.Set<String> have = new java.util.HashSet<String>();
                        for (Object o : items) {
                            Map<String, Object> it = Net.Json.obj(o);
                            if ("exp".equals(Net.Json.str(it, "kind", ""))) {
                                have.add(Net.Json.str(it, "key", ""));
                            }
                        }
                        for (String id : ExpStore.ids(c)) {
                            if (!have.contains("exp." + id) && !dirty.has(id)) {
                                dirty.put(id, now());
                            }
                        }
                    }
                    for (Object o : items) {
                        Map<String, Object> it = Net.Json.obj(o);
                        if (!"exp".equals(Net.Json.str(it, "kind", ""))) continue;
                        String key = Net.Json.str(it, "key", "");
                        if (!key.startsWith("exp.")) continue;
                        String id = key.substring(4);
                        long remoteT = Net.Json.lng(it, "updated_at", 0);
                        // 本地有未推送且更新的改动：保留本地，等推送
                        if (dirty.has(id) && dirty.getLong(id) > remoteT) continue;
                        // 用户正在输入该页：跳过，等推送解决
                        if (id.equals(visibleExpId)
                                && System.currentTimeMillis() - lastInputAt < BUSY_MS) continue;
                        if (Net.Json.bool(it, "deleted", false)) {
                            boolean had = ExpStore.remove(c, id);
                            if (had || id.equals(visibleExpId)) changed.add(id);
                            dirty.remove(id);
                        } else {
                            JSONObject remote = new JSONObject(Net.Json.str(it, "value", "{}"));
                            boolean empty = remote.length() == 0;
                            if (!remote.toString().equals(ExpStore.doc(c, id).toString())) {
                                if (empty) ExpStore.remove(c, id);
                                else ExpStore.putRaw(c, id, remote);
                                changed.add(id);
                            }
                            dirty.remove(id);
                        }
                    }
                    sp(c).edit().putLong("lastSync", Net.Json.lng(d, "server_time", now()))
                            .putString("dirty", dirty.toString()).apply();
                    for (String id : changed) {
                        if (id.equals(visibleExpId) && watcher != null) {
                            watcher.onData(ExpStore.doc(c, id));
                        }
                    }
                    StringBuilder det = new StringBuilder();
                    for (Object o : items) {
                        Map<String, Object> it = Net.Json.obj(o);
                        det.append(Net.Json.str(it, "key", "?")).append("(u")
                                .append(Net.Json.lng(it, "updated_at", 0)).append(Net.Json.bool(it, "deleted", false) ? ",墓碑" : "")
                                .append(") ");
                    }
                    Log.d("DataSync", "拉取完成：" + items.size() + " 条，合并 " + changed.size() + " 页：" + det);
                    if (dirty.length() > 0) schedulePush(c);
                } catch (Exception e) {
                    Log.d("DataSync", "pull 解析失败 " + e);
                }
            }

            @Override
            public void fail(String msg) {
                if (ep != epoch) return;
                pulling = false;
                Log.d("DataSync", "拉取失败：" + msg);
            }
        });
    }

    // ---------------- 推送 ----------------

    private static void schedulePush(final Context c) {
        if (pushTask != null) H.removeCallbacks(pushTask);
        pushTask = new Runnable() {
            @Override
            public void run() {
                pushTask = null;
                pushNow(c);
            }
        };
        H.postDelayed(pushTask, PUSH_DEBOUNCE);
    }

    private static void flushPush(Context c) {
        if (pushTask != null) {
            H.removeCallbacks(pushTask);
            pushTask = null;
            pushNow(c);
        }
    }

    private static void retry(final Context c) {
        if (retryTask != null) H.removeCallbacks(retryTask);
        retryTask = new Runnable() {
            @Override
            public void run() {
                retryTask = null;
                pushNow(c);
            }
        };
        H.postDelayed(retryTask, RETRY_DELAY);
    }

    private static void pushNow(final Context c) {
        final String tk = Account.token(c);
        final JSONObject pushed = dirtyObj(c);
        if (tk.length() == 0 || pushed.length() == 0) return;
        final long ep = epoch;
        try {
            JSONArray items = new JSONArray();
            java.util.Iterator<String> it = pushed.keys();
            while (it.hasNext()) {
                String id = it.next();
                JSONObject doc = ExpStore.doc(c, id);
                boolean exists = ExpStore.exists(c, id);
                JSONObject o = new JSONObject();
                o.put("kind", "exp");
                o.put("key", "exp." + id);
                o.put("value", exists ? doc.toString() : "{}");
                o.put("rev", 1);
                o.put("updated_at", pushed.getLong(id));
                o.put("deleted", !exists);
                items.put(o);
            }
            Net.call("PUT", "/api/data",
                    new JSONObject().put("items", items).toString(), tk, new Net.Cb() {
                        @Override
                        public void ok(Object json) {
                            if (ep != epoch) return;
                            try {
                                Map<String, Object> d = Net.Json.obj(json);
                                if (!Net.Json.bool(d, "ok", false)) {
                                    retry(c);
                                    return;
                                }
                                clockOff = Net.Json.lng(d, "server_time", 0) - System.currentTimeMillis();
                                JSONObject dirty = dirtyObj(c);
                                final java.util.List<String> changed = new java.util.ArrayList<String>();
                                List<Object> its = Net.Json.arr(d, "items");
                                for (Object o : its) {
                                    Map<String, Object> r = Net.Json.obj(o);
                                    String key = Net.Json.str(r, "key", "");
                                    if (!key.startsWith("exp.")) continue;
                                    String id = key.substring(4);
                                    long pushedT = pushed.optLong(id, 0);
                                    // 推送期间用户又有新改动：保留，等下一轮推送
                                    if (dirty.has(id) && dirty.getLong(id) > pushedT) continue;
                                    // 本地被服务端 LWW 拒绝：采纳服务端版本
                                    if (Net.Json.lng(r, "updated_at", 0) > pushedT) {
                                        if (Net.Json.bool(r, "deleted", false)) {
                                            ExpStore.remove(c, id);
                                        } else {
                                            JSONObject remote = new JSONObject(Net.Json.str(r, "value", "{}"));
                                            if (remote.length() == 0) ExpStore.remove(c, id);
                                            else ExpStore.putRaw(c, id, remote);
                                        }
                                        changed.add(id);
                                    }
                                    dirty.remove(id);
                                }
                                sp(c).edit().putString("dirty", dirty.toString()).apply();
                                for (String id : changed) {
                                    if (id.equals(visibleExpId) && watcher != null) {
                                        watcher.onData(ExpStore.doc(c, id));
                                    }
                                }
                                Log.d("DataSync", "推送完成，dirty 剩 " + dirty.length() + " 条");
                            } catch (Exception e) {
                                Log.d("DataSync", "push 处理失败 " + e);
                            }
                        }

                        @Override
                        public void fail(String msg) {
                            if (ep != epoch) return;
                            Log.d("DataSync", "推送失败，30 秒后补传：" + msg);
                            retry(c);
                        }
                    });
        } catch (Exception e) {
            Log.d("DataSync", "push 构造失败 " + e);
        }
    }
}
