package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 下载管理（2.3.0）：把导出的课件与网页下载集中列出来，点一条弹「选择打开方式」。
 * 五个来源：
 *   ①公共「下载/哈威工具箱课件/」（MediaStore，Android 10+ 可见）
 *   ②应用外部私有目录 课件/（雨课堂批量导出）
 *   ③应用外部私有目录 download/（WebPage 里的网页下载——哈威文件空间就是走这条）
 *   ④应用外部私有目录 导出/（实验报告 A4 PDF，ChartPdf 写）
 *   ⑤公共「Movies/哈威工具箱/」里的视频（VideoDownloadService 下载完的抖音 / 快手 / B站视频）
 * ③ 是 2.6.7 补的：WebPage 一直把文件下到这里，但这里没扫，于是「下载成功了
 * 却在下载管理里找不到」，用户看起来就是「下载不了」。
 *
 * <p>2.6.7 交互补充：右上角「批量选择」进入选择模式，底部「全选 / 转发 / 删除」。
 * 交互参考雨课堂课件批量导出；多个文件转发时打包成一个 zip，微信/QQ 一次发送。</p>
 */
public class DownloadPage {

    private static class Item {
        String name;
        long size;
        long at;
        Uri uri;      // content:// 已可直接打开
        File file;    // 或本地文件（走 FileProvider）
        boolean pub;  // true=公共目录
        String from;  // 来源标签：null=雨课堂导出

        /** 选择集合里的唯一 key：公共文件用 MediaStore Uri，私有文件用绝对路径。 */
        String key() {
            if (pub && uri != null) return "u:" + uri;
            if (file != null) return "f:" + file.getAbsolutePath();
            return "n:" + name + ":" + at;
        }
    }

    /** 页面状态：列表、选择集合、批量模式开关和各操作按钮。 */
    private static class State {
        final Activity a;
        final MainActivity host;
        final LinearLayout list;
        final TextView tip;
        final LinearLayout bar;
        final TextView selectAll;
        final TextView shareBtn;
        final TextView delBtn;
        final List<Item> items = new ArrayList<Item>();
        final Set<String> sel = new HashSet<String>();
        boolean batch;
        boolean busy;

        State(Activity a, MainActivity host, LinearLayout list, TextView tip,
              LinearLayout bar, TextView selectAll, TextView shareBtn, TextView delBtn) {
            this.a = a;
            this.host = host;
            this.list = list;
            this.tip = tip;
            this.bar = bar;
            this.selectAll = selectAll;
            this.shareBtn = shareBtn;
            this.delBtn = delBtn;
        }
    }

    public static View build(final Activity a, final MainActivity host) {
        // 外层：上面滚动列表，下面是批量操作栏（批量模式才显示）
        LinearLayout outer = Ui.column(a);
        outer.setBackgroundColor(Ui.PAGE_BG);
        outer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout inner = Ui.column(a);
        TextView tip = Ui.hint(a, "加载中...");
        tip.setPadding(0, 0, 0, Ui.dp(a, 10));
        inner.addView(tip);

        final LinearLayout list = Ui.column(a);
        list.setTag("dl_list");
        list.addView(loading(a, "加载中..."));
        inner.addView(list);

        ScrollView sc = Ui.scrollTight(a, inner);
        sc.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(sc);

        // 底部批量栏：左「全选」，右「转发」「删除」
        final LinearLayout bar = Ui.row(a);
        bar.setBackgroundColor(Ui.CARD_BG);
        bar.setPadding(Ui.dp(a, Tokens.D.PAGE), Ui.dp(a, 10),
                Ui.dp(a, Tokens.D.PAGE), Ui.dp(a, 10));
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView selectAll = Ui.link(a, "全选");
        selectAll.setGravity(Gravity.CENTER_VERTICAL);
        selectAll.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 12));
        bar.addView(selectAll, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView shareBtn = Ui.button(a, "转发", Ui.BRAND);
        LinearLayout.LayoutParams shlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(a, 52));
        shlp.leftMargin = Ui.dp(a, 8);
        bar.addView(shareBtn, shlp);

        final TextView delBtn = Ui.button(a, "删除", Ui.DANGER);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(a, 52));
        dlp.leftMargin = Ui.dp(a, 6);
        bar.addView(delBtn, dlp);

        bar.setVisibility(View.GONE);
        outer.addView(bar);

        final State st = new State(a, host, list, tip, bar, selectAll, shareBtn, delBtn);

        selectAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!st.batch || st.items.isEmpty()) return;
                if (st.sel.size() == st.items.size()) {
                    st.sel.clear();
                } else {
                    for (int i = 0; i < st.items.size(); i++) st.sel.add(st.items.get(i).key());
                }
                render(st);
                updateActions(st);
            }
        });

        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareSelected(st);
            }
        });

        delBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmBatchDelete(st);
            }
        });

        // build 发生在 host.push 之前，等列表挂到窗口后再挂右上角入口，
        // 否则 setTopRight 会改到上一个页面的按钮。
        list.post(new Runnable() {
            @Override
            public void run() {
                if (list.isAttachedToWindow()) {
                    host.setTopRight("批量选择", enterBatch(st));
                }
            }
        });

        refresh(st);
        return outer;
    }

    private static Runnable enterBatch(final State st) {
        return new Runnable() {
            @Override
            public void run() {
                if (st.items.isEmpty()) {
                    Ui.toast(st.a, "还没有可选择的文件");
                    return;
                }
                st.batch = true;
                st.sel.clear();
                syncBatchUi(st);
                st.host.setTopRight("取消", exitBatch(st));
            }
        };
    }

    private static Runnable exitBatch(final State st) {
        return new Runnable() {
            @Override
            public void run() {
                st.batch = false;
                st.sel.clear();
                syncBatchUi(st);
                st.host.setTopRight("批量选择", enterBatch(st));
            }
        };
    }

    /** 只刷新批量相关 UI（底栏、提示、行内 checkbox），不重新扫目录。 */
    private static void syncBatchUi(State st) {
        st.bar.setVisibility(st.batch ? View.VISIBLE : View.GONE);
        if (st.batch) {
            st.tip.setText("勾选要处理的文件（点整行），再点「转发」或「删除」。");
        } else if (!st.items.isEmpty()) {
            st.tip.setText("共 " + st.items.size() + " 个文件。点文件打开，视频会用 App 内置播放器；"
                    + "右上角「批量选择」可多选转发或删除。");
        } else {
            st.tip.setText("这里列出导出过的课件和网页下载的文件。");
        }
        updateActions(st);
        render(st);
    }

    private static void updateActions(State st) {
        int n = st.sel.size();
        int total = st.items.size();
        st.shareBtn.setText(n == 0 ? "转发" : "转发 (" + n + ")");
        st.delBtn.setText(n == 0 ? "删除" : "删除 (" + n + ")");
        boolean on = n > 0 && !st.busy;
        st.shareBtn.setEnabled(on);
        st.delBtn.setEnabled(on);
        st.shareBtn.setAlpha(on ? 1f : 0.45f);
        st.delBtn.setAlpha(on ? 1f : 0.45f);
        st.selectAll.setText(total > 0 && n == total ? "取消全选" : "全选");
        st.selectAll.setEnabled(!st.busy);
    }

    private static void refresh(State st) {
        List<Item> loaded = load(st.a);
        st.items.clear();
        st.items.addAll(loaded);

        // 文件可能已经被别的页面删掉，选择集合里失效的 key 要清掉
        Set<String> keys = new HashSet<String>();
        for (int i = 0; i < st.items.size(); i++) keys.add(st.items.get(i).key());
        st.sel.retainAll(keys);

        if (st.batch && st.items.isEmpty()) {
            st.batch = false;
            st.sel.clear();
            st.bar.setVisibility(View.GONE);
            if (st.list.isAttachedToWindow()) {
                st.host.setTopRight("批量选择", enterBatch(st));
            }
        }
        syncBatchUi(st);
    }

    private static List<Item> load(Activity a) {
        final List<Item> items = new ArrayList<Item>();

        // ① 公共下载目录（Android 10+）
        if (Build.VERSION.SDK_INT >= 29) {
            Cursor c = null;
            try {
                c = a.getContentResolver().query(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED},
                        MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                        new String[]{android.os.Environment.DIRECTORY_DOWNLOADS + "/哈威工具箱课件/%"},
                        MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
                if (c != null) {
                    while (c.moveToNext()) {
                        Item it = new Item();
                        it.name = c.getString(1);
                        it.size = c.getLong(2);
                        it.at = c.getLong(3) * 1000L;
                        long id = c.getLong(0);
                        it.uri = android.content.ContentUris.withAppendedId(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
                        it.pub = true;
                        items.add(it);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) c.close();
            }
        }

        // ② 应用外部私有目录（雨课堂批量导出）
        try {
            File base = a.getExternalFilesDir(null);
            File dir = base == null ? null : new File(base, "课件");
            collect(dir, items, null);
        } catch (Throwable ignored) {
        }

        // ③ 网页下载（WebPage 的 DownloadListener 落盘位置）：哈威文件空间、2ketang 等
        try {
            File base = a.getExternalFilesDir(null);
            File dir = base == null ? null : new File(base, "download");
            collect(dir, items, "网页下载");
        } catch (Throwable ignored) {
        }

        // ④ 实验报告（ChartPdf 导出的 A4 PDF，落盘在 导出/）
        try {
            File base = a.getExternalFilesDir(null);
            File dir = base == null ? null : new File(base, "导出");
            collect(dir, items, "实验报告");
        } catch (Throwable ignored) {
        }

        // ⑤ 视频下载（VideoDownloadService 保存到公共 Movies/哈威工具箱，已插入 MediaStore.Video）
        try {
            Cursor c = null;
            try {
                String selection;
                String[] args;
                if (Build.VERSION.SDK_INT >= 29) {
                    selection = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?";
                    args = new String[]{android.os.Environment.DIRECTORY_MOVIES
                            + "/哈威工具箱%"};
                } else {
                    String dir = new File(android.os.Environment.getExternalStoragePublicDirectory(
                            android.os.Environment.DIRECTORY_MOVIES), "哈威工具箱").getAbsolutePath();
                    selection = MediaStore.MediaColumns.DATA + " LIKE ?";
                    args = new String[]{dir + "/%"};
                }
                c = a.getContentResolver().query(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                                MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_MODIFIED},
                        selection, args, MediaStore.MediaColumns.DATE_MODIFIED + " DESC");
                if (c != null) {
                    while (c.moveToNext()) {
                        Item it = new Item();
                        String n = c.getString(1);
                        it.name = n == null || n.length() == 0 ? "视频.mp4" : n;
                        it.size = c.getLong(2);
                        it.at = c.getLong(3) * 1000L;
                        long id = c.getLong(0);
                        it.uri = android.content.ContentUris.withAppendedId(
                                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id);
                        it.pub = true;
                        it.from = "视频下载";
                        items.add(it);
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (c != null) c.close();
            }
        } catch (Throwable ignored) {
        }

        // 五个来源各自有序、合起来是乱的：统一按修改时间倒序，最新的在最上面
        Collections.sort(items, new Comparator<Item>() {
            @Override
            public int compare(Item x, Item y) {
                return Long.compare(y.at, x.at);
            }
        });
        return items;
    }

    /** 递归收集私有目录里的文件。from 为来源标签，null 表示雨课堂导出。 */
    private static void collect(File dir, List<Item> out, String from) {
        if (dir == null || !dir.isDirectory()) return;
        File[] fs = dir.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) {
                collect(f, out, from);
            } else if (f.length() > 0) {
                Item it = new Item();
                it.name = f.getName();
                it.size = f.length();
                it.at = f.lastModified();
                it.file = f;
                it.pub = false;
                it.from = from;
                out.add(it);
            }
        }
    }

    private static void render(State st) {
        st.list.removeAllViews();
        if (st.items.isEmpty()) {
            st.list.addView(notice(st.a, "还没有下载过文件。\n雨课堂课件在「我的课程 → 课程详情 → 批量导出」，"
                    + "网页资料在「哈威文件空间」里点下载，视频在「视频下载」里解析完成后，"
                    + "都会出现在这里。"));
            return;
        }
        for (int i = 0; i < st.items.size(); i++) {
            st.list.addView(row(st, st.items.get(i), i < st.items.size() - 1));
        }
    }

    private static View row(final State st, final Item it, boolean last) {
        final Activity a = st.a;
        LinearLayout card = Ui.row(a);
        card.setGravity(Gravity.CENTER_VERTICAL);
        if (st.batch && st.sel.contains(it.key())) {
            card.setBackground(Ui.stroke(Ui.soft(Ui.BRAND), 14, Ui.BRAND, 1, a));
        } else {
            card.setBackground(Ui.stroke(Ui.CARD_BG, 14, Ui.BORDER, 1, a));
        }
        int p = Ui.dp(a, 13);
        card.setPadding(p, p, p, p);
        card.setClickable(true);
        Tokens.ripple(card);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = last ? 0 : Ui.dp(a, 8);
        card.setLayoutParams(lp);

        android.widget.ImageView ic = Ui.icon(a, iconFor(it.name), 20, Ui.BRAND);
        card.addView(ic);

        LinearLayout col = Ui.column(a);
        TextView name = Ui.tv(a, it.name, 13.5f, Ui.TEXT_MAIN, true);
        name.setPadding(0, 0, 0, 0);
        col.addView(name);
        String where = it.pub
                ? (it.from == null ? "系统下载目录" : it.from)
                : (it.from == null ? "本机私有" : it.from);
        TextView meta = Ui.tv(a, EvalPage.ago(it.at) + " · " + sizeText(it.size) + " · " + where,
                11, Ui.TEXT_HINT, false);
        meta.setPadding(0, Ui.dp(a, 3), 0, 0);
        col.addView(meta);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(a, 12);
        card.addView(col, clp);

        if (st.batch) {
            CheckBox cb = new CheckBox(a);
            cb.setChecked(st.sel.contains(it.key()));
            cb.setClickable(false); // 点击统一走整行
            cb.setFocusable(false);
            LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cblp.leftMargin = Ui.dp(a, 4);
            card.addView(cb, cblp);
        } else {
            TextView open = Ui.tv(a, "打开", 12.5f, Ui.BRAND, true);
            open.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), 0, Ui.dp(a, 8));
            card.addView(open);

            // 显式删除（2.3.0 补：长按不易发现）
            TextView del = Ui.tv(a, "删除", 12.5f, 0xFFC53030, true);
            del.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), 0, Ui.dp(a, 8));
            card.addView(del);
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    confirmDelete(st, it);
                }
            });
        }

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!st.batch) {
                    open(st.a, st.host, it, st.items);
                    return;
                }
                if (st.busy) {
                    Ui.toast(a, "正在打包，请稍候");
                    return;
                }
                String key = it.key();
                if (st.sel.contains(key)) st.sel.remove(key);
                else st.sel.add(key);
                render(st);
                updateActions(st);
            }
        });

        if (!st.batch) {
            // 长按也能删除（公共目录的可以删，私有目录也能删）
            card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    confirmDelete(st, it);
                    return true;
                }
            });
        }
        return card;
    }

    private static void open(final Activity a, final MainActivity host, final Item it,
                             final List<Item> all) {
        Uri uri = itemUri(a, it);
        if (uri == null) {
            Ui.toast(a, "这个文件打不开");
            return;
        }
        // 视频优先用 App 内置播放器，并把当前列表里的视频串成播放列表，
        // 这样播放器里的「上一个 / 下一个」能直接切下载管理里的其他视频。
        if (mime(it.name).startsWith("video/")) {
            List<VideoPlayerPage.Item> playlist = new ArrayList<VideoPlayerPage.Item>();
            int start = 0;
            boolean found = false;
            for (int i = 0; i < all.size(); i++) {
                Item x = all.get(i);
                if (!mime(x.name).startsWith("video/")) continue;
                Uri u = itemUri(a, x);
                if (u == null) continue;
                if (x == it) {
                    start = playlist.size();
                    found = true;
                }
                playlist.add(new VideoPlayerPage.Item(u, x.name));
            }
            if (!found || playlist.isEmpty()) {
                VideoPlayerPage.open(a, host, uri, it.name);
            } else {
                VideoPlayerPage.open(a, host, playlist, start);
            }
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, mime(it.name));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivity(Intent.createChooser(i, "选择打开方式"));
        } catch (Throwable t) {
            Ui.toast(a, "手机上没有能打开 " + mimeLabel(it.name) + " 的应用");
        }
    }

    /** 当前下载管理里所有能播的视频，供视频下载页 / 播放器组播放列表。 */
    public static List<VideoPlayerPage.Item> videos(Activity a) {
        List<VideoPlayerPage.Item> out = new ArrayList<VideoPlayerPage.Item>();
        List<Item> all = load(a);
        for (int i = 0; i < all.size(); i++) {
            Item x = all.get(i);
            if (!mime(x.name).startsWith("video/")) continue;
            Uri u = itemUri(a, x);
            if (u != null) out.add(new VideoPlayerPage.Item(u, x.name));
        }
        return out;
    }

    /** list 直接从 row 链传进来：弹窗按钮的 getRootView() 是弹窗自己的视图树，
     *  从那里 findViewWithTag("dl_list") 永远是 null（真机踩过的 NPE）。 */
    private static void confirmDelete(final State st, final Item it) {
        final Activity a = st.a;
        Ui.fancyDialog(a, "删除文件",
                Ui.tv(a, "删除「" + it.name + "」？删除后无法恢复。", 13.5f, Ui.TEXT_SUB, false),
                new String[]{"取消", "删除"}, new int[]{0, 2},
                new View.OnClickListener[]{
                        null,
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                try {
                                    if (deleteItem(a, it)) {
                                        Ui.toast(a, "已删除");
                                        refresh(st);
                                    } else {
                                        Ui.toast(a, "删除失败：文件不存在或没有权限");
                                    }
                                } catch (Throwable t) {
                                    Ui.toast(a, "删除失败：" + t.getClass().getSimpleName());
                                }
                            }
                        }
                });
    }

    // ================= 批量删除 =================

    private static void confirmBatchDelete(final State st) {
        if (st.busy) {
            Ui.toast(st.a, "正在打包，请稍候");
            return;
        }
        if (st.sel.isEmpty()) {
            Ui.toast(st.a, "先勾选要删除的文件");
            return;
        }
        final Activity a = st.a;
        final List<Item> chosen = selectedItems(st);
        if (chosen.isEmpty()) {
            Ui.toast(a, "先勾选要删除的文件");
            return;
        }
        Ui.fancyDialog(a, "删除文件",
                Ui.tv(a, "删除选中的 " + chosen.size() + " 个文件？删除后无法恢复。",
                        13.5f, Ui.TEXT_SUB, false),
                new String[]{"取消", "删除"}, new int[]{0, 2},
                new View.OnClickListener[]{
                        null,
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                int ok = 0, fail = 0;
                                for (int i = 0; i < chosen.size(); i++) {
                                    try {
                                        if (deleteItem(a, chosen.get(i))) ok++;
                                        else fail++;
                                    } catch (Throwable t) {
                                        fail++;
                                    }
                                }
                                st.sel.clear();
                                refresh(st);
                                if (fail == 0) {
                                    Ui.toast(a, "已删除 " + ok + " 个文件");
                                } else {
                                    Ui.toast(a, "已删除 " + ok + " 个，" + fail + " 个删除失败");
                                }
                            }
                        }
                });
    }

    private static boolean deleteItem(Activity a, Item it) {
        if (it.pub) {
            return it.uri != null && a.getContentResolver().delete(it.uri, null, null) > 0;
        }
        if (it.file != null) {
            return !it.file.exists() || it.file.delete();
        }
        return false;
    }

    private static List<Item> selectedItems(State st) {
        List<Item> out = new ArrayList<Item>();
        for (int i = 0; i < st.items.size(); i++) {
            Item it = st.items.get(i);
            if (st.sel.contains(it.key())) out.add(it);
        }
        return out;
    }

    // ================= 批量转发 =================

    private static void shareSelected(final State st) {
        if (st.sel.isEmpty() || st.busy) {
            Ui.toast(st.a, st.sel.isEmpty() ? "先勾选要转发的文件" : "正在处理，请稍候");
            return;
        }
        final Activity a = st.a;
        final List<Item> chosen = selectedItems(st);
        if (chosen.isEmpty()) {
            Ui.toast(a, "先勾选要转发的文件");
            return;
        }
        if (chosen.size() == 1) {
            shareItem(a, chosen.get(0));
            return;
        }
        Ui.fancyDialog(a, "批量转发",
                Ui.tv(a, "将选中的 " + chosen.size() + " 个文件打包成一个 zip，"
                        + "再通过微信、QQ 等发送。收件人解压后查看。",
                        13.5f, Ui.TEXT_SUB, false),
                new String[]{"取消", "打包并转发"}, new int[]{0, 1},
                new View.OnClickListener[]{
                        null,
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                startZipShare(st, chosen);
                            }
                        }
                });
    }

    private static void shareItem(Activity a, Item it) {
        Uri uri = itemUri(a, it);
        if (uri == null) {
            Ui.toast(a, "这个文件不存在，可能已经被删除");
            return;
        }
        sendOne(a, uri, it.name);
    }

    private static void startZipShare(final State st, final List<Item> chosen) {
        final Activity a = st.a;
        st.busy = true;
        updateActions(st);
        Ui.toast(a, "正在打包 " + chosen.size() + " 个文件…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                File zip = null;
                Throwable err = null;
                try {
                    zip = zipItems(a, chosen);
                } catch (Throwable t) {
                    err = t;
                }
                final File z = zip;
                final Throwable e = err;
                a.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        st.busy = false;
                        updateActions(st);
                        if (a.isFinishing()) return;
                        if (z == null) {
                            Ui.toast(a, "打包失败：" + (e == null
                                    ? "未知错误" : e.getClass().getSimpleName()));
                            return;
                        }
                        sendFile(a, z);
                    }
                });
            }
        }).start();
    }

    private static File zipItems(Activity a, List<Item> chosen) throws IOException {
        File dir = new File(a.getCacheDir(), "share");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("无法创建临时目录");
        }
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File zip = new File(dir, "下载文件_" + ts + ".zip");
        int seq = 2;
        while (zip.exists()) {
            zip = new File(dir, "下载文件_" + ts + "_" + seq + ".zip");
            seq++;
        }
        ZipOutputStream zo = null;
        try {
            zo = new ZipOutputStream(new FileOutputStream(zip));
            Set<String> names = new HashSet<String>();
            byte[] buf = new byte[16384];
            for (int i = 0; i < chosen.size(); i++) {
                Item it = chosen.get(i);
                String entry = it.name == null || it.name.length() == 0
                        ? "file_" + (i + 1) : it.name;
                entry = entry.replace('/', '_').replace('\\', '_');
                if (!names.add(entry)) entry = (i + 1) + "_" + entry;
                names.add(entry);

                InputStream in = openItem(a, it);
                try {
                    zo.putNextEntry(new ZipEntry(entry));
                    int n;
                    while ((n = in.read(buf)) > 0) zo.write(buf, 0, n);
                    zo.closeEntry();
                } finally {
                    try {
                        in.close();
                    } catch (IOException ignored) {
                    }
                }
            }
        } catch (Throwable t) {
            if (zo != null) {
                try {
                    zo.close();
                } catch (Throwable ignored) {
                }
            }
            //noinspection ResultOfMethodCallIgnored
            zip.delete();
            if (t instanceof IOException) throw (IOException) t;
            throw new IOException(t.getClass().getSimpleName());
        } finally {
            if (zo != null) {
                try {
                    zo.close();
                } catch (Throwable ignored) {
                }
            }
        }
        if (!zip.exists() || zip.length() == 0) throw new IOException("压缩包为空");
        return zip;
    }

    private static InputStream openItem(Activity a, Item it) throws IOException {
        if (it.pub && it.uri != null) {
            InputStream in = a.getContentResolver().openInputStream(it.uri);
            if (in == null) throw new IOException("无法读取 " + it.name);
            return in;
        }
        if (it.file != null && it.file.exists()) {
            return new FileInputStream(it.file);
        }
        throw new IOException("文件不存在：" + it.name);
    }

    private static void sendFile(Activity a, File f) {
        try {
            Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    a, "dev.jumaoqaq.toolbox.app.fileprovider", f);
            sendOne(a, uri, f.getName());
        } catch (Throwable t) {
            Ui.toast(a, "没有应用能接收分享");
        }
    }

    private static void sendOne(Activity a, Uri uri, String name) {
        try {
            String label = name == null || name.length() == 0 ? "文件" : name;
            Intent it = new Intent(Intent.ACTION_SEND);
            it.setType(mime(name));
            it.putExtra(Intent.EXTRA_STREAM, uri);
            it.setClipData(ClipData.newUri(a.getContentResolver(), label, uri));
            it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            a.startActivity(Intent.createChooser(it, "转发文件"));
        } catch (Throwable t) {
            Ui.toast(a, "没有应用能接收分享");
        }
    }

    private static Uri itemUri(Activity a, Item it) {
        if (it.pub) return it.uri;
        if (it.file == null) return null;
        try {
            return androidx.core.content.FileProvider.getUriForFile(
                    a, "dev.jumaoqaq.toolbox.app.fileprovider", it.file);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int iconFor(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".pdf")) return R.drawable.ic_book;
        if (n.endsWith(".zip")) return R.drawable.ic_list;
        return R.drawable.ic_download;
    }

    private static String mime(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".mp4") || n.endsWith(".m4v")) return "video/mp4";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mkv")) return "video/x-matroska";
        return "*/*";
    }

    private static String mimeLabel(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".pdf")) return "PDF";
        if (n.endsWith(".zip")) return "压缩包";
        if (n.endsWith(".mp4") || n.endsWith(".m4v")
                || n.endsWith(".webm") || n.endsWith(".mkv")) return "视频";
        return "这类文件";
    }

    private static String sizeText(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    }

    private static View loading(Activity a, String s) {
        TextView t = Ui.tv(a, s, 13, Ui.TEXT_HINT, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(a, 30), 0, Ui.dp(a, 30));
        return t;
    }

    private static View notice(Activity a, String s) {
        TextView t = Ui.tv(a, s, 13, Ui.TEXT_HINT, false);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(Ui.dp(a, 3), 1f);
        t.setPadding(Ui.dp(a, 20), Ui.dp(a, 40), Ui.dp(a, 20), Ui.dp(a, 40));
        return t;
    }
}
