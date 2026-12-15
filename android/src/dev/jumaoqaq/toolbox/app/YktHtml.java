package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.Html;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 题干/选项富文本渲染（作业和考试共用）。
 *
 * <p>题面是 HTML：&lt;p&gt;、&lt;br&gt;、&lt;img&gt;。做法：
 * 文本走 Html.fromHtml，&lt;img&gt; 用异步 ImageSpan（加载完重排一遍），
 * 同时把图片 URL 抽出来备用——有的题面图片太大，内联 span 排版会挤，
 * 调用方可以选「文本 + 下方独立图」的摆法。</p>
 */
public class YktHtml {

    /** 抽出 &lt;img src&gt;。rain:// 是课件内部资源取不到，丢弃；// 补 https:。 */
    public static List<String> images(String html) {
        List<String> out = new ArrayList<String>();
        if (html == null) return out;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("<img[^>]+src\\s*=\\s*[\"']?([^\"'\\s>]+)", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(html);
        while (m.find()) {
            String raw = m.group(1);
            // 内嵌 base64 图直接透传（Img.load 支持解码），rain:// 是课件内部资源取不到，丢弃
            if (raw.startsWith("data:image")) {
                if (!out.contains(raw)) out.add(raw);
                continue;
            }
            String u = fixUrl(raw);
            if (u != null && !out.contains(u)) out.add(u);
        }
        return out;
    }

    /** URL 规范化：协议相对补 https、相对路径补主站、rain:// 和 data: 直接不要。 */
    public static String fixUrl(String raw) {
        if (raw == null) return null;
        String u = raw.trim();
        if (u.length() == 0) return null;
        if (u.startsWith("rain://") || u.startsWith("data:")) return null;
        if (u.startsWith("//")) u = "https:" + u;
        else if (u.startsWith("/")) u = Ykt.BASE + u;
        else if (!u.startsWith("http")) u = Ykt.BASE + "/" + u;
        return u;
    }

    /** HTML 转纯文本（只用于日志和提示）。 */
    public static String plain(String html) {
        if (html == null) return "";
        String t = html.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
                .replace("&quot;", "\"");
        return t.replaceAll("[ \\t\\x0B\\f\\r]+", " ").trim();
    }

    /**
     * HTML 渲染成一个 TextView（内联图片，加载完重排）。
     * 选项这种短文本用它；题干图片多的话建议 {@link #stem}（文+图分体）。
     */
    public static TextView text(final Activity a, String html, float sp, int color) {
        return text(a, html, sp, color, null);
    }

    /** 同上，带图片 Referer（考试/试卷的 CDN 图 Referer 不对会 403）。 */
    public static TextView text(final Activity a, String html, float sp, int color,
                                final String imgReferer) {
        final TextView tv = Ui.tv(a, "", sp, color, false);
        if (html == null || html.trim().length() == 0) {
            tv.setText("");
            return tv;
        }
        String clean = html.replace("\r", "").replace("\n", "<br>");
        if (!clean.contains("<")) {
            tv.setText(clean);
            return tv;
        }
        try {
            tv.setText(Html.fromHtml(clean, getter(a, tv, imgReferer), null));
        } catch (Throwable badHtml) {
            // 结构脏的 HTML 不能让页面白屏
            tv.setText(plain(clean));
        }
        return tv;
    }

    /** 题干：文本在上，图片逐张摆下面（FIT_CENTER，宽度撑满）。 */
    public static LinearLayoutCompat stem(final Activity a, String html, float sp) {
        return stem(a, html, sp, null);
    }

    /** 同上，带图片 Referer。 */
    public static LinearLayoutCompat stem(final Activity a, String html, float sp,
                                          String imgReferer) {
        LinearLayoutCompat box = new LinearLayoutCompat(a);
        box.setOrientation(LinearLayoutCompat.VERTICAL);
        String noImg = html == null ? "" : html
                .replaceAll("(?i)<img[^>]*>", "").replace("\r", "").replace("\n", "<br>");
        if (plain(noImg).length() > 0) {
            box.addView(text(a, noImg, sp, Ui.TEXT_MAIN, imgReferer));
        }
        List<String> imgs = images(html);
        for (int i = 0; i < imgs.size(); i++) {
            LinearLayoutCompat.LayoutParams lp = new LinearLayoutCompat.LayoutParams(
                    LinearLayoutCompat.LayoutParams.MATCH_PARENT,
                    LinearLayoutCompat.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(a, 6);
            box.addView(imgBox(a, imgs.get(i), imgReferer), lp);
        }
        // 有数据但什么都没渲染出来：给个明确提示，不再静默空白让用户以为题目本来就空
        if (box.getChildCount() == 0 && html != null && html.trim().length() > 0) {
            box.addView(Ui.tv(a, "（题干含 App 暂不支持的内容格式，显示为空）",
                    12f, Ui.TEXT_HINT, false));
        }
        return box;
    }

    /**
     * 单张题图：加载失败不静默消失——灰底 + 「点击重试」，点一下重新走缓存/网络。
     * 之前是失败只铺个灰块，用户看到空白还以为是题面本来就空。
     */
    public static View imgBox(final Activity a, final String url, final String referer) {
        final FrameLayout box = new FrameLayout(a);
        final android.widget.ImageView iv = new android.widget.ImageView(a);
        iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        iv.setAdjustViewBounds(true);
        box.addView(iv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        final TextView hint = Ui.tv(a, "图片加载失败，点击重试", 12f, Ui.TEXT_HINT, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(Ui.dp(a, 8), Ui.dp(a, 24), Ui.dp(a, 8), Ui.dp(a, 24));
        hint.setVisibility(View.GONE);
        box.addView(hint, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        loadInto(a, box, iv, hint, url, referer);
        return box;
    }

    private static void loadInto(final Activity a, final FrameLayout box,
                                 final android.widget.ImageView iv, final TextView hint,
                                 final String url, final String referer) {
        hint.setText("加载中…");
        hint.setVisibility(View.VISIBLE);
        box.setMinimumHeight(Ui.dp(a, 60));
        box.setOnClickListener(null);
        box.setClickable(false);
        Img.loadYkt(a, url, referer, new Img.BitmapCb() {
            @Override
            public void ok(Bitmap bm) {
                if (!box.isAttachedToWindow()) return;
                iv.setImageBitmap(bm);
                box.setMinimumHeight(0);
                box.setBackground(null);
                hint.setVisibility(View.GONE);
            }

            @Override
            public void fail(String msg) {
                if (!box.isAttachedToWindow()) return;
                box.setBackgroundColor(0xFFF2F3F5);
                box.setMinimumHeight(Ui.dp(a, 60));
                hint.setText("图片加载失败，点击重试");
                hint.setVisibility(View.VISIBLE);
                box.setClickable(true);
                box.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        Ui.toast(a, "正在重新加载图片…");
                        loadInto(a, box, iv, hint, url, referer);
                    }
                });
            }
        });
    }

    private static Html.ImageGetter getter(final Activity a, final TextView tv,
                                           final String imgReferer) {
        return new Html.ImageGetter() {
            @Override
            public Drawable getDrawable(String src) {
                final String url = fixUrl(src);
                final android.graphics.drawable.BitmapDrawable d =
                        new android.graphics.drawable.BitmapDrawable(a.getResources(),
                                android.graphics.Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888));
                d.setBounds(0, 0, 1, 1);
                if (url == null) return d;
                Img.loadYkt(a, url, imgReferer, new Img.BitmapCb() {
                    @Override
                    public void ok(Bitmap bm) {
                        d.setBitmap(bm);
                        // 缩到TextView宽以内，防止大图把排版撑爆
                        int max = Math.max(60, tv.getWidth() > 0 ? tv.getWidth() : 600);
                        int w = Math.min(bm.getWidth(), max);
                        int h = bm.getHeight() * w / Math.max(1, bm.getWidth());
                        d.setBounds(0, 0, w, h);
                        // 传个新副本强制重排（同一实例 setText 会被 TextView 短路跳过）
                        tv.setText(new android.text.SpannableString(tv.getText()));
                    }

                    @Override
                    public void fail(String msg) {
                    }
                });
                return d;
            }
        };
    }

    /** 极简 LinearLayout 别名，避免和 Ui 里的布局习惯打架。 */
    public static class LinearLayoutCompat extends android.widget.LinearLayout {
        public LinearLayoutCompat(Activity a) {
            super(a);
        }
    }
}
