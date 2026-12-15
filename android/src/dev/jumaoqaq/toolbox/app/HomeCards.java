package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 首页卡片的注册表和本机布局。
 *
 * <p>首页最多 10 格：大卡占 2 格，小卡占 1 格。布局只保存卡片 id 的顺序，
 * 每张卡的实际尺寸由 {@link #weight(String)} 决定，这样加减卡不会出现半个大卡。</p>
 */
final class HomeCards {

    static final int MAX_SLOTS = 10;

    static final String EXP = "exp";
    static final String YKT = "ykt";
    static final String SPACE = "space";
    static final String TEACHERS = "teachers";
    static final String COURSES = "courses";
    static final String WISH = "wish";
    static final String HAXIAOGONG = "haxiaogong";
    static final String BEHAVIOR = "behavior";
    static final String VIDEO = "video";
    static final String IDEAS = "ideas";
    static final String BOX = "box";

    /** 编辑页「更多功能」按这个顺序展示。 */
    static final String[] ALL = {
            EXP, YKT, SPACE, TEACHERS, COURSES, WISH, HAXIAOGONG, BEHAVIOR, VIDEO, IDEAS, BOX
    };

    /** 默认首页：3 张大卡 + 用户指定的 4 张小卡，刚好 10 格。 */
    static final String[] DEFAULT = {
            EXP, YKT, SPACE, TEACHERS, WISH, HAXIAOGONG, VIDEO
    };

    private static final String PREF = "home_cards";
    private static final String KEY_LAYOUT = "layout_v1";

    /**
     * 目录基线（2.8.12）：第一次打开首页时把当时的全部 id 记下来。
     * 之后只有「后来才加进 ALL 的 id」算新卡片——老用户升级不会被已有卡片刷屏，
     * 新用户装完也不会看到一堆 NEW。
     */
    private static final String KEY_BASE = "catalog_base";
    /**
     * 机制上线那一刻的目录快照（2.8.12 的 9 个 id）。故意写死，不跟着 ALL 走：
     * ALL 以后每加一张卡，这张卡就会自动成为「新卡」；基线要是动态的，新卡永远进不来。
     */
    private static final String[] BASE_V1 = {
            EXP, YKT, SPACE, TEACHERS, COURSES, WISH, HAXIAOGONG, BEHAVIOR, VIDEO
    };
    private static final String KEY_REC_OFF = "rec_off";

    /**
     * 推荐位（2.8.12）：不占 10 格，也不写进用户布局，关掉状态单独存。
     * 换一期推荐只改这四个常量；REC_ID 留空 = 不展示。
     * REC_KEY 每期必须不同，否则上一期的「关掉」会把这期一起吞掉。
     */
    static final String REC_ID = IDEAS;
    static final String REC_KEY = "ideas@2.8.13";
    static final String REC_TITLE = "大家来投票";
    static final String REC_SUB = "投票决定下一个功能";

    private HomeCards() {
    }

    static boolean isBig(String id) {
        return EXP.equals(id) || YKT.equals(id) || SPACE.equals(id);
    }

    static int weight(String id) {
        return isBig(id) ? 2 : 1;
    }

    static String title(String id) {
        if (EXP.equals(id)) return "大物实验平台";
        if (YKT.equals(id)) return "长江雨课堂";
        if (SPACE.equals(id)) return "哈威文件空间";
        if (TEACHERS.equals(id)) return "老师评价";
        if (COURSES.equals(id)) return "课程评价";
        if (WISH.equals(id)) return "许愿盒";
        if (HAXIAOGONG.equals(id)) return "哈小工";
        if (BEHAVIOR.equals(id)) return "日常行为分";
        if (VIDEO.equals(id)) return "视频下载";
        if (IDEAS.equals(id)) return "大家来投票";
        if (BOX.equals(id)) return "校长信箱";
        return id;
    }

    static String subtitle(String id) {
        if (EXP.equals(id)) return "15 个实验 · 计算 / 步骤 / 作图";
        if (YKT.equals(id)) return "课程 · 课中听课 · 作业提醒";
        if (SPACE.equals(id)) return "历年真题 · 课程笔记 · 校园文件";
        if (TEACHERS.equals(id)) return "看看大家怎么评价老师";
        if (COURSES.equals(id)) return "课时 · 成绩构成 · 适用专业";
        if (WISH.equals(id)) return "想加什么功能，写下来";
        if (HAXIAOGONG.equals(id)) return "校园事务的好帮手";
        if (BEHAVIOR.equals(id)) return "综测加分随手记";
        if (VIDEO.equals(id)) return "抖音 / 快手 / B站";
        if (IDEAS.equals(id)) return "投票决定下一个功能";
        if (BOX.equals(id)) return "该网页需要校园网打开";
        return "";
    }

    static int icon(String id) {
        if (EXP.equals(id)) return R.drawable.ic_science;
        if (YKT.equals(id)) return R.drawable.logo_ykt;
        if (SPACE.equals(id)) return R.drawable.logo_space;
        if (TEACHERS.equals(id)) return R.drawable.ic_star;
        if (COURSES.equals(id)) return R.drawable.ic_book;
        if (WISH.equals(id)) return R.drawable.ic_edit;
        if (HAXIAOGONG.equals(id)) return R.drawable.haxiaogong;
        if (BEHAVIOR.equals(id)) return R.drawable.ic_star;
        if (VIDEO.equals(id)) return R.drawable.ic_download;
        if (IDEAS.equals(id)) return R.drawable.ic_chat;
        if (BOX.equals(id)) return R.drawable.ic_mail;
        return 0;
    }

    static int accent(String id) {
        if (EXP.equals(id)) return 0xFF2F74BC;
        if (YKT.equals(id)) return 0xFF3E9E93;
        if (SPACE.equals(id)) return 0xFFC77B1E;
        if (TEACHERS.equals(id)) return 0xFF6B46C1;
        if (COURSES.equals(id)) return 0xFF2C7A7B;
        if (WISH.equals(id)) return Ui.BRAND;
        if (HAXIAOGONG.equals(id)) return 0xFFC05621;
        if (BEHAVIOR.equals(id)) return 0xFF38A169;
        if (VIDEO.equals(id)) return 0xFF2B6CB0;
        if (IDEAS.equals(id)) return 0xFF805AD5;
        if (BOX.equals(id)) return 0xFFB83232;
        return Ui.BRAND;
    }

    /** 彩色位图 / 自带底色的品牌 logo：不能按单色矢量图染色。 */
    static boolean rawIcon(String id) {
        return HAXIAOGONG.equals(id) || YKT.equals(id) || SPACE.equals(id);
    }

    static boolean isKnown(String id) {
        return id != null && Arrays.asList(ALL).contains(id);
    }

    static int used(List<String> ids) {
        int n = 0;
        if (ids == null) return n;
        for (String id : ids) n += weight(id);
        return n;
    }

    static List<String> defaults() {
        return new ArrayList<>(Arrays.asList(DEFAULT));
    }

    static List<String> load(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_LAYOUT, null);
        if (raw == null) return defaults();

        List<String> out = new ArrayList<>();
        for (String part : raw.split(",")) {
            String id = part == null ? "" : part.trim();
            if (isKnown(id) && !out.contains(id)) out.add(id);
        }
        // 空布局或历史脏数据（超过 10 格）直接回默认，避免首页半截。
        if (out.isEmpty() || used(out) > MAX_SLOTS) return defaults();
        return out;
    }

    static void save(Context c, List<String> ids) {
        StringBuilder sb = new StringBuilder();
        if (ids != null) {
            for (String id : ids) {
                if (!isKnown(id)) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(id);
            }
        }
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(KEY_LAYOUT, sb.toString()).apply();
    }

    static void reset(Context c) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .remove(KEY_LAYOUT).apply();
    }

    static List<String> more(List<String> selected) {
        List<String> out = new ArrayList<>();
        for (String id : ALL) {
            if (selected == null || !selected.contains(id)) out.add(id);
        }
        return out;
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static boolean has(String joined, String id) {
        return joined != null && joined.length() > 0
                && ("," + joined + ",").contains("," + id + ",");
    }

    /**
     * 第一次进首页时落基线。
     * 老用户（已经有布局）：基线 = 机制上线时的 BASE_V1，于是 2.8.13 之后新加的卡才会被标 NEW；
     * 新装用户（没有布局）：基线 = 当前目录，免得一进来就被一堆历史 NEW 糊脸。
     */
    static void ensureCatalog(Context c) {
        SharedPreferences p = sp(c);
        if (p.contains(KEY_BASE)) return;
        String seed = p.contains(KEY_LAYOUT)
                ? join(Arrays.asList(BASE_V1))
                : join(Arrays.asList(ALL));
        p.edit().putString(KEY_BASE, seed).apply();
    }

    /** 这张卡是不是「基线之后才加进目录」的新卡。 */
    static boolean isNew(Context c, String id) {
        if (!isKnown(id)) return false;
        ensureCatalog(c);
        return !has(sp(c).getString(KEY_BASE, ""), id);
    }

    /** 还没上首页的新卡（已上的不再提示）。 */
    static List<String> newIds(Context c, List<String> selected) {
        ensureCatalog(c);
        List<String> out = new ArrayList<>();
        for (String id : ALL) {
            if (selected != null && selected.contains(id)) continue;
            if (isNew(c, id)) out.add(id);
        }
        return out;
    }

    /** 用户点过「知道了」或打开过全部功能：把当前目录写成新基线，提示不再出现。 */
    static void markCatalogSeen(Context c) {
        // 这一期的推荐位如果就是那张新卡：首页提示条已经把它说过了，
        // 同一次就算「推荐也看过了」，别等用户点完提示再弹第二条一模一样的推荐。
        boolean recWasNew = REC_ID.length() > 0 && isNew(c, REC_ID);
        sp(c).edit().putString(KEY_BASE, join(Arrays.asList(ALL))).apply();
        if (recWasNew) dismissRec(c);
    }

    static boolean isRecDismissed(Context c) {
        return has(sp(c).getString(KEY_REC_OFF, ""), REC_KEY);
    }

    static void dismissRec(Context c) {
        String old = sp(c).getString(KEY_REC_OFF, "");
        if (has(old, REC_KEY)) return;
        String next = old == null || old.length() == 0 ? REC_KEY : old + "," + REC_KEY;
        sp(c).edit().putString(KEY_REC_OFF, next).apply();
    }

    /** 当前该展示的推荐卡片 id；已在首页、或这一期被关掉，就返回 null。 */
    static String recommend(Context c, List<String> selected) {
        if (REC_ID == null || REC_ID.length() == 0) return null;
        if (selected != null && selected.contains(REC_ID)) return null;
        // 正在被首页「新卡片」提示条介绍的那张，不在推荐位重复一遍
        if (isNew(c, REC_ID)) return null;
        if (isRecDismissed(c)) return null;
        return REC_ID;
    }

    static String join(List<String> ids) {
        return ids == null ? "" : TextUtils.join(",", ids);
    }
}
