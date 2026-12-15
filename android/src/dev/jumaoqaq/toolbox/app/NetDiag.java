package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * 网络自检：把 App 用到的几个地址逐个打一遍，哪一段不通一眼看出来。
 *
 * <p>加载不出图片时先跑这个，能区分「域名解析不了」「HTTPS 握手失败」
 * 「被 Cloudflare 挡了」「接口挂了」这几种情况。</p>
 */
public class NetDiag {

    static class Item {
        final String name;
        final String url;
        TextView status;

        Item(String name, String url) {
            this.name = name;
            this.url = url;
        }
    }

    public static View panel(final Activity a) {
        LinearLayout inner = Ui.column(a);

        TextView title = Ui.tv(a, "网络自检", 20, Ui.TEXT_MAIN, true);
        inner.addView(title);

        TextView sub = Ui.hint(a, "逐项测一遍 App 用到的地址。哪一项是红的，问题就在那一段。");
        sub.setLineSpacing(Ui.dp(a, 3), 1f);
        sub.setPadding(0, Ui.dp(a, 6), 0, 0);
        inner.addView(sub);

        final List<Item> items = new ArrayList<Item>();
        items.add(new Item("网页首页", Version.HOME));
        items.add(new Item("板书图片", Version.HOME + "images/ban1.jpg"));
        items.add(new Item("评价接口", Net.API + "/api/teachers?sort=avg"));

        final LinearLayout card = Ui.card(a);
        for (int i = 0; i < items.size(); i++) {
            final Item it = items.get(i);
            LinearLayout row = Ui.column(a);
            if (i > 0) row.setPadding(0, Ui.dp(a, 12), 0, 0);

            row.addView(Ui.tv(a, it.name, 13.5f, Ui.TEXT_MAIN, true));
            TextView u = Ui.tv(a, it.url, 10.5f, Ui.TEXT_HINT, false);
            u.setPadding(0, Ui.dp(a, 2), 0, 0);
            row.addView(u);

            it.status = Ui.tv(a, "等待", 12, Ui.TEXT_HINT, false);
            it.status.setPadding(0, Ui.dp(a, 5), 0, 0);
            row.addView(it.status);
            card.addView(row);
        }
        inner.addView(card);

        final TextView again = Ui.button(a, "重新测试", Ui.BRAND);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 12);
        again.setLayoutParams(blp);
        inner.addView(again);

        final TextView foot = Ui.hint(a, "");
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 16));
        inner.addView(foot);

        Runnable run = new Runnable() {
            @Override
            public void run() {
                for (Item it : items) {
                    it.status.setText("测试中…");
                    it.status.setTextColor(Ui.TEXT_HINT);
                }
                foot.setText("");
                start(a, items, foot);
            }
        };
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                run.run();
            }
        });

        inner.post(run);
        return Ui.scroll(a, inner);
    }

    /** 串行打，一个完了再下一个，结果一项项刷出来。 */
    static void start(final Activity a, final List<Item> items, final TextView foot) {
        final Handler h = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                int bad = 0;
                for (final Item it : items) {
                    long t0 = System.currentTimeMillis();
                    String msg;
                    boolean ok;
                    try {
                        int code = probe(it.url);
                        long ms = System.currentTimeMillis() - t0;
                        ok = code >= 200 && code < 400;
                        msg = (ok ? "通过 · HTTP " : "失败 · HTTP ") + code + " · " + ms + " ms";
                        if (!ok) bad++;
                    } catch (final Throwable e) {
                        ok = false;
                        bad++;
                        msg = "失败 · " + Img.describe(e);
                    }
                    final String fm = msg;
                    final boolean fok = ok;
                    h.post(new Runnable() {
                        @Override
                        public void run() {
                            it.status.setText(fm);
                            it.status.setTextColor(fok ? Ui.OK : 0xFFE53E3E);
                        }
                    });
                }
                final int fbad = bad;
                h.post(new Runnable() {
                    @Override
                    public void run() {
                        foot.setText(fbad == 0 ? "三项都通。图片要是还加载不出来，点图片上的「重试」再试一次。"
                                : "有 " + fbad + " 项不通。全红通常是网络/域名问题；"
                                + "只有图片红，多半是被 CDN 挡了 UA。");
                    }
                });
            }
        }).start();
    }

    /** 只读开头一点就断开，别为了自检把整张图下下来。 */
    static int probe(String url) throws Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", Img.UA);
            c.setRequestProperty("Accept", "*/*");
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in != null) {
                byte[] b = new byte[2048];
                in.read(b);
                in.close();
            }
            return code;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
