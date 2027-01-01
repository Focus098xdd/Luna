package io.github.focus098xdd.luna.maps;

import android.text.format.DateFormat;

import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarColor;
import androidx.car.app.model.Header;
import androidx.car.app.model.Pane;
import androidx.car.app.model.PaneTemplate;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.MapController;
import androidx.car.app.navigation.model.MapWithContentTemplate;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import io.github.focus098xdd.luna.R;

import java.util.Date;

/** The way to a place, before driving off. */
final class CarRouteScreen extends Screen {
    private final CarMap map;
    private final Place place;
    private final MapsApi api = new MapsApi();
    private final Locator locator;
    private Route route;
    /** Why there is no route, or 0. */
    private int problem;

    CarRouteScreen(CarContext car, CarMap map, Place place) {
        super(car);
        this.map = map;
        this.place = place;
        locator = new Locator(car);
        new SavedPlaces(car).remember(place);
        getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override public void onStart(LifecycleOwner owner) {
                map.show(place, route);
            }

            @Override public void onDestroy(LifecycleOwner owner) {
                locator.stop();
                api.close();
            }
        });
        locator.find(from -> {
            if (from == null) {
                answer(null, R.string.maps_no_location);
                return;
            }
            api.route(MapsApi.Mode.DRIVE, from.getLatitude(), from.getLongitude(), Navigator.heading(from), place,
                    found -> answer(found, R.string.maps_no_route));
        });
    }

    private void answer(Route found, int otherwise) {
        route = found;
        problem = found == null ? otherwise : 0;
        if (found != null) map.show(place, found);
        invalidate();
    }

    @Override public Template onGetTemplate() {
        CarContext car = getCarContext();
        Pane.Builder pane = new Pane.Builder();
        if (problem != 0) {
            pane.addRow(new Row.Builder().setTitle(car.getString(problem)).build());
        } else if (route == null) {
            pane.setLoading(true);
        } else {
            String arrival = DateFormat.getTimeFormat(car)
                    .format(new Date(System.currentTimeMillis() + Math.round(route.seconds * 1000)));
            pane.addRow(new Row.Builder().setTitle(MapsApi.duration(route.seconds))
                    .addText(car.getString(R.string.maps_route_about, MapsApi.distance(route.meters), arrival)).build());
            if (!place.detail.isEmpty()) pane.addRow(new Row.Builder().setTitle(place.detail).build());
            pane.addAction(new Action.Builder().setTitle(car.getString(R.string.maps_go)).setFlags(Action.FLAG_PRIMARY)
                    .setBackgroundColor(CarColor.GREEN)
                    .setOnClickListener(() -> Navigator.get(car).start(place, MapsApi.Mode.DRIVE, route)).build());
        }
        return new MapWithContentTemplate.Builder()
                .setContentTemplate(new PaneTemplate.Builder(pane.build()).setHeader(new Header.Builder().setTitle(place.name)
                        .setStartHeaderAction(Action.BACK).build()).build())
                .setMapController(new MapController.Builder().setMapActionStrip(map.buttons(true)).build()).build();
    }
}
