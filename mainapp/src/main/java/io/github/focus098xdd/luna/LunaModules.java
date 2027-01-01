package io.github.focus098xdd.luna;

import android.content.Context;

import com.example.luna.common.LunaModuleApi;
import com.example.luna.feature.apple.LunaAppleModule;
import com.example.luna.feature.auto.LunaAutoModule;
import com.example.luna.feature.board.LunaBoardModule;
import com.example.luna.feature.controlcenter.LunaControlCenterModule;
import com.example.luna.feature.dynamicisland.LunaDynamicIslandModule;
import com.example.luna.feature.key.LunaKeyModule;
import com.example.luna.feature.link.LunaConnectModule;

import java.util.List;

/** The feature modules (module/) inside the launcher: started once, and kept as long as Luna runs. */
final class LunaModules {
    private static List<LunaModuleApi> modules;

    private LunaModules() { }

    /** All modules, started on the first call. Main thread only. */
    static List<LunaModuleApi> start(Context context) {
        if (modules == null) {
            Context app = context.getApplicationContext();
            modules = List.of(new LunaConnectModule(app), new LunaBoardModule(app), new LunaKeyModule(app),
                    new LunaControlCenterModule(app), new LunaDynamicIslandModule(app),
                    new LunaAppleModule(app), new LunaAutoModule(app));
            for (LunaModuleApi module : modules) module.initialize();
        }
        return modules;
    }
}
