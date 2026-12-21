package com.example.luna.feature.link

import android.content.Context
import com.example.luna.common.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * LunaLink — pair phone and tablet, exchange authenticated session messages.
 *
 * Pairing entry points (per design): QR scan via CameraX + ML Kit barcode
 * scanning, or manual code entry as fallback. Token is time-limited and
 * single-use; exchanged over TLS; trusted peer stored in Room.
 */
class LunaLinkModule(private val context: Context) : LunaModuleApi {

    override val moduleId: String = "luna-link"
    override val moduleName: String = "LunaLink"

    private val repository = PairingRepository(AppDatabase.getInstance(context).peerDao())
    private val manager = PairingManager(repository)

    override fun initialize() {
        // No-op frame: wiring happens via PairingManager entry points.
    }

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus {
        val cameraAvailable = try {
            Class.forName("androidx.camera.core.CameraProvider")
            true
        } catch (_: ClassNotFoundException) {
            false
        }
        return if (cameraAvailable) ModuleStatus.Available else ModuleStatus.Unavailable("CameraX not available")
    }

    override fun shutdown() {
        // Frame: nothing to tear down yet.
    }

    /** Expose pairing entry points to the shell/UI layer (UI not implemented here). */
    fun pairingManager(): PairingManager = manager
    fun pairingRepository(): PairingRepository = repository
}
