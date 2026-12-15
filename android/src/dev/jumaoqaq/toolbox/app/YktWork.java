package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 作业作答页（leaf_type=6）。走学堂云 LMS，协议和试卷、考试都不是一套。
 *
 * <p>链路：leaf_info 换 exercise_id + sku_id → get_exercise_list 拿题
 * → problem_apply 逐题提交。作业独有：提交立刻返回对错（data.is_right /
 * my_score），界面直接告诉用户「答对了得 X 分」。</p>
 *
 * <p>提交体三条铁律（和试卷/考试串了会静默失败）：</p>
 * <ul>
 * <li>classroom_id 是<b>数字</b>，problem_id 是<b>字符串</b>；</li>
 * <li>选择题 answer 是数组 ["A"] / ["A","C"]，填空是 answers 对象，主观是 answer 对象；</li>
 * <li>每个题型只能带一个答案键。</li>
 * </ul>
 *
 * <p>主观题图片在选图时立刻上传七牛（不等交卷），失败当场报错。</p>
 */
public class YktWork {

    /** 作业题图挂在雨课堂 CDN 上，Referer 必须是主站（考试页就是这么干的，不传默认拿自己网站会 403/慢）。 */
    private static final String IMG_REF = Ykt.BASE + "/";

    private final Activity a;
    private final MainActivity host;
    private final String cid;
    private final String leafId;
    private final String fallbackTitle;

    private final LinearLayout root;
    private final TextView head;
    private final TextView meta;
    private final LinearLayout body;

    private final List<Q> qs = new ArrayList<Q>();
    private String rawJson = "";
    private String exerciseId = "";
    private String skuId = "";

    /** 一道题：服务端数据 + 作答草稿 + 控件引用放一起。作业页卡片少（几道到十几道），不分层没代价。 */
    private static class Q {
        String id = "";
        String type = "1";
        String typeName = "";
        double score = 1;
        String stem = "";

        final List<String[]> opts = new ArrayList<String[]>();   // [key, html]
        int blanks = 0;

        // 草稿（含回填）
        final List<String> sel = new ArrayList<String>();
        final Map<String, String> blankVals = new LinkedHashMap<String, String>();
        String text = "";
        final List<String> pics = new ArrayList<String>();
        boolean answered;
        String resultText = "";

        // 控件
        LinearLayout card;
        TextView tag;
        TextView btn;
        TextView result;
        final List<View> optRows = new ArrayList<View>();
        LinearLayout picRow;
        boolean submitting;
    }

    public static View build(Activity a, MainActivity host, String cid,
                             String leafId, String title) {
        YktWork w = new YktWork(a, host, cid, leafId, title);
        w.load();
        // 和考试页一样必须包滚动容器，否则题多/图大时整页滑不动
        return Ui.scrollTight(a, w.root);
    }

    private YktWork(Activity a, MainActivity host, String cid, String leafId, String title) {
        this.a = a;
        this.host = host;
        this.cid = cid;
        this.leafId = leafId;
        this.fallbackTitle = title;
        this.root = Ui.column(a);

        LinearLayout card = Ui.card(a);
        head = Ui.tv(a, title, 15f, Ui.TEXT_MAIN, true);
        card.addView(head);
        meta = Ui.tv(a, "加载中…", 12f, Ui.TEXT_HINT, false);
        meta.setPadding(0, Ui.dp(a, 6), 0, 0);
        card.addView(meta);
        root.addView(card);
        root.addView(Ui.space(a, 12));

        body = Ui.column(a);
        root.addView(body);
        root.addView(Ui.space(a, 12));
    }

    // ================= 加载 =================

    private void load() {
        Ykt.leafInfo(a, cid, leafId, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                meta.setOnClickListener(null);
                exerciseId = Ykt.leafBizId(j);
                skuId = Net.Json.str(Net.Json.obj(Net.Json.obj(j).get("data")), "sku_id", "");
                if (exerciseId.length() == 0) {
                    meta.setText("取不到这份作业的编号。");
                    return;
                }
                loadList();
            }

            @Override
            public void fail(String msg) {
                retryTip("节点信息加载失败：" + msg, new Runnable() {
                    @Override
                    public void run() {
                        load();
                    }
                });
            }
        });
    }

    /** 失败提示点一下就重来，不用退回列表再进。 */
    private void retryTip(String text, final Runnable again) {
        meta.setText(text + "（点这里重试）");
        meta.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                meta.setOnClickListener(null);
                meta.setText("正在重新加载…");
                again.run();
            }
        });
    }

    private void loadList() {
        if (skuId.length() == 0) {
            // 没有就试 cid（个别版本 sku 缺失，用 classroom_id 也能命中）
            android.util.Log.w("YktWork", "leaf_info 没给 sku_id，拿 cid 试");
            skuId = cid;
        }
        Ykt.exerciseList(a, exerciseId, skuId, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                rawJson = String.valueOf(j);
                List<Object> probs = Net.Json.arr(Net.Json.obj(
                        Net.Json.obj(j).get("data")), "problems");
                if (probs.isEmpty()) {
                    meta.setText("作业列表是空的，或结构没认出来（可反馈原始数据）。");
                    return;
                }
                parse(probs);
                render();
            }

            @Override
            public void fail(String msg) {
                retryTip("题目加载失败：" + msg, new Runnable() {
                    @Override
                    public void run() {
                        loadList();
                    }
                });
            }
        });
    }

    private void parse(List<Object> probs) {
        qs.clear();
        for (int i = 0; i < probs.size(); i++) {
            Map<String, Object> m = Net.Json.obj(probs.get(i));
            // 有的版本题目字段平铺，有的包在 content 里
            Map<String, Object> c = Net.Json.obj(m.get("content"));
            if (c.isEmpty()) c = m;

            Q q = new Q();
            q.id = idOf(m.get("problem_id"));
            if (q.id.length() == 0) q.id = idOf(m.get("id"));
            if (q.id.length() == 0) q.id = idOf(c.get("_id"));
            if (q.id.length() == 0) q.id = idOf(c.get("ProblemID"));
            if (q.id.length() == 0 || "0".equals(q.id)) continue;

            q.type = Net.Json.str(c, "ProblemType", "1");
            q.typeName = Net.Json.str(c, "TypeRenameText", typeName(q.type));
            q.score = Net.Json.num(c, "Score", Net.Json.num(c, "score", 1));

            q.stem = Net.Json.str(c, "Body", "");
            if (q.stem.length() == 0) q.stem = Net.Json.str(c, "body", "");
            if (q.stem.length() == 0) q.stem = Net.Json.str(c, "Content", "");
            if (q.stem.length() == 0) q.stem = Net.Json.str(c, "content", "");
            if (q.stem.length() == 0) q.stem = Net.Json.str(c, "Stem", "");
            List<Object> bodyArr = Net.Json.arr(c, "_Body");
            if (q.stem.length() == 0 && !bodyArr.isEmpty()) {
                // 填空题干是分片数组，纯空位标记跳过只拼文字
                StringBuilder sb = new StringBuilder();
                int marks = 0;
                for (int k = 0; k < bodyArr.size(); k++) {
                    String piece = String.valueOf(bodyArr.get(k));
                    if (piece.length() == 0) continue;
                    if (isBlankMark(piece)) {
                        marks++;
                        continue;
                    }
                    sb.append(piece);
                }
                q.stem = sb.toString();
                q.blanks = marks;
            }
            q.blanks = (int) Net.Json.num(c, "Blanks", q.blanks);
            if (q.blanks == 0 && !bodyArr.isEmpty()) {
                int marks = 0;
                for (int k = 0; k < bodyArr.size(); k++) {
                    if (isBlankMark(String.valueOf(bodyArr.get(k)))) marks++;
                }
                q.blanks = marks;
            }

            List<Object> opts = Net.Json.arr(c, "Options");
            for (int k = 0; k < opts.size(); k++) {
                Map<String, Object> o = Net.Json.obj(opts.get(k));
                String key = Net.Json.str(o, "key", Net.Json.str(o, "Key", ""));
                String val = Net.Json.str(o, "value", Net.Json.str(o, "Value", ""));
                if (key.length() > 0) q.opts.add(new String[]{key, val});
            }

            applySaved(q, Net.Json.obj(m.get("user")));
            qs.add(q);
        }
    }

    /** 已作答回填：user.answer 是选择题数组 / 主观题对象；user.my_answers 是填空映射。 */
    private void applySaved(Q q, Map<String, Object> user) {
        if (user.isEmpty()) return;
        Map<String, String> blank = new LinkedHashMap<String, String>();
        Map<String, Object> my = Net.Json.obj(user.get("my_answers"));
        for (Map.Entry<String, Object> e : my.entrySet()) {
            blank.put(e.getKey(), String.valueOf(e.getValue()));
        }
        if (!blank.isEmpty()) {
            q.blankVals.putAll(blank);
            q.answered = true;
        }
        Object ans = user.get("answer");
        if (ans instanceof List) {
            for (int i = 0; i < Net.Json.arr(ans).size(); i++) {
                String s = String.valueOf(Net.Json.arr(ans).get(i));
                if (s.matches("[A-Ha-h]")) q.sel.add(s.toUpperCase());
            }
            if (!q.sel.isEmpty()) q.answered = true;
        } else if (ans instanceof Map) {
            Map<String, Object> am = Net.Json.obj(ans);
            q.text = Net.Json.str(am, "content", "");
            List<Object> ps = Net.Json.arr(am, "pics");
            for (int i = 0; i < ps.size(); i++) {
                String u = picUrl(ps.get(i));
                if (u.length() > 0) q.pics.add(u);
            }
            if (q.text.length() > 0 || !q.pics.isEmpty()) q.answered = true;
        }
    }

    private static String picUrl(Object v) {
        if (v == null) return "";
        if (v instanceof Map) {
            Map<String, Object> m = Net.Json.obj(v);
            String u = Net.Json.str(m, "pic", Net.Json.str(m, "thumb", ""));
            return u;
        }
        return String.valueOf(v);
    }

    /** "___" / "$1$" / 下划线串 都算空位标记。 */
    private static boolean isBlankMark(String s) {
        String t = s.trim();
        return t.matches("_{2,}") || t.matches("\\$\\d+\\$") || "___".equals(t);
    }

    // ================= 渲染 =================

    private void render() {
        body.removeAllViews();
        double total = 0;
        for (int i = 0; i < qs.size(); i++) total += qs.get(i).score;
        head.setText(fallbackTitle.length() > 0 ? fallbackTitle : "作业");
        refreshMeta();

        for (int i = 0; i < qs.size(); i++) {
            body.addView(cardOf(i, qs.get(i)));
            if (i < qs.size() - 1) body.addView(Ui.space(a, 12));
        }
    }

    private void refreshMeta() {
        int done = 0;
        for (int i = 0; i < qs.size(); i++) {
            if (qs.get(i).answered) done++;
        }
        double total = 0;
        for (int i = 0; i < qs.size(); i++) total += qs.get(i).score;
        meta.setText("共 " + qs.size() + " 题 · 总分 " + trim(total)
                + " · 已提交 " + done + " 题（逐题提交，提交后立刻出对错）");
    }

    private View cardOf(final int idx, final Q q) {
        LinearLayout card = Ui.card(a);
        q.card = card;

        LinearLayout headRow = Ui.row(a);
        TextView title = Ui.tv(a, "第 " + (idx + 1) + " 题 · " + q.typeName
                + (q.score > 0 ? " · " + trim(q.score) + " 分" : ""), 14f, Ui.TEXT_MAIN, true);
        headRow.addView(title, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        q.tag = Ui.tag(a, q.answered ? "已提交" : "未提交",
                Ui.soft(q.answered ? Ui.OK : Ui.TEXT_HINT),
                q.answered ? Ui.OK : Ui.TEXT_HINT);
        headRow.addView(q.tag);
        card.addView(headRow);

        card.addView(Ui.space(a, 8));

        if (YktHtml.plain(q.stem).length() == 0 && YktHtml.images(q.stem).isEmpty()
                && q.opts.isEmpty() && q.blanks == 0) {
            card.addView(Ui.tv(a, q.stem.length() > 0
                            ? "题干有数据但显示不出来（可能是特殊格式）。"
                            : "题目结构没认出来。", 13f, Ui.DANGER, false));
            TextView copy = Ui.link(a, "复制原始数据");
            copy.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    copyRaw();
                }
            });
            card.addView(copy);
            q.btn = null;
            return card;
        }

        // 题干（HTML 富文本 + 独立图片），带主站 Referer
        if (q.stem.length() > 0) {
            card.addView(YktHtml.stem(a, q.stem, 14f, IMG_REF));
        }

        // 选择题
        if (q.opts.size() > 0) {
            card.addView(Ui.space(a, 6));
            for (int k = 0; k < q.opts.size(); k++) {
                final String[] o = q.opts.get(k);
                // 选项是图（或文带图）时：行内只摆文字，图片抽出来摆行下方——
                // 行内 ImageGetter 加载失败是静默的，用户会看到光秃秃的字母
                List<String> oimgs = YktHtml.images(o[1]);
                String optHtml = oimgs.isEmpty() ? o[1]
                        : o[1].replaceAll("(?i)<img[^>]*>", "");
                LinearLayout row = Ui.row(a);
                row.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 6));
                TextView badge = letterBadge(o[0], q.sel.contains(o[0]));
                row.addView(badge);
                row.addView(Ui.hspace(a, 10));
                row.addView(YktHtml.text(a, optHtml, 14f, Ui.TEXT_MAIN, IMG_REF),
                        new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                row.setClickable(true);
                row.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        pick(q, o[0]);
                    }
                });
                q.optRows.add(row);
                card.addView(row);
                // 选项图片摆选项行下面，带失败重试；点图也算选这项
                for (int im = 0; im < oimgs.size(); im++) {
                    LinearLayout wrap = new LinearLayout(a);
                    wrap.setOrientation(LinearLayout.VERTICAL);
                    wrap.setPadding(Ui.dp(a, 38), 0, 0, 0);
                    wrap.addView(YktHtml.imgBox(a, oimgs.get(im), IMG_REF));
                    wrap.setClickable(true);
                    wrap.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            pick(q, o[0]);
                        }
                    });
                    LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT);
                    wlp.topMargin = Ui.dp(a, 4);
                    card.addView(wrap, wlp);
                }
            }
            if (isMulti(q.type)) {
                card.addView(Ui.hint(a, "多选：点选/再点取消，全部选完点「提交本题」。"));
            }
        }

        // 填空
        for (int k = 1; k <= q.blanks; k++) {
            LinearLayout row = Ui.row(a);
            row.setPadding(0, Ui.dp(a, 4), 0, Ui.dp(a, 4));
            TextView lb = Ui.tv(a, "空 " + k, 12f, Ui.TEXT_SUB, false);
            lb.setWidth(Ui.dp(a, 44));
            row.addView(lb);
            final String key = String.valueOf(k);
            String v = q.blankVals.get(key);
            EditText et = Ui.input(a, v == null ? "" : v, InputType.TYPE_CLASS_TEXT);
            et.setHint("第 " + k + " 空");
            et.addTextChangedListener(new BlankWatcher(q, key));
            row.addView(et, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            card.addView(row);
        }

        // 主观题
        if ("5".equals(q.type)) {
            final EditText et = Ui.input(a, q.text, InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            et.setMinLines(3);
            et.setGravity(Gravity.TOP);
            et.setHint("写下你的答案…");
            et.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int a1, int b, int c) {
                }

                @Override
                public void onTextChanged(CharSequence s, int a1, int b, int c) {
                }

                @Override
                public void afterTextChanged(Editable e) {
                    q.text = e.toString().trim();
                }
            });
            card.addView(et);

            q.picRow = Ui.column(a);
            card.addView(q.picRow);

            TextView addPic = Ui.link(a, "＋ 添加图片（拍照或相册，选完自动上传）");
            addPic.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    addPic(q);
                }
            });
            card.addView(addPic);
            renderPics(q);
        }

        // 结果行
        q.result = Ui.tv(a, q.resultText, 13f, Ui.TEXT_MAIN, false);
        q.result.setPadding(0, Ui.dp(a, 8), 0, 0);
        if (q.resultText.length() == 0) q.result.setVisibility(View.GONE);
        card.addView(q.result);

        // 提交按钮
        TextView btn = Ui.button(a, q.answered ? "重新提交" : "提交本题", Ui.BRAND);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 10);
        btn.setLayoutParams(blp);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                submit(q);
            }
        });
        q.btn = btn;
        card.addView(btn);
        return card;
    }

    private TextView letterBadge(String key, boolean on) {
        TextView tv = Ui.tv(a, key, 13f, on ? 0xFFFFFFFF : Ui.TEXT_MAIN, true);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(on ? Ui.BRAND : 0xFFEDF0F4);
        tv.setBackground(g);
        int d = Ui.dp(a, 28);
        tv.setLayoutParams(new LinearLayout.LayoutParams(d, d));
        return tv;
    }

    /** 点选项。单选直接覆盖；多选切换。只刷颜色，不重建卡片（输入框不失焦）。 */
    private void pick(Q q, String key) {
        if (isMulti(q.type)) {
            if (q.sel.contains(key)) q.sel.remove(key);
            else q.sel.add(key);
        } else {
            q.sel.clear();
            q.sel.add(key);
        }
        refreshOpts(q);
    }

    private void refreshOpts(Q q) {
        int n = q.card == null ? 0 : q.card.getChildCount();
        int oi = 0;
        for (int i = 0; i < n; i++) {
            View v = q.card.getChildAt(i);
            if (!(v instanceof LinearLayout) || !q.optRows.contains(v)) continue;
            LinearLayout row = (LinearLayout) v;
            String[] o = q.opts.get(oi++);
            boolean on = q.sel.contains(o[0]);
            TextView badge = (TextView) row.getChildAt(0);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(on ? Ui.BRAND : 0xFFEDF0F4);
            badge.setBackground(g);
            badge.setTextColor(on ? 0xFFFFFFFF : Ui.TEXT_MAIN);
            row.setBackgroundColor(on ? 0x1A2B6CB0 : 0x00000000);
        }
    }

    private void renderPics(final Q q) {
        if (q.picRow == null) return;
        q.picRow.removeAllViews();
        if (q.pics.isEmpty()) return;
        LinearLayout row = Ui.row(a);
        row.setPadding(0, Ui.dp(a, 8), 0, 0);
        for (int i = 0; i < q.pics.size() && i < 6; i++) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    Ui.dp(a, 64), Ui.dp(a, 64));
            if (i > 0) lp.leftMargin = Ui.dp(a, 6);
            row.addView(iv, lp);
            Img.loadYkt(a, q.pics.get(i), Ykt.BASE + "/", new Img.BitmapCb() {
                @Override
                public void ok(Bitmap bm) {
                    if (iv.isAttachedToWindow()) iv.setImageBitmap(bm);
                }

                @Override
                public void fail(String msg) {
                    if (iv.isAttachedToWindow()) iv.setBackgroundColor(0xFFF2F3F5);
                }
            });
        }
        q.picRow.addView(row);
    }

    // ================= 图片上传 =================

    private void addPic(final Q q) {
        host.pickImage(new MainActivity.PickCb() {
            @Override
            public void pick(Uri uri) {
                readAndUpload(q, uri);
            }
        });
    }

    private void readAndUpload(final Q q, final Uri uri) {
        Ui.toast(a, "正在上传图片…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    java.io.InputStream in = a.getContentResolver().openInputStream(uri);
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    in.close();
                    final byte[] bytes = bos.toByteArray();
                    final String ext = extOf(a, uri);
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Ykt.uploadImage(a, cid, bytes, ext, new Ykt.Cb() {
                                @Override
                                public void ok(Object url) {
                                    q.pics.add(String.valueOf(url));
                                    renderPics(q);
                                    Ui.toast(a, "图片已上传");
                                }

                                @Override
                                public void fail(String msg) {
                                    told("图片上传失败", msg);
                                }
                            });
                        }
                    });
                } catch (Exception e) {
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            told("图片读取失败", String.valueOf(e));
                        }
                    });
                }
            }
        }).start();
    }

    private String extOf(Activity a, Uri uri) {
        try {
            String t = a.getContentResolver().getType(uri);
            if (t != null) {
                if (t.contains("png")) return "png";
                if (t.contains("webp")) return "webp";
                if (t.contains("gif")) return "gif";
            }
        } catch (Exception ignored) {
        }
        return "jpg";
    }

    // ================= 提交 =================

    private void submit(final Q q) {
        if (q.submitting) return;
        String err = validate(q);
        if (err.length() > 0) {
            Ui.toast(a, err);
            return;
        }
        q.submitting = true;
        Ui.busy(q.btn, true, "提交中…");

        String body = applyBody(q);
        Ykt.problemApply(a, body, new Ykt.Cb() {
            @Override
            public void ok(Object j) {
                if (!Ykt.okLms(j)) {
                    done(q);
                    told("提交失败", "雨课堂没接受这次提交。\n" + clip(String.valueOf(j)));
                    return;
                }
                Map<String, Object> d = Net.Json.obj(Net.Json.obj(j).get("data"));
                boolean right = Net.Json.bool(d, "is_right", false);
                double score = Net.Json.num(d, "my_score", Double.NaN);
                long left = Net.Json.lng(d, "left_times", -1);
                q.answered = true;
                StringBuilder sb = new StringBuilder();
                if (!Double.isNaN(score)) {
                    sb.append(right ? "回答正确，得 " : "已提交，得 ");
                    sb.append(trim(score)).append(" 分");
                    if (!right && "1".equals(q.type)) sb.append("（回答有误）");
                } else {
                    sb.append(right ? "回答正确" : "已提交");
                }
                if (left >= 0) sb.append("，还可重做 ").append(left).append(" 次");
                q.resultText = sb.toString();
                done(q);
                q.result.setText(q.resultText);
                q.result.setTextColor(right ? Ui.OK : Ui.TEXT_MAIN);
                q.result.setVisibility(View.VISIBLE);
                q.tag.setText("已提交");
                q.tag.setTextColor(Ui.OK);
                refreshMeta();
            }

            @Override
            public void fail(String msg) {
                done(q);
                told("提交失败", msg);
            }
        });
    }

    private void done(Q q) {
        q.submitting = false;
        if (q.btn != null) Ui.busy(q.btn, false, null);
        if (q.btn != null) q.btn.setText("重新提交");
    }

    private String validate(Q q) {
        if (q.opts.size() > 0) {
            if (q.sel.isEmpty()) return "先选一个选项";
            if (!isMulti(q.type) && q.sel.size() > 1) return "单选只能选一个";
            return "";
        }
        if (q.blanks > 0) {
            return q.blankVals.isEmpty() ? "填空还有没填的" : "";
        }
        if ("5".equals(q.type)) {
            return (q.text.length() == 0 && q.pics.isEmpty())
                    ? "主观题写点内容或传图" : "";
        }
        return "该题型（" + q.typeName + "）App 内暂不支持，请到网页端作答";
    }

    /** 作业提交体：classroom_id 是数字、problem_id 是字符串、每题型一个答案键。 */
    private String applyBody(Q q) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"classroom_id\":").append(cidNum()).append(",\"problem_id\":\"")
                .append(esc(q.id)).append('"');
        if (q.opts.size() > 0) {
            sb.append(",\"answer\":[");
            for (int i = 0; i < q.sel.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(esc(q.sel.get(i))).append('"');
            }
            sb.append(']');
        } else if (q.blanks > 0) {
            sb.append(",\"answers\":{");
            List<String> keys = new ArrayList<String>(q.blankVals.keySet());
            java.util.Collections.sort(keys);
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append('"').append(esc(keys.get(i))).append("\":\"")
                        .append(esc(q.blankVals.get(keys.get(i)))).append('"');
            }
            sb.append('}');
        } else if ("5".equals(q.type)) {
            sb.append(",\"answer\":{\"content\":\"").append(esc(q.text))
                    .append("\",\"pics\":[");
            for (int i = 0; i < q.pics.size(); i++) {
                if (i > 0) sb.append(',');
                String u = q.pics.get(i);
                sb.append("{\"pic\":\"").append(esc(u)).append("\",\"thumb\":\"")
                        .append(esc(u)).append("\"}");
            }
            sb.append("],\"audios\":[],\"attachments\":{\"filelist\":[]}}");
        }
        sb.append('}');
        return sb.toString();
    }

    private String cidNum() {
        String c = cid.trim();
        if (c.matches("\\d+")) return c;
        return "\"" + esc(c) + "\"";   // 万一不是纯数字，退回字符串
    }

    // ================= 杂项 =================

    private boolean isMulti(String type) {
        return "2".equals(type) || "3".equals(type);
    }

    private static String typeName(String t) {
        if ("1".equals(t)) return "单选题";
        if ("2".equals(t)) return "多选题";
        if ("3".equals(t)) return "投票";
        if ("4".equals(t)) return "填空题";
        if ("5".equals(t)) return "主观题";
        return "题目";
    }

    private void copyRaw() {
        try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Activity.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("ykt-hw",
                    rawJson.length() > 12000 ? rawJson.substring(0, 12000) : rawJson));
            Ui.toast(a, "原始数据已复制");
        } catch (Exception e) {
            Ui.toast(a, "复制失败");
        }
    }

    private void told(String title, String msg) {
        new AlertDialog.Builder(a).setTitle(title).setMessage(msg)
                .setPositiveButton("知道了", null)
                .setNeutralButton("复制详情", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        copyRaw();
                    }
                })
                .show();
    }

    private static String trim(double v) {
        if (Math.abs(v - Math.rint(v)) < 0.001) return String.valueOf((long) v);
        return String.valueOf(v);
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
                .replace("\r", "");
    }

    private static String clip(String s) {
        if (s == null) return "";
        return s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }

    private static String idOf(Object v) {
        return Ykt.idOf(v);
    }

    private class BlankWatcher implements TextWatcher {
        private final Q q;
        private final String key;

        BlankWatcher(Q q, String key) {
            this.q = q;
            this.key = key;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int a, int b, int c) {
        }

        @Override
        public void onTextChanged(CharSequence s, int a, int b, int c) {
        }

        @Override
        public void afterTextChanged(Editable e) {
            String v = e.toString().trim();
            if (v.length() == 0) q.blankVals.remove(key);
            else q.blankVals.put(key, v);
        }
    }
}
