package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 主界面：内容区 + 底部两项（首页 / 我的）。
 *
 * <p>对齐设计稿：首页没有顶栏，直接从品牌行开始；压栈页才显示白色 TopAppBar。</p>
 */
public class MainActivity extends Activity {

    public static final int TAB_HOME = 0;
    public static final int TAB_MINE = 1;

    /** 通知栏「打开」视频时带进来的 content:// 地址（2.8.2 内置播放器）。 */
    public static final String EXTRA_VIDEO_URI = "video_uri";
    public static final String EXTRA_VIDEO_TITLE = "video_title";

    /** 开屏称号系统公告：只展示一次。 */
    private static final String KEY_TITLE_SYSTEM_NOTICE = "title_system_notice_293";

    private FrameLayout content;
    private LinearLayout topBarBox;
    private com.google.android.material.appbar.MaterialToolbar bar;
    private TextView backView;
    private android.graphics.drawable.Drawable backDrawable;
    private View bottomBox;
    /** 防止 switchTab -> nav.setSelectedItemId -> 回调 -> switchTab 无限递归 */
    private boolean switchingTab;
    private Ui.BottomPill nav;
    private final ArrayDeque<Page> stack = new ArrayDeque<>();
    private Page current;
    private int tab = TAB_HOME;
    private long lastBackAt = 0L;
    /** 播放器横屏全屏状态：配置变化/回到前台后要重新收起系统栏。 */
    private boolean playerFullscreen;
    /** 首页「日常行为分」小卡里的合计数字（增删后就地刷新）。 */
    private TextView behaviorNum;
    /** 首页卡片统计数字：按需生成，用户没把对应卡片放首页时为 null。 */
    private TextView teacherNum, teacherUnit, courseNum, courseUnit;
    /** 编辑页改过布局后，退回首页要按新配置重建。 */
    private boolean homeLayoutDirty;
    /** 首页右下角投票悬浮：只在这张卡有「未投的进行中想法」时出现。 */
    private View voteBubbleView;
    private TextView voteBadge;
    /** 前台每 15 秒刷新「我的」红点；退出前台就停。 */
    private static final long BADGE_POLL_MS = 15000L;
    private final android.os.Handler badgeHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable badgePoll = new Runnable() {
        @Override
        public void run() {
            if (Account.loggedIn(MainActivity.this)) refreshMineBadge();
            badgeHandler.postDelayed(this, BADGE_POLL_MS);
        }
    };
    /** 前台每 60 秒读一次静态公告；公告文件在 Cloudflare Pages，不经过 D1。 */
    private static final long ANNOUNCE_POLL_MS = 60000L;
    private final android.os.Handler announceHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable announcePoll = new Runnable() {
        @Override
        public void run() {
            Announcement.check(MainActivity.this);
            announceHandler.postDelayed(this, ANNOUNCE_POLL_MS);
        }
    };
    private final BadgeCenter.Listener badgeListener = new BadgeCenter.Listener() {
        @Override
        public void onBadge(int msgUnread, int adminPending) {
            if (nav != null) nav.setBadge(1, msgUnread + adminPending);
        }
    };

    public static class Page {
        public final View view;
        public final String title;
        public final boolean back;
        /** 是否显示顶部导航条。首页为 false。 */
        public final boolean chrome;
        /** 浮在页面上的独立小控件（首页投票入口）；随页面切换一起挂/摘。 */
        public View overlay;

        public Page(View v, String t, boolean b) {
            this(v, t, b, true);
        }

        public Page(View v, String t, boolean b, boolean chrome) {
            view = v;
            title = t;
            back = b;
            this.chrome = chrome;
        }

        /** 顶部栏右侧按钮：非 null 时显示文字按钮（雨课堂作业页「设置截止提醒」）。 */
        public Runnable right;
        /** 顶部栏右侧按钮文字。每页自带，默认兼容作业页。 */
        public String rightLabel = "设置截止提醒";
        /** 顶部栏右侧图标按钮：非 0 时显示图标（实验页「分享」）。优先于文字。 */
        public int rightIcon = 0;
        /** 顶部栏第二个右侧按钮：实验页「重置」；不显示时留 null。 */
        public Runnable right2;
        /** 第二个按钮文字，默认「重置」。 */
        public String right2Label = "重置";
        /** 第二个按钮图标；0 表示显示文字。 */
        public int right2Icon = 0;
        /** 页面重新显示（压栈返回 / 换 tab）时执行；实验页用来重新注册数据同步回调。 */
        public Runnable onShow;
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        Net.init(this);
        Net.setAuthExpired(new Net.AuthExpired() {
            @Override
            public void onExpired() {
                if (isFinishing()) return;
                Ui.toast(MainActivity.this, "登录已过期，请重新登录");
                if (stack.isEmpty()) refreshTab();
                else refreshMineBadge();
            }
        });

        // 崩溃自收集：越早装越好；启动时若有未上报的崩溃记录，弹窗问一次
        CrashHook.install(this);
        CrashHook.checkReport(this);

        // 悬浮底栏结构：内容占满全屏，胶囊叠在底部——内容从胶囊底下穿过，胶囊外正常显示
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(Ui.PAGE_BG);

        LinearLayout main = Ui.column(this);
        topBarBox = buildTopBar();
        main.addView(topBarBox, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content = new FrameLayout(this);
        content.setBackgroundColor(Ui.PAGE_BG);
        main.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(main, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        bottomBox = Ui.bottomBar(this, tab, new Ui.ChipCb() {
                    @Override
                    public void pick(int i) {
                        switchTab(i);
                    }
                });
        root.addView(bottomBox, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM));
    nav = (Ui.BottomPill) ((ViewGroup) bottomBox).getChildAt(0);
    BadgeCenter.addListener(badgeListener);

        setContentView(root);
        switchTab(TAB_HOME);
        openVideoIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        openVideoIntent(intent);
    }

    /** 通知栏「打开」视频：不跳系统播放器，直接压入 App 内置播放器。 */
    private void openVideoIntent(Intent intent) {
        if (intent == null) return;
        String raw = intent.getStringExtra(EXTRA_VIDEO_URI);
        if (raw == null || raw.length() == 0) return;
        try {
            Uri uri = Uri.parse(raw);
            String title = intent.getStringExtra(EXTRA_VIDEO_TITLE);
            push(new Page(VideoPlayerPage.build(this, uri, title), "播放视频", true));
        } catch (Throwable t) {
            Ui.toast(this, "视频打不开：" + t.getClass().getSimpleName());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 用户已经进到 App，持续震动的提醒可以停了
        YktVibrate.stop(this);
        YktAlertService.stop(this);
        Version.autoCheck(this);
        DataSync.onResume(this);
        Stats.ping(this);
        askNotificationPermission();
        // 2.5.0：进程杀过/手机重启过，把落盘的截止提醒重新挂上（闲着也是闲着，几毫秒）
        YktReminder.restore(this);
        // 自动检查后台权限；只在已经设过提醒且有项目没开时提示
        YktReminder.checkKeepAliveOnResume(this);
        refreshMineBadge();
        badgeHandler.removeCallbacks(badgePoll);
        badgeHandler.postDelayed(badgePoll, BADGE_POLL_MS);
        announceHandler.removeCallbacks(announcePoll);
        announceHandler.postDelayed(announcePoll, 1500);
        schedulePlayerFullscreen();
    }

    /**
     * 底部栏「我的」右上角红点 = 未读消息 + 管理员的待处理反馈/举报。
     * 两路异步求和；看完消息页回来（pop）和切 tab 时都会重算，看完即清。
     */
    public void refreshMineBadge() {
        final Ui.BottomPill pill = nav;
        if (pill == null) return;
        if (!Account.loggedIn(this)) {
            pill.setBadge(1, 0);
            BadgeCenter.reset();
            return;
        }
        // 有缓存先立刻显示，再只走一个轻量接口更新；不拉完整消息列表
        if (BadgeCenter.ready()) pill.setBadge(1, BadgeCenter.msgUnread() + BadgeCenter.adminPending());
        BadgeCenter.refresh(this);
    }

    /** 截止提醒要发通知：13+ 是运行时权限，问一次，拒绝就算了（用户后面还能开）。 */
    private boolean askedNotif;
    private void askNotificationPermission() {
        if (askedNotif || android.os.Build.VERSION.SDK_INT < 33) return;
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            askedNotif = true;
            return;
        }
        askedNotif = true;
        requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 9201);
    }

    @Override
    protected void onPause() {
        super.onPause();
        badgeHandler.removeCallbacks(badgePoll);
        announceHandler.removeCallbacks(announcePoll);
        DataSync.onPause(this);
        WebPage.flushCookies();   // 内嵌网页的登录 cookie：退后台时落盘
    }

    @Override
    protected void onDestroy() {
        badgeHandler.removeCallbacks(badgePoll);
        announceHandler.removeCallbacks(announcePoll);
        BadgeCenter.removeListener(badgeListener);
        DataSync.unwatch();
        YktWeb.release(this);
        YktExamWeb.release(this);
        super.onDestroy();
    }

    // ---------------- 顶栏 ----------------

    private LinearLayout buildTopBar() {
        // MaterialToolbar：56dp、17sp SemiBold、返回箭头矢量图标
        // 注意：必须赋给字段 bar——之前写成局部变量导致字段永远为 null，启动必 NPE
        bar = new com.google.android.material.appbar.MaterialToolbar(this);
        bar.setBackground(androidx.appcompat.content.res.AppCompatResources
                .getDrawable(this, R.drawable.stroke_card_top));
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));
        bar.setTitleTextAppearance(this, R.style.ToolbarTitle);
        bar.setTitleTextColor(Ui.TEXT_MAIN);
        bar.setContentInsetsAbsolute(Ui.dp(this, 8), Ui.dp(this, 12));

                // 返回：用工具栏的导航位，才会排在最左边（addView 会跑到标题后面）
        backDrawable = androidx.appcompat.content.res.AppCompatResources
                .getDrawable(this, R.drawable.ic_back);
        if (backDrawable != null) {
            backDrawable = backDrawable.mutate();
            androidx.core.graphics.drawable.DrawableCompat.setTint(backDrawable, Ui.BRAND);
        }
        bar.setNavigationOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pop();
            }
        });

        LinearLayout box = Ui.column(this);
        box.setBackgroundColor(Color.WHITE);
        box.setElevation(Ui.dp(this, 4));
        box.addView(bar);
        return box;
    }

    // ---------------- tab ----------------

    public void switchTab(int index) {
        if (switchingTab) return;
        switchingTab = true;
        try {
            stack.clear();
            current = null;
            DataSync.unwatch();
            tab = index;
            homeLayoutDirty = false;
            if (nav != null) nav.setSelected(index);
            apply(index == TAB_HOME ? homePage() : minePage());
            refreshMineBadge();   // 从消息页回来红点要清，切 tab 顺手重算
        } finally {
            switchingTab = false;
        }
    }

    /** 自定义头像：选图 → 存到 App 私有目录 → 刷新「我的」。 */
    public static final int REQ_AVATAR = 9101;

    /** 雨课堂主观题传图：通用选图分发（页面注册回调，onActivityResult 派发）。 */
    public static final int REQ_YKT_IMG = 9102;

    /** 内嵌网页里 <input type=file> 的文件选择（WebPage 注册回调，onActivityResult 派发）。 */
    public static final int REQ_WEB_FILE = 9103;

    public interface PickCb {
        void pick(android.net.Uri uri);
    }

    private static PickCb yktPickCb;

    public void pickImage(PickCb cb) {
        yktPickCb = cb;
        android.content.Intent i = new android.content.Intent(
                android.content.Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(android.content.Intent.createChooser(i, "选一张图片"), REQ_YKT_IMG);
        } catch (Exception e) {
            yktPickCb = null;
            Ui.toast(this, "打不开图片选择器");
        }
    }

    public void pickAvatar() {
        android.content.Intent i = new android.content.Intent(
                android.content.Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(android.content.Intent.createChooser(i, "选一张图片"), REQ_AVATAR);
        } catch (Exception e) {
            Account.reopenProfile = false;
            Ui.toast(this, "打不开图片选择器");
        }
    }

    @Override
    protected void onActivityResult(int req, int res, android.content.Intent data) {
        super.onActivityResult(req, res, data);
        // 内嵌网页的文件选择：谁打开的谁处理，不是网页请求就返回 false 继续往下走
        if (WebPage.handleActivityResult(req, res, data)) return;
        // 课中课堂扫码：相机/相册两条路都回到 YktQr 里解码（回调由页面注册）
        if (YktQr.handle(this, req, res, data)) return;
        if (req == REQ_YKT_IMG) {
            PickCb cb = yktPickCb;
            yktPickCb = null;
            if (cb != null && res == RESULT_OK && data != null && data.getData() != null) {
                cb.pick(data.getData());
            }
            return;
        }
        if (req != REQ_AVATAR) return;
        if (res != RESULT_OK || data == null || data.getData() == null) {
            // 从「编辑资料」去选图又取消了：清掉一次性标记，避免以后从「我的」换头像
            // 时被意外带回编辑资料页。
            Account.reopenProfile = false;
            return;
        }
        try {
            java.io.InputStream in = getContentResolver().openInputStream(data.getData());
            java.io.File f = Account.avatarFile(this);
            // 原图可能是几千万像素的照片，头像框只有几十 dp——按比例压到最长边 512 再存
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeStream(in, null, o);
            in.close();
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / sample > 512) sample *= 2;
            in = getContentResolver().openInputStream(data.getData());
            android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
            o2.inSampleSize = sample;
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeStream(in, null, o2);
            in.close();
            if (bm == null) throw new IllegalStateException("decode");
            java.io.FileOutputStream fo = new java.io.FileOutputStream(f);
            bm.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, fo);
            fo.close();
            refreshTab();
            // 2.5.9：本机存一份给「我的」秒显，同时压小图传服务端，别人的列表才看得到
            Account.uploadAvatar(this, null);
            // 从「编辑资料」页去选的图：回到那一页，别把用户甩回「我的」
            if (Account.reopenProfile) {
                Account.reopenProfile = false;
                push(new Page(Account.profile(this, this), "编辑资料", true));
            }
            Ui.toast(this, "头像已更新");
        } catch (Throwable t) {
            Account.reopenProfile = false;
            Ui.toast(this, "设置失败：" + t.getClass().getSimpleName());
        }
    }
    /** 登录 / 退出后重建当前 tab。 */
    public void refreshTab() {
        DataSync.unwatch();
        stack.clear();
        current = null;
        homeLayoutDirty = false;
        apply(tab == TAB_HOME ? homePage() : minePage());
        refreshMineBadge();
    }

    /**
     * 登录成功后的收尾：从详情等子页登录时只退掉登录页，保留原页面；
     * 只有从根 tab 登录（登录页弹出后栈为空）才需要重建当前 tab。
     */
    public void refreshAfterLogin() {
        if (stack.isEmpty()) refreshTab();
        else refreshMineBadge();
    }

    // ---------------- 页面栈 ----------------

    public void push(Page p) {
        // 离开当前页：先注销实验页 watcher，返回时由 Page.onShow 重新注册
        DataSync.unwatch();
        if (current != null) stack.push(current);
        apply(p);
    }

    /** 替换当前页（不进栈），用于老师/课程分段切换。 */
    public void replace(Page p) {
        DataSync.unwatch();
        apply(p);
    }

    public boolean pop() {
        if (stack.isEmpty()) return false;
        DataSync.unwatch();
        Page p = stack.pop();
        // 从「首页卡片」编辑页回来：旧首页还是编辑前的固定视图，按新配置重建。
        if (stack.isEmpty() && tab == TAB_HOME && homeLayoutDirty) {
            homeLayoutDirty = false;
            apply(homePage());
        } else {
            apply(p);
        }
        refreshMineBadge();   // 子页（消息等）退出回主 tab，红点重算
        return true;
    }

    private void apply(Page p) {
        content.removeAllViews();
        ViewGroup parent = (ViewGroup) p.view.getParent();
        if (parent != null) parent.removeView(p.view);
        content.addView(p.view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 页面自带的悬浮小控件叠在内容上；换页时随 removeAllViews 一起摘掉
        if (p.overlay != null) {
            ViewGroup op = (ViewGroup) p.overlay.getParent();
            if (op != null) op.removeView(p.overlay);
            ViewGroup.LayoutParams lp = p.overlay.getLayoutParams();
            if (!(lp instanceof FrameLayout.LayoutParams)) {
                lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM | Gravity.END);
            }
            content.addView(p.overlay, lp);
        }

        // 悬浮底栏盖在内容上：滚动页底部留出胶囊高度，最后一条能完整滚出来
        if (p.view instanceof android.widget.ScrollView) {
            android.widget.ScrollView sv = (android.widget.ScrollView) p.view;
            sv.setClipToPadding(false);
            sv.setPadding(sv.getPaddingLeft(), sv.getPaddingTop(),
                    sv.getPaddingRight(), Ui.dp(this, 92));
        }

        topBarBox.setVisibility(p.chrome ? View.VISIBLE : View.GONE);
        // 详情等压栈页不显示底栏（MyActivity 才显示），避免与内容抢空间
        if (bottomBox != null) bottomBox.setVisibility(p.back ? View.GONE : View.VISIBLE);
        bar.setTitle(p.title == null ? "" : p.title);
        bar.setNavigationIcon(p.back ? backDrawable : null);
        setupTopRight(p);
        current = p;
        if (p.onShow != null) p.onShow.run();
    }

    /**
     * 页面内部切换（如雨课堂课程/作业 tab）时挂/摘顶部栏右侧按钮。
     * 不走 apply()——那会重建整页视图，tab 切换会闪一下。
     */
    public void setTopRight(Runnable r) {
        if (current != null) {
            current.right = r;
            setupTopRight(current);
        }
    }

    /** 换文字 + 换动作（如课件页「批量导出」↔「退出选择」）。 */
    public void setTopRight(String label, Runnable r) {
        if (current != null) {
            current.rightLabel = label == null ? "" : label;
            current.right = r;
            setupTopRight(current);
        }
    }

    /**
     * 内置播放器横屏时进入真全屏：隐藏 App 顶栏、底栏和系统状态 / 导航栏，
     * 让视频占满屏幕；退出播放器或转回竖屏时恢复。
     */
    public void setPlayerFullscreen(boolean on) {
        boolean changed = playerFullscreen != on;
        playerFullscreen = on;
        if (topBarBox != null) topBarBox.setVisibility(on ? View.GONE : View.VISIBLE);
        if (bottomBox != null) {
            bottomBox.setVisibility(on ? View.GONE
                    : (current != null && !current.back ? View.VISIBLE : View.GONE));
        }
        if (changed) applyPlayerFullscreen();
    }

    /**
     * 真正把系统状态栏 / 导航栏收起来。
     *
     * <p>只靠 setSystemUiVisibility 在部分机型转屏后会慢一拍，状态栏会先以白条形式
     * 露出来，点一下才消失。这里同时用 WindowInsetsController、FLAG_FULLSCREEN
     * 和 decorFitsSystemWindows，转屏/回前台再补一次。</p>
     */
    private void applyPlayerFullscreen() {
        View decor = getWindow().getDecorView();
        if (playerFullscreen) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            // 万一系统栏在转屏瞬间抢了一帧，也让它和视频黑底融在一起，不出现白条
            getWindow().setStatusBarColor(Color.BLACK);
            getWindow().setNavigationBarColor(Color.BLACK);
            if (Build.VERSION.SDK_INT >= 30) {
                getWindow().setDecorFitsSystemWindows(false);
                WindowInsetsController c = decor.getWindowInsetsController();
                if (c != null) {
                    c.setSystemBarsBehavior(
                            WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    c.setSystemBarsAppearance(0,
                            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
            }
            decor.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            // 和主题保持一致：状态栏浅灰蓝，导航栏白
            getWindow().setStatusBarColor(0xFFEDF1F8);
            getWindow().setNavigationBarColor(Color.WHITE);
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = decor.getWindowInsetsController();
                if (c != null) {
                    c.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    c.setSystemBarsAppearance(
                            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                }
                getWindow().setDecorFitsSystemWindows(true);
            }
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE
                    | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                    | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }

    /** 转屏 / 从别的界面回来时，等窗口布局稳定后再收一次系统栏。 */
    private void schedulePlayerFullscreen() {
        if (!playerFullscreen) return;
        getWindow().getDecorView().postDelayed(new Runnable() {
            @Override
            public void run() {
                if (playerFullscreen) applyPlayerFullscreen();
            }
        }, 80);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        schedulePlayerFullscreen();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) schedulePlayerFullscreen();
    }

    /** 顶部栏右侧按钮：跟着当前页走（雨课堂作业页挂闹钟，实验页挂分享/重置）。 */
    private void setupTopRight(Page p) {
        bar.setOnMenuItemClickListener(null);
        bar.getMenu().clear();
        if (p.right == null && p.right2 == null) return;
        if (p.right != null) addTopAction(1, p.rightLabel, p.rightIcon);
        if (p.right2 != null) addTopAction(2, p.right2Label, p.right2Icon);
        bar.setOnMenuItemClickListener(new androidx.appcompat.widget.Toolbar.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(android.view.MenuItem item) {
                if (current == null) return false;
                if (item.getItemId() == 1 && current.right != null) {
                    current.right.run();
                    return true;
                }
                if (item.getItemId() == 2 && current.right2 != null) {
                    current.right2.run();
                    return true;
                }
                return false;
            }
        });
    }

    /** 顶栏 action：有图标时只显示图标，没有图标时显示文字。 */
    private void addTopAction(int id, String label, int iconRes) {
        android.view.MenuItem mi = bar.getMenu().add(0, id, id, label == null ? "" : label);
        if (iconRes != 0) {
            mi.setIcon(iconRes);
            android.graphics.drawable.Drawable ic = mi.getIcon();
            if (ic != null) {
                ic = ic.mutate();
                androidx.core.graphics.drawable.DrawableCompat.setTint(ic, Ui.BRAND);
                mi.setIcon(ic);
            }
        }
        mi.setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS);
    }

    public void home() {
        switchTab(TAB_HOME);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            // WebView 页（哈小工）：先走网页自己的后退历史
            if (WebPage.back()) return true;
            if (pop()) return true;
            if (tab != TAB_HOME) {
                switchTab(TAB_HOME);
                return true;
            }
            long now = System.currentTimeMillis();
            if (now - lastBackAt < 2000L) {
                finish();
            } else {
                lastBackAt = now;
                Ui.toast(this, "再按一次退出");
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    // ---------------- 首页 ----------------

    /**
     * 开屏一次性公告：称号系统上线。点「前往称号系统」或「我已知晓」后才落
     * 记住标记，之后启动不再出现。
     */
    private boolean showTitleSystemNoticeIfNeeded() {
        if (isFinishing()) return false;
        android.content.SharedPreferences sp = Account.sp(this);
        if (sp.getBoolean(KEY_TITLE_SYSTEM_NOTICE, false)) return false;

        final MainActivity self = this;
        TextView body = Ui.tv(this,
                "咱们的【称号系统】上线啦🎉\n\n"
                        + "之前赞赏过的同学（满20元），由于后台无法直接对应账号，"
                        + "请私信【反馈箱】或联系橘猫，凭赞赏截图认领你的专属【红色定制称号】，"
                        + "其余赞赏过的同学也能获得不等的兑换券！\n\n"
                        + "平时多写评价、提反馈也能解锁各种【绿色整活称号】~",
                13.2f, Ui.TEXT_SUB, false);
        body.setLineSpacing(0, 1.35f);
        android.app.Dialog dlg = Ui.fancyDialog(this, "感谢大家一路支持！", body,
                new String[]{"前往称号系统", "我已知晓"}, new int[]{1, 0},
                new View.OnClickListener[]{
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                Account.sp(self).edit()
                                        .putBoolean(KEY_TITLE_SYSTEM_NOTICE, true).apply();
                                if (Account.loggedIn(self)) {
                                    push(new Page(TitlePage.build(self, self), "我的称号", true));
                                } else {
                                    switchTab(TAB_MINE);
                                    Ui.toast(self, "登录后可在「我的 → 我的称号」查看");
                                }
                            }
                        },
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                Account.sp(self).edit()
                                        .putBoolean(KEY_TITLE_SYSTEM_NOTICE, true).apply();
                            }
                        }
                });
        dlg.setCanceledOnTouchOutside(false);
        dlg.setCancelable(false);
        return true;
    }

    private Page homePage() {
        LinearLayout inner = Ui.column(this);

        // 大标题：放大 + 渐变；右侧「编辑」进入首页卡片管理
        final TextView h = Ui.tv(this, "今天想做点什么？", 31f, Ui.BRAND, true);
        h.setLetterSpacing(-0.02f);
        h.setGravity(android.view.Gravity.CENTER);
        h.post(new Runnable() {
            @Override
            public void run() {
                if (h.getWidth() <= 0) return;
                android.graphics.LinearGradient g = new android.graphics.LinearGradient(
                        0, 0, h.getWidth(), h.getHeight() * 0.6f,
                        new int[]{0xFF1A4E86, 0xFF2B6CB0, 0xFF6B46C1}, null,
                        android.graphics.Shader.TileMode.CLAMP);
                h.getPaint().setShader(g);
                h.invalidate();
            }
        });
        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, Ui.dp(this, 14), 0, 0);
        head.addView(h, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView edit = Ui.tv(this, "编辑", 12.5f, Ui.BRAND, true);
        edit.setGravity(Gravity.CENTER);
        edit.setPadding(Ui.dp(this, 13), Ui.dp(this, 7),
                Ui.dp(this, 13), Ui.dp(this, 7));
        edit.setBackground(Ui.shape(0xFFEDF4FC, 14, this));
        edit.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openHomeEditor();
            }
        });
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        editLp.leftMargin = Ui.dp(this, 8);
        head.addView(edit, editLp);
        inner.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 全局搜索入口：假输入框样式，点进去是搜索页（实验/老师/课程一处直达）
        LinearLayout searchCard = Ui.row(this);
        searchCard.setBackground(Ui.stroke(Ui.CARD_BG, 20, Ui.BORDER, 1, this));
        searchCard.setPadding(Ui.dp(this, 16), Ui.dp(this, 11), Ui.dp(this, 16), Ui.dp(this, 11));
        searchCard.setClickable(true);
        searchCard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                push(new Page(SearchPage.build(MainActivity.this, MainActivity.this),
                        "搜索", true));
            }
        });
        View sIc = Ui.iconBox(this, R.drawable.ic_search, 36, Ui.BRAND_SOFT, 18);
        searchCard.addView(sIc);
        TextView sTv = Ui.tv(this, "搜实验 / 老师 / 课程", 13.5f, Ui.TEXT_HINT, false);
        sTv.setPadding(Ui.dp(this, 10), 0, 0, 0);
        searchCard.addView(sTv, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        searchLp.topMargin = Ui.dp(this, 14);
        inner.addView(searchCard, searchLp);



        // 首页卡片按本机配置渲染：大卡整行、小卡两列，最多 10 格
        renderHomeCards(inner);

        // 固定入口：没放上首页的功能仍能从「全部功能」里找到
        List<String> selected = HomeCards.load(this);

        // 新卡片第二层曝光：首页一次性提示。只提示「没放上首页、且是基线之后新加」的卡，
        // 只看不写用户布局，点「知道了」也只落一个目录基线。
        List<String> fresh = HomeCards.newIds(this, selected);
        int moreCount = HomeCards.ALL.length - selected.size();
        TextView moreLink = Ui.tv(this,
                !fresh.isEmpty() ? "更多功能 · " + fresh.size() + " 个新功能"
                        : (moreCount > 0 ? "更多功能 · 还有 " + moreCount + " 个" : "全部功能"),
                13f, Ui.BRAND, true);

        if (!fresh.isEmpty()) {
            inner.addView(newCardNotice(fresh.get(0), fresh.size(), moreLink, moreCount),
                    noticeLp(14));
        }

        // 推荐位：不占 10 格，关掉状态单独存；换一期只改 HomeCards.REC_*
        String rec = HomeCards.recommend(this, selected);
        if (rec != null) inner.addView(recStrip(rec), noticeLp(10));
        moreLink.setGravity(Gravity.CENTER);
        moreLink.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 4));
        moreLink.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                push(new Page(HomeMorePage.build(MainActivity.this, MainActivity.this),
                        "全部功能", true));
            }
        });
        inner.addView(moreLink);





        // 2.6.9 雨课堂提醒方式升级：首页一次性提示，避免用户不知道旧档位已改成仅震动
        final MainActivity self = this;
        content.post(new Runnable() {
            @Override
            public void run() {
                if (!showTitleSystemNoticeIfNeeded()) YktReminder.showUpgradeNotice(self);
            }
        });

        // 底部悬浮胶囊会盖住最后一张卡，滚动页统一由 apply() 留出底部余量
        final android.widget.ScrollView sv = Ui.scrollTight(this, inner);
        final FrameLayout bubble = voteBubble();
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 42));
        blp.gravity = Gravity.BOTTOM | Gravity.END;
        blp.rightMargin = Ui.dp(this, 14);   // 离右边缘远一点，别和系统返回手势抢
        blp.bottomMargin = Ui.dp(this, 86);  // 浮在底部胶囊上方
        bubble.setLayoutParams(blp);
        // 滚动时淡一点、停手再恢复：只在这颗按钮真显示时生效
        final Runnable voteSolid = new Runnable() {
            @Override
            public void run() {
                if (bubble.getVisibility() == View.VISIBLE)
                    bubble.animate().alpha(1f).setDuration(150).start();
            }
        };
        sv.getViewTreeObserver().addOnScrollChangedListener(
                new android.view.ViewTreeObserver.OnScrollChangedListener() {
                    @Override
                    public void onScrollChanged() {
                        if (bubble.getVisibility() != View.VISIBLE) return;
                        bubble.animate().alpha(0.55f).setDuration(120).start();
                        bubble.removeCallbacks(voteSolid);
                        bubble.postDelayed(voteSolid, 600);
                    }
                });
        // 关键：Page.view 必须还是 ScrollView 本身。外面再包一层 FrameLayout 会让
        // ScrollView 量到内容高度、滚不动，首页底部的「更多功能」就被压在底栏下面。
        // 投票胶囊改由 Page.overlay 叠在 content 上，不参与滚动布局。
        Page pg = new Page(sv, "", false, false);
        pg.overlay = bubble;
        pg.onShow = new Runnable() {
            @Override
            public void run() {
                refreshVoteBubble();
            }
        };
        return pg;
    }

    /** 右下角投票入口：白底小胶囊，图标 + 文案 + 数字放在同一行，不再用压角的红点。 */
    private FrameLayout voteBubble() {
        FrameLayout holder = new FrameLayout(this);
        holder.setVisibility(View.GONE);
        holder.setContentDescription("大家来投票");

        LinearLayout pill = Ui.row(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(Ui.stroke(Color.WHITE, 21, 0xFFE7E1F5, 1, this));
        pill.setElevation(Ui.dp(this, 6));
        pill.setClickable(true);
        pill.setPadding(Ui.dp(this, 11), 0, Ui.dp(this, 9), 0);

        android.widget.ImageView ic = new android.widget.ImageView(this);
        ic.setImageResource(R.drawable.ic_chat);
        ic.setColorFilter(0xFF6B46C1);
        pill.addView(ic, new LinearLayout.LayoutParams(
                Ui.dp(this, 17), Ui.dp(this, 17)));

        TextView label = Ui.tv(this, "投票", 12.5f, 0xFF4C3575, true);
        label.setPadding(Ui.dp(this, 6), 0, 0, 0);
        pill.addView(label);

        voteBadge = Ui.tv(this, "", 10f, Color.WHITE, true);
        voteBadge.setGravity(Gravity.CENTER);
        voteBadge.setBackground(Ui.shape(0xFF805AD5, 9, this));
        voteBadge.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        voteBadge.setMinWidth(Ui.dp(this, 18));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 18));
        clp.leftMargin = Ui.dp(this, 6);
        pill.addView(voteBadge, clp);

        pill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                push(new Page(IdeaVotePage.build(MainActivity.this, MainActivity.this),
                        "大家来投票", true));
            }
        });
        FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 42));
        hp.gravity = Gravity.BOTTOM | Gravity.END;
        holder.addView(pill, hp);
        voteBubbleView = holder;
        return holder;
    }

    /**
     * 拉一次「进行中 + 我没投」的想法数；>0 才显示悬浮。
     * 未登录或网络失败都静默隐藏/维持原样，不在首页弹错。
     */
    private void refreshVoteBubble() {
        final View holder = voteBubbleView;
        final TextView badge = voteBadge;
        if (holder == null || badge == null) return;
        if (!Account.loggedIn(this)) {
            holder.setVisibility(View.GONE);
            return;
        }
        Net.call("GET", "/api/ideas", null, Account.token(this), new Net.Cb() {
            @Override
            public void ok(Object json) {
                if (holder != voteBubbleView || !holder.isAttachedToWindow()) return;
                List<Object> ideas = Net.Json.arr(Net.Json.obj(json), "ideas");
                int n = 0;
                for (Object o : ideas) {
                    Map<String, Object> x = Net.Json.obj(o);
                    if ("open".equals(Net.Json.str(x, "status", "open"))
                            && Net.Json.str(x, "voted", "").length() == 0) n++;
                }
                if (n <= 0) {
                    holder.setVisibility(View.GONE);
                    return;
                }
                badge.setText(n > 9 ? "9+" : String.valueOf(n));
                holder.setVisibility(View.VISIBLE);
            }

            @Override
            public void fail(String msg) {
                // 首页不因为投票接口失败弹提示；保持上一次的显隐
            }
        });
    }

    /**
     * 按本机配置渲染首页卡片。大卡整行，小卡两张一行；
     * 顺序由编辑页决定，默认布局是 3 大 + 老师/许愿盒/哈小工/视频下载。
     */
    private void renderHomeCards(LinearLayout inner) {
        List<String> selected = HomeCards.load(this);

        teacherNum = null;
        teacherUnit = null;
        courseNum = null;
        courseUnit = null;
        behaviorNum = null;

        boolean first = true;
        int i = 0;
        while (i < selected.size()) {
            String id = selected.get(i);
            if (HomeCards.isBig(id)) {
                View card = buildHomeCard(id);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 116));
                lp.topMargin = Ui.dp(this, first ? 20 : 12);
                inner.addView(card, lp);
                first = false;
                i++;
                continue;
            }

            LinearLayout duo = Ui.row(this);
            LinearLayout.LayoutParams duoLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            duoLp.topMargin = Ui.dp(this, first ? 20 : 12);
            int count = 0;
            while (i < selected.size() && count < 2
                    && !HomeCards.isBig(selected.get(i))) {
                View card = buildHomeCard(selected.get(i));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, Ui.dp(this, 118), 1f);
                if (count == 0) lp.rightMargin = Ui.dp(this, 6);
                else lp.leftMargin = Ui.dp(this, 6);
                duo.addView(card, lp);
                count++;
                i++;
            }
            // 一张小卡落单时保持半宽左对齐，不强行拉宽
            if (count == 1) {
                View spacer = new View(this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
                lp.leftMargin = Ui.dp(this, 6);
                duo.addView(spacer, lp);
            }
            inner.addView(duo, duoLp);
            first = false;
        }

        if (selected.isEmpty()) {
            TextView empty = Ui.hint(this, "首页还没有卡片，点右上角「编辑」加一张");
            inner.addView(empty);
        }

        // 统计数字：用户没把对应卡片放首页时，不创建孤立 TextView
        if (teacherNum != null || courseNum != null) {
            loadStats(teacherNum, teacherUnit, courseNum, courseUnit);
        }
        refreshBehaviorTotal();
    }

    /** 轻量药丸按钮：首页提示条里的「去看看 / 去试试」用它，别用 48dp 高的 MaterialButton。 */
    private TextView pill(Activity a, String text, int color, int bg) {
        TextView t = Ui.tv(a, text, 12.5f, color, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(a, 13), Ui.dp(a, 6), Ui.dp(a, 13), Ui.dp(a, 6));
        t.setBackground(Ui.shape(bg, 11, a));
        return t;
    }

    private LinearLayout.LayoutParams noticeLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, topDp);
        return lp;
    }

    /** 首页「有新卡片」提示条：一次性，只读目录基线，不动 layout_v1。 */
    private View newCardNotice(final String id, final int count,
                               final TextView moreLink, final int moreCount) {
        LinearLayout box = Ui.row(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(Ui.stroke(0xFFF2F7FF, 14, 0xFFC9DBF5, 1, this));
        box.setPadding(Ui.dp(this, 14), Ui.dp(this, 11), Ui.dp(this, 8), Ui.dp(this, 11));

        LinearLayout col = Ui.column(this);
        String title = count > 1
                ? "✨ 新增卡片「" + HomeCards.title(id) + "」等 " + count + " 张"
                : "✨ 新增卡片「" + HomeCards.title(id) + "」";
        col.addView(Ui.tv(this, title, 13.5f, Ui.BRAND, true));
        TextView desc = Ui.tv(this, "点开就能用，不动你现在的布局",
                11.5f, Ui.TEXT_SUB, false);
        desc.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(desc);
        box.addView(col, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final View self = box;
        TextView go = pill(this, "去看看", Ui.BRAND, 0xFFEAF2FB);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HomeCards.markCatalogSeen(MainActivity.this);
                self.setVisibility(View.GONE);
                // 提示是一次性的：这条也同步回「还有 N 个」，别留着旧数字
                if (moreLink != null) {
                    moreLink.setText(moreCount > 0
                            ? "更多功能 · 还有 " + moreCount + " 个" : "全部功能");
                }
                push(new Page(HomeMorePage.build(MainActivity.this, MainActivity.this),
                        "全部功能", true));
            }
        });
        box.addView(go);
        TextView close = Ui.tv(this, "✕", 15f, Ui.TEXT_HINT, false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HomeCards.markCatalogSeen(MainActivity.this);
                self.setVisibility(View.GONE);
                if (moreLink != null) {
                    moreLink.setText(moreCount > 0
                            ? "更多功能 · 还有 " + moreCount + " 个" : "全部功能");
                }
            }
        });
        box.addView(close);
        return box;
    }

    /** 推荐位：一条可关闭的横条，不占首页格数，也不写进用户布局。 */
    private View recStrip(final String id) {
        LinearLayout box = Ui.row(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(Ui.stroke(0xFFFFF9EE, 14, 0xFFF3DFB8, 1, this));
        box.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10));

        TextView tag = Ui.tv(this, "推荐", 10.5f, 0xFFC05621, true);
        tag.setGravity(Gravity.CENTER);
        tag.setPadding(Ui.dp(this, 7), Ui.dp(this, 3), Ui.dp(this, 7), Ui.dp(this, 3));
        tag.setBackground(Ui.shape(0xFFFFEAD0, 9, this));
        box.addView(tag);

        LinearLayout col = Ui.column(this);
        TextView t = Ui.tv(this,
                HomeCards.REC_TITLE.length() > 0 ? HomeCards.REC_TITLE : HomeCards.title(id),
                13f, Ui.TEXT_MAIN, true);
        t.setPadding(Ui.dp(this, 9), 0, 0, 0);
        col.addView(t);
        TextView sub = Ui.tv(this,
                HomeCards.REC_SUB.length() > 0 ? HomeCards.REC_SUB : HomeCards.subtitle(id),
                11f, Ui.TEXT_HINT, false);
        sub.setPadding(Ui.dp(this, 9), Ui.dp(this, 2), 0, 0);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(sub);
        box.addView(col, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final View self = box;
        TextView go = pill(this, "去试试", 0xFFC05621, 0xFFFFEAD0);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                self.setVisibility(View.GONE);
                openHomeCard(id);
            }
        });
        box.addView(go);
        TextView close = Ui.tv(this, "✕", 15f, Ui.TEXT_HINT, false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                HomeCards.dismissRec(MainActivity.this);
                self.setVisibility(View.GONE);
            }
        });
        box.addView(close);
        return box;
    }

    /** 构造单张首页卡；点击统一走 openHomeCard，全部功能页也复用同一套入口。 */
    private View buildHomeCard(String id) {
        if (HomeCards.EXP.equals(id)) {
            return Ui.hero(this, R.drawable.ic_science, "大物实验平台", "15 个实验",
                    new String[]{"计算数据", "展示步骤", "自动作图"}, "进入 →",
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.EXP);
                        }
                    });
        }
        if (HomeCards.YKT.equals(id)) {
            return Ui.heroLogo(this, R.drawable.logo_ykt, "长江雨课堂",
                    Ykt.logged(this) ? "课程 · 课中听课 · 作业提醒" : "连接你的雨课堂账号",
                    new String[]{"导出课件", "作业提醒", "课中听课"}, "进入 →",
                    new int[]{0xFF3E9E93, 0xFF2C7A7B, 0xFF1D5B5C},
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.YKT);
                        }
                    });
        }
        if (HomeCards.SPACE.equals(id)) {
            return Ui.heroLogo(this, R.drawable.logo_space, "哈威文件空间",
                    "小蜗运营的免费开源资料站",
                    new String[]{"历年真题", "课程笔记", "校园文件"}, "进入 →",
                    new int[]{0xFFC77B1E, 0xFF9C5A0F, 0xFF6B3A05},
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.SPACE);
                        }
                    });
        }
        if (HomeCards.TEACHERS.equals(id)) {
            final TextView[] out = new TextView[2];
            LinearLayout card = Ui.miniCard(this, R.drawable.ic_star, "老师评价",
                    "—", "位老师", 0xFF6B46C1,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.TEACHERS);
                        }
                    }, out, "来评价一下你的老师吧");
            teacherNum = out[0];
            teacherUnit = out[1];
            return card;
        }
        if (HomeCards.COURSES.equals(id)) {
            final TextView[] out = new TextView[2];
            LinearLayout card = Ui.miniCard(this, R.drawable.ic_book, "课程评价",
                    "—", "门课", 0xFF2C7A7B,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.COURSES);
                        }
                    }, out, "来评价一下你的课程吧");
            courseNum = out[0];
            courseUnit = out[1];
            return card;
        }
        if (HomeCards.WISH.equals(id)) {
            return Ui.miniCard(this, R.drawable.ic_edit, "许愿盒", "", "", Ui.BRAND,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.WISH);
                        }
                    }, null, "说说你希望加入什么功能，万一实现了呢");
        }
        if (HomeCards.HAXIAOGONG.equals(id)) {
            return Ui.miniCard(this, R.drawable.haxiaogong, "哈小工", "", "",
                    0xFFC05621, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.HAXIAOGONG);
                        }
                    }, null, "管理课本与日程\n座位，研讨间一键直达\n桌面小组件", true);
        }
        if (HomeCards.BEHAVIOR.equals(id)) {
            final TextView[] out = new TextView[2];
            LinearLayout card = Ui.miniCard(this, R.drawable.ic_star, "日常行为分",
                    Behavior.fmt(Behavior.total(this)), "分", 0xFF38A169,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.BEHAVIOR);
                        }
                    }, out, "综测加分随手记");
            behaviorNum = out[0];
            return card;
        }
        if (HomeCards.IDEAS.equals(id)) {
            return Ui.miniCard(this, R.drawable.ic_chat, "大家来投票", "", "",
                    0xFF805AD5, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.IDEAS);
                        }
                    }, null, "投票决定下一个功能");
        }
        if (HomeCards.BOX.equals(id)) {
            return Ui.miniCard(this, R.drawable.ic_mail, "校长信箱", "", "",
                    0xFFB83232, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.BOX);
                        }
                    }, null, "该网页需要校园网打开");
        }
        if (HomeCards.VIDEO.equals(id)) {
            return Ui.miniCard(this, R.drawable.ic_download, "视频下载", "", "",
                    0xFF2B6CB0, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            openHomeCard(HomeCards.VIDEO);
                        }
                    }, null, "抖音 / 快手 / B站");
        }
        return new View(this);
    }

    /** 首页 / 全部功能页共用的入口。 */
    public void openHomeCard(String id) {
        if (HomeCards.EXP.equals(id)) {
            push(new Page(ExpList.build(MainActivity.this, MainActivity.this),
                    "实验", true));
            return;
        }
        if (HomeCards.YKT.equals(id)) {
            if (Ykt.logged(this)) {
                push(new Page(YktCourse.list(MainActivity.this, MainActivity.this),
                        "我的课程", true));
            } else {
                push(new Page(YktLogin.build(MainActivity.this, MainActivity.this),
                        "登录雨课堂", true));
            }
            return;
        }
        if (HomeCards.SPACE.equals(id)) {
            push(new Page(WebPage.build(MainActivity.this,
                    "https://hitwh.space", "哈威文件空间"), "哈威文件空间", true));
            return;
        }
        if (HomeCards.TEACHERS.equals(id)) {
            push(new Page(EvalPage.teachers(MainActivity.this, MainActivity.this),
                    "老师评价", true));
            return;
        }
        if (HomeCards.COURSES.equals(id)) {
            push(new Page(EvalPage.courses(MainActivity.this, MainActivity.this),
                    "课程评价", true));
            return;
        }
        if (HomeCards.WISH.equals(id)) {
            openWishBox();
            return;
        }
        if (HomeCards.HAXIAOGONG.equals(id)) {
            push(new Page(WebPage.build(MainActivity.this,
                    "https://haxiaogong.online", "哈小工"), "哈小工", true));
            return;
        }
        if (HomeCards.BEHAVIOR.equals(id)) {
            push(new Page(BehaviorPage.build(MainActivity.this, MainActivity.this),
                    "日常行为分", true));
            return;
        }
        if (HomeCards.IDEAS.equals(id)) {
            push(new Page(IdeaVotePage.build(MainActivity.this, MainActivity.this),
                    "大家来投票", true));
            return;
        }
        if (HomeCards.BOX.equals(id)) {
            push(new Page(WebPage.build(MainActivity.this,
                    "https://box.hitwh.edu.cn/", "校长信箱"), "校长信箱", true));
            return;
        }
        if (HomeCards.VIDEO.equals(id)) {
            push(new Page(VideoDownloadPage.build(MainActivity.this, MainActivity.this),
                    "视频下载", true));
        }
    }

    /** 许愿盒：登录后发一条反馈，首页和全部功能页共用；这一版支持最多 3 张配图。 */
    private void openWishBox() {
        if (!Account.loggedIn(this)) {
            Ui.toast(this, "先到「我的」登录");
            return;
        }

        final EditText body = Ui.input(this, "", android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        body.setHint("想加什么功能？最好说说用在哪个页面、现在哪里别扭");
        body.setMinLines(3);
        body.setSingleLine(false);
        body.setGravity(Gravity.TOP);

        final LinearLayout wrap = Ui.column(this);
        wrap.addView(body);

        final List<Uri> picked = new ArrayList<Uri>();
        final LinearLayout pickRow = Ui.row(this);
        pickRow.setPadding(0, Ui.dp(this, 9), 0, 0);
        wrap.addView(pickRow);
        final Runnable[] redraw = new Runnable[1];
        redraw[0] = new Runnable() {
            @Override
            public void run() {
                pickRow.removeAllViews();
                for (int i = 0; i < picked.size(); i++) {
                    final int idx = i;
                    View thumb = ImgSend.preview(MainActivity.this, picked.get(i), 66,
                            new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    picked.remove(idx);
                                    redraw[0].run();
                                }
                            });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            Ui.dp(MainActivity.this, 66), Ui.dp(MainActivity.this, 66));
                    lp.rightMargin = Ui.dp(MainActivity.this, 8);
                    pickRow.addView(thumb, lp);
                }
                if (picked.size() < ImgSend.MAX) {
                    TextView add = Ui.tv(MainActivity.this, "＋\n图片", 12, Ui.BRAND, true);
                    add.setGravity(Gravity.CENTER);
                    add.setBackground(Ui.stroke(0xFFEAF2FB, 10, 0xFFC9DBF5, 1, MainActivity.this));
                    add.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            pickImage(new PickCb() {
                                @Override
                                public void pick(Uri uri) {
                                    if (picked.size() >= ImgSend.MAX) {
                                        Ui.toast(MainActivity.this, "最多发 3 张图");
                                        return;
                                    }
                                    picked.add(uri);
                                    redraw[0].run();
                                }
                            });
                        }
                    });
                    pickRow.addView(add, new LinearLayout.LayoutParams(
                            Ui.dp(MainActivity.this, 66), Ui.dp(MainActivity.this, 66)));
                }
                TextView count = Ui.tv(MainActivity.this, picked.isEmpty() ? "可附截图，最多 3 张"
                                : "已选 " + picked.size() + "/3 张",
                        11, Ui.TEXT_HINT, false);
                count.setPadding(Ui.dp(MainActivity.this, 4), 0, 0, 0);
                pickRow.addView(count, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
        };
        redraw[0].run();

        final android.app.Dialog[] dlg = new android.app.Dialog[1];
        final boolean[] sending = new boolean[]{false};
        dlg[0] = Ui.fancyDialog(this, "许愿盒：想加什么功能？", wrap,
                new String[]{"取消", "发送"}, new int[]{0, 1},
                new Ui.GuardedClick[]{null, new Ui.GuardedClick() {
                    @Override
                    public boolean onClick(View v) {
                        final String t = body.getText().toString().trim();
                        if (t.length() == 0 && picked.isEmpty()) {
                            Ui.toast(MainActivity.this, "写点想法，或者发张图");
                            return false;
                        }
                        if (sending[0]) return false;
                        sending[0] = true;
                        final List<Uri> send = new ArrayList<Uri>(picked);
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                String imgs;
                                try {
                                    imgs = send.isEmpty() ? ""
                                            : ",\"images\":" + ImgSend.json(MainActivity.this, send);
                                } catch (final Throwable ex) {
                                    runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            sending[0] = false;
                                            Ui.toast(MainActivity.this, ex.getMessage() == null
                                                    ? "图片处理失败" : ex.getMessage());
                                        }
                                    });
                                    return;
                                }
                                final String fImgs = imgs;
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        Net.call("POST", "/api/feedback",
                                                "{\"body\":\"【许愿】" + Account.esc(t) + "\"" + fImgs + "}",
                                                Account.token(MainActivity.this), new Net.Cb() {
                                                    @Override
                                                    public void ok(Object j) {
                                                        sending[0] = false;
                                                        if (dlg[0] != null) dlg[0].dismiss();
                                                        Ui.toast(MainActivity.this, "已收到，谢谢你的想法！");
                                                    }

                                                    @Override
                                                    public void fail(String m) {
                                                        sending[0] = false;
                                                        Ui.toast(MainActivity.this, m);
                                                    }
                                                });
                                    }
                                });
                            }
                        }).start();
                        // 返回 false 让弹窗留在原地，传完再手动关；失败还能改文字重发
                        return false;
                    }
                }});
    }

    /** 打开首页卡片编辑页；点「完成」或系统返回都会回到按新配置重建的首页。 */
    public void openHomeEditor() {
        Page p = new Page(HomeEditPage.build(this, this), "首页卡片", true);
        p.rightLabel = "完成";
        p.right = new Runnable() {
            @Override
            public void run() {
                pop();
            }
        };
        // 从「全部功能」进来时替换当前页，不把旧列表留在栈里；完成编辑直接回首页。
        if (stack.isEmpty()) push(p);
        else replace(p);
    }

    /** 编辑页改动后置脏，退回首页时重建。 */
    public void markHomeLayoutDirty() {
        homeLayoutDirty = true;
    }

    /** 首页「日常行为分」小卡里的合计跟着数据走（在记录页增删后回来不会还是旧数）。 */
    public void refreshBehaviorTotal() {
        if (behaviorNum == null) return;
        double v = Behavior.total(this);
        behaviorNum.setText(Behavior.fmt(v));
    }

    /** 两行灰字「搜索…」胶囊。 */
    private View searchPill(String hint) {
        LinearLayout box = Ui.row(this);
        box.setBackground(Ui.stroke(Color.WHITE, 22, Ui.BORDER, 1, this));
        box.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        box.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)));
        box.setClickable(true);
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                push(new Page(ExpList.build(MainActivity.this, MainActivity.this), "实验", true));
            }
        });
        box.addView(Ui.icon(this, R.drawable.ic_search, 16, Ui.TEXT_HINT));
        TextView t = Ui.tv(this, hint, 13.5f, Ui.TEXT_HINT, false);
        t.setPadding(Ui.dp(this, 8), 0, 0, 0);
        box.addView(t);
        return box;
    }

    private LinearLayout.LayoutParams searchLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        lp.topMargin = Ui.dp(this, 14);
        return lp;
    }

    /**
     * 主页两卡计数（2.4.5 改）。
     *
     * <p>原来为了拿个数去拉 /api/teachers?sort=avg 全量列表，每条还带「我的评价数」
     * 相关子查询，78 位老师一趟下来主页要等好几秒，还经常卡一下——用完却只取 .length。
     * 现在两件事：1) 先用本地缓存秒显上次的数字；2) 打一次轻量 /api/counts（两条 COUNT），
     * 回来再静默替换。失败也不再重试三次（数字不是关键内容，别为它反复打网络）。</p>
     */
    private void loadStats(final TextView tNum, final TextView tUnit,
                           final TextView cNum, final TextView cUnit) {
        // 1) 缓存秒显：上次看到的数字直接用，不让卡片停在「—」
        Object cached = Account.cacheGet(this, "sitecounts");
        if (cached != null) {
            Map<String, Object> m = Net.Json.obj(cached);
            long t = (long) Net.Json.num(m, "teachers", -1);
            long c = (long) Net.Json.num(m, "courses", -1);
            if (t >= 0 && tNum != null && tUnit != null) {
                tNum.setText(String.valueOf(t));
                tUnit.setText(" 位老师");
            }
            if (c >= 0 && cNum != null && cUnit != null) {
                cNum.setText(String.valueOf(c));
                cUnit.setText(" 门课");
            }
        }

        // 2) 轻量计数，一次请求拿两个数；只刷新当前首页存在的卡片
        Net.call("GET", "/api/counts", null, null, new Net.Cb() {
            @Override
            public void ok(Object body) {
                final Map<String, Object> m = Net.Json.obj(body);
                if (m == null) return;
                Account.cachePut(MainActivity.this, "sitecounts", body);
                final long t = (long) Net.Json.num(m, "teachers", -1);
                final long c = (long) Net.Json.num(m, "courses", -1);
                TextView anchor = tNum != null ? tNum : cNum;
                if (anchor == null) return;
                anchor.post(new Runnable() {
                    @Override
                    public void run() {
                        if (t >= 0 && tNum != null && tUnit != null) {
                            tNum.setText(String.valueOf(t));
                            tUnit.setText(" 位老师");
                        }
                        if (c >= 0 && cNum != null && cUnit != null) {
                            cNum.setText(String.valueOf(c));
                            cUnit.setText(" 门课");
                        }
                    }
                });
            }

            @Override
            public void fail(String msg) {
                // 有缓存就继续显示旧数字，没缓存就留着「—」，不重试也不打扰
            }
        });
    }

    private Page minePage() {
        Page p = new Page(Account.mine(this, this), "我的", false, false);
        p.onShow = new Runnable() {
            @Override
            public void run() {
                Account.refreshMyTitleView();
                if (Account.loggedIn(MainActivity.this)) {
                    Account.loadMe(MainActivity.this, new Runnable() {
                        @Override
                        public void run() {
                            Account.refreshMyTitleView();
                        }
                    });
                }
            }
        };
        return p;
    }
}
