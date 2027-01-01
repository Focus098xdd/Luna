package io.github.focus098xdd.luna.maps;

import android.location.Location;
import android.os.Handler;
import android.os.Looper;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.Template;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import io.github.focus098xdd.luna.R;

import java.util.List;

/** Finds a place from the car; the car itself allows typing only while parked. */
final class CarSearchScreen extends Screen {
    private static final long DELAY_MS = 350;

    private final CarMap map;
    private final MapsApi api = new MapsApi();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String query;
    private boolean loading;
    /** Null before the first search and after a failed one. */
    private List<Place> results;
    /** Counts searches, so a late answer never replaces a newer one. */
    private int request;

    CarSearchScreen(CarContext car, CarMap map, String query) {
        super(car);
        this.map = map;
        this.query = query;
        getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override public void onDestroy(LifecycleOwner owner) {
                handler.removeCallbacksAndMessages(null);
                api.close();
            }
        });
        if (!query.isEmpty()) search();
    }

    @Override public Template onGetTemplate() {
        SearchTemplate.Builder template = new SearchTemplate.Builder(new SearchTemplate.SearchCallback() {
            @Override public void onSearchTextChanged(String text) {
                query = text.trim();
                handler.removeCallbacksAndMessages(null);
                handler.postDelayed(CarSearchScreen.this::search, DELAY_MS);
            }

            @Override public void onSearchSubmitted(String text) {
                query = text.trim();
                handler.removeCallbacksAndMessages(null);
                search();
            }
        }).setHeaderAction(Action.BACK).setSearchHint(getCarContext().getString(R.string.maps_search))
                .setInitialSearchText(query).setShowKeyboardByDefault(query.isEmpty());
        if (loading) return template.setLoading(true).build();
        ItemList.Builder list = new ItemList.Builder();
        int limit = getCarContext().getCarService(ConstraintManager.class).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST);
        if (results != null) {
            for (Place each : results.subList(0, Math.min(results.size(), limit))) list.addItem(CarPlacesScreen.row(this, map, each));
        }
        if (request > 0) {
            list.setNoItemsMessage(getCarContext().getString(results == null ? R.string.maps_offline : R.string.maps_nothing_found));
        }
        return template.setItemList(list.build()).build();
    }

    private void search() {
        if (query.isEmpty()) return;
        int current = ++request;
        loading = true;
        invalidate();
        Location near = new Locator(getCarContext()).last();
        api.search(query, near == null ? Double.NaN : near.getLatitude(), near == null ? Double.NaN : near.getLongitude(), places -> {
            if (current != request) return;
            loading = false;
            results = places;
            invalidate();
        });
    }
}
