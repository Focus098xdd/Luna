package io.github.focus098xdd.luna;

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
import android.widget.LinearLayout;
import android.widget.ViewFlipper;

import java.util.ArrayList;
import java.util.List;

/**
 * Fills a {@link ViewFlipper} with 6 x 4 pages of app icons and keeps its page dots in sync.
 * Used by both the home screen and the launchpad; their XML positions the grid via padding.
 */
final class AppGridPager {
    interface IconCreator {
        View create(LauncherApp app);
    }

    static final int COLUMN_COUNT = 6;
    private static final int ROW_COUNT = 4;
    static final int PAGE_SIZE = COLUMN_COUNT * ROW_COUNT;
    private static final int DOT_INACTIVE = 0x66FFFFFF;

    private final Context context;
    private final ViewFlipper pages;
    private final LinearLayout pageDots;
    private final DesignScale scale;
    private final AppIconFactory icons;
    private final IconCreator iconCreator;
    /** Every grid cell in slot order (slot = page * 24 + row * 6 + column), placeholders included. */
    private final List<View> cells = new ArrayList<>();
    /** Cell height in px; 0 = the icon size (no labels). */
    private int cellHeight;
    private final int[] location = new int[2];

    AppGridPager(Context context, ViewFlipper pages, LinearLayout pageDots, DesignScale scale,
                 AppIconFactory icons, IconCreator iconCreator) {
        this.context = context;
        this.pages = pages;
        this.pageDots = pageDots;
        this.scale = scale;
        this.icons = icons;
        this.iconCreator = iconCreator;
    }

    /** Taller cells, for icons with their name underneath (home grid). Call before setApps. */
    void setCellHeight(int px) {
        cellHeight = px;
    }

    /**
     * Rebuilds every page for {@code apps} and shows the first page. A {@code null} entry is
     * an empty slot (the home grid allows gaps); every page gets all 4 rows of cells.
     */
    void setApps(List<LauncherApp> apps) {
        pages.removeAllViews();
        cells.clear();
        int pageCount = Math.max(1, (apps.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        for (int pageIndex = 0; pageIndex < pageCount; pageIndex++) {
            addPage(apps, pageIndex * PAGE_SIZE);
        }
        createPageDots(pageCount);
    }

    /** Adds an empty page at the end (somewhere to drop an icon while dragging). */
    void addEmptyPage() {
        int page = pages.getDisplayedChild();
        addPage(null, cells.size());
        createPageDots(pages.getChildCount());
        updatePageDots(page);
    }

    private void addPage(List<LauncherApp> apps, int firstSlot) {
        int iconSize = icons.iconSizePx();
        int rowHeight = scale.dimen(R.dimen.home_grid_row_height);
        LinearLayout page = new LinearLayout(context);
        page.setOrientation(LinearLayout.VERTICAL);
        for (int rowIndex = 0; rowIndex < ROW_COUNT; rowIndex++) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.TOP);
            for (int column = 0; column < COLUMN_COUNT; column++) {
                int slot = firstSlot + rowIndex * COLUMN_COUNT + column;
                LauncherApp app = apps != null && slot < apps.size() ? apps.get(slot) : null;
                View cell = app != null ? iconCreator.create(app) : new View(context);
                row.addView(cell, new LinearLayout.LayoutParams(0, cellHeight > 0 ? cellHeight : iconSize, 1));
                cells.add(cell);
            }
            page.addView(row, new LinearLayout.LayoutParams(-1, rowHeight));
        }
        pages.addView(page, new ViewFlipper.LayoutParams(-1, -1));
    }

    /** Animates to the next/previous page; returns false at either end. */
    boolean changePage(boolean forward) {
        int nextPage = pages.getDisplayedChild() + (forward ? 1 : -1);
        if (nextPage < 0 || nextPage >= pages.getChildCount()) return false;

        pages.setInAnimation(createPageAnimation(forward ? 1f : -1f, 0f, true));
        pages.setOutAnimation(createPageAnimation(0f, forward ? -1f : 1f, false));
        pages.setDisplayedChild(nextPage);
        updatePageDots(nextPage);
        return true;
    }

    int currentPage() {
        return pages.getDisplayedChild();
    }

    int pageCount() {
        return pages.getChildCount();
    }

    /** Jumps to a page without animation (clamped to the pages that exist). */
    void showPage(int page) {
        if (pages.getChildCount() == 0) return;
        int target = Math.max(0, Math.min(page, pages.getChildCount() - 1));
        pages.setInAnimation(null);
        pages.setOutAnimation(null);
        pages.setDisplayedChild(target);
        updatePageDots(target);
    }

    /** The slot on the shown page under a screen point (empty or not), or -1. */
    int slotAt(float rawX, float rawY) {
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
    View cellAt(int slot) {
        return slot >= 0 && slot < cells.size() ? cells.get(slot) : null;
    }

    int slotCount() {
        return cells.size();
    }

    boolean isEmpty() {
        return pages.getChildCount() == 0;
    }

    void showFirstPage() {
        if (pages.getChildCount() == 0 || pages.getDisplayedChild() == 0) return;
        pages.setInAnimation(null);
        pages.setOutAnimation(null);
        pages.setDisplayedChild(0);
        updatePageDots(0);
    }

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

    private void updatePageDots(int selectedPage) {
        for (int index = 0; index < pageDots.getChildCount(); index++) {
            View dot = pageDots.getChildAt(index);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) dot.getLayoutParams();
            params.width = scale.dp(index == selectedPage ? 13 : 5);
            dot.setLayoutParams(params);
            dot.setBackgroundColor(index == selectedPage ? Color.WHITE : DOT_INACTIVE);
        }
    }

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
