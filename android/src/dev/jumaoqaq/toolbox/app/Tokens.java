package dev.jumaoqaq.toolbox.app;

import android.content.Context;
import android.util.TypedValue;
import android.view.View;

/**
 * 设计令牌（UI改造指南 第三节）。
 *
 * <p>颜色 C / 间距 D / 字号 T / 圆角 R，与 res/values/colors.xml 同源。
 * 全 App 只准引用这里的值；同一屏幕字号最多 3 种，圆角只有 4 种。</p>
 */
public final class Tokens {

    private Tokens() {
    }

    /** 颜色。 */
    public static final class C {
        public static final int BRAND = 0xFF2B6CB0;
        public static final int BRAND_DARK = 0xFF1A4E86;
        public static final int BRAND_SOFT = 0xFFEAF2FB;
        public static final int BG = 0xFFEDF1F8;
        public static final int CARD = 0xFFFFFFFF;
        public static final int INK = 0xFF16202F;
        public static final int INK2 = 0xFF4A5568;
        public static final int MUTED = 0xFF8A94A6;
        public static final int LINE = 0xFFE7ECF3;
        public static final int STAR = 0xFFF6AD1F;
        public static final int STAR_OFF = 0xFFDDE3EC;
        public static final int DANGER = 0xFFC53030;
        public static final int OK = 0xFF2F855A;
    }

    /** 间距（dp），只准用这几个值。 */
    public static final class D {
        public static final int PAGE = 20;   // 页面左右边距
        public static final int CARD = 16;   // 卡片内边距
        public static final int GAP = 12;    // 卡片之间
        public static final int ITEM = 64;   // 列表项高度
        public static final int TOUCH = 44;  // 最小可点区域
    }

    /** 字号（sp）。 */
    public static final class T {
        public static final float TITLE = 27f;    // 一级页面标题 Bold
        public static final float HEAD = 22f;     // 详情标题 Medium
        public static final float DIGIT = 42f;    // 详情大分数 Bold
        public static final float BODY = 14f;     // 正文
        public static final float BODY2 = 13f;    // 次要正文
        public static final float CAPTION = 11.5f;// 辅助说明
    }

    /** 圆角（dp），全 App 只有这 4 种。 */
    public static final class R {
        public static final int HERO = 20; // 主卡 / 头图
        public static final int CARD = 18; // 普通卡
        public static final int SM = 16;   // 按钮、小卡
        public static final int PILL = 22; // 搜索框、胶囊
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** 给任意可点视图加 ripple（覆盖在现有背景之上）。 */
    public static void ripple(View v) {
        if (!v.isClickable()) v.setClickable(true);
        android.content.res.ColorStateList tint =
                android.content.res.ColorStateList.valueOf(0x141A4E86);
        android.graphics.drawable.Drawable bg = v.getBackground();
        android.graphics.drawable.RippleDrawable rd = new android.graphics.drawable.RippleDrawable(
                tint, bg != null ? bg : new android.graphics.drawable.ColorDrawable(0),
                bg != null ? bg : null);
        v.setBackground(rd);
    }
}
