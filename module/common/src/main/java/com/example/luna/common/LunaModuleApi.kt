package com.example.luna.common

/**
 * Base API surface every Luna feature module exposes to the app shell.
 *
 * The shell never calls into a module's internals directly; it talks through
 * this contract. Module APIs are proposals until approved.
 */
interface LunaModuleApi {
    /** Unique module identifier, e.g. "luna-link", "luna-board". */
    val moduleId: String

    /** Human-readable module name. */
    val moduleName: String

    /** Initialize the module. Safe to call from the application onCreate thread. */
    fun initialize()

    /** Returns whether the module is ready to operate on this device. */
    fun isAvailable(): Boolean

    /** Capability / permission status. Used to degrade gracefully when a
     *  feature cannot run (e.g. overlay permission not granted, Shizuku absent). */
    fun status(): ModuleStatus

    /** Shut down the module. */
    fun shutdown()
}
