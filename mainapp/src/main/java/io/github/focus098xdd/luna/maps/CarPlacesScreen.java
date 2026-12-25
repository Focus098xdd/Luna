package io.github.focus098xdd.luna.maps;

import android.Manifest;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Header;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapController;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import io.github.focus098xdd.luna.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The car's first screen: the search, favorites and recent places beside the map. */
final class CarPlacesScreen extends Screen {
    private final CarMap map;

    CarPlacesScreen(CarContext car, CarMap map) {
        super(car);
        this.map = map;
        getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override public void onStart(LifecycleOwner owner) {
                map.show(null, null); // back from a place
                invalidate();
            }
        });
    }

    @Override public Template onGetTemplate() {
        CarContext car = getCarContext();
        Header header = new Header.Builder().setTitle(car.getString(R.string.maps_app)).setStartHeaderAction(Action.APP_ICON).build();
        if (!Locator.isExactAllowed(car)) {
            return new MessageTemplate.Builder(car.getString(R.string.maps_car_permission)).setHeader(header)
                    .addAction(new Action.Builder().setTitle(car.getString(R.string.maps_car_allow))
                            .setOnClickListener(ParkedOnlyOnClickListener.create(this::askPermission)).build())
                    .build();
        }
        ItemList.Builder list = new ItemList.Builder().addItem(new Row.Builder().setTitle(car.getString(R.string.maps_search))
                .setImage(CarMapsSession.icon(car, R.drawable.ic_maps_search), Row.IMAGE_TYPE_ICON)
                .setOnClickListener(() -> getScreenManager().push(new CarSearchScreen(car, map, ""))).build());
        SavedPlaces saved = new SavedPlaces(car);
        List<Place> places = new ArrayList<>(saved.read(SavedPlaces.FAVORITES));
        for (Place recent : saved.read(SavedPlaces.RECENTS)) {
            if (places.stream().noneMatch(recent::isSame)) places.add(recent);
        }
        int room = car.getCarService(ConstraintManager.class).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST) - 1;
        for (Place each : places.subList(0, Math.min(places.size(), room))) list.addItem(row(this, map, each));
        if (places.isEmpty()) list.addItem(new Row.Builder().setTitle(car.getString(R.string.maps_car_empty)).build());
        return new MapWithContentTemplate.Builder()
                .setContentTemplate(new ListTemplate.Builder().setHeader(header).setSingleList(list.build()).build())
                .setMapController(new MapController.Builder().setMapActionStrip(map.buttons(true)).build()).build();
    }

    private void askPermission() {
        getCarContext().requestPermissions(Arrays.asList(Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION), (granted, refused) -> {
                    map.show(null, null);
                    invalidate();
                });
    }

    /** A place that opens the way there. */
    static Row row(Screen screen, CarMap map, Place place) {
        CarContext car = screen.getCarContext();
        Row.Builder row = new Row.Builder().setTitle(place.name)
                .setImage(new CarIcon.Builder(IconCompat.createWithBitmap(place.kind.badge(96))).build(), Row.IMAGE_TYPE_LARGE)
                .setOnClickListener(() -> screen.getScreenManager().push(new CarRouteScreen(car, map, place)));
        if (!place.detail.isEmpty()) row.addText(place.detail);
        return row.build();
    }
}
