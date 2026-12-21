package com.example.luna

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.luna.common.LunaModuleApi
import com.example.luna.feature.board.LunaBoardModule
import com.example.luna.feature.controlcenter.LunaControlCenterModule
import com.example.luna.feature.dynamicisland.LunaDynamicIslandModule
import com.example.luna.feature.link.LunaLinkModule

/**
 * Luna app shell.
 *
 * Frame only: wires the four feature modules together. No UI is implemented
 * in this phase — MainActivity initializes module APIs and exposes them so a
 * future shell can route navigation and events between modules.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var linkModule: LunaLinkModule
    private lateinit var boardModule: LunaBoardModule
    private lateinit var controlCenterModule: LunaControlCenterModule
    private lateinit var dynamicIslandModule: LunaDynamicIslandModule

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Deliberately no setContentView: no UI implemented in the frame phase.

        initializeModules()
    }

    private fun initializeModules() {
        linkModule = LunaLinkModule(applicationContext)
        boardModule = LunaBoardModule(applicationContext)
        controlCenterModule = LunaControlCenterModule(applicationContext)
        dynamicIslandModule = LunaDynamicIslandModule(applicationContext)

        listOf(
            linkModule,
            boardModule,
            controlCenterModule,
            dynamicIslandModule
        ).forEach { it.initialize() }
    }

    /** Expose initialized module APIs for shell routing (future phase). */
    fun modules(): List<LunaModuleApi> =
        listOf(linkModule, boardModule, controlCenterModule, dynamicIslandModule)

    override fun onDestroy() {
        modules().forEach { it.shutdown() }
        super.onDestroy()
    }
}
