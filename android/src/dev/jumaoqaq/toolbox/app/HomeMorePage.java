package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/**
 * 「全部功能」：首页没放下的功能也能从这里直接打开，不用先改首页。
 */
public class HomeMorePage {

    public static View build(final Activity a, final MainActivity host) {
        HomeCards.ensureCatalog(a);
        List<String> selected = HomeCards.load(a);
        LinearLayout inner = Ui.column(a);

        LinearLayout intro = Ui.column(a);
        intro.setBackground(Ui.stroke(Ui.CARD_BG, 18, Ui.BORDER, 1, a));
        intro.setPadding(Ui.dp(a, 16), Ui.dp(a, 15), Ui.dp(a, 16), Ui.dp(a, 15));
        intro.addView(Ui.tv(a, HomeCards.ALL.length + " 个功能都能用", 17.5f, Ui.TEXT_MAIN, true));
        TextView desc = Ui.tv(a,
                "点一行直接打开；没放上首页也不影响使用。想调整卡片顺序，去最下面的「管理首页卡片」。",
                12.5f, Ui.TEXT_SUB, false);
        desc.setLineSpacing(Ui.dp(a, 2), 1f);
        desc.setPadding(0, Ui.dp(a, 6), 0, 0);
        intro.addView(desc);
        LinearLayout.LayoutParams introLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        introLp.bottomMargin = Ui.dp(a, 14);
        inner.addView(intro, introLp);

        for (final String id : HomeCards.ALL) {
            View right = null;
            if (selected.contains(id)) {
                TextView badge = Ui.tv(a, "已在首页", 11f, Ui.BRAND, true);
                badge.setGravity(Gravity.CENTER);
                badge.setPadding(Ui.dp(a, 9), Ui.dp(a, 5),
                        Ui.dp(a, 9), Ui.dp(a, 5));
                badge.setBackground(Ui.shape(0xFFEAF2FB, 10, a));
                right = badge;
            } else if (HomeCards.isNew(a, id)) {
                // 目录基线之后才加进来的卡片：第一次进这里给个 NEW 标，出去就算看过
                TextView tag = Ui.tv(a, "NEW", 10.5f, 0xFFC05621, true);
                tag.setGravity(Gravity.CENTER);
                tag.setPadding(Ui.dp(a, 8), Ui.dp(a, 4), Ui.dp(a, 8), Ui.dp(a, 4));
                tag.setBackground(Ui.shape(0xFFFFEFD5, 9, a));
                right = tag;
            }
            LinearLayout row = Ui.rowItemCustomIcon(a, iconTile(a, id),
                    HomeCards.title(id),
                    HomeCards.weight(id) + " 格 · " + HomeCards.subtitle(id),
                    right, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            host.openHomeCard(id);
                        }
                    });
            inner.addView(row);
        }

        android.widget.TextView manage = Ui.buttonSoft(a, "管理首页卡片");
        manage.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.openHomeEditor();
            }
        });
        LinearLayout.LayoutParams manageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        manageLp.topMargin = Ui.dp(a, 8);
        inner.addView(manage, manageLp);

        // 打开过全部功能就等于「知道了」：把当前目录写成新基线，首页提示和 NEW 标不再出现
        HomeCards.markCatalogSeen(a);
        return Ui.scrollTight(a, inner);
    }

    private static View iconTile(Activity a, String id) {
        int accent = HomeCards.accent(id);
        if (HomeCards.rawIcon(id)) {
            LinearLayout box = Ui.row(a);
            box.setGravity(Gravity.CENTER);
            box.setBackground(Ui.shape(Ui.soft(accent), 12, a));
            box.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 40)));
            box.addView(Ui.icon(a, HomeCards.icon(id), 26, 0));
            return box;
        }
        View box = Ui.iconBox(a, HomeCards.icon(id), 40, Ui.soft(accent), 12);
        Ui.tintIcon(box, accent);
        return box;
    }
}
