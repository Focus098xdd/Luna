package io.github.focus098xdd.luna.home;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.apps.AppGridPager;
import io.github.focus098xdd.luna.apps.AppIconView;
import io.github.focus098xdd.luna.apps.LauncherApp;
import io.github.focus098xdd.luna.ui.IosContextMenu;
import io.github.focus098xdd.luna.ui.IosDialog;
import io.github.focus098xdd.luna.widgets.PlacedWidget;
import io.github.focus098xdd.luna.widgets.WidgetView;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Long-press actions on app icons, and iOS-style editing of the home grid.
 *
 * <ul>
 *   <li>Home icon: hold it and drag to move it (this also starts edit mode). Holding it
 *       still opens an {@link IosContextMenu}: Remove from Home Screen (its slot stays empty;
 *       the app stays in the launchpad) and Uninstall.</li>
 *   <li>Dock icon: drag it along the dock or out onto the grid; holding still offers
 *       Uninstall.</li>
 *   <li>Launchpad icon: Add to Home Screen (first empty slot) if it isn't on the home screen
 *       or dock, and Uninstall; or hold and drag it out: the launchpad closes and the icon is
 *       dropped on the home grid or dock like any other.</li>
 *   <li>Edit mode: grid and dock icons jiggle. Drop an icon on an empty slot to put it
 *       exactly there (gaps are allowed), on the middle of another icon to put both in a
 *       folder ({@link HomeFolder}), or on its edge to push that one and its neighbours forward
 *       into the next gap. Hold it at the left / right edge to flip pages;
 *       past the last page a new empty page appears (empty pages vanish afterwards). The dock
 *       takes up to {@link HomeScreenController#maxDockApps()} apps; the launchpad button
 *       stays put. Tap empty space, Back or Home to finish.</li>
 *   <li>Widget: holding it still opens its menu (its own rows, then Remove Widget); hold and
 *       drag to move it. It snaps to the nearest cell and only lands where every cell it
 *       covers is free; icons never go under a widget.</li>
 * </ul>
 * Uninstall opens the system confirmation and is offered only for apps Android lets the user
 * remove (not built-in system apps). {@link MainActivity} feeds every touch through
 * {@link #dispatchTouch} first, so a drag can take over the gesture from the icon.
 */
public final class HomeEditController {
    private static final float JIGGLE_DEGREES = 1.6f;
    private static final float LIFT_SCALE = 1.15f;
    private static final float WIDGET_JIGGLE_DEGREES = 0.5f;
    private static final float WIDGET_LIFT_SCALE = 1.04f;
    private static final float HOVER_SCALE = 0.85f;
    private static final float FOLDER_SCALE = 1.12f;
    /** Holding a dragged icon this close to a side edge (fraction of width) flips the page. */
    private static final float EDGE_FRACTION = 0.06f;
    private static final long EDGE_FLIP_DELAY_MS = 550;

    private final Activity activity;
    private final HomeScreenController home;
    private final HomeLayoutStore store;
    private final int touchSlop;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final List<ObjectAnimator> jiggles = new ArrayList<>();
    private final int[] location = new int[2];
    private final Rect tile = new Rect();

    private boolean editing;
    private Object backCallback;
    private float downX;
    private float downY;
    /** The current gesture started on an icon in edit mode, so it belongs to us. */
    private boolean ownsGesture;
    private boolean downOnBlank;

    // An icon that will start dragging if the finger moves (after a long-press, or in edit mode).
    private View armedIcon;
    private LauncherApp armedApp;
    private PlacedWidget armedWidget;
    private IosContextMenu armedMenu;
    /** Runs when the armed icon starts dragging (closes the launchpad for its icons). */
    private Runnable armedOnDragStart;
    private Runnable closeLaunchpad;

    // The drag in progress.
    private ImageView floating;
    private View dragSource;
    private LauncherApp dragApp;
    private PlacedWidget dragWidget;
    private float grabX;
    private float grabY;
    private View hoverCell;
    /** The hovered icon's own picture while it shows the folder that dropping here would make, or null. */
    private Drawable hoverPicture;
    private int edgeDirection;
    private final Runnable edgeFlip = new Runnable() {
        @Override public void run() {
            if (floating == null || edgeDirection == 0) return;
            clearHover();
            AppGridPager pager = home.pager();
            boolean onLastPage = pager.currentPage() == pager.pageCount() - 1;
            if (edgeDirection > 0 && onLastPage && !home.isPageEmpty(pager.currentPage())) {
                home.addEmptyPage(); // somewhere new to drop the icon
            }
            if (pager.changePage(edgeDirection > 0)) {
                handler.postDelayed(this, EDGE_FLIP_DELAY_MS * 2); // keep flipping while held
            }
        }
    };

    /** Edits the home screen and dock of home inside activity. */
    public HomeEditController(Activity activity, HomeScreenController home) {
        this.activity = activity;
        this.home = home;
        this.store = home.layoutStore();
        touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
    }

    /** True while the icons jiggle (edit mode). */
    public boolean isEditing() {
        return editing;
    }

    // ---- Icons ----

    /** Gives a home grid icon its context menu and hold-to-drag behaviour. */
    void attachHomeIcon(View icon, LauncherApp app) {
        icon.setOnLongClickListener(view -> {
            if (editing) return true;
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            IosContextMenu menu = new IosContextMenu(activity, view);
            if (app instanceof HomeFolder) {
                menu.addItem(R.drawable.ic_menu_rename, R.string.folder_rename, false, () -> renameFolder((HomeFolder) app));
            }
            menu.addItem(R.drawable.ic_menu_remove, app instanceof HomeFolder ? R.string.folder_remove
                    : R.string.app_remove_from_home, app instanceof HomeFolder, () -> removeFromHome(app));
            if (isRemovable(app)) {
                menu.addItem(R.drawable.ic_menu_uninstall, R.string.app_uninstall, true, () -> uninstall(app));
            }
            menu.show();
            arm(view, app, menu, null); // keep holding and drag to move the icon instead
            return true;
        });
    }

    /** Gives an icon in an open folder its menu; holding and dragging takes it out onto the home screen. */
    void attachFolderIcon(View icon, LauncherApp app) {
        icon.setOnLongClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            IosContextMenu menu = new IosContextMenu(activity, view)
                    .addItem(R.drawable.ic_menu_remove, R.string.folder_take_out, false, () -> takeOutOfFolder(app));
            if (isRemovable(app)) {
                menu.addItem(R.drawable.ic_menu_uninstall, R.string.app_uninstall, true, () -> uninstall(app));
            }
            menu.show();
            arm(view, app, menu, home::closeFolder);
            return true;
        });
    }

    /** Gives a dock icon its context menu and hold-to-drag behaviour. */
    void attachDockIcon(View icon, LauncherApp app) {
        icon.setOnLongClickListener(view -> {
            if (editing) return true;
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            IosContextMenu menu = null;
            if (isRemovable(app)) {
                menu = new IosContextMenu(activity, view)
                        .addItem(R.drawable.ic_menu_uninstall, R.string.app_uninstall, true, () -> uninstall(app));
                menu.show();
            }
            arm(view, app, menu, null); // keep holding and drag to move it in or out of the dock
            return true;
        });
    }

    /** Gives a home widget its menu (its own rows, then Remove Widget) and hold-to-drag behaviour. */
    void attachWidget(WidgetView view, PlacedWidget widget) {
        view.setOnLongClickListener(held -> {
            if (editing) return true;
            held.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            IosContextMenu menu = new IosContextMenu(activity, held);
            view.addMenuItems(menu);
            menu.addItem(R.drawable.ic_menu_remove, R.string.widget_remove, true, () -> {
                home.removeWidget(widget);
                if (editing) startJiggle();
            });
            menu.show();
            arm(held, null, menu, null); // keep holding and drag to move the widget instead
            armedWidget = widget;
            return true;
        });
    }

    /** Gives a launchpad icon its menu (Add to Home Screen) and drag-out-to-home behaviour. */
    public void attachLaunchpadIcon(View icon, LauncherApp app) {
        icon.setOnLongClickListener(view -> {
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            IosContextMenu menu = new IosContextMenu(activity, view);
            if (!store.isOnGrid(app) && !home.dockApps().contains(app)) {
                menu.addItem(R.drawable.ic_menu_add_home, R.string.app_add_to_home, false, () -> addToHome(app));
            }
            if (isRemovable(app)) {
                menu.addItem(R.drawable.ic_menu_uninstall, R.string.app_uninstall, true, () -> uninstall(app));
            }
            if (!menu.isEmpty()) menu.show();
            // Keep holding and drag: the launchpad closes and the icon goes onto the home screen.
            arm(view, app, menu.isEmpty() ? null : menu, closeLaunchpad);
            return true;
        });
    }

    /** Called when a drag starts from the launchpad, to get it out of the way. */
    public void setCloseLaunchpad(Runnable closeLaunchpad) {
        this.closeLaunchpad = closeLaunchpad;
    }

    /** True while a long-pressed icon may start dragging, or a drag is in progress. */
    public boolean isTracking() {
        return armedIcon != null || floating != null;
    }

    // ---- Edit mode ----

    /** Starts edit mode: icons jiggle and Back / blank taps end it. */
    void enterEditMode() {
        if (editing) return;
        editing = true;
        startJiggle();
        registerBack();
    }

    /** Ends edit mode and any drag in progress. */
    public void exitEditMode() {
        if (floating != null) drop(-1, false);
        disarm();
        if (!editing) return;
        editing = false;
        stopJiggle();
        unregisterBack();
    }

    /** Starts the wobble animation on every grid and dock icon. */
    private void startJiggle() {
        stopJiggle();
        AppGridPager pager = home.pager();
        for (int slot = 0; slot < pager.slotCount(); slot++) {
            View icon = pager.cellAt(slot);
            if (!(icon instanceof AppIconView)) continue; // empty slot
            ObjectAnimator jiggle = ObjectAnimator.ofFloat(icon, View.ROTATION, -JIGGLE_DEGREES, JIGGLE_DEGREES);
            jiggle.setDuration(110 + random.nextInt(40));
            jiggle.setRepeatMode(ValueAnimator.REVERSE);
            jiggle.setRepeatCount(ValueAnimator.INFINITE);
            jiggle.setStartDelay(random.nextInt(120));
            jiggle.start();
            jiggles.add(jiggle);
        }
        for (View widget : home.widgetViews()) {
            ObjectAnimator jiggle = ObjectAnimator.ofFloat(widget, View.ROTATION,
                    -WIDGET_JIGGLE_DEGREES, WIDGET_JIGGLE_DEGREES);
            jiggle.setDuration(130 + random.nextInt(40));
            jiggle.setRepeatMode(ValueAnimator.REVERSE);
            jiggle.setRepeatCount(ValueAnimator.INFINITE);
            jiggle.setStartDelay(random.nextInt(120));
            jiggle.start();
            jiggles.add(jiggle);
        }
        for (View icon : home.dockIcons()) {
            ObjectAnimator jiggle = ObjectAnimator.ofFloat(icon, View.ROTATION, -JIGGLE_DEGREES, JIGGLE_DEGREES);
            jiggle.setDuration(110 + random.nextInt(40));
            jiggle.setRepeatMode(ValueAnimator.REVERSE);
            jiggle.setRepeatCount(ValueAnimator.INFINITE);
            jiggle.setStartDelay(random.nextInt(120));
            jiggle.start();
            jiggles.add(jiggle);
        }
    }

    /** Stops the wobble and straightens the icons. */
    private void stopJiggle() {
        for (ObjectAnimator jiggle : jiggles) {
            jiggle.cancel();
            ((View) jiggle.getTarget()).setRotation(0f);
        }
        jiggles.clear();
    }

    // ---- Touch ----

    /** Returns true if the event belongs to an icon drag (or an edit-mode icon touch). */
    public boolean dispatchTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (floating != null) {
            onDragTouch(event);
            return true;
        }
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                disarm();
                ownsGesture = false;
                downOnBlank = false;
                if (editing && !home.isFolderOpen()) {
                    // Icons don't launch in edit mode; touching one readies it to move.
                    int dockIndex = home.dockIndexAt(downX, downY);
                    if (dockIndex >= 0 && dockIndex < home.dockApps().size()) {
                        arm(home.dockIcons().get(dockIndex), home.dockApps().get(dockIndex), null, null);
                        ownsGesture = true;
                        return true;
                    }
                    int widgetIndex = home.widgetIndexAt(downX, downY);
                    if (widgetIndex >= 0) {
                        arm(home.widgetViews().get(widgetIndex), null, null, null);
                        armedWidget = home.widgets().get(widgetIndex);
                        ownsGesture = true;
                        return true;
                    }
                    AppGridPager pager = home.pager();
                    int slot = pager.slotAt(downX, downY);
                    List<LauncherApp> apps = home.homeApps();
                    if (slot >= 0 && slot < apps.size() && apps.get(slot) != null) {
                        arm(pager.cellAt(slot), apps.get(slot), null, null);
                        ownsGesture = true;
                        return true;
                    }
                    downOnBlank = home.isEmptyAt(downX, downY);
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                if (armedIcon != null && Math.hypot(event.getRawX() - downX, event.getRawY() - downY) > touchSlop) {
                    startDrag(event);
                    return true;
                }
                return ownsGesture;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean consumed = ownsGesture;
                boolean tap = Math.hypot(event.getRawX() - downX, event.getRawY() - downY) <= touchSlop;
                if (editing && downOnBlank && tap && action == MotionEvent.ACTION_UP) exitEditMode();
                if (consumed && tap && action == MotionEvent.ACTION_UP && armedApp instanceof HomeFolder) {
                    home.openFolder((HomeFolder) armedApp);
                }
                disarm(); // a long-press menu stays open for the user to pick from
                ownsGesture = false;
                downOnBlank = false;
                return consumed;
            default:
                return ownsGesture;
        }
    }

    /** Remembers the held icon or widget (and its menu) so moving the finger can turn it into a drag. */
    private void arm(View icon, LauncherApp app, IosContextMenu menu, Runnable onDragStart) {
        armedIcon = icon;
        armedApp = app;
        armedWidget = null;
        armedMenu = menu;
        armedOnDragStart = onDragStart;
    }

    /** Forgets the held icon or widget. */
    private void disarm() {
        armedIcon = null;
        armedApp = null;
        armedWidget = null;
        armedMenu = null;
        armedOnDragStart = null;
    }

    /** Turns the held icon into a drag: closes its menu, enters edit mode, lifts a copy under the finger. */
    private void startDrag(MotionEvent event) {
        if (armedMenu != null) armedMenu.dismiss();
        enterEditMode();
        // Take the gesture away from the views underneath (un-presses the icon too).
        MotionEvent cancel = MotionEvent.obtain(event);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        activity.getWindow().superDispatchTouchEvent(cancel);
        cancel.recycle();

        dragSource = armedIcon;
        dragApp = armedApp;
        dragWidget = armedWidget;
        Runnable onDragStart = armedOnDragStart;
        disarm();
        ownsGesture = true;

        int width = Math.max(1, dragSource.getWidth());
        int height = Math.max(1, dragSource.getHeight());
        Bitmap snapshot = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        dragSource.draw(new Canvas(snapshot)); // draw() leaves out the jiggle rotation
        floating = new ImageView(activity);
        floating.setImageBitmap(snapshot);
        FrameLayout dragLayer = home.dragLayer();
        dragLayer.addView(floating, new FrameLayout.LayoutParams(width, height));

        dragSource.getLocationOnScreen(location);
        int sourceX = location[0];
        int sourceY = location[1];
        dragLayer.getLocationOnScreen(location);
        grabX = downX - sourceX;
        grabY = downY - sourceY;
        floating.setX(sourceX - location[0]);
        floating.setY(sourceY - location[1]);
        float lift = dragWidget != null ? WIDGET_LIFT_SCALE : LIFT_SCALE;
        floating.animate().scaleX(lift).scaleY(lift).alpha(0.9f).setDuration(150).start();
        dragSource.setAlpha(0.25f);
        if (onDragStart != null) onDragStart.run();
        onDragTouch(event);
    }

    /** Moves the dragged copy, highlights the slot under it, flips pages at the edges, drops on release. */
    private void onDragTouch(MotionEvent event) {
        float x = event.getRawX();
        float y = event.getRawY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                home.dragLayer().getLocationOnScreen(location);
                floating.setX(x - location[0] - grabX);
                floating.setY(y - location[1] - grabY);
                boolean overDock = home.isOverDock(x, y);
                int hovered = overDock || dragWidget != null ? -1 : home.pager().slotAt(x, y);
                updateHover(hovered, joins(hovered, x));
                updateEdge(overDock ? -1f : x);
                break;
            case MotionEvent.ACTION_UP:
                if (dragWidget != null) {
                    dropWidget(x - grabX, y - grabY);
                } else if (home.isOverDock(x, y)) {
                    dropOnDock(home.dockInsertIndex(x));
                } else {
                    int slot = home.pager().slotAt(x, y);
                    drop(slot, joins(slot, x));
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                drop(-1, false);
                break;
            default:
                break;
        }
    }

    /** Whether dropping at {@code rawX} in a slot puts the app in a folder with what is there: on the middle of an icon. */
    private boolean joins(int slot, float rawX) {
        List<LauncherApp> apps = home.homeApps();
        if (slot < 0 || slot >= apps.size() || apps.get(slot) == null || apps.get(slot) == dragApp
                || dragApp == null || dragApp instanceof HomeFolder) return false;
        View cell = home.pager().cellAt(slot);
        if (!(cell instanceof AppIconView) || !((AppIconView) cell).computeTileBounds(tile)) return false;
        cell.getLocationOnScreen(location);
        // A folder that is there already takes the app on its whole width.
        float reach = tile.width() * (apps.get(slot) instanceof HomeFolder ? 0.5f : 0.38f);
        return Math.abs(rawX - location[0] - tile.exactCenterX()) < reach;
    }

    /** Shows what dropping here does: the icon becomes a folder ({@code join}), or shrinks to make room. */
    private void updateHover(int slot, boolean join) {
        AppGridPager pager = home.pager();
        List<LauncherApp> apps = home.homeApps();
        View cell = slot >= 0 && slot < apps.size() && apps.get(slot) != null ? pager.cellAt(slot) : null;
        if (cell == dragSource) cell = null;
        if (cell == hoverCell && join == (hoverPicture != null)) return;
        clearHover();
        hoverCell = cell;
        if (cell != null && join) {
            hoverPicture = ((AppIconView) cell).getIconDrawable();
            ((AppIconView) cell).setIconDrawable(home.folderPreview(slot, dragApp));
            cell.animate().scaleX(FOLDER_SCALE).scaleY(FOLDER_SCALE).setDuration(120).start();
        } else if (cell != null) cell.animate().scaleX(HOVER_SCALE).scaleY(HOVER_SCALE).alpha(0.6f).setDuration(120).start();
    }

    /** Restores the hovered icon. */
    private void clearHover() {
        if (hoverCell == null) return;
        if (hoverPicture != null) ((AppIconView) hoverCell).setIconDrawable(hoverPicture);
        hoverPicture = null;
        hoverCell.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(120).start();
        hoverCell = null;
    }

    /** {@code rawX < 0} means "not at an edge" (e.g. over the dock). */
    private void updateEdge(float rawX) {
        float width = home.dragLayer().getWidth();
        int direction = rawX < 0 ? 0
                : rawX < width * EDGE_FRACTION ? -1 : rawX > width * (1 - EDGE_FRACTION) ? 1 : 0;
        if (direction == edgeDirection) return;
        edgeDirection = direction;
        handler.removeCallbacks(edgeFlip);
        if (direction != 0) handler.postDelayed(edgeFlip, EDGE_FLIP_DELAY_MS);
    }

    /**
     * Ends the drag on the grid. An empty slot takes the app as is; an occupied one pushes its
     * app and the following ones forward into the next gap. The app leaves its old grid slot
     * (which stays empty), its folder or the dock. {@code join} puts it in a folder with the app that
     * is there instead. {@code slot < 0} or a slot under a widget cancels.
     */
    private void drop(int slot, boolean join) {
        int page = endDrag();
        if (slot < 0 || dragApp == null || home.isWidgetSlot(slot)) {
            finishDrop(page, false);
            return;
        }
        List<LauncherApp> grid = new ArrayList<>(home.homeApps());
        int from = grid.indexOf(dragApp);
        LauncherApp there = slot < grid.size() ? grid.get(slot) : null;
        boolean backInFolder = join && there instanceof HomeFolder && ((HomeFolder) there).apps.contains(dragApp);
        if (from == slot || backInFolder) {
            finishDrop(page, false);
            return;
        }
        HomeFolder.takeOut(grid, dragApp);
        List<LauncherApp> dock = new ArrayList<>(home.dockApps());
        if (dock.remove(dragApp)) store.saveDock(dock);
        if (join) HomeFolder.combine(grid, slot, dragApp, folderName(there, dragApp));
        else placeAt(grid, slot, dragApp);
        store.saveGrid(grid);
        finishDrop(page, true);
    }

    /**
     * Puts {@code app} in {@code slot}, shifting a run of icons forward into the next gap
     * (stepping over the slots widgets cover).
     */
    private void placeAt(List<LauncherApp> grid, int slot, LauncherApp app) {
        LauncherApp carried = app;
        for (int index = slot; carried != null; index++) {
            if (home.isWidgetSlot(index)) continue;
            while (grid.size() <= index) grid.add(null);
            LauncherApp displaced = grid.get(index);
            grid.set(index, carried);
            carried = displaced;
        }
    }

    /**
     * Ends a widget drag with the widget's top-left corner at a screen point: it moves to the
     * nearest cell if everything it would cover is free, otherwise it goes back.
     */
    private void dropWidget(float rawLeft, float rawTop) {
        int page = endDrag();
        // A widget is centred across its columns: step back from its edge to its first cell's.
        View cell = home.pager().cellAt(0);
        float inset = dragWidget == null || cell == null || dragSource == null ? 0f
                : (dragWidget.size.columns * cell.getWidth() - dragSource.getWidth()) / 2f;
        int slot = home.pager().slotNearest(rawLeft - inset, rawTop);
        finishDrop(page, dragWidget != null && slot >= 0 && home.moveWidget(dragWidget, slot));
    }

    /**
     * Ends the drag on the dock, inserting the app at {@code index}: reorders a dock app, or
     * brings one in from the grid / launchpad (its grid slot stays empty). A full dock refuses.
     */
    private void dropOnDock(int index) {
        int page = endDrag();
        if (dragApp == null || dragApp instanceof HomeFolder) { // folders stay on the grid
            finishDrop(page, false);
            return;
        }
        List<LauncherApp> dock = new ArrayList<>(home.dockApps());
        boolean moved = false;
        int from = dock.indexOf(dragApp);
        if (from >= 0) {
            if (index > from) index--; // the icon's own old place closes up
            index = Math.max(0, Math.min(index, dock.size() - 1));
            if (index != from) {
                dock.remove(from);
                dock.add(index, dragApp);
                store.saveDock(dock);
                moved = true;
            }
        } else if (dock.size() < home.maxDockApps()) {
            dock.add(Math.max(0, Math.min(index, dock.size())), dragApp);
            List<LauncherApp> grid = new ArrayList<>(home.homeApps());
            if (HomeFolder.takeOut(grid, dragApp)) store.saveGrid(grid);
            store.saveDock(dock);
            moved = true;
        }
        finishDrop(page, moved);
    }

    /** Removes the floating icon and returns the page shown when it was dropped. */
    private int endDrag() {
        handler.removeCallbacks(edgeFlip);
        edgeDirection = 0;
        clearHover();
        if (floating != null) home.dragLayer().removeView(floating);
        floating = null;
        ownsGesture = false;
        return home.pager().currentPage();
    }

    /** Cleans up after a drop and, if something moved, rebuilds home on page. */
    private void finishDrop(int page, boolean moved) {
        if (dragSource != null) dragSource.setAlpha(1f);
        dragSource = null;
        dragApp = null;
        dragWidget = null;
        if (moved) {
            home.reloadHome(page);
            if (editing) startJiggle(); // the grid and dock were rebuilt with new views
        }
    }

    // ---- Actions ----

    /** Takes an app off the grid; its slot stays empty (nothing moves up to fill it). */
    private void removeFromHome(LauncherApp app) {
        store.removeFromGrid(app);
        home.reloadHome(home.pager().currentPage());
        if (editing) startJiggle();
    }

    /** Asks for a folder's name. */
    void renameFolder(HomeFolder folder) {
        IosDialog dialog = new IosDialog(activity);
        dialog.title(activity.getString(R.string.folder_rename))
                .input(activity.getString(R.string.folder_name), folder.label, InputType.TYPE_TEXT_FLAG_CAP_WORDS)
                .cancel()
                .button(R.string.settings_save, IosDialog.Style.STRONG, () -> {
                    List<LauncherApp> grid = new ArrayList<>(home.homeApps());
                    int slot = grid.indexOf(folder);
                    if (slot < 0 || dialog.text().isEmpty()) return;
                    HomeFolder renamed = new HomeFolder(folder.id, dialog.text(), folder.apps);
                    grid.set(slot, renamed);
                    saveGrid(grid, home.pager().currentPage());
                }).show();
    }

    /** Moves an app from its folder to the first empty slot, from the shown page on. */
    private void takeOutOfFolder(LauncherApp app) {
        List<LauncherApp> grid = new ArrayList<>(home.homeApps());
        HomeFolder.takeOut(grid, app);
        int slot = home.pager().currentPage() * AppGridPager.PAGE_SIZE;
        while (slot < grid.size() && (grid.get(slot) != null || home.isWidgetSlot(slot))) slot++;
        placeAt(grid, slot, app);
        saveGrid(grid, slot / AppGridPager.PAGE_SIZE);
    }

    private void saveGrid(List<LauncherApp> grid, int page) {
        store.saveGrid(grid);
        home.reloadHome(page);
        if (editing) startJiggle();
    }

    /** A new folder's name: the kind of app both are, as far as they say, else "Folder". */
    private String folderName(LauncherApp first, LauncherApp second) {
        for (LauncherApp app : new LauncherApp[] { first, second }) {
            ApplicationInfo info = app.activityInfo == null ? null : app.activityInfo.applicationInfo;
            CharSequence kind = info == null ? null : ApplicationInfo.getCategoryTitle(activity, info.category);
            if (kind != null) return kind.toString();
        }
        return activity.getString(R.string.folder_name);
    }

    /** Puts an app from the launchpad in the first empty home slot, and shows that page. */
    private void addToHome(LauncherApp app) {
        List<LauncherApp> grid = new ArrayList<>(home.homeApps());
        int slot = 0; // the first empty slot no widget covers; past the end starts a new page
        while (slot < grid.size() && (grid.get(slot) != null || home.isWidgetSlot(slot))) slot++;
        placeAt(grid, slot, app);
        store.saveGrid(grid);
        home.reloadHome(slot / AppGridPager.PAGE_SIZE);
    }

    /** Built-in system apps can't be uninstalled; updated ones only lose their updates. */
    static boolean isRemovable(LauncherApp app) {
        ApplicationInfo info = app.activityInfo == null ? null : app.activityInfo.applicationInfo;
        return info != null && (info.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
    }

    /** Opens the system uninstall confirmation; the package callback refreshes the grid. */
    private void uninstall(LauncherApp app) {
        Intent intent = new Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.packageName, null));
        try {
            activity.startActivity(intent);
        } catch (ActivityNotFoundException ignored) { }
    }

    /** Lets Back end edit mode (Android 13+). */
    private void registerBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback != null) return;
        OnBackInvokedCallback callback = this::exitEditMode;
        activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        backCallback = callback;
    }

    /** Stops handling Back. */
    private void unregisterBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback == null) return;
        activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                (OnBackInvokedCallback) backCallback);
        backCallback = null;
    }
}
