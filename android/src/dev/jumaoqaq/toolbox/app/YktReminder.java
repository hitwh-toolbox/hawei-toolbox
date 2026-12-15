package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * 截止提醒：像定闹钟，截止前按用户选的提前量发通知。
 *
 * <p>机制：作业 tab 数据同步完，把未截止的项（考试 + 试卷）按「截止时刻 − 提前量」
 * 用 AlarmManager 注册精确闹钟；到点由 {@link YktReminderReceiver} 发通知。
 * App 进程死了也能触发（receiver 是 manifest 注册的）。</p>
 *
 * <p>2.5.0 起抗重启：整批闹钟同时落盘（{@link #KEY_ALARMS}）。手机重启会把 AlarmManager
 * 里的闹钟全部清空，由 {@code YktBootReceiver} 在开机/更新后调 {@link #restore(Context)}
 * 原样挂回去；{@code MainActivity.onResume} 也会兜一次。错过的提醒点（已过点、还没截止）
 * 恢复时 5 秒后补发一条。</p>
 *
 * <p>边界：只有「已经同步到本机」的作业能恢复。新作业仍要打开一次 App（进作业页）
 * 才会排出来——没有常驻服务、没有轮询，这是无后台流量约束下的取舍。</p>
 *
 * <p>精度：Android 12+ 想要精确闹钟得要 SCHEDULE_EXACT_ALARM，用户没在系统设置里
 * 给「闹钟和提醒」授权时 setExactAndAllowWhileIdle 会抛 SecurityException——
 * 回退 setAndAllowWhileIdle（非精确，系统在窗口期内触发，±15 分钟级）。
 * 对截止提醒这个精度完全够；2.5.0 起进待办页会用 {@link #ensureExact(Activity)} 引导一次。</p>
 *
 * <p>提前量数据模型：全部存「分钟数」字符串（如 "1440" = 1 天）。
 * KEY_LEADS = 勾选启用的提前量；KEY_ALL = 弹窗里展示的全部候选（含自定义）；
 * KEY_MODES = 每个提前量对应的提醒方式（静默 / 仅声音 / 仅震动 / 声音+震动 / 强提醒）。
 * 旧版存的 "24h"/"6h"/"1h" 在读取时自动迁移成分钟；2.6.9 升级时旧档位统一迁移为仅震动。</p>
 */
public class YktReminder {

    /** 常用候选（分钟）：1 天 / 6 小时 / 3 小时 / 1 小时 / 30 分钟 / 15 分钟。 */
    private static final String[] DEFAULT_ALL = {"1440", "360", "180", "60", "30", "15"};
    /** 新用户的默认三档：1 天静默、3 小时声音+震动、1 小时强提醒。 */
    private static final String[] DEFAULT_SEL = {"1440", "180", "60"};

    /** 旧版 key → 分钟，读取时迁移一次。 */
    private static String legacyToMin(String k) {
        if ("24h".equals(k)) return "1440";
        if ("6h".equals(k)) return "360";
        if ("1h".equals(k)) return "60";
        return null;
    }

    private static final String PREFS = "ykt_reminder";
    private static final String KEY_LEADS = "leads";
    private static final String KEY_ALL = "lead_all";
    private static final String KEY_KEYS = "registered";
    /** 2.5.0：整批闹钟存档，开机后照这个恢复（AlarmManager 重启会清空）。 */
    private static final String KEY_ALARMS = "alarms";
    /** 2.6.9：每个提前档位对应的提醒方式，JSON：{"180":"sound_vibrate"}。 */
    private static final String KEY_MODES = "modes";

    static final String MODE_QUIET = "quiet";
    static final String MODE_SOUND = "sound";
    static final String MODE_VIBRATE = "vibrate";
    static final String MODE_SOUND_VIBRATE = "sound_vibrate";
    static final String MODE_STRONG = "strong";
    private static final String[] MODE_KEYS = {
            MODE_QUIET, MODE_SOUND, MODE_VIBRATE, MODE_SOUND_VIBRATE, MODE_STRONG
    };
    private static final String[] MODE_LABELS = {
            "静默", "仅声音", "仅震动", "声音+震动", "强提醒"
    };
    /** 预览和通知渠道共用同一组震动波形，避免「试听」和实际提醒强度不一致。 */
    static final long[] VIBRATE_LIGHT = {0, 250, 120, 250};
    static final long[] VIBRATE_STRONG = {0, 500, 200, 500};
    /** 更新提示只弹一次；用版本号隔开，以后大改可以换 key。 */
    private static final String KEY_UPGRADE_NOTICE = "upgrade_notice_269";
    /** 首次保存提醒后自动弹一次后台保活引导。 */
    private static final String KEY_KEEP_ALIVE_GUIDE = "keep_alive_guide_269";
    /** 2.6.9：23:30–07:30 勿扰，期间到点的提醒统一挪到 07:30。 */
    private static final String KEY_NIGHT_QUIET = "night_quiet";

    /** 夜间勿扰固定时段：23:30 到次日 07:30。 */
    static boolean nightQuiet(Context c) {
        return prefs(c).getBoolean(key(c, KEY_NIGHT_QUIET), true);
    }

    static void setNightQuiet(Context c, boolean on) {
        prefs(c).edit().putBoolean(key(c, KEY_NIGHT_QUIET), on).apply();
    }

    private static int minuteOfDay(long ms) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ms);
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
    }

    /** 23:30（含）到次日 07:30（不含）算夜间。 */
    private static boolean inNightQuiet(long ms) {
        int m = minuteOfDay(ms);
        return m >= 23 * 60 + 30 || m < 7 * 60 + 30;
    }

    /** 把夜间触发点挪到下一个 07:30；不在夜间则原样返回。 */
    private static long shiftOutOfNight(long trigger) {
        if (!inNightQuiet(trigger)) return trigger;
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(trigger);
        // 23:30 之后属于“前一天晚上”，要加一天到次日早上
        if (cal.get(Calendar.HOUR_OF_DAY) >= 23) {
            cal.add(Calendar.DAY_OF_MONTH, 1);
        }
        cal.set(Calendar.HOUR_OF_DAY, 7);
        cal.set(Calendar.MINUTE, 30);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * 提醒配置和闹钟存档按工具箱主账号隔离。
     * 旧版全局 key 仍然作为兜底，升级后不会因为找不到新 key 而回到默认值。
     */
    private static String scope(Context c) {
        long uid = Account.uid(c);
        return uid > 0L ? "u" + uid : "anon";
    }

    private static String key(Context c, String base) {
        return base + "@" + scope(c);
    }

    private static Set<String> readSet(Context c, String base, Set<String> fallback) {
        SharedPreferences p = prefs(c);
        Set<String> raw = p.getStringSet(key(c, base), null);
        if (raw == null) raw = p.getStringSet(base, null); // 2.6.7 及更早的全局配置
        if (raw == null) raw = fallback;
        return migrate(raw);
    }

    private static void writeSet(Context c, String base, Set<String> value) {
        prefs(c).edit().putStringSet(key(c, base), value).apply();
    }

    /** 把旧格式 key 集合迁移成分钟字符串集合；纯数字原样通过。 */
    private static Set<String> migrate(Set<String> raw) {
        Set<String> out = new LinkedHashSet<String>();
        for (String k : raw) {
            String m = legacyToMin(k);
            out.add(m != null ? m : k);
        }
        return out;
    }

    /** 新用户按提前量给默认方式；旧用户统一迁移成「仅震动」。 */
    private static String defaultModeForLead(String lead) {
        int mins;
        try {
            mins = Integer.parseInt(lead);
        } catch (Exception e) {
            return MODE_VIBRATE;
        }
        if (mins >= 1440) return MODE_QUIET;
        if (mins <= 60) return MODE_STRONG;
        return MODE_SOUND_VIBRATE;
    }

    static String normalizeMode(String mode) {
        if (MODE_QUIET.equals(mode) || MODE_SOUND.equals(mode)
                || MODE_VIBRATE.equals(mode) || MODE_SOUND_VIBRATE.equals(mode)
                || MODE_STRONG.equals(mode)) {
            return mode;
        }
        // 旧闹钟存档没有 mode，按用户升级时的约定统一当作「仅震动」
        return MODE_VIBRATE;
    }

    static String modeLabel(String mode) {
        mode = normalizeMode(mode);
        for (int i = 0; i < MODE_KEYS.length; i++) {
            if (MODE_KEYS[i].equals(mode)) return MODE_LABELS[i];
        }
        return MODE_LABELS[2];
    }

    private static org.json.JSONObject parseModes(String raw) {
        if (raw == null || raw.trim().length() == 0) return null;
        try {
            return new org.json.JSONObject(raw);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 读取提前档位 → 提醒方式。
     * 第一次升级且本地已有旧提前量时，全部写为「仅震动」；
     * 全新安装没有旧配置，则按 {@link #DEFAULT_SEL} 的默认节奏。
     */
    static org.json.JSONObject modes(Context c) {
        SharedPreferences p = prefs(c);
        String raw = p.getString(key(c, KEY_MODES), null);
        if (raw == null) raw = p.getString(KEY_MODES, null);
        org.json.JSONObject parsed = parseModes(raw);
        if (parsed != null) return parsed;

        boolean legacy = p.contains(key(c, KEY_LEADS)) || p.contains(KEY_LEADS)
                || p.contains(key(c, KEY_ALARMS)) || p.contains(KEY_ALARMS);
        org.json.JSONObject out = new org.json.JSONObject();
        Set<String> leads = leads(c);
        for (String lead : leads) {
            try {
                out.put(lead, legacy ? MODE_VIBRATE : defaultModeForLead(lead));
            } catch (Exception ignore) {
            }
        }
        p.edit().putString(key(c, KEY_MODES), out.toString()).apply();
        return out;
    }

    static String modeOf(Context c, String lead) {
        return normalizeMode(modes(c).optString(lead, MODE_VIBRATE));
    }

    /** 勾选启用的提前量（分钟字符串）。默认开 1 天 + 3 小时 + 1 小时。 */
    static Set<String> leads(Context c) {
        return readSet(c, KEY_LEADS,
                new LinkedHashSet<String>(Arrays.asList(DEFAULT_SEL)));
    }

    /** 候选全集（分钟字符串），勾选列表从这里来。 */
    static Set<String> allLeads(Context c) {
        Set<String> d = new LinkedHashSet<String>(Arrays.asList(DEFAULT_ALL));
        d.addAll(leads(c));
        Set<String> out = readSet(c, KEY_ALL, d);
        return out.isEmpty() ? d : out; // 候选被删空时回默认，别给空弹窗
    }

    /** 分钟字符串 → 展示文案："1440"→"1 天"、"90"→"1 小时 30 分钟"。 */
    static String leadText(String m) {
        int mins;
        try {
            mins = Integer.parseInt(m);
        } catch (Exception e) {
            return m;
        }
        if (mins <= 0) return "0 分钟";
        int d = mins / 1440, h = (mins % 1440) / 60, mm = mins % 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append(" 天");
        if (h > 0) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(h).append(" 小时");
        }
        if (mm > 0) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(mm).append(" 分钟");
        }
        return sb.toString();
    }

    /**
     * 2.6.9 升级提示：首次打开首页弹一次，告诉用户提醒方式可单独改，旧设置已统一为仅震动。
     */
    static void showUpgradeNotice(final Activity a) {
        if (a == null || a.isFinishing()) return;
        SharedPreferences p = prefs(a);
        if (p.getBoolean(KEY_UPGRADE_NOTICE, false)) return;

        TextView body = Ui.tv(a,
                "雨课堂提醒功能已升级：每个提前档位都能单独选择静默、仅声音、仅震动、"
                        + "声音+震动或强提醒。\n\n"
                        + "带震动的档位现在会持续震，直到你点通知、进 App 或点「停止震动」；"
                        + "最多震 5 分钟兜底。\n\n"
                        + "新增勿扰模式（默认开启）：23:30–07:30 不提醒，这段时间到点的提醒会挪到 07:30。\n\n"
                        + "如果你之前在雨课堂设置过闹钟，请前往「雨课堂作业提醒」界面修改。"
                        + "之前设置的档位已默认改为「仅震动」。\n\n"
                        + "入口：雨课堂 → 我的课程 → 作业页左上角「设置截止提醒」。",
                13.2f, Ui.TEXT_SUB, false);
        body.setLineSpacing(0, 1.35f);
        android.app.Dialog dlg = Ui.fancyDialog(a, "雨课堂提醒功能已升级", body,
                new String[]{"我已知晓"}, new int[]{1},
                new View.OnClickListener[]{new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        prefs(a).edit().putBoolean(KEY_UPGRADE_NOTICE, true).apply();
                    }
                }});
        // 必须点「我已知晓」才关，避免用户没看到就误以为自己已经确认
        dlg.setCanceledOnTouchOutside(false);
        dlg.setCancelable(false);
    }

    /** 顶部栏闹钟按钮：设置提前量，确定后立刻重排闹钟。 */
    public static void showSetup(final Activity a) {
        final Set<String> cur = leads(a);
        final Set<String> all = allLeads(a);
        final java.util.Map<String, String> modeMap = new java.util.LinkedHashMap<String, String>();
        org.json.JSONObject savedModes = modes(a);
        for (String lead : all) {
            modeMap.put(lead, normalizeMode(savedModes.optString(lead, MODE_VIBRATE)));
        }
        // 候选按分钟数从小到大排，展示稳定
        List<Integer> opts = new ArrayList<Integer>();
        for (String s : all) {
            try {
                opts.add(Integer.parseInt(s));
            } catch (Exception ignore) {
            }
        }
        java.util.Collections.sort(opts);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView desc = Ui.tv(a, "在考试、作业、试卷截止前提醒你。勾选要用的提前量，每一档还能单独选择"
                + "静默 / 仅声音 / 仅震动 / 声音+震动 / 强提醒。带震动的档位会持续震，"
                + "直到你点通知、进 App 或点「停止震动」。打开作业页会自动排好闹钟，App 没开也会提醒"
                + "（最近一次排好的那些）。旧版设置过的档位已默认改为「仅震动」。",
                12.5f, Ui.TEXT_SUB, false);
        desc.setLineSpacing(0, 1.3f);
        box.addView(desc);

        // 常驻入口：自动检查当前权限，有未开的直接把项名列在按钮上
        KeepAliveState keepState = checkKeepAlive(a);
        TextView keepAlive = Ui.buttonSoft(a, keepState.shortLabel());
        keepAlive.setTextSize(13f);
        keepAlive.setTextColor(keepState.hasIssue() ? Ui.DANGER : Ui.BRAND);
        keepAlive.setGravity(android.view.Gravity.CENTER);
        LinearLayout.LayoutParams keepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 44));
        keepLp.topMargin = Ui.dp(a, 10);
        keepAlive.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showKeepAliveGuide(a);
            }
        });
        box.addView(keepAlive, keepLp);

        // 夜间勿扰：默认开，避免半夜被持续震动叫醒
        final android.widget.CheckBox night = new android.widget.CheckBox(a);
        night.setText("勿扰模式：23:30–07:30 不提醒");
        night.setTextSize(13.8f);
        night.setTextColor(Ui.TEXT_MAIN);
        night.setChecked(nightQuiet(a));
        night.setPadding(Ui.dp(a, 4), Ui.dp(a, 8), 0, 0);
        box.addView(night);

        TextView nightTip = Ui.tv(a,
                "这段时间到点的提醒会挪到 07:30；如果作业正好在夜里截止，也等 07:30 再提醒你。",
                11.8f, Ui.TEXT_HINT, false);
        nightTip.setPadding(Ui.dp(a, 34), 0, 0, 0);
        nightTip.setLineSpacing(0, 1.2f);
        box.addView(nightTip);

        // checkbox 列表：勾选 = 启用该提前量；点 × = 删除该候选
        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout listWrap = new LinearLayout(a);
        listWrap.setOrientation(LinearLayout.VERTICAL);
        listWrap.setBackground(Ui.stroke(0xFFF7FAFC, 12, 0xFFE2E8F0, 1, a));
        int lpad = Ui.dp(a, 4);
        listWrap.setPadding(lpad, lpad, lpad, lpad);
        LinearLayout.LayoutParams lwlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lwlp.topMargin = Ui.dp(a, 12);
        box.addView(listWrap, lwlp);
        listWrap.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final java.util.Map<Integer, android.widget.CheckBox> boxByMin =
                new java.util.LinkedHashMap<Integer, android.widget.CheckBox>();

        Runnable[] rebuild = new Runnable[1];

        // ---- 「添加」行：天 / 小时 / 分钟 三个数字框 + 添加按钮 ----
        LinearLayout addRow = new LinearLayout(a);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        addRow.setPadding(0, Ui.dp(a, 12), 0, 0);
        final android.widget.EditText[] ins = new android.widget.EditText[3];
        String[] hints = {"天", "小时", "分钟"};
        for (int i = 0; i < 3; i++) {
            android.widget.EditText et = Ui.numInput(a, "");
            et.setHint(hints[i]);
            et.setTextSize(13.5f);
            et.setGravity(android.view.Gravity.CENTER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.dp(a, 42), 1f);
            lp.rightMargin = Ui.dp(a, 6);
            addRow.addView(et, lp);
            ins[i] = et;
        }
        TextView add = Ui.buttonSoft(a, "添加");
        add.setTextSize(13);
        add.setMinHeight(Ui.dp(a, 42));
        add.setPadding(Ui.dp(a, 10), 0, Ui.dp(a, 10), 0);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                int d = parseNum(ins[0]), h = parseNum(ins[1]), m = parseNum(ins[2]);
                int mins = d * 1440 + h * 60 + m;
                if (mins <= 0) {
                    Ui.toast(a, "填一个大于 0 的时间");
                    return;
                }
                String key = String.valueOf(mins);
                if (all.contains(key)) {
                    // 已存在：只勾选，不重复加行（重复加会临时出现双行）
                    cur.add(key);
                    boxByMin.get(mins).setChecked(true);
                    // 已经加入并勾上了，输入框也清空，免得保存时又提示「还没添加」
                    for (android.widget.EditText et : ins) et.setText("");
                    Ui.toast(a, "已经在列表里了，已帮你勾上");
                    return;
                }
                all.add(key);
                cur.add(key);
                // 新加的档位先给最安静的「仅震动」，用户点下面的方式还能改
                modeMap.put(key, MODE_VIBRATE);
                // 新候选加入列表并勾选；输入框清空
                addRow0(a, list, rebuild, boxByMin, mins, all, cur, modeMap);
                boxByMin.get(mins).setChecked(true);
                for (android.widget.EditText et : ins) et.setText("");
                writeSet(a, KEY_ALL, all);
                Ui.toast(a, "已添加：截止前 " + leadText(key));
            }
        });
        addRow.addView(add);

        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                // 重画候选列表（保持勾选状态来自 cur）
                list.removeAllViews();
                boxByMin.clear();
                List<Integer> opts0 = new ArrayList<Integer>();
                for (String s : all) {
                    try {
                        opts0.add(Integer.parseInt(s));
                    } catch (Exception ignore) {
                    }
                }
                java.util.Collections.sort(opts0);
                for (int mins : opts0) {
                    addRow0(a, list, rebuild, boxByMin, mins, all, cur, modeMap);
                    boxByMin.get(mins).setChecked(cur.contains(String.valueOf(mins)));
                }
            }
        };
        rebuild[0].run();

        box.addView(addRow);

        // 和其它弹窗同一套：圆角白卡 + 标题 + 内容 + 底部按钮（fancyDialog）
        // 「保存」前先看三个输入框：有内容但没点「添加」就拦住，避免用户把保存当添加
        Ui.fancyDialog(a, "截止提醒", box,
                new String[]{"取消", "保存"}, new int[]{0, 1},
                new Ui.GuardedClick[]{null, new Ui.GuardedClick() {
                    @Override
                    public boolean onClick(View v) {
                        String ds = ins[0].getText().toString().trim();
                        String hs = ins[1].getText().toString().trim();
                        String ms = ins[2].getText().toString().trim();
                        if (ds.length() > 0 || hs.length() > 0 || ms.length() > 0) {
                            int mins = parseNum(ins[0]) * 1440
                                    + parseNum(ins[1]) * 60 + parseNum(ins[2]);
                            if (mins > 0) {
                                Ui.toast(a, "「截止前 " + leadText(String.valueOf(mins))
                                        + "」还没点「添加」，先添加再保存");
                            } else {
                                Ui.toast(a, "添加时间里还有没填完的数据，"
                                        + "先点「添加」或清空再保存");
                            }
                            return false; // 不关闭弹窗，也不保存
                        }
                        Set<String> sel = new LinkedHashSet<String>();
                        for (java.util.Map.Entry<Integer, android.widget.CheckBox> en
                                : boxByMin.entrySet()) {
                            if (en.getValue().isChecked()) sel.add(String.valueOf(en.getKey()));
                        }
                        org.json.JSONObject modeJson = new org.json.JSONObject();
                        for (String lead : all) {
                            String mode = modeMap.get(lead);
                            try {
                                modeJson.put(lead, normalizeMode(mode));
                            } catch (Exception ignore) {
                            }
                        }
                        prefs(a).edit()
                                .putStringSet(key(a, KEY_LEADS), sel)
                                .putStringSet(key(a, KEY_ALL), all)
                                .putString(key(a, KEY_MODES), modeJson.toString())
                                .putBoolean(key(a, KEY_NIGHT_QUIET), night.isChecked())
                                .apply();
                        Ui.toast(a, sel.isEmpty() ? "已关闭全部提醒"
                                : "提醒已保存" + (night.isChecked() ? "，夜间 23:30–07:30 静默" : ""));
                        // 用当前待办快照重排；还没同步过快照时保留原有闹钟，等进待办页再排。
                        YktTodo.reschedule(a);
                        // 第一次保存提醒时主动弹一次保活引导：不弹的话用户根本不知道要设
                        if (!sel.isEmpty()
                                && !prefs(a).getBoolean(key(a, KEY_KEEP_ALIVE_GUIDE), false)) {
                            prefs(a).edit().putBoolean(key(a, KEY_KEEP_ALIVE_GUIDE), true).apply();
                            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    showKeepAliveGuide(a);
                                }
                            }, 350L);
                        }
                        return true;
                    }
                }});
    }

    /**
     * 后台保活引导：realme / OPPO 等系统在清理后台或一键清理时，会把本 App 的
     * AlarmManager 闹钟一起撤销。这里把系统设置路径直接摆给用户，并提供跳转。
     * 普通 Android 也适用：自启动、后台活动、最近任务锁定都能降低被清掉的概率。
     */
    private static void showKeepAliveGuide(final Activity a) {
        if (a.isFinishing()) return;

        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);

        TextView intro = Ui.tv(a,
                "部分系统（realme / OPPO / 小米 / 华为等）清理后台时，会把本 App 的闹钟"
                        + "一起清掉。完成下面 3 步，杀后台后也能准时提醒。",
                12.5f, Ui.TEXT_SUB, false);
        intro.setLineSpacing(0, 1.3f);
        body.addView(intro);

        // 自动检查：只报告系统能读到的项；自启动 / 最近任务锁定没有查询接口，明确说清楚
        final KeepAliveState[] stateRef = new KeepAliveState[]{checkKeepAlive(a)};
        final TextView status = Ui.tv(a, stateRef[0].guideText(), 11.8f,
                stateRef[0].hasIssue() ? Ui.DANGER : Ui.TEXT_SUB, false);
        status.setLineSpacing(0, 1.25f);
        status.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        status.setBackground(Ui.stroke(stateRef[0].hasIssue() ? 0xFFFFF6F5 : 0xFFF2FBF4,
                12, stateRef[0].hasIssue() ? Ui.DANGER : Ui.OK, 1, a));
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusLp.topMargin = Ui.dp(a, 10);
        body.addView(status, statusLp);

        TextView recheck = Ui.tv(a, "重新检测", 11.8f, Ui.BRAND, true);
        recheck.setPadding(Ui.dp(a, 12), Ui.dp(a, 4), 0, 0);
        recheck.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                KeepAliveState s = checkKeepAlive(a);
                stateRef[0] = s;
                status.setText(s.guideText());
                status.setTextColor(s.hasIssue() ? Ui.DANGER : Ui.TEXT_SUB);
                status.setBackground(Ui.stroke(s.hasIssue() ? 0xFFFFF6F5 : 0xFFF2FBF4,
                        12, s.hasIssue() ? Ui.DANGER : Ui.OK, 1, a));
                Ui.toast(a, s.hasIssue()
                        ? "仍有 " + s.missingCount() + " 项没开："
                        + s.missingText()
                        : "自动检测项已就绪；自启动和最近任务锁定仍需手动确认");
            }
        });
        body.addView(recheck);

        addKeepAliveStep(a, body, "1", "打开自启动",
                "打开系统设置，在顶部搜索「自启动」，找到后把「哈威工具箱」打开。不同系统叫法略有差异。",
                "打开系统设置", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openSystemSettings(a);
                    }
                });

        addKeepAliveStep(a, body, "2", "允许后台活动",
                "设置 → 应用 → 哈威工具箱 → 耗电管理 → 允许后台活动（或「不受限制」）。",
                "去应用详情", new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openAppDetails(a);
                    }
                });

        addKeepAliveStep(a, body, "3", "锁定最近任务",
                "打开多任务，长按哈威工具箱卡片，点锁图标；卡片上出现小锁即可。",
                null, null);

        android.app.Dialog dlg = Ui.fancyDialog(a, "后台保活设置", body,
                new String[]{"稍后", "我已完成"}, new int[]{0, 1},
                new View.OnClickListener[]{null, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        prefs(a).edit().putBoolean(key(a, KEY_KEEP_ALIVE_GUIDE), true).apply();
                        Ui.toast(a, "已记录。建议按上面 3 步逐项确认");
                    }
                }});
        dlg.setCanceledOnTouchOutside(false);
    }

    private static void addKeepAliveStep(Activity a, LinearLayout body, String num,
                                        String title, String detail,
                                        String action, View.OnClickListener cb) {
        TextView t = Ui.tv(a, num + ". " + title, 13.8f, Ui.TEXT_MAIN, true);
        t.setPadding(0, Ui.dp(a, 12), 0, 0);
        body.addView(t);

        TextView d = Ui.tv(a, detail, 12f, Ui.TEXT_SUB, false);
        d.setPadding(Ui.dp(a, 20), Ui.dp(a, 2), 0, 0);
        d.setLineSpacing(0, 1.2f);
        body.addView(d);

        if (action != null && cb != null) {
            TextView go = Ui.tv(a, action, 12.5f, Ui.BRAND, true);
            go.setPadding(Ui.dp(a, 20), Ui.dp(a, 5), 0, Ui.dp(a, 2));
            go.setOnClickListener(cb);
            body.addView(go);
        }
    }

    /**
     * 打开系统设置主页。OPPO / realme 的自启动页被 OPLUS_COMPONENT_SAFE 权限保护，
     * 第三方 App 无法直接打开，只能让用户从设置搜索「自启动」。
     */
    private static void openSystemSettings(Activity a) {
        try {
            Intent i = new Intent(Settings.ACTION_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            Ui.toast(a, "没找到系统设置");
        }
    }

    private static void openAppDetails(Activity a) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + a.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            Ui.toast(a, "打不开应用详情，请到系统设置里手动找哈威工具箱");
        }
    }

    /** 自动检查只覆盖系统公开接口；自启动 / 最近任务锁定在 realme 上没有查询入口。 */
    private static KeepAliveState checkKeepAlive(Context c) {
        KeepAliveState s = new KeepAliveState();

        if (Build.VERSION.SDK_INT >= 24) {
            try {
                NotificationManager nm = (NotificationManager)
                        c.getSystemService(Context.NOTIFICATION_SERVICE);
                s.notif = nm != null && nm.areNotificationsEnabled();
            } catch (Exception ignore) {
            }
        }

        if (Build.VERSION.SDK_INT >= 31) {
            try {
                AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
                s.exact = am != null && am.canScheduleExactAlarms();
            } catch (Exception ignore) {
            }
        }

        if (Build.VERSION.SDK_INT >= 23) {
            try {
                PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
                s.battery = pm != null && pm.isIgnoringBatteryOptimizations(c.getPackageName());
                s.powerSave = pm != null && pm.isPowerSaveMode();
            } catch (Exception ignore) {
            }
        }

        if (Build.VERSION.SDK_INT >= 28) {
            try {
                ActivityManager am = (ActivityManager)
                        c.getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null && am.isBackgroundRestricted()) s.background = false;
            } catch (Exception ignore) {
            }
        }

        if (!s.notif) s.missing.add("通知权限");
        if (!s.exact) s.missing.add("精确闹钟");
        if (!s.battery) s.missing.add("电池优化");
        if (!s.background) s.missing.add("后台活动");
        return s;
    }

    /**
     * 进 App 时自动查一次：只提示能确定没开的项，不猜自启动和最近任务锁定。
     * 没有设置任何提醒时不打扰；同一进程 60 秒内不重复弹。
     */
    public static void checkKeepAliveOnResume(Activity a) {
        if (a == null || a.isFinishing() || leads(a).isEmpty()) return;
        KeepAliveState s = checkKeepAlive(a);
        if (!s.hasIssue()) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastKeepAliveToast < 60_000L) return;
        lastKeepAliveToast = now;
        Ui.toast(a, "后台保活检查：" + s.missingText()
                + " 没开；雨课堂作业页左上角「设置截止提醒」可处理");
    }

    private static long lastKeepAliveToast = 0L;

    private static final class KeepAliveState {
        boolean notif = true;
        boolean exact = true;
        boolean battery = true;
        boolean background = true;
        boolean powerSave = false;
        final List<String> missing = new ArrayList<String>();

        boolean hasIssue() {
            return !missing.isEmpty();
        }

        int missingCount() {
            return missing.size();
        }

        String missingText() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < missing.size(); i++) {
                if (i > 0) sb.append("、");
                sb.append(missing.get(i));
            }
            return sb.toString();
        }

        String shortLabel() {
            if (!hasIssue()) return "后台保活设置：让提醒在杀后台后也能触发";
            return "⚠ 后台保活：" + missingText() + " 没开，点这里";
        }

        String guideText() {
            StringBuilder sb = new StringBuilder();
            if (hasIssue()) {
                sb.append("⚠ 自动检测：还有 ").append(missing.size())
                        .append(" 项没开 —— ").append(missingText()).append("。\n");
            } else {
                sb.append("✓ 自动检测：通知、精确闹钟、电池优化、后台活动都正常。\n");
            }
            sb.append("自启动、最近任务锁定：系统不提供查询接口，需要你按下面步骤手动确认。");
            if (powerSave) sb.append("\n⚠ 省电模式已开启，可能会延迟提醒。");
            return sb.toString();
        }
    }

    private static int parseNum(android.widget.EditText et) {
        try {
            return Integer.parseInt(et.getText().toString().trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** 造一行候选：checkbox + 提醒方式 + 右侧「×」删除按钮，挂进列表。 */
    private static LinearLayout addRow0(final Activity a, LinearLayout list,
                                        final Runnable[] rebuild,
                                        final java.util.Map<Integer, android.widget.CheckBox> boxByMin,
                                        final int mins,
                                        final Set<String> all, final Set<String> cur,
                                        final java.util.Map<String, String> modeMap) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, Ui.dp(a, 5), 0, Ui.dp(a, 5));

        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        top.setMinimumHeight(Ui.dp(a, 36));

        android.widget.CheckBox cb = new android.widget.CheckBox(a);
        cb.setText("截止前 " + leadText(String.valueOf(mins)));
        cb.setTextSize(14.5f);
        cb.setTextColor(Ui.TEXT_MAIN);
        cb.setPadding(Ui.dp(a, 8), 0, 0, 0);
        top.addView(cb, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView del = Ui.tv(a, "×", 17, 0xFFB04A4A, false);
        del.setGravity(android.view.Gravity.CENTER);
        del.setPadding(Ui.dp(a, 12), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 8));
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                all.remove(String.valueOf(mins));
                cur.remove(String.valueOf(mins));
                modeMap.remove(String.valueOf(mins));
                prefs(a).edit()
                        .putStringSet(key(a, KEY_ALL), all)
                        .putStringSet(key(a, KEY_LEADS), cur)
                        .apply();
                Ui.toast(a, "已删除：截止前 " + leadText(String.valueOf(mins)));
                rebuild[0].run();
            }
        });
        top.addView(del);
        row.addView(top);

        final String lead = String.valueOf(mins);
        final TextView mode = Ui.tv(a,
                "提醒方式：" + modeLabel(modeMap.get(lead)) + " ▾",
                12.5f, Ui.BRAND, false);
        mode.setPadding(Ui.dp(a, 32), 0, 0, Ui.dp(a, 3));
        mode.setClickable(true);
        mode.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chooseMode(a, lead, modeMap, mode);
            }
        });

        LinearLayout modeRow = new LinearLayout(a);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        modeRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        modeRow.addView(mode, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView test = Ui.tv(a, "测试", 12f, Ui.BRAND, true);
        test.setGravity(android.view.Gravity.CENTER);
        test.setPadding(Ui.dp(a, 12), Ui.dp(a, 5), Ui.dp(a, 12), Ui.dp(a, 5));
        test.setBackground(Ui.stroke(0xFFF0F7FF, 8, 0xFFBEE3F8, 1, a));
        test.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                previewMode(a, modeMap.get(lead));
            }
        });
        modeRow.addView(test);
        row.addView(modeRow);

        boxByMin.put(mins, cb);
        list.addView(row);
        return row;
    }

    /** 单个提前档位的提醒方式选择。只改内存里的 plan，点「保存」才落盘。 */
    private static void chooseMode(final Activity a, final String lead,
                                   final java.util.Map<String, String> modeMap,
                                   final TextView label) {
        View.OnClickListener[] cbs = new View.OnClickListener[MODE_KEYS.length];
        for (int i = 0; i < MODE_KEYS.length; i++) {
            final String key = MODE_KEYS[i];
            cbs[i] = new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    modeMap.put(lead, key);
                    label.setText("提醒方式：" + modeLabel(key) + " ▾");
                }
            };
        }
        Ui.fancyDialog(a, "截止前 " + leadText(lead) + " 的提醒方式",
                Ui.tv(a, "带震动的档位会持续震，直到你点通知、进 App 或点「停止震动」。"
                        + "「强提醒」会高优先级弹出，建议只留给最后 1 小时那一档。",
                        13f, Ui.TEXT_SUB, false),
                new String[]{
                        "静默（不响、不震）",
                        "仅声音（短响）",
                        "仅震动（持续轻震）",
                        "声音 + 震动（响一声，持续轻震）",
                        "强提醒（高优先级 + 响一声 + 持续较强震动）"
                },
                new int[]{0, 0, 0, 0, 0}, cbs);
    }

    /**
     * 预览某个提醒方式：声音按通知音放一次，震动循环 2.5 秒后自动停。
     * 真到点时带震动的档位会一直震，直到用户点通知/进 App/点停止。
     */
    static void previewMode(Activity a, String mode) {
        mode = normalizeMode(mode);
        stopPreviewVibrate(a);
        boolean sound = MODE_SOUND.equals(mode) || MODE_SOUND_VIBRATE.equals(mode)
                || MODE_STRONG.equals(mode);
        boolean vibrate = MODE_VIBRATE.equals(mode) || MODE_SOUND_VIBRATE.equals(mode)
                || MODE_STRONG.equals(mode);
        if (sound) playPreviewSound(a);
        boolean hasVibrator = true;
        if (vibrate) {
            hasVibrator = previewVibrate(a, mode);
        }
        String label;
        if (MODE_QUIET.equals(mode)) {
            label = "静默：只显示通知，不响也不震";
        } else if (MODE_SOUND.equals(mode)) {
            label = "仅声音：短提示音，不震动";
        } else if (MODE_VIBRATE.equals(mode)) {
            label = "仅震动：持续轻震，直到你点通知/进 App/点停止";
        } else if (MODE_STRONG.equals(mode)) {
            label = "强提醒：响一声 + 持续较强震动，高优先级弹出";
        } else {
            label = "声音+震动：响一声 + 持续轻震";
        }
        if (vibrate && !hasVibrator) label += "（这台设备没有震动马达）";
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
        if (sound && am != null && am.getRingerMode() == AudioManager.RINGER_MODE_SILENT) {
            label += "（当前手机静音，提示音不会响）";
        }
        Ui.toast(a, label);
    }

    private static Handler previewHandler;

    private static void stopPreviewVibrate(Context c) {
        try {
            YktVibrate.stop(c);
        } catch (Exception ignore) {
        }
        if (previewHandler != null) {
            previewHandler.removeCallbacksAndMessages(null);
            previewHandler = null;
        }
    }

    /** 预览直接走真实持续震动的同一套 5 分钟有限波形，2.5 秒后停。 */
    private static boolean previewVibrate(Context c, String mode) {
        try {
            if (!YktVibrate.hasVibrator(c)) return false;
            YktVibrate.start(c, mode);
            previewHandler = new Handler(Looper.getMainLooper());
            previewHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    YktVibrate.stop(c);
                    previewHandler = null;
                }
            }, 2500L);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void playPreviewSound(Context c) {
        try {
            Uri uri = Settings.System.DEFAULT_NOTIFICATION_URI;
            final Ringtone r = RingtoneManager.getRingtone(c, uri);
            if (r == null) return;
            if (Build.VERSION.SDK_INT >= 21) {
                r.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            }
            r.play();
            // 系统默认通知音可能偏长，试听最多放 1.8 秒
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        r.stop();
                    } catch (Exception ignore) {
                    }
                }
            }, 1800L);
        } catch (Exception ignore) {
        }
    }

    /**
     * 全量重排：先取消旧的（包括已过期的注册记录），再给未截止项注册新闹钟。
     * 每次作业 tab 同步完成都调一遍，闹钟跟数据保持一致。
     *
     * <p>2.5.0：整批闹钟同时落盘（{@link #KEY_ALARMS}）。手机重启会把 AlarmManager
     * 里的闹钟全清掉，靠这份存档由 {@code YktBootReceiver} 在开机后原样挂回去。</p>
     */
    public static void schedule(Context c, List<Ykt.Todo> list) {
        Set<String> sel = leads(c);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        cancelAll(c);

        org.json.JSONArray keep = new org.json.JSONArray();
        java.util.Map<String, org.json.JSONObject> jobs =
                new java.util.LinkedHashMap<String, org.json.JSONObject>();
        long now = System.currentTimeMillis();
        boolean night = nightQuiet(c);
        for (int i = 0; i < list.size(); i++) {
            Ykt.Todo t = list.get(i);
            if (t.endMs <= 0 || t.endMs <= now) continue;
            for (String m : sel) {
                long mins;
                try {
                    mins = Long.parseLong(m);
                } catch (Exception e) {
                    continue;
                }
                if (mins <= 0) continue;
                long trigger = t.endMs - mins * 60000L;
                if (trigger <= now) continue;
                boolean deferred = false;
                if (night && inNightQuiet(trigger)) {
                    trigger = shiftOutOfNight(trigger);
                    deferred = true;
                    // 07:30 已经过了（比如 07:40 才同步）：马上补一条，不要等到明天
                    if (trigger <= now) trigger = now + 5000L;
                }
                // 同一份作业多个档位都被挪到 07:30：只留最靠后的那个档位，避免重复弹
                String jobKey = t.cid + "_" + t.id + "_" + t.kind + "_" + trigger;
                org.json.JSONObject old = jobs.get(jobKey);
                long oldMins = old == null ? Long.MAX_VALUE : old.optLong("_mins", Long.MAX_VALUE);
                if (old != null && mins >= oldMins) continue;

                int code = jobKey.hashCode();
                String mode = modeOf(c, m);
                org.json.JSONObject o = alarmJson(code, trigger, t.title, t.courseName,
                        t.kind, t.endMs, m, mode, deferred);
                try {
                    o.put("_mins", mins);
                } catch (Exception ignore) {
                }
                jobs.put(jobKey, o);
            }
        }
        for (org.json.JSONObject o : jobs.values()) {
            o.remove("_mins");
            keep.put(o);
            put(c, am, o.optInt("code"), o.optLong("trigger"), o.optString("title"),
                    o.optString("course"), o.optString("kind"), o.optLong("endMs"),
                    o.optString("lead"), o.optString("mode"), o.optBoolean("night", false));
        }
        saveAlarms(c, keep);
        prefs(c).edit().putStringSet(key(c, KEY_KEYS), new TreeSet<String>()).apply();
    }

    /** 取消所有已注册的闹钟：按落盘的 requestCode 重建 PendingIntent 匹配。 */
    static void cancelAll(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        // 2.5.0 起存档在 KEY_ALARMS；KEY_KEYS 只用于兼容 2.4.x 升级上来的旧存档
        org.json.JSONArray arr = readAlarms(c);
        for (int i = 0; i < arr.length(); i++) {
            org.json.JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            am.cancel(pi(c, o.optInt("code"), null, null, null, 0, null, null, false));
        }
        Set<String> reg = prefs(c).getStringSet(key(c, KEY_KEYS), null);
        if (reg == null) reg = prefs(c).getStringSet(KEY_KEYS, null);
        if (reg != null) {
            for (String key : reg) {
                am.cancel(pi(c, key.hashCode(), null, null, null, 0, null, null, false));
            }
        }
        saveAlarms(c, new org.json.JSONArray());
    }

    /**
     * 账号切走时调用：取消当前设备上所有账号的闹钟，但**不删存档**。
     * 切回原来的账号后，MainActivity.onResume 的 restore() 会按存档挂回去。
     */
    static void suspendAll(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        // 先把 2.6.7 及更早的全局存档迁移到当前账号作用域，避免旧账号的提醒被新账号继承
        readAlarms(c);
        java.util.Map<String, ?> all = prefs(c).getAll();
        for (java.util.Map.Entry<String, ?> en : all.entrySet()) {
            String k = en.getKey();
            if (k == null) continue;
            Object v = en.getValue();
            if (k.equals(KEY_ALARMS) || k.startsWith(KEY_ALARMS + "@")) {
                if (!(v instanceof String)) continue;
                org.json.JSONArray arr = parseAlarms((String) v);
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    am.cancel(pi(c, o.optInt("code"), null, null, null, 0, null, null, false));
                }
            } else if (k.equals(KEY_KEYS) || k.startsWith(KEY_KEYS + "@")) {
                if (!(v instanceof Set)) continue;
                for (Object o : (Set<?>) v) {
                    if (o instanceof String) {
                        am.cancel(pi(c, ((String) o).hashCode(), null, null, null, 0, null, null, false));
                    }
                }
            }
        }
    }

    /**
     * 恢复闹钟：开机、App 更新、进程重建后都调一遍。
     * 截止时间还没到的照原样挂回去；提醒点已过但还没截止的，立刻补一条（5 秒后）。
     */
    public static void restore(Context c) {
        // 雨课堂没登录时不要恢复旧账号的闹钟；主账号切走会同时退出雨课堂，
        // 存档留着，等重新登录雨课堂后再挂回来。
        if (!Ykt.logged(c)) return;
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        org.json.JSONArray arr = readAlarms(c);
        if (arr.length() == 0) return;
        long now = System.currentTimeMillis();
        org.json.JSONArray keep = new org.json.JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            org.json.JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            long endMs = o.optLong("endMs");
            long trigger = o.optLong("trigger");
            boolean deferred = o.optBoolean("night", false);
            if (endMs > 0 && endMs <= now && !deferred) continue; // 普通提醒已截止，没意义了
            if (trigger <= now) {
                if (deferred) {
                    // 夜间挪到 07:30 的提醒：如果现在已经过了这个点，只在同一天内补发；
                    // 不要因为深夜打开 App 又把昨天的提醒挂到明天早上
                    if (now - trigger > 24L * 3600L * 1000L) continue;
                }
                trigger = now + 5000L;
                // 深夜恢复的闹钟也不能破勿扰：顺延到下一个 07:30
                if (nightQuiet(c) && inNightQuiet(trigger)) {
                    trigger = shiftOutOfNight(trigger);
                    deferred = true;
                }
            }
            int code = o.optInt("code");
            String title = o.optString("title");
            String course = o.optString("course");
            String kind = o.optString("kind");
            String lead = o.optString("lead");
            String mode = o.optString("mode");
            if (mode == null || mode.length() == 0) mode = MODE_VIBRATE; // 旧存档升级：统一仅震动
            if (title == null || title.length() == 0) continue;
            put(c, am, code, trigger, title, course, kind, endMs, lead, mode, deferred);
            keep.put(alarmJson(code, trigger, title, course, kind, endMs, lead, mode, deferred));
        }
        saveAlarms(c, keep);
    }

    /**
     * Android 12+ 精确闹钟授权：没给就引导一次。
     * 不给也能用（回退非精确），所以拒绝后不再纠缠（asked_exact 记一次）。
     */
    public static void ensureExact(final Activity a) {
        if (Build.VERSION.SDK_INT < 31) return;
        try {
            AlarmManager am = (AlarmManager) a.getSystemService(Context.ALARM_SERVICE);
            if (am == null || am.canScheduleExactAlarms()) return;
            if (prefs(a).getBoolean("asked_exact", false)) return;
            prefs(a).edit().putBoolean("asked_exact", true).apply();
            Ui.fancyDialog(a, "让截止提醒更准",
                    Ui.tv(a, "系统现在只允许「非精确闹钟」，提醒可能晚十几分钟。"
                            + "去设置里把「闹钟和提醒」打开，就会卡着点响。", 13f, Ui.TEXT_SUB, false),
                    new String[]{"以后再说", "去设置"}, new int[]{0, 1},
                    new View.OnClickListener[]{null, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            try {
                                Intent it = new Intent(
                                        android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
                                it.setData(android.net.Uri.parse("package:" + a.getPackageName()));
                                a.startActivity(it);
                            } catch (Exception e) {
                                Ui.toast(a, "打不开设置，去系统设置里找「闹钟和提醒」");
                            }
                        }
                    }});
        } catch (Exception ignore) {
        }
    }

    // ---------------- 内部：注册与存档 ----------------

    private static org.json.JSONObject alarmJson(int code, long trigger, String title,
                                                 String course, String kind,
                                                 long endMs, String lead, String mode,
                                                 boolean night) {
        org.json.JSONObject o = new org.json.JSONObject();
        try {
            o.put("code", code);
            o.put("trigger", trigger);
            o.put("title", title == null ? "" : title);
            o.put("course", course == null ? "" : course);
            o.put("kind", kind == null ? "" : kind);
            o.put("endMs", endMs);
            o.put("lead", lead == null ? "" : lead);
            o.put("mode", normalizeMode(mode));
            o.put("night", night);
        } catch (Exception ignore) {
        }
        return o;
    }

    private static org.json.JSONArray readAlarms(Context c) {
        SharedPreferences p = prefs(c);
        String scoped = key(c, KEY_ALARMS);
        if (p.contains(scoped)) {
            return parseAlarms(p.getString(scoped, ""));
        }
        // 旧版把闹钟存在全局 key。只让当前已登录账号继承一次，登录页/未登录态不继承。
        if (Account.uid(c) > 0L && p.contains(KEY_ALARMS)) {
            String legacy = p.getString(KEY_ALARMS, "");
            p.edit().putString(scoped, legacy).remove(KEY_ALARMS).apply();
            return parseAlarms(legacy);
        }
        return new org.json.JSONArray();
    }

    private static org.json.JSONArray parseAlarms(String raw) {
        if (raw == null || raw.length() == 0) return new org.json.JSONArray();
        try {
            return new org.json.JSONArray(raw);
        } catch (Exception e) {
            return new org.json.JSONArray();
        }
    }

    /**
     * 闹钟已经响过：从存档里删掉，否则 MainActivity.onResume 的 restore() 会把
     * 「提醒点已过但未截止」的记录重新挂到 now+5s，用户每次切回 App 都重复弹同一条。
     */
    static void removeAlarm(Context c, int code) {
        org.json.JSONArray arr = readAlarms(c);
        if (arr.length() == 0) return;
        org.json.JSONArray keep = new org.json.JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            org.json.JSONObject o = arr.optJSONObject(i);
            if (o == null || o.optInt("code") != code) keep.put(o);
        }
        saveAlarms(c, keep);
    }

    private static void saveAlarms(Context c, org.json.JSONArray arr) {
        prefs(c).edit().putString(key(c, KEY_ALARMS), arr.toString()).apply();
    }

    /** 挂一个精确闹钟；没授权精确闹钟就退到非精确（能响就行）。 */
    private static void put(Context c, AlarmManager am, int code, long trigger,
                            String title, String course, String kind,
                            long endMs, String lead, String mode, boolean night) {
        PendingIntent pi = pi(c, code, title, course, kind, endMs, lead, mode, night);
        try {
            // 用系统「闹钟」语义挂：部分国产系统只对这种闹钟不给 1 小时批量窗口，
            // 普通 setExact 会被塞进 1 小时窗口，可能把 23:10 的提醒拖进 23:30 的勿扰段。
            // 它不会自己响，到点仍然只发我们的通知。
            if (Build.VERSION.SDK_INT >= 21) {
                PendingIntent show = PendingIntent.getActivity(c, 920905,
                        new Intent(c, MainActivity.class),
                        PendingIntent.FLAG_UPDATE_CURRENT
                                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(trigger, show), pi);
                return;
            }
            am.setExact(AlarmManager.RTC_WAKEUP, trigger, pi);
        } catch (SecurityException noExact) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi);
        }
    }

    /** 通知到达用的 PendingIntent：extras 带全部展示信息，receiver 里不回查。 */
    private static PendingIntent pi(Context c, int code, String title, String course,
                                    String kind, long endMs, String lead, String mode,
                                    boolean night) {
        Intent it = new Intent(c, YktReminderReceiver.class);
        if (title != null) {
            it.putExtra("code", code);
            it.putExtra("title", title);
            it.putExtra("course", course);
            it.putExtra("kind", kind);
            it.putExtra("endMs", endMs);
            it.putExtra("lead", lead);
            it.putExtra("mode", normalizeMode(mode));
            it.putExtra("night", night);
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, code, it, flags);
    }
}
