package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.media.audiofx.LoudnessEnhancer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * App 内置视频播放器（2.8.6）。
 *
 * <p>下载的视频直接在本页播放，不再跳系统播放器。底部控制条按常见视频软件
 * 收齐：上一个、播放/暂停、下一个、倍速、分享、横屏；默认 +4 dB 响度增强，
 * 不再单独暴露音量增强开关。</p>
 *
 * <p>横屏时 App 顶部栏、底部栏和系统状态栏一起隐藏，视频占满屏幕；
 * 控制条默认收起，点一下画面才弹出，底部控制条本身做成半透明。</p>
 *
 * <p>播放列表由下载管理传入，所以从一个视频点进去后可以直接切上一个 / 下一个。</p>
 */
public final class VideoPlayerPage {

    /** 固定响度增强：400 mB = +4 dB，沿用 2.8.3 的默认听感，不再做开关。 */
    private static final int BOOST_MB = 400;

    private static final float[] SPEEDS = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
    private static final String[] SPEED_LABELS = {"0.5×", "0.75×", "1.0×", "1.25×", "1.5×", "2.0×"};

    private VideoPlayerPage() {
    }

    /** 播放列表里的一条：content:// / file:// + 显示名。 */
    public static final class Item {
        public final Uri uri;
        public final String title;

        public Item(Uri uri, String title) {
            this.uri = uri;
            this.title = title;
        }
    }

    /** 从下载页 / 下载管理打开单条视频。 */
    public static void open(Activity a, MainActivity host, Uri uri, String title) {
        if (uri == null) return;
        List<Item> one = new ArrayList<Item>();
        one.add(new Item(uri, title));
        open(a, host, one, 0);
    }

    /** 从下载管理打开一个视频列表，start 是当前这条。 */
    public static void open(Activity a, MainActivity host, List<Item> items, int start) {
        if (a == null || host == null || items == null || items.isEmpty()) return;
        List<Item> copy = new ArrayList<Item>(items);
        int index = start;
        if (index < 0) index = 0;
        if (index >= copy.size()) index = copy.size() - 1;
        host.push(new MainActivity.Page(build(a, copy, index), "播放视频", true));
    }

    /** 兼容单条视频的旧调用。 */
    public static View build(Activity a, Uri uri, String title) {
        List<Item> one = new ArrayList<Item>();
        one.add(new Item(uri, title));
        return build(a, one, 0);
    }

    /** 当前 URI 在播放列表中的位置，找不到返回 -1。 */
    public static int indexOf(List<Item> items, Uri uri) {
        if (items == null || uri == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (uri.equals(items.get(i).uri)) return i;
        }
        return -1;
    }

    public static View build(final Activity a, final List<Item> items, final int start) {
        final FrameLayout root = new FrameLayout(a);
        root.setBackgroundColor(0xFF000000);
        root.setKeepScreenOn(true);

        final FrameLayout stage = new FrameLayout(a);
        stage.setBackgroundColor(0xFF000000);
        root.addView(stage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final SurfaceView surfaceView = new SurfaceView(a);
        surfaceView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER));
        stage.addView(surfaceView);

        final TextView status = Ui.tv(a, "正在加载视频…", 13f, 0xFFE5E7EB, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(Ui.dp(a, 20), Ui.dp(a, 12), Ui.dp(a, 20), Ui.dp(a, 12));
        stage.addView(status, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        // 控制条做成半透明浮层：横屏时不会压掉画面，视频还能透出来。
        final LinearLayout panel = Ui.column(a);
        panel.setBackgroundColor(0x800B0F14);
        panel.setPadding(Ui.dp(a, Tokens.D.PAGE), Ui.dp(a, 10),
                Ui.dp(a, Tokens.D.PAGE), Ui.dp(a, 12));
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        root.addView(panel, panelLp);

        LinearLayout titleRow = Ui.row(a);
        final TextView titleView = Ui.tv(a, "", 14f, 0xFFF8FAFC, true);
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titleRow.addView(titleView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView counter = Ui.tv(a, "1/1", 11.5f, 0xFF94A3B8, false);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.dp(a, 10);
        titleRow.addView(counter, clp);
        panel.addView(titleRow);

        final SeekBar seek = new SeekBar(a);
        seek.setMax(1);
        seek.setProgressTintList(ColorStateList.valueOf(Ui.BRAND));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(0x55FFFFFF));
        seek.setPadding(0, 0, 0, 0);
        panel.addView(seek, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 28)));

        LinearLayout timeRow = Ui.row(a);
        final TextView cur = Ui.tv(a, "00:00", 11.5f, 0xFFCBD5E1, false);
        final TextView total = Ui.tv(a, "00:00", 11.5f, 0xFFCBD5E1, false);
        timeRow.addView(cur, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        timeRow.addView(total);
        panel.addView(timeRow);

        LinearLayout mainControl = Ui.row(a);
        mainControl.setPadding(0, Ui.dp(a, 7), 0, 0);
        final MaterialButton prev = darkButton(a, "上一个");
        final MaterialButton play = Ui.button(a, "播放", Ui.BRAND);
        play.setTextSize(13.5f);
        play.setMinHeight(Ui.dp(a, 44));
        final MaterialButton next = darkButton(a, "下一个");
        mainControl.addView(prev, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1f));
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1.2f);
        playLp.leftMargin = Ui.dp(a, 8);
        playLp.rightMargin = Ui.dp(a, 8);
        mainControl.addView(play, playLp);
        mainControl.addView(next, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1f));
        panel.addView(mainControl);

        LinearLayout tools = Ui.row(a);
        tools.setPadding(0, Ui.dp(a, 7), 0, 0);
        final MaterialButton speed = darkButton(a, "倍速 1.0×");
        final MaterialButton share = darkButton(a, "分享");
        final MaterialButton landscape = darkButton(a,
                a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE
                        ? "竖屏" : "横屏");
        tools.addView(speed, new LinearLayout.LayoutParams(0, Ui.dp(a, 40), 1f));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, Ui.dp(a, 40), 1f);
        tlp.leftMargin = Ui.dp(a, 6);
        tools.addView(share, tlp);
        LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(0, Ui.dp(a, 40), 1f);
        tlp2.leftMargin = Ui.dp(a, 6);
        tools.addView(landscape, tlp2);
        panel.addView(tools);

        final TextView external = Ui.tv(a, "用其他应用打开", 11.5f, 0xFF93C5FD, false);
        external.setGravity(Gravity.END);
        external.setPadding(0, Ui.dp(a, 7), 0, 0);
        panel.addView(external);

        // 横屏用 B 站那种简略控制：底部一条渐变浮层，中间一个轻量胶囊按钮组。
        final LinearLayout compact = Ui.column(a);
        compact.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0xB3000000}));
        compact.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 4));
        compact.setVisibility(View.GONE);
        FrameLayout.LayoutParams compactLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        root.addView(compact, compactLp);

        final LinearLayout compactBar = Ui.row(a);
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xB31A1D24);
        barBg.setCornerRadius(Ui.dp(a, 26));
        barBg.setStroke(Ui.dp(a, 1), 0x2EFFFFFF);
        compactBar.setBackground(barBg);
        compactBar.setPadding(Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4), Ui.dp(a, 4));
        compactBar.setGravity(Gravity.CENTER);

        final ImageButton compactPlay = iconButton(a, android.R.drawable.ic_media_play, "播放");
        final ImageButton compactPrev = iconButton(a, android.R.drawable.ic_media_previous, "上一个");
        final ImageButton compactNext = iconButton(a, android.R.drawable.ic_media_next, "下一个");
        final ImageButton compactShare = iconButton(a, android.R.drawable.ic_menu_share, "分享");
        final TextView compactSpeed = pillButton(a, "1.0×");
        final TextView compactLandscape = pillButton(a, "竖屏");

        compactBar.addView(compactPlay, new LinearLayout.LayoutParams(Ui.dp(a, 44), Ui.dp(a, 44)));
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 40));
        cpLp.leftMargin = Ui.dp(a, 2);
        compactBar.addView(compactPrev, cpLp);
        compactBar.addView(compactNext, new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 40)));
        View compactDivider = new View(a);
        compactDivider.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(Ui.dp(a, 1), Ui.dp(a, 22));
        divLp.leftMargin = Ui.dp(a, 6);
        divLp.rightMargin = Ui.dp(a, 6);
        compactBar.addView(compactDivider, divLp);
        compactBar.addView(compactSpeed, new LinearLayout.LayoutParams(Ui.dp(a, 50), Ui.dp(a, 30)));
        LinearLayout.LayoutParams csLp = new LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40));
        csLp.leftMargin = Ui.dp(a, 2);
        compactBar.addView(compactShare, csLp);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(Ui.dp(a, 52), Ui.dp(a, 30));
        clLp.leftMargin = Ui.dp(a, 4);
        compactBar.addView(compactLandscape, clLp);

        LinearLayout.LayoutParams compactBarLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(a, 52));
        compactBarLp.gravity = Gravity.CENTER_HORIZONTAL;
        compact.addView(compactBar, compactBarLp);

        final SeekBar compactSeek = new SeekBar(a);
        compactSeek.setMax(1);
        compactSeek.setProgressTintList(ColorStateList.valueOf(Ui.BRAND));
        compactSeek.setProgressBackgroundTintList(ColorStateList.valueOf(0x4DFFFFFF));
        compactSeek.setPadding(0, 0, 0, 0);
        compactSeek.setSplitTrack(false);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(0xFFFFFFFF);
        thumb.setSize(Ui.dp(a, 10), Ui.dp(a, 10));
        compactSeek.setThumb(thumb);
        compactSeek.setThumbOffset(0);

        final TextView compactCur = Ui.tv(a, "00:00", 10.5f, 0xFFE5E7EB, false);
        final TextView compactTotal = Ui.tv(a, "00:00", 10.5f, 0xFFE5E7EB, false);
        compactCur.setGravity(Gravity.CENTER_VERTICAL);
        compactTotal.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        LinearLayout compactProgress = Ui.row(a);
        compactProgress.addView(compactCur, new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 24)));
        LinearLayout.LayoutParams compactSeekLp = new LinearLayout.LayoutParams(
                0, Ui.dp(a, 24), 1f);
        compactSeekLp.leftMargin = Ui.dp(a, 8);
        compactSeekLp.rightMargin = Ui.dp(a, 8);
        compactProgress.addView(compactSeek, compactSeekLp);
        compactProgress.addView(compactTotal, new LinearLayout.LayoutParams(
                Ui.dp(a, 38), Ui.dp(a, 24)));
        LinearLayout.LayoutParams compactProgressLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 24));
        compactProgressLp.topMargin = Ui.dp(a, 2);
        compact.addView(compactProgress, compactProgressLp);

        final Player player = new Player(a, items, start, surfaceView, status, seek, cur, total,
                titleView, counter, prev, next, play, speed, share, landscape, panel,
                compact, compactSeek, compactPlay, compactPrev, compactNext, compactCur,
                compactTotal, compactSpeed, compactShare, compactLandscape);

        surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                player.attachSurface(holder.getSurface());
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                player.attachSurface(holder.getSurface());
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                player.detachSurface();
            }
        });

        prev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.move(-1);
            }
        });
        next.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.move(1);
            }
        });
        play.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.toggle();
            }
        });
        speed.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.chooseSpeed();
            }
        });
        share.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.share();
            }
        });
        landscape.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.toggleLandscape();
            }
        });
        compactPlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.toggle();
            }
        });
        compactPrev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.move(-1);
            }
        });
        compactNext.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.move(1);
            }
        });
        compactSpeed.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.chooseSpeed();
            }
        });
        compactShare.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.share();
            }
        });
        compactLandscape.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.toggleLandscape();
            }
        });
        external.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.openExternal();
            }
        });

        View.OnClickListener tapVideo = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                player.toggleControls();
            }
        };
        stage.setOnClickListener(tapVideo);
        surfaceView.setOnClickListener(tapVideo);

        SeekBar.OnSeekBarChangeListener seekListener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                player.seekTo(progress);
                player.setTimeLabels(progress);
                if (bar != seek) seek.setProgress(progress);
                if (bar != compactSeek) compactSeek.setProgress(progress);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                player.dragging = true;
                player.showControls(false);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                player.dragging = false;
                player.showControls(true);
            }
        };
        seek.setOnSeekBarChangeListener(seekListener);
        compactSeek.setOnSeekBarChangeListener(seekListener);

        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                player.attach();
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                player.release();
            }
        });

        stage.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                player.applyOrientation(player.isLandscapeNow(), false);
                player.fitVideo();
            }
        });

        return root;
    }

    private static MaterialButton darkButton(Activity a, String text) {
        MaterialButton b = Ui.button(a, text, 0xFF2A323D);
        // 横屏控制条是浮在视频上的，按钮也做成半透明，别形成一整块实心黑
        b.setBackgroundTintList(ColorStateList.valueOf(0x992A323D));
        b.setTextSize(12.5f);
        b.setMinHeight(Ui.dp(a, 40));
        b.setCornerRadius(Ui.dp(a, 12));
        b.setPadding(Ui.dp(a, 2), 0, Ui.dp(a, 2), 0);
        return b;
    }

    /** 横屏简略控制用的无底色图标按钮，避免 Unicode 媒体符号被系统渲染成彩色 emoji。 */
    private static ImageButton iconButton(Activity a, int resId, String desc) {
        ImageButton b = new ImageButton(a);
        b.setImageResource(resId);
        b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setColorFilter(0xFFF8FAFC);
        b.setBackgroundColor(0x00000000);
        b.setPadding(Ui.dp(a, 9), Ui.dp(a, 9), Ui.dp(a, 9), Ui.dp(a, 9));
        b.setContentDescription(desc);
        return b;
    }

    /** 倍速 / 竖屏用的小胶囊，和图标按钮保持同一套轻量视觉。 */
    private static TextView pillButton(Activity a, String text) {
        TextView t = Ui.tv(a, text, 11.5f, 0xFFF8FAFC, false);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x26FFFFFF);
        bg.setCornerRadius(Ui.dp(a, 15));
        bg.setStroke(Ui.dp(a, 1), 0x26FFFFFF);
        t.setBackground(bg);
        t.setPadding(Ui.dp(a, 8), 0, Ui.dp(a, 8), 0);
        return t;
    }

    /** 播放状态、播放列表和 MediaPlayer 生命周期集中在这里，页面只负责布局。 */
    private static final class Player {
        final Activity a;
        final List<Item> items;
        final SurfaceView surfaceView;
        final TextView status;
        final SeekBar seek;
        final TextView cur;
        final TextView total;
        final TextView titleView;
        final TextView counter;
        final MaterialButton prev;
        final MaterialButton next;
        final MaterialButton play;
        final MaterialButton speedBtn;
        final MaterialButton shareBtn;
        final MaterialButton landscapeBtn;
        final View panel;
        final View compact;
        final SeekBar compactSeek;
        final ImageButton compactPlay;
        final ImageButton compactPrev;
        final ImageButton compactNext;
        final ImageButton compactShare;
        final TextView compactCur;
        final TextView compactTotal;
        final TextView compactSpeed;
        final TextView compactLandscape;
        final MainActivity host;

        final Handler handler = new Handler(Looper.getMainLooper());

        int index;
        int speedIndex = 2;
        MediaPlayer mp;
        Surface surface;
        LoudnessEnhancer enhancer;
        boolean prepared;
        boolean dragging;
        boolean released;
        boolean landscape;
        boolean forcedOrientation;
        boolean controlsVisible = true;
        int videoW;
        int videoH;

        final Runnable autoHide = new Runnable() {
            @Override
            public void run() {
                if (mp != null && mp.isPlaying() && !dragging) hideControlsNow();
            }
        };

        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (mp != null && prepared && !released) {
                    try {
                        if (!dragging && mp.isPlaying()) {
                            int pos = mp.getCurrentPosition();
                            seek.setProgress(pos);
                            compactSeek.setProgress(pos);
                            setTimeLabels(pos);
                        }
                    } catch (Throwable ignored) {
                    }
                    handler.postDelayed(this, 500);
                }
            }
        };

        Player(Activity a, List<Item> items, int start, SurfaceView surfaceView, TextView status,
               SeekBar seek, TextView cur, TextView total, TextView titleView, TextView counter,
               MaterialButton prev, MaterialButton next, MaterialButton play,
               MaterialButton speedBtn, MaterialButton shareBtn, MaterialButton landscapeBtn,
               View panel, View compact, SeekBar compactSeek, ImageButton compactPlay,
               ImageButton compactPrev, ImageButton compactNext, TextView compactCur,
               TextView compactTotal, TextView compactSpeed, ImageButton compactShare,
               TextView compactLandscape) {
            this.a = a;
            this.host = a instanceof MainActivity ? (MainActivity) a : null;
            this.items = new ArrayList<Item>(items);
            this.index = start;
            this.surfaceView = surfaceView;
            this.status = status;
            this.seek = seek;
            this.cur = cur;
            this.total = total;
            this.titleView = titleView;
            this.counter = counter;
            this.prev = prev;
            this.next = next;
            this.play = play;
            this.speedBtn = speedBtn;
            this.shareBtn = shareBtn;
            this.landscapeBtn = landscapeBtn;
            this.panel = panel;
            this.compact = compact;
            this.compactSeek = compactSeek;
            this.compactPlay = compactPlay;
            this.compactPrev = compactPrev;
            this.compactNext = compactNext;
            this.compactCur = compactCur;
            this.compactTotal = compactTotal;
            this.compactSpeed = compactSpeed;
            this.compactShare = compactShare;
            this.compactLandscape = compactLandscape;
            this.landscape = a.getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_LANDSCAPE;
            if (Build.VERSION.SDK_INT < 23) {
                speedBtn.setEnabled(false);
                speedBtn.setText("倍速不可用");
                speedBtn.setAlpha(0.5f);
                compactSpeed.setEnabled(false);
                compactSpeed.setText("倍速");
                compactSpeed.setAlpha(0.5f);
            }
        }

        Item current() {
            return items.get(index);
        }

        void attach() {
            released = false;
            applyOrientation(isLandscapeNow(), true);
            startCurrent();
        }

        boolean isLandscapeNow() {
            return a.getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_LANDSCAPE;
        }

        void applyOrientation(boolean now, boolean force) {
            if (released) return;
            boolean changed = force || now != landscape;
            landscape = now;
            // 每次布局都同步一次：播放页刚压栈时 apply() 可能先把顶栏显示出来
            if (host != null) host.setPlayerFullscreen(now);
            if (!changed) return;
            setLandscapeText(now ? "竖屏" : "横屏");
            if (now) {
                hideControlsNow();
            } else {
                showControls(true);
            }
        }

        void startCurrent() {
            releasePlayerOnly();
            prepared = false;
            videoW = 0;
            videoH = 0;
            status.setText("正在加载视频…");
            status.setVisibility(View.VISIBLE);
            seek.setMax(1);
            seek.setProgress(0);
            compactSeek.setMax(1);
            compactSeek.setProgress(0);
            cur.setText("00:00");
            total.setText("00:00");
            compactCur.setText("00:00");
            compactTotal.setText("00:00");
            setPlayText("播放");
            play.setEnabled(true);
            compactPlay.setEnabled(true);
            compactPlay.setAlpha(1f);
            updateHeader();
            if (landscape) hideControlsNow();
            try {
                mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build());
                mp.setVolume(1f, 1f);
                mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                    @Override
                    public void onPrepared(MediaPlayer mediaPlayer) {
                        if (mediaPlayer != mp || released) return;
                        prepared = true;
                        status.setVisibility(View.GONE);
                        int duration = Math.max(0, mediaPlayer.getDuration());
                        int max = Math.max(1, duration);
                        seek.setMax(max);
                        compactSeek.setMax(max);
                        total.setText(time(duration));
                        compactTotal.setText(total.getText());
                        compactCur.setText("00:00");
                        if (surface != null) mediaPlayer.setSurface(surface);
                        applyBoost();
                        applySpeed();
                        mediaPlayer.start();
                        setPlayText("暂停");
                        if (landscape) hideControlsNow();
                        else showControls(true);
                        tick.run();
                    }
                });
                mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                    @Override
                    public void onCompletion(MediaPlayer mediaPlayer) {
                        if (mediaPlayer != mp) return;
                        setPlayText("重播");
                        status.setText("播放结束");
                        status.setVisibility(View.VISIBLE);
                        showControls(false);
                        try {
                            mediaPlayer.seekTo(0);
                            seek.setProgress(0);
                            compactSeek.setProgress(0);
                            setTimeLabels(0);
                        } catch (Throwable ignored) {
                        }
                    }
                });
                mp.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                    @Override
                    public boolean onError(MediaPlayer mediaPlayer, int what, int extra) {
                        if (mediaPlayer != mp) return true;
                        status.setText("视频播放失败，可以点「分享」用其他应用打开");
                        status.setVisibility(View.VISIBLE);
                        play.setEnabled(false);
                        compactPlay.setEnabled(false);
                        compactPlay.setAlpha(0.4f);
                        showControls(false);
                        Ui.toast(a, "内置播放器打不开这个视频");
                        return true;
                    }
                });
                mp.setOnVideoSizeChangedListener(new MediaPlayer.OnVideoSizeChangedListener() {
                    @Override
                    public void onVideoSizeChanged(MediaPlayer mediaPlayer, int width, int height) {
                        if (mediaPlayer != mp) return;
                        videoW = width;
                        videoH = height;
                        fitVideo();
                    }
                });
                mp.setDataSource(a, current().uri);
                mp.prepareAsync();
            } catch (Throwable t) {
                status.setText("视频加载失败：" + t.getClass().getSimpleName());
                status.setVisibility(View.VISIBLE);
                Ui.toast(a, "视频加载失败");
            }
        }

        void updateHeader() {
            Item item = current();
            titleView.setText(item.title == null || item.title.length() == 0
                    ? "未命名视频" : item.title);
            counter.setText((index + 1) + "/" + items.size());
            boolean hasPrev = index > 0;
            boolean hasNext = index < items.size() - 1;
            prev.setEnabled(hasPrev);
            next.setEnabled(hasNext);
            prev.setAlpha(hasPrev ? 1f : 0.4f);
            next.setAlpha(hasNext ? 1f : 0.4f);
            compactPrev.setEnabled(hasPrev);
            compactNext.setEnabled(hasNext);
            compactPrev.setAlpha(hasPrev ? 1f : 0.4f);
            compactNext.setAlpha(hasNext ? 1f : 0.4f);
        }

        void setPlayText(String text) {
            play.setText(text);
            boolean playing = "暂停".equals(text);
            compactPlay.setImageResource(playing
                    ? android.R.drawable.ic_media_pause
                    : android.R.drawable.ic_media_play);
            compactPlay.setContentDescription(playing ? "暂停" : "播放");
        }

        void setSpeedText(String label) {
            speedBtn.setText("倍速 " + label);
            compactSpeed.setText(label);
        }

        void setLandscapeText(String label) {
            landscapeBtn.setText(label);
            compactLandscape.setText(label);
        }

        void setTimeLabels(int pos) {
            String now = time(pos);
            cur.setText(now);
            compactCur.setText(now);
        }

        void move(int delta) {
            int target = index + delta;
            if (target < 0 || target >= items.size()) return;
            index = target;
            startCurrent();
        }

        void attachSurface(Surface s) {
            surface = s;
            if (mp != null) {
                try {
                    mp.setSurface(s);
                } catch (Throwable ignored) {
                }
            }
        }

        void detachSurface() {
            surface = null;
            if (mp != null) {
                try {
                    mp.setSurface(null);
                } catch (Throwable ignored) {
                }
            }
        }

        void toggle() {
            if (mp == null || !prepared) return;
            try {
                if (mp.isPlaying()) {
                    mp.pause();
                    setPlayText("播放");
                    showControls(false);
                } else {
                    if (mp.getCurrentPosition() >= Math.max(1, mp.getDuration())) {
                        mp.seekTo(0);
                    }
                    mp.start();
                    setPlayText("暂停");
                    status.setVisibility(View.GONE);
                    showControls(true);
                    tick.run();
                }
            } catch (Throwable ignored) {
            }
        }

        void seekTo(int ms) {
            if (mp == null || !prepared) return;
            try {
                mp.seekTo(ms);
            } catch (Throwable ignored) {
            }
        }

        void showControls(boolean withAutoHide) {
            handler.removeCallbacks(autoHide);
            if (landscape) {
                panel.setVisibility(View.GONE);
                compact.setVisibility(View.VISIBLE);
            } else {
                compact.setVisibility(View.GONE);
                panel.setVisibility(View.VISIBLE);
            }
            controlsVisible = true;
            if (withAutoHide && mp != null && mp.isPlaying()) {
                handler.postDelayed(autoHide, 3000);
            }
        }

        void hideControlsNow() {
            handler.removeCallbacks(autoHide);
            panel.setVisibility(View.GONE);
            compact.setVisibility(View.GONE);
            controlsVisible = false;
        }

        void toggleControls() {
            if (controlsVisible) {
                hideControlsNow();
            } else {
                showControls(true);
            }
        }

        void chooseSpeed() {
            if (Build.VERSION.SDK_INT < 23) {
                Ui.toast(a, "当前系统不支持倍速播放");
                return;
            }
            String[] labels = new String[SPEED_LABELS.length + 1];
            int[] styles = new int[labels.length];
            View.OnClickListener[] cbs = new View.OnClickListener[labels.length];
            for (int i = 0; i < SPEED_LABELS.length; i++) {
                labels[i] = SPEED_LABELS[i];
                final int which = i;
                cbs[i] = new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        speedIndex = which;
                        setSpeedText(SPEED_LABELS[which]);
                        applySpeed();
                    }
                };
            }
            labels[labels.length - 1] = "取消";
            cbs[cbs.length - 1] = null;
            Ui.fancyDialog(a, "播放速度", Ui.tv(a, "选择当前视频的播放倍速", 12.5f,
                    Ui.TEXT_HINT, false), labels, styles, cbs);
        }

        void applySpeed() {
            if (mp == null || !prepared || Build.VERSION.SDK_INT < 23) return;
            try {
                PlaybackParams params = mp.getPlaybackParams();
                params.setSpeed(SPEEDS[speedIndex]);
                params.setPitch(1f);
                mp.setPlaybackParams(params);
            } catch (Throwable ignored) {
            }
        }

        void applyBoost() {
            if (mp == null || !prepared) return;
            if (enhancer == null) {
                try {
                    int session = mp.getAudioSessionId();
                    if (session != 0) {
                        enhancer = new LoudnessEnhancer(session);
                        enhancer.setTargetGain(BOOST_MB);
                    }
                } catch (Throwable t) {
                    enhancer = null;
                }
            }
            if (enhancer != null) {
                try {
                    enhancer.setEnabled(true);
                } catch (Throwable ignored) {
                }
            }
        }

        void fitVideo() {
            if (videoW <= 0 || videoH <= 0) return;
            ViewGroup parent = (ViewGroup) surfaceView.getParent();
            if (parent == null) return;
            final int cw = parent.getWidth();
            final int ch = parent.getHeight();
            if (cw <= 0 || ch <= 0) return;
            float scale = Math.min((float) cw / videoW, (float) ch / videoH);
            int w = Math.max(1, Math.round(videoW * scale));
            int h = Math.max(1, Math.round(videoH * scale));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.CENTER);
            surfaceView.setLayoutParams(lp);
        }

        void share() {
            try {
                Item item = current();
                String label = item.title == null || item.title.length() == 0 ? "视频" : item.title;
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("video/mp4");
                i.putExtra(Intent.EXTRA_STREAM, item.uri);
                i.setClipData(ClipData.newUri(a.getContentResolver(), label, item.uri));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                a.startActivity(Intent.createChooser(i, "分享视频"));
            } catch (Throwable t) {
                Ui.toast(a, "没有应用能接收这个视频");
            }
        }

        void openExternal() {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(current().uri, "video/mp4");
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                a.startActivity(Intent.createChooser(i, "用其他应用打开"));
            } catch (Throwable t) {
                Ui.toast(a, "没有找到能播放视频的应用");
            }
        }

        void toggleLandscape() {
            try {
                if (isLandscapeNow()) {
                    a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
                } else {
                    a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                }
                forcedOrientation = true;
            } catch (Throwable t) {
                Ui.toast(a, "当前设备不支持切换横竖屏");
            }
        }

        void releasePlayerOnly() {
            handler.removeCallbacks(tick);
            handler.removeCallbacks(autoHide);
            if (enhancer != null) {
                try {
                    enhancer.release();
                } catch (Throwable ignored) {
                }
                enhancer = null;
            }
            if (mp != null) {
                try {
                    mp.stop();
                } catch (Throwable ignored) {
                }
                try {
                    mp.release();
                } catch (Throwable ignored) {
                }
                mp = null;
            }
            prepared = false;
        }

        void release() {
            if (released) return;
            released = true;
            releasePlayerOnly();
            if (host != null) host.setPlayerFullscreen(false);
            if (forcedOrientation) {
                try {
                    a.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                } catch (Throwable ignored) {
                }
                forcedOrientation = false;
            }
        }

        static String time(int ms) {
            int all = Math.max(0, ms) / 1000;
            return String.format(Locale.CHINA, "%02d:%02d", all / 60, all % 60);
        }
    }
}
