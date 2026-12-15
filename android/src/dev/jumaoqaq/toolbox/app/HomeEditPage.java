package dev.jumaoqaq.toolbox.app;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * 首页卡片编辑页：已添加 / 更多功能两段，双列预览。
 *
 * <p>大卡占 2 格、小卡占 1 格，和首页实际排版一致。已添加区域支持长按拖动排序；
 * 每改一次就落到 SharedPreferences，退回首页时由 MainActivity 重建首页。</p>
 */
public class HomeEditPage {

    public static View build(final Activity a, final MainActivity host) {
        HomeCards.ensureCatalog(a);
        final List<String> selected = HomeCards.load(a);
        final List<String> more = HomeCards.more(selected);

        LinearLayout body = Ui.column(a);

        // 说明卡：把规则一次讲清楚，编辑页本身不再堆按钮
        LinearLayout intro = Ui.column(a);
        intro.setBackground(Ui.stroke(Ui.CARD_BG, 18, Ui.BORDER, 1, a));
        intro.setPadding(Ui.dp(a, 16), Ui.dp(a, 15), Ui.dp(a, 16), Ui.dp(a, 15));
        TextView introTitle = Ui.tv(a, "按你的习惯排首页", 17.5f, Ui.TEXT_MAIN, true);
        intro.addView(introTitle);
        TextView introDesc = Ui.tv(a,
                "最多 10 格：大卡片占 2 格，小卡片占 1 格。"
                        + "长按已添加的卡片可以拖动排序。",
                12.5f, Ui.TEXT_SUB, false);
        introDesc.setLineSpacing(Ui.dp(a, 2), 1f);
        introDesc.setPadding(0, Ui.dp(a, 6), 0, 0);
        intro.addView(introDesc);
        LinearLayout.LayoutParams introLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        introLp.bottomMargin = Ui.dp(a, 16);
        body.addView(intro, introLp);

        final TextView used = Ui.tv(a, "", 13f, Ui.BRAND, true);
        body.addView(sectionHead(a, "已添加", used));

        final RecyclerView rvSelected = new RecyclerView(a);
        rvSelected.setLayoutManager(new GridLayoutManager(a, 2));
        rvSelected.setNestedScrollingEnabled(false);
        rvSelected.setClipToPadding(false);
        rvSelected.setOverScrollMode(View.OVER_SCROLL_NEVER);
        addGaps(a, rvSelected);
        final LinearLayout.LayoutParams rvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rvLp.bottomMargin = Ui.dp(a, 2);
        body.addView(rvSelected, rvLp);

        final TextView selectedEmpty = Ui.tv(a, "还没有卡片，点下面「更多功能」加一张。",
                13f, Ui.TEXT_HINT, false);
        selectedEmpty.setGravity(Gravity.CENTER);
        selectedEmpty.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 12));
        selectedEmpty.setVisibility(View.GONE);
        body.addView(selectedEmpty);

        final LinearLayout moreHead = sectionHead(a, "更多功能", null);
        LinearLayout.LayoutParams moreHeadLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        moreHeadLp.topMargin = Ui.dp(a, 10);
        body.addView(moreHead, moreHeadLp);

        final RecyclerView rvMore = new RecyclerView(a);
        rvMore.setLayoutManager(new GridLayoutManager(a, 2));
        rvMore.setNestedScrollingEnabled(false);
        rvMore.setClipToPadding(false);
        rvMore.setOverScrollMode(View.OVER_SCROLL_NEVER);
        addGaps(a, rvMore);
        body.addView(rvMore, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView moreEmpty = Ui.tv(a, "全部功能都已在首页。", 13f, Ui.TEXT_HINT, false);
        moreEmpty.setGravity(Gravity.CENTER);
        moreEmpty.setPadding(0, Ui.dp(a, 12), 0, Ui.dp(a, 12));
        moreEmpty.setVisibility(View.GONE);
        body.addView(moreEmpty);

        final List<String> fresh = HomeCards.newIds(a, selected);
        final Ctl ctl = new Ctl(a, host, selected, more, fresh, used);
        ctl.rvSelected = rvSelected;
        ctl.rvMore = rvMore;
        ctl.selectedEmpty = selectedEmpty;
        ctl.moreEmpty = moreEmpty;
        ctl.selAdapter = new SelectedAdapter(a, selected, ctl);
        ctl.moreAdapter = new MoreAdapter(a, more, ctl);
        rvSelected.setAdapter(ctl.selAdapter);
        rvMore.setAdapter(ctl.moreAdapter);
        ((GridLayoutManager) rvSelected.getLayoutManager())
                .setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
                    @Override
                    public int getSpanSize(int position) {
                        if (position < 0 || position >= selected.size()) return 1;
                        return HomeCards.weight(selected.get(position));
                    }
                });
        ((GridLayoutManager) rvMore.getLayoutManager())
                .setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
                    @Override
                    public int getSpanSize(int position) {
                        if (position < 0 || position >= more.size()) return 1;
                        return HomeCards.weight(more.get(position));
                    }
                });

        ItemTouchHelper helper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN
                | ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT, 0) {
            @Override
            public boolean onMove(RecyclerView rv, RecyclerView.ViewHolder vh,
                                  RecyclerView.ViewHolder target) {
                int from = vh.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from == RecyclerView.NO_POSITION || to == RecyclerView.NO_POSITION) return false;
                if (from < 0 || to < 0 || from >= selected.size() || to >= selected.size()) return false;
                String id = selected.remove(from);
                selected.add(to, id);
                ctl.selAdapter.notifyItemMoved(from, to);
                return true;
            }

            @Override
            public void clearView(RecyclerView rv, RecyclerView.ViewHolder vh) {
                super.clearView(rv, vh);
                ctl.persistOrder();
            }

            @Override
            public void onSwiped(RecyclerView.ViewHolder vh, int direction) {
            }
        });
        helper.attachToRecyclerView(rvSelected);

        TextView reset = Ui.buttonSoft(a, "恢复默认首页");
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        resetLp.topMargin = Ui.dp(a, 18);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Ui.confirm(a, "恢复默认首页",
                        "恢复为 3 张主卡 + 老师评价、许愿盒、哈小工、视频下载。",
                        "恢复", new Runnable() {
                            @Override
                            public void run() {
                                selected.clear();
                                selected.addAll(HomeCards.defaults());
                                ctl.changed();
                                Ui.toast(a, "已恢复默认");
                            }
                        });
            }
        });
        body.addView(reset, resetLp);

        TextView tip = Ui.tv(a,
                "拖动排序只改变顺序，不会改变卡片大小；改动会立即保存。",
                11.5f, Ui.TEXT_HINT, false);
        tip.setGravity(Gravity.CENTER);
        tip.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 6));
        body.addView(tip);

        ctl.sync();

        // 打开编辑页也算「看到了新卡」：把当前目录写成新基线，首页那条提示不再出现
        HomeCards.markCatalogSeen(a);

        ScrollView sv = Ui.scrollTight(a, body);
        sv.setClipToPadding(false);
        sv.setPadding(sv.getPaddingLeft(), sv.getPaddingTop(), sv.getPaddingRight(), 0);
        return sv;
    }

    private static LinearLayout sectionHead(Activity a, String title, TextView right) {
        LinearLayout row = Ui.row(a);
        TextView t = Ui.tv(a, title, 16.5f, Ui.TEXT_MAIN, true);
        row.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (right != null) row.addView(right);
        return row;
    }

    private static void addGaps(final Activity a, RecyclerView rv) {
        rv.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(Rect outRect, View view, RecyclerView parent,
                                       RecyclerView.State state) {
                outRect.left = Ui.dp(a, 3);
                outRect.right = Ui.dp(a, 3);
                outRect.bottom = Ui.dp(a, 9);
            }
        });
    }

    static final class Ctl {
        final Activity a;
        final MainActivity host;
        final List<String> selected;
        final List<String> more;
        /** 进入本页那一刻的新卡快照：页面末尾会把目录写成基线，靠 isNew 现查会查不到。 */
        final List<String> fresh;
        final TextView used;
        RecyclerView rvSelected;
        RecyclerView rvMore;
        TextView selectedEmpty;
        TextView moreEmpty;
        SelectedAdapter selAdapter;
        MoreAdapter moreAdapter;

        Ctl(Activity a, MainActivity host, List<String> selected, List<String> more,
            List<String> fresh, TextView used) {
            this.a = a;
            this.host = host;
            this.selected = selected;
            this.more = more;
            this.fresh = fresh;
            this.used = used;
        }

        int usedSlots() {
            return HomeCards.used(selected);
        }

        int remaining() {
            return Math.max(0, HomeCards.MAX_SLOTS - usedSlots());
        }

        boolean canFit(String id) {
            return HomeCards.weight(id) <= remaining();
        }

        /** 只刷新界面，不写盘；初始化时用。 */
        void sync() {
            used.setText("已用 " + usedSlots() + " / " + HomeCards.MAX_SLOTS + " 格");
            more.clear();
            more.addAll(HomeCards.more(selected));
            if (selAdapter != null) selAdapter.notifyDataSetChanged();
            if (moreAdapter != null) moreAdapter.notifyDataSetChanged();
            if (rvSelected != null) {
                rvSelected.setVisibility(selected.isEmpty() ? View.GONE : View.VISIBLE);
            }
            if (selectedEmpty != null) {
                selectedEmpty.setVisibility(selected.isEmpty() ? View.VISIBLE : View.GONE);
            }
            if (rvMore != null) {
                rvMore.setVisibility(more.isEmpty() ? View.GONE : View.VISIBLE);
            }
            if (moreEmpty != null) {
                moreEmpty.setVisibility(more.isEmpty() ? View.VISIBLE : View.GONE);
            }
        }

        /** 有增删/恢复默认：刷新并立即保存。 */
        void changed() {
            sync();
            HomeCards.save(a, selected);
            host.markHomeLayoutDirty();
        }

        void persistOrder() {
            HomeCards.save(a, selected);
            host.markHomeLayoutDirty();
            // 大卡/小卡跨度不同，拖动后整表重绑一次，避免 GridLayoutManager 沿用旧的 span。
            // 放到下一帧，避开 RecyclerView 正在收尾拖拽时的布局锁。
            if (selAdapter != null && rvSelected != null) {
                rvSelected.post(new Runnable() {
                    @Override
                    public void run() {
                        if (selAdapter != null) selAdapter.notifyDataSetChanged();
                    }
                });
            }
        }

        void add(String id) {
            if (!HomeCards.isKnown(id) || selected.contains(id)) return;
            int need = HomeCards.weight(id);
            int left = remaining();
            if (need > left) {
                Ui.toast(a, "这张卡要 " + need + " 格，现在只剩 " + left + " 格");
                return;
            }
            selected.add(id);
            changed();
        }

        void remove(String id) {
            if (selected.size() <= 1) {
                Ui.toast(a, "首页至少保留一张卡片");
                return;
            }
            if (!selected.remove(id)) return;
            changed();
        }
    }

    static final class SelectedAdapter extends RecyclerView.Adapter<SelectedAdapter.VH> {
        final Activity a;
        final List<String> ids;
        final Ctl ctl;

        SelectedAdapter(Activity a, List<String> ids, Ctl ctl) {
            this.a = a;
            this.ids = ids;
            this.ctl = ctl;
        }

        @Override
        public VH onCreateViewHolder(ViewGroup parent, int viewType) {
            return new VH(new Tile(a, true, ctl));
        }

        @Override
        public void onBindViewHolder(VH h, int position) {
            h.tile.bind(ids.get(position));
        }

        @Override
        public int getItemCount() {
            return ids.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final Tile tile;

            VH(Tile tile) {
                super(tile.root);
                this.tile = tile;
            }
        }
    }

    static final class MoreAdapter extends RecyclerView.Adapter<MoreAdapter.VH> {
        final Activity a;
        final List<String> ids;
        final Ctl ctl;

        MoreAdapter(Activity a, List<String> ids, Ctl ctl) {
            this.a = a;
            this.ids = ids;
            this.ctl = ctl;
        }

        @Override
        public VH onCreateViewHolder(ViewGroup parent, int viewType) {
            return new VH(new Tile(a, false, ctl));
        }

        @Override
        public void onBindViewHolder(VH h, int position) {
            h.tile.bind(ids.get(position));
        }

        @Override
        public int getItemCount() {
            return ids.size();
        }

        static final class VH extends RecyclerView.ViewHolder {
            final Tile tile;

            VH(Tile tile) {
                super(tile.root);
                this.tile = tile;
            }
        }
    }

    /** 编辑页里的小预览块；selected=true 显示红色减号，false 显示绿色加号。 */
    static final class Tile {
        final Activity a;
        final boolean selected;
        final Ctl ctl;
        final LinearLayout root;
        final LinearLayout chip;
        final TextView title;
        final TextView sub;
        final TextView action;

        Tile(Activity a, boolean selected, Ctl ctl) {
            this.a = a;
            this.selected = selected;
            this.ctl = ctl;

            root = Ui.column(a);
            root.setPadding(Ui.dp(a, 11), Ui.dp(a, 9), Ui.dp(a, 11), Ui.dp(a, 8));
            root.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 94)));
            root.setElevation(Ui.dp(a, 1));

            LinearLayout top = Ui.row(a);
            TextView drag = Ui.tv(a, selected ? "≡" : "", 17f, Ui.TEXT_HINT, true);
            drag.setGravity(Gravity.CENTER);
            top.addView(drag, new LinearLayout.LayoutParams(Ui.dp(a, 17), Ui.dp(a, 26)));

            chip = new LinearLayout(a);
            chip.setGravity(Gravity.CENTER);
            top.addView(chip, new LinearLayout.LayoutParams(Ui.dp(a, 27), Ui.dp(a, 27)));

            View spacer = new View(a);
            top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

            action = Ui.tv(a, selected ? "−" : "＋", 16f,
                    selected ? 0xFFC53030 : 0xFF2F855A, true);
            action.setGravity(Gravity.CENTER);
            action.setBackground(Ui.shape(selected ? 0xFFFFE8E8 : 0xFFE8F7EE, 12, a));
            top.addView(action, new LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)));
            root.addView(top);

            title = Ui.tv(a, "", 14f, Ui.TEXT_MAIN, true);
            title.setSingleLine(true);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            title.setPadding(0, Ui.dp(a, 5), 0, 0);
            root.addView(title);

            sub = Ui.tv(a, "", 11f, Ui.TEXT_HINT, false);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setPadding(0, Ui.dp(a, 2), 0, 0);
            root.addView(sub);
        }

        void bind(final String id) {
            int accent = HomeCards.accent(id);
            root.setBackground(Ui.stroke(0xFFFCFDFF, 14,
                    (accent & 0x00FFFFFF) | 0x33000000, 1, a));
            chip.removeAllViews();
            chip.setBackground(Ui.shape((accent & 0x00FFFFFF) | 0x1F000000, 9, a));
            chip.addView(Ui.icon(a, HomeCards.icon(id),
                    HomeCards.rawIcon(id) ? 21 : 17,
                    HomeCards.rawIcon(id) ? 0 : accent));
            boolean isNewCard = !selected && ctl.fresh.contains(id);
            title.setText(isNewCard ? "NEW  " + HomeCards.title(id) : HomeCards.title(id));
            sub.setText(isNewCard
                    ? "新上架 · " + HomeCards.weight(id) + " 格"
                    : HomeCards.weight(id) + " 格 · " + (HomeCards.isBig(id) ? "大卡" : "小卡"));
            sub.setTextColor(isNewCard ? 0xFFC05621 : Ui.TEXT_HINT);

            if (selected) {
                root.setClickable(false);
                root.setOnClickListener(null);
                action.setText("−");
                action.setTextColor(0xFFC53030);
                action.setBackground(Ui.shape(0xFFFFE8E8, 12, a));
                action.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ctl.remove(id);
                    }
                });
            } else {
                boolean fit = ctl.canFit(id);
                root.setAlpha(fit ? 1f : 0.55f);
                root.setClickable(true);
                root.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ctl.add(id);
                    }
                });
                Tokens.ripple(root);
                action.setText("＋");
                action.setTextColor(0xFF2F855A);
                action.setBackground(Ui.shape(0xFFE8F7EE, 12, a));
                action.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ctl.add(id);
                    }
                });
            }
        }
    }
}
