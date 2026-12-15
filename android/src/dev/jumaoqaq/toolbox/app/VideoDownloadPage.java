package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;

/**
 * 「视频链接下载」页面：粘贴一条分享链接，解析后直接下载到相册。
 *
 * <p>界面只保留输入、一个主按钮、进度和结果，不做清晰度选择。B站源没有 1080P
 * 时自动降级；抖音、快手按平台最高可用 MP4 下载。</p>
 */
public final class VideoDownloadPage {

    private VideoDownloadPage() {
    }

    public static View build(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        inner.addView(Ui.title(a, "视频链接下载"));

        TextView intro = Ui.hint(a,
                "粘贴抖音、快手或B站分享链接，自动解析并保存到相册；"
                        + "下载完成后也会出现在「下载管理」。点「打开视频」直接在 App 内播放。"
                        + "B站优先 1080P，源没有会自动降级。");
        intro.setPadding(0, 0, 0, Ui.dp(a, 10));
        inner.addView(intro);

        LinearLayout card = Ui.card(a);
        LinearLayout inputHead = Ui.row(a);
        TextView inputTitle = Ui.sectionTitle(a, "粘贴链接");
        inputHead.addView(inputTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView clear = Ui.link(a, "清空");
        clear.setPadding(Ui.dp(a, 12), Ui.dp(a, 2), 0, Ui.dp(a, 8));
        inputHead.addView(clear);
        card.addView(inputHead);
        final EditText input = Ui.input(a, "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(3);
        input.setMaxLines(6);
        input.setSingleLine(false);
        input.setHorizontallyScrolling(false);
        input.setEllipsize(null);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setHint("例如：复制抖音分享文案，整段粘贴进来也可以");
        input.setTextSize(13.5f);
        card.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                input.setText("");
                input.requestFocus();
                InputMethodManager im = (InputMethodManager) a.getSystemService(
                        Activity.INPUT_METHOD_SERVICE);
                if (im != null) im.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            }
        });

        final MaterialButton go = Ui.button(a, "开始下载", Ui.BRAND);
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 50));
        goLp.topMargin = Ui.dp(a, 12);
        card.addView(go, goLp);

        final ProgressBar progress = new ProgressBar(a, null,
                android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgressTintList(ColorStateList.valueOf(Ui.BRAND));
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 6));
        pLp.topMargin = Ui.dp(a, 14);
        card.addView(progress, pLp);

        final TextView status = Ui.tv(a, "等待粘贴链接", 13.5f, Ui.TEXT_SUB, false);
        status.setPadding(0, Ui.dp(a, 9), 0, 0);
        card.addView(status);

        final TextView detail = Ui.tv(a, "", 12.5f, Ui.TEXT_HINT, false);
        detail.setLineSpacing(Ui.dp(a, 2), 1f);
        detail.setPadding(0, Ui.dp(a, 3), 0, 0);
        card.addView(detail);

        final MaterialButton open = Ui.buttonSoft(a, "打开视频");
        open.setVisibility(View.GONE);
        LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 44));
        oLp.topMargin = Ui.dp(a, 10);
        card.addView(open, oLp);

        final MaterialButton manager = Ui.buttonSoft(a, "在下载管理中查看");
        manager.setVisibility(View.GONE);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 44));
        mLp.topMargin = Ui.dp(a, 8);
        card.addView(manager, mLp);

        final MaterialButton cancel = Ui.buttonSoft(a, "取消下载");
        cancel.setVisibility(View.GONE);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 44));
        cLp.topMargin = Ui.dp(a, 8);
        card.addView(cancel, cLp);

        inner.addView(card);

        LinearLayout note = Ui.card(a);
        note.addView(Ui.sectionTitle(a, "支持范围"));
        TextView n1 = Ui.tv(a,
                "抖音 / 快手：公开视频，免登录，优先原画 MP4。\n"
                        + "B站：普通公开视频，免登录，优先 1080P、H.264/AAC。\n"
                        + "下载完成后可在「我的 → 下载管理」找到；不支持图文/图集、直播、番剧、课程、付费或 DRM 内容。",
                12.5f, Ui.TEXT_SUB, false);
        n1.setLineSpacing(Ui.dp(a, 4), 1f);
        note.addView(n1);
        inner.addView(note);

        final ScrollView sv = Ui.scroll(a, inner);
        final VideoDownloadService.Listener[] holder = new VideoDownloadService.Listener[1];

        final Runnable render = new Runnable() {
            @Override
            public void run() {
                render(a, VideoDownloadService.snapshot(), go, progress, status, detail,
                        open, manager, cancel);
            }
        };

        holder[0] = new VideoDownloadService.Listener() {
            @Override
            public void onState(final VideoDownloadService.Snapshot s) {
                if (a.isFinishing()) return;
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!sv.isAttachedToWindow()) return;
                        render(a, s, go, progress, status, detail, open, manager, cancel);
                    }
                });
            }
        };

        sv.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                VideoDownloadService.setListener(holder[0]);
                render.run();
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                VideoDownloadService.clearListener(holder[0]);
            }
        });

        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String text = input.getText().toString().trim();
                if (text.length() == 0) {
                    Ui.toast(a, "先粘贴一条抖音 / 快手 / B站链接");
                    return;
                }
                VideoDownloadService.Snapshot s = VideoDownloadService.snapshot();
                if (running(s.state)) {
                    Ui.toast(a, "已经有一个视频在下载");
                    return;
                }
                // Android 9 及以下写公共 Movies 需要存储权限；10+ 走 MediaStore 不需要。
                if (Build.VERSION.SDK_INT < 29 && !Shot.canWrite(a, "保存视频")) return;
                try {
                    VideoDownloadService.start(a, text);
                    InputMethodManager im = (InputMethodManager) a.getSystemService(
                            Activity.INPUT_METHOD_SERVICE);
                    if (im != null) im.hideSoftInputFromWindow(input.getWindowToken(), 0);
                } catch (Exception e) {
                    Ui.toast(a, "启动下载失败：" + e.getClass().getSimpleName());
                }
            }
        });

        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                VideoDownloadService.Snapshot s = VideoDownloadService.snapshot();
                if (s.outputUri == null || s.outputUri.length() == 0) {
                    Ui.toast(a, "还没有可打开的视频");
                    return;
                }
                try {
                    Uri uri = Uri.parse(s.outputUri);
                    java.util.List<VideoPlayerPage.Item> playlist = DownloadPage.videos(a);
                    int at = VideoPlayerPage.indexOf(playlist, uri);
                    if (at >= 0) {
                        VideoPlayerPage.open(a, host, playlist, at);
                    } else {
                        VideoPlayerPage.open(a, host, uri, s.outputName);
                    }
                } catch (Exception e) {
                    Ui.toast(a, "视频打不开：" + e.getClass().getSimpleName());
                }
            }
        });

        manager.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(DownloadPage.build(a, host), "下载管理", true));
            }
        });

        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                VideoDownloadService.cancel(a);
            }
        });

        return sv;
    }

    private static boolean running(int state) {
        return state == VideoDownloadService.PARSING
                || state == VideoDownloadService.DOWNLOADING
                || state == VideoDownloadService.MERGING
                || state == VideoDownloadService.SAVING;
    }

    private static void render(Activity a, VideoDownloadService.Snapshot s,
                               MaterialButton go, ProgressBar progress, TextView status,
                               TextView detail, MaterialButton open, MaterialButton manager,
                               MaterialButton cancel) {
        boolean run = running(s.state);
        go.setEnabled(!run);
        go.setText(run ? "下载中…" : "开始下载");
        go.setAlpha(run ? 0.55f : 1f);
        cancel.setVisibility(run ? View.VISIBLE : View.GONE);
        open.setVisibility(s.state == VideoDownloadService.DONE ? View.VISIBLE : View.GONE);
        manager.setVisibility(s.state == VideoDownloadService.DONE ? View.VISIBLE : View.GONE);
        progress.setVisibility(run ? View.VISIBLE : View.GONE);

        if (s.state == VideoDownloadService.PARSING) {
            progress.setIndeterminate(true);
            status.setText("正在解析链接…");
            detail.setText("抖音 / 快手 / B站，请稍候");
            return;
        }
        if (s.state == VideoDownloadService.DOWNLOADING
                || s.state == VideoDownloadService.MERGING
                || s.state == VideoDownloadService.SAVING) {
            progress.setIndeterminate(false);
            progress.setProgress((int) (s.progress * 1000));
            status.setText(s.message == null || s.message.length() == 0 ? "下载中…" : s.message);
            String meta = "";
            if (s.title != null && s.title.length() > 0) meta = s.title;
            if (s.platform != null && s.platform.length() > 0) {
                meta = (meta.length() > 0 ? meta + "\n" : "") + s.platform
                        + (s.quality.length() > 0 ? " · " + s.quality : "");
            }
            detail.setText(meta);
            return;
        }
        if (s.state == VideoDownloadService.DONE) {
            progress.setIndeterminate(false);
            progress.setProgress(1000);
            status.setText("已保存到相册");
            detail.setText((s.outputName == null ? "" : s.outputName)
                    + "\n位置：相册 / Movies / 哈威工具箱");
            return;
        }
        if (s.state == VideoDownloadService.ERROR) {
            status.setText("下载失败");
            detail.setText(s.message == null ? "" : s.message);
            return;
        }
        if (s.state == VideoDownloadService.CANCELLED) {
            status.setText("已取消");
            detail.setText("");
            return;
        }
        status.setText("等待粘贴链接");
        detail.setText("支持抖音、快手、B站公开视频");
    }
}
