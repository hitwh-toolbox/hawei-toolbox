package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 评价相关的全部页面：
 * 老师/课程列表与详情、写评价、我的评价、成员管理、反馈箱、举报处理、红榜。
 */
public class EvalPage {

    static final String[] SORTS = {"avg", "count", "new", "mine"};
    static final String[] SORT_LABELS = {"按评分", "按评价数", "按最新", "未评价优先"};

    /** 排序接口参数：默认降序；「未评价优先」本身没有方向，不传 dir。 */
    static String sortQuery(int sort, boolean desc) {
        return SORTS[sort] + (sort == 3 ? "" : "&dir=" + (desc ? "desc" : "asc"));
    }

    /** 当前选中的排序 chip 带上 ↓/↑，其它保持原名。 */
    static String[] sortLabels(int sort, boolean desc) {
        String[] labels = SORT_LABELS.clone();
        if (sort != 3) labels[sort] = labels[sort] + (desc ? " ↓" : " ↑");
        return labels;
    }

    static int cmpLong(long a, long b) {
        return a < b ? -1 : (a > b ? 1 : 0);
    }

    static int cmpDouble(double a, double b) {
        return a < b ? -1 : (a > b ? 1 : 0);
    }

    /** false 在前、true 在后。 */
    static int cmpBool(boolean a, boolean b) {
        return a == b ? 0 : (a ? 1 : -1);
    }

    /** 列表里的 mine 是布尔值，Net.Json.lng 不认 Boolean，这里单独转一下。 */
    static long mineFlag(Map<String, Object> row) {
        Object v = row == null ? null : row.get("mine");
        if (v instanceof Boolean) return ((Boolean) v) ? 1 : 0;
        return Net.Json.lng(row, "mine", 0);
    }

    /**
     * 本地排序。列表接口已经把 avg / n / last_at / mine 带回来了，
     * 排序规则和服务端保持一致；切换排序不再发网络请求。
     * n=0 的「暂无评分」永远排在最后；按评价数升序时除外（0 条本来就该在前）。
     */
    static void sortRows(final List<Map<String, Object>> rows, final int sort, final boolean desc) {
        Collections.sort(rows, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                long an = Net.Json.lng(a, "n", 0);
                long bn = Net.Json.lng(b, "n", 0);
                double aa = Net.Json.num(a, "avg_raw", Net.Json.num(a, "avg", 0));
                double ba = Net.Json.num(b, "avg_raw", Net.Json.num(b, "avg", 0));
                long al = Net.Json.lng(a, "last_at_raw", Net.Json.lng(a, "last_at", 0));
                long bl = Net.Json.lng(b, "last_at_raw", Net.Json.lng(b, "last_at", 0));
                long am = mineFlag(a);
                long bm = mineFlag(b);
                long aid = Net.Json.lng(a, "id", 0);
                long bid = Net.Json.lng(b, "id", 0);
                int c = 0;
                if (sort == 0) {                       // 按评分
                    c = cmpBool(an == 0, bn == 0);     // 暂无评分排最后
                    if (c == 0) c = desc ? cmpDouble(ba, aa) : cmpDouble(aa, ba);
                    if (c == 0) c = desc ? cmpLong(bn, an) : cmpLong(an, bn);
                } else if (sort == 1) {                // 按评价数
                    c = desc ? cmpLong(bn, an) : cmpLong(an, bn);
                    if (c == 0) c = desc ? cmpDouble(ba, aa) : cmpDouble(aa, ba);
                } else if (sort == 2) {                // 按最新
                    c = cmpBool(al == 0, bl == 0);     // 没有评价的排最后
                    if (c == 0) c = desc ? cmpLong(bl, al) : cmpLong(al, bl);
                } else {                               // 未评价优先，组内保持评分降序
                    c = cmpBool(am > 0, bm > 0);       // 未评价在前
                    if (c == 0) c = cmpBool(an == 0, bn == 0);
                    if (c == 0) c = cmpDouble(ba, aa);
                    if (c == 0) c = cmpLong(bn, an);
                }
                return c != 0 ? c : cmpLong(aid, bid);
            }
        });
    }

    /** 科目增删后，返回老师列表时需要重新拉一次（列表页 onAttach 消费掉）。 */
    static boolean listDirty = false;

    /**
     * 2.5.0：从消息点进来时「要看的那条评价」。
     * 详情页数据是异步回来的，所以只能先记下 id，渲染到那张卡片时再高亮 + 滚过去。
     */
    static long FOCUS_REV = 0;

    /** 把某张卡片滚进可视区（等布局完成后再滚，否则 getTop 还是 0）。 */
    static void focusScroll(final View v) {
        v.post(new Runnable() {
            @Override
            public void run() {
                try {
                    v.requestRectangleOnScreen(
                            new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight()), false);
                } catch (Exception ignore) {
                }
            }
        });
    }

    // ===================== 老师列表 =====================

    public static View teachers(final Activity a, final MainActivity host) {
        return teachers(a, host, null);
    }

    public static View teachers(final Activity a, final MainActivity host, final Runnable onGone) {
        final LinearLayout inner = Ui.column(a);

        final List<Map<String, Object>> data = new ArrayList<Map<String, Object>>();
        final String[] curSubj = {""};
        final int[] sort = {0};
        final boolean[] desc = {true};
        final boolean[] ready = {false};

        // 老师 / 课程已从首页分成两个入口，这里不再提供切换

        final EditText q = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        q.setHint("搜索老师姓名");
        q.setHintTextColor(Ui.TEXT_HINT);
        q.setSingleLine(true);
        q.setTextSize(13.5f);
        q.setBackground(Ui.stroke(Ui.CARD_BG, 20, Ui.BORDER, 1, a));
        q.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
        q.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 40)));
        inner.addView(q);

        final Spinner spSubj = new Spinner(a);
        final Spinner spSort = new Spinner(a);
        // 刷新：固定 20dp 的 ImageView。之前把矢量图设成 TextView 背景，
// 没有文字时会被拉伸成一个巨大的圆圈
          android.widget.TextView rf = Ui.tv(a, "↻", 18, Ui.BRAND, true);
          rf.setGravity(android.view.Gravity.CENTER);
          rf.setPadding(Ui.dp(a, 12), Ui.dp(a, 6), Ui.dp(a, 12), Ui.dp(a, 6));
          rf.setClickable(true);
        LinearLayout fr = Ui.row(a);
        LinearLayout.LayoutParams frp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        frp.topMargin = Ui.dp(a, 8);
        fr.setLayoutParams(frp);
        fr.addView(spSubj, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        fr.addView(rf);
        inner.addView(fr);

        final LinearLayout chipBox = Ui.column(a);
        inner.addView(chipBox);

        LinearLayout topRow = Ui.row(a);
        LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trp.topMargin = Ui.dp(a, 4);
        topRow.setLayoutParams(trp);
        final TextView count = Ui.tv(a, "", Tokens.T.CAPTION, Ui.TEXT_HINT, false);
        topRow.addView(count, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        // 管理员：疑似重复老师检查入口
        TextView dup = Ui.tv(a, "疑似重复", Tokens.T.BODY2, Ui.BRAND, false);
        dup.setPadding(Ui.dp(a, 6), Ui.dp(a, 7), Ui.dp(a, 10), Ui.dp(a, 7));
        dup.setClickable(true);
        dup.setVisibility(Account.isAdmin(a) ? View.VISIBLE : View.GONE);
        dup.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(duplicates(a, host), "疑似重复检查", true));
            }
        });
        topRow.addView(dup);
        inner.addView(topRow);

        final LinearLayout box = Ui.column(a);
        inner.addView(box);

        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override
            public void run() {
                box.removeAllViews();
                String key = q.getText().toString().trim().toLowerCase(Locale.ROOT);
                int shown = 0;
                for (int i = 0; i < data.size(); i++) {
                    final Map<String, Object> t = data.get(i);
                    String nm = Net.Json.str(t, "name", "（未命名）");
                    List<String> subsT = subjectNames(t);
                    StringBuilder sbAll = new StringBuilder();
                    for (int j = 0; j < subsT.size(); j++) {
                        if (j > 0) sbAll.append(' ');
                        sbAll.append(subsT.get(j));
                    }
                    String subAll = sbAll.toString().toLowerCase(Locale.ROOT);
                    if (key.length() > 0 && !nm.toLowerCase(Locale.ROOT).contains(key)
                            && !subAll.contains(key)) continue;
                    if (curSubj[0].length() > 0 && !subsT.contains(curSubj[0])) continue;
                    shown++;
                    box.addView(teacherCard(a, host, t, onGone));
                }
                count.setText(shown + " 位老师");
                if (shown == 0) {
                    box.addView(data.isEmpty()
                            ? Ui.empty(a, R.drawable.ic_school, "还没有老师",
                                    "点右下角「添加老师」加一个", null, null)
                            : notice(a, "没有符合条件的老师"));
                }
            }
        };

        // 打开瞬间先用上次的缓存渲染，网络回来再覆盖（2.3.2，免得每次点开干等）
        final Object[] lastJson = new Object[1];
        final Runnable[] apply = new Runnable[1];
        apply[0] = new Runnable() {
            @Override
            public void run() {
                Object json = lastJson[0];
                if (json == null) return;
                data.clear();
                List<Object> list = Net.Json.arr(Net.Json.obj(json), "teachers");
                for (int i = 0; i < list.size(); i++) {
                    data.add(Net.Json.obj(list.get(i)));
                }
                sortRows(data, sort[0], desc[0]);
                List<String> subs = new ArrayList<String>();
                subs.add("全部科目");
                for (int i = 0; i < data.size(); i++) {
                    List<String> names = subjectNames(data.get(i));
                    for (int j = 0; j < names.size(); j++) {
                        String s = names.get(j);
                        if (s.length() > 0 && !subs.contains(s)) subs.add(s);
                    }
                }
                ready[0] = false;
                ArrayAdapter<String> ad = new ArrayAdapter<String>(a,
                        android.R.layout.simple_spinner_item, subs);
                ad.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                spSubj.setAdapter(ad);
                int keep = subs.indexOf(curSubj[0]);
                spSubj.setSelection(keep < 0 ? 0 : keep);
                ready[0] = true;
                render[0].run();
            }
        };
        Object cachedT = Account.cacheGet(a, "teachers");
        if (cachedT != null) {
            lastJson[0] = cachedT;
            apply[0].run();
        }

        final Runnable[] reload = new Runnable[1];
        reload[0] = new Runnable() {
            @Override
            public void run() {
                if (data.isEmpty()) {   // 已有缓存渲染就静默刷新，不闪「加载中」
                    box.removeAllViews();
                    box.addView(loading(a, "加载中..."));
                }
                Net.call("GET", "/api/teachers?sort=" + sortQuery(sort[0], desc[0]), null,
                        Account.token(a), new Net.Cb() {
                            @Override
                            public void ok(Object json) {
                                lastJson[0] = json;
                                Account.cachePut(a, "teachers", json);
                                apply[0].run();
                            }

                            @Override
                            public void fail(String msg) {
                                if (data.isEmpty()) {
                                    box.removeAllViews();
                                    box.addView(errorBox(a, msg, reload[0]));
                                }
                                // 有缓存内容在显示就不打扰，悄悄失败
                            }
                        });
            }
        };


        final Runnable[] drawChips = new Runnable[1];
        drawChips[0] = new Runnable() {
            @Override
            public void run() {
                chipBox.removeAllViews();
                chipBox.addView(Ui.chipRowFill(a, sortLabels(sort[0], desc[0]), sort[0], new Ui.ChipCb() {
                    @Override
                    public void pick(int i) {
                        if (sort[0] == i) {
                            if (i == 3) return;
                            desc[0] = !desc[0];
                        } else {
                            sort[0] = i;
                            desc[0] = true;
                        }
                        drawChips[0].run();
                        if (data.isEmpty()) {
                            reload[0].run();
                        } else {
                            sortRows(data, sort[0], desc[0]);
                            render[0].run();
                        }
                    }
                }));
            }
        };
        drawChips[0].run();

        spSubj.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (!ready[0]) return;
                Object o = p.getItemAtPosition(pos);
                String s = (pos == 0 || o == null) ? "" : String.valueOf(o);
                if (s.equals(curSubj[0])) return;
                curSubj[0] = s;
                render[0].run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });

        q.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                render[0].run();
            }
        });

        rf.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                reload[0].run();
            }
        });

        reload[0].run();
        // ExtendedFAB：「＋ 添加老师」，右下角 24dp
        android.widget.FrameLayout fl = new android.widget.FrameLayout(a);
        fl.addView(Ui.scroll(a, inner), new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
          // 给悬浮按钮留出空间，避免最后几行被压住
          inner.setPadding(inner.getPaddingLeft(), inner.getPaddingTop(), inner.getPaddingRight(), Ui.dp(a, 96));
        android.widget.FrameLayout.LayoutParams flp = new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
        flp.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.END;
        flp.rightMargin = Ui.dp(a, 24);
        flp.bottomMargin = Ui.dp(a, 24);
        fl.addView(Ui.fab(a, "添加老师", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(addTeacher(a, host, reload[0]),
                        "添加老师", true));
            }
        }), flp);
        // 从老师详情加/删科目后返回：列表页重新挂上来时补拉一次，卡片科目和筛选下拉才会更新。
        final boolean[] firstAttach = {true};
        fl.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                if (firstAttach[0]) {
                    firstAttach[0] = false;
                    return;
                }
                if (listDirty) {
                    listDirty = false;
                    reload[0].run();
                }
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
            }
        });
        return fl;
    }

    static View teacherCard(final Activity a, final MainActivity host,
                            final Map<String, Object> t, final Runnable onGone) {
        final long id = (long) Net.Json.num(t, "id", 0);
        final String nm = Net.Json.str(t, "name", "（未命名）");
        double avg = Net.Json.num(t, "avg", 0);
        long n = (long) Net.Json.num(t, "n", 0);
        String sub = subjectLine(t);

        LinearLayout right = Ui.column(a);
        right.setGravity(Gravity.END);
        right.addView(Ui.starView(a, avg, 11));
        TextView sc = Ui.tv(a, n == 0 ? "—" : Calc.fixed(avg, 1), 15, 0xFF6B46C1, true);
        sc.setGravity(Gravity.END);
        sc.setPadding(0, Ui.dp(a, 2), 0, 0);
        right.addView(sc);

        return Ui.rowItem(a, R.drawable.ic_school, nm, sub + " · " + n + " 条评价", right, 0xFF6B46C1,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        host.push(new MainActivity.Page(teacher(a, host, id, nm, onGone), nm, true));
                    }
                });
    }

    /**
     * 2.6.0：一位老师的全部科目。列表接口给字符串数组，详情给 {id,name,created_by} 对象数组，
     * 这里都认；老数据只有 subject 时退回单科目。
     */
    static List<String> subjectNames(Map<String, Object> t) {
        List<String> out = new ArrayList<String>();
        List<Object> arr = Net.Json.arr(t, "subjects");
        for (int i = 0; i < arr.size(); i++) {
            Object o = arr.get(i);
            String s = o instanceof Map
                    ? Net.Json.str(Net.Json.obj(o), "name", "")
                    : (o == null ? "" : String.valueOf(o));
            s = s.trim();
            if (s.length() > 0 && !out.contains(s)) out.add(s);
        }
        if (out.isEmpty()) {
            String s = Net.Json.str(t, "subject", "").trim();
            if (s.length() > 0) out.add(s);
        }
        return out;
    }

    static String subjectLine(Map<String, Object> t) {
        List<String> subs = subjectNames(t);
        if (subs.isEmpty()) return "未填科目";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < subs.size(); i++) {
            if (i > 0) sb.append(" / ");
            sb.append(subs.get(i));
        }
        return sb.toString();
    }

    // ===================== 课程列表 =====================

    public static View courses(final Activity a, final MainActivity host) {
        return courses(a, host, null);
    }

    public static View courses(final Activity a, final MainActivity host, final Runnable onGone) {
        final LinearLayout inner = Ui.column(a);

        final List<Map<String, Object>> data = new ArrayList<Map<String, Object>>();
        final String[] curMajor = {""};
        final int[] sort = {0};
        final boolean[] desc = {true};
        final boolean[] ready = {false};

        // 老师 / 课程已从首页分成两个入口，这里不再提供切换

        final EditText q = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        q.setHint("搜索课程名");
        q.setHintTextColor(Ui.TEXT_HINT);
        q.setSingleLine(true);
        q.setTextSize(13.5f);
        q.setBackground(Ui.stroke(Ui.CARD_BG, 20, Ui.BORDER, 1, a));
        q.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
        q.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 40)));
        inner.addView(q);

        final Spinner spMajor = new Spinner(a);
        final Spinner spSort = new Spinner(a);
        // 刷新：固定 20dp 的 ImageView。之前把矢量图设成 TextView 背景，
// 没有文字时会被拉伸成一个巨大的圆圈
          android.widget.TextView rf = Ui.tv(a, "↻", 18, Ui.BRAND, true);
          rf.setGravity(android.view.Gravity.CENTER);
          rf.setPadding(Ui.dp(a, 12), Ui.dp(a, 6), Ui.dp(a, 12), Ui.dp(a, 6));
          rf.setClickable(true);
        LinearLayout fr = Ui.row(a);
        LinearLayout.LayoutParams frp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        frp.topMargin = Ui.dp(a, 8);
        fr.setLayoutParams(frp);
        fr.addView(spMajor, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        fr.addView(rf);
        inner.addView(fr);

        final LinearLayout chipBox = Ui.column(a);
        inner.addView(chipBox);

        LinearLayout topRow = Ui.row(a);
        LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trp.topMargin = Ui.dp(a, 4);
        topRow.setLayoutParams(trp);
        final TextView count = Ui.tv(a, "", Tokens.T.CAPTION, Ui.TEXT_HINT, false);
        TextView imp = Ui.tv(a, "导入", Tokens.T.BODY2, Ui.BRAND, false);
        imp.setPadding(Ui.dp(a, 6), Ui.dp(a, 7), Ui.dp(a, 10), Ui.dp(a, 7));
        imp.setClickable(true);
        imp.setVisibility(Account.isAdmin(a) ? View.VISIBLE : View.GONE);
        topRow.addView(count, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        topRow.addView(imp);
        inner.addView(topRow);

        final LinearLayout box = Ui.column(a);
        inner.addView(box);

        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override
            public void run() {
                box.removeAllViews();
                String key = q.getText().toString().trim().toLowerCase(Locale.ROOT);
                int shown = 0;
                for (int i = 0; i < data.size(); i++) {
                    Map<String, Object> c = data.get(i);
                    String nm = Net.Json.str(c, "name", "（未命名）");
                    String mj = Net.Json.str(c, "majors", "");
                    if (key.length() > 0 && !nm.toLowerCase(Locale.ROOT).contains(key)
                            && !mj.toLowerCase(Locale.ROOT).contains(key)) continue;
                    if (curMajor[0].length() > 0 && !mj.contains(curMajor[0])) continue;
                    shown++;
                    box.addView(courseCard(a, host, c, onGone));
                }
                count.setText(shown + " 门课程");
                if (shown == 0) {
                    box.addView((data.isEmpty()
                            ? Ui.empty(a, R.drawable.ic_book, "还没有课程",
                                    "点右下角「添加课程」加一个", null, null)
                            : notice(a, "没有符合条件的课程")));
                }
            }
        };

        // 打开瞬间先用上次的缓存渲染，网络回来再覆盖（2.3.2）
        final Object[] lastJson = new Object[1];
        final Runnable[] apply = new Runnable[1];
        apply[0] = new Runnable() {
            @Override
            public void run() {
                Object json = lastJson[0];
                if (json == null) return;
                data.clear();
                List<Object> list = Net.Json.arr(Net.Json.obj(json), "courses");
                for (int i = 0; i < list.size(); i++) {
                    data.add(Net.Json.obj(list.get(i)));
                }
                sortRows(data, sort[0], desc[0]);
                List<String> majorOpts = new ArrayList<String>();
                majorOpts.add("全部专业");
                for (int i = 0; i < data.size(); i++) {
                    String mj = Net.Json.str(data.get(i), "majors", "");
                    if (mj.length() > 0 && !majorOpts.contains(mj)) majorOpts.add(mj);
                }
                ready[0] = false;
                ArrayAdapter<String> ad = new ArrayAdapter<String>(a,
                        android.R.layout.simple_spinner_item, majorOpts);
                ad.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item);
                spMajor.setAdapter(ad);
                int keep = majorOpts.indexOf(curMajor[0]);
                spMajor.setSelection(keep < 0 ? 0 : keep);
                ready[0] = true;
                render[0].run();
            }
        };
        Object cachedC = Account.cacheGet(a, "courses");
        if (cachedC != null) {
            lastJson[0] = cachedC;
            apply[0].run();
        }

        final Runnable[] reload = new Runnable[1];
        reload[0] = new Runnable() {
            @Override
            public void run() {
                if (data.isEmpty()) {   // 已有缓存渲染就静默刷新，不闪「加载中」
                    box.removeAllViews();
                    box.addView(loading(a, "加载中..."));
                }
                Net.call("GET", "/api/courses?sort=" + sortQuery(sort[0], desc[0]), null,
                        Account.token(a), new Net.Cb() {
                            @Override
                            public void ok(Object json) {
                                lastJson[0] = json;
                                Account.cachePut(a, "courses", json);
                                apply[0].run();
                            }

                            @Override
                            public void fail(String msg) {
                                if (data.isEmpty()) {
                                    box.removeAllViews();
                                    box.addView(errorBox(a, msg, reload[0]));
                                }
                                // 有缓存内容在显示就不打扰，悄悄失败
                            }
                        });
            }
        };


        final Runnable[] drawChips = new Runnable[1];
        drawChips[0] = new Runnable() {
            @Override
            public void run() {
                chipBox.removeAllViews();
                chipBox.addView(Ui.chipRowFill(a, sortLabels(sort[0], desc[0]), sort[0], new Ui.ChipCb() {
                    @Override
                    public void pick(int i) {
                        if (sort[0] == i) {
                            if (i == 3) return;
                            desc[0] = !desc[0];
                        } else {
                            sort[0] = i;
                            desc[0] = true;
                        }
                        drawChips[0].run();
                        if (data.isEmpty()) {
                            reload[0].run();
                        } else {
                            sortRows(data, sort[0], desc[0]);
                            render[0].run();
                        }
                    }
                }));
            }
        };
        drawChips[0].run();

        spMajor.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (!ready[0]) return;
                Object o = p.getItemAtPosition(pos);
                String s = (pos == 0 || o == null) ? "" : String.valueOf(o);
                if (s.equals(curMajor[0])) return;
                curMajor[0] = s;
                render[0].run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });

        q.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int st, int c, int af) {
            }

            @Override
            public void onTextChanged(CharSequence s, int st, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                render[0].run();
            }
        });

        rf.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                reload[0].run();
            }
        });
        imp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(importCourses(a, reload[0]), "批量导入", true));
            }
        });

        reload[0].run();
        android.widget.FrameLayout fl = new android.widget.FrameLayout(a);
        fl.addView(Ui.scroll(a, inner), new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
          // 给悬浮按钮留出空间，避免最后几行被压住
          inner.setPadding(inner.getPaddingLeft(), inner.getPaddingTop(), inner.getPaddingRight(), Ui.dp(a, 96));
        android.widget.FrameLayout.LayoutParams flp = new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
        flp.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.END;
        flp.rightMargin = Ui.dp(a, 24);
        flp.bottomMargin = Ui.dp(a, 24);
        fl.addView(Ui.fab(a, "添加课程", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(courseForm(a, host, null, reload[0]),
                        "添加课程", true));
            }
        }), flp);
        return fl;
    }

    static View courseCard(final Activity a, final MainActivity host,
                           final Map<String, Object> c, final Runnable onGone) {
        final long id = (long) Net.Json.num(c, "id", 0);
        final String nm = Net.Json.str(c, "name", "（未命名）");
        double avg = Net.Json.num(c, "avg", 0);
        long n = (long) Net.Json.num(c, "n", 0);
        long hours = (long) Net.Json.num(c, "hours", 0);
        String sp = Net.Json.str(c, "score_parts", "");
        String mj = Net.Json.str(c, "majors", "");

        LinearLayout card = Ui.card(a);
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(course(a, host, id, nm, onGone), nm, true));
            }
        });

        LinearLayout r = Ui.row(a);
        LinearLayout col = Ui.column(a);
        col.addView(Ui.tv(a, nm, 15.5f, 0xFF1F5F6E, true));
        StringBuilder sb = new StringBuilder();
        if (hours > 0) sb.append(hours).append(" 课时");
        if (sp.length() > 0) sb.append(sb.length() > 0 ? " · " : "").append("成绩 ").append(sp);
        if (mj.length() > 0) sb.append(sb.length() > 0 ? " · " : "").append(mj);
        sb.append(sb.length() > 0 ? " · " : "").append(n).append(" 条评价");
        TextView s = Ui.tv(a, sb.toString(), 11.5f, Ui.TEXT_HINT, false);
        s.setPadding(0, Ui.dp(a, 4), 0, 0);
        col.addView(s);
        r.addView(col, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView av = Ui.tv(a, n == 0 ? "—" : Calc.fixed(avg, 1),
                15, n == 0 ? Ui.TEXT_HINT : Ui.ACCENT, true);
        r.addView(av);
        card.addView(r);
        return card;
    }

    // ===================== 详情 =====================

    public static View teacher(final Activity a, final MainActivity host,
                               final long id, String title, final Runnable onGone) {
        return detail(a, host, false, id, title, onGone);
    }

    public static View course(final Activity a, final MainActivity host,
                              final long id, String title, final Runnable onGone) {
        return detail(a, host, true, id, title, onGone);
    }

    static View detail(final Activity a, final MainActivity host, final boolean course,
                       final long id, String title, final Runnable onGone) {
        final LinearLayout inner = Ui.column(a);
        final LinearLayout box = Ui.column(a);
        inner.addView(box);

        // 详情页评价排序：0 热度（点赞多在前） / 1 时间（2.4.2）
        final int[] rsort = {0};
        final int[] detailSeq = {0};
        final Runnable[] reload = new Runnable[1];
        reload[0] = new Runnable() {
            @Override
            public void run() {
                final int seq = ++detailSeq[0];
                box.removeAllViews();
                box.addView(loading(a, "加载中..."));

                String path = (course ? "/api/courses/" : "/api/teachers/") + id
                        + (rsort[0] == 1 ? "?sort=time" : "");
                Net.call("GET", path, null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        if (seq != detailSeq[0]) return;
                        box.removeAllViews();
                        Map<String, Object> root = Net.Json.obj(json);
                        final Map<String, Object> info =
                                Net.Json.obj(root.get(course ? "course" : "teacher"));
                        final String nm = Net.Json.str(info, "name", "（未命名）");
                        double avg = Net.Json.num(root, "average", 0);
                        long cnt = (long) Net.Json.num(root, "rating_count", 0);

                        // 自己是否已经评过：有则按钮变「修改评价」并预填，自己的评价后端已置顶
                        final Map<String, Object> mineRev = ownReview(root, Account.uid(a));

                        // ---- 渐变头图 ----
                        LinearLayout head = Ui.column(a);
                        // 老师紫、课程青，和首页两个入口呼应
                        GradientDrawable hg = new GradientDrawable(
                                GradientDrawable.Orientation.TL_BR,
                                course ? new int[]{0xFF2C7A7B, 0xFF17494D}
                                       : new int[]{0xFF6B46C1, 0xFF3C1F7B});
                        hg.setCornerRadius(Ui.dp(a, 22));
                        head.setBackground(hg);
                        head.setPadding(Ui.dp(a, 20), Ui.dp(a, 20), Ui.dp(a, 20), Ui.dp(a, 20));

                        TextView nmTv = Ui.tv(a, nm, 22, 0xFFFFFFFF, true);
                        nmTv.setLetterSpacing(-0.01f);
                        head.addView(nmTv);

                        LinearLayout ar = Ui.row(a);
                        LinearLayout.LayoutParams arp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                        arp.topMargin = Ui.dp(a, 12);
                        ar.setLayoutParams(arp);

                        TextView big = Ui.tv(a, cnt == 0 ? "—" : Calc.fixed(avg, 1), 42,
                                0xFFFFFFFF, true);
                        big.setLetterSpacing(-0.04f);
                        ar.addView(big);

                        LinearLayout ac = Ui.column(a);
                        ac.addView(starsOnDark(a, avg));
                        TextView c2 = Ui.tv(a, cnt + " 条评价", 11.5f, 0xCCFFFFFF, false);
                        c2.setPadding(0, Ui.dp(a, 3), 0, 0);
                        ac.addView(c2);
                        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                        alp.leftMargin = Ui.dp(a, 12);
                        alp.bottomMargin = Ui.dp(a, 6);
                        alp.gravity = Gravity.BOTTOM;
                        ar.addView(ac, alp);
                        head.addView(ar);

                        // 信息 chips
                        LinearLayout meta = Ui.row(a);
                        meta.setPadding(0, Ui.dp(a, 16), 0, 0);
                        if (course) {
                            long h = (long) Net.Json.num(info, "hours", 0);
                            String sp = Net.Json.str(info, "score_parts", "");
                            String mj = Net.Json.str(info, "majors", "");
                            if (h > 0) meta.addView(chipOnDark(a, h + " 课时"));
                            if (sp.length() > 0) meta.addView(chipOnDark(a, "成绩 " + sp));
                            if (mj.length() > 0) meta.addView(chipOnDark(a, mj));
                        } else {
                            // 2.6.0：一个老师多个科目；有权限的人点科目上的 ✕ 可删
                            final List<Object> subjArr = Net.Json.arr(info, "subjects");
                            final long tBy = (long) Net.Json.num(info, "created_by", 0);
                            final long myUid = Account.uid(a);
                            final boolean canManageSub =
                                    Account.isStaff(a) || (tBy > 0 && tBy == myUid);
                            if (subjArr.isEmpty()) {
                                String subj = Net.Json.str(info, "subject", "");
                                meta.addView(chipOnDark(a, subj.length() > 0 ? subj : "未填科目"));
                            } else {
                                for (int si = 0; si < subjArr.size(); si++) {
                                    final Map<String, Object> sm = Net.Json.obj(subjArr.get(si));
                                    final long sid = (long) Net.Json.num(sm, "id", 0);
                                    final String sname = Net.Json.str(sm, "name", "");
                                    final long sBy = (long) Net.Json.num(sm, "created_by", 0);
                                    // 主科目 id=0 是老师的默认科目，永远不给删除；✕ 也不能画出来
                                    final boolean canDel = sid > 0
                                            && (canManageSub || (sBy > 0 && sBy == myUid));
                                    View chip = chipOnDark(a, sname + (canDel ? " ✕" : ""));
                                    if (canDel) {
                                        chip.setClickable(true);
                                        chip.setOnClickListener(new View.OnClickListener() {
                                            @Override
                                            public void onClick(View v) {
                                                Ui.confirm(a, "删除科目",
                                                        "把「" + sname + "」从这位老师名下删掉？已有评价不受影响。",
                                                        "删除", new Runnable() {
                                                            @Override
                                                            public void run() {
                                                                Net.call("DELETE",
                                                                        "/api/teachers/" + id + "/subjects/" + sid,
                                                                        null, Account.token(a), new Net.Cb() {
                                                                            @Override
                                                                            public void ok(Object j) {
                                                                                Ui.toast(a, "已删除");
                                                                                listDirty = true;
                                                                                reload[0].run();
                                                                            }

                                                                            @Override
                                                                            public void fail(String m) {
                                                                                Ui.toast(a, m);
                                                                            }
                                                                        });
                                                            }
                                                        });
                                            }
                                        });
                                    }
                                    meta.addView(chip);
                                }
                            }
                            View addChip = chipOnDark(a, "＋ 科目");
                            addChip.setClickable(true);
                            addChip.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    openAddSubject(a, id, nm, reload[0]);
                                }
                            });
                            meta.addView(addChip);
                        }
                        android.widget.HorizontalScrollView metaScroll =
                                new android.widget.HorizontalScrollView(a);
                        metaScroll.setHorizontalScrollBarEnabled(false);
                        metaScroll.addView(meta);
                        if (meta.getChildCount() > 0) head.addView(metaScroll);

                        // 写评价 / 修改评价：白色胶囊
                        final TextView wb = Ui.tv(a, mineRev != null ? "✎ 修改评价" : "＋ 写评价",
                                14, Ui.BRAND_DARK, true);
                        wb.setGravity(Gravity.CENTER);
                        wb.setBackground(Ui.shape(0xFFFFFFFF, 16, a));
                        wb.setPadding(0, Ui.dp(a, 13), 0, Ui.dp(a, 13));
                        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                        wlp.topMargin = Ui.dp(a, 18);
                        wb.setLayoutParams(wlp);
                        wb.setClickable(true);
                        wb.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                if (!Account.loggedIn(a)) {
                                    Ui.toast(a, "先到「我的」登录");
                                    host.push(new MainActivity.Page(
                                            Account.login(a, host, false), "登录", true));
                                    return;
                                }
                                host.push(new MainActivity.Page(
                                        write(a, host, course, id, nm, reload[0],
                                                mineRev == null ? 0
                                                        : (int) (long) Net.Json.num(mineRev, "rating", 5),
                                                mineRev == null ? "" : Net.Json.str(mineRev, "body", "")),
                                        mineRev == null ? "写评价" : "修改评价", true));
                            }
                        });
                        head.addView(wb);
                        box.addView(head);

                        // ---- 分数分布 + 管理操作 ----
                        LinearLayout infoCard = Ui.card(a, 15, 0);
                        Map<String, Object> dist = Net.Json.obj(root.get("distribution"));
                        for (int k = 5; k >= 1; k--) {
                            long n = (long) Net.Json.num(dist, String.valueOf(k), 0);
                            infoCard.addView(distRow(a, k, n, cnt));
                        }

                        if (course) {
                            long by = (long) Net.Json.num(info, "created_by", 0);
                            if (Account.isStaff(a) || (by > 0 && by == Account.uid(a))) {
                                infoCard.addView(linkRow(a, "编辑这门课",
                                        new View.OnClickListener() {
                                            @Override
                                            public void onClick(View v) {
                                                host.push(new MainActivity.Page(
                                                        courseForm(a, host, info, reload[0]),
                                                        "编辑课程", true));
                                            }
                                        }));
                            }
                        } else {
                            // 2.4.5：老师信息也能改（管理员或该词条创建者）
                            long by = (long) Net.Json.num(info, "created_by", 0);
                            boolean canEdit = Account.isStaff(a) || (by > 0 && by == Account.uid(a));
                            if (canEdit) {
                                infoCard.addView(linkRow(a, "编辑这位老师",
                                        new View.OnClickListener() {
                                            @Override
                                            public void onClick(View v) {
                                                host.push(new MainActivity.Page(
                                                        teacherForm(a, host, info, reload[0]),
                                                        "编辑老师", true));
                                            }
                                        }));
                            }
                        }

                        if (Account.isAdmin(a)) {
                            if (!course) {
                                infoCard.addView(linkRow(a, "合并重复老师",
                                        new View.OnClickListener() {
                                            @Override
                                            public void onClick(View v) {
                                                host.push(new MainActivity.Page(
                                                        mergeTeacher(a, host, id, nm, reload[0]),
                                                        "合并重复老师", true));
                                            }
                                        }));
                            }
                            infoCard.addView(linkRow(a,
                                    course ? "删除这门课" : "删除这位老师",
                                    new View.OnClickListener() {
                                        @Override
                                        public void onClick(View v) {
                                            confirmDelete(a, host, course, id, nm, onGone);
                                        }
                                    }));
                        }
                        box.addView(infoCard);

                        List<Object> reviews = Net.Json.arr(root, "reviews");
                        if (reviews.isEmpty()) {
                            box.addView(notice(a, "还没有人评价，来做第一个"));
                        } else {
                            // 排序 chips：热度优先 / 时间优先，切换重拉（2.4.2）
                            String[] rlabels = {"热度优先", "时间优先"};
                            box.addView(Ui.chipRow(a, rlabels, rsort[0], new Ui.ChipCb() {
                                @Override
                                public void pick(int i) {
                                    if (rsort[0] == i) return;
                                    rsort[0] = i;
                                    reload[0].run();
                                }
                            }));
                            for (int i = 0; i < reviews.size(); i++) {
                                Map<String, Object> rvObj = Net.Json.obj(reviews.get(i));
                                View cardV = reviewCard(a, rvObj, course, reload[0]);
                                long rvId = (long) Net.Json.num(rvObj, "id", 0);
                                if (FOCUS_REV > 0 && rvId == FOCUS_REV) {
                                    // 2.5.0：从消息直达这条评价——淡红描边标出来，再滚到眼前
                                    FOCUS_REV = 0;
                                    cardV.setBackground(Ui.stroke(0xFFFFF5F5, 20, 0xFFE0A0A0, 2, a));
                                    focusScroll(cardV);
                                }
                                box.addView(cardV);
                            }
                        }
                    }

                    @Override
                    public void fail(String msg) {
                        if (seq != detailSeq[0]) return;
                        box.removeAllViews();
                        box.addView(errorBox(a, msg, reload[0]));
                    }
                });
            }
        };
        reload[0].run();
        return Ui.scroll(a, inner);
    }

    /** 详情 JSON 里找出当前用户自己的那条评价；没有返回 null。 */
    static Map<String, Object> ownReview(Map<String, Object> root, long uid) {
        if (uid <= 0) return null;
        List<Object> rl = Net.Json.arr(root, "reviews");
        for (int i = 0; i < rl.size(); i++) {
            Map<String, Object> rv = Net.Json.obj(rl.get(i));
            if ((long) Net.Json.num(rv, "user_id", 0) == uid) return rv;
        }
        return null;
    }

    /** 深色头图上的金色矢量星。 */
    static View starsOnDark(Activity a, double v) {
        View sv = Ui.starView(a, v, 12);
        return sv;
    }

    /** 深色头图上的半透明白胶囊。 */
    static View chipOnDark(Activity a, String text) {
        TextView t = Ui.tv(a, text, 11, 0xFFFFFFFF, false);
        t.setPadding(Ui.dp(a, 10), Ui.dp(a, 5), Ui.dp(a, 10), Ui.dp(a, 5));
        t.setBackground(Ui.shape(0x26FFFFFF, 9, a));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(a, 6);
        t.setLayoutParams(lp);
        return t;
    }

    static void confirmDelete(final Activity a, final MainActivity host, final boolean course,
                              final long id, final String nm, final Runnable onGone) {
        Ui.confirm(a, course ? "删除课程" : "删除老师",
                "删除「" + nm + "」会同时删掉它下面的所有评价和回复，不能恢复。\n确定吗？",
                "删除", new Runnable() {
                    @Override
                    public void run() {
                        String path = (course ? "/api/courses/" : "/api/teachers/") + id;
                        Net.call("DELETE", path, null, Account.token(a), new Net.Cb() {
                            @Override
                            public void ok(Object j) {
                                Ui.toast(a, "已删除");
                                host.pop();
                                if (onGone != null) onGone.run();
                            }

                            @Override
                            public void fail(String m) {
                                Ui.toast(a, m);
                            }
                        });
                    }
                });
    }

    // ===================== 合并重复老师（管理员） =====================

    /** 当前详情页这位是保留方，从列表挑一个重复的老师并进来（2.4.0）。 */
    public static View mergeTeacher(final Activity a, final MainActivity host,
                                    final long keepId, final String keepName, final Runnable onMerged) {
        LinearLayout inner = Ui.column(a);

        LinearLayout keepCard = Ui.card(a);
        keepCard.addView(Ui.tv(a, "保留这位", 11.5f, Ui.TEXT_HINT, false));
        TextView kn = Ui.tv(a, keepName, 15, Ui.TEXT_MAIN, true);
        kn.setPadding(0, Ui.dp(a, 3), 0, 0);
        keepCard.addView(kn);
        TextView tip = Ui.tv(a, "在下面挑一个重复的老师，他的评价会全部搬过来。"
                + "同一个人在两边都评过的话，文字会合并成一条，不能撤销。", 11.5f, Ui.TEXT_HINT, false);
        tip.setPadding(0, Ui.dp(a, 6), 0, 0);
        keepCard.addView(tip);
        inner.addView(keepCard);

        final EditText q = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        q.setHint("搜索要合并的老师");
        q.setHintTextColor(Ui.TEXT_HINT);
        q.setSingleLine(true);
        q.setTextSize(13.5f);
        q.setBackground(Ui.stroke(Ui.CARD_BG, 20, Ui.BORDER, 1, a));
        q.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
        q.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 40)));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 40));
        qlp.topMargin = Ui.dp(a, 12);
        q.setLayoutParams(qlp);
        inner.addView(q);

        final LinearLayout list = Ui.column(a);
        View loading = loading(a, "加载中...");
        list.addView(loading);
        inner.addView(list);

        final List<Map<String, Object>> cache = new ArrayList<>();
        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override
            public void run() {
                list.removeAllViews();
                String kw = q.getText().toString().trim().toLowerCase(Locale.US);
                List<Map<String, Object>> shown = new ArrayList<>();
                for (Map<String, Object> t : cache) {
                    long tid = (long) Net.Json.num(t, "id", 0);
                    if (tid == keepId) continue;
                    String nm2 = Net.Json.str(t, "name", "");
                    if (kw.length() > 0 && !nm2.toLowerCase(Locale.US).contains(kw)) continue;
                    shown.add(t);
                }
                // 同名的排最前（重名通常是合并场景），其余按评价数
                java.util.Collections.sort(shown, new java.util.Comparator<Map<String, Object>>() {
                    @Override
                    public int compare(Map<String, Object> x, Map<String, Object> y) {
                        boolean xs = Net.Json.str(x, "name", "").equals(keepName);
                        boolean ys = Net.Json.str(y, "name", "").equals(keepName);
                        if (xs != ys) return xs ? -1 : 1;
                        return (long) Net.Json.num(y, "n", 0) > (long) Net.Json.num(x, "n", 0) ? 1 : -1;
                    }
                });
                if (shown.isEmpty()) {
                    list.addView(notice(a, kw.length() == 0 ? "没有其他老师" : "没有匹配的老师"));
                    return;
                }
                for (final Map<String, Object> t : shown) {
                    final long tid = (long) Net.Json.num(t, "id", 0);
                    String nm2 = Net.Json.str(t, "name", "");
                    long n = (long) Net.Json.num(t, "n", 0);
                    Object avg = t.get("avg");
                    String sub = n + " 条评价"
                            + (avg != null ? " · " + avg + " 分" : "")
                            + (nm2.equals(keepName) ? " · 同名" : "");
                    LinearLayout card = Ui.card(a);
                    card.addView(Ui.tv(a, nm2, 15, Ui.TEXT_MAIN, true));
                    TextView s = Ui.tv(a, sub, 11.5f, Ui.TEXT_HINT, false);
                    s.setPadding(0, Ui.dp(a, 3), 0, 0);
                    card.addView(s);
                    card.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            confirmMerge(a, host, keepId, keepName, t, onMerged);
                        }
                    });
                    list.addView(card);
                }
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
                render[0].run();
            }
        });

        Net.call("GET", "/api/teachers?sort=count", null, Account.token(a), new Net.Cb() {
            @Override
            public void ok(Object json) {
                cache.clear();
                List<Object> ts = Net.Json.arr(Net.Json.obj(json), "teachers");
                for (int i = 0; i < ts.size(); i++) cache.add(Net.Json.obj(ts.get(i)));
                render[0].run();
            }

            @Override
            public void fail(String msg) {
                list.removeAllViews();
                list.addView(errorBox(a, msg, new Runnable() {
                    @Override
                    public void run() {
                        Net.call("GET", "/api/teachers?sort=count", null, Account.token(a), new Net.Cb() {
                            @Override
                            public void ok(Object json) {
                                cache.clear();
                                List<Object> ts = Net.Json.arr(Net.Json.obj(json), "teachers");
                                for (int i = 0; i < ts.size(); i++) cache.add(Net.Json.obj(ts.get(i)));
                                render[0].run();
                            }

                            @Override
                            public void fail(String m2) {
                                Ui.toast(a, m2);
                            }
                        });
                    }
                }));
            }
        });

        return Ui.scroll(a, inner);
    }

    static void confirmMerge(final Activity a, final MainActivity host, final long keepId,
                             final String keepName, final Map<String, Object> absorb, final Runnable onMerged) {
        final long aid = (long) Net.Json.num(absorb, "id", 0);
        String nm = Net.Json.str(absorb, "name", "");
        long n = (long) Net.Json.num(absorb, "n", 0);
        Ui.confirm(a, "合并老师",
                "把「" + nm + "」的 " + n + " 条评价并入「" + keepName + "」？\n\n"
                        + "评价会搬过去，同一个人两边都评过的会合成一条。\n"
                        + "「" + nm + "」会标记为已合并，不再显示。此操作不能撤销。",
                "合并", new Runnable() {
                    @Override
                    public void run() {
                        Net.call("POST", "/api/teachers/" + keepId + "/merge",
                                "{\"absorb_id\":" + aid + "}", Account.token(a), new Net.Cb() {
                                    @Override
                                    public void ok(Object j) {
                                        long moved = (long) Net.Json.num(Net.Json.obj(j), "moved", 0);
                                        long mergedCnt = (long) Net.Json.num(Net.Json.obj(j), "merged", 0);
                                        Ui.toast(a, "已合并：搬 " + moved + " 条，并 " + mergedCnt + " 条");
                                        host.pop();
                                        if (onMerged != null) onMerged.run();
                                    }

                                    @Override
                                    public void fail(String m) {
                                        Ui.toast(a, m);
                                    }
                                });
                    }
                });
    }

    static View distRow(Activity a, int star, long n, long total) {        LinearLayout r = Ui.row(a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(a, 5);
        r.setLayoutParams(lp);

        TextView lab = Ui.tv(a, star + " 星", Tokens.T.CAPTION, Ui.TEXT_SUB, false);
        r.addView(lab, new LinearLayout.LayoutParams(Ui.dp(a, 34),
                ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout bar = Ui.row(a);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, Ui.dp(a, 8), 1f);
        blp.leftMargin = Ui.dp(a, 4);
        blp.rightMargin = Ui.dp(a, 8);
        bar.setLayoutParams(blp);
        GradientDrawable emptyBg = new GradientDrawable();
        emptyBg.setColor(0xFFEDF2F7);
        emptyBg.setCornerRadius(Ui.dp(a, 4));
        bar.setBackground(emptyBg);

        long rest = total - n;
        if (n > 0) {
            View f = new View(a);
            GradientDrawable g = new GradientDrawable();
            g.setColor(Ui.ACCENT);
            g.setCornerRadius(Ui.dp(a, 4));
            f.setBackground(g);
            bar.addView(f, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, (float) n));
        }
        if (rest > 0) {
            bar.addView(new View(a), new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, (float) rest));
        }
        r.addView(bar);

        TextView cnt = Ui.tv(a, String.valueOf(n), 11.5f, Ui.TEXT_HINT, false);
        cnt.setGravity(Gravity.END);
        r.addView(cnt, new LinearLayout.LayoutParams(Ui.dp(a, 26),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return r;
    }

    // ===================== 单条评价 =====================

    /** 头像底色板：按昵称哈希取色，同名永远同色，列表里错得开。 */
    static final int[] AVATAR_COLORS = {
            0xFF6B46C1, 0xFF2C7A7B, 0xFFC05621, 0xFF2B6CB0,
            0xFFB83280, 0xFF38A169, 0xFFD69E2E, 0xFF4A5568};

    static int avatarColor(String nick) {
        return AVATAR_COLORS[Math.abs((nick == null ? "匿" : nick).hashCode())
                % AVATAR_COLORS.length];
    }

    /** 评价者头像：首字 + 圆底。服务端没有头像存储，字母头像统一风格（消息页同款）。 */
    static View letterAvatar(Activity a, String nick) {
        String n = (nick == null || nick.trim().length() == 0) ? "匿" : nick.trim();
        TextView v = new TextView(a);
        v.setText(Ui.firstChar(n));
        v.setTextSize(15);
        v.setTextColor(0xFFFFFFFF);
        v.setGravity(android.view.Gravity.CENTER);
        v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(avatarColor(n));
        v.setBackground(g);
        return v;
    }

    static View reviewCard(final Activity a, final Map<String, Object> rv, final boolean course,
                           final Runnable reload) {
        final long rid = (long) Net.Json.num(rv, "id", 0);
        final String body = Net.Json.str(rv, "body", "");
        double rating = Net.Json.num(rv, "rating", 0);
        final String nick = Net.Json.str(rv, "nickname", "匿名");
        long seq = (long) Net.Json.num(rv, "seq", 0);
        // 2.4.2：和网页端、后端时间排序统一用 updated_at——修改过的评价显示修改时间
        long at = (long) Net.Json.num(rv, "updated_at", Net.Json.num(rv, "created_at", 0));

        LinearLayout card = Ui.card(a);

        // 点赞：卡片右上角圆弧心形图标 + 计数。likes/liked 由详情接口带下来（liked=1 说明我点过）
        final boolean liked0 = Net.Json.num(rv, "liked", 0) > 0;
        final int likes0 = (int) Net.Json.num(rv, "likes", 0);
        LinearLayout like = Ui.row(a);
        like.setGravity(Gravity.CENTER_VERTICAL);
        like.setPadding(Ui.dp(a, 8), Ui.dp(a, 6), 0, Ui.dp(a, 6));
        like.setClickable(true);
        final ImageView heart = Ui.icon(a,
                liked0 ? R.drawable.ic_heart_full : R.drawable.ic_heart_line,
                17, liked0 ? 0xFFE05666 : 0xFFB9C4D2);
        like.addView(heart);
        final TextView likeN = Ui.tv(a, likes0 > 0 ? String.valueOf(likes0) : "",
                12, Ui.TEXT_HINT, false);
        likeN.setPadding(Ui.dp(a, 3), 0, 0, 0);
        like.addView(likeN);

        LinearLayout h = Ui.row(a);
        h.setGravity(android.view.Gravity.CENTER_VERTICAL);
        // 2.5.9：设过头像的人显示真图，没设的照旧彩色首字
        View av = Avatars.view(a, 36, (long) Net.Json.num(rv, "user_id", 0),
                (long) Net.Json.num(rv, "avatar_ver", 0), nick);
        LinearLayout.LayoutParams avlp = new LinearLayout.LayoutParams(
                Ui.dp(a, 36), Ui.dp(a, 36));
        avlp.rightMargin = Ui.dp(a, 10);
        h.addView(av, avlp);
        LinearLayout hc = Ui.column(a);
        LinearLayout nameRow = Ui.row(a);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        nameRow.addView(Ui.tv(a, nick + (seq > 0 ? "  #" + seq : ""), 13.5f, Ui.TEXT_MAIN, true));
        View titleChip = TitlePage.chip(a, rv);
        if (titleChip != null) {
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.leftMargin = Ui.dp(a, 6);
            nameRow.addView(titleChip, tlp);
        }
        hc.addView(nameRow);
        TextView t = Ui.tv(a, ago(at) + " · " + (int) Math.round(rating) + " 星", 11.5f, Ui.TEXT_HINT, false);
        t.setPadding(0, Ui.dp(a, 2), 0, 0);
        hc.addView(t);
        h.addView(hc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        h.addView(like);
        card.addView(h);

        boolean noText = body == null || body.trim().length() == 0;
        TextView b = Ui.tv(a, noText ? "该用户只打了分，没写文字" : body,
                14, noText ? Ui.TEXT_HINT : Ui.TEXT_MAIN, false);
        b.setLineSpacing(Ui.dp(a, 4), 1f);
        b.setPadding(0, Ui.dp(a, 8), 0, 0);
        if (!noText) b.setTextIsSelectable(true);
        card.addView(b);

        List<Object> reps = Net.Json.arr(rv, "replies");
        if (!reps.isEmpty()) {
            LinearLayout rbox = Ui.column(a);
            GradientDrawable g = new GradientDrawable();
            g.setColor(0xFFF7FAFC);
            g.setCornerRadius(Ui.dp(a, 8));
            rbox.setBackground(g);
            int p = Ui.dp(a, 10);
            rbox.setPadding(p, p, p, Ui.dp(a, 4));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(a, 10);
            rbox.setLayoutParams(rlp);

            for (int i = 0; i < reps.size(); i++) {
                Map<String, Object> rp = Net.Json.obj(reps.get(i));
                String rn = Net.Json.str(rp, "nickname", "匿名");
                long rat = (long) Net.Json.num(rp, "created_at", 0);
                LinearLayout row = Ui.row(a);
                row.setGravity(Gravity.TOP);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.bottomMargin = Ui.dp(a, 7);
                row.setLayoutParams(lp);
                long ruid = (long) Net.Json.num(rp, "user_id", 0);
                long rver = (long) Net.Json.num(rp, "avatar_ver", 0);
                if (ruid > 0 && rver > 0) {
                    View ra = Avatars.view(a, 20, ruid, rver, rn);
                    LinearLayout.LayoutParams ralp = new LinearLayout.LayoutParams(
                            Ui.dp(a, 20), Ui.dp(a, 20));
                    ralp.rightMargin = Ui.dp(a, 6);
                    ralp.topMargin = Ui.dp(a, 1);
                    row.addView(ra, ralp);
                } else {
                    TextView ab = Ui.tv(a, "↳", 12, Ui.TEXT_HINT, false);
                    ab.setPadding(0, 0, Ui.dp(a, 6), 0);
                    row.addView(ab);
                }
                LinearLayout col = Ui.column(a);
                LinearLayout rname = Ui.row(a);
                rname.setGravity(Gravity.CENTER_VERTICAL);
                rname.addView(Ui.tv(a, rn, 11, Ui.TEXT_HINT, false));
                View rtitle = TitlePage.chip(a, rp);
                if (rtitle != null) {
                    LinearLayout.LayoutParams rtlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rtlp.leftMargin = Ui.dp(a, 5);
                    rname.addView(rtitle, rtlp);
                }
                rname.addView(Ui.tv(a, " · " + ago(rat), 11, Ui.TEXT_HINT, false));
                col.addView(rname);
                TextView rt = Ui.tv(a, Net.Json.str(rp, "body", ""), 13, Ui.TEXT_SUB, false);
                rt.setLineSpacing(Ui.dp(a, 3), 1f);
                rt.setPadding(0, Ui.dp(a, 2), 0, 0);
                rt.setTextIsSelectable(true);
                col.addView(rt);
                row.addView(col, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                rbox.addView(row);
            }
            card.addView(rbox);
        }

        LinearLayout act = Ui.row(a);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = Ui.dp(a, 6);
        act.setLayoutParams(alp);

        // 心形点赞：右上角 ♡/♥，再点一次取消。计数 >0 时跟在心后面
        like.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!Account.loggedIn(a)) {
                    Ui.toast(a, "先到「我的」登录");
                    return;
                }
                Net.call("POST", (course ? "/api/course-reviews/" : "/api/reviews/")
                        + rid + "/like", null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object j) {
                        java.util.Map<String, Object> r = Net.Json.obj(j);
                        boolean now = Boolean.TRUE.equals(r.get("liked"))
                                || Net.Json.num(r, "liked", 0) > 0;
                        int n = (int) Net.Json.num(r, "likes", likes0);
                        heart.setImageResource(now ? R.drawable.ic_heart_full
                                : R.drawable.ic_heart_line);
                        heart.setColorFilter(now ? 0xFFE05666 : 0xFFB9C4D2);
                        likeN.setText(n > 0 ? String.valueOf(n) : "");
                        if (now) Ui.toast(a, "已点有用，作者会在消息里看到");
                    }

                    @Override
                    public void fail(String m) {
                        Ui.toast(a, m);
                    }
                });
            }
        });

        TextView rep = link(a, "回复");
        rep.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!Account.loggedIn(a)) {
                    Ui.toast(a, "先到「我的」登录");
                    return;
                }
                promptText(a, "回复 " + nick, "说点什么...", new StrCb() {
                    @Override
                    public void on(String s) {
                        if (s.length() == 0) return;
                        String path = course ? "/api/course-replies" : "/api/replies";
                        String js = "{\"review_id\":" + rid + ",\"body\":\"" + Account.esc(s) + "\"}";
                        Net.call("POST", path, js, Account.token(a), new Net.Cb() {
                            @Override
                            public void ok(Object j) {
                                Ui.toast(a, "已回复");
                                reload.run();
                            }

                            @Override
                            public void fail(String m) {
                                Ui.toast(a, m);
                            }
                        });
                    }
                });
            }
        });
        act.addView(rep);

        if (!course) {
            TextView rp2 = link(a, "举报");
            rp2.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!Account.loggedIn(a)) {
                        Ui.toast(a, "先到「我的」登录");
                        return;
                    }
                    promptText(a, "举报这条评价", "说明一下理由", new StrCb() {
                        @Override
                        public void on(String s) {
                            if (s.length() == 0) return;
                            String js = "{\"review_id\":" + rid + ",\"reason\":\""
                                    + Account.esc(s) + "\"}";
                            Net.call("POST", "/api/reports", js, Account.token(a), new Net.Cb() {
                                @Override
                                public void ok(Object j) {
                                    Ui.toast(a, "已提交，管理员会处理");
                                }

                                @Override
                                public void fail(String m) {
                                    Ui.toast(a, m);
                                }
                            });
                        }
                    });
                }
            });
            act.addView(rp2);
        }

        if (nick.equals(Account.nick(a)) || Account.isStaff(a)) {
            TextView del = link(a, "删除");
            del.setTextColor(0xFFC53030);
            del.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Ui.confirm(a, "删除这条评价", "删除后无法恢复，确定吗？", "删除", new Runnable() {
                        @Override
                        public void run() {
                            String path = (course ? "/api/course-reviews/"
                                    : "/api/reviews/") + rid;
                            Net.call("DELETE", path, null, Account.token(a), new Net.Cb() {
                                @Override
                                public void ok(Object j) {
                                    Ui.toast(a, "已删除");
                                    reload.run();
                                }

                                @Override
                                public void fail(String m) {
                                    Ui.toast(a, m);
                                }
                            });
                        }
                    });
                }
            });
            act.addView(del);
        }
        card.addView(act);
        return card;
    }

    // ===================== 写评价 =====================

    static View write(final Activity a, final MainActivity host, final boolean course,
                      final long targetId, String targetName, final Runnable onDone,
                      final int preRating, final String preBody) {
        final LinearLayout inner = Ui.column(a);

        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, (course ? "评价课程 · " : "评价老师 · ") + targetName));

        final String btnLabel = preRating > 0 ? "保存修改" : "发表";
        final int[] rating = {preRating > 0 ? preRating : 5};
        final ImageView[] starViews = new ImageView[5];
        LinearLayout starRow = Ui.row(a);
        for (int i = 0; i < 5; i++) {
            ImageView s = new ImageView(a);
            s.setImageResource(R.drawable.ic_star);
            s.setColorFilter(i < rating[0] ? Ui.STAR : Ui.STAR_OFF);
            s.setPadding(0, Ui.dp(a, 6), Ui.dp(a, 10), Ui.dp(a, 6));
            s.setClickable(true);
            starViews[i] = s;
            starRow.addView(s, new LinearLayout.LayoutParams(
                    Ui.dp(a, 30), Ui.dp(a, 30)));
        }
        card.addView(starRow);

        final TextView rateTip = Ui.tv(a, rateWord(rating[0]), 12, Ui.TEXT_HINT, false);
        rateTip.setPadding(0, 0, 0, Ui.dp(a, 8));
        card.addView(rateTip);

        for (int i = 0; i < 5; i++) {
            final int idx = i;
            starViews[i].setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    rating[0] = idx + 1;
                    for (int k = 0; k < 5; k++) {
                        starViews[k].setColorFilter(k <= idx ? Ui.STAR : Ui.STAR_OFF);
                    }
                    rateTip.setText(rateWord(idx + 1));
                }
            });
        }

        final EditText body = Ui.input(a, "", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        body.setHint("说说真实感受：给分、作业、考勤、讲课风格...");
        if (preBody != null && preBody.length() > 0) body.setText(preBody);
        body.setMinLines(4);
        body.setGravity(Gravity.TOP);
        body.setSingleLine(false);
        card.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView err = Ui.tv(a, "", 12.5f, 0xFFC53030, false);
        err.setPadding(0, Ui.dp(a, 8), 0, 0);
        card.addView(err);

        final TextView btn = Ui.button(a, btnLabel, Ui.BRAND);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 12);
        btn.setLayoutParams(blp);
        card.addView(btn);

        TextView tip = Ui.hint(a, "评价提交后立即公开。请文明发言，恶意内容会被下架。\n"
                + "每人每" + (course ? "门课" : "位老师") + "一条，重复提交会覆盖旧的那条。\n"
                + "不想写字也可以：选好星级直接发表，就是一条纯评分。");
        tip.setPadding(0, Ui.dp(a, 10), 0, 0);
        card.addView(tip);

        inner.addView(card);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String txt = body.getText().toString().trim();
                // 2.3.0 起允许只打分不写文字；写了就至少 5 个字（与服务端一致）
                if (txt.length() > 0 && txt.length() < 5) {
                    err.setText("再多写几个字吧（至少 5 个字），或者一个字都不写只打分");
                    return;
                }
                if (txt.length() > 2000) {
                    err.setText("评价最多 2000 字，现在是 " + txt.length() + " 字，删减一下再发吧");
                    return;
                }
                if (rating[0] == 0) {
                    err.setText("先点一下星级");
                    return;
                }
                btn.setEnabled(false);
                btn.setText("提交中...");
                String path = course ? "/api/course-reviews" : "/api/reviews";
                String key = course ? "course_id" : "teacher_id";
                String js = "{\"" + key + "\":" + targetId + ",\"body\":\"" + Account.esc(txt)
                        + "\",\"rating\":" + rating[0] + "}";
                Net.call("POST", path, js, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object j) {
                        Map<String, Object> m = Net.Json.obj(j);
                        Ui.toast(a, Net.Json.str(m, "message", "已发表"));
                        host.pop();
                        if (onDone != null) onDone.run();
                    }

            @Override
            public void fail(String msg) {
                btn.setEnabled(true);
                btn.setText(btnLabel);
                err.setText(msg);
            }
                });
            }
        });

        return Ui.scroll(a, inner);
    }

    static String rateWord(int n) {
        switch (n) {
            case 1:
                return "1 星 · 很不推荐";
            case 2:
                return "2 星 · 不太推荐";
            case 3:
                return "3 星 · 一般";
            case 4:
                return "4 星 · 推荐";
            default:
                return "5 星 · 强烈推荐";
        }
    }

    // ===================== 我的评价 =====================

    public static View myReviews(final Activity a, final MainActivity host) {
        final LinearLayout inner = Ui.column(a);

        TextView tip = Ui.hint(a, "每人每位老师（每门课）一条，重复提交会覆盖旧的那条。点条目可以回去看那条评价。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 10));
        inner.addView(tip);

        // 2.5.0：老师评价 / 课程评价分两栏，各看各的
        final LinearLayout chipsBox = Ui.column(a);
        inner.addView(chipsBox);

        final LinearLayout box = Ui.column(a);
        inner.addView(box);
        box.addView(loading(a, "加载中..."));

        final List<Object> teachers = new ArrayList<Object>();
        final List<Object> courses = new ArrayList<Object>();
        final int[] tab = new int[]{0};
        // 有缓存/旧数据时，刷新失败只在顶部插一条提示，不能把已经看到的内容清掉
        final boolean[] hasData = {false};
        final View[] failView = {null};

        final Runnable[] render = new Runnable[1];
        render[0] = new Runnable() {
            @Override
            public void run() {
                box.removeAllViews();
                final List<Object> list = tab[0] == 0 ? teachers : courses;
                if (list.isEmpty()) {
                    box.addView(notice(a, tab[0] == 0
                            ? "你还没有写过老师评价" : "你还没有写过课程评价"));
                    return;
                }
                for (int i = 0; i < list.size(); i++) {
                    final Map<String, Object> rv = Net.Json.obj(list.get(i));
                    final boolean isCourse = tab[0] == 1;
                    final long goId = (long) Net.Json.num(rv, isCourse ? "course_id" : "teacher_id", 0);
                    final long revId = (long) Net.Json.num(rv, "id", 0);
                    final String name = Net.Json.str(rv, isCourse ? "course_name" : "teacher_name",
                            isCourse ? "（课程已删除）" : "（老师已删除）");
                    String body = Net.Json.str(rv, "body", "");
                    double rating = Net.Json.num(rv, "rating", 0);
                    String status = Net.Json.str(rv, "status", "approved");
                    long at = (long) Net.Json.num(rv, "updated_at",
                            Net.Json.num(rv, "created_at", 0));

                    LinearLayout card = Ui.card(a);
                    card.setClickable(true);
                    card.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (goId <= 0) return;
                            FOCUS_REV = revId;
                            host.push(new MainActivity.Page(
                                    isCourse ? course(a, host, goId, name, null)
                                            : teacher(a, host, goId, name, null),
                                    name, true));
                        }
                    });

                    LinearLayout h = Ui.row(a);
                    h.addView(Ui.tv(a, (isCourse ? "课程 · " : "") + name, 14, Ui.TEXT_MAIN, true),
                            new LinearLayout.LayoutParams(0,
                                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    TextView badge = Ui.tv(a, statusBadge(status), 11, statusColor(status), false);
                    badge.setPadding(Ui.dp(a, 8), Ui.dp(a, 2), Ui.dp(a, 8), Ui.dp(a, 2));
                    GradientDrawable g = new GradientDrawable();
                    g.setColor(statusBg(status));
                    g.setCornerRadius(Ui.dp(a, 10));
                    badge.setBackground(g);
                    h.addView(badge);
                    card.addView(h);

                    TextView st = Ui.tv(a, (int) Math.round(rating) + " 星 · " + ago(at),
                            11.5f, Ui.TEXT_HINT, false);
                    st.setPadding(0, Ui.dp(a, 4), 0, 0);
                    card.addView(st);

                    if (body != null && body.trim().length() > 0) {
                        TextView b = Ui.tv(a, body, 13.5f, Ui.TEXT_SUB, false);
                        b.setLineSpacing(Ui.dp(a, 4), 1f);
                        b.setPadding(0, Ui.dp(a, 7), 0, 0);
                        card.addView(b);
                    } else {
                        TextView only = Ui.tv(a, "仅评分，没有写文字", 11.5f, Ui.TEXT_HINT, false);
                        only.setPadding(0, Ui.dp(a, 7), 0, 0);
                        card.addView(only);
                    }
                    box.addView(card);
                }
            }
        };

        final Runnable[] drawChips = new Runnable[1];
        drawChips[0] = new Runnable() {
            @Override
            public void run() {
                chipsBox.removeAllViews();
                String[] labels = {"老师评价 " + teachers.size(), "课程评价 " + courses.size()};
                chipsBox.addView(Ui.chipRow(a, labels, tab[0], new Ui.ChipCb() {
                    @Override
                    public void pick(int i) {
                        if (tab[0] == i) return;
                        tab[0] = i;
                        drawChips[0].run();   // 先画选中态，再换列表
                        render[0].run();
                    }
                }));
            }
        };

        // 上次的列表先画出来：进页面就能看，网络回来再刷新
        Object cachedMine = Account.cacheGet(a, "my_reviews");
        if (cachedMine != null) {
            Map<String, Object> root = Net.Json.obj(cachedMine);
            teachers.addAll(Net.Json.arr(root, "reviews"));
            courses.addAll(Net.Json.arr(root, "course_reviews"));
            if (!teachers.isEmpty() || !courses.isEmpty()) hasData[0] = true;
            if (teachers.isEmpty() && !courses.isEmpty()) tab[0] = 1;
            drawChips[0].run();
            render[0].run();
        }

        final Runnable[] loadMine = new Runnable[1];
        loadMine[0] = new Runnable() {
            @Override
            public void run() {
                Net.call("GET", "/api/me", null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        Map<String, Object> root = Net.Json.obj(json);
                        Account.cachePut(a, "my_reviews", json);
                        teachers.clear();
                        teachers.addAll(Net.Json.arr(root, "reviews"));
                        courses.clear();
                        courses.addAll(Net.Json.arr(root, "course_reviews"));
                        hasData[0] = true;
                        if (failView[0] != null) {
                            box.removeView(failView[0]);
                            failView[0] = null;
                        }
                        // 有哪栏就默认停在哪栏：只写过课程评价的人进来先看课程
                        if (teachers.isEmpty() && !courses.isEmpty()) tab[0] = 1;
                        drawChips[0].run();
                        render[0].run();
                    }

                    @Override
                    public void fail(final String msg) {
                        if (hasData[0]) {
                            if (failView[0] != null) return;
                            View f = Ui.failBox(a, msg, new Runnable() {
                                @Override
                                public void run() {
                                    if (failView[0] != null) {
                                        box.removeView(failView[0]);
                                        failView[0] = null;
                                    }
                                    loadMine[0].run();
                                }
                            });
                            failView[0] = f;
                            box.addView(f, 0);
                            return;
                        }
                        box.removeAllViews();
                        box.addView(Ui.failBox(a, msg, new Runnable() {
                            @Override
                            public void run() {
                                Ui.showLoading(box, a);
                                loadMine[0].run();
                            }
                        }));
                    }
                });
            }
        };
        loadMine[0].run();

        return Ui.scroll(a, inner);
    }

    static String statusBadge(String s) {
        if ("pending".equals(s)) return "待审";
        if ("removed".equals(s) || "hidden".equals(s)) return "已下架";
        return "已发布";
    }

    static int statusColor(String s) {
        if ("pending".equals(s)) return 0xFF975A16;
        if ("removed".equals(s) || "hidden".equals(s)) return 0xFF742A2A;
        return 0xFF276749;
    }

    static int statusBg(String s) {
        if ("pending".equals(s)) return 0xFFFEFCBF;
        if ("removed".equals(s) || "hidden".equals(s)) return 0xFFFED7D7;
        return 0xFFC6F6D5;
    }

    // ===================== 成员管理（管理员） =====================

    public static View members(final Activity a) {
        final LinearLayout inner = Ui.column(a);
        TextView tip = Ui.hint(a, "删掉一个账号，会同时删掉他发过的所有评价和回复。你自己的账号删不掉。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 10));
        inner.addView(tip);

        final LinearLayout box = Ui.column(a);
        inner.addView(box);

        final Runnable[] reload = new Runnable[1];
        reload[0] = new Runnable() {
            @Override
            public void run() {
                box.removeAllViews();
                box.addView(loading(a, "加载中..."));
                Net.call("GET", "/api/users", null, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        box.removeAllViews();
                        List<Object> users = Net.Json.arr(Net.Json.obj(json), "users");
                        if (users.isEmpty()) {
                            box.addView(notice(a, "还没有成员"));
                            return;
                        }
                        for (int i = 0; i < users.size(); i++) {
                            final Map<String, Object> u = Net.Json.obj(users.get(i));
                            final long uid = (long) Net.Json.num(u, "id", 0);
                            final String nm = Net.Json.str(u, "nickname", "（无昵称）");
                            boolean adm = Net.Json.bool(u, "is_admin", false);
                            String status = Net.Json.str(u, "status", "");
                            long seq = (long) Net.Json.num(u, "seq", 0);
                            long at = (long) Net.Json.num(u, "created_at", 0);
                            boolean self = uid == Account.uid(a);

                            LinearLayout card = Ui.card(a);
                            LinearLayout r = Ui.row(a);
                            // 彩色首字头像（与评价列表一致，2.4.2）
                            TextView av = (TextView) MsgPage.avatarDot(a, nm);
                            LinearLayout.LayoutParams avlp = new LinearLayout.LayoutParams(
                                    Ui.dp(a, 38), Ui.dp(a, 38));
                            avlp.rightMargin = Ui.dp(a, 10);
                            avlp.gravity = Gravity.CENTER_VERTICAL;
                            r.addView(av, avlp);
                            LinearLayout col = Ui.column(a);
                            col.addView(Ui.tv(a, nm + (seq > 0 ? "  #" + seq : ""),
                                    15, Ui.TEXT_MAIN, true));
                            StringBuilder sb = new StringBuilder();
                            sb.append(adm ? "管理员" : "成员");
                            if ("banned".equals(status)) sb.append(" · 已限制");
                            sb.append(" · ID ").append(uid);
                            if (at > 0) sb.append(" · ").append(ago(at));
                            TextView s = Ui.tv(a, sb.toString(), 11.5f, Ui.TEXT_HINT, false);
                            s.setPadding(0, Ui.dp(a, 3), 0, 0);
                            col.addView(s);
                            r.addView(col, new LinearLayout.LayoutParams(0,
                                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                            card.addView(r);

                            LinearLayout act = Ui.row(a);
                            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT);
                            alp.topMargin = Ui.dp(a, 4);
                            act.setLayoutParams(alp);

                            TextView rp = link(a, "重置密码");
                            rp.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    promptText(a, "重置 " + nm + " 的密码", "至少 8 位",
                                            new StrCb() {
                                                @Override
                                                public void on(String s) {
                                                    if (s.length() < 8) {
                                                        Ui.toast(a, "至少 8 位");
                                                        return;
                                                    }
                                                    Net.call("POST",
                                                            "/api/users/" + uid + "/password",
                                                            "{\"password\":\"" + Account.esc(s) + "\"}",
                                                            Account.token(a), new Net.Cb() {
                                                                @Override
                                                                public void ok(Object j) {
                                                                    Ui.toast(a, "密码已重置");
                                                                }

                                                                @Override
                                                                public void fail(String m) {
                                                                    Ui.toast(a, m);
                                                                }
                                                            });
                                                }
                                            });
                                }
                            });
                            act.addView(rp);

                            if (!self) {
                                TextView dl = link(a, "删除账号");
                                dl.setTextColor(0xFFC53030);
                                dl.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        Ui.confirm(a, "删除账号",
                                                "确定删除这个账号？他发过的评价和回复会一起删掉。",
                                                "删除", new Runnable() {
                                                    @Override
                                                    public void run() {
                                                        Net.call("DELETE", "/api/users/" + uid,
                                                                null, Account.token(a),
                                                                new Net.Cb() {
                                                                    @Override
                                                                    public void ok(Object j) {
                                                                        Ui.toast(a, "已删除");
                                                                        reload[0].run();
                                                                    }

                                                                    @Override
                                                                    public void fail(String m) {
                                                                        Ui.toast(a, m);
                                                                    }
                                                                });
                                                    }
                                                });
                                    }
                                });
                                act.addView(dl);
                            }
                            card.addView(act);
                            box.addView(card);
                        }
                    }

                    @Override
                    public void fail(String msg) {
                        box.removeAllViews();
                        box.addView(errorBox(a, msg, reload[0]));
                    }
                });
            }
        };
        reload[0].run();
        return Ui.scroll(a, inner);
    }

    // ===================== 疑似重复检查（管理员） =====================

    /** 同名老师聚成一組展示，点开任意一个进详情页走「合并重复老师」。 */
    /** 与后端一致的姓名归一化：去掉空白，尾部一个或多个「老师」都算同一人。 */
    static String normTeacherName(String name) {
        String s = name == null ? "" : name.trim();
        s = s.replaceAll("[\\s\\u3000]+", "");
        return s.replaceAll("(老师)+$", "");
    }

    public static View duplicates(final Activity a, final MainActivity host) {
        final LinearLayout inner = Ui.column(a);
        TextView tip = Ui.hint(a, "同名老师会聚在一起。点开任意一个，在详情页里可以「合并重复老师」。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 10));
        inner.addView(tip);

        final LinearLayout box = Ui.column(a);
        inner.addView(box);

        final Runnable[] reload = new Runnable[1];
        reload[0] = new Runnable() {
            @Override
            public void run() {
                box.removeAllViews();
                box.addView(loading(a, "正在检查..."));
                // 不依赖后端是否已部署“归一化查重”：拉全量老师，客户端按同一规则分组，
                // 这样「张三」和「张三老师」在旧后端上也能被查出来。
                Net.call("GET", "/api/teachers?sort=count", null, Account.token(a),
                        new Net.Cb() {
                            @Override
                            public void ok(Object json) {
                                box.removeAllViews();
                                List<Object> teachers = Net.Json.arr(Net.Json.obj(json), "teachers");
                                java.util.LinkedHashMap<String, List<Map<String, Object>>> map =
                                        new java.util.LinkedHashMap<String, List<Map<String, Object>>>();
                                for (int i = 0; i < teachers.size(); i++) {
                                    Map<String, Object> t = Net.Json.obj(teachers.get(i));
                                    String key = normTeacherName(Net.Json.str(t, "name", ""));
                                    if (key.length() == 0) continue;
                                    List<Map<String, Object>> g = map.get(key);
                                    if (g == null) {
                                        g = new ArrayList<Map<String, Object>>();
                                        map.put(key, g);
                                    }
                                    g.add(t);
                                }
                                List<List<Map<String, Object>>> groups =
                                        new ArrayList<List<Map<String, Object>>>();
                                for (List<Map<String, Object>> g : map.values()) {
                                    if (g.size() > 1) groups.add(g);
                                }
                                java.util.Collections.sort(groups,
                                        new java.util.Comparator<List<Map<String, Object>>>() {
                                            @Override
                                            public int compare(List<Map<String, Object>> x,
                                                               List<Map<String, Object>> y) {
                                                return y.size() - x.size();
                                            }
                                        });
                                if (groups.isEmpty()) {
                                    box.addView(notice(a, "没有发现同名的老师，很干净"));
                                    return;
                                }
                                for (int i = 0; i < groups.size(); i++) {
                                    List<Map<String, Object>> g = groups.get(i);
                                    final String gname = normTeacherName(
                                            Net.Json.str(g.get(0), "name", ""));
                                    LinearLayout card = Ui.card(a);
                                    card.addView(Ui.sectionTitle(a,
                                            gname + "（" + g.size() + " 条同老师条目）"));
                                    for (int k = 0; k < g.size(); k++) {
                                        final Map<String, Object> m = g.get(k);
                                        final long mid = (long) Net.Json.num(m, "id", 0);
                                        final String mname = Net.Json.str(m, "name", gname);
                                        String sub = Net.Json.str(m, "subject", "未填科目");
                                        long n = (long) Net.Json.num(m, "n", 0);
                                        card.addView(Ui.rowItem(a, R.drawable.ic_school, mname,
                                                sub + " · " + n + " 条评价 · ID " + mid, null,
                                                0xFF6B46C1, new View.OnClickListener() {
                                                    @Override
                                                    public void onClick(View v) {
                                                        host.push(new MainActivity.Page(
                                                                teacher(a, host, mid, mname, null),
                                                                mname, true));
                                                    }
                                                }));
                                    }
                                    box.addView(card);
                                }
                            }

                            @Override
                            public void fail(String msg) {
                                box.removeAllViews();
                                box.addView(errorBox(a, msg, reload[0]));
                            }
                        });
            }
        };
        reload[0].run();
        return Ui.scroll(a, inner);
    }

    // ===================== 反馈箱（反馈 + 许愿 + 举报，管理员） =====================

    /** 小类型徽章：反馈(蓝) / 许愿(紫) / 举报(红)。底色取前景色 8% 透明度。 */
    static TextView typeTag(Activity a, String text, int color) {
        TextView t = Ui.tv(a, text, 10, color, true);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor((color & 0x00FFFFFF) | 0x14000000);
        g.setCornerRadius(Ui.dp(a, 5));
        t.setBackground(g);
        t.setPadding(Ui.dp(a, 7), Ui.dp(a, 2), Ui.dp(a, 7), Ui.dp(a, 3));
        return t;
    }

    /** 分值显示：整数不带小数点（2 而不是 2.0），1.5 保留。 */
    static String ptsTxt(double p) {
        return p == Math.rint(p) ? String.valueOf((long) p) : String.valueOf(p);
    }

    /** 给反馈/举报的提交者加贡献分（管理员），带确认。 */
    static void giveBonusClick(final Activity a, final String kind, final long id,
                               final double pts, final String who, final Runnable done) {
        Ui.confirm(a, "加贡献分",
                "给 " + who + " 的这条" + (kind.equals("feedback") ? "反馈" : "举报")
                        + "加 " + ptsTxt(pts) + " 贡献分？\n每人每条只加一次，加完不能撤销。",
                "加 " + ptsTxt(pts) + " 分",
                new Runnable() {
                    @Override
                    public void run() {
                        Net.call("POST", "/api/bonus",
                                "{\"kind\":\"" + kind + "\",\"id\":" + id + ",\"points\":" + ptsTxt(pts) + "}",
                                Account.token(a), new Net.Cb() {
                                    @Override
                                    public void ok(Object j) {
                                        Ui.toast(a, "已加 " + ptsTxt(pts) + " 分");
                                        done.run();
                                    }

                                    @Override
                                    public void fail(String m) {
                                        Ui.toast(a, m);
                                    }
                                });
                    }
                });
    }

    /** 给反馈提交者发兑换券（管理员），带二次确认；每条反馈只能发一次。 */
    static void giveTicketClick(final Activity a, final long feedbackId, final String who, final Runnable done) {
        promptText(a, "发兑换券", "给「" + who + "」发几张兑换券？（1-100 的整数）", new StrCb() {
            @Override
            public void on(final String amountText) {
                final int amount;
                try {
                    amount = Integer.parseInt(amountText.trim());
                } catch (Exception e) {
                    Ui.toast(a, "数量要填 1-100 的整数");
                    return;
                }
                if (amount < 1 || amount > 100) {
                    Ui.toast(a, "数量要填 1-100 的整数");
                    return;
                }
                promptText(a, "发放理由", "可以留空，默认「反馈奖励」", new StrCb() {
                    @Override
                    public void on(final String reason) {
                        final String r = reason == null ? "" : reason.trim();
                        Ui.confirm(a, "发兑换券", "给「" + who + "」发 " + amount + " 张兑换券？\n每条反馈只能发一次，发出后不能撤回。",
                                "确认发放", new Runnable() {
                                    @Override
                                    public void run() {
                                        Net.call("POST", "/api/feedback/" + feedbackId + "/tickets",
                                                "{\"amount\":" + amount + ",\"reason\":\"" + Account.esc(r) + "\"}",
                                                Account.token(a), new Net.Cb() {
                                                    @Override
                                                    public void ok(Object j) {
                                                        Ui.toast(a, "已发放 " + amount + " 张兑换券");
                                                        done.run();
                                                    }

                                                    @Override
                                                    public void fail(String msg) {
                                                        Ui.toast(a, msg);
                                                    }
                                                });
                                    }
                                });
                    }
                });
            }
        });
    }

    /** 反馈箱：两路并发拉反馈(/api/feedback，含许愿)和举报(/api/reports)，合并按时间倒序。 */
    /**
     * 反馈箱（2.6.3 起带回收站）。
     *
     * <p>返回 Page 而不是 View，因为回收站入口要挂在顶部栏右侧：删掉的反馈和「处理完」的举报
     * 都还留在库里，从顶栏一键翻出来恢复。挂顶栏得改当前页的菜单，所以这里直接建 Page，
     * 由 onShow 保证 pop 回来时按钮文字跟当前处于哪个箱子一致。</p>
     */
    public static MainActivity.Page feedbackBoxPage(final Activity a, final MainActivity host) {
        final boolean fullAdmin = Account.isAdmin(a);
        final int expectedCalls = fullAdmin ? 2 : 1;
        final LinearLayout inner = Ui.column(a);
        TextView tip = Ui.hint(a, fullAdmin
                ? "反馈、许愿、举报都在这里。反馈/许愿默认加 2 分、举报 1.5 分（每人每条只加一次），是否加分、加多少由管理员决定；反馈也可以发兑换券（每条只能发一次）。删掉的东西会先进回收站，随时能恢复。"
                : "反馈、许愿都在这里。运营管理员只能处理 iOS 来源的反馈（可回复或移到回收站）；举报、加分和发兑换券由完整管理员处理。删掉的反馈会先进回收站，随时能恢复。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 10));
        inner.addView(tip);

        final LinearLayout box = Ui.column(a);
        inner.addView(box);

        final List<Object> items = new ArrayList<Object>();
        final int[] doneCnt = new int[1];   // 已返回的请求数（共 2 路）
        final String[] errMsg = new String[1];
        final Runnable[] render = new Runnable[1];
        final Runnable[] reload = new Runnable[1];
        final boolean[] binMode = new boolean[1];

        render[0] = new Runnable() {
            @Override
            public void run() {
                box.removeAllViews();
                if (errMsg[0] != null) {
                    box.addView(errorBox(a, errMsg[0], reload[0]));
                    return;
                }
                if (items.isEmpty()) {
                    if (binMode[0]) {
                        box.addView(notice(a, "回收站是空的"));
                        TextView empty = Ui.hint(a,
                                "删掉的反馈、点过「处理完」的举报都会进这里。刚删过却看不到，通常是线上后端还没更新到 2.6.3。");
                        empty.setPadding(0, Ui.dp(a, 8), 0, 0);
                        box.addView(empty);
                    } else {
                        box.addView(notice(a, "反馈箱空空的"));
                    }
                    return;
                }
                java.util.Collections.sort(items, new java.util.Comparator<Object>() {
                    @Override
                    public int compare(Object x, Object y) {
                        long dx = (long) Net.Json.num(Net.Json.obj(x), "created_at", 0);
                        long dy = (long) Net.Json.num(Net.Json.obj(y), "created_at", 0);
                        return dx < dy ? 1 : dx > dy ? -1 : 0;
                    }
                });
                for (int i = 0; i < items.size(); i++) {
                    final Map<String, Object> f = Net.Json.obj(items.get(i));
                    final String type = Net.Json.str(f, "type", "fb");
                    final long id = (long) Net.Json.num(f, "id", 0);
                    final long uid = (long) Net.Json.num(f, "user_id", 0);
                    final boolean scored = Net.Json.num(f, "scored", 0) > 0;
                    final long ticketsGranted = (long) Net.Json.num(f, "tickets_granted", 0);
                    final boolean report = type.equals("report");
                    final boolean wish = type.equals("wish");
                    final double pts = report ? 1.5 : 2;
                    final String who = report
                            ? Net.Json.str(f, "reporter", "已注销")
                            : Net.Json.str(f, "nickname", "（已注销）");
                    long seq = (long) Net.Json.num(f, "seq", 0);
                    long at = (long) Net.Json.num(f, "created_at", 0);

                    LinearLayout card = Ui.card(a);

                    // 标题行：类型徽章 + 提交人 + 时间
                    LinearLayout h = Ui.row(a);
                    h.setGravity(Gravity.CENTER_VERTICAL);
                    h.addView(typeTag(a, report ? "举报" : (wish ? "许愿" : "反馈"),
                            report ? 0xFFC53030 : (wish ? 0xFF6B46C1 : 0xFF2B6CB0)));
                    TextView nmv = Ui.tv(a, who + (seq > 0 && !report ? "  #" + seq : ""),
                            13, Ui.TEXT_MAIN, true);
                    h.addView(nmv, new LinearLayout.LayoutParams(0,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    h.addView(Ui.tv(a, ago(at), 11, Ui.TEXT_HINT, false));
                    card.addView(h);

                    if (report) {
                        // 举报卡：被举报的评价 + 理由
                        TextView b = Ui.tv(a, Net.Json.str(f, "teacher_name", "（老师已删除）"),
                                13.5f, Ui.TEXT_MAIN, true);
                        b.setPadding(0, Ui.dp(a, 8), 0, 0);
                        card.addView(b);
                        TextView b2 = Ui.tv(a, Net.Json.str(f, "review_body", "（评价已删除）"),
                                13, Ui.TEXT_SUB, false);
                        b2.setLineSpacing(Ui.dp(a, 4), 1f);
                        b2.setPadding(0, Ui.dp(a, 4), 0, 0);
                        b2.setTextIsSelectable(true);
                        card.addView(b2);
                        TextView rs = Ui.tv(a, "理由：" + Net.Json.str(f, "reason", "未填"),
                                12, 0xFF975A16, false);
                        rs.setLineSpacing(Ui.dp(a, 3), 1f);
                        rs.setPadding(0, Ui.dp(a, 7), 0, 0);
                        card.addView(rs);
                        // 2.6.3：举报也能回复了，已经回过的照着反馈的样式列出来
                        addReplyList(a, card, Net.Json.arr(f, "replies"));
                    } else {
                        // 反馈/许愿卡：正文（许愿去掉前缀）+ 已有管理回复
                        String body = Net.Json.str(f, "body", "");
                        if (wish && body.startsWith("【许愿】")) body = body.substring(4);
                        TextView b = Ui.tv(a, body.trim(), 13.5f, Ui.TEXT_SUB, false);
                        b.setLineSpacing(Ui.dp(a, 4), 1f);
                        b.setPadding(0, Ui.dp(a, 7), 0, 0);
                        b.setTextIsSelectable(true);
                        card.addView(b);
                        List<Object> imgs = Net.Json.arr(f, "images");
                        if (imgs.size() > 0) {
                            LinearLayout ir = Ui.row(a);
                            ir.setPadding(0, Ui.dp(a, 9), 0, 0);
                            for (int k = 0; k < imgs.size() && k < 3; k++) {
                                String key = Net.Json.str(Net.Json.obj(imgs.get(k)), "key", "");
                                if (key.length() == 0) continue;
                                View th = Img.thumb(a, Net.API + "/api/feedback/image/" + key, 84);
                                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                                        Ui.dp(a, 84), Ui.dp(a, 84));
                                ilp.rightMargin = Ui.dp(a, 8);
                                ir.addView(th, ilp);
                            }
                            card.addView(ir);
                        }
                        addReplyList(a, card, Net.Json.arr(f, "replies"));
                    }

                    // 操作行：回收站里只给「恢复」；正常箱里是 加分 → 回复 → 删除/处理完
                    LinearLayout ops = Ui.row(a);
                    LinearLayout.LayoutParams opslp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    opslp.topMargin = Ui.dp(a, 10);
                    ops.setLayoutParams(opslp);

                    if (binMode[0]) {
                        TextView rst = link(a, "↩ 恢复");
                        rst.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                v.setEnabled(false);
                                Net.call("POST", (report ? "/api/reports/" : "/api/feedback/") + id + "/restore",
                                        null, Account.token(a), new Net.Cb() {
                                            @Override
                                            public void ok(Object j) {
                                                Ui.toast(a, "已恢复");
                                                reload[0].run();
                                            }

                                            @Override
                                            public void fail(String m) {
                                                v.setEnabled(true);
                                                Ui.toast(a, m);
                                            }
                                        });
                            }
                        });
                        ops.addView(rst);
                        card.addView(ops);
                        box.addView(card);
                        continue;
                    }

                    if (fullAdmin) {
                        if (scored) {
                            TextView sb = Ui.tv(a, "已加过分", 12, Ui.TEXT_HINT, false);
                            ops.addView(sb);
                        } else if (uid > 0) {
                            TextView bn = link(a, "加 " + ptsTxt(pts) + " 分");
                            bn.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    giveBonusClick(a, report ? "report" : "feedback", id, pts, who, reload[0]);
                                }
                            });
                            ops.addView(bn);
                        }
                        if (!report && uid > 0) {
                            if (ticketsGranted > 0) {
                                TextView tb = Ui.tv(a, "已发券 " + ticketsGranted + " 张", 12, Ui.TEXT_HINT, false);
                                tb.setPadding(0, 0, Ui.dp(a, 14), 0);
                                ops.addView(tb);
                            } else {
                                TextView tb = link(a, "发兑换券");
                                tb.setPadding(0, 0, Ui.dp(a, 14), 0);
                                tb.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        giveTicketClick(a, id, who, reload[0]);
                                    }
                                });
                                ops.addView(tb);
                            }
                        }
                    }
                    // 2.6.3：举报也能回复，两个方向共用同一套弹窗，只是地址和提示不同
                    List<Object> reps2 = Net.Json.arr(f, "replies");
                    final String replyUrl = report
                            ? "/api/reports/" + id + "/reply"
                            : "/api/feedback/" + id + "/reply";
                    TextView rp3 = link(a, reps2.isEmpty() ? "回复" : "再回复一条");
                    rp3.setPadding(0, 0, Ui.dp(a, 14), 0);
                    rp3.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            promptText(a, report ? "回复这条举报" : "回复这条反馈",
                                    report ? "举报人会在消息里收到你的回复" : "用户会在消息里收到你的回复",
                                    new StrCb() {
                                        @Override
                                        public void on(String s) {
                                            if (s.length() == 0) return;
                                            Net.call("POST", replyUrl,
                                                    "{\"body\":\"" + Account.esc(s) + "\"}",
                                                    Account.token(a), new Net.Cb() {
                                                        @Override
                                                        public void ok(Object j) {
                                                            Ui.toast(a, "已回复");
                                                            reload[0].run();
                                                        }

                                                        @Override
                                                        public void fail(String m) {
                                                            Ui.toast(a, m);
                                                        }
                                                    });
                                        }
                                    });
                        }
                    });
                    ops.addView(rp3);

                    TextView dl = link(a, report ? "处理完" : "移到回收站");
                    dl.setTextColor(0xFFC53030);
                    dl.setPadding(0, 0, Ui.dp(a, 14), 0);
                    dl.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            Net.call("DELETE", (report ? "/api/reports/" : "/api/feedback/") + id, null,
                                    Account.token(a), new Net.Cb() {
                                        @Override
                                        public void ok(Object j) {
                                            Ui.toast(a, "已移到回收站，可在回收站恢复");
                                            reload[0].run();
                                        }

                                        @Override
                                        public void fail(String m) {
                                            Ui.toast(a, m);
                                        }
                                    });
                        }
                    });
                    ops.addView(dl);
                    card.addView(ops);
                    box.addView(card);
                }
            }
        };

        reload[0] = new Runnable() {
            @Override
            public void run() {
                items.clear();
                doneCnt[0] = 0;
                errMsg[0] = null;
                box.removeAllViews();
                box.addView(loading(a, "加载中..."));
                Net.call("GET", binMode[0] ? "/api/feedback?bin=1" : "/api/feedback", null,
                        Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object json) {
                        List<Object> list = Net.Json.arr(Net.Json.obj(json), "feedback");
                        for (int i = 0; i < list.size(); i++) {
                            Map<String, Object> f = Net.Json.obj(list.get(i));
                            String st = Net.Json.str(f, "status", "");
                            // 客户端按状态兜一层：线上后端还是老版本时不认 bin=1，
                            // 会把正常箱的条目塞进回收站，那就成了「删掉的东西还能再恢复一次」的假象
                            if (binMode[0] ? !st.equals("deleted") : st.equals("deleted")) continue;
                            f.put("type", Net.Json.str(f, "body", "").startsWith("【许愿】") ? "wish" : "fb");
                            items.add(f);
                        }
                        doneCnt[0]++;
                        if (doneCnt[0] >= expectedCalls) render[0].run();
                    }

                    @Override
                    public void fail(String msg) {
                        if (errMsg[0] == null) errMsg[0] = msg;
                        doneCnt[0]++;
                        if (doneCnt[0] >= expectedCalls) render[0].run();
                    }
                });
                if (fullAdmin) {
                    Net.call("GET", binMode[0] ? "/api/reports?bin=1" : "/api/reports", null,
                            Account.token(a), new Net.Cb() {
                        @Override
                        public void ok(Object json) {
                            List<Object> list = Net.Json.arr(Net.Json.obj(json), "reports");
                            for (int i = 0; i < list.size(); i++) {
                                Map<String, Object> r = Net.Json.obj(list.get(i));
                                String st = Net.Json.str(r, "status", "");
                                if (binMode[0] ? !st.equals("done") : st.equals("done")) continue;
                                r.put("type", "report");
                                items.add(r);
                            }
                            doneCnt[0]++;
                            if (doneCnt[0] >= expectedCalls) render[0].run();
                        }

                        @Override
                        public void fail(String msg) {
                            if (errMsg[0] == null) errMsg[0] = msg;
                            doneCnt[0]++;
                            if (doneCnt[0] >= expectedCalls) render[0].run();
                        }
                    });
                }
            }
        };

        // 2.6.3：回收站入口在顶部栏右侧，来回切「回收站 / 反馈箱」两个箱子。
        // 第一版塞在列表底部，得滑到底才看得见，等于没有；顶栏常驻才对。
        final Runnable toggleBin = new Runnable() {
            @Override
            public void run() {
                binMode[0] = !binMode[0];
                host.setTopRight(binMode[0] ? "反馈箱" : "回收站", this);
                reload[0].run();
            }
        };
        final MainActivity.Page page = new MainActivity.Page(Ui.scroll(a, inner), "反馈箱", true);
        page.rightLabel = "回收站";
        page.right = toggleBin;
        // pop 回来时照当前箱子还原顶栏按钮，别停在「反馈箱」上
        page.onShow = new Runnable() {
            @Override
            public void run() {
                host.setTopRight(binMode[0] ? "反馈箱" : "回收站", toggleBin);
            }
        };

        reload[0].run();
        return page;
    }

    /**
     * 反馈 / 举报卡片里的已有回复列表（2.3.0 反馈，2.6.3 举报共用）。
     * 反馈有「用户追问」这个方向，举报只做管理员回复，所以举报的 from_user 恒为 false。
     */
    static void addReplyList(Activity a, LinearLayout card, List<Object> reps) {
        if (reps == null || reps.isEmpty()) return;
        LinearLayout rbox = Ui.column(a);
        android.graphics.drawable.GradientDrawable rg = new android.graphics.drawable.GradientDrawable();
        rg.setColor(0xFFF7FAFC);
        rg.setCornerRadius(Ui.dp(a, 8));
        rbox.setBackground(rg);
        int rp = Ui.dp(a, 10);
        rbox.setPadding(rp, rp, rp, Ui.dp(a, 4));
        for (int k = 0; k < reps.size(); k++) {
            Map<String, Object> rp2 = Net.Json.obj(reps.get(k));
            boolean fromUser = Net.Json.bool(rp2, "from_user", false);
            String whoLabel = fromUser ? "用户追问" : Net.Json.str(rp2, "nickname", "管理员");
            TextView rt = Ui.tv(a,
                    "↳ " + whoLabel
                            + " · " + ago((long) Net.Json.num(rp2, "created_at", 0))
                            + "\n" + Net.Json.str(rp2, "body", ""),
                    12.5f, fromUser ? Ui.BRAND_DARK : Ui.TEXT_SUB, false);
            rt.setLineSpacing(Ui.dp(a, 3), 1f);
            rt.setTextIsSelectable(true);
            rbox.addView(rt);
            rbox.addView(Ui.space(a, 6));
        }
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(a, 8);
        rbox.setLayoutParams(rlp);
        card.addView(rbox);
    }

    // ===================== 添加老师 =====================

    /** 2.6.0：老师详情页「＋ 科目」弹窗。登录后谁都能补，重名由后端拦。 */
    static void openAddSubject(final Activity a, final long tid, final String tname,
                               final Runnable after) {
        if (!Account.loggedIn(a)) {
            Ui.toast(a, "先到「我的」登录");
            return;
        }
        final EditText inp = Ui.input(a, "", InputType.TYPE_CLASS_TEXT);
        inp.setSingleLine(true);
        inp.setHint("如 大物实验 / 大学物理");
        LinearLayout body = Ui.column(a);
        TextView tip = Ui.hint(a, "一个老师可以带多门课，写清楚科目 / 院系，别人也能看到。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 10));
        body.addView(tip);
        body.addView(inp);
        Ui.fancyDialog(a, "给「" + tname + "」加科目", body,
                new String[]{"取消", "添加"}, new int[]{0, 1},
                new View.OnClickListener[]{null, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        final String s = inp.getText().toString().trim();
                        if (s.length() == 0) {
                            Ui.toast(a, "科目不能为空");
                            return;
                        }
                        String js = "{\"name\":\"" + Account.esc(s) + "\"}";
                        Net.call("POST", "/api/teachers/" + tid + "/subjects", js,
                                Account.token(a), new Net.Cb() {
                                    @Override
                                    public void ok(Object j) {
                                        Ui.toast(a, "已添加「" + s + "」");
                                        listDirty = true;
                                        after.run();
                                    }

                                    @Override
                                    public void fail(String m) {
                                        Ui.toast(a, m);
                                    }
                                });
                    }
                }}).show();
    }

    static View addTeacher(final Activity a, final MainActivity host, final Runnable after) {
        return teacherForm(a, host, null, after);
    }

    /**
     * 老师表单。info 为 null 时是新增，否则是编辑（2.4.5 新增编辑态，
     * 管理员或词条创建者可从详情页进来改姓名 / 科目）。
     */
    static View teacherForm(final Activity a, final MainActivity host,
                            final Map<String, Object> info, final Runnable after) {
        final boolean edit = info != null;
        final long tid = edit ? (long) Net.Json.num(info, "id", 0) : 0;

        final LinearLayout inner = Ui.column(a);
        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, edit ? "编辑老师" : "新增老师"));
        TextView tip = Ui.hint(a, edit
                ? "只改有依据的信息，改错了别人也会看到。"
                : "只加真的在带课的老师。乱加会被下架。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 6));
        card.addView(tip);

        final EditText nm = Ui.input(a, edit ? Net.Json.str(info, "name", "") : "",
                InputType.TYPE_CLASS_TEXT);
        final EditText sub = Ui.input(a, edit ? Net.Json.str(info, "subject", "") : "",
                InputType.TYPE_CLASS_TEXT);
        card.addView(Ui.fieldStack(a, "姓名", "至少 2 个字", nm));
        card.addView(Ui.fieldStack(a, "主科目（选填）",
                "如 大物实验；更多科目到详情页点「＋ 科目」", sub));

        final TextView err = Ui.tv(a, "", 12.5f, 0xFFC53030, false);
        err.setPadding(0, Ui.dp(a, 8), 0, 0);
        card.addView(err);

        final String btnText = edit ? "保存" : "添加";
        final TextView btn = Ui.button(a, btnText, Ui.BRAND);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 12);
        btn.setLayoutParams(blp);
        card.addView(btn);
        inner.addView(card);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String n = nm.getText().toString().trim();
                if (n.length() < 2) {
                    err.setText("姓名至少 2 个字");
                    return;
                }
                if (!Account.loggedIn(a)) {
                    err.setText("请先到「我的」登录");
                    return;
                }
                btn.setEnabled(false);
                btn.setText("提交中...");
                String js = "{\"name\":\"" + Account.esc(n) + "\",\"subject\":\""
                        + Account.esc(sub.getText().toString().trim()) + "\"}";
                String method = edit ? "PATCH" : "POST";
                String path = edit ? "/api/teachers/" + tid : "/api/teachers";
                Net.call(method, path, js, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object j) {
                        Map<String, Object> m = Net.Json.obj(j);
                        long newId = edit ? tid : (long) Net.Json.num(m, "id", 0);
                        String savedName = n;
                        host.pop();          // 关掉表单页
                        if (after != null) after.run();
                        if (edit) {
                            Ui.toast(a, "已保存");
                            return;
                        }
                        // 2.4.5：添加完直接进这位老师的评价页，不用用户自己在列表里再找一遍
                        if (newId > 0) {
                            host.push(new MainActivity.Page(
                                    teacher(a, host, newId, savedName, after),
                                    savedName, true));
                        } else {
                            Ui.toast(a, Net.Json.str(m, "message", "已添加"));
                        }
                    }

                    @Override
                    public void fail(String msg) {
                        btn.setEnabled(true);
                        btn.setText(btnText);
                        err.setText(msg);
                    }
                });
            }
        });
        return Ui.scroll(a, inner);
    }

    // ===================== 添加 / 编辑课程 =====================

    /** info 为 null 时是新增，否则是编辑。 */
    static View courseForm(final Activity a, final MainActivity host,
                           final Map<String, Object> info, final Runnable after) {
        final boolean edit = info != null;
        final long cid = edit ? (long) Net.Json.num(info, "id", 0) : 0;

        final LinearLayout inner = Ui.column(a);
        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, edit ? "编辑课程" : "新增课程"));
        TextView tip = Ui.hint(a, "课程名写全称，方便同学搜到。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 6));
        card.addView(tip);

        final EditText nm = Ui.input(a, edit ? Net.Json.str(info, "name", "") : "",
                InputType.TYPE_CLASS_TEXT);
        card.addView(Ui.fieldStack(a, "课程名", "如 电路与电子技术(2)", nm));

        final EditText hrs = Ui.numInput(a, edit && Net.Json.num(info, "hours", 0) > 0
                ? Calc.num(Net.Json.num(info, "hours", 0)) : "");
        final EditText parts = Ui.input(a, edit ? Net.Json.str(info, "score_parts", "") : "",
                InputType.TYPE_CLASS_TEXT);
        final EditText mj = Ui.input(a, edit ? Net.Json.str(info, "majors", "") : "",
                InputType.TYPE_CLASS_TEXT);

        card.addView(Ui.fieldStack(a, "课时", "如 64（选填）", hrs));
        card.addView(Ui.fieldStack(a, "成绩构成", "如 30+70", parts));
        card.addView(Ui.fieldStack(a, "适用专业", "如 计算机（选填）", mj));

        final TextView err = Ui.tv(a, "", 12.5f, 0xFFC53030, false);
        err.setPadding(0, Ui.dp(a, 8), 0, 0);
        card.addView(err);

        final TextView btn = Ui.button(a, edit ? "保存" : "添加", Ui.BRAND);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 12);
        btn.setLayoutParams(blp);
        card.addView(btn);
        inner.addView(card);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String n = nm.getText().toString().trim();
                String h = hrs.getText().toString().trim();
                if (n.length() < 2) {
                    err.setText("课程名至少 2 个字");
                    return;
                }
                if (h.length() > 0) {
                    int hv = (int) Calc.parse(h);
                    if (hv < 1 || hv > 300) {
                        err.setText("课时填 1-300 的整数");
                        return;
                    }
                }
                if (!Account.loggedIn(a)) {
                    err.setText("请先到「我的」登录");
                    return;
                }
                btn.setEnabled(false);
                btn.setText("提交中...");
                String js = "{\"name\":\"" + Account.esc(n) + "\""
                        + ",\"score_parts\":\"" + Account.esc(parts.getText().toString().trim()) + "\""
                        + ",\"majors\":\"" + Account.esc(mj.getText().toString().trim()) + "\""
                        + ",\"hours\":" + (h.length() > 0
                        ? String.valueOf((int) Calc.parse(h)) : "null") + "}";
                String method = edit ? "PATCH" : "POST";
                String path = edit ? "/api/courses/" + cid : "/api/courses";
                Net.call(method, path, js, Account.token(a), new Net.Cb() {
                    @Override
                    public void ok(Object j) {
                        Map<String, Object> m = Net.Json.obj(j);
                        long newId = (long) Net.Json.num(m, "id", 0);
                        String savedName = Net.Json.str(m, "name", n);
                        host.pop();          // 关掉表单页
                        if (after != null) after.run();
                        if (edit) {
                            Ui.toast(a, "已保存");
                            return;
                        }
                        // 2.4.5：新增完直接进这门课的评价页
                        if (newId > 0) {
                            host.push(new MainActivity.Page(
                                    course(a, host, newId, savedName, after),
                                    savedName, true));
                        } else {
                            Ui.toast(a, Net.Json.str(m, "message", "已添加"));
                        }
                    }

                    @Override
                    public void fail(String msg) {
                        btn.setEnabled(true);
                        btn.setText(edit ? "保存" : "添加");
                        err.setText(msg);
                    }
                });
            }
        });
        return Ui.scroll(a, inner);
    }

    // ===================== 批量导入课程（管理员） =====================

    static View importCourses(final Activity a, final Runnable after) {
        final LinearLayout inner = Ui.column(a);
        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "批量导入课程"));
        TextView tip = Ui.hint(a, "粘一段名单，一行一个。重名自动跳过，一次最多 300 门。");
        tip.setPadding(0, 0, 0, Ui.dp(a, 6));
        card.addView(tip);

        final EditText body = Ui.input(a, "", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        body.setHint("电路与电子技术(2)\n高等数学A\n大学物理实验");
        body.setMinLines(8);
        body.setSingleLine(false);
        body.setGravity(Gravity.TOP);
        card.addView(body);

        final TextView err = Ui.tv(a, "", 12.5f, 0xFFC53030, false);
        err.setPadding(0, Ui.dp(a, 8), 0, 0);
        card.addView(err);

        final TextView btn = Ui.button(a, "开始导入", Ui.BRAND);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 12);
        btn.setLayoutParams(blp);
        card.addView(btn);
        inner.addView(card);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String t = body.getText().toString().trim();
                if (t.length() == 0) {
                    err.setText("先粘贴课程名单，一行一个");
                    return;
                }
                btn.setEnabled(false);
                btn.setText("导入中...");
                Net.call("POST", "/api/courses/import",
                        "{\"text\":\"" + Account.esc(t) + "\"}", Account.token(a), new Net.Cb() {
                            @Override
                            public void ok(Object j) {
                                Map<String, Object> m = Net.Json.obj(j);
                                long created = (long) Net.Json.num(m, "created", 0);
                                long skipped = (long) Net.Json.num(m, "skipped", 0);
                                long invalid = (long) Net.Json.num(m, "invalid", 0);
                                String msg = "新建 " + created + " 门，跳过 " + skipped + " 门"
                                        + (invalid > 0 ? "，无效 " + invalid + " 条" : "");
                                Ui.toast(a, msg);
                                btn.setEnabled(true);
                                btn.setText("开始导入");
                                if (after != null) after.run();
                            }

                            @Override
                            public void fail(String msg) {
                                btn.setEnabled(true);
                                btn.setText("开始导入");
                                err.setText(msg);
                            }
                        });
            }
        });
        return Ui.scroll(a, inner);
    }

    // ===================== 老师红榜 =====================

    static final String[] HONORS = {"李岩", "贾慧", "郭帅", "王本阳", "李丽",
            "田文杰", "范光华", "刘一", "焦威严"};

    public static View honor(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);

        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "老师红榜"));
        TextView note = Ui.hint(a, "上榜教师均为大家公认正向推荐，榜单不设负面评价、不排名、"
                + "不打分对比。未上榜不代表教师不好，仅因样本有限或暂无同学反馈，"
                + "本榜仅供选课参考，无任何恶意评价。");
        note.setLineSpacing(Ui.dp(a, 4), 1f);
        card.addView(note);

        for (int i = 0; i < HONORS.length; i += 3) {
            LinearLayout row = Ui.row(a);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = Ui.dp(a, 10);
            row.setLayoutParams(rlp);
            for (int k = 0; k < 3; k++) {
                int idx = i + k;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (k > 0) lp.leftMargin = Ui.dp(a, 8);
                if (idx >= HONORS.length) {
                    row.addView(new View(a), lp);
                    continue;
                }
                TextView chip = Ui.tv(a, HONORS[idx] + " 老师", 13, Ui.TEXT_MAIN, false);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(0, Ui.dp(a, 9), 0, Ui.dp(a, 9));
                GradientDrawable g = new GradientDrawable();
                g.setColor(0xFFEBF8FF);
                g.setCornerRadius(Ui.dp(a, 8));
                chip.setBackground(g);
                row.addView(chip, lp);
            }
            card.addView(row);
        }
        inner.addView(card);

        LinearLayout card2 = Ui.card(a);
        card2.addView(Ui.sectionTitle(a, "相关"));
        TextView pdf = Ui.button(a, "下载实验课表（PDF）", Ui.BRAND);
        pdf.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.busy(pdf, true, "正在下载…");
                Pdf.open(a, Version.HOME + "books/schedule.pdf", "2026秋季-实验课表",
                        new Runnable() {
                            @Override
                            public void run() {
                                Ui.busy(pdf, false, null);
                            }
                        });
            }
        });
        card2.addView(pdf);

        TextView wr = Ui.button(a, "给老师写评价", Ui.BRAND);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = Ui.dp(a, 10);
        wr.setLayoutParams(wlp);
        wr.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.push(new MainActivity.Page(teachers(a, host), "老师评价", true));
            }
        });
        card2.addView(wr);
        inner.addView(card2);

        return Ui.scroll(a, inner);
    }

    // ===================== 意见反馈 =====================

    public static View feedback(final Activity a) {
        return feedback(a, "");
    }

    /** 带实验上下文的反馈：preset 会预填在输入框里，用户可继续补充。 */
    public static View feedback(final Activity a, final String preset) {
        final LinearLayout inner = Ui.column(a);
        LinearLayout card = Ui.card(a);
        card.addView(Ui.sectionTitle(a, "意见反馈"));
        TextView tip = Ui.hint(a, "用着不顺手、数据不对、想加功能，都可以写在这里。管理员能看到。"
                + " 可以配图（最多 3 张），截图会自动压缩。"
                + (preset != null && preset.length() > 0 ? "\n已经带上实验名、版本和页面入口，补充你看到的现象就行。" : ""));
        tip.setPadding(0, 0, 0, Ui.dp(a, 6));
        card.addView(tip);

        final EditText body = Ui.input(a, "", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        body.setHint("写点什么...");
        body.setMinLines(5);
        body.setSingleLine(false);
        body.setGravity(Gravity.TOP);
        if (preset != null && preset.length() > 0) {
            body.setText(preset);
            body.setSelection(body.getText().length());
        }
        card.addView(body);

        final List<Uri> picked = new ArrayList<Uri>();
        final LinearLayout pickRow = Ui.row(a);
        pickRow.setPadding(0, Ui.dp(a, 9), 0, 0);
        card.addView(pickRow);
        final Runnable[] redraw = new Runnable[1];
        redraw[0] = new Runnable() {
            @Override
            public void run() {
                pickRow.removeAllViews();
                for (int i = 0; i < picked.size(); i++) {
                    final int idx = i;
                    View thumb = ImgSend.preview(a, picked.get(i), 72, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            picked.remove(idx);
                            redraw[0].run();
                        }
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            Ui.dp(a, 72), Ui.dp(a, 72));
                    lp.rightMargin = Ui.dp(a, 8);
                    pickRow.addView(thumb, lp);
                }
                if (picked.size() < ImgSend.MAX) {
                    TextView add = Ui.tv(a, "＋\n图片", 12, Ui.BRAND, true);
                    add.setGravity(Gravity.CENTER);
                    add.setBackground(Ui.stroke(0xFFEAF2FB, 10, 0xFFC9DBF5, 1, a));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            Ui.dp(a, 72), Ui.dp(a, 72));
                    add.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (!(a instanceof MainActivity)) return;
                            ((MainActivity) a).pickImage(new MainActivity.PickCb() {
                                @Override
                                public void pick(Uri uri) {
                                    if (picked.size() >= ImgSend.MAX) {
                                        Ui.toast(a, "最多发 3 张图");
                                        return;
                                    }
                                    picked.add(uri);
                                    redraw[0].run();
                                }
                            });
                        }
                    });
                    pickRow.addView(add, lp);
                }
                TextView count = Ui.tv(a, picked.isEmpty() ? "可附截图，最多 3 张"
                                : "已选 " + picked.size() + "/3 张，点右上角 ✕ 可删",
                        11, Ui.TEXT_HINT, false);
                count.setPadding(Ui.dp(a, 4), 0, 0, 0);
                pickRow.addView(count, new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
        };
        redraw[0].run();

        TextView diag = Ui.tv(a, "复制本机诊断信息", 12, Ui.BRAND, true);
        diag.setPadding(0, Ui.dp(a, 8), 0, 0);
        diag.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.copy(a, "【哈威工具箱 · 本机诊断】\n版本 " + Version.APP_VER
                        + "\nAndroid " + android.os.Build.VERSION.RELEASE
                        + "\n" + LabLog.dump(a, 20));
            }
        });
        card.addView(diag);

        final TextView btn = Ui.button(a, "提交反馈", Ui.BRAND);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 12);
        btn.setLayoutParams(blp);
        card.addView(btn);
        inner.addView(card);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String t = body.getText().toString().trim();
                if (t.length() == 0 && picked.isEmpty()) {
                    Ui.toast(a, "写点内容，或者发张图");
                    return;
                }
                if (!Account.loggedIn(a)) {
                    Ui.toast(a, "请先到「我的」登录");
                    return;
                }
                btn.setEnabled(false);
                btn.setText(picked.isEmpty() ? "提交中..." : "处理图片中...");
                final List<Uri> sending = new ArrayList<Uri>(picked);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        String imgs;
                        try {
                            imgs = sending.isEmpty() ? ""
                                    : ",\"images\":" + ImgSend.json(a, sending);
                        } catch (final Throwable ex) {
                            a.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    btn.setEnabled(true);
                                    btn.setText("提交反馈");
                                    Ui.toast(a, ex.getMessage() == null ? "图片处理失败" : ex.getMessage());
                                }
                            });
                            return;
                        }
                        final String fImgs = imgs;
                        a.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                btn.setText("提交中...");
                                Net.call("POST", "/api/feedback", "{\"body\":\"" + Account.esc(t) + "\""
                                                + fImgs + "}", Account.token(a), new Net.Cb() {
                                            @Override
                                            public void ok(Object j) {
                                                Ui.toast(a, "已收到，谢谢反馈");
                                                body.setText("");
                                                picked.clear();
                                                redraw[0].run();
                                                btn.setEnabled(true);
                                                btn.setText("提交反馈");
                                            }

                                            @Override
                                            public void fail(String msg) {
                                                btn.setEnabled(true);
                                                btn.setText("提交反馈");
                                                Ui.toast(a, msg);
                                            }
                                        });
                            }
                        });
                    }
                }).start();
            }
        });
        return Ui.scroll(a, inner);
    }

    // ===================== 小工具 =====================

    interface SegCb {
        void pick(int i);
    }

    interface StrCb {
        void on(String s);
    }

    static LinearLayout seg(Activity a, String[] labels, int cur, final SegCb cb) {
        LinearLayout r = Ui.row(a);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFE8EEF5);
        bg.setCornerRadius(Ui.dp(a, 8));
        r.setBackground(bg);
        int p = Ui.dp(a, 3);
        r.setPadding(p, p, p, p);

        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView t = Ui.tv(a, labels[i], 12.5f, i == cur ? Color.WHITE : Ui.TEXT_SUB, i == cur);
            t.setGravity(Gravity.CENTER);
            t.setPadding(Ui.dp(a, 8), Ui.dp(a, 7), Ui.dp(a, 8), Ui.dp(a, 7));
            if (i == cur) {
                GradientDrawable g = new GradientDrawable();
                g.setColor(Ui.BRAND);
                g.setCornerRadius(Ui.dp(a, 6));
                t.setBackground(g);
            }
            t.setClickable(true);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cb.pick(idx);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = Ui.dp(a, 3);
            r.addView(t, lp);
        }
        return r;
    }

    static TextView link(Activity a, String text) {
        TextView t = Ui.tv(a, text, 12.5f, Ui.BRAND, false);
        t.setPadding(0, Ui.dp(a, 6), Ui.dp(a, 18), Ui.dp(a, 4));
        t.setClickable(true);
        return t;
    }

    static View linkRow(Activity a, String text, View.OnClickListener click) {
        TextView t = Ui.tv(a, text, 13.5f, Ui.BRAND, false);
        t.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 2));
        t.setClickable(true);
        t.setOnClickListener(click);
        return t;
    }

    static String stars(double v) {
        int n = (int) Math.round(v);
        if (n < 0) n = 0;
        if (n > 5) n = 5;
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= 5; i++) b.append(i <= n ? "★" : "☆");
        return b.toString();
    }

    static View loading(Activity a, String text) {
        TextView t = Ui.tv(a, text, 13, Ui.TEXT_HINT, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(a, 34), 0, Ui.dp(a, 34));
        return t;
    }

    /** 加载失败：矢量图标 + 原因 + 重试。 */
    static View errorBox(final Activity a, String msg, final Runnable reload) {
        return Ui.empty(a, R.drawable.ic_cloud_off, "加载失败", msg, "重试",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        reload.run();
                    }
                });
    }

    static View notice(Activity a, String text) {
        TextView t = Ui.tv(a, text, 13, Ui.TEXT_HINT, false);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(a, 30), 0, Ui.dp(a, 30));
        return t;
    }

    static void promptText(Activity a, String title, String hint, final StrCb cb) {
        final EditText e = Ui.input(a, "", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setHint(hint);
        e.setMinLines(3);
        e.setSingleLine(false);
        e.setGravity(Gravity.TOP);
        LinearLayout wrap = Ui.column(a);
        wrap.addView(e);
        Ui.fancyDialog(a, title, wrap,
                new String[]{"取消", "发送"}, new int[]{0, 1},
                new View.OnClickListener[]{
                        null,
                        new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                cb.on(e.getText().toString().trim());
                            }
                        }
                });
    }

    static String ago(long ms) {
        if (ms <= 0) return "";
        long d = System.currentTimeMillis() - ms;
        if (d < 0) d = 0;
        if (d < 60000L) return "刚刚";
        if (d < 3600000L) return (d / 60000L) + " 分钟前";
        if (d < 86400000L) return (d / 3600000L) + " 小时前";
        if (d < 30L * 86400000L) return (d / 86400000L) + " 天前";
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date(ms));
    }
}
