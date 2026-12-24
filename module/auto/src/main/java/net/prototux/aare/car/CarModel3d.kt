package net.prototux.aare.car

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.TextureView
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndirectLight
import com.google.android.filament.LightManager
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderTarget
import com.google.android.filament.Renderer
import com.google.android.filament.SwapChain
import com.google.android.filament.Texture
import com.google.android.filament.View
import com.google.android.filament.Viewport
import com.google.android.filament.android.UiHelper
import com.google.android.filament.gltfio.AssetLoader
import com.google.android.filament.gltfio.FilamentAsset
import com.google.android.filament.gltfio.ResourceLoader
import com.google.android.filament.gltfio.UbershaderProvider
import com.google.android.filament.utils.Utils
import androidx.compose.ui.geometry.Offset
import java.io.File
import net.prototux.aare.ui.car.CarPlaces
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.coroutines.resume
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * A 3D model of the car (.glb): set up on the phone, saved as pictures ([CarPhoto]) for the drive, and
 * shown live on the parked car's screen. Draws on a see-through background, and only when something
 * changes. Use from the main thread. It ends when its view leaves the window.
 */
internal class CarModel3d(private val surface: TextureView, private val file: File, private val paint: CarPaint? = null) {
    init { Utils.init() }

    private val engine = Engine.create()
    private val renderer = engine.createRenderer().apply { clearOptions = Renderer.ClearOptions().apply { clear = true } }
    private val scene = engine.createScene()
    private val camera = engine.createCamera(engine.entityManager.create()).apply { setExposure(16f, 1f / 125f, 100f) }
    private val view = engine.createView().also {
        it.scene = scene
        it.camera = camera
        it.blendMode = View.BlendMode.TRANSLUCENT
        it.dithering = View.Dithering.NONE // its noise would show on the see-through background
        it.isTransparentPickingEnabled = true // a tap on a window must not reach the seat behind it
    }
    private val sun = engine.entityManager.create()
    private val materials = UbershaderProvider(engine)
    private val assets = AssetLoader(engine, materials, EntityManager.get())
    private val resources = ResourceLoader(engine)
    private var swapChain: SwapChain? = null
    private var sky: Texture? = null
    private var asset: FilamentAsset? = null

    var setup = ModelSetup()
    var open: Set<CarDoor> = emptySet()
    var lights: Map<CarLight, Float> = emptyMap()
    var zoom = 1f

    // The model's parts as they came: a place in this list is how [DoorSetup] names a part.
    private var parts = IntArray(0)
    private var parentOf: Map<Int, Int> = emptyMap()
    private var rest: Map<Int, Mat> = emptyMap()
    private var fit = Mat.move(null)

    /** For each lamp's surface: its own material and one of ours that glows. By part and surface. */
    private val glows = HashMap<Pair<Int, Int>, Pair<MaterialInstance, MaterialInstance>>()

    private var drawn: List<Any>? = null
    private var drawnFrames = 0
    private var seen = 0
    private var reading = false
    private var loaded = false

    /** The file holds no model that could be read. */
    val failed: Boolean get() = loaded && asset == null
    /** Nothing left to draw until something changes. */
    val idle: Boolean get() = ready && drawnFrames >= 3
    val ready: Boolean get() = asset != null && resources.asyncGetLoadProgress() >= 1f

    /** The whole model has reached the screen; the first frames only wait in line for it. */
    val visible: Boolean get() = seen >= 3

    private val helper = UiHelper(UiHelper.ContextErrorPolicy.DONT_CHECK)

    init {
        LightManager.Builder(LightManager.Type.SUN).color(1f, 0.98f, 0.95f).intensity(100_000f).direction(0f, -1f, 0f).castShadows(true).build(engine, sun)
        scene.addEntity(sun)
        addStudioLight()
        helper.isOpaque = false
        helper.renderCallback = object : UiHelper.RendererCallback {
            private var window: Surface? = null

            override fun onNativeWindowChanged(surface: Surface) {
                // Also called for a new size of the same window, which needs nothing. Starting over then
                // waits for all work given to the graphics chip: seconds, while a large model loads.
                if (swapChain != null && surface === window) return
                window = surface
                swapChain?.let(engine::destroySwapChain)
                swapChain = engine.createSwapChain(surface, helper.swapChainFlags)
                drawnFrames = 0
            }

            override fun onDetachedFromSurface() {
                // Wait: the surface goes right after this.
                swapChain?.let { engine.destroySwapChain(it); engine.flushAndWait() }
                swapChain = null
            }

            override fun onResized(width: Int, height: Int) {
                view.viewport = Viewport(0, 0, width, height)
                camera.setLensProjection(70.0, width.toDouble() / height, 0.05, 1000.0)
                drawnFrames = 0
            }
        }
        helper.attachTo(surface)
        surface.addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) = Unit
            override fun onViewDetachedFromWindow(v: android.view.View) { surface.removeOnAttachStateChangeListener(this); destroy() }
        })
    }

    private var destroyed = false

    private fun destroy() {
        destroyed = true
        helper.detach()
        resources.asyncCancelLoad()
        resources.evictResourceData()
        asset?.let { scene.removeEntities(it.entities); assets.destroyAsset(it) }
        asset = null
        glows.values.forEach { (_, glow) -> engine.destroyMaterialInstance(glow) }
        assets.destroy()
        materials.destroyMaterials()
        materials.destroy()
        resources.destroy()
        engine.destroy() // and with it all the rest
    }

    private fun load() {
        loaded = true
        runCatching {
            // "rw": a private mapping must be writable, though it never changes the file.
            val a = RandomAccessFile(file, "rw").use { assets.createAsset(it.channel.map(FileChannel.MapMode.PRIVATE, 0, it.length())) } ?: return
            resources.asyncBeginLoad(a)
            a.releaseSourceData()
            asset = a
            paint?.let { p -> a.instance.materialInstances.filter { it.name.startsWith("Paint") }.forEach { paint(it, p) } }
            val tm = engine.transformManager
            parts = a.entities
            parentOf = parts.associateWith { tm.getParent(tm.getInstance(it)) }
            rest = parts.associateWith { Mat(tm.getTransform(tm.getInstance(it), null)) }
            // Two units long, around the middle.
            val b = a.boundingBox
            val size = 1f / b.halfExtent.max().coerceAtLeast(1e-6f)
            fit = Mat.size(FloatArray(3) { size }) * Mat.move(FloatArray(3) { -b.center[it] })
        }.onFailure { Log.w("CarModel3d", "Model not read", it) }
    }

    /** "Paint 1" is the body, "Paint 2" its darker lower half. */
    private fun paint(material: MaterialInstance, p: CarPaint) {
        val shade = if (material.name.startsWith("Paint 2")) 0.35f else 1f
        val c = FloatArray(3) { Math.pow((p.argb shr (16 - 8 * it) and 255) / 255.0, 2.2).toFloat() * shade }
        material.setParameter("baseColorFactor", c[0], c[1], c[2], 1f)
    }

    /** The doors and lamps this model's parts are named for (CUSTOM_MODELS.md). */
    fun named(): ModelSetup = setup.named(parts.map { asset?.getName(it) }).let { s ->
        // A door's own pieces may carry its name too, but must not turn twice.
        s.copy(doors = s.doors.mapValues { (_, d) -> d.copy(parts = d.parts.filterNot { p -> isIn(parentOf[parts[p]] ?: 0, d.parts.map(parts::get)) }.toSet()) })
    }

    /** Light from above and paler sides, so paint and glass have something to reflect. */
    private fun addStudioLight() {
        val n = 16
        val pixels = ByteBuffer.allocateDirect(6 * n * n * 4)
        for (face in 0 until 6) for (y in 0 until n) for (x in 0 until n) {
            val v = when (face) { 2 -> 255; 3 -> 50; else -> 230 - 170 * y / n }.toByte()
            pixels.put(v).put(v).put(v).put(-1)
        }
        pixels.flip()
        val cube = Texture.Builder().width(n).height(n).levels(1).sampler(Texture.Sampler.SAMPLER_CUBEMAP)
            .format(Texture.InternalFormat.RGBA8).build(engine)
        cube.setImage(engine, 0, 0, 0, 0, n, n, 6, Texture.PixelBufferDescriptor(pixels, Texture.Format.RGBA, Texture.Type.UBYTE))
        sky = cube
        scene.indirectLight = IndirectLight.Builder().reflections(cube)
            .irradiance(1, floatArrayOf(0.7f, 0.7f, 0.7f)).intensity(40_000f).build(engine)
    }

    fun draw(frameTimeNanos: Long) {
        val chain = swapChain ?: return
        if (destroyed || !helper.isReadyToRender) return
        if (!loaded) load()
        val a = asset ?: return
        resources.asyncUpdateLoad()
        assets.gc()
        val fresh = IntArray(128)
        while (true) { val n = a.popRenderables(fresh); if (n == 0) break; scene.addEntities(fresh.copyOf(n)) }

        val now = listOf(setup, open, lights, zoom)
        if (now != drawn) { place(open); shine(lights); drawn = now; drawnFrames = 0 }
        // A still picture needs no more drawing: it would only heat the phone.
        if (drawnFrames >= 3 && !reading) return
        aim()
        if (renderer.beginFrame(chain, frameTimeNanos)) {
            renderer.render(view)
            renderer.endFrame()
            if (ready) { drawnFrames++; if (seen < 3) seen++ }
        }
    }

    /**
     * Makes the lamps glow, or dark if their light is off: many models have them always on. A lamp's
     * material may be shared with other parts, so it gets its own copy.
     */
    private fun shine(levels: Map<CarLight, Float>) {
        val rm = engine.renderableManager
        val colour = HashMap<Int, FloatArray>()
        setup.shines.forEach { light ->
            val level = levels[light] ?: 0f
            val lamps = setup.lights.getValue(light).mapNotNull(parts::getOrNull)
            parts.filter { rm.hasComponent(it) && isIn(it, lamps) }.forEach {
                val c = colour.getOrPut(it) { FloatArray(3) }
                c[0] += light.red * level; c[1] += light.green * level; c[2] += light.blue * level
            }
        }
        glows.forEach { (at, pair) -> if (at.first !in colour) rm.setMaterialInstanceAt(rm.getInstance(at.first), at.second, pair.first) }
        colour.forEach { (part, c) ->
            val lamp = rm.getInstance(part)
            for (surface in 0 until rm.getPrimitiveCount(lamp)) {
                val own = glows[part to surface]?.first ?: rm.getMaterialInstanceAt(lamp, surface)
                if (!own.material.hasParameter("emissiveFactor")) continue
                val glow = glows.getOrPut(part to surface) { own to MaterialInstance.duplicate(own) }.second
                glow.setParameter("emissiveIndex", -1) // the whole lamp, whatever picture is on it
                glow.setParameter("emissiveFactor", c[0], c[1], c[2])
                glow.setParameter("emissiveStrength", GLOW)
                rm.setMaterialInstanceAt(lamp, surface, glow)
            }
        }
    }

    /** Where [doors] (their middle), the roof and the corners of the floor under the car are, 0 to 1 from the top left. */
    fun places(): CarPlaces {
        val car = body
        if (!ready || car == null) return CarPlaces()
        val see = camera.getViewMatrix(DoubleArray(16))
        val lens = camera.getProjectionMatrix(DoubleArray(16))
        fun at(x: Float, y: Float, z: Float): Offset {
            fun DoubleArray.times(v: DoubleArray) = DoubleArray(4) { r -> (0..3).sumOf { this[it * 4 + r] * v[it] } }
            val p = lens.times(see.times(doubleArrayOf(x.toDouble(), y.toDouble(), z.toDouble(), 1.0)))
            return Offset((0.5 + p[0] / p[3] / 2).toFloat(), (0.5 - p[1] / p[3] / 2).toFloat())
        }
        val doors = setup.doors.mapNotNull { (door, d) ->
            val b = box(d.parts.mapNotNull(parts::getOrNull)) ?: return@mapNotNull null
            door to at((b[0] + b[3]) / 2, (b[1] + b[4]) / 2, (b[2] + b[5]) / 2)
        }.toMap()
        return CarPlaces(doors, at(0f, car[4], 0f).y, listOf(at(car[0], car[1], car[2]), at(car[3], car[1], car[2]), at(car[3], car[1], car[5]), at(car[0], car[1], car[5])))
    }

    /** The box around the closed car. */
    private var body: FloatArray? = null

    private fun aim() {
        val y = Math.toRadians(setup.yaw.toDouble())
        val p = Math.toRadians(setup.pitch.toDouble())
        val far = 7.2 / zoom
        camera.lookAt(
            far * cos(p) * sin(y), far * sin(p), far * cos(p) * cos(y), 0.0, 0.0, 0.0,
            -sin(p) * sin(y), cos(p), -sin(p) * cos(y),
        )
    }

    /** Stands the car up and turns the parts of the [open] doors. */
    private fun place(open: Set<CarDoor>) {
        val tm = engine.transformManager
        val root = asset?.root ?: return
        tm.setTransform(tm.getInstance(root), (Mat.turn(floatArrayOf(0f, setup.turn * 90f, 0f)) * Mat.turn(floatArrayOf(setup.tip * -90f, 0f, 0f)) * fit).m)
        parts.forEach { tm.setTransform(tm.getInstance(it), rest.getValue(it).m) }
        // First the car itself and every hinge, while all is closed.
        body = box(parts.toList())
        val turns = open.flatMap { door ->
            val d = setup.doors[door] ?: return@flatMap emptyList()
            val moving = d.parts.mapNotNull(parts::getOrNull)
            val turn = box(moving)?.let { hingeTurn(it, door, d.hinge, d.angle.toFloat()) } ?: return@flatMap emptyList()
            moving.map { it to turn }
        }
        turns.forEach { (part, turn) ->
            // The turn is in the car's space, a part's place in its parent's.
            val parent = tm.getWorldTransform(tm.getInstance(parentOf.getValue(part)), null)
            val back = FloatArray(16)
            if (Matrix.invertM(back, 0, parent, 0)) tm.setTransform(tm.getInstance(part), (Mat(back) * turn * Mat(parent) * rest.getValue(part)).m)
        }
    }

    private fun isIn(part: Int, group: Collection<Int>): Boolean = generateSequence(part) { parentOf[it] }.any { it in group }

    /** The box around these parts and all under them, as they stand now; null if there is nothing to see. */
    private fun box(group: Collection<Int>): FloatArray? {
        val tm = engine.transformManager
        val rm = engine.renderableManager
        val box = FloatArray(6) { if (it < 3) Float.MAX_VALUE else -Float.MAX_VALUE }
        val corner = FloatArray(3)
        parts.filter { rm.hasComponent(it) && isIn(it, group) }.forEach { part ->
            val own = rm.getAxisAlignedBoundingBox(rm.getInstance(part))
            val world = Mat(tm.getWorldTransform(tm.getInstance(part), null))
            for (i in 0..7) {
                world.point(FloatArray(3) { own.center[it] + own.halfExtent[it] * if (i shr it and 1 == 0) -1 else 1 }, 0, corner, 0)
                for (k in 0..2) { box[k] = minOf(box[k], corner[k]); box[k + 3] = maxOf(box[k + 3], corner[k]) }
            }
        }
        return box.takeIf { it[0] <= it[3] }
    }

    /**
     * The part at this place of the view (0 to 1 from the top left), as a place in the model's list of
     * parts: the whole group it belongs to, as far as that can still be this [door]. Null if there is
     * nothing, or only a piece much larger than a door. Without a [door], a lamp: just the piece itself.
     */
    suspend fun partAt(x: Float, y: Float, door: CarDoor?): Int? {
        val size = view.viewport
        val hit = reading {
            suspendCancellableCoroutine<Int> { done ->
                view.pick((x * size.width).toInt(), ((1 - y) * size.height).toInt(), Handler(Looper.getMainLooper())) { done.resume(it.renderable) }
            }
        }
        if (door == null) return parts.indexOf(hit).takeIf { it >= 0 }
        place(emptySet())
        drawn = null
        val car = box(parts.toList()) ?: return null
        fun fits(part: Int) = box(listOf(part))?.let { b ->
            fun share(axis: Int) = (b[axis + 3] - b[axis]) / (car[axis + 3] - car[axis])
            share(2) < 0.5f && (door.lid || share(0) < 0.6f)
        } == true
        if (hit !in parentOf || !fits(hit)) return null
        return parts.indexOf(generateSequence(hit) { part -> parentOf[part]?.takeIf { it in parentOf && fits(it) } }.last())
    }

    /** [setup] with this part added to the door, or taken off if it was there. */
    fun toggle(door: CarDoor, part: Int): ModelSetup {
        val d = setup.doors[door] ?: DoorSetup(hinge = door.usualHinge())
        val has = d.parts.filter { isIn(parts[part], listOf(parts[it])) }.toSet()
        // A group brings its pieces along: they must not turn twice.
        val next = if (has.isNotEmpty()) d.parts - has else d.parts.filterNot { isIn(parts[it], listOf(parts[part])) }.toSet() + part
        return setup.copy(doors = setup.doors + (door to d.copy(parts = next)))
    }

    /** The same for a lamp. */
    fun toggle(light: CarLight, part: Int): ModelSetup {
        val now = setup.lights[light].orEmpty()
        return setup.copy(lights = setup.lights + (light to if (part in now) now - part else now + part))
    }

    /** Filament hands over what it drew only while frames keep coming. */
    private suspend fun <T> reading(block: suspend () -> T): T {
        reading = true
        return try { block() } finally { reading = false }
    }

    /**
     * Saves the current view without its background in [dir] (see [CarLibrary]): with all doors closed,
     * for every way the doors can be open, and what each light changes. False if nothing is visible.
     */
    suspend fun savePictures(dir: File): Boolean = reading {
        val can = setup.opens
        var closed: IntArray? = null
        shine(emptyMap())
        place(emptySet())
        val dark = snapshot()
        for (light in setup.shines) {
            shine(mapOf(light to 1f))
            val lit = snapshot()
            withContext(Dispatchers.Default) { difference(dark, lit)?.let { CarLibrary.writeLight(dir, light, it) } }
        }
        shine(emptyMap())
        for (n in 0 until (1 shl can.size)) {
            val open = can.filterIndexed { i, _ -> n shr i and 1 == 1 }.toSet()
            place(open)
            val image = snapshot()
            val seen = withContext(Dispatchers.Default) {
                val px = image.width
                val own = visibleBox(IntArray(px * px).also { image.getPixels(it, 0, px, 0, 0, px, px) }, px) ?: return@withContext false
                val first = closed ?: own.also { closed = it }
                // An open door makes the picture larger; the car itself stays in the middle.
                val side = if (open.isEmpty()) 0 else maxOf(px / 2 - minOf(own[0], first[0]), maxOf(own[2], first[2]) - px / 2).coerceAtMost(px / 2 - 1)
                val left = if (open.isEmpty()) own[0] else px / 2 - side
                val right = if (open.isEmpty()) own[2] else px / 2 + side
                val top = minOf(own[1], first[1])
                val cut = Bitmap.createBitmap(image, left, top, right - left + 1, maxOf(own[3], first[3]) - top + 1)
                CarLibrary.write(dir, openDoorsBits(open), cut)
                true
            }
            if (!seen) return@reading false
        }
        File(dir, "setup.json").writeText(setup.toJson().toString())
        drawn = null
        true
    }

    /** The model as it stands now, on a see-through square. */
    private suspend fun snapshot(): Bitmap {
        val px = 1024
        val color = Texture.Builder().width(px).height(px).levels(1).format(Texture.InternalFormat.RGBA8)
            .usage(Texture.Usage.COLOR_ATTACHMENT or Texture.Usage.SAMPLEABLE).build(engine)
        val target = RenderTarget.Builder().texture(RenderTarget.AttachmentPoint.COLOR, color).build(engine)
        val screen = view.viewport
        aim()
        view.renderTarget = target
        view.viewport = Viewport(0, 0, px, px)
        renderer.renderStandaloneView(view)
        view.renderTarget = null
        view.viewport = screen

        val pixels = ByteBuffer.allocateDirect(px * px * 4)
        suspendCancellableCoroutine { done ->
            renderer.readPixels(target, 0, 0, px, px, Texture.PixelBufferDescriptor(
                pixels, Texture.Format.RGBA, Texture.Type.UBYTE, 1, 0, 0, 0, Handler(Looper.getMainLooper()),
            ) { done.resume(Unit) })
            engine.flush()
        }
        engine.destroyRenderTarget(target)
        engine.destroyTexture(color)
        pixels.rewind()
        return Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(pixels) }
    }

    companion object {
        private const val GLOW = 1.5f
        private const val MAX_BYTES = 100L * 1024 * 1024

        /**
         * Copies the picked model into the cache as a .glb, and says which file it was. An .obj may
         * come with its .mtl, which holds the colours. Null if there is no model, or it is too large.
         */
        fun import(context: Context, uris: List<Uri>): Pair<File, Uri>? = runCatching {
            val glb = File(context.cacheDir, "vehicle_model.glb")
            val picked = uris.take(4).mapIndexed { i, uri -> File(context.cacheDir, "vehicle_import_$i").also { copy(context, uri, it) } }
            try {
                val starts = picked.map { f -> String(ByteArray(8192).let { b -> b.copyOf(f.inputStream().use { it.read(b) }.coerceAtLeast(0)) }, Charsets.ISO_8859_1) }
                val colours = starts.indexOfFirst { Regex("(?m)^\\s*newmtl\\s").containsMatchIn(it) }
                val at = starts.indices.first { it != colours }
                val file = picked[at]
                if (starts[at].startsWith("glTF")) file.copyTo(glb, overwrite = true)
                else {
                    val model = if (starts[at].startsWith(FBX_MAGIC)) RandomAccessFile(file, "r").use { readFbx(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())) }
                    else file.bufferedReader().use { obj -> readObj(obj, if (colours < 0) emptyMap() else picked[colours].bufferedReader().use(::readMtl)) }
                    glb.outputStream().buffered().use(model::writeGlb)
                }
                glb to uris[at]
            } finally { picked.forEach { it.delete() } }
        }.onFailure { Log.w("CarModel3d", "Model not imported", it) }.getOrNull()

        private fun copy(context: Context, uri: Uri, to: File) = context.contentResolver.openInputStream(uri)!!.use { input ->
            to.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) error("too large")
                    out.write(buffer, 0, n)
                }
            }
        }
    }
}

/** Only what is brighter in [lit], cut like the closed car's picture; null if the light can't be seen from here. */
private fun difference(dark: Bitmap, lit: Bitmap): Bitmap? {
    val px = dark.width
    fun pixels(b: Bitmap) = IntArray(px * px).also { b.getPixels(it, 0, px, 0, 0, px, px) }
    val before = pixels(dark)
    val after = pixels(lit)
    val box = visibleBox(before, px) ?: return null
    var any = false
    for (i in after.indices) {
        val a = after[i]
        val b = before[i]
        if ((0..24 step 8).all { kotlin.math.abs((a ushr it and 255) - (b ushr it and 255)) < 12 }) after[i] = 0 else any = true
    }
    if (!any) return null
    return Bitmap.createBitmap(after, box[1] * px + box[0], px, box[2] - box[0] + 1, box[3] - box[1] + 1, Bitmap.Config.ARGB_8888)
}

private fun openDoorsBits(open: Set<CarDoor>) = open.sumOf { 1 shl it.ordinal }

/** The smallest box (left, top, right, bottom, inclusive) around the pixels that aren't see-through. */
internal fun visibleBox(argb: IntArray, width: Int): IntArray? {
    val box = intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE, -1, -1)
    argb.forEachIndexed { i, c ->
        if (c ushr 24 > 8) {
            val x = i % width
            val y = i / width
            if (x < box[0]) box[0] = x
            if (y < box[1]) box[1] = y
            if (x > box[2]) box[2] = x
            if (y > box[3]) box[3] = y
        }
    }
    return box.takeIf { it[2] >= 0 }
}
