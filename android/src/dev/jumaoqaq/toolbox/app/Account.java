package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 账号：与网页评价页共用同一个账号和 tr_token。 */
public class Account {

    private static java.lang.ref.WeakReference<Activity> myTitleActivity;
    private static java.lang.ref.WeakReference<LinearLayout> myTitleBox;

    static void bindMyTitleView(Activity a, LinearLayout box) {
        myTitleActivity = new java.lang.ref.WeakReference<>(a);
        myTitleBox = new java.lang.ref.WeakReference<>(box);
    }

    static void refreshMyTitleView() {
        Activity a = myTitleActivity == null ? null : myTitleActivity.get();
        LinearLayout box = myTitleBox == null ? null : myTitleBox.get();
        if (a != null && box != null) applyMyTitle(a, box);
    }

    private static final String PREF = "dw_app";

    /** 从「编辑资料」页去相册选头像时置位：选完要回到那一页，而不是掉回「我的」。 */
    static boolean reopenProfile = false;

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String token(Context c) {
        return sp(c).getString("token", "");
    }

    public static String nick(Context c) {
        return sp(c).getString("nick", "");
    }

    // ================= 打开秒显缓存（2.3.2） =================
    // 页面打开先用上次的数据渲染，网络回来覆盖——免得每次点开都显「—」干等。

    /** 缓存一份响应 JSON（Net.call 的 ok 参数原样存）。 */
    public static void cachePut(Context c, String key, Object json) {
        try {
            sp(c).edit().putString("cache_" + key, Net.Json.write(json)).apply();
        } catch (Exception e) {
        }
    }

    /** 取上次缓存的响应；没有或坏了返回 null。 */
    public static Object cacheGet(Context c, String key) {
        String s = sp(c).getString("cache_" + key, "");
        if (s.length() == 0) return null;
        try {
            return Net.Json.parse(s);
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isAdmin(Context c) {
        return sp(c).getBoolean("admin", false);
    }

    public static boolean isOps(Context c) {
        return sp(c).getBoolean("ops", false);
    }

    /** 完整管理员或运营管理员：可进入运营管理模块。 */
    public static boolean isStaff(Context c) {
        return isAdmin(c) || isOps(c);
    }

    public static int seq(Context c) {
        return sp(c).getInt("seq", 0);
    }

    /** 自定义头像存放位置（App 私有目录，不进相册）。 */
    public static java.io.File avatarFile(Context c) {
        return new java.io.File(c.getFilesDir(), "avatar.png");
    }

    public static long joinAt(Context c) {
        return sp(c).getLong("join_at", 0L);
    }

    public static long uid(Context c) {
        return sp(c).getLong("uid", 0L);
    }

    public static boolean loggedIn(Context c) {
        return token(c).length() > 0;
    }

    public static void save(Context c, String token, Map<String, Object> user) {
        long oldUid = uid(c);
        long newUid = user == null ? oldUid : (long) Net.Json.num(user, "id", oldUid);
        if (oldUid != newUid) BadgeCenter.reset();
        // 少数路径会直接换登录态而不先走 clear()；uid 变了就先取消旧账号闹钟，
        // 否则旧账号的闹钟会继续在新账号下响。存档保留，切回旧账号还能恢复。
        if (oldUid > 0L && newUid != oldUid) {
            try {
                YktReminder.suspendAll(c);
                YktTodo.reset();
            } catch (Throwable ignored) {
            }
        }
        SharedPreferences.Editor e = sp(c).edit();
        if (oldUid != newUid) {
            e.remove("title");
            e.remove("title_icon");
            e.remove("title_color_from");
            e.remove("title_color_to");
            e.remove("title_text_color");
        }
        e.putString("token", token == null ? "" : token);
        if (user != null) {
            e.putString("nick", Net.Json.str(user, "nickname", ""));
            boolean sameUser = oldUid == newUid;
            e.putBoolean("admin", Net.Json.bool(user, "is_admin", sameUser && isAdmin(c)));
            e.putBoolean("ops", Net.Json.bool(user, "is_ops", sameUser && isOps(c)));
            e.putLong("uid", (long) Net.Json.num(user, "id", 0));
            e.putInt("seq", (int) Net.Json.num(user, "seq", 0));
        }
        if (sp(c).getLong("join_at", 0L) == 0L) {
            e.putLong("join_at", System.currentTimeMillis());
        }
        e.apply();
        // 登录后把本账号之前存档的截止提醒挂回来。切账号时旧闹钟已取消，这里只恢复当前 uid 的那份。
        try {
            YktReminder.restore(c);
        } catch (Throwable ignored) {
        }
    }

    public static void clear(Context c) {
        // 提醒配置和闹钟存档是按 uid 隔离的；账号切走时只取消设备上的闹钟，
        // 不能把当前账号的提前量设置也清掉，切回来还要靠它恢复。
        try {
            YktReminder.suspendAll(c);
        } catch (Throwable ignored) {
        }
        SharedPreferences sp = sp(c);
        SharedPreferences.Editor e = sp.edit();
        e.remove("token");
        e.remove("nick");
        e.remove("admin");
        e.remove("ops");
        e.remove("uid");
        e.remove("seq");
        e.remove("join_at");
        e.remove("avatar_ver");
        e.remove("title");
        e.remove("title_icon");
        e.remove("title_color_from");
        e.remove("title_color_to");
        e.remove("title_text_color");
        // 打开秒显缓存也带用户身份（贡献值、我的评价、老师/课程列表等），换账号必须一起清
        for (String key : sp.getAll().keySet()) {
            if (key != null && key.startsWith("cache_")) e.remove(key);
        }
        e.apply();
        java.io.File avatar = avatarFile(c);
        if (avatar.exists()) avatar.delete();
        // 消息红点、免打扰和头像缓存都带账号身份，换账号必须一起清
        try {
            c.getSharedPreferences("notif", Context.MODE_PRIVATE).edit().clear().apply();
        } catch (Exception ignored) {
        }
        BadgeCenter.reset();
        Avatars.clearCache(c);
        // 雨课堂与主账号共用设备；退出主账号后旧课程/作业提醒不应继续弹。
        // 闹钟已在上面 suspendAll 取消；这里只退出雨课堂会话，提醒设置和存档保留。
        try {
            Ykt.logout(c);
        } catch (Throwable ignored) {
        }
        reopenProfile = false;
        // 旧账号的脏队列和 lastSync 不能带给新账号；同时作废还在路上的同步回调
        DataSync.reset(c);
    }

    // ================= 登录 / 注册 =================

    public static View login(final Activity a, final MainActivity host, final boolean register) {
        LinearLayout inner = Ui.column(a);
        inner.addView(Ui.title(a, register ? "注册" : "登录"));

        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, register ? "创建账号" : "用昵称和密码登录"));
        TextView tip = Ui.hint(a, "账号与网页版「老师评价 / 课程评价」通用。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 6));
        card.addView(tip);

        final EditText nick = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        nick.setHint("昵称");
        card.addView(Ui.fieldRow(a, "昵称", null, nick));
        final EditText pwd = Ui.input(a, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pwd.setHint("密码");
        card.addView(Ui.fieldRow(a, "密码", null, pwd));

        final TextView err = Ui.tv(a, "", 12.5f, 0xFFC53030, false);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = Ui.dp(a, 8);
        err.setLayoutParams(elp);
        card.addView(err);

        final TextView btn = Ui.button(a, register ? "注册并登录" : "登录", Ui.BRAND);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 14);
        btn.setLayoutParams(blp);
        card.addView(btn);

        TextView swap = Ui.tv(a, register ? "已有账号？去登录" : "还没有账号？去注册", 13, Ui.BRAND, false);
        swap.setGravity(Gravity.CENTER);
        swap.setPadding(0, Ui.dp(a, 16), 0, 0);
        swap.setClickable(true);
        swap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.pop();
                host.push(new MainActivity.Page(Account.login(a, host, !register),
                        register ? "登录" : "注册", true));
            }
        });
        card.addView(swap);
        inner.addView(card);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String n = nick.getText().toString().trim();
                final String p = pwd.getText().toString();
                if (n.length() == 0 || p.length() == 0) {
                    err.setText("昵称和密码都要填");
                    return;
                }
                Ui.busy(btn, true, "请稍候…");
                String path = register ? "/api/auth/register" : "/api/auth/login";
                String body = "{\"nickname\":\"" + esc(n) + "\",\"password\":\"" + esc(p) + "\"}";
                Net.call("POST", path, body, null, new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        Map<String, Object> m = Net.Json.obj(json);
                        String tk = Net.Json.str(m, "token", "");
                        Map<String, Object> user = Net.Json.obj(m.get("user"));
                        if (tk.length() == 0) {
                            Ui.busy(btn, false, null);
                            err.setText("服务端未返回登录凭据");
                            return;
                        }
                        Account.save(a, tk, user);
                        Ui.toast(a, (register ? "注册成功，" : "欢迎回来，") + Account.nick(a));
                        // 登录页是从老师详情/添加老师等页面压上来的：只回退登录页，
                        // 保留原页面和已填内容；只有从根 tab 登录时才需要重建当前 tab。
                        host.pop();
                        host.refreshAfterLogin();
                    }

                    @Override
                    public void fail(String msg) {
                        Ui.busy(btn, false, null);
                        err.setText(msg);
                    }
                });
            }
        });

        return Ui.scroll(a, inner);
    }

    static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c == '\n') b.append("\\n");
            else if (c == '\r') b.append("\\r");
            else if (c == '\t') b.append("\\t");
            else b.append(c);
        }
        return b.toString();
    }

    // ================= 我的 =================

    public static View mine(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        // 页面标题：内容直接贴顶会像没做完
        inner.addView(Ui.title(a, "我的"));
        boolean on = loggedIn(a);

        if (on) {
            // ---- 头像行（2.3.0：头像不再可点换头像；「编辑资料」挪到右侧）----
            LinearLayout prof = Ui.row(a);
            prof.setGravity(Gravity.CENTER_VERTICAL);
            prof.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 18));

            final int avSize = Ui.dp(a, 60);
            android.widget.FrameLayout avBox = avatarBox(a, 60);
            prof.addView(avBox, new LinearLayout.LayoutParams(avSize, avSize));

            LinearLayout col = Ui.column(a);
            LinearLayout nameRow = Ui.row(a);
            nameRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView n = Ui.tv(a, nick(a), 19, Ui.TEXT_MAIN, true);
            nameRow.addView(n);
            final LinearLayout titleBox = Ui.row(a);
            titleBox.setGravity(Gravity.CENTER_VERTICAL);
            titleBox.setPadding(Ui.dp(a, 8), 0, 0, 0);
            nameRow.addView(titleBox);
            applyMyTitle(a, titleBox);
            bindMyTitleView(a, titleBox);
            col.addView(nameRow);
            TextView sub = Ui.tv(a, "#" + seqText(a) + " · " + joinText(a), 12, Ui.TEXT_HINT, false);
            sub.setTypeface(android.graphics.Typeface.MONOSPACE);
            sub.setPadding(0, Ui.dp(a, 4), 0, 0);
            col.addView(sub);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.leftMargin = Ui.dp(a, 14);
            prof.addView(col, clp);

            TextView edit = Ui.buttonSoft(a, "编辑资料 ›");
            edit.setPadding(Ui.dp(a, 14), Ui.dp(a, 9), Ui.dp(a, 14), Ui.dp(a, 9));
            edit.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(profile(a, host), "编辑资料", true));
                }
            });
            prof.addView(edit);
            inner.addView(prof);

            // ---- 两宫格：贡献值 + 加入天数（2.3.1，替代原「我发的评价 / 我加的课 / 加入天数」）----
            LinearLayout stats = Ui.row(a);
            final TextView v1 = statCell(a, stats, "—", "贡献值", 0xFF6B46C1);
            final TextView v3 = statCell(a, stats, "—", "加入天数", 0xFF2C7A7B);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.bottomMargin = Ui.dp(a, 22);
            stats.setLayoutParams(slp);
            inner.addView(stats);

            // 点「贡献值」进贡献值页（明细 + 排行榜）
            ((ViewGroup) v1.getParent()).setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(ContributionPage.build(a, host), "我的贡献值", true));
                }
            });

            loadContribution(a, v1, v3);
            loadMe(a, new Runnable() {
                @Override
                public void run() {
                    applyMyTitle(a, titleBox);
                }
            });   // 顺手刷新管理员标记和当前佩戴称号
            // 加入天数本地就能算，先摆上去顶一下（后端权威值回来会覆盖）
            long jt = joinAt(a);
            if (jt > 0) {
                long days = (System.currentTimeMillis() - jt) / 86400000L;
                v3.setText(String.valueOf(Math.max(days, 1)));
            }
            // 缓存秒显：上次拉到的贡献值/天数先摆上去，网络回来再覆盖（2.3.2）
            Object cc = cacheGet(a, "contrib");
            if (cc != null) fillContribution(v1, v3, Net.Json.obj(cc));
        } else {
            // ---- 未登录 ----
            LinearLayout card = Ui.card(a, 16, 18);
            card.addView(Ui.tv(a, "登录后可以写评价、加课程", 16, Ui.TEXT_MAIN, true));
            TextView sub = Ui.tv(a, "账号和网页版通用，不用另外注册。", 12.5f, Ui.TEXT_HINT, false);
            sub.setPadding(0, Ui.dp(a, 6), 0, 0);
            card.addView(sub);

            LinearLayout btns = Ui.row(a);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            bp.topMargin = Ui.dp(a, 14);
            btns.setLayoutParams(bp);

            TextView b1 = Ui.button(a, "登录", Ui.BRAND);
            b1.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(Account.login(a, host, false), "登录", true));
                }
            });
            TextView b2 = Ui.buttonSoft(a, "注册");
            LinearLayout.LayoutParams b2p = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            b2p.leftMargin = Ui.dp(a, 10);
            b2.setLayoutParams(b2p);
            b2.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(Account.login(a, host, true), "注册", true));
                }
            });
            btns.addView(b1, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            btns.addView(b2);
            card.addView(btns);
            inner.addView(card);
        }

        // ---- 菜单组 ----
        LinearLayout menu = Ui.column(a);
        menu.setBackground(Ui.stroke(Ui.CARD_BG, 18, Ui.BORDER, 1, a));

        int idx = 0;
        // 消息/我的评价/称号/我加的课/下载管理/[管理项]/意见反馈/检查更新/关于/支持作者/退出登录
        // 完整管理员多「成员管理」；管理员和运营管理员都多「称号管理」。
        int total = on ? (isAdmin(a) ? 15 : (isOps(a) ? 13 : 10)) : 3;
        final TextView[] msgLabelRef = new TextView[1];
        final TextView[] fbLabelRef = new TextView[1];

        if (on) {
            // 消息（首项）：有人回复我的评价时红点报数
            final TextView msgLabel = menuItemT(a, menu, R.drawable.ic_chat, "消息",
                    idx++ < total - 1, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            host.push(MsgPage.buildPage(a, host));
                        }
                    });
            msgLabelRef[0] = msgLabel;
            menuItem(a, menu, R.drawable.ic_edit, "我的评价", idx++ < total - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(EvalPage.myReviews(a, host), "我的评价", true));
                }
            });
            menuItem(a, menu, R.drawable.ic_star, "我的称号", idx++ < total - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(TitlePage.build(a, host), "我的称号", true));
                }
            });
            menuItem(a, menu, R.drawable.ic_book, "我添加的课程", idx++ < total - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(myCourses(a, host), "我添加的课程", true));
                }
            });
            menuItem(a, menu, R.drawable.ic_download, "下载管理", idx++ < total - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(DownloadPage.build(a, host), "下载管理", true));
                }
            });
            if (isStaff(a)) {
                menuItem(a, menu, R.drawable.ic_chart, "数据看板", idx++ < total - 1, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        host.push(new MainActivity.Page(Stats.build(a, host), "数据看板", true));
                    }
                });
                if (isAdmin(a)) {
                    menuItem(a, menu, R.drawable.ic_group, "成员管理", idx++ < total - 1, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            host.push(new MainActivity.Page(members(a, host), "成员管理", true));
                        }
                    });
                    menuItem(a, menu, R.drawable.ic_edit, "发公告", idx++ < total - 1, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            host.push(AnnouncementAdminPage.page(a, host));
                        }
                    });
                }
                menuItem(a, menu, R.drawable.ic_edit, "称号管理", idx++ < total - 1, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        host.push(TitleAdminPage.page(a, host));
                    }
                });
                final TextView fbLabel = menuItemT(a, menu, R.drawable.ic_mail, "反馈箱", idx++ < total - 1, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        // 反馈/许愿/举报合并在一个箱子里（红点=待处理反馈+待处理举报）
                        // 2.6.3：箱子自己带 Page，顶栏右侧挂「回收站」入口
                        host.push(EvalPage.feedbackBoxPage(a, host));
                    }
                });
                fbLabelRef[0] = fbLabel;
            }
            menuItem(a, menu, R.drawable.ic_chat, "意见反馈", idx++ < total - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(EvalPage.feedback(a), "意见反馈", true));
                }
            });
            menuItem(a, menu, R.drawable.ic_refresh, "检查更新", idx++ < total - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Version.check(a, true, new Runnable() {
                        @Override
                        public void run() {
                        }
                    });
                }
            });
            menuItem(a, menu, R.drawable.ic_info, "关于与致谢", idx++ < total - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(about(a, host), "关于与致谢", true));
                }
            });
            menuItem(a, menu, R.drawable.ic_heart_line, "支持一下作者吧~", idx++ < total - 1, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(appreciate(a, host), "支持一下作者吧~", true));
                }
            });
            menuItem(a, menu, R.drawable.ic_logout, "退出登录", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    logout(a, host);
                }
            });
        } else {
            menuItem(a, menu, R.drawable.ic_chat, "意见反馈", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.toast(a, "登录后才能反馈");
                }
            });
            menuItem(a, menu, R.drawable.ic_refresh, "检查更新", true, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Version.check(a, true, new Runnable() {
                        @Override
                        public void run() {
                        }
                    });
                }
            });
            menuItem(a, menu, R.drawable.ic_info, "关于与致谢", false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    host.push(new MainActivity.Page(about(a, host), "关于与致谢", true));
                }
            });
        }
        inner.addView(menu);

        if (on) {
            final Runnable applyBadges = new Runnable() {
                @Override
                public void run() {
                    TextView ml = msgLabelRef[0];
                    if (ml != null) {
                        int n = BadgeCenter.msgUnread();
                        labelDot(a, ml, n > 0);
                        if (n > 0) {
                            ml.setText("消息 · " + n + " 条新消息");
                            ml.setTextColor(Ui.DANGER);
                        } else {
                            ml.setText("消息");
                            ml.setTextColor(Ui.TEXT_MAIN);
                        }
                    }
                    TextView fb = fbLabelRef[0];
                    if (fb != null) labelDot(a, fb, BadgeCenter.adminPending() > 0);
                }
            };
            final BadgeCenter.Listener badgeListener = new BadgeCenter.Listener() {
                @Override
                public void onBadge(int msgUnread, int adminPending) {
                    applyBadges.run();
                }
            };
            menu.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                    BadgeCenter.addListener(badgeListener);
                    applyBadges.run();
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    BadgeCenter.removeListener(badgeListener);
                }
            });
            if (BadgeCenter.ready()) applyBadges.run();
        }

        TextView ver = Ui.tv(a, "哈威工具箱 · v" + Version.localVer(a), 11, Ui.TEXT_HINT, false);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(0, Ui.dp(a, 24), 0, Ui.dp(a, 10));
        inner.addView(ver);

        return Ui.scrollTight(a, inner);
    }

    /** 三宫格里的一格，返回数字那个 TextView。 */
    static TextView statCell(Activity a, LinearLayout row, String num, String label) {
        return statCell(a, row, num, label, Ui.BRAND);
    }

    static TextView statCell(Activity a, LinearLayout row, String num, String label, int accent) {
        LinearLayout cell = Ui.column(a);
        cell.setGravity(Gravity.CENTER);
        cell.setBackground(Ui.stroke(Ui.CARD_BG, 16, Ui.BORDER, 1, a));
        cell.setPadding(0, Ui.dp(a, 13), 0, Ui.dp(a, 13));

        TextView n = Ui.tv(a, num, 19, accent, true);
        n.setGravity(Gravity.CENTER);
        cell.addView(n);
        TextView l = Ui.tv(a, label, 11, Ui.TEXT_HINT, false);
        l.setGravity(Gravity.CENTER);
        l.setPadding(0, Ui.dp(a, 4), 0, 0);
        cell.addView(l);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (row.getChildCount() > 0) lp.leftMargin = Ui.dp(a, 10);
        row.addView(cell, lp);
        return n;
    }

    /** 菜单一行 + 分隔线。 */
    static void menuItem(Activity a, LinearLayout box, int icon, String label,
                         boolean line, View.OnClickListener click) {
        menuItemT(a, box, icon, label, line, click);
    }

    /** 同 menuItem，但把标签 TextView 交出去——「消息」要异步改文字报未读数。 */
    static TextView menuItemT(Activity a, LinearLayout box, int icon, String label,
                              boolean line, View.OnClickListener click) {        LinearLayout r = Ui.row(a);
        r.setPadding(Ui.dp(a, 16), Ui.dp(a, 15), Ui.dp(a, 16), Ui.dp(a, 15));
        r.setClickable(true);
        r.setOnClickListener(click);

        r.addView(Ui.iconBox(a, icon, 30, 0xFFF3F6FA, 9));
        TextView t = Ui.tv(a, label, Tokens.T.BODY, Ui.TEXT_MAIN, false);
        t.setPadding(Ui.dp(a, 12), 0, 0, 0);
        r.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(Ui.icon(a, R.drawable.ic_chevron, 16, 0xFFC3CCDA));
        box.addView(r);

        if (line) {
            View d = new View(a);
            d.setBackgroundColor(Ui.BORDER);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 1));
            lp.leftMargin = Ui.dp(a, 58);
            d.setLayoutParams(lp);
            box.addView(d);
        }
        return t;
    }

    /** 菜单 label 右侧红点：区分底栏红点来源（消息=未读、反馈箱/举报处理=待处理）。 */
    static void labelDot(Activity a, TextView t, boolean on) {
        android.graphics.drawable.Drawable d = null;
        if (on) {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(0xFFE53E3E);
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setSize(Ui.dp(a, 8), Ui.dp(a, 8));
            d = g;
        }
        t.setCompoundDrawablePadding(Ui.dp(a, 6));
        t.setCompoundDrawablesWithIntrinsicBounds(null, null, d, null);
    }

    static String initial(String nick) {
        return Ui.firstChar(nick);
    }

    /**
     * 当前头像：有自定义图就显示图，否则用昵称首字。
     * 点击由调用方挂（「我的」直接选图，编辑资料页选完要回到自己）。
     */
    static android.widget.FrameLayout avatarBox(Activity a, int sizeDp) {
        int size = Ui.dp(a, sizeDp);
        android.widget.FrameLayout box = new android.widget.FrameLayout(a);
        java.io.File f = avatarFile(a);
        android.graphics.Bitmap bm = f.exists()
                ? android.graphics.BitmapFactory.decodeFile(f.getPath()) : null;
        if (bm != null) {
            android.widget.ImageView iv = new android.widget.ImageView(a);
            androidx.core.graphics.drawable.RoundedBitmapDrawable rd =
                    androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
                            .create(a.getResources(), bm);
            rd.setCornerRadius(Ui.dp(a, 20));
            iv.setImageDrawable(rd);
            box.addView(iv, new android.widget.FrameLayout.LayoutParams(size, size));
        } else if (avatarVer(a) > 0 && uid(a) > 0) {
            // 本机没留图（换机/清过数据）但服务端有：直接拉网图
            box.addView(Avatars.view(a, sizeDp, uid(a), avatarVer(a), nick(a)),
                    new android.widget.FrameLayout.LayoutParams(size, size));
        } else {
            TextView av = Ui.tv(a, initial(nick(a)), sizeDp >= 56 ? 22 : 20, 0xFFFFFFFF, true);
            av.setGravity(Gravity.CENTER);
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{0xFF3E8BD8, 0xFF1A4E86});
            g.setCornerRadius(Ui.dp(a, 20));
            av.setBackground(g);
            box.addView(av, new android.widget.FrameLayout.LayoutParams(size, size));
        }
        return box;
    }

    /** 服务端记着的头像版本号：>0 说明有网图可拉，0 表示还没传过。 */
    static long avatarVer(Context c) {
        return sp(c).getLong("avatar_ver", 0);
    }

    /**
     * 把本机头像压成小图传到服务端，别人的评价列表里就能看到。
     * 没登录就只存本机（原来那样），登录后 loadMe 会补传一次。
     */
    static void uploadAvatar(final Activity a, final TextView tip) {
        final java.io.File f = avatarFile(a);
        if (!loggedIn(a) || !f.exists()) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    android.graphics.BitmapFactory.decodeFile(f.getPath(), o);
                    int sample = 1;
                    while (Math.max(o.outWidth, o.outHeight) / sample > 256) sample *= 2;
                    android.graphics.BitmapFactory.Options o2 = new android.graphics.BitmapFactory.Options();
                    o2.inSampleSize = sample;
                    android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(f.getPath(), o2);
                    if (bm == null) throw new IllegalStateException("decode");
                    // 只缩不放：头像框只有几十 dp，256 见方足够
                    int w = bm.getWidth();
                    int h = bm.getHeight();
                    int max = Math.max(w, h);
                    if (max > 256) {
                        float s = 256f / max;
                        bm = android.graphics.Bitmap.createScaledBitmap(bm,
                                Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
                    }
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    bm.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bo);
                    String b64 = android.util.Base64.encodeToString(bo.toByteArray(),
                            android.util.Base64.NO_WRAP);
                    String body = "{\"data\":\"" + b64 + "\",\"mime\":\"image/jpeg\"}";
                    Net.call("POST", "/api/me/avatar", body, token(a), new Net.Cb() {
                        @Override
                        public void ok(Object json) {
                            Map<String, Object> m = Net.Json.obj(json);
                            long ver = (long) Net.Json.num(m, "ver", 0);
                            if (ver > 0) sp(a).edit().putLong("avatar_ver", ver).apply();
                        }

                        @Override
                        public void fail(String msg) {
                            // 上传失败不影响本机用；下次进「我的」会再补
                        }
                    });
                } catch (Throwable t) {
                    if (tip != null) {
                        tip.post(new Runnable() {
                            @Override
                            public void run() {
                                tip.setText("头像只存在本机，没能同步给其他同学（可稍后再试）");
                            }
                        });
                    }
                }
            }
        }).start();
    }

    static String seqText(Context c) {
        int s = seq(c);
        return String.format(java.util.Locale.US, "%05d", s);
    }

    static String joinText(Context c) {
        long t = joinAt(c);
        if (t <= 0) return "刚加入";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd",
                java.util.Locale.US);
        return f.format(new java.util.Date(t)) + " 加入";
    }

    /** 贡献值（2.3.1）：/api/contribution，= 加入天数 + 发评价×1.5 + 添加老师/课程。 */
    static void loadContribution(final Activity a, final TextView v, final TextView vDays) {
        Net.call("GET", "/api/contribution", null, token(a), new Net.Cb() {
            @Override
            public void ok(Object body) {
                Map<String, Object> m = Net.Json.obj(body);
                Map<String, Object> c = Net.Json.obj(m.get("contribution"));
                if (c == null) return;
                cachePut(a, "contrib", c);
                fillContribution(v, vDays, c);
            }

            @Override
            public void fail(String msg) {
            }
        });
    }

    /** 把贡献值写到两宫格（缓存秒显和网络回包共用）。 */
    static void fillContribution(TextView v, TextView vDays, Map<String, Object> c) {
        final double score = Net.Json.num(c, "score", 0);
        final long days = (long) Net.Json.num(c, "days", 0);
        final long rank = (long) Net.Json.num(c, "rank", 0);
        v.post(new Runnable() {
            @Override
            public void run() {
                v.setText(score == Math.floor(score)
                        ? String.valueOf((long) score)
                        : String.valueOf(score));
            }
        });
        final TextView label = statLabel(v);
        if (label != null) {
            label.post(new Runnable() {
                @Override
                public void run() {
                    label.setText(rank > 0 ? "贡献值 · 第 " + rank + " 名" : "贡献值");
                }
            });
        }
        // 加入天数以后端 users.created_at 为准（本地 joinAt 重装后会漂）
        if (vDays != null) {
            vDays.post(new Runnable() {
                @Override
                public void run() {
                    vDays.setText(String.valueOf(days));
                }
            });
        }
    }

    /** 两宫格统计卡里数字下方的小标题。 */
    static TextView statLabel(TextView value) {
        if (value == null) return null;
        View parent = (View) value.getParent();
        if (parent instanceof LinearLayout && ((LinearLayout) parent).getChildCount() > 1) {
            View label = ((LinearLayout) parent).getChildAt(1);
            if (label instanceof TextView) return (TextView) label;
        }
        return null;
    }

    /** 拉 /api/me 顺手刷新管理员标记（0/1，之前按 boolean 解析会一直是 false）。 */
    static void loadMe(final Activity a) {
        loadMe(a, null);
    }

    static void loadMe(final Activity a, final Runnable after) {
        Net.call("GET", "/api/me", null, token(a), new Net.Cb() {
            @Override
            public void ok(Object body) {
                Map<String, Object> m = Net.Json.obj(body);
                Map<String, Object> uu = Net.Json.obj(m.get("user"));
                if (uu != null) {
                    boolean adm = Net.Json.bool(uu, "is_admin", false);
                    SharedPreferences.Editor e = sp(a).edit();
                    e.putBoolean("admin", adm);
                    e.putBoolean("ops", Net.Json.bool(uu, "is_ops", false));
                    // 2.5.9：服务端头像版本号；本机有图但服务端没有（先设头像后登录）就补传一次
                    long ver = (long) Net.Json.num(uu, "avatar_ver", 0);
                    e.putLong("avatar_ver", ver);
                    e.putString("title", Net.Json.str(uu, "title", ""));
                    e.putString("title_icon", Net.Json.str(uu, "title_icon", ""));
                    e.putString("title_color_from", Net.Json.str(uu, "title_color_from", "#2B6CB0"));
                    e.putString("title_color_to", Net.Json.str(uu, "title_color_to", "#1A4E86"));
                    e.putString("title_text_color", Net.Json.str(uu, "title_text_color", "#FFFFFF"));
                    e.apply();
                    if (ver == 0 && avatarFile(a).exists()) uploadAvatar(a, null);
                    if (after != null) a.runOnUiThread(after);
                }
            }

            @Override
            public void fail(String msg) {
            }
        });
    }

    /** 「我的」姓名后的称号徽章；数据由 /api/me 缓存到本地。 */
    private static void applyMyTitle(final Activity a, final LinearLayout box) {
        if (box == null) return;
        box.removeAllViews();
        SharedPreferences p = sp(a);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("title", p.getString("title", ""));
        row.put("title_icon", p.getString("title_icon", ""));
        row.put("title_color_from", p.getString("title_color_from", "#2B6CB0"));
        row.put("title_color_to", p.getString("title_color_to", "#1A4E86"));
        row.put("title_text_color", p.getString("title_text_color", "#FFFFFF"));
        View chip = TitlePage.chip(a, row);
        if (chip != null) box.addView(chip);
    }

    /** 我添加的课程。 */
    public static View myCourses(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        final LinearLayout box = Ui.column(a);
        inner.addView(box);
        box.addView(Ui.skeleton(a, 64));
        box.addView(Ui.skeleton(a, 64));

        final long me = uid(a);
        Net.call("GET", "/api/courses?sort=new", null, null, new Net.Cb() {
            @Override
            public void ok(Object body) {
                List<Object> arr = Net.Json.arr(Net.Json.obj(body), "courses");
                box.removeAllViews();
                int n = 0;
                if (arr != null) {
                    for (int i = 0; i < arr.size(); i++) {
                        final Map<String, Object> c = Net.Json.obj(arr.get(i));
                        if ((long) Net.Json.num(c, "created_by", 0) != me) continue;
                        n++;
                        String name = Net.Json.str(c, "name", "");
                        String hours = Net.Json.str(c, "hours", "");
                        box.addView(Ui.rowItem(a, R.drawable.ic_book, name,
                                hours.length() > 0 && !hours.equals("0") ? hours + " 课时" : "课程",
                                null, new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        host.push(new MainActivity.Page(
                                                EvalPage.course(a, host,
                                                        (long) Net.Json.num(c, "id", 0),
                                                        Net.Json.str(c, "name", ""), null),
                                                Net.Json.str(c, "name", ""), true));
                                    }
                                }));
                    }
                }
                if (n == 0) {
                    box.addView(Ui.empty(a, R.drawable.ic_book, "还没有添加过课程",
                            "在课程评价页右下角可以添加", null, null));
                }
            }

            @Override
            public void fail(String msg) {
                box.removeAllViews();
                box.addView(Ui.empty(a, R.drawable.ic_cloud_off, "网络不太好", msg, "重试", null));
            }
        });

        return Ui.scroll(a, inner);
    }

    /** 关于与致谢：版本、更新日志、网络自检、致谢名单。 */
    public static View about(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);

        LinearLayout ver = Ui.card(a);
        ver.addView(Ui.cardHead(a, "版本", ""));
        ver.addView(kv(a, "当前版本", Version.localVer(a)));
        ver.addView(kv(a, "网页版版本", Version.lastSeenVer(a)));
        inner.addView(ver);

        LinearLayout tools = Ui.column(a);
        tools.setBackground(Ui.stroke(Ui.CARD_BG, 18, Ui.BORDER, 1, a));
        menuItem(a, tools, R.drawable.ic_help, "使用说明与常见问题", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(HelpPage.build(a, host), "使用说明与常见问题", true));
            }
        });
        menuItem(a, tools, R.drawable.ic_list, "更新日志", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(Docs.logs(a), "更新日志", true));
            }
        });
        menuItem(a, tools, R.drawable.ic_globe, "网络自检", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(NetDiag.panel(a), "网络自检", true));
            }
        });
        inner.addView(tools);

        LinearLayout credit = Ui.card(a);
        credit.addView(Ui.cardHead(a, "感谢以下同学在项目初期做出的贡献", ""));
        // 2.4.2 致谢名单：三列网格，只放名字（加粗放大），不留头像
        // 「)」和「x」是两位同学的真实昵称：2.8.14 曾误当成碎片删掉，这里恢复。
        String[] patrons = {"季秋羽", "路飞", "千夏", "_aso_", ")", "x", "长空", "栋梁之才", "墩猫"};
        int per = 3;
        for (int row = 0; row < (patrons.length + per - 1) / per; row++) {
            LinearLayout lr = Ui.row(a);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(a, row == 0 ? 8 : 12);
            lr.setLayoutParams(rlp);
            for (int c = 0; c < per; c++) {
                int idx = row * per + c;
                LinearLayout item = Ui.row(a);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (c < per - 1) ilp.rightMargin = Ui.dp(a, 10);
                item.setLayoutParams(ilp);
                if (idx < patrons.length) {
                    item.addView(Ui.tv(a, patrons[idx], 14.5f, Ui.TEXT_MAIN, true),
                            new LinearLayout.LayoutParams(0,
                                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                }
                lr.addView(item);
            }
            credit.addView(lr);
        }

        // 赞赏名单：三列小卡片，名字在上、金额在下
        LinearLayout hr = Ui.row(a);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hrlp.topMargin = Ui.dp(a, 18);
        hr.setLayoutParams(hrlp);
        View lineL = new View(a);
        lineL.setBackgroundColor(0xFFE6EBF1);
        hr.addView(lineL, new LinearLayout.LayoutParams(0, Ui.dp(a, 1), 1f));
        TextView tag = Ui.tv(a, "赞赏", 12.5f, Ui.TEXT_HINT, false);
        tag.setPadding(Ui.dp(a, 10), 0, Ui.dp(a, 10), 0);
        hr.addView(tag);
        View lineR = new View(a);
        lineR.setBackgroundColor(0xFFE6EBF1);
        hr.addView(lineR, new LinearLayout.LayoutParams(0, Ui.dp(a, 1), 1f));
        credit.addView(hr);

        String[][] tips = {
                {"南下", "20元"},
                {"不吃芝士🧀", "20元"},
                {"风", "0.14元"},
                {"清弦", "5元"},
                {"片叶沾身", "5元"},
                {"Isac", "5元"},
                {"Toward dusk", "30元"},
                {"Chromium", "30元"}
        };
        int tipPer = 3;
        for (int row = 0; row < (tips.length + tipPer - 1) / tipPer; row++) {
            LinearLayout lr = Ui.row(a);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(a, row == 0 ? 10 : 8);
            lr.setLayoutParams(rlp);
            for (int c = 0; c < tipPer; c++) {
                int idx = row * tipPer + c;
                LinearLayout item = Ui.column(a);
                item.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (c < tipPer - 1) ilp.rightMargin = Ui.dp(a, 8);
                item.setLayoutParams(ilp);
                if (idx < tips.length) {
                    item.setBackground(Ui.shape(0xFFF6F8FA, 10, a));
                    item.setPadding(Ui.dp(a, 6), Ui.dp(a, 10), Ui.dp(a, 6), Ui.dp(a, 10));
                    item.addView(Ui.tv(a, tips[idx][0], 14f, Ui.TEXT_MAIN, true));
                    TextView amount = Ui.tv(a, tips[idx][1], 11.5f, Ui.TEXT_HINT, false);
                    amount.setPadding(0, Ui.dp(a, 2), 0, 0);
                    item.addView(amount);
                }
                lr.addView(item);
            }
            credit.addView(lr);
        }

        TextView note = Ui.tv(a,
                "所有赞赏都将作为项目经费。累计赞赏满 20 元，可私信橘猫定制专属【红色渐变称号】（1-8字，审核后永久展示）。如果想匿名或修改展示昵称，请联系橘猫，感谢各位支持~",
                12f, Ui.TEXT_HINT, false);
        note.setGravity(Gravity.CENTER);
        note.setLineSpacing(Ui.dp(a, 2), 1f);
        note.setPadding(Ui.dp(a, 4), Ui.dp(a, 14), Ui.dp(a, 4), 0);
        credit.addView(note);
        inner.addView(credit);

        return Ui.scroll(a, inner);
    }

    static View kv(Activity a, String k, String v) {
        LinearLayout r = Ui.row(a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 8);
        r.setLayoutParams(lp);
        r.addView(Ui.tv(a, k, 13, Ui.TEXT_SUB, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = Ui.tv(a, v, 13, Ui.TEXT_MAIN, false);
        val.setGravity(Gravity.END);
        r.addView(val);
        return r;
    }

    static View rowLink(Activity a, String text, View.OnClickListener click) {
        TextView t = Ui.tv(a, text, 14, Ui.TEXT_MAIN, false);
        t.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 2));
        t.setClickable(true);
        t.setOnClickListener(click);
        return t;
    }

    // ================= 修改密码 =================

    public static View password(final Activity a) {
        LinearLayout inner = Ui.column(a);
        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "修改密码"));

        final EditText old = Ui.input(a, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText nw = Ui.input(a, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(Ui.fieldRow(a, "当前密码", null, old));
        card.addView(Ui.fieldRow(a, "新密码", null, nw));

        final TextView err = Ui.tv(a, "", 12.5f, 0xFFC53030, false);
        err.setPadding(0, Ui.dp(a, 8), 0, 0);
        card.addView(err);

        final TextView btn = Ui.button(a, "确认修改", Ui.BRAND);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 14);
        btn.setLayoutParams(lp);
        card.addView(btn);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String o = old.getText().toString(), n = nw.getText().toString();
                if (o.length() == 0 || n.length() == 0) {
                    err.setText("两个密码都要填");
                    return;
                }
                Ui.busy(btn, true, "提交中…");
                String body = "{\"old\":\"" + esc(o) + "\",\"new\":\"" + esc(n) + "\"}";
                Net.call("POST", "/api/me/password", body, token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        Ui.busy(btn, false, null);
                        Ui.toast(a, "密码已修改");
                    }

                    @Override
                    public void fail(String msg) {
                        Ui.busy(btn, false, null);
                        err.setText(msg);
                    }
                });
            }
        });
        inner.addView(card);
        return Ui.scroll(a, inner);
    }

    // ================= 编辑资料 =================

    public static View profile(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        // 顶部工具栏已经显示「编辑资料」，页内不再重复标题

        // ---- 头像（2.3.0 曾挂在「我的」点头像上，2.3.1 改为编辑资料页内入口）----
        LinearLayout avCard = Ui.card(a);
        avCard.addView(Ui.sectionTitle(a, "头像"));
        LinearLayout avRow = new LinearLayout(a);
        avRow.setOrientation(LinearLayout.HORIZONTAL);
        avRow.setGravity(Gravity.CENTER_VERTICAL);
        avRow.addView(avatarBox(a, 48));
        TextView avTip = Ui.hint(a, loggedIn(a)
                ? "换完会同步到服务器，评价列表里的同学都能看到。"
                : "登录后会同步到服务器，其他同学也能看到。");
        LinearLayout.LayoutParams avTipLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        avTipLp.leftMargin = Ui.dp(a, 12);
        avTip.setLayoutParams(avTipLp);
        avRow.addView(avTip);
        avCard.addView(avRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView avBtn = Ui.button(a, "更换头像", Ui.BRAND);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        avLp.topMargin = Ui.dp(a, 12);
        avBtn.setLayoutParams(avLp);
        avCard.addView(avBtn);
        avBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                reopenProfile = true;
                host.pickAvatar();
            }
        });
        inner.addView(avCard);

        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "昵称"));

        final EditText nameIn = Ui.input(a, nick(a), InputType.TYPE_CLASS_TEXT);
        nameIn.setHint("昵称");
        card.addView(Ui.fieldRow(a, "昵称", null, nameIn));

        TextView tip = Ui.hint(a, "2–16 个字，不能和别人重复。改名后要用新昵称登录，密码不变。");
        tip.setPadding(0, Ui.dp(a, 6), 0, 0);
        card.addView(tip);

        final TextView err = Ui.tv(a, "", 12.5f, 0xFFC53030, false);
        err.setPadding(0, Ui.dp(a, 8), 0, 0);
        card.addView(err);

        final TextView btn = Ui.button(a, "保存昵称", Ui.BRAND);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 12);
        btn.setLayoutParams(lp);
        card.addView(btn);
        inner.addView(card);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String nm = nameIn.getText().toString().trim();
                if (nm.length() < 2 || nm.length() > 16) {
                    err.setText("昵称要 2–16 个字");
                    return;
                }
                Ui.busy(btn, true, "保存中…");
                String body = "{\"nickname\":\"" + esc(nm) + "\"}";
                Net.call("POST", "/api/me/profile", body, token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        Map<String, Object> m = Net.Json.obj(json);
                        Account.save(a, token(a), Net.Json.obj(m.get("user")));
                        Ui.toast(a, "昵称已改为 " + Account.nick(a));
                        err.setText("");
                    }

                    @Override
                    public void fail(String msg) {
                        Ui.busy(btn, false, null);
                        err.setText(msg);
                    }
                });
            }
        });

        // ---- 修改密码（2.3.0 并入编辑资料）----
        LinearLayout pwCard = Ui.card(a);
        pwCard.addView(Ui.sectionTitle(a, "修改密码"));
        final EditText old = Ui.input(a, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        final EditText nw = Ui.input(a, "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pwCard.addView(Ui.fieldRow(a, "当前密码", null, old));
        pwCard.addView(Ui.fieldRow(a, "新密码", null, nw));

        final TextView pwErr = Ui.tv(a, "", 12.5f, 0xFFC53030, false);
        pwErr.setPadding(0, Ui.dp(a, 8), 0, 0);
        pwCard.addView(pwErr);

        final TextView pwBtn = Ui.button(a, "确认修改密码", Ui.BRAND);
        LinearLayout.LayoutParams plp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp2.topMargin = Ui.dp(a, 12);
        pwBtn.setLayoutParams(plp2);
        pwCard.addView(pwBtn);
        inner.addView(pwCard);

        pwBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String o = old.getText().toString(), pwn = nw.getText().toString();
                if (o.length() == 0 || pwn.length() == 0) {
                    pwErr.setText("两个密码都要填");
                    return;
                }
                Ui.busy(pwBtn, true, "提交中…");
                String body = "{\"old\":\"" + esc(o) + "\",\"new\":\"" + esc(pwn) + "\"}";
                Net.call("POST", "/api/me/password", body, token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        Ui.busy(pwBtn, false, null);
                        pwErr.setText("");
                        old.setText("");
                        nw.setText("");
                        Ui.toast(a, "密码已修改");
                    }

                    @Override
                    public void fail(String msg) {
                        Ui.busy(pwBtn, false, null);
                        pwErr.setText(msg);
                    }
                });
            }
        });

        return Ui.scroll(a, inner);
    }

    /** 退出登录：清本地凭据，回「我的」未登录态。 */
    static void logout(final Activity a, final MainActivity host) {
        Ui.confirm(a, "退出登录", "退出后要重新输入昵称和密码才能写评价。", "退出", new Runnable() {
            @Override
            public void run() {
                Net.call("POST", "/api/auth/logout", "{}", token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        clear(a);
                        Ui.toast(a, "已退出登录");
                        host.refreshTab();
                    }

                    @Override
                    public void fail(String msg) {
                        // 服务端连不上也得让用户退出，否则卡在登录态换不了号
                        clear(a);
                        Ui.toast(a, "已退出登录（本地凭据已清除）");
                        host.refreshTab();
                    }
                });
            }
        });
    }

    // ================= 赞赏（2.3.0） =================

    /** 「支持一下作者吧~」：赞赏码 + 自愿说明。 */
    public static View appreciate(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);

        LinearLayout card = Ui.card(a);
        card.setGravity(Gravity.CENTER);

        android.widget.ImageView qr = new android.widget.ImageView(a);
        qr.setImageResource(R.drawable.appreciate_qr);
        qr.setAdjustViewBounds(true);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.leftMargin = Ui.dp(a, 24);
        qlp.rightMargin = Ui.dp(a, 24);
        qlp.topMargin = Ui.dp(a, 8);
        qr.setLayoutParams(qlp);
        card.addView(qr);

        TextView tip = Ui.tv(a, "赞赏完全自愿，不影响所有功能正常使用，感谢您的支持❤️",
                13f, Ui.TEXT_SUB, false);
        tip.setGravity(Gravity.CENTER);
        tip.setLineSpacing(Ui.dp(a, 4), 1f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(a, 16);
        tip.setLayoutParams(tlp);
        card.addView(tip);
        TextView tip2 = Ui.tv(a, "累计赞赏满20元，可私信管理员解锁红色定制称号（截图发到许愿箱）",
                13f, Ui.TEXT_SUB, false);
        tip2.setGravity(Gravity.CENTER);
        tip2.setLineSpacing(Ui.dp(a, 4), 1f);
        LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp2.topMargin = Ui.dp(a, 8);
        tip2.setLayoutParams(tlp2);
        card.addView(tip2);
        inner.addView(card);

        TextView sub = Ui.hint(a, "请截图前往微信识别二维码 · 橘猫QAQ");
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(a, 14), 0, 0);
        inner.addView(sub);

        return Ui.scroll(a, inner);
    }

    // ================= 成员管理（管理员） =================

    /** 重置某个成员的密码。 */
    static void resetPw(final Activity a, final MainActivity host, final long uid, String name) {
        final android.widget.EditText in = Ui.input(a, "", android.text.InputType.TYPE_CLASS_TEXT);
        in.setHint("新密码（至少 8 位）");
        LinearLayout wrap = Ui.column(a);
        wrap.addView(in);
        Ui.fancyDialog(a, "重置 " + name + " 的密码", wrap,
                new String[]{"取消", "确定"}, new int[]{0, 1},
                new View.OnClickListener[]{
                        null,
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                String pw = in.getText().toString().trim();
                                if (pw.length() < 8) {
                                    Ui.toast(a, "密码至少要 8 位");
                                    return;
                                }
                                String body = "{\"password\":\"" + pw.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}";
                                Net.call("POST", "/api/users/" + uid + "/password", body, token(a),
                                        new Net.Cb() {
                                            @Override
                                            public void ok(Object json) {
                                                Ui.toast(a, "密码已重置");
                                            }

                                            @Override
                                            public void fail(String msg) {
                                                Ui.toast(a, msg);
                                            }
                                        });
                            }
                        }
                });
    }

    /** 删除某个成员。 */
    static void delMember(final Activity a, final MainActivity host, final long uid, String name) {
        Ui.confirm(a, "删除成员", "确定删除「" + name + "」？该账号的评价也会一并删除，无法恢复。",
                "删除", new Runnable() {
                    @Override
                    public void run() {
                        Net.call("DELETE", "/api/users/" + uid, null, token(a), new Net.Cb() {
                            @Override
                            public void ok(Object json) {
                                Ui.toast(a, "已删除");
                                host.replace(new MainActivity.Page(members(a, host), "成员管理", true));
                            }

                            @Override
                            public void fail(String msg) {
                                Ui.toast(a, msg);
                            }
                        });
                    }
                });
    }
    public static View members(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);
        final LinearLayout list = Ui.column(a);

        final EditText q = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        q.setHint("搜索昵称或编号");
        q.setHintTextColor(Ui.TEXT_HINT);
        q.setSingleLine(true);
        q.setTextSize(13.5f);
        q.setBackground(Ui.stroke(Ui.CARD_BG, 20, Ui.BORDER, 1, a));
        q.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
        q.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 40)));
        inner.addView(q);

        final TextView count = Ui.tv(a, "", 12, Ui.TEXT_HINT, false);
        count.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 2));
        inner.addView(count);

        final LinearLayout pager = Ui.row(a);
        final TextView prev = Ui.buttonSoft(a, "上一页");
        final TextView next = Ui.buttonSoft(a, "下一页");
        final TextView last = Ui.buttonSoft(a, "末页");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        plp.rightMargin = Ui.dp(a, 6);
        pager.addView(prev, plp);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.rightMargin = Ui.dp(a, 6);
        pager.addView(next, nlp);
        pager.addView(last, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams pgp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pgp.topMargin = Ui.dp(a, 4);
        inner.addView(pager, pgp);

        TextView loading = Ui.tv(a, "加载中...", 13, Ui.TEXT_HINT, false);
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(0, Ui.dp(a, 30), 0, Ui.dp(a, 30));
        list.addView(loading);
        inner.addView(list);

        final List<Object> cache = new ArrayList<>();
        final int[] pageNo = {1};
        final int[] totalPages = {1};
        final int[] totalUsers = {0};
        final Runnable[] render = new Runnable[1];
        final Runnable[] loadUsers = new Runnable[1];

        render[0] = new Runnable() {
            @Override
            public void run() {
                list.removeAllViews();
                for (int i = 0; i < cache.size(); i++) {
                    list.addView(memberCard(a, host, Net.Json.obj(cache.get(i))));
                }
                String kw = q.getText().toString().trim();
                if (cache.isEmpty()) {
                    TextView empty = Ui.tv(a, kw.length() > 0 ? "没有匹配的成员" : "暂无成员",
                            13, Ui.TEXT_HINT, false);
                    empty.setGravity(Gravity.CENTER);
                    empty.setPadding(0, Ui.dp(a, 30), 0, Ui.dp(a, 30));
                    list.addView(empty);
                }
                count.setText("第 " + pageNo[0] + " / " + totalPages[0] + " 页 · 共 " +
                        totalUsers[0] + " 名成员" + (kw.length() > 0 ? " · 搜索：" + kw : ""));
                prev.setEnabled(pageNo[0] > 1);
                prev.setAlpha(pageNo[0] > 1 ? 1f : 0.4f);
                next.setEnabled(pageNo[0] < totalPages[0]);
                next.setAlpha(pageNo[0] < totalPages[0] ? 1f : 0.4f);
                last.setEnabled(pageNo[0] < totalPages[0]);
                last.setAlpha(pageNo[0] < totalPages[0] ? 1f : 0.4f);
            }
        };

        loadUsers[0] = new Runnable() {
            @Override
            public void run() {
                String kw = q.getText().toString().trim();
                String enc;
                try {
                    enc = java.net.URLEncoder.encode(kw, "UTF-8");
                } catch (Exception e) {
                    enc = "";
                }
                Net.call("GET", "/api/users?page=" + pageNo[0] + "&q=" + enc, null, token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        Map<String, Object> root = Net.Json.obj(json);
                        cache.clear();
                        cache.addAll(Net.Json.arr(root, "users"));
                        pageNo[0] = (int) Net.Json.num(root, "page", 1);
                        totalPages[0] = (int) Net.Json.num(root, "total_pages", 1);
                        totalUsers[0] = (int) Net.Json.num(root, "total", cache.size());
                        if (pageNo[0] < 1) pageNo[0] = 1;
                        if (totalPages[0] < 1) totalPages[0] = 1;
                        render[0].run();
                    }

                    @Override
                    public void fail(final String msg) {
                        list.removeAllViews();
                        list.addView(Ui.failBox(a, msg, new Runnable() {
                            @Override
                            public void run() {
                                Ui.showLoading(list, a);
                                loadUsers[0].run();
                            }
                        }));
                    }
                });
            }
        };

        q.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                pageNo[0] = 1;
                q.removeCallbacks(loadUsers[0]);
                q.postDelayed(loadUsers[0], 280);
            }
        });
        prev.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pageNo[0] > 1) {
                    pageNo[0]--;
                    loadUsers[0].run();
                }
            }
        });
        next.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pageNo[0] < totalPages[0]) {
                    pageNo[0]++;
                    loadUsers[0].run();
                }
            }
        });
        last.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pageNo[0] < totalPages[0]) {
                    pageNo[0] = totalPages[0];
                    loadUsers[0].run();
                }
            }
        });
        loadUsers[0].run();

        return Ui.scroll(a, inner);
    }

    /** 成员卡片（列表项）。 */
    private static View memberCard(final Activity a, final MainActivity host, final Map<String, Object> u) {
        final long uid = (long) Net.Json.num(u, "id", 0);
        long seq = (long) Net.Json.num(u, "seq", 0);
        String nm = Net.Json.str(u, "nickname", "（无昵称）");
        boolean adm = Net.Json.bool(u, "is_admin", false);
        boolean banned = "banned".equals(Net.Json.str(u, "status", ""));
        LinearLayout card = Ui.card(a);
        // 2.4.2 彩色首字兜底；2.8.11 起服务端有头像就显示真图（/api/avatar/<id>?v=<ver>）
        LinearLayout head = Ui.row(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        View av = Avatars.view(a, 38, uid, (long) Net.Json.num(u, "avatar_ver", 0), nm);
        LinearLayout.LayoutParams avlp = new LinearLayout.LayoutParams(
                Ui.dp(a, 38), Ui.dp(a, 38));
        avlp.rightMargin = Ui.dp(a, 10);
        avlp.topMargin = Ui.dp(a, 2);
        avlp.gravity = Gravity.TOP;
        head.addView(av, avlp);
        LinearLayout col = Ui.column(a);
        col.addView(Ui.tv(a, nm + (banned ? "（已封禁）" : ""), 15, Ui.TEXT_MAIN, true));
        // 用户认的是「编号」，不是数据库 id
        TextView sub = Ui.tv(a, (adm ? "管理员" : "成员") + " · #"
                + String.format(java.util.Locale.US, "%05d", seq), 12, Ui.TEXT_HINT, false);
        sub.setPadding(0, Ui.dp(a, 3), 0, 0);
        col.addView(sub);

        LinearLayout ops = Ui.row(a);
        LinearLayout.LayoutParams opslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        opslp.topMargin = Ui.dp(a, 10);
        ops.setLayoutParams(opslp);
        TextView msg = Ui.buttonSoft(a, "发消息");
        msg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(MemberChat.build(a, uid, nm), "消息", true));
            }
        });
        ops.addView(msg);
        TextView rp = Ui.buttonSoft(a, "重置密码");
        LinearLayout.LayoutParams rplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rplp.leftMargin = Ui.dp(a, 10);
        rp.setLayoutParams(rplp);
        rp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resetPw(a, host, uid, Net.Json.str(u, "nickname", "该成员"));
            }
        });
        ops.addView(rp);
        TextView del = Ui.buttonSoft(a, "删除");
        del.setTextColor(0xFFC53030);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.leftMargin = Ui.dp(a, 10);
        del.setLayoutParams(dlp);
        del.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                delMember(a, host, uid, Net.Json.str(u, "nickname", "该成员"));
            }
        });
        ops.addView(del);
        col.addView(ops);
        head.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(head);
        return card;
    }
}
