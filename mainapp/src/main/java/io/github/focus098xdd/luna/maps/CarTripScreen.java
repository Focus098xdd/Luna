package io.github.focus098xdd.luna.maps;

import androidx.activity.OnBackPressedCallback;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.NavigationTemplate;
import androidx.car.app.navigation.model.RoutingInfo;

import io.github.focus098xdd.luna.R;

/** Driving: the next turn, when the trip ends, and the map. {@link CarMapsSession} opens, refreshes and closes it. */
final class CarTripScreen extends Screen {
    private final CarMap map;
    private final Navigator navigator;

    CarTripScreen(CarContext car, CarMap map) {
        super(car);
        this.map = map;
        navigator = Navigator.get(car);
        car.getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                navigator.stop();
            }
        });
    }

    @Override public Template onGetTemplate() {
        CarContext car = getCarContext();
        ActionStrip actions = new ActionStrip.Builder()
                .addAction(new Action.Builder()
                        .setIcon(CarMapsSession.icon(car, navigator.muted ? R.drawable.ic_nav_muted : R.drawable.ic_nav_sound))
                        .setOnClickListener(() -> navigator.setMuted(!navigator.muted)).build())
                .addAction(new Action.Builder().setTitle(car.getString(R.string.maps_nav_end))
                        .setOnClickListener(navigator::stop).build()).build();
        NavigationTemplate.Builder template = new NavigationTemplate.Builder().setActionStrip(actions)
                .setMapActionStrip(map.buttons(false)); // more would cover End on a low screen
        if (!navigator.isActive()) return template.build(); // just ended, closing
        Guidance guidance = navigator.guidance;
        RoutingInfo.Builder info = new RoutingInfo.Builder();
        if (navigator.rerouting) {
            info.setLoading(true);
        } else {
            info.setCurrentStep(CarMapsSession.step(car, navigator, guidance.next), CarMapsSession.distance(guidance.metersToNext));
            if (guidance.afterNext() > 0) info.setNextStep(CarMapsSession.step(car, navigator, guidance.afterNext()));
        }
        return template.setNavigationInfo(info.build())
                .setDestinationTravelEstimate(CarMapsSession.estimate(guidance.metersLeft, guidance.secondsLeft)).build();
    }
}
