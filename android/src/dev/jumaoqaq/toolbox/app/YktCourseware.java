package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 课件：课次列表（含批量导出）+ 幻灯片查看 + 单节导出 PDF。
 *
 * <p>数据链见 {@link YktSlides}。导出是「图片合集 PDF」——雨课堂不下发
 * pptx 原文件，这是服务端硬限制，不是实现缺陷。</p>
 *
 * <p>导出走 PdfDocument 逐页串行：下载一张 → 画一页 → finishPage → recycle。
 * 不把所有 Bitmap 攒内存里，100 页的课件也不会 OOM（course_helper 那边的
 * 已知风险，这里直接绕开）。</p>
 *
 * <p>批量导出：列表顶部进选择模式，勾选课次后按全列表序号命名
 * （NN_标题.pdf，NN 用全列表位置，跳过已导出的也对得上课次顺序），
 * 每节成功立即写断点（prefs），中途杀进程重进不重导。</p>
 */
public class YktCourseware {

    /** 能打开（和能导出）的课次类型：2 课件 / 3,14,15 课堂。 */
    private static boolean canOpen(int type) {
        return type == 2 || type == 3 || type == 14 || type == 15;
    }

    private static String typeLabel(int type) {
        if (type == 2) return "课件";
        if (type == 4) return "测验";
        if (type == 13) return "讨论";
        if (type == 6 || type == 8 || type == 9) return "公告";
        return "课堂";
    }

    // ================= 已导出断点（按课程记 id 集合） =================

    private static android.content.SharedPreferences prefs(Activity a) {
        return a.getSharedPreferences("ykt_courseware", Activity.MODE_PRIVATE);
    }

    static Set<String> doneSet(Activity a, String classId) {
        Set<String> d = new HashSet<String>();
        return prefs(a).getStringSet("done_" + classId, d);
    }

    static void markDone(Activity a, String classId, String key) {
        Set<String> s = new HashSet<String>(doneSet(a, classId));
        s.add(key);
        prefs(a).edit().putStringSet("done_" + classId, s).apply();
    }

    // ================= 课次列表页 =================

    public static View lessonsPage(final Activity a, final MainActivity host,
                                   final Ykt.Course c) {
        // 外层竖排：上面滚动内容（weight 1），下面批量导出的底部栏（批量模式才显示）
        LinearLayout outer = Ui.column(a);
        outer.setBackgroundColor(Ui.PAGE_BG);
        outer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout inner = Ui.column(a);

        LinearLayout box = Ui.card(a);
        box.addView(Ui.sectionTitle(a, "课堂记录"));

        final TextView tip = Ui.tv(a, "加载中…", 12f, Ui.TEXT_HINT, false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(a, 4);
        tip.setLayoutParams(tlp);
        box.addView(tip);

        final LinearLayout list = Ui.column(a);
        box.addView(list);
        inner.addView(box);
        inner.addView(Ui.space(a, 12));

        // 页面状态：批量模式开关、勾选集合、数据。view 一次性构建，切模式靠重建行
        final List<Ykt.LessonLog> data = new ArrayList<Ykt.LessonLog>();
        final Set<String> sel = new HashSet<String>();
        final boolean[] batch = {false};

        // ===== 底部栏：左「全选」，右红色「导出」 =====
        final LinearLayout bar = Ui.row(a);
        bar.setBackgroundColor(Ui.CARD_BG);
        bar.setPadding(Ui.dp(a, Tokens.D.PAGE), Ui.dp(a, 10),
                Ui.dp(a, Tokens.D.PAGE), Ui.dp(a, 10));
        bar.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        final TextView selectAll = Ui.link(a, "全选");
        selectAll.setVisibility(View.GONE);
        bar.addView(selectAll);
        LinearLayout.LayoutParams salp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        selectAll.setLayoutParams(salp);
        final TextView exportBtn = Ui.button(a, "导出", Ui.DANGER);
        exportBtn.setVisibility(View.GONE);
        bar.addView(exportBtn);

        // 重建列表行。batch 开时右侧是独立的勾选区，点左侧始终打开课件
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                list.removeAllViews();
                Set<String> done = doneSet(a, c.classId);
                if (data.isEmpty()) return;
                for (int i = 0; i < data.size(); i++) {
                    final Ykt.LessonLog l = data.get(i);
                    final String key = l.ids.get(0);
                    String sub = typeLabel(l.type);
                    if (l.timeMs > 0) {
                        String d = new java.text.SimpleDateFormat(
                                "MM-dd HH:mm", java.util.Locale.CHINA).format(
                                new java.util.Date(l.timeMs));
                        sub = d + " · " + sub;
                    }
                    if (done.contains(key)) sub += " · 已导出";
                    View right = null;
                    if (batch[0]) {
                        final LinearLayout selBox = Ui.row(a);
                        selBox.setGravity(Gravity.CENTER);
                        selBox.setMinimumWidth(Ui.dp(a, 52));
                        selBox.setMinimumHeight(Ui.dp(a, 48));
                        selBox.setClickable(true);
                        selBox.setFocusable(false);
                        selBox.setContentDescription("选择 " + l.title);
                        CheckBox cb = new CheckBox(a);
                        cb.setChecked(sel.contains(key));
                        cb.setClickable(false);
                        cb.setFocusable(false);
                        selBox.addView(cb, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
                        selBox.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                if (sel.contains(key)) sel.remove(key);
                                else sel.add(key);
                                exportBtn.setText(sel.isEmpty()
                                        ? "导出" : "导出 (" + sel.size() + ")");
                                rebuild[0].run();
                            }
                        });
                        right = selBox;
                    }
                    LinearLayout row = Ui.rowItem(a, R.drawable.ic_book, l.title, sub, right,
                            new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    host.push(new MainActivity.Page(
                                            slidesPage(a, host, l.title, l.ids),
                                            l.title, true));
                                }
                            });
                    list.addView(row);
                    list.addView(Ui.space(a, 8));
                }
            }
        };

        // 全选：空 → 全选；非空 → 清空（全选/取消全选来回切）
        selectAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sel.size() == data.size()) {
                    sel.clear();
                    exportBtn.setText("导出");
                } else {
                    for (int i = 0; i < data.size(); i++) sel.add(data.get(i).ids.get(0));
                    exportBtn.setText("导出 (" + sel.size() + ")");
                }
                rebuild[0].run();
            }
        });

        // 导出：勾选非空才执行
        exportBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sel.isEmpty()) {
                    Ui.toast(a, "先勾选要导出的课次");
                    return;
                }
                startBatchExport(a, c, data, sel, rebuild[0], tip, exportBtn,
                        selectAll, bar);
            }
        });

        // 顶部栏右侧按钮：批量模式开关（「批量导出」↔「取消」）
        final Runnable[] enterBatch = new Runnable[1];
        enterBatch[0] = new Runnable() {
            @Override
            public void run() {
                batch[0] = true;
                sel.clear();
                selectAll.setVisibility(View.VISIBLE);
                selectAll.setText("全选");
                exportBtn.setVisibility(View.VISIBLE);
                exportBtn.setEnabled(true);
                exportBtn.setText("导出");
                bar.setVisibility(View.VISIBLE);
                tip.setText("点右侧方框选择要导出的课次，点左侧打开课件；导出为 PDF。");
                host.setTopRight("取消", new Runnable() {
                    @Override
                    public void run() {
                        batch[0] = false;
                        sel.clear();
                        selectAll.setVisibility(View.GONE);
                        exportBtn.setVisibility(View.GONE);
                        bar.setVisibility(View.GONE);
                        tip.setText("共 " + data.size() + " 节，点开查看课件");
                        host.setTopRight("批量导出", enterBatch[0]);
                        rebuild[0].run();
                    }
                });
                rebuild[0].run();
            }
        };

        final Runnable[] loadLogs = new Runnable[1];
        loadLogs[0] = new Runnable() {
            @Override
            public void run() {
        Ykt.lessonLogs(a, c.classId, new Ykt.Cb() {
            @Override
            public void ok(Object json) {
                if (!list.isAttachedToWindow()) return;
                tip.setOnClickListener(null);
                List<Ykt.LessonLog> all = Ykt.parseLessonLogs(json);
                data.clear();
                for (int i = 0; i < all.size(); i++) {
                    if (canOpen(all.get(i).type)) data.add(all.get(i));
                }
                list.removeAllViews();
                if (data.isEmpty()) {
                    tip.setText("这门课还没有可看的课堂记录（课件跟老师上课绑定，"
                            + "上过课的章节才会出现在这里）。");
                    host.setTopRight(null);
                    return;
                }
                tip.setText("共 " + data.size() + " 节，点开查看课件");
                host.setTopRight("批量导出", enterBatch[0]);
                rebuild[0].run();
            }

            @Override
            public void fail(final String msg) {
                if (!list.isAttachedToWindow()) return;
                list.removeAllViews();
                tip.setText("课堂记录加载失败：" + msg + "（点这里重试）");
                tip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        tip.setText("正在加载课堂记录…");
                        tip.setOnClickListener(null);
                        list.removeAllViews();
                        list.addView(Ui.skeleton(a, 64));
                        list.addView(Ui.skeleton(a, 64));
                        loadLogs[0].run();
                    }
                });
                host.setTopRight(null);
            }
        });
            }
        };
        loadLogs[0].run();

        ScrollView sc = Ui.scrollTight(a, inner);
        sc.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.addView(sc);
        bar.setVisibility(View.GONE);
        outer.addView(bar);

        return outer;
    }

    // ================= 批量导出 =================

    private static void startBatchExport(final Activity a, final Ykt.Course c,
                                         final List<Ykt.LessonLog> data, final Set<String> sel,
                                         final Runnable rebuild, final TextView tip,
                                         final TextView exportBtn, final TextView selectAll,
                                         final LinearLayout bar) {
        // 导出队列按 data 原序（接口返回时间倒序），序号用全列表位置
        final List<Ykt.LessonLog> queue = new ArrayList<Ykt.LessonLog>();
        for (int i = 0; i < data.size(); i++) {
            if (sel.contains(data.get(i).ids.get(0))) queue.add(data.get(i));
        }
        // 导出中：全选隐藏、导出按钮禁用
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                selectAll.setVisibility(View.GONE);
                exportBtn.setEnabled(false);
                exportBtn.setText("导出中…");
                tip.setText("开始导出 " + queue.size() + " 节…");
            }
        });
        new Thread(new Runnable() {
            @Override
            public void run() {
                // 后台线程里的任何 Throwable 都不能让它无声死掉——
                // 之前一死按钮就永远停在「导出中…」，什么提示都没有
                try {
                    runBatch(a, c, data, sel, rebuild, tip, exportBtn, selectAll, bar, queue);
                } catch (final Throwable t) {
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            tip.setText("导出中断：" + t.getClass().getSimpleName()
                                    + (t.getMessage() == null ? "" : "：" + t.getMessage()));
                            selectAll.setVisibility(View.VISIBLE);
                            exportBtn.setEnabled(true);
                            exportBtn.setText("导出");
                        }
                    });
                }
            }
        }).start();
    }

    private static void runBatch(final Activity a, final Ykt.Course c,
                                 final List<Ykt.LessonLog> data, final Set<String> sel,
                                 final Runnable rebuild, final TextView tip,
                                 final TextView exportBtn, final TextView selectAll,
                                 final LinearLayout bar, final List<Ykt.LessonLog> queue) {
        {
            File base = a.getExternalFilesDir(null);
            File dir = new File(base != null ? base : a.getFilesDir(),
                    "课件" + File.separator + safeName(c.name));
            dir.mkdirs();
            final List<File> files = new ArrayList<File>();
            final List<String> fails = new ArrayList<String>();
            final int[] saved = new int[1];
            for (int i = 0; i < queue.size(); i++) {
                final Ykt.LessonLog l = queue.get(i);
                final int no = data.indexOf(l) + 1; // 全列表序号，跳过的也占号
                final int n = i;
                // 单节出任何错都记录后继续，不拖死整批
                try {
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            exportBtn.setText("导出中 " + (n + 1) + "/" + queue.size());
                            tip.setText("正在取课件：" + l.title);
                        }
                    });
                    YktSlides.Result r = fetchSync(a, l.ids);
                    if (r == null) {
                        fails.add(l.title + "（取课件超时/失败）");
                        continue;
                    }
                    if (r.isEmpty()) {
                        fails.add(l.title + "（没有课件）");
                        continue;
                    }
                    String name = safeName(
                            (no <= 9 ? "0" + no : String.valueOf(no)) + "_" + l.title)
                            .replaceAll("\\.pdf$", "") + ".pdf";
                    List<Integer> failed = new ArrayList<Integer>();
                    final int total = r.urls.size();
                    String err = doExport(a, dir, name, r.urls, failed, new PageCb() {
                        @Override
                        public void page(int done, int t2) {
                            a.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    exportBtn.setText("导出中 " + (n + 1) + "/" + queue.size());
                                    tip.setText("正在导出「" + l.title + "」第 "
                                            + (done + 1) + "/" + total + " 页");
                                }
                            });
                        }
                    });
                    if (err != null) {
                        fails.add(l.title + "（" + err + (failed.isEmpty() ? ""
                                : "，失败页 " + failed) + "）");
                        continue;
                    }
                    files.add(new File(dir, name));
                    markDone(a, c.classId, l.ids.get(0));
                    // 同步一份到公共下载目录，文件管理器能看到
                    String pub = saveToDownloads(a, new File(dir, name), c.name);
                    if (pub != null) saved[0]++;
                } catch (final Throwable t) {
                    fails.add(l.title + "（" + t.getClass().getSimpleName() + "）");
                }
            }
            a.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    StringBuilder sb = new StringBuilder(
                            "导出完成：" + files.size() + " 节成功");
                    if (saved[0] > 0) {
                        sb.append("，已存到手机「下载/哈威工具箱课件/").append(safeName(c.name)).append("」");
                    }
                    if (!fails.isEmpty()) {
                        sb.append("，").append(fails.size()).append(" 节失败：")
                                .append(fails.get(0));
                        if (fails.size() > 1) sb.append(" 等");
                    }
                    tip.setText(sb.toString());
                    sel.clear();
                    selectAll.setVisibility(View.VISIBLE);
                    selectAll.setText("全选");
                    exportBtn.setEnabled(true);
                    exportBtn.setText("导出");
                    rebuild.run();
                    if (!files.isEmpty()) shareMany(a, files, c.name);
                }
            });
        }
    }

    /** 同步取图（批量导出线程里用）。 */
    private static YktSlides.Result fetchSync(final Activity a, final List<String> ids) {
        final Object[] out = new Object[1];
        final Object lock = new Object();
        YktSlides.fetch(a, ids, new YktSlides.Cb() {
            @Override
            public void ok(YktSlides.Result r) {
                synchronized (lock) {
                    out[0] = r;
                    lock.notifyAll();
                }
            }

            @Override
            public void fail(String msg) {
                synchronized (lock) {
                    out[0] = null;
                    lock.notifyAll();
                }
            }
        });
        synchronized (lock) {
            // 四步链路（review×N → ppt → replay）每跳最多 25 秒，慢网下 60 秒根本走不完
            long deadline = System.currentTimeMillis() + 150000;
            while (out[0] == null && System.currentTimeMillis() < deadline) {
                try {
                    lock.wait(5000);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }
        return out[0] instanceof YktSlides.Result ? (YktSlides.Result) out[0] : null;
    }

    // ================= 幻灯片查看页 =================

    public static View slidesPage(final Activity a, final MainActivity host,
                                  final String title, final List<String> ids) {
        final LinearLayout inner = Ui.column(a);

        final LinearLayout box = Ui.card(a);
        final TextView tip = Ui.tv(a, "正在取课件…", 12f, Ui.TEXT_HINT, false);
        tip.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 8));
        box.addView(tip);
        final LinearLayout pages = Ui.column(a);
        box.addView(pages);
        inner.addView(box);
        final ScrollView sv = Ui.scrollTight(a, inner);

        // 懒加载的可见性检查（先声明再赋值，回调里会引用）
        final Runnable[] checkRef = new Runnable[1];

        // 自引用回调：解析失败时 tip 可点重试，重试复用同一个回调
        final YktSlides.Cb[] cbRef = new YktSlides.Cb[1];
        YktSlides.fetch(a, ids, cbRef[0] = new YktSlides.Cb() {
            @Override
            public void ok(final YktSlides.Result r) {
                if (!pages.isAttachedToWindow()) return;
                if (r.isEmpty()) {
                    tip.setText("这节课没有找到课件。");
                    StringBuilder d = new StringBuilder();
                    for (int i = 0; i < r.logs.size(); i++) {
                        if (i > 0) d.append('\n');
                        d.append(r.logs.get(i));
                    }
                    if (r.rawBody.length() > 0) d.append("\n\n").append(r.rawBody);
                    TextView diag = Ui.tv(a, d.toString(), 11f, Ui.TEXT_HINT, false);
                    diag.setPadding(0, Ui.dp(a, 8), 0, 0);
                    pages.addView(diag);
                    return;
                }
                tip.setText(r.fromTimeline
                        ? "共 " + r.urls.size() + " 页（原版 PPT 不可用，当前是回放截图，清晰度略低）"
                        : "共 " + r.urls.size() + " 页");
                // 懒加载：30 页 PPT 截图每张几 MB，一进页全发请求会把带宽摊薄、
                // 解码排队，页多了必然又慢又容易失败。改成滚到哪加载到哪，
                // 向下预载一屏；已经出发的不重复。
                final int n = r.urls.size();
                final boolean[] started = new boolean[n];
                final Img.BitmapCb[] cbs = new Img.BitmapCb[n];
                for (int i = 0; i < n; i++) {
                    final int no = i + 1;
                    // FrameLayout 包一层：加载失败时图 GONE、占位文字 VISIBLE
                    android.widget.FrameLayout cell = new android.widget.FrameLayout(a);
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    clp.topMargin = Ui.dp(a, 8);
                    cell.setLayoutParams(clp);
                    final ImageView iv = new ImageView(a);
                    iv.setAdjustViewBounds(true);
                    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    iv.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    iv.setBackgroundColor(Ui.PAGE_BG);
                    cell.addView(iv);
                    final TextView err = Ui.tv(a, "第 " + no + " 页加载失败，点图重试",
                            12f, Ui.TEXT_HINT, false);
                    err.setGravity(android.view.Gravity.CENTER);
                    err.setPadding(0, Ui.dp(a, 24), 0, Ui.dp(a, 24));
                    err.setBackgroundColor(Ui.PAGE_BG);
                    err.setVisibility(View.GONE);
                    cell.addView(err);
                    pages.addView(cell);
                    cbs[i] = new Img.BitmapCb() {
                        @Override
                        public void ok(Bitmap bm) {
                            if (!iv.isAttachedToWindow()) return;
                            iv.setImageBitmap(bm);
                            iv.setBackgroundColor(0x00000000);
                            iv.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    Img.full(a, bm);
                                }
                            });
                            // 图进来高度变了，后面的页位置前移，顺手触发下一批
                            if (checkRef[0] != null) checkRef[0].run();
                        }

                        @Override
                        public void fail(String msg) {
                            if (!iv.isAttachedToWindow()) return;
                            iv.setVisibility(View.GONE);
                            err.setText("第 " + no + " 页加载失败（" + msg + "），点此重试");
                            err.setVisibility(View.VISIBLE);
                            err.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    err.setVisibility(View.GONE);
                                    iv.setVisibility(View.VISIBLE);
                                    Img.loadYkt(a, r.urls.get(no - 1), Ykt.BASE + "/", cbs[no - 1]);
                                }
                            });
                        }
                    };
                }

                // 可见性驱动：滚到哪加载到哪。用 ViewTreeObserver（API 1+，minSdk 21 安全）
                checkRef[0] = new Runnable() {
                    @Override
                    public void run() {
                        if (!pages.isAttachedToWindow()) return;
                        // cell 的 top 是相对 pages 的，pages 在 inner 里的偏移要补上
                        int base = 0;
                        android.view.ViewParent p = pages.getParent();
                        while (p instanceof View && p != inner) {
                            base += ((View) p).getTop();
                            p = p.getParent();
                        }
                        int y = sv.getScrollY();
                        int head = y - sv.getHeight();      // 往上留一屏
                        int tail = y + sv.getHeight() * 2;  // 往下预载一屏
                        for (int i = 0; i < n && i < pages.getChildCount(); i++) {
                            if (started[i]) continue;
                            View cell = pages.getChildAt(i);
                            int top = base + cell.getTop();
                            int bot = base + cell.getBottom();
                            if (bot >= head && top <= tail) {
                                started[i] = true;
                                Img.loadYkt(a, r.urls.get(i), Ykt.BASE + "/", cbs[i]);
                            }
                        }
                    }
                };
                sv.getViewTreeObserver().addOnScrollChangedListener(
                        new android.view.ViewTreeObserver.OnScrollChangedListener() {
                            @Override
                            public void onScrollChanged() {
                                checkRef[0].run();
                            }
                        });
                sv.post(checkRef[0]);   // 首屏（top 要等布局完才有值）
            }

            @Override
            public void fail(String msg) {
                if (!pages.isAttachedToWindow()) return;
                tip.setText("课件加载失败：" + msg + "（点这里重试）");
                tip.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        tip.setOnClickListener(null);
                        tip.setText("正在取课件…");
                        YktSlides.fetch(a, ids, cbRef[0]);
                    }
                });
            }
        });

        return sv;
    }

    // ================= 单节导出（已删，导出统一走列表页的批量导出） =================

    /** 文件名清洗：非法字符换 _，空白压一个，空回退，超 40 截断。 */
    static String safeName(String raw) {
        String s = raw == null ? "" : raw.replaceAll("[\\\\/:*?\"<>|]", "_")
                .replaceAll("\\s+", " ").trim();
        if (s.length() == 0) return "课件";
        return s.length() > 40 ? s.substring(0, 40) : s;
    }

    /** 逐页进度回调（页码粒度，让「导出中」动起来，用户知道没卡死）。 */
    interface PageCb {
        void page(int done, int total);
    }

    /**
     * 逐页下载→画页→recycle，串行流式写出，内存里永远只解码一张图。
     * 下载预取 3 路：画当前页时后面 2~3 页已经在并行下载，网络不再是串行瓶颈——
     * 之前是「下一页 → 等下载完 → 画 → 再下一页」，一页干等一页，几十页就要等几分钟。
     */
    static String doExport(Activity a, File dir, String fileName,
                           List<String> urls, List<Integer> failed, final PageCb pcb) {
        final java.util.concurrent.ExecutorService dl =
                java.util.concurrent.Executors.newFixedThreadPool(3);
        final java.util.Map<Integer, java.util.concurrent.Future<byte[]>> jobs =
                new java.util.LinkedHashMap<Integer, java.util.concurrent.Future<byte[]>>();
        PdfDocument doc = new PdfDocument();
        try {
            int submitted = 0;
            for (int i = 0; i < urls.size(); i++) {
                if (pcb != null) {
                    final int dn = i;
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            pcb.page(dn, urls.size());
                        }
                    });
                }
                // 补满预取窗口
                while (submitted < urls.size() && jobs.size() < 3) {
                    final String u = urls.get(submitted);
                    jobs.put(Integer.valueOf(submitted), dl.submit(
                            new java.util.concurrent.Callable<byte[]>() {
                                @Override
                                public byte[] call() throws Exception {
                                    return Img.download(u, Ykt.BASE + "/");
                                }
                            }));
                    submitted++;
                }
                byte[] data;
                try {
                    data = jobs.remove(Integer.valueOf(i)).get();
                } catch (Exception e) {
                    failed.add(i + 1);
                    continue;
                }
                Bitmap bm;
                try {
                    bm = decodeBytes(data);
                } catch (Exception e) {
                    failed.add(i + 1);
                    continue;
                }
                if (bm == null) {
                    failed.add(i + 1);
                    continue;
                }
                int w = bm.getWidth();
                int h = bm.getHeight();
                double scale = (w > 0 && h > 0) ? 842.0 / Math.max(w, h) : 0;
                int pw = scale > 0 ? (int) (w * scale) : 842;
                int ph = scale > 0 ? (int) (h * scale) : 595;
                PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                        Math.max(pw, 1), Math.max(ph, 1), i + 1).create();
                PdfDocument.Page page = doc.startPage(info);
                if (scale > 0) {
                    page.getCanvas().drawBitmap(bm, null,
                            new RectF(0, 0, pw, ph), null);
                } else {
                    page.getCanvas().drawBitmap(bm, 0, 0, null);
                }
                Paint p = new Paint();
                p.setTextSize(8);
                p.setARGB(255, 150, 150, 150);
                page.getCanvas().drawText(String.valueOf(i + 1), pw - 20, ph - 6, p);
                doc.finishPage(page);
                bm.recycle();
            }
            if (doc.getPages().size() == 0) {
                return "一页都没下载成功";
            }
            File f = new File(dir, fileName);
            FileOutputStream out = new FileOutputStream(f);
            doc.writeTo(out);
            out.close();
            return null;
        } catch (Exception e) {
            return e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : "：" + e.getMessage());
        } finally {
            dl.shutdownNow();
            doc.close();
        }
    }

    /**
     * 解码：宽度 2048px 封顶——PDF 版面 842pt，2 倍超采样已足够清晰，
     * 解码时间和内存都省一大半。内存不够时再按 1/2 逐级降采样重试
     * （OutOfMemoryError 是 Error 不是 Exception，之前没人接住，后台线程会无声死掉）。
     */
    private static Bitmap decodeBytes(byte[] data) throws Exception {
        BitmapFactory.Options o0 = new BitmapFactory.Options();
        o0.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, o0);
        if (o0.outWidth <= 0) throw new IOException("返回的不是图片");
        int sample = 1;
        while (o0.outWidth / (sample * 2) >= 2048) sample *= 2;
        while (true) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = sample;
                Bitmap bm = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                if (bm != null) return bm;
                throw new IOException("解码失败");
            } catch (OutOfMemoryError e) {
                sample *= 2;
                if (sample > 16) throw new IOException("图片太大，内存不够解码");
            }
        }
    }

    /**
     * 把 PDF 复制一份到公共「下载/哈威工具箱课件/<课程名>/」。
     * 走 MediaStore（API 29+，应用自己的文件不需要任何权限），文件管理器直接能看到；
     * 复制失败也不影响导出本身——私有目录里还有一份，分享面板照样能拿出来。
     */
    static String saveToDownloads(Activity a, File pdf, String course) {
        try {
            android.content.ContentResolver cr = a.getContentResolver();
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, pdf.getName());
            cv.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                cv.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS
                                + "/哈威工具箱课件/" + safeName(course));
            }
            android.net.Uri uri = cr.insert(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return null;
            java.io.OutputStream os = cr.openOutputStream(uri);
            FileInputStream in = new FileInputStream(pdf);
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) os.write(buf, 0, r);
            in.close();
            os.close();
            return "下载/哈威工具箱课件/" + safeName(course) + "/" + pdf.getName();
        } catch (Throwable t) {
            return null;
        }
    }

    // ================= 分享 =================

    private static void shareOne(final Activity a, final File f, final String title) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                            a, "dev.jumaoqaq.toolbox.app.fileprovider", f);
                    Intent it = new Intent(Intent.ACTION_SEND);
                    it.setType(f.getName().endsWith(".zip")
                            ? "application/zip" : "application/pdf");
                    it.putExtra(Intent.EXTRA_STREAM, uri);
                    it.putExtra(Intent.EXTRA_SUBJECT, title);
                    it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    a.startActivity(Intent.createChooser(it, "分享课件 PDF"));
                } catch (Exception e) {
                    Ui.toast(a, "没有应用能接收分享；PDF 原件在手机「下载/哈威工具箱课件」目录里");
                }
            }
        });
    }

    private static void shareMany(final Activity a, final List<File> files, final String title) {
        a.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (files.size() == 1) {
                    shareOne(a, files.get(0), title);
                    return;
                }
                // 只留一个动作：整批 PDF 打包成一个 zip，微信/QQ 选一次聊天、
                // 点一次发送即完成——不打包就直接「取消」
                new android.app.AlertDialog.Builder(a)
                        .setTitle("分享 " + files.size() + " 个 PDF")
                        .setPositiveButton("打包成 zip 发送",
                                new android.content.DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(android.content.DialogInterface d, int w) {
                                        Ui.toast(a, "打包中…");
                                        new Thread(new Runnable() {
                                            @Override
                                            public void run() {
                                                try {
                                                    final File zip = zipFiles(a, files, title);
                                                    a.runOnUiThread(new Runnable() {
                                                        @Override
                                                        public void run() {
                                                            shareOne(a, zip, zip.getName());
                                                        }
                                                    });
                                                } catch (final Throwable t) {
                                                    a.runOnUiThread(new Runnable() {
                                                        @Override
                                                        public void run() {
                                                            Ui.toast(a, "打包失败：" + t.getClass()
                                                                    .getSimpleName());
                                                        }
                                                    });
                                                }
                                            }
                                        }).start();
                                    }
                                })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
    }

    /** 整批 PDF 打包成一个 zip（微信/QQ 单文件分享都能收 zip，实现真·一键发送）。 */
    private static File zipFiles(Activity a, List<File> files, String title) throws IOException {
        File dir = files.get(0).getParentFile();
        File zip = new File(dir, safeName(title) + "_课件.zip");
        if (zip.exists()) zip.delete();
        FileOutputStream fo = new FileOutputStream(zip);
        ZipOutputStream zo = new ZipOutputStream(fo);
        try {
            byte[] buf = new byte[8192];
            for (int i = 0; i < files.size(); i++) {
                FileInputStream in = new FileInputStream(files.get(i));
                try {
                    zo.putNextEntry(new ZipEntry(files.get(i).getName()));
                    int n;
                    while ((n = in.read(buf)) > 0) zo.write(buf, 0, n);
                    zo.closeEntry();
                } finally {
                    in.close();
                }
            }
        } finally {
            zo.close();
        }
        return zip;
    }
}
