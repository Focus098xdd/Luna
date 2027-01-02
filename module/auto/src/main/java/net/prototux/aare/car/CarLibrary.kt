package net.prototux.aare.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import net.prototux.aare.R
import net.prototux.aare.Settings
import org.json.JSONObject

/** The colours of Luna's own car (assets/luna_car.glb, see CAR_MODEL_LICENSE.txt); their [id] is stored in [Settings.carModel]. */
enum class CarPaint(val argb: Long, val picture: Int) {
    WHITE(0xFFF2F2F2, R.drawable.luna_car_white), SILVER(0xFFA4A9AF, R.drawable.luna_car_silver), BLACK(0xFF2A2C30, R.drawable.luna_car_black),
    RED(0xFFC8201C, R.drawable.luna_car_red), BLUE(0xFF1F56C8, R.drawable.luna_car_blue);

    val id get() = "paint-${name.lowercase()}"

    companion object {
        fun of(id: String) = entries.firstOrNull { it.id == id } ?: WHITE
    }
}

/**
 * The cars the user added, from 3D models or photos: a folder each, with the picture, the name and
 * the .glb (if any) to turn it again later, how it was set up, and pictures with its doors open. The chosen one's picture is copied to [CarPhoto], which
 * every car layout shows. Does file work: call off the main thread.
 */
internal object CarLibrary {
    class Car(val id: String, val name: String, val model: File?, val setup: ModelSetup)

    private fun root(context: Context) = File(context.filesDir, "cars")
    private fun folder(context: Context, id: String) = File(root(context), id)

    /** An empty folder for the pictures of a new view; [add] or [setView] takes it over. */
    fun newView(context: Context) = File(context.cacheDir, "car_view").also { it.deleteRecursively(); it.mkdirs() }

    /** Writes the picture for these [open] doors ([openDoors]); 0 is the car's normal picture. */
    fun write(view: File, open: Int, picture: Bitmap) {
        @Suppress("DEPRECATION") // WEBP_LOSSY needs Android 11; this is the same below quality 100
        val format = if (open == 0) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.WEBP
        File(view, if (open == 0) "picture.png" else "open-$open.webp").outputStream().use { check(picture.compress(format, 90, it)) }
    }

    /** What a light changes in the car's normal picture; it lies exactly over that. */
    fun writeLight(view: File, light: CarLight, picture: Bitmap) {
        @Suppress("DEPRECATION")
        File(view, lightFile(light)).outputStream().use { check(picture.compress(Bitmap.CompressFormat.WEBP, 90, it)) }
    }

    private fun lightFile(light: CarLight) = "light-${light.name}.webp"

    /** Newest first. */
    fun list(context: Context): List<Car> {
        val dirs = root(context).listFiles { f -> File(f, "picture.png").exists() }.orEmpty()
        // A picture from before the library.
        if (dirs.isEmpty() && Settings(context).carModel.isEmpty()) CarPhoto.load(context)?.let { old ->
            return listOfNotNull(add(context, "", newView(context).also { write(it, 0, old) }, null))
        }
        return dirs.sortedByDescending { it.name }.map { d ->
            Car(d.name, runCatching { File(d, "name").readText() }.getOrDefault(""), File(d, "model.glb").takeIf { it.exists() }, setup(d))
        }
    }

    private fun setup(dir: File) = runCatching { ModelSetup.of(JSONObject(File(dir, "setup.json").readText())) }.getOrDefault(ModelSetup())

    fun picture(context: Context, id: String): Bitmap? = BitmapFactory.decodeFile(File(folder(context, id), "picture.png").path)

    /** A 3D model to show live. [byName]: its doors and lights are found by their names; [paint]: Luna's own car in this colour. */
    class Model(val file: File, val setup: ModelSetup, val byName: Boolean = false, val paint: CarPaint? = null)

    /** The chosen car in 3D; null if it is a photo. */
    fun chosenModel(context: Context): Model? {
        val id = Settings(context).carModel
        if (isPaint(id)) return ownCar(context, CarPaint.of(id))
        val dir = folder(context, id)
        return File(dir, "model.glb").takeIf { it.exists() }?.let { Model(it, setup(dir)) }
    }

    /** Luna's own car. */
    fun ownCar(context: Context, paint: CarPaint = CarPaint.WHITE): Model? = runCatching { Model(ownModel(context), OWN_VIEW, byName = true, paint) }.getOrNull()

    private fun isPaint(id: String) = id.isEmpty() || id.startsWith("paint-")

    /** Behind and beside it, a little above: the brake lights and turn signals are in sight. */
    private val OWN_VIEW = ModelSetup(yaw = 205f, pitch = 22f)

    /** Luna's own car as a file: the 3D engine reads no assets. Copied again when an update brings another. */
    @Synchronized
    private fun ownModel(context: Context): File {
        val bytes = context.assets.open("luna_car.glb").use { it.readBytes() }
        val file = File(context.noBackupFilesDir, "luna_car.glb")
        if (file.length() != bytes.size.toLong()) {
            val part = File(file.path + ".part").also { it.writeBytes(bytes) }
            check(part.renameTo(file))
        }
        return file
    }

    /** A picture of the car, and what to lay over it for each light. */
    class Picture(val image: Bitmap, val lights: Map<CarLight, Bitmap> = emptyMap())

    /**
     * The chosen car's picture with the doors open that the car reports as open.
     * shortcut: no lights in the pictures with an open door; the live model shows both.
     */
    fun shown(context: Context, doors: CarData.Doors?): Picture? {
        val id = Settings(context).carModel
        if (isPaint(id)) return Picture(BitmapFactory.decodeResource(context.resources, CarPaint.of(id).picture))
        val dir = folder(context, id)
        val open = if (doors?.anyOpen == true) openDoors(doors, setup(dir).opens) else 0
        if (open != 0) BitmapFactory.decodeFile(File(dir, "open-$open.webp").path)?.let { return Picture(it) }
        val image = CarPhoto.load(context) ?: return null
        return Picture(image, CarLight.entries.mapNotNull { l -> BitmapFactory.decodeFile(File(dir, lightFile(l)).path)?.let { l to it } }.toMap())
    }

    /** Adds a car and chooses it. [model] is copied. Null if it can't be stored. */
    fun add(context: Context, name: String, view: File, model: File?): Car? {
        val id = System.currentTimeMillis().toString()
        val dir = folder(context, id)
        return runCatching {
            dir.mkdirs()
            File(dir, "name").writeText(name)
            val glb = model?.copyTo(File(dir, "model.glb"))
            setView(context, id, view)
            Car(id, name, glb, setup(dir))
        }.onFailure { dir.deleteRecursively() }.getOrNull()
    }

    /** New pictures of the same car. */
    fun setView(context: Context, id: String, view: File) {
        val dir = folder(context, id)
        dir.listFiles { f -> f.name.startsWith("open-") || f.name.startsWith("light-") }.orEmpty().forEach { it.delete() }
        view.listFiles().orEmpty().forEach { it.copyTo(File(dir, it.name), overwrite = true) }
        view.deleteRecursively()
        choose(context, id)
    }

    /** Shows a car of the library, or for a [CarPaint] id Luna's own. The picture goes last: screens read everything again then. */
    fun choose(context: Context, id: String) {
        val picture = File(folder(context, id), "picture.png")
        Settings(context).carModel = id
        if (id.startsWith("paint-") || !picture.exists()) CarPhoto.delete(context) else CarPhoto.use(context, picture)
    }

    fun delete(context: Context, id: String) {
        folder(context, id).deleteRecursively()
        if (Settings(context).carModel == id) choose(context, CarPaint.WHITE.id)
    }
}
