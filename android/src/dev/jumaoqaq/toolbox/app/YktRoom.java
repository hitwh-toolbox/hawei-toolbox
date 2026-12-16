package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 课中课堂页：跟着老师翻页 + 时间线 + 当场答题。
 *
 * <p>两条通道各管一头：HTTP 负责签到/取课件/交答案（Bearer 头），
 * WebSocket 负责「老师现在翻到第几页、发了哪道题、什么时候下课」。
 * 只靠轮询是跟不上翻页的，只靠 WS 又拿不到课件图片地址，所以必须都通。</p>
 *
 * <p>页码有两套：{@link #teacherIdx} 是老师进度，{@link #myIdx} 是学生自己
 * 翻到的位置。WS 给的 si 是 1 起，这里是 0 起，换算只在 {@link #onSlideSignal}
 * 一处做，别在别处再减一次。</p>
 */
public class YktRoom {

    public static void begin(final Activity a, final MainActivity host, final YktClass.Live live) {
        // 这堂课已经签过（凭证在内存或私有存储里）就直接回课堂，不再问、不再扫。
        YktClass.Tok saved = YktClass.tok(a, live.lessonId);
        if (saved != null) {
            openWithTok(a, host, live, saved);
            return;
        }
        // 点「正在上课」的课堂直接自动进，不再弹「扫码 / 直接进」选择框。
        // 动态码课堂由服务端拦下（50070 / 51203），提示去微信扫码后留在列表页。
        direct(a, host, live);
    }

    /** 在「正在上课」列表上先问怎么进；tok 为 null 表示还没签到、类型未知。 */
    static void choose(final Activity a, final MainActivity host, final YktClass.Live live,
                       final YktClass.Tok tok) {
        LinearLayout body = Ui.column(a);
        TextView tip = Ui.tv(a, "扫码签到，或者不扫码直接进课堂。"
                + "如果老师开了动态二维码，直接进会被要求扫码。", 13f, Ui.TEXT_SUB, false);
        tip.setLineSpacing(Ui.dp(a, 4), 1f);
        body.addView(tip);
        Ui.fancyDialog(a, "这堂课怎么进？", body,
                new String[]{"扫码签到", "直接进课堂"}, new int[]{0, 0},
                new View.OnClickListener[]{
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                openScan(a, host, live, "扫老师屏幕上的二维码签到。", true);
                            }
                        },
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                if (tok != null) openWithTok(a, host, live, tok);
                                else direct(a, host, live);
                            }
                        }
                });
    }

    /** 自动换课堂凭证；动态码课堂会被服务端挡回来，提示微信扫码后留在列表页。 */
    static void direct(final Activity a, final MainActivity host, final YktClass.Live live) {
        final android.app.Dialog wait = Ui.fancyDialog(a, "进课堂",
                Ui.tv(a, "正在进课堂…", 14f, Ui.TEXT_SUB, false),
                new String[]{"取消"}, new int[]{0},
                new View.OnClickListener[]{new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                    }
                }});
        wait.setCancelable(true);
        YktClass.checkin(a, live.lessonId, new YktClass.CheckCb() {
            @Override
            public void done(int code, String b, String lt) {
                if (!wait.isShowing()) return;
                wait.dismiss();
                if (code == 0 && b.length() > 0 && lt.length() > 0) {
                    openWithTok(a, host, live, new YktClass.Tok(b, lt, live.lessonId));
                    return;
                }
                if (code == 50070 || code == 51203) {
                    Ui.fancyDialog(a, "请前往微信扫码",
                            Ui.tv(a, "老师开了动态二维码签到，请前往微信扫码进入课堂；扫码后回到「正在上课」页面重新进入。",
                                    13f, Ui.TEXT_SUB, false),
                            new String[]{"知道了"}, new int[]{0},
                            new View.OnClickListener[]{null});
                    return;
                }
                error(a, host, live, "签到没成功（返回码 " + code + "）。"
                        + "可能是老师还没开始，或者这堂课不让旁听。");
            }

            @Override
            public void fail(String msg) {
                if (!wait.isShowing()) return;
                wait.dismiss();
                error(a, host, live, msg);
            }
        });
    }

    /** 动态码课堂：直接进被拒，只能扫老师屏幕上那一帧。 */
    static void forceScan(final Activity a, final MainActivity host, final YktClass.Live live) {
        Ui.fancyDialog(a, "这堂课只能扫码",
                Ui.tv(a, "老师开了动态二维码签到，直接进不去。扫一下老师屏幕上的码。",
                        13f, Ui.TEXT_SUB, false),
                new String[]{"取消", "去扫码"}, new int[]{0, 1},
                new View.OnClickListener[]{
                        null,
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                openScan(a, host, live,
                                        "这堂课是动态二维码签到，扫一下老师屏幕上的码。", false);
                            }
                        }
                });
    }

    static void error(final Activity a, final MainActivity host, final YktClass.Live live,
                      String msg) {
        Ui.fancyDialog(a, "没进去课堂",
                Ui.tv(a, msg, 13f, Ui.TEXT_SUB, false),
                new String[]{"知道了", "再试一次"}, new int[]{0, 1},
                new View.OnClickListener[]{
                        null,
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                begin(a, host, live);
                            }
                        }
                });
    }

    static MainActivity.Page page(Room room, YktClass.Live live) {
        MainActivity.Page p = new MainActivity.Page(room.root, live.title(), true);
        p.rightLabel = "时间线";
        p.right = new Runnable() {
            @Override
            public void run() {
                // 还没进课堂时舞台没挂上，时间线没内容可看
                if (room.stage.getParent() == room.root) room.showTimeline();
            }
        };
        return p;
    }

    static void openWithTok(Activity a, MainActivity host, YktClass.Live live, YktClass.Tok tok) {
        Room room = new Room(a, host, live, false);
        host.push(page(room, live));
        room.enter(tok);
    }

    static void openScan(Activity a, MainActivity host, YktClass.Live live,
                         String why, boolean fromChoice) {
        Room room = new Room(a, host, live, false);
        host.push(page(room, live));
        room.showScan(why, fromChoice);
    }

    // ================= 页面 =================

    static class Room {
        final Activity a;
        final MainActivity host;
        final YktClass.Live live;
        final LinearLayout root;

        final FrameLayout stage;
        final ImageView img;
        final TextView stageMsg;
        final TextView pageTxt;
        final TextView stateTxt;
        final TextView followBtn;
        final LinearLayout panel;
        final ScrollView panelScroll;

        final Handler h = new Handler(Looper.getMainLooper());

        String bearer = "";
        String lessonId;
        String presId = "";
        String presTitle = "";
        final List<Slide> slides = new ArrayList<Slide>();
        int teacherIdx = -1;
        int myIdx = 0;
        boolean follow = true;
        int loadSeq = 0;

        final Set<String> unlocked = new HashSet<String>();
        final Map<String, String> answers = new HashMap<String, String>();
        final List<Ev> timeline = new ArrayList<Ev>();

        int cdLeft = -1;
        boolean expired = false;
        String panelKey = "";
        /** 题目卡片上那枚「交答案」，交成功后要把它按掉，免得反复点。 */
        TextView submitBtn;
        /** 这份课件里哪些页有题、发没发：整份题目一览。 */
        LinearLayout qStrip, qList;
        ScrollView qScroll;
        TextView qSum, qArrow;
        boolean qOpen = false;
        /** 这次上课里已经交过的题（服务端不回历史提交状态，只能记在本进程里）。 */
        final Set<String> answered = new HashSet<String>();

        boolean failed = false;
        boolean connecting = false;
        /** 静态码课堂已经签到成功、还没进课堂时的凭证：扫码页「返回重选」要用。 */
        YktClass.Tok pendingTok;

        final YktQr.Cb scanCb = new YktQr.Cb() {
            @Override
            public void ok(String text) {
                onScanned(text);
            }

            @Override
            public void fail(String msg) {
                if (isAlive()) Ui.toast(a, msg);
            }
        };

        final Map<Integer, Bitmap> cache = new LinkedHashMap<Integer, Bitmap>(8, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Integer, Bitmap> e) {
                return size() > 6;
            }
        };
        final Set<Integer> loading = new HashSet<Integer>();

        Room(Activity a, MainActivity host, YktClass.Live live) {
            this(a, host, live, true);
        }

        Room(Activity a, MainActivity host, YktClass.Live live, boolean withGate) {
            this.a = a;
            this.host = host;
            this.live = live;
            this.lessonId = live.lessonId;

            root = Ui.column(a);
            root.setBackgroundColor(Ui.PAGE_BG);

            // ---- 顶部状态条 ----
            LinearLayout bar = Ui.row(a);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 8),
                    Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 6));
            stateTxt = Ui.tv(a, "正在进入课堂…", 12.5f, Ui.TEXT_SUB, false);
            stateTxt.setSingleLine(true);
            stateTxt.setEllipsize(android.text.TextUtils.TruncateAt.END);
            bar.addView(stateTxt, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            followBtn = Ui.tv(a, "跟随老师", 12f, Ui.BRAND, true);
            followBtn.setPadding(Ui.dp(a, 10), Ui.dp(a, 4), Ui.dp(a, 10), Ui.dp(a, 4));
            followBtn.setBackground(Ui.shape(Ui.BRAND_SOFT, 99, a));
            followBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    follow = true;
                    if (teacherIdx >= 0) myIdx = teacherIdx;
                    renderSlide();
                    refreshPanel(true);
                }
            });
            bar.addView(followBtn);
            root.addView(bar);

            // ---- 课件舞台：16:9 黑底 ----
            int w = a.getResources().getDisplayMetrics().widthPixels;
            int hh = Math.max(Ui.dp(a, 150), w * 9 / 16);
            stage = new FrameLayout(a);
            stage.setBackgroundColor(0xFF14161A);
            root.addView(stage, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, hh));

            img = new ImageView(a);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            stage.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            stageMsg = Ui.tv(a, "等老师这边开始放映…", 13f, 0xFFB9C2CE, false);
            stageMsg.setGravity(Gravity.CENTER);
            stageMsg.setPadding(Ui.dp(a, 24), Ui.dp(a, 12), Ui.dp(a, 24), Ui.dp(a, 12));
            stage.addView(stageMsg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER));

            pageTxt = Ui.tv(a, "", 11.5f, 0xFFE6EAF0, false);
            pageTxt.setPadding(Ui.dp(a, 8), Ui.dp(a, 3), Ui.dp(a, 8), Ui.dp(a, 3));
            pageTxt.setBackground(Ui.shape(0x99000000, 99, a));
            FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.END);
            plp.rightMargin = Ui.dp(a, 8);
            plp.bottomMargin = Ui.dp(a, 8);
            stage.addView(pageTxt, plp);

            // ---- 翻页控制 ----
            LinearLayout ctrl = Ui.row(a);
            ctrl.setGravity(Gravity.CENTER_VERTICAL);
            ctrl.setPadding(Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 8),
                    Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 4));

            TextView prev = navBtn("上一页");
            prev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    go(-1);
                }
            });
            ctrl.addView(prev, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView timelineBtn = navBtn("时间线");
            timelineBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showTimeline();
                }
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = Ui.dp(a, 8);
            tlp.rightMargin = Ui.dp(a, 8);
            ctrl.addView(timelineBtn, tlp);

            TextView next = navBtn("下一页");
            next.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    go(1);
                }
            });
            ctrl.addView(next, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            root.addView(ctrl);

            // ---- 题目一览：这份课件哪几页有题、发没发、交没交 ----
            qStrip = Ui.column(a);
            qStrip.setPadding(Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 2),
                    Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 2));

            LinearLayout qHeadRow = Ui.row(a);
            qHeadRow.setGravity(Gravity.CENTER_VERTICAL);
            qHeadRow.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
            qHeadRow.setBackground(Ui.shape(Ui.CARD_BG, 10, a));
            Tokens.ripple(qHeadRow);

            qHeadRow.addView(Ui.tv(a, "题目一览", 13f, Ui.TEXT_MAIN, true));

            qSum = Ui.tv(a, "等课件加载…", 11.5f, Ui.TEXT_HINT, false);
            LinearLayout.LayoutParams qslp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            qslp.leftMargin = Ui.dp(a, 8);
            qHeadRow.addView(qSum, qslp);

            qArrow = Ui.tv(a, "展开", 12f, Ui.BRAND, true);
            qHeadRow.addView(qArrow);
            qStrip.addView(qHeadRow);

            qList = Ui.column(a);
            qList.setPadding(0, Ui.dp(a, 2), 0, Ui.dp(a, 2));
            qScroll = new ScrollView(a);
            qScroll.addView(qList);
            qScroll.setVisibility(View.GONE);
            LinearLayout.LayoutParams qllp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0);
            qllp.topMargin = Ui.dp(a, 4);
            qStrip.addView(qScroll, qllp);

            qHeadRow.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setQOpen(!qOpen);
                }
            });
            root.addView(qStrip);

            // ---- 题目区（剩下的空间都给它，能滚） ----
            panel = Ui.column(a);
            panel.setPadding(Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 4),
                    Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 16));
            panelScroll = new ScrollView(a);
            panelScroll.setFillViewport(true);
            panelScroll.addView(panel);
            root.addView(panelScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            // 页面被压栈/退出 → 断 WS、停计时器，别在后台白耗电
            root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    h.removeCallbacksAndMessages(null);
                    YktWeb.wsSend(a, "{\"op\":\"leavelesson\",\"lessonid\":\""
                            + YktClass.esc(lessonId) + "\"}");
                    YktWeb.wsClose(a);
                }
            });

            // 只有直接 new Room（老路径）才铺选择页；从列表选完进来时 withGate=false，
            // 课堂页直接搭好，由 enter()/showScan() 接管
            if (withGate) showGate("正在确认这堂课怎么进…", null);
        }

        private TextView navBtn(String text) {
            TextView t = Ui.tv(a, text, 13.5f, Ui.TEXT_MAIN, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(a, 11), 0, Ui.dp(a, 11));
            t.setBackground(Ui.shape(Ui.CARD_BG, 10, a));
            return t;
        }

        // ================= 题目一览 =================

        void setQOpen(boolean open) {
            qOpen = open;
            if (qArrow != null) qArrow.setText(open ? "收起" : "展开");
            if (qScroll != null) qScroll.setVisibility(open ? View.VISIBLE : View.GONE);
            if (open) refreshQList();
        }

        /** 重建题目一览；折叠着也刷摘要，让「已发 / 未发」随时是最新的。 */
        void refreshQList() {
            if (qList == null || qSum == null) return;
            List<Integer> idxs = new ArrayList<Integer>();
            for (int i = 0; i < slides.size(); i++) {
                if (slides.get(i).problem != null) idxs.add(i);
            }
            int total = idxs.size(), pub = 0, done = 0;
            for (int k = 0; k < total; k++) {
                Map<String, Object> p = slides.get(idxs.get(k)).problem;
                String pid = Net.Json.str(p, "problemId", "");
                if (unlocked.contains(pid)) pub++;
                if (answered.contains(pid)) done++;
            }
            if (slides.isEmpty()) {
                qSum.setText("等课件加载…");
            } else if (total == 0) {
                qSum.setText("这份课件里没有题目");
            } else {
                qSum.setText("共 " + total + " 道 · 已发 " + pub + " · 未发 " + (total - pub)
                        + (done > 0 ? " · 已交 " + done : ""));
            }

            qList.removeAllViews();
            if (!qOpen) return;

            int rows = 0;
            for (int k = 0; k < total; k++) {
                final int idx = idxs.get(k);
                Map<String, Object> p = slides.get(idx).problem;
                int type = (int) Net.Json.num(p, "problemType", 1);
                double score = Net.Json.num(p, "score", 0);

                LinearLayout row = Ui.row(a);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
                row.setClickable(true);
                Tokens.ripple(row);
                if (idx == myIdx) row.setBackground(Ui.shape(Ui.BRAND_SOFT, 8, a));

                LinearLayout mid = Ui.column(a);
                mid.setLayoutParams(new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView title = Ui.tv(a, plain(Net.Json.str(p, "body", "")), 12.5f,
                        Ui.TEXT_MAIN, false);
                title.setMaxLines(1);
                title.setEllipsize(TextUtils.TruncateAt.END);
                mid.addView(title);

                String sub = "第 " + (idx + 1) + " 页 · " + typeLabel(type)
                        + (score > 0 ? " · " + (int) (score / 100) + " 分" : "");
                TextView subTv = Ui.tv(a, sub, 11f, Ui.TEXT_HINT, false);
                subTv.setPadding(0, Ui.dp(a, 2), 0, 0);
                mid.addView(subTv);
                row.addView(mid);

                TextView tag = qTag(qState(p));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.leftMargin = Ui.dp(a, 8);
                row.addView(tag, tlp);

                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        jumpTo(idx);
                    }
                });
                qList.addView(row);
                rows++;
                if (k < total - 1) qList.addView(Ui.divider(a));
            }

            // 行数多了给它自己的滚动区，别把课件挤没
            ViewGroup.LayoutParams lp = qScroll.getLayoutParams();
            lp.height = Math.min(Math.max(rows, 1) * Ui.dp(a, 52), Ui.dp(a, 218));
            qScroll.setLayoutParams(lp);
        }

        TextView qTag(String st) {
            if ("done".equals(st)) return Ui.tag(a, "已交", 0xFFE8F6EE, Ui.OK);
            if ("unpub".equals(st)) return Ui.tag(a, "未发布", 0xFFF1F3F6, Ui.TEXT_HINT);
            if ("over".equals(st)) return Ui.tag(a, "已截止", 0xFFFDF0E6, 0xFFB26A00);
            return Ui.tag(a, "可作答", Ui.BRAND_SOFT, Ui.BRAND);
        }

        /** 一道题现在的状态：已交 / 未发布 / 已截止 / 可作答。 */
        String qState(Map<String, Object> p) {
            String pid = Net.Json.str(p, "problemId", "");
            if (answered.contains(pid)) return "done";
            if (!unlocked.contains(pid)) return "unpub";
            long dt = Net.Json.lng(p, "dt", 0);
            int limit = (int) Net.Json.num(p, "limit", 0);
            if (dt > 0 && limit > 0 && System.currentTimeMillis() > dt + limit * 1000L) {
                return "over";
            }
            return "open";
        }

        /** 题面可能是 HTML，列表里只留一行纯文字。 */
        String plain(String html) {
            if (html == null) return "";
            String s = html.replaceAll("<[^>]+>", " ")
                    .replace("&nbsp;", " ").replace("&amp;", "&")
                    .replace("&lt;", "<").replace("&gt;", ">");
            s = s.replaceAll("\\s+", " ").trim();
            if (s.length() > 46) s = s.substring(0, 46) + "…";
            return s;
        }

        void jumpTo(int idx) {
            if (idx < 0 || idx >= slides.size()) return;
            myIdx = idx;
            follow = teacherIdx == idx;
            renderSlide();
            refreshPanel(true);
            setQOpen(false);
        }

        // ================= 进入 =================

        void start() {
            if (!Ykt.logged(a)) {
                failPage("登录过期了", "雨课堂登录态没了，退回课程页重新登录一下。", "知道了", new Runnable() {
                    @Override
                    public void run() {
                        host.pop();
                    }
                });
                return;
            }
            probe();
        }

        /**
         * 先问签到接口这堂课怎么进，再决定界面：
         * 回 0 → 静态码 / 邀请码课堂，弹「扫码签到 / 直接进课堂」；
         * 回 50070 / 51203 → 动态码课堂，直接进扫码页，不给「直接进」。
         */
        void probe() {
            showGate("正在确认这堂课怎么进…", null);
            YktClass.checkin(a, lessonId, new YktClass.CheckCb() {
                @Override
                public void done(int code, String b, String lt) {
                    if (!root.isAttachedToWindow()) return;
                    if (code == 0 && b.length() > 0 && lt.length() > 0) {
                        showStaticChoice(new YktClass.Tok(b, lt, lessonId));
                        return;
                    }
                    if (code == 50070) {
                        showScan("这堂课是动态二维码签到，扫一下老师屏幕上的码。");
                        return;
                    }
                    if (code == 51203) {
                        showScan("刚才那个二维码已经过期了，扫老师屏幕上最新的一帧。");
                        return;
                    }
                    failPage("没进去课堂", "签到没成功（返回码 " + code + "）。"
                            + "可能是老师还没开始，或者这堂课不让旁听。", "再试一次", new Runnable() {
                        @Override
                        public void run() {
                            start();
                        }
                    });
                }

                @Override
                public void fail(String msg) {
                    if (!root.isAttachedToWindow()) return;
                    failPage("没进去课堂", msg, "再试一次", new Runnable() {
                        @Override
                        public void run() {
                            start();
                        }
                    });
                }
            });
        }

        /**
         * 进课堂前的选择页：整页只有「怎么进」，底下不铺课堂界面。
         * 这样点开课堂不可能看起来像已经进去了，必须点一个选项才往下走。
         */
        void showGate(String msg, final YktClass.Tok tok) {
            root.removeAllViews();
            root.setBackgroundColor(Ui.PAGE_BG);

            LinearLayout top = Ui.row(a);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.setPadding(Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 8),
                    Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 6));
            TextView back = Ui.tv(a, "← 返回", 14f, Ui.TEXT_SUB, false);
            back.setPadding(Ui.dp(a, 8), Ui.dp(a, 8), Ui.dp(a, 8), Ui.dp(a, 8));
            back.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.pop();
                }
            });
            top.addView(back);
            TextView head = Ui.tv(a, "进课堂", 16f, Ui.TEXT_MAIN, true);
            head.setGravity(Gravity.CENTER);
            top.addView(head, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            // 右边留一个和「返回」等宽的占位，标题才真居中
            TextView spacer = Ui.tv(a, "返回", 14f, 0x00000000, false);
            spacer.setPadding(Ui.dp(a, 8), Ui.dp(a, 8), Ui.dp(a, 8), Ui.dp(a, 8));
            top.addView(spacer);
            root.addView(top);

            LinearLayout page = Ui.column(a);
            page.setPadding(Ui.dp(a, 22), Ui.dp(a, 10), Ui.dp(a, 22), Ui.dp(a, 22));
            page.setGravity(Gravity.CENTER_HORIZONTAL);

            page.addView(Ui.iconBox(a, R.drawable.ic_qr, 64, Ui.BRAND_SOFT, 18));

            TextView title = Ui.tv(a, "这堂课怎么进？", 19f, Ui.TEXT_MAIN, true);
            title.setPadding(0, Ui.dp(a, 14), 0, 0);
            page.addView(title);

            TextView sub = Ui.tv(a, msg, 13f, Ui.TEXT_SUB, false);
            sub.setGravity(Gravity.CENTER);
            sub.setLineSpacing(Ui.dp(a, 4), 1f);
            sub.setPadding(Ui.dp(a, 6), Ui.dp(a, 8), Ui.dp(a, 6), 0);
            page.addView(sub);

            if (tok != null) {
                LinearLayout scan = optionCard("扫码签到",
                        "扫老师屏幕上的静态二维码，签到成功再进课堂", "扫码");
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = Ui.dp(a, 22);
                page.addView(scan, slp);
                scan.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        showScan("扫老师屏幕上的二维码签到。", true);
                    }
                });

                LinearLayout direct = optionCard("直接进课堂",
                        "不扫码，直接进去听课", "进入");
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dlp.topMargin = Ui.dp(a, 10);
                page.addView(direct, dlp);
                direct.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        enter(tok);
                    }
                });
            }

            root.addView(page, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        /** 选择页上的一张选项卡：左边标签，中间标题+说明，右边箭头，两张完全同级。 */
        LinearLayout optionCard(String title, String sub, String badge) {
            LinearLayout card = Ui.row(a);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(Ui.dp(a, 16), Ui.dp(a, 14), Ui.dp(a, 16), Ui.dp(a, 14));
            card.setBackground(Ui.stroke(Ui.CARD_BG, 14, Ui.BORDER, 1f, a));
            Tokens.ripple(card);

            TextView b = Ui.tv(a, badge, 12f, Ui.BRAND, true);
            b.setPadding(Ui.dp(a, 10), Ui.dp(a, 5), Ui.dp(a, 10), Ui.dp(a, 5));
            b.setBackground(Ui.shape(Ui.BRAND_SOFT, 99, a));
            card.addView(b);

            LinearLayout mid = Ui.column(a);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            mlp.leftMargin = Ui.dp(a, 12);
            mid.addView(Ui.tv(a, title, 15f, Ui.TEXT_MAIN, true));
            TextView s = Ui.tv(a, sub, 12f, Ui.TEXT_SUB, false);
            s.setPadding(0, Ui.dp(a, 3), 0, 0);
            mid.addView(s);
            card.addView(mid, mlp);

            card.addView(Ui.tv(a, "›", 22f, Ui.TEXT_HINT, false));
            return card;
        }

        /** 不是动态码课堂：必须先选「扫码签到」还是「直接进课堂」。 */
        void showStaticChoice(final YktClass.Tok t) {
            pendingTok = t;
            showGate("签到接口说这堂课不是动态码。你可以扫老师屏幕上的二维码签到，"
                    + "也可以直接进课堂。", t);
        }

        /** 动态二维码课堂：必须真扫老师屏幕上那一帧，本地不猜、不复用旧码。 */
        void showScan(String why) {
            showScan(why, false);
        }

        /**
         * @param fromChoice 从「进课堂」选择页进来的扫码页：给一个「返回重选」的退路；
         *                   动态码被签到接口拦进来的（false）只能扫。
         */
        void showScan(String why, final boolean fromChoice) {
            root.removeAllViews();

            LinearLayout box = Ui.column(a);
            box.setPadding(Ui.dp(a, 22), Ui.dp(a, 26), Ui.dp(a, 22), Ui.dp(a, 22));
            box.setGravity(Gravity.CENTER_HORIZONTAL);

            box.addView(Ui.iconBox(a, R.drawable.ic_qr, 64, Ui.BRAND_SOFT, 18));

            TextView t = Ui.tv(a, "扫一下老师的二维码", 18f, Ui.TEXT_MAIN, true);
            t.setPadding(0, Ui.dp(a, 14), 0, 0);
            box.addView(t);

            TextView s = Ui.tv(a, why, 13f, Ui.TEXT_SUB, false);
            s.setGravity(Gravity.CENTER);
            s.setLineSpacing(Ui.dp(a, 4), 1f);
            s.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10), 0);
            box.addView(s);

            TextView one = Ui.button(a, "拍二维码", Ui.BRAND);
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            olp.topMargin = Ui.dp(a, 22);
            box.addView(one, olp);
            one.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    YktQr.capture(a, scanCb);
                }
            });

            TextView two = Ui.buttonSoft(a, "从相册选");
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = Ui.dp(a, 10);
            box.addView(two, tlp);
            two.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    YktQr.gallery(a, scanCb);
                }
            });

            if (fromChoice) {
                TextView back = Ui.buttonSoft(a, "返回，换一种方式");
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = Ui.dp(a, 10);
                box.addView(back, slp);
                back.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        // 回「正在上课」列表，想换方式重新点课；不在课堂页里二次选择
                        host.pop();
                    }
                });
            }

            TextView tip = Ui.hint(a, fromChoice
                    ? "拍的时候把整块二维码摆正在画面里，别拍虚。静态码一般不动，拍清楚就能认。"
                    : "拍的时候把整块二维码摆正在画面里，别拍虚。"
                    + "二维码会每几秒换一次，交的时候会自动用最新这一张。");
            tip.setPadding(0, Ui.dp(a, 18), 0, 0);
            box.addView(tip);

            root.addView(box);
            root.addView(Ui.space(a, 10));
        }

        /** 扫到码之后：换 lessonId → 比对 → 再签到。 */
        void onScanned(String text) {
            final String raw = text == null ? "" : text.trim();
            if (raw.length() == 0) return;
            // 先不打自己的域名过滤：静态码各校格式不一样，交给 /app/scan 判；
            // 解出来的原文打到日志里，认不出时好对照
            android.util.Log.i("YktQr", "scan text=" + raw);
            stageMsg.setText("正在验码…");
            stateTxt.setText("正在验码…");
            YktClass.scan(a, raw, new YktClass.Cb() {
                @Override
                public void ok(Object json) {
                    Map<String, Object> m = Net.Json.obj(json);
                    int code = (int) Net.Json.num(m, "code", -1);
                    String got = YktClass.parseScan(m);
                    if (code != 0 || got.length() == 0) {
                        if (code == 51203) {
                            Ui.toast(a, "这个码过期了，扫老师屏幕上最新的一帧");
                        } else if (code == 51201) {
                            Ui.toast(a, "这个码不合规范，重新拍老师屏幕上的那一帧");
                        } else {
                            Ui.toast(a, "这个码没认出来（" + code + "），再扫一次");
                        }
                        return;
                    }
                    if (!got.equals(lessonId)) {
                        Ui.toast(a, "这个二维码不属于当前课堂");
                        return;
                    }
                    // 扫码换出来的 lessonId 就是当前这堂课的，接着正常签到
                    YktClass.checkin(a, got, new YktClass.CheckCb() {
                        @Override
                        public void done(int code2, String b, String lt) {
                            if (!root.isAttachedToWindow()) return;
                            if (code2 == 0 && b.length() > 0 && lt.length() > 0) {
                                enter(new YktClass.Tok(b, lt, lessonId));
                            } else if (code2 == 51203) {
                                Ui.toast(a, "这个码又过期了，扫最新那一帧");
                            } else {
                                Ui.toast(a, "签到没成功（" + code2 + "）");
                            }
                        }

                        @Override
                        public void fail(String msg) {
                            if (!root.isAttachedToWindow()) return;
                            Ui.toast(a, msg);
                        }
                    });
                }

                @Override
                public void fail(String msg) {
                    if (!root.isAttachedToWindow()) return;
                    Ui.toast(a, msg);
                }
            });
        }

        void enter(YktClass.Tok t) {
            bearer = t.bearer;
            lessonId = t.lessonId;
            pendingTok = null;
            rebuildMain();
            stateTxt.setText("已进课堂，正在连课堂频道…");
            stageMsg.setText("等老师这边开始放映…");
            pageTxt.setVisibility(View.GONE);
            refreshPanel(true);
            connect();
        }

        void connect() {
            if (connecting) return;
            connecting = true;
            YktClass.Tok t = YktClass.tok(a, lessonId);
            if (t == null) {
                connecting = false;
                failPage("凭证没了", "这堂课的签到凭证过期了，退回去重新进一次。", "退回去", new Runnable() {
                    @Override
                    public void run() {
                        host.pop();
                    }
                });
                return;
            }
            YktWeb.wsOpen(a, YktClass.WS_URL, YktClass.hello(a, t), new YktWeb.WsCb() {
                @Override
                public void onOpen() {
                    connecting = false;
                    if (!isAlive()) return;
                    stateTxt.setText("课堂频道已连接，等老师端消息…");
                }

                @Override
                public void onMessage(String text) {
                    connecting = false;
                    if (!isAlive()) return;
                    onWs(text);
                }

                @Override
                public void onClosed(String reason) {
                    connecting = false;
                    if (!isAlive()) return;
                    // 凭证被服务端拒了（过期/换账号）就把存的那份也丢掉，退回去重进会重新问
                    if (reason != null && (reason.contains("401") || reason.contains("403")
                            || reason.contains("auth") || reason.contains("登录")
                            || reason.contains("过期") || reason.contains("token"))) {
                        YktClass.forget(a, lessonId);
                    }
                    stateTxt.setText("课堂频道断了（" + reason + "），点「重连」");
                    followBtn.setText("重连");
                    followBtn.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            stateTxt.setText("正在重连…");
                            connect();
                        }
                    });
                }
            });
        }

        boolean isAlive() {
            return root.isAttachedToWindow();
        }

        /** 把扫码页/错误页换回正常的课堂页结构。 */
        void rebuildMain() {
            // 已经建过就不用重建（enter 可能被重连调用多次）
            if (stage.getParent() == root) return;
            root.removeAllViews();
            // 扫码页/失败页只是把 root 清空，stateTxt、followBtn 还挂在旧的那条 bar 上；
            // 不先摘下来，重新 add 会抛 "child already has a parent"（真机闪退过）
            detach(stateTxt);
            detach(followBtn);
            detach(stage);
            detach(panelScroll);
            // 重建一套，逻辑与构造里一致；抽成方法会牵扯太多字段，这里直接复用的
            // 是同一批字段引用，所以只需按顺序重新挂回去。
            root.addView(barRow());
            root.addView(stage, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, stage.getLayoutParams().height));
            root.addView(ctrlRow());
            root.addView(qStrip);
            root.addView(panelScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        void detach(View v) {
            if (v == null) return;
            android.view.ViewParent p = v.getParent();
            if (p instanceof ViewGroup) ((ViewGroup) p).removeView(v);
        }

        LinearLayout barRow() {
            LinearLayout bar = Ui.row(a);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 8),
                    Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 6));
            bar.addView(stateTxt, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            bar.addView(followBtn);
            return bar;
        }

        LinearLayout ctrlRow() {
            LinearLayout ctrl = Ui.row(a);
            ctrl.setGravity(Gravity.CENTER_VERTICAL);
            ctrl.setPadding(Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 8),
                    Ui.dp(a, Ui.PAGE_PAD), Ui.dp(a, 4));

            TextView prev = navBtn("上一页");
            prev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    go(-1);
                }
            });
            ctrl.addView(prev, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView timelineBtn = navBtn("时间线");
            timelineBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showTimeline();
                }
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = Ui.dp(a, 8);
            tlp.rightMargin = Ui.dp(a, 8);
            ctrl.addView(timelineBtn, tlp);

            TextView next = navBtn("下一页");
            next.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    go(1);
                }
            });
            ctrl.addView(next, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            return ctrl;
        }

        void failPage(String title, String msg, String btn, final Runnable r) {
            failed = true;
            root.removeAllViews();
            root.addView(Ui.empty(a, R.drawable.ic_cloud_off, title, msg, btn,
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            r.run();
                        }
                    }));
        }

        // ================= WebSocket =================

        void onWs(String text) {
            Map<String, Object> m = Net.Json.obj(Net.Json.parse(text));
            String op = Net.Json.str(m, "op", "");
            String msg = Net.Json.str(m, "message", "");

            if ("hello".equals(op)) {
                if ("lesson finished".equalsIgnoreCase(msg)) {
                    finishLesson("这堂课已经下课了");
                    return;
                }
                String pid = Net.Json.str(m, "presentation", "");
                List<Object> tl = Net.Json.arr(m, "timeline");
                addTimeline(tl);

                // 断线重连/刚进课堂时，顶层 slideindex 可能是旧的：
                // 反着扫 timeline 找最后一条 slide，那里的 pres + si 才是老师真正停的位置
                String lastPres = "";
                int lastSi = -1;
                for (int i = tl.size() - 1; i >= 0; i--) {
                    Map<String, Object> e = Net.Json.obj(tl.get(i));
                    if ("slide".equals(Net.Json.str(e, "type", ""))) {
                        String pres = Net.Json.str(e, "pres", "");
                        if (pres.length() > 0) {
                            lastPres = pres;
                            lastSi = (int) Net.Json.num(e, "si", -1);
                            break;
                        }
                    }
                }
                String target = lastPres.length() > 0 ? lastPres : pid;
                int si = lastSi > 0 ? lastSi : (int) Net.Json.num(m, "slideindex", -1);
                if (target.length() > 0 && !target.equals(presId)) {
                    loadPres(target, si);
                } else if (si > 0) {
                    onSlideSignal(si, false);
                } else {
                    // 老师还没点「开始放映」：WS 连上了但没内容，别装作有课件
                    stageMsg.setText("已进课堂，老师还没开始放映");
                    stateTxt.setText("已连接 · 等老师开始放映");
                    refreshPanel(true);
                }
                stateTxt.setText(target.length() > 0
                        ? "已连接 · 跟着老师翻页" : "已连接 · 等老师开始放映");
                followBtn.setText(follow ? "跟随老师" : "回到老师");
                return;
            }

            if ("showpresentation".equals(op)) {
                String pid = Net.Json.str(m, "presentation", "");
                int si = (int) Net.Json.num(m, "slideindex", -1);
                addTimeline(Net.Json.arr(m, "timeline"));
                if (pid.length() > 0 && !pid.equals(presId)) {
                    loadPres(pid, si);
                } else if (si > 0) {
                    onSlideSignal(si, true);
                }
                return;
            }

            if ("slide".equals(op) || "slidenav".equals(op)) {
                int si;
                if ("slide".equals(op)) {
                    si = (int) Net.Json.num(m, "slideindex", -1);
                } else {
                    Map<String, Object> s = Net.Json.obj(m.get("slide"));
                    si = (int) Net.Json.num(s, "si", -1);
                }
                if (si > 0) onSlideSignal(si, true);
                return;
            }

            if ("unlockproblem".equals(op)) {
                Map<String, Object> p = Net.Json.obj(m.get("problem"));
                String id = Net.Json.str(p, "prob", "");
                if (id.length() == 0) id = Net.Json.str(p, "problemId", "");
                int limit = (int) Net.Json.num(p, "limit", 0);
                long dt = Net.Json.lng(p, "dt", 0);
                if (id.length() > 0) {
                    unlocked.add(id);
                    Slide s = findSlideByProblem(id);
                    if (s != null) {
                        setProblemDt(id, dt);
                        if (follow && slides.indexOf(s) >= 0) {
                            myIdx = slides.indexOf(s);
                            teacherIdx = teacherIdx < 0 ? myIdx : teacherIdx;
                            renderSlide();
                        }
                    }
                    Ui.toast(a, "老师发了一道题");
                    startCountdown(id, limit);
                    refreshPanel(true);
                    refreshQList();
                    if (s != null && follow) {
                        pageTxt.setText(pageLabel());
                    }
                }
                return;
            }

            if ("extendtime".equals(op)) {
                Map<String, Object> p = Net.Json.obj(m.get("problem"));
                int ext = (int) Net.Json.num(p, "extend", 0);
                if (ext > 0 && cdLeft >= 0) {
                    cdLeft += ext;
                    expired = false;
                    updateCountdownText();
                    Ui.toast(a, "老师延长了 " + ext + " 秒");
                }
                return;
            }

            if ("callpaused".equals(op)) {
                Map<String, Object> e = Net.Json.obj(m.get("event"));
                if ("RANDOM_PICK".equals(Net.Json.str(e, "code", ""))) {
                    String title = Net.Json.str(e, "title", "随机点名");
                    long dt = Net.Json.lng(e, "dt", 0);
                    timeline.add(new Ev("pick", "RANDOM_PICK", title, dt, -1, "", "", 0));
                    stateTxt.setText("老师随机点名：" + title);
                    Ui.toast(a, "随机点名：" + title);
                }
                return;
            }

            if ("showfinished".equals(op)) {
                Map<String, Object> e = Net.Json.obj(m.get("event"));
                if ("SHOW_FINISH".equals(Net.Json.str(e, "code", ""))) {
                    timeline.add(new Ev("event", "SHOW_FINISH",
                            Net.Json.str(e, "title", "老师结束了放映"),
                            Net.Json.lng(e, "dt", 0), -1, "", "", 0));
                    stateTxt.setText("老师结束了放映");
                }
                return;
            }

            if ("lessonfinished".equals(op)) {
                Map<String, Object> e = Net.Json.obj(m.get("event"));
                if ("LESSON_FINISH".equals(Net.Json.str(e, "code", ""))) {
                    finishLesson("下课了");
                }
                return;
            }

            if ("notification".equals(op)) {
                for (Object o : Net.Json.arr(m, "notifications")) {
                    Map<String, Object> n = Net.Json.obj(o);
                    String content = Net.Json.str(n, "content", "");
                    String code = Net.Json.str(n, "code", "");
                    if (content.length() == 0) continue;
                    timeline.add(new Ev("notice", code, content, System.currentTimeMillis(),
                            -1, "", "", 0));
                    if ("location_checkin_need_sign".equals(code)) {
                        // 定位签到要学生真实坐标，本 App 只提示，绝不代签
                        stateTxt.setText("定位签到：请用雨课堂签");
                        Ui.toast(a, "老师发了定位签到，请到雨课堂官方客户端签");
                    } else if (code.indexOf("dynamic_qr") >= 0) {
                        // 二维码签到由老师端发起，扫的是老师屏幕上那一帧；
                        // 这里只把话说清楚，不假装已经签上。状态行要给 WS 状态用，只放短的
                        stateTxt.setText("二维码签到：请用雨课堂扫");
                        Ui.toast(a, content);
                    } else {
                        Ui.toast(a, content);
                    }
                }
            }
        }

        void finishLesson(String why) {
            stateTxt.setText(why);
            YktWeb.wsClose(a);
            Ui.toast(a, why);
        }

        // ================= 课件 =================

        void loadPres(final String pid, final int si) {
            YktClass.presentation(a, bearer, pid, new YktClass.Cb() {
                @Override
                public void ok(Object json) {
                    if (!isAlive()) return;
                    Map<String, Object> rootJ = Net.Json.obj(json);
                    int code = (int) Net.Json.num(rootJ, "code", -1);
                    Map<String, Object> data = Net.Json.obj(rootJ.get("data"));
                    if (code != 0 || data.isEmpty()) {
                        stageMsg.setText("课件没取到（" + code + "），老师换页会自动再试");
                        return;
                    }
                    slides.clear();
                    cache.clear();
                    for (Object o : Net.Json.arr(data, "slides")) {
                        Map<String, Object> s = Net.Json.obj(o);
                        Slide sl = new Slide();
                        // coverAlt 才是整页大图；cover 是旧的打包图，会糊甚至打不开
                        sl.cover = Net.Json.str(s, "coverAlt", "");
                        if (sl.cover.length() == 0) sl.cover = Net.Json.str(s, "cover", "");
                        Map<String, Object> pr = Net.Json.obj(s.get("problem"));
                        if (!pr.isEmpty()) sl.problem = pr;
                        slides.add(sl);
                    }
                    presId = pid;
                    presTitle = Net.Json.str(data, "title", "");
                    if (si > 0) {
                        onSlideSignal(si, false);
                    } else if (myIdx >= slides.size()) {
                        myIdx = 0;
                        renderSlide();
                    } else {
                        renderSlide();
                    }
                    refreshPanel(true);
                    refreshQList();
                }

                @Override
                public void fail(String msg) {
                    if (!isAlive()) return;
                    stageMsg.setText("课件没取到：" + msg);
                }
            });
        }

        void onSlideSignal(int si, boolean animate) {
            if (slides.isEmpty()) return;
            int idx = si - 1;   // 服务端 1 起，这里 0 起，只在这里减一次
            if (idx < 0) return;
            if (idx >= slides.size()) idx = slides.size() - 1;
            teacherIdx = idx;
            if (follow) {
                myIdx = idx;
                renderSlide();
            } else {
                // 学生自己在翻旧页：只更新「老师在第几页」，不抢他的位置
                pageTxt.setText(pageLabel());
                pageTxt.setVisibility(View.VISIBLE);
            }
            refreshPanel(false);
            if (qOpen) refreshQList();
        }

        void go(int d) {
            if (slides.isEmpty()) return;
            int next = myIdx + d;
            if (next < 0 || next >= slides.size()) return;
            myIdx = next;
            follow = teacherIdx == myIdx;
            renderSlide();
            refreshPanel(true);
        }

        String pageLabel() {
            int total = slides.size();
            String base = "第 " + (myIdx + 1) + " / " + total + " 页";
            if (teacherIdx >= 0 && teacherIdx != myIdx) {
                base += " · 老师在第 " + (teacherIdx + 1) + " 页";
            }
            return base;
        }

        void renderSlide() {
            if (slides.isEmpty()) {
                stageMsg.setVisibility(View.VISIBLE);
                stageMsg.setText("等老师这边开始放映…");
                pageTxt.setText("");
                return;
            }
            if (myIdx < 0) myIdx = 0;
            if (myIdx >= slides.size()) myIdx = slides.size() - 1;
            Slide s = slides.get(myIdx);
            pageTxt.setText(pageLabel());
            pageTxt.setVisibility(View.VISIBLE);
            followBtn.setText(follow ? "跟随老师" : "回到老师");
            followBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    follow = true;
                    if (teacherIdx >= 0) myIdx = teacherIdx;
                    renderSlide();
                    refreshPanel(true);
                }
            });

            Bitmap bm = cache.get(myIdx);
            if (bm != null) {
                img.setImageBitmap(bm);
                stageMsg.setVisibility(View.GONE);
                return;
            }
            img.setImageDrawable(null);
            if (s.cover.length() == 0) {
                stageMsg.setVisibility(View.VISIBLE);
                stageMsg.setText("这一页没有图");
                return;
            }
            stageMsg.setVisibility(View.VISIBLE);
            stageMsg.setText("正在加载第 " + (myIdx + 1) + " 页…");
            final int seq = ++loadSeq;
            final int idx = myIdx;
            Img.loadYkt(a, s.cover, Ykt.BASE + "/", new Img.BitmapCb() {
                @Override
                public void ok(Bitmap bitmap) {
                    if (!isAlive() || seq != loadSeq) return;
                    cache.put(idx, bitmap);
                    if (idx == myIdx) {
                        img.setImageBitmap(bitmap);
                        stageMsg.setVisibility(View.GONE);
                    }
                }

                @Override
                public void fail(String msg) {
                    if (!isAlive() || seq != loadSeq) return;
                    stageMsg.setVisibility(View.VISIBLE);
                    stageMsg.setText("这一页没加载出来：" + msg);
                }
            });
            // 顺手把前后一页也拉下来，老师连着翻页时不用每次都等
            prefetch(myIdx + 1);
            prefetch(myIdx - 1);
        }

        /** 提前拉相邻页进缓存，不动 UI。 */
        void prefetch(final int i) {
            if (i < 0 || i >= slides.size() || cache.containsKey(i) || loading.contains(i)) return;
            String url = slides.get(i).cover;
            if (url.length() == 0) return;
            loading.add(i);
            Img.loadYkt(a, url, Ykt.BASE + "/", new Img.BitmapCb() {
                @Override
                public void ok(Bitmap bitmap) {
                    loading.remove(i);
                    cache.put(i, bitmap);
                }

                @Override
                public void fail(String msg) {
                    loading.remove(i);
                }
            });
        }

        // ================= 题目 =================

        Slide curSlide() {
            if (slides.isEmpty() || myIdx < 0 || myIdx >= slides.size()) return null;
            return slides.get(myIdx);
        }

        Map<String, Object> curProblem() {
            Slide s = curSlide();
            return s == null ? null : s.problem;
        }

        Slide findSlideByProblem(String id) {
            for (Slide s : slides) {
                if (s.problem != null && id.equals(Net.Json.str(s.problem, "problemId", ""))) {
                    return s;
                }
            }
            return null;
        }

        void setProblemDt(String id, long dt) {
            Slide s = findSlideByProblem(id);
            if (s != null && dt > 0) s.problem.put("dt", dt);
        }

        void startCountdown(String id, int limit) {
            h.removeCallbacks(cdTick);
            expired = false;
            cdLeft = limit > 0 ? limit : -1;
            updateCountdownText();
            if (cdLeft > 0) h.postDelayed(cdTick, 1000);
        }

        final Runnable cdTick = new Runnable() {
            @Override
            public void run() {
                if (!isAlive()) return;
                if (cdLeft > 0) {
                    cdLeft--;
                    updateCountdownText();
                    h.postDelayed(this, 1000);
                } else {
                    cdLeft = 0;
                    expired = true;
                    updateCountdownText();
                }
            }
        };

        void updateCountdownText() {
            // 只改这一个 TextView：整块重建会把正在输入的填空/主观题清掉
            TextView tv = (TextView) panel.findViewWithTag("cd");
            if (tv == null) return;
            if (cdLeft < 0) {
                tv.setVisibility(View.GONE);
            } else if (cdLeft > 0) {
                tv.setVisibility(View.VISIBLE);
                tv.setText("剩 " + (cdLeft / 60) + ":" + String.format(Locale.US, "%02d", cdLeft % 60));
                tv.setTextColor(cdLeft <= 30 ? Ui.DANGER : Ui.BRAND);
            } else {
                tv.setVisibility(View.VISIBLE);
                tv.setText("已超时，可以补交");
                tv.setTextColor(Ui.DANGER);
            }
        }

        void refreshPanel(boolean force) {
            Map<String, Object> p = curProblem();
            String key;
            if (p == null) {
                key = "none:" + myIdx;
            } else {
                String id = Net.Json.str(p, "problemId", "");
                key = id + ":" + unlocked.contains(id) + ":" + myIdx;
            }
            if (!force && key.equals(panelKey)) return;
            panelKey = key;
            panel.removeAllViews();

            if (p == null) {
                panel.addView(Ui.hint(a, slides.isEmpty()
                        ? "进课堂后，这里会跟着老师的课件走。"
                        : "这一页没有题目。点上面的「题目一览」，能看这份课件哪几页有题、发没发。"));
                return;
            }

            final String pid = Net.Json.str(p, "problemId", "");
            final int type = (int) Net.Json.num(p, "problemType", 1);
            boolean open = unlocked.contains(pid);

            LinearLayout card = Ui.card(a);
            card.setPadding(Ui.dp(a, 14), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 14));

            LinearLayout head = Ui.row(a);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(Ui.tag(a, typeLabel(type), Ui.BRAND_SOFT, Ui.BRAND));
            double score = Net.Json.num(p, "score", 0);
            if (score > 0) {
                TextView sc = Ui.tv(a, " " + (int) (score / 100) + " 分", 12f, Ui.TEXT_HINT, false);
                head.addView(sc);
            }
            TextView cd = Ui.tv(a, "", 12f, Ui.BRAND, true);
            cd.setTag("cd");
            LinearLayout.LayoutParams cdlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cdlp.leftMargin = Ui.dp(a, 8);
            head.addView(cd, cdlp);
            head.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));

            TextView state = Ui.tv(a, open ? "已发题" : "未发题", 12f,
                    open ? Ui.OK : Ui.TEXT_HINT, false);
            head.addView(state);
            card.addView(head);

            TextView body = Ui.tv(a, Net.Json.str(p, "body", ""), 14.5f, Ui.TEXT_MAIN, false);
            body.setLineSpacing(Ui.dp(a, 4), 1f);
            body.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 4));
            card.addView(body);

            // ------- 选项 / 填空 / 主观 -------
            final List<String> opts = new ArrayList<String>();
            List<Object> optArr = Net.Json.arr(p, "options");
            for (Object o : optArr) {
                Map<String, Object> om = Net.Json.obj(o);
                opts.add(Net.Json.str(om, "key", "") + "\u0000" + Net.Json.str(om, "value", ""));
            }

            final List<String> picked = new ArrayList<String>();
            String saved = answers.get(pid);
            if (saved != null) {
                for (Object o : Net.Json.arr(Net.Json.parse(saved))) {
                    picked.add(String.valueOf(o));
                }
            }

            final List<EditText> blanks = new ArrayList<EditText>();

            if (type == 1 || type == 3 || type == 2) {
                final boolean multi = type == 2;
                for (int i = 0; i < opts.size(); i++) {
                    String[] kv = opts.get(i).split("\u0000");
                    final String optKey = kv[0];
                    String val = kv.length > 1 ? kv[1] : "";
                    final OptRow row = new OptRow(optKey, val, picked.contains(optKey));
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (!unlocked.contains(pid)) {
                                Ui.toast(a, "老师发题后才能选");
                                return;
                            }
                            if (multi) {
                                if (picked.contains(optKey)) picked.remove(optKey);
                                else picked.add(optKey);
                            } else {
                                picked.clear();
                                picked.add(optKey);
                            }
                            row.setOn(picked.contains(optKey));
                            saveChoice(pid, picked);
                        }
                    });
                    card.addView(row);
                }
            } else if (type == 4) {
                List<Object> bl = Net.Json.arr(p, "blanks");
                List<String> vals = new ArrayList<String>();
                String sv = answers.get(pid);
                if (sv != null) {
                    for (Object o : Net.Json.arr(Net.Json.parse(sv))) vals.add(String.valueOf(o));
                }
                int n = Math.max(1, bl.size());
                for (int i = 0; i < n; i++) {
                    String num = String.valueOf(i + 1);
                    if (i < bl.size()) {
                        Map<String, Object> bm = Net.Json.obj(bl.get(i));
                        num = String.valueOf((int) Net.Json.num(bm, "num", i + 1));
                    }
                    TextView lb = Ui.tv(a, "填空 " + num, 12.5f, Ui.TEXT_SUB, false);
                    lb.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 4));
                    card.addView(lb);
                    EditText et = Ui.input(a, i < vals.size() ? vals.get(i) : "",
                            android.text.InputType.TYPE_CLASS_TEXT);
                    et.setHint("第 " + num + " 空的答案");
                    final int idx2 = i;
                    et.addTextChangedListener(new android.text.TextWatcher() {
                        @Override
                        public void beforeTextChanged(CharSequence s, int st, int c, int a2) {
                        }

                        @Override
                        public void onTextChanged(CharSequence s, int st, int b, int c) {
                        }

                        @Override
                        public void afterTextChanged(android.text.Editable s) {
                            StringBuilder sb = new StringBuilder("[");
                            for (int k = 0; k < blanks.size(); k++) {
                                if (k > 0) sb.append(',');
                                sb.append('"').append(YktClass.esc(blanks.get(k).getText().toString()))
                                        .append('"');
                            }
                            sb.append(']');
                            answers.put(pid, sb.toString());
                        }
                    });
                    blanks.add(et);
                    card.addView(et);
                    if (idx2 == 0 && vals.isEmpty()) answers.put(pid, "[\"\"]");
                }
            } else if (type == 5) {
                String content = "";
                String sv = answers.get(pid);
                if (sv != null) {
                    Map<String, Object> om = Net.Json.obj(Net.Json.parse(sv));
                    content = Net.Json.str(om, "content", "");
                }
                EditText et = Ui.input(a, content, android.text.InputType.TYPE_CLASS_TEXT
                        | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                et.setHint("写你的答案…");
                et.setMinLines(3);
                et.setGravity(Gravity.TOP);
                et.addTextChangedListener(new android.text.TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int st, int c, int a2) {
                    }

                    @Override
                    public void onTextChanged(CharSequence s, int st, int b, int c) {
                    }

                    @Override
                    public void afterTextChanged(android.text.Editable s) {
                        answers.put(pid, "{\"content\":\"" + YktClass.esc(s.toString())
                                + "\",\"pics\":[{\"pic\":\"\",\"thumb\":\"\"}],\"videos\":[]}");
                    }
                });
                card.addView(et);
                TextView note = Ui.hint(a, "主观题这一版只能交文字：配图上传还没接（要过七牛，"
                        + "跨域和签名都没在真机上验过，先不装作能用）。");
                note.setPadding(0, Ui.dp(a, 8), 0, 0);
                card.addView(note);
            }

            if (!open) {
                TextView lock = Ui.hint(a, "老师还没发这道题。发题时这里会亮起来，并开始倒计时。");
                lock.setPadding(0, Ui.dp(a, 10), 0, 0);
                card.addView(lock);
            }

            TextView submit = Ui.button(a, open ? "交答案" : "等老师发题", Ui.BRAND);
            submitBtn = submit;
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.dp(a, 12);
            submit.setLayoutParams(slp);
            submit.setEnabled(open);
            submit.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    submit(p, type);
                }
            });
            card.addView(submit);

            panel.addView(card);
            updateCountdownText();
        }

        /** 一个选项行：左边圆点 + 文字，选中时描边和圆点变主题色。 */
        class OptRow extends LinearLayout {
            private final View dot;

            OptRow(String key, String value, boolean on) {
                super(a);
                setOrientation(HORIZONTAL);
                setGravity(Gravity.CENTER_VERTICAL);
                setPadding(Ui.dp(a, 12), Ui.dp(a, 11), Ui.dp(a, 12), Ui.dp(a, 11));
                setClickable(true);

                dot = new View(a);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        Ui.dp(a, 16), Ui.dp(a, 16));
                dlp.rightMargin = Ui.dp(a, 10);
                dot.setLayoutParams(dlp);
                addView(dot);

                TextView t = Ui.tv(a, key + ". " + value, 13.5f, Ui.TEXT_MAIN, false);
                t.setLineSpacing(Ui.dp(a, 3), 1f);
                addView(t, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Ui.dp(a, 8);
                setLayoutParams(lp);
                Tokens.ripple(this);
                setOn(on);
            }

            void setOn(boolean on) {
                setBackground(Ui.stroke(on ? Ui.BRAND_SOFT : Ui.CARD_BG, 10,
                        on ? Ui.BRAND : Ui.BORDER, on ? 1.5f : 1f, a));
                dot.setBackground(on ? Ui.shape(Ui.BRAND, 99, a)
                        : Ui.stroke(0x00000000, 99, Ui.BORDER, 1.5f, a));
            }
        }

        void saveChoice(String pid, List<String> picked) {
            StringBuilder sb = new StringBuilder("[");
            for (int i = 0; i < picked.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(YktClass.esc(picked.get(i))).append('"');
            }
            sb.append(']');
            answers.put(pid, sb.toString());
        }

        void submit(Map<String, Object> p, int type) {
            final String pid = Net.Json.str(p, "problemId", "");
            String result = answers.get(pid);
            if (result == null || result.length() == 0 || "[]".equals(result)
                    || result.indexOf("\"content\":\"\"") >= 0) {
                Ui.toast(a, "先选/写一个答案");
                return;
            }
            long dtProblem = Net.Json.lng(p, "dt", 0);
            boolean retry = expired || cdLeft == 0;
            long dt = retry ? (dtProblem > 0 ? dtProblem : System.currentTimeMillis())
                    : System.currentTimeMillis();

            stateTxt.setText("正在交答案…");
            YktClass.Cb cb = new YktClass.Cb() {
                @Override
                public void ok(Object json) {
                    if (!isAlive()) return;
                    Map<String, Object> m = Net.Json.obj(json);
                    int code = (int) Net.Json.num(m, "code", -1);
                    if (code == 0) {
                        answered.add(pid);
                        Ui.toast(a, retry ? "补交成功" : "交上了");
                        stateTxt.setText("答案已提交");
                        lockSubmit(retry ? "已补交" : "已提交");
                        refreshQList();
                    } else if (code == 50028) {
                        // 服务端说这题已经交过了，别再吓唬人
                        answered.add(pid);
                        Ui.toast(a, "这题你已经交过了");
                        stateTxt.setText("这题已交过");
                        lockSubmit("已交过");
                        refreshQList();
                    } else {
                        Ui.toast(a, "没交上（" + code + "）：" + Net.Json.str(m, "msg", ""));
                        stateTxt.setText("答案没交上");
                    }
                }

                @Override
                public void fail(String msg) {
                    if (!isAlive()) return;
                    Ui.toast(a, msg);
                    stateTxt.setText("答案没交上");
                }
            };

            if (retry) {
                String item = "{\"problemId\":" + q(pid)
                        + ",\"dt\":" + dt
                        + ",\"problemType\":" + type
                        + ",\"result\":" + result
                        + ",\"retry_times\":null}";
                YktClass.retry(a, bearer, "[" + item + "]", cb);
            } else {
                YktClass.answer(a, bearer, pid, dt, type, result, cb);
            }
        }

        private String q(String s) {
            return "\"" + YktClass.esc(s) + "\"";
        }

        /** 交完把按钮按掉；换页重建时会重新生成，不用反向恢复。 */
        void lockSubmit(String label) {
            if (submitBtn == null) return;
            submitBtn.setText(label);
            submitBtn.setEnabled(false);
        }

        String typeLabel(int t) {
            switch (t) {
                case 1:
                    return "单选";
                case 2:
                    return "多选";
                case 3:
                    return "投票";
                case 4:
                    return "填空";
                case 5:
                    return "主观题";
                default:
                    return "题目";
            }
        }

        // ================= 时间线 =================

        void addTimeline(List<Object> tl) {
            if (tl.isEmpty()) return;
            for (Object o : tl) {
                Map<String, Object> e = Net.Json.obj(o);
                String type = Net.Json.str(e, "type", "");
                if (type.length() == 0) continue;
                if ("slide".equals(type)) continue;   // 翻页太碎，不进时间线
                String code = Net.Json.str(e, "code", "");
                String title = Net.Json.str(e, "title", "");
                if ("event".equals(type) && "RANDOM_PICK".equals(code)) {
                    type = "pick";
                    if (title.length() == 0) title = "随机点名";
                }
                Ev ev = new Ev(type, code, title, Net.Json.lng(e, "dt", 0),
                        (int) Net.Json.num(e, "si", -1), Net.Json.str(e, "prob", ""),
                        Net.Json.str(e, "pres", ""), (int) Net.Json.num(e, "limit", 0));
                if ("problem".equals(type) && ev.prob.length() > 0) {
                    unlocked.add(ev.prob);   // 历史题也解锁，允许补答
                }
                if (!dup(ev)) timeline.add(ev);
            }
        }

        boolean dup(Ev e) {
            for (int i = timeline.size() - 1; i >= 0; i--) {
                Ev o = timeline.get(i);
                if (o.dt == e.dt && o.type.equals(e.type)
                        && (o.prob.equals(e.prob) || o.title.equals(e.title))) return true;
            }
            return false;
        }

        void showTimeline() {
            if (timeline.isEmpty()) {
                Ui.toast(a, "还没有事件：老师翻页、发题、点名都会记在这里");
                return;
            }
            LinearLayout box = Ui.column(a);
            box.setPadding(Ui.dp(a, 4), Ui.dp(a, 2), Ui.dp(a, 4), Ui.dp(a, 2));
            SimpleDateFormat f = new SimpleDateFormat("HH:mm:ss", Locale.US);

            for (int i = timeline.size() - 1; i >= 0; i--) {
                final Ev e = timeline.get(i);
                LinearLayout row = Ui.row(a);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, Ui.dp(a, 9), 0, Ui.dp(a, 9));

                TextView tm = Ui.tv(a, e.dt > 0 ? f.format(new Date(e.dt)) : "--:--:--",
                        11.5f, Ui.TEXT_HINT, false);
                row.addView(tm);

                LinearLayout mid = Ui.column(a);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                mlp.leftMargin = Ui.dp(a, 10);
                mid.setLayoutParams(mlp);
                String name = e.title.length() > 0 ? e.title : evName(e);
                mid.addView(Ui.tv(a, name, 13.5f, Ui.TEXT_MAIN, false));
                String sub = evSub(e);
                if (sub.length() > 0) {
                    TextView s = Ui.tv(a, sub, 11.5f, Ui.TEXT_HINT, false);
                    s.setPadding(0, Ui.dp(a, 2), 0, 0);
                    mid.addView(s);
                }
                row.addView(mid);

                if (e.prob.length() > 0) {
                    TextView go = Ui.link(a, "看题");
                    go.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            Slide s = findSlideByProblem(e.prob);
                            if (s == null) {
                                Ui.toast(a, "这道题在老师早先那份课件里，当前这份翻不到了");
                                return;
                            }
                            unlocked.add(e.prob);
                            myIdx = slides.indexOf(s);
                            follow = teacherIdx == myIdx;
                            renderSlide();
                            refreshPanel(true);
                            dismiss();
                        }
                    });
                    row.addView(go);
                }
                box.addView(row);
                if (i > 0) box.addView(Ui.divider(a));
            }

            ScrollView sv = new ScrollView(a);
            sv.addView(box);
            dlg = Ui.fancyDialog(a, "课堂时间线", sv, new String[]{"关闭"},
                    new int[]{0}, new View.OnClickListener[]{new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            dismiss();
                        }
                    }});
        }

        android.app.Dialog dlg;

        void dismiss() {
            if (dlg != null) {
                try {
                    dlg.dismiss();
                } catch (Exception ignore) {
                }
                dlg = null;
            }
        }

        String evName(Ev e) {
            if ("problem".equals(e.type)) return "老师发了一道题";
            if ("pick".equals(e.type)) return "随机点名";
            if ("notice".equals(e.type)) return "课堂通知";
            if ("RANDOM_PICK".equals(e.code)) return "随机点名";
            if ("SHOW_FINISH".equals(e.code)) return "结束了放映";
            if ("LESSON_FINISH".equals(e.code)) return "下课";
            return "课堂事件";
        }

        String evSub(Ev e) {
            if ("problem".equals(e.type)) {
                return e.limit > 0 ? ("限时 " + e.limit + " 秒") : "不限时";
            }
            if ("pick".equals(e.type) || "RANDOM_PICK".equals(e.code)) return "老师点了名";
            return "";
        }
    }

    // ================= 数据结构 =================

    static class Slide {
        String cover = "";
        Map<String, Object> problem;
    }

    static class Ev {
        final String type;
        final String code;
        final String title;
        final long dt;
        final int si;
        final String prob;
        final String pres;
        final int limit;

        Ev(String t, String c, String ti, long d, int s, String p, String pr, int l) {
            type = t;
            code = c;
            title = ti;
            dt = d;
            si = s;
            prob = p;
            pres = pr;
            limit = l;
        }
    }
}
