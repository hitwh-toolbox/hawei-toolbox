package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 全局搜索：一处搜实验 / 老师 / 课程，点结果直达对应页。
 *
 * <p>实验是内置数据（Exps.ALL），本地过滤；老师和课程拉一次全量列表
 * （几十条，可控）缓存在页里本地过滤——比每敲一个字发一次请求省心，
 * 也避免后端为搜索加参数。结果按组展示，实验在最上（离本页最近的使用场景）。</p>
 */
public class SearchPage {

    public static View build(final Activity a, final MainActivity host) {
        LinearLayout inner = Ui.column(a);

        // ---- 输入框 ----
        final EditText q = Ui.input(a, "", android.text.InputType.TYPE_CLASS_TEXT);
        q.setHint("实验名 / 老师姓名 / 课程名");
        q.setSingleLine(true);

        final TextView clear = Ui.tv(a, "×", 20f, Ui.TEXT_HINT, false);
        clear.setGravity(Gravity.CENTER);
        clear.setContentDescription("清空搜索");
        clear.setClickable(true);
        clear.setVisibility(View.GONE);

        LinearLayout searchRow = Ui.row(a);
        searchRow.addView(q, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                Ui.dp(a, 40), Ui.dp(a, 42));
        clp.leftMargin = Ui.dp(a, 4);
        searchRow.addView(clear, clp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(a, 8);
        inner.addView(searchRow, slp);

        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                q.setText("");
                q.requestFocus();
                InputMethodManager imm = (InputMethodManager)
                        a.getSystemService(Activity.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(q, InputMethodManager.SHOW_IMPLICIT);
            }
        });

        // 进页直接聚焦，少点一次
        q.post(new Runnable() {
            @Override
            public void run() {
                q.requestFocus();
                InputMethodManager imm = (InputMethodManager)
                        a.getSystemService(Activity.INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(q, InputMethodManager.SHOW_IMPLICIT);
            }
        });

        // ---- 结果区 ----
        final LinearLayout box = Ui.column(a);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 10);
        inner.addView(box, blp);

        // ---- 数据：老师 / 课程全量缓存（进页拉一次） ----
        final List<Map<String, Object>> teachers = new ArrayList<Map<String, Object>>();
        final List<Map<String, Object>> courses = new ArrayList<Map<String, Object>>();
        final boolean[] tReady = {false};
        final boolean[] cReady = {false};

        Net.call("GET", "/api/teachers", null, null, new Net.Cb() {
            @Override
            public void ok(Object j) {
                List<Object> arr = Net.Json.arr(Net.Json.obj(j), "teachers");
                for (int i = 0; i < arr.size(); i++) teachers.add(Net.Json.obj(arr.get(i)));
                tReady[0] = true;
                renderNow(a, host, box, q, teachers, courses, tReady, cReady);
            }

            @Override
            public void fail(String m) {
                tReady[0] = true;
                renderNow(a, host, box, q, teachers, courses, tReady, cReady);
            }
        });
        Net.call("GET", "/api/courses", null, null, new Net.Cb() {
            @Override
            public void ok(Object j) {
                List<Object> arr = Net.Json.arr(Net.Json.obj(j), "courses");
                for (int i = 0; i < arr.size(); i++) courses.add(Net.Json.obj(arr.get(i)));
                cReady[0] = true;
                renderNow(a, host, box, q, teachers, courses, tReady, cReady);
            }

            @Override
            public void fail(String m) {
                cReady[0] = true;
                renderNow(a, host, box, q, teachers, courses, tReady, cReady);
            }
        });

        // ---- 输入即搜 ----
        q.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a2, int b, int c2) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a2, int b, int c2) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                clear.setVisibility(s != null && s.length() > 0
                        ? View.VISIBLE : View.GONE);
                renderNow(a, host, box, q, teachers, courses, tReady, cReady);
            }
        });

        // 初始状态：给点引导
        TextView hint0 = Ui.hint(a, "输入关键字，实验、老师、课程一处直达。");
        hint0.setPadding(0, Ui.dp(a, 8), 0, 0);
        box.addView(hint0);

        return Ui.scroll(a, inner);
    }

    /** 按当前关键字重画结果（三组：实验 / 老师 / 课程）。 */
    private static void renderNow(final Activity a, final MainActivity host,
                                  LinearLayout box, EditText q,
                                  List<Map<String, Object>> teachers,
                                  List<Map<String, Object>> courses,
                                  boolean[] tReady, boolean[] cReady) {
        if (!box.isAttachedToWindow()) return;
        String key = q.getText().toString().trim().toLowerCase(Locale.ROOT);
        box.removeAllViews();

        if (key.length() == 0) {
            TextView h = Ui.hint(a, "输入关键字，实验、老师、课程一处直达。");
            h.setPadding(0, Ui.dp(a, 8), 0, 0);
            box.addView(h);
            return;
        }

        // ---- 实验（内置，永远可搜） ----
        List<ExpDef> exps = new ArrayList<ExpDef>();
        for (ExpDef d : Exps.ALL) {
            if (hit(d.name, key) || (d.note != null && hit(d.note, key))
                    || hit(d.category, key)) {
                exps.add(d);
            }
        }
        int total = exps.size();
        if (total > 0) {
            groupHead(a, box, "实验", total);
            int shown = 0;
            for (final ExpDef d : exps) {
                if (shown++ >= 8) break;
                box.addView(Ui.rowItem(a, R.drawable.ic_science, d.name,
                        d.category + (d.note != null && d.note.length() > 0
                                ? " · " + oneLine(d.note) : ""),
                        null, Ui.catColor(d.category), new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                host.push(ExpPage.build(a, host, d));
                            }
                        }));
            }
        }

        // ---- 老师 ----
        List<Map<String, Object>> hitT = new ArrayList<Map<String, Object>>();
        if (tReady[0]) {
            for (Map<String, Object> t : teachers) {
                String nm = Net.Json.str(t, "name", "");
                String sub = Net.Json.str(t, "subject", "");
                if (hit(nm, key) || hit(sub, key)) hitT.add(t);
            }
        }
        total += hitT.size();
        if (hitT.size() > 0) {
            groupHead(a, box, "老师", hitT.size());
            int shown = 0;
            for (final Map<String, Object> t : hitT) {
                if (shown++ >= 8) break;
                final long id = (long) Net.Json.num(t, "id", 0);
                final String nm = Net.Json.str(t, "name", "（未命名）");
                box.addView(Ui.rowItem(a, R.drawable.ic_star, nm,
                        Net.Json.str(t, "subject", "") + " · "
                                + (long) Net.Json.num(t, "n", 0) + " 条评价",
                        null, 0xFF6B46C1, new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                host.push(new MainActivity.Page(
                                        EvalPage.teacher(a, host, id, nm, null), nm, true));
                            }
                        }));
            }
        }

        // ---- 课程 ----
        List<Map<String, Object>> hitC = new ArrayList<Map<String, Object>>();
        if (cReady[0]) {
            for (Map<String, Object> c : courses) {
                String nm = Net.Json.str(c, "name", "");
                String mj = Net.Json.str(c, "majors", "");
                if (hit(nm, key) || hit(mj, key)) hitC.add(c);
            }
        }
        total += hitC.size();
        if (hitC.size() > 0) {
            groupHead(a, box, "课程", hitC.size());
            int shown = 0;
            for (final Map<String, Object> c : hitC) {
                if (shown++ >= 8) break;
                final long id = (long) Net.Json.num(c, "id", 0);
                final String nm = Net.Json.str(c, "name", "（未命名）");
                box.addView(Ui.rowItem(a, R.drawable.ic_book, nm,
                        (long) Net.Json.num(c, "n", 0) + " 条评价",
                        null, 0xFF2C7A7B, new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                host.push(new MainActivity.Page(
                                        EvalPage.course(a, host, id, nm, null), nm, true));
                            }
                        }));
            }
        }

        // ---- 空态 ----
        if (total == 0 && tReady[0] && cReady[0]) {
            TextView h = Ui.hint(a, "没有匹配的实验、老师或课程。换个词试试。");
            h.setPadding(0, Ui.dp(a, 12), 0, 0);
            box.addView(h);
        } else if (!tReady[0] || !cReady[0]) {
            // 数据还没到齐且本地部分没命中时，别急着说没有——给个加载提示
            if (total == 0) {
                TextView h = Ui.hint(a, "正在取老师和课程列表…");
                h.setPadding(0, Ui.dp(a, 12), 0, 0);
                box.addView(h);
            }
        }
    }

    private static boolean hit(String s, String key) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(key);
    }

    private static String oneLine(String s) {
        if (s == null) return "";
        String t = s.replace("\n", " ").trim();
        return t.length() > 24 ? t.substring(0, 24) + "…" : t;
    }

    /** 分组小标题：「实验 · 3 个」。 */
    private static void groupHead(Activity a, LinearLayout box, String label, int n) {
        TextView h = Ui.tv(a, label + " · " + n + " 个", 12f, Ui.TEXT_HINT, true);
        h.setPadding(0, Ui.dp(a, n == 0 ? 4 : 12), 0, Ui.dp(a, 4));
        box.addView(h);
    }
}
