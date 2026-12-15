package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 折叠面板，对应网页版的 {@code <details><summary>}。
 *
 * <pre>
 * <details class="result-details"><summary>展开查看过程</summary>...</details>
 * </pre>
 *
 * <p>收起时只露一行「▸ 展开查看过程」，点一下就地展开，再点收起。</p>
 */
public class Collapse extends LinearLayout {

    private final TextView head;
    private final LinearLayout body;
    private boolean open;

    public Collapse(Activity a, String title, boolean open) {
        this(a, title, open, 0xFFEAF2FB, Ui.BRAND);
    }

    /** 可指定配色的折叠条（网页版：过程=淡蓝，板书=暖橙）。 */
    public Collapse(Activity a, String title, boolean open, final int bgColor, final int fgColor) {
        super(a);
        setOrientation(VERTICAL);

        head = new TextView(a);
        head.setText((open ? "▾  " : "▸  ") + title);
        head.setTextSize(12.5f);
        head.setTextColor(fgColor);
        head.setPadding(Ui.dp(a, 10), Ui.dp(a, 8), Ui.dp(a, 10), Ui.dp(a, 8));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(bgColor);
        g.setCornerRadius(Ui.dp(a, 8));
        head.setBackground(g);
        head.setClickable(true);
        head.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                setOpen(!Collapse.this.open);
            }
        });
        addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        body = new LinearLayout(a);
        body.setOrientation(VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(a, 8);
        body.setLayoutParams(blp);
        body.setVisibility(open ? VISIBLE : GONE);
        addView(body);

        this.open = open;
        this.title = title;
    }

    private final String title;

    /** 往内容区追加一个 view（撑满宽度，公式才能正确折行）。 */
    public Collapse add(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        body.addView(v, lp);
        return this;
    }

    /** 往内容区追加一个 view，带下间距。 */
    public Collapse add(View v, int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(getContext(), topMarginDp);
        body.addView(v, lp);
        return this;
    }

    /** 清空内容区。 */
    public void clear() {
        body.removeAllViews();
    }

    /** 内容区是空的就不显示这个面板。 */
    public void autoHide() {
        setVisibility(body.getChildCount() == 0 ? GONE : VISIBLE);
    }

    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean o) {
        open = o;
        body.setVisibility(o ? VISIBLE : GONE);
        head.setText((o ? "▾  " : "▸  ") + title);
        if (o) onFirstOpen();
    }

    /** 首次展开的回调，图片懒加载用。 */
    public void onOpen(Runnable r) {
        this.firstOpen = r;
    }

    private Runnable firstOpen;
    private boolean opened;

    private void onFirstOpen() {
        if (opened) return;
        opened = true;
        if (firstOpen != null) firstOpen.run();
    }

    /** 便捷：一行灰底标题 + 一段内容。 */
    public static Collapse of(Activity a, String title, View content, boolean open) {
        Collapse c = new Collapse(a, title, open);
        if (content != null) {
            if (content.getParent() instanceof ViewGroup) {
                ((ViewGroup) content.getParent()).removeView(content);
            }
            c.add(content);
        }
        return c;
    }

    /** 头部改成居左带箭头的紧凑条，用于结果项下面。 */
    public Collapse compact() {
        head.setPadding(Ui.dp(getContext(), 9), Ui.dp(getContext(), 6),
                Ui.dp(getContext(), 9), Ui.dp(getContext(), 6));
        head.setGravity(Gravity.CENTER_VERTICAL);
        return this;
    }
}
