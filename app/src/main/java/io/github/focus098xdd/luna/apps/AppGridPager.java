package io.github.focus098xdd.luna.apps;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.TranslateAnimation;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ViewFlipper;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.widgets.WidgetPlacement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Fills a {@link ViewFlipper} with 6 x 4 pages of app icons and keeps its page dots in sync.
 * Used by both the home screen and the launchpad; their XML positions the grid via padding.
 * A page can also carry views that span several cells ({@link #addSpanView}, the home
 * screen's widgets), laid over the grid centred across the columns they cover.
 */
public final class AppGridPager {
    public interface IconCreator {
        View create(LauncherApp app);
    }

    /** Slots on one page: 24 on a phone (4 x 6) and on a tablet (6 x 4). */
    public static final int PAGE_SIZE = 24;
    private static final int DOT_INACTIVE = 0x66FFFFFF;

    private final Context context;
    private final ViewFlipper pages;
    private final LinearLayout pageDots;
    private final DesignScale scale;
    private final AppIconFactory icons;
    private final IconCreator iconCreator;
    /** Every grid cell in slot order (slot = page * 24 + row * 6 + column), placeholders included. */
    private final List<View> cells = new ArrayList<>();
    /** Cells across and down, from the design canvas (4 x 6 on a phone, 6 x 4 on a tablet). */
    private final int columns;
    private final int rows;
    /** Icon cell height in px; 0 = the icon size (no labels). */
    private int cellHeight;
    /** Optional row height in px; 0 selects the default for the current screen. */
    private int rowHeightPx;
    private final int[] location = new int[2];

    /** Pages are built into pages, with dots in pageDots; iconCreator makes the cell views. */
    public AppGridPager(Context context, ViewFlipper pages, LinearLayout pageDots, DesignScale scale,
                 AppIconFactory icons, IconCreator iconCreator) {
        this.context = context;
        this.pages = pages;
        this.pageDots = pageDots;
        this.scale = scale;
        this.icons = icons;
        this.iconCreator = iconCreator;
        columns = scale.gridColumns();
        rows = scale.gridRows();
        WidgetPlacement.setGrid(columns, rows); // widget slot maths follows the same grid
    }

    /** Cells across. */
    public int columns() {
        return columns;
    }

    /** Cells down. */
    public int rows() {
        return rows;
    }

    /** Width of one cell in pixels (from the pages view, or the screen before it is laid out). */
    public int columnWidthPx() {
        int width = pages.getWidth();
        if (width <= 0) width = context.getResources().getDisplayMetrics().widthPixels;
        return Math.max(0, width - pages.getPaddingLeft() - pages.getPaddingRight()) / columns;
    }

    /** Taller cells, for icons with their name underneath (home grid). Call before setApps. */
    public void setCellHeight(int px) {
        cellHeight = px;
    }

    /** Uses a custom row height, for a grid that fills a different vertical canvas area. */
    public void setRowHeightPx(int px) {
        rowHeightPx = Math.max(0, px);
    }

    /**
     * Rebuilds every page for {@code apps} and shows the first page. A {@code null} entry is
     * an empty slot (the home grid allows gaps); every page gets all 4 rows of cells.
     */
    public void setApps(List<LauncherApp> apps) {
        pages.removeAllViews();
        cells.clear();
        int pageCount = Math.max(1, (apps.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
            addPage(apps, pageIndex * PAGE_SIZE);
        }
        createPageDots(pageCount);
    }

    /** Adds an empty page at the end (somewhere to drop an icon while dragging). */
    public void addEmptyPage() {
        int page = pages.getDisplayedChild();
        addPage(null, cells.size());
        createPageDots(pages.getChildCount());
        updatePageDots(page);
    }

    /** Builds one 6 x 4 page from apps starting at firstSlot (blank cells where there is no app). */
    private void addPage(List<LauncherApp> apps, int firstSlot) {
        int iconSize = icons.iconSizePx();
        int rowHeight = rowHeightPx > 0 ? rowHeightPx : scale.dimen(scale.isPhone()
                ? R.dimen.home_grid_row_height_phone : R.dimen.home_grid_row_height);
        Page page = new Page(context);
        LinearLayout grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int rowIndex = 0; rowIndex < rows; rowIndex++) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.TOP);
            for (int column = 0; column < columns; column++) {
                int slot = firstSlot + rowIndex * columns + column;
                LauncherApp app = apps != null && slot < apps.size() ? apps.get(slot) : null;
                View cell = app != null ? iconCreator.create(app) : new View(context);
                row.addView(cell, new LinearLayout.LayoutParams(0, cellHeight > 0 ? cellHeight : iconSize, 1));
                cells.add(cell);
            }
            grid.addView(row, new LinearLayout.LayoutParams(-1, rowHeight));
        }
        page.addView(grid, new FrameLayout.LayoutParams(-1, -1));
        pages.addView(page, new ViewFlipper.LayoutParams(-1, -1));
    }

    /**
     * Lays {@code view} over the grid at width x height px, covering columns x rows cells from
     * {@code slot} (its top-left cell): centred across those columns, its top at the first
     * row's icon top. The cells underneath should be blank.
     */
    public void addSpanView(View view, int slot, int columns, int rows, int width, int height) {
        int last = slot + (rows - 1) * this.columns + columns - 1;
        if (slot < 0 || last >= cells.size()) return;
        Page page = (Page) pages.getChildAt(slot / PAGE_SIZE);
        page.spans.put(view, new View[] { cells.get(slot), cells.get(slot + columns - 1) });
        page.addView(view, new FrameLayout.LayoutParams(width, height));
    }

    /**
     * The slot on the shown page whose cell's top-left corner is nearest to a screen point
     * (where a dragged widget's span would snap to), or -1 before the pages exist.
     */
    public int slotNearest(float rawLeft, float rawTop) {
        int first = currentPage() * PAGE_SIZE;
        int end = Math.min(first + PAGE_SIZE, cells.size());
        int nearest = -1;
        double best = Double.MAX_VALUE;
        for (int slot = first; slot < end; slot++) {
            cells.get(slot).getLocationOnScreen(location);
            double distance = Math.hypot(location[0] - rawLeft, location[1] - rawTop);
            if (distance < best) {
                best = distance;
                nearest = slot;
            }
        }
        return nearest;
    }

    /** One page: the icon grid, plus the views that span several of its cells on top. */
    private static final class Page extends FrameLayout {
        /** Spanning view -> the {first, last} cell of its top row. */
        final Map<View, View[]> spans = new HashMap<>();

        /** An empty page. */
        Page(Context context) {
            super(context);
        }

        /** Centres the spanning views across their columns, top-aligned with their first row. */
        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            for (Map.Entry<View, View[]> span : spans.entrySet()) {
                View first = span.getValue()[0];
                View last = span.getValue()[1];
                View row = (View) first.getParent();
                View grid = (View) row.getParent();
                View view = span.getKey();
                int spanLeft = grid.getLeft() + row.getLeft() + first.getLeft();
                int spanWidth = last.getRight() - first.getLeft();
                int x = spanLeft + (spanWidth - view.getMeasuredWidth()) / 2;
                int y = grid.getTop() + row.getTop() + first.getTop();
                view.layout(x, y, x + view.getMeasuredWidth(), y + view.getMeasuredHeight());
            }
        }
    }

    // ---- Interactive paging (follows the finger, like iPadOS) ----

    /** Past this share of the width a released drag turns the page. */
    private static final float TURN_FRACTION = 0.25f;
    /** A flick at least this fast (dp per second) turns the page however short it was. */
    private static final float FLING_DP_PER_S = 500f;
    private static final float RUBBER_BAND = 0.55f;
    private ValueAnimator settle;
    /** The page sliding in beside the current one during a drag, or -1. */
    private int neighbor = -1;

    /**
     * Moves the current page {@code dx} px with the finger, with the next / previous page
     * sliding in beside it; past the first or last page it stretches like a rubber band.
     */
    public void dragPage(float dx) {
        if (pages.getChildCount() == 0) return;
        if (settle != null && settle.isRunning()) settle.end(); // a new drag catches a settling page
        pages.setClipToPadding(false); // pages slide across the whole overlay, not just the grid
        float width = pages.getWidth();
        int current = pages.getDisplayedChild();
        int next = dx < 0 ? current + 1 : current - 1;
        boolean edge = next < 0 || next >= pages.getChildCount();
        float offset = edge ? rubberBand(dx, width) : dx;
        if (neighbor >= 0 && neighbor != next) hideNeighbor();
        pages.getChildAt(current).setTranslationX(offset);
        if (!edge) {
            neighbor = next;
            View page = pages.getChildAt(next);
            page.setVisibility(View.VISIBLE);
            page.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            page.setTranslationX(offset + (dx < 0 ? width : -width));
        }
        pages.getChildAt(current).setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    /**
     * Ends a drag: turns the page if it went past a quarter of the width or was flicked that
     * way ({@code velocityX} in px/s), otherwise springs back.
     */
    public void releasePage(float dx, float velocityX) {
        if (pages.getChildCount() == 0) return;
        float width = pages.getWidth();
        if (width <= 0f) {
            showPage(pages.getDisplayedChild());
            neighbor = -1;
            return;
        }
        int current = pages.getDisplayedChild();
        View currentPage = pages.getChildAt(current);
        float fling = FLING_DP_PER_S * context.getResources().getDisplayMetrics().density;
        boolean turn = neighbor >= 0 && (Math.abs(dx) > width * TURN_FRACTION
                || (Math.abs(velocityX) > fling && Math.signum(velocityX) == Math.signum(dx)));
        int target = turn ? neighbor : current;
        View sliding = neighbor >= 0 ? pages.getChildAt(neighbor) : null;
        float side = dx < 0 ? -width : width;
        float from = currentPage.getTranslationX();
        float to = turn ? side : 0f;
        float distance = Math.abs(to - from);
        settle = ValueAnimator.ofFloat(from, to);
        settle.setDuration(Math.max(140, Math.min(320, (long) (distance / width * 420))));
        settle.setInterpolator(new DecelerateInterpolator(1.6f));
        settle.addUpdateListener(animation -> {
            float value = (float) animation.getAnimatedValue();
            currentPage.setTranslationX(value);
            if (sliding != null) sliding.setTranslationX(value - side);
        });
        settle.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                currentPage.setTranslationX(0f);
                if (sliding != null) sliding.setTranslationX(0f);
                currentPage.setLayerType(View.LAYER_TYPE_NONE, null);
                if (sliding != null) sliding.setLayerType(View.LAYER_TYPE_NONE, null);
                neighbor = -1;
                pages.setInAnimation(null);
                pages.setOutAnimation(null);
                pages.setDisplayedChild(target); // hides every other page
                updatePageDots(target);
            }
        });
        settle.start();
    }

    /** Hides the page that slid in during a drag and resets its offset. */
    private void hideNeighbor() {
        View page = pages.getChildAt(neighbor);
        page.setTranslationX(0f);
        page.setLayerType(View.LAYER_TYPE_NONE, null);
        page.setVisibility(View.GONE);
        neighbor = -1;
    }

    /** iOS-style resistance past the first / last page. */
    static float rubberBand(float dx, float width) {
        float stretched = (1f - 1f / (Math.abs(dx) * RUBBER_BAND / width + 1f)) * width;
        return Math.signum(dx) * stretched;
    }

    /** Animates to the next/previous page; returns false at either end. */
    public boolean changePage(boolean forward) {
        int nextPage = pages.getDisplayedChild() + (forward ? 1 : -1);
        if (nextPage < 0 || nextPage >= pages.getChildCount()) return false;

        pages.setInAnimation(createPageAnimation(forward ? 1f : -1f, 0f, true));
        pages.setOutAnimation(createPageAnimation(0f, forward ? -1f : 1f, false));
        pages.setDisplayedChild(nextPage);
        updatePageDots(nextPage);
        return true;
    }

    /** Index of the page shown now. */
    public int currentPage() {
        return pages.getDisplayedChild();
    }

    /** Number of pages. */
    public int pageCount() {
        return pages.getChildCount();
    }

    /** Jumps to a page without animation (clamped to the pages that exist). */
    public void showPage(int page) {
        if (pages.getChildCount() == 0) return;
        int target = Math.max(0, Math.min(page, pages.getChildCount() - 1));
        pages.setInAnimation(null);
        pages.setOutAnimation(null);
        pages.setDisplayedChild(target);
        updatePageDots(target);
    }

    /** The slot on the shown page under a screen point (empty or not), or -1. */
    public int slotAt(float rawX, float rawY) {
        int first = currentPage() * PAGE_SIZE;
        int end = Math.min(first + PAGE_SIZE, cells.size());
        for (int slot = first; slot < end; slot++) {
            View cell = cells.get(slot);
            cell.getLocationOnScreen(location);
            if (rawX >= location[0] && rawX < location[0] + cell.getWidth()
                    && rawY >= location[1] && rawY < location[1] + cell.getHeight()) {
                return slot;
            }
        }
        return -1;
    }

    /** The view in a slot (an app icon, or a blank placeholder), or null. */
    public View cellAt(int slot) {
        return slot >= 0 && slot < cells.size() ? cells.get(slot) : null;
    }

    /** Number of grid slots on all pages, blank ones included. */
    public int slotCount() {
        return cells.size();
    }

    /** True before any page has been built. */
    public boolean isEmpty() {
        return pages.getChildCount() == 0;
    }

    /** Jumps to the first page without animation. */
    public void showFirstPage() {
        if (pages.getChildCount() == 0 || pages.getDisplayedChild() == 0) return;
        pages.setInAnimation(null);
        pages.setOutAnimation(null);
        pages.setDisplayedChild(0);
        updatePageDots(0);
    }

    /** Rebuilds the page dots for count pages (hidden when there is only one). */
    private void createPageDots(int count) {
        pageDots.removeAllViews();
        pageDots.setVisibility(count > 1 ? View.VISIBLE : View.GONE);
        for (int index = 0; index < count; index++) {
            View dot = new View(context);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(scale.dp(5), scale.dp(5));
            params.leftMargin = scale.dp(3);
            params.rightMargin = scale.dp(3);
            pageDots.addView(dot, params);
        }
        updatePageDots(0);
    }

    /** Highlights the dot of the shown page (a wider white pill). */
    private void updatePageDots(int selectedPage) {
        for (int index = 0; index < pageDots.getChildCount(); index++) {
            View dot = pageDots.getChildAt(index);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) dot.getLayoutParams();
            params.width = scale.dp(index == selectedPage ? 13 : 5);
            dot.setLayoutParams(params);
            dot.setBackgroundColor(index == selectedPage ? Color.WHITE : DOT_INACTIVE);
        }
    }

    /** Slide-and-fade animation for changePage (in or out). */
    private static Animation createPageAnimation(float fromX, float toX, boolean entering) {
        AnimationSet animation = new AnimationSet(true);
        animation.setDuration(240);
        animation.setFillAfter(false);
        animation.setInterpolator(entering ? new DecelerateInterpolator() : new AccelerateInterpolator());
        animation.addAnimation(new TranslateAnimation(Animation.RELATIVE_TO_PARENT, fromX,
                Animation.RELATIVE_TO_PARENT, toX, Animation.RELATIVE_TO_PARENT, 0f,
                Animation.RELATIVE_TO_PARENT, 0f));
        animation.addAnimation(entering ? new AlphaAnimation(0f, 1f) : new AlphaAnimation(1f, 0f));
        return animation;
    }
}
