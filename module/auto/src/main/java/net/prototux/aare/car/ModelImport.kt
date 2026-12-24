package net.prototux.aare.car

import java.io.BufferedReader
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.StringTokenizer
import java.util.zip.Inflater
import kotlin.math.pow
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns simple .obj and .fbx files into .glb, the one format the 3D viewer reads. Parts keep their
 * names and places, so a door is still a door.
 * shortcut: colours only, no texture pictures, bones or animation; export a .glb for those.
 */
internal class Model(val nodes: List<Node>, val materials: List<Material>) {
    /** [parent] is an index in [nodes], or -1. [matrix] is column by column, like OpenGL's. */
    class Node(val name: String, val parent: Int, val matrix: FloatArray?, val pieces: List<Piece>)

    /** Triangles of one material: three corners each, x y z per corner. */
    class Piece(val material: Int, val positions: FloatArray, val normals: FloatArray)
    class Material(val name: String, val red: Float, val green: Float, val blue: Float, val alpha: Float)
}

private const val MAX_TRIANGLES = 1_500_000

/** What a file doesn't say about a material, its name often does. */
private fun material(name: String, rgb: FloatArray?, alpha: Float): Model.Material {
    val glass = Regex("glass|window|windshield|windscreen", RegexOption.IGNORE_CASE).containsMatchIn(name)
    val dark = rgb == null && Regex("tire|tyre|rubber", RegexOption.IGNORE_CASE).containsMatchIn(name)
    val c = rgb ?: FloatArray(3) { if (glass || dark) 0.08f else 0.8f }
    return Model.Material(name, c[0].coerceIn(0f, 1f), c[1].coerceIn(0f, 1f), c[2].coerceIn(0f, 1f), if (glass && alpha >= 1f) 0.6f else alpha.coerceIn(0.05f, 1f))
}

private class Floats {
    var data = FloatArray(1024)
    var size = 0
    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = v
    }
    fun trimmed() = data.copyOf(size)
}

private class PieceBuilder {
    val positions = Floats()
    val normals = Floats()

    /** A flat normal stands in when the file has none ([n] null). */
    fun triangle(p: FloatArray, n: FloatArray?) {
        require(positions.size / 9 < MAX_TRIANGLES) { "too many triangles" }
        p.forEach(positions::add)
        if (n != null) return n.forEach(normals::add)
        val ax = p[3] - p[0]; val ay = p[4] - p[1]; val az = p[5] - p[2]
        val bx = p[6] - p[0]; val by = p[7] - p[1]; val bz = p[8] - p[2]
        val x = ay * bz - az * by; val y = az * bx - ax * bz; val z = ax * by - ay * bx
        val length = sqrt(x * x + y * y + z * z)
        repeat(3) { if (length > 0f) { normals.add(x / length); normals.add(y / length); normals.add(z / length) } else { normals.add(0f); normals.add(1f); normals.add(0f) } }
    }

    fun build(material: Int) = Model.Piece(material, positions.trimmed(), normals.trimmed())
}

// ---------------------------------------------------------------- .obj

/** The colours in an .mtl file, by material name. */
internal fun readMtl(reader: BufferedReader): Map<String, Model.Material> {
    val rgb = LinkedHashMap<String, FloatArray?>()
    val alpha = HashMap<String, Float>()
    var name = ""
    reader.forEachLine { line ->
        val t = line.trim().split(Regex("\\s+"))
        when (t[0]) {
            "newmtl" -> { name = t.drop(1).joinToString(" "); rgb[name] = null }
            "Kd" -> if (t.size >= 4) rgb[name] = FloatArray(3) { t[it + 1].toFloatOrNull() ?: 0.8f }
            "d" -> t.last().toFloatOrNull()?.let { alpha[name] = it }
            "Tr" -> t.last().toFloatOrNull()?.let { alpha[name] = 1 - it }
        }
    }
    return rgb.mapValues { (n, c) -> material(n, c, alpha[n] ?: 1f) }
}

internal fun readObj(reader: BufferedReader, colours: Map<String, Model.Material> = emptyMap()): Model {
    val v = Floats()
    val vn = Floats()
    val parts = LinkedHashMap<String, LinkedHashMap<String, PieceBuilder>>()
    var part = "model"
    var paint = ""
    var piece: PieceBuilder? = null
    val face = ArrayList<IntArray>()
    // Counted from 1, or from the end when negative.
    fun index(text: String, count: Int): Int = text.toInt().let { if (it < 0) count + it else it - 1 }.also { require(it in 0 until count) { "no such corner" } }
    reader.forEachLine { line ->
        val t = StringTokenizer(line)
        if (!t.hasMoreTokens()) return@forEachLine
        when (t.nextToken()) {
            "v" -> repeat(3) { v.add(t.nextToken().toFloat()) }
            "vn" -> repeat(3) { vn.add(t.nextToken().toFloat()) }
            "o", "g" -> { part = if (t.hasMoreTokens()) t.nextToken("").trim() else "model"; piece = null }
            "usemtl" -> { paint = if (t.hasMoreTokens()) t.nextToken("").trim() else ""; piece = null }
            "f" -> {
                face.clear()
                while (t.hasMoreTokens()) {
                    val corner = t.nextToken().split('/')
                    face += intArrayOf(index(corner[0], v.size / 3), corner.getOrNull(2)?.ifEmpty { null }?.let { index(it, vn.size / 3) } ?: -1)
                }
                val out = piece ?: parts.getOrPut(part) { LinkedHashMap() }.getOrPut(paint) { PieceBuilder() }.also { piece = it }
                fan(face.size) { a, b, c ->
                    val corners = arrayOf(face[a], face[b], face[c])
                    out.triangle(
                        FloatArray(9) { v.data[corners[it / 3][0] * 3 + it % 3] },
                        if (corners.any { it[1] < 0 }) null else FloatArray(9) { vn.data[corners[it / 3][1] * 3 + it % 3] },
                    )
                }
            }
        }
    }
    require(parts.isNotEmpty()) { "no faces" }
    val names = parts.values.flatMap { it.keys }.distinct()
    return Model(
        parts.map { (name, pieces) -> Model.Node(name, -1, null, pieces.map { (m, p) -> p.build(names.indexOf(m)) }) },
        names.map { colours[it] ?: material(it, null, 1f) },
    )
}

/** A polygon as triangles. shortcut: wrong for dented polygons, which exporters rarely write. */
private inline fun fan(corners: Int, triangle: (Int, Int, Int) -> Unit) {
    for (i in 1 until corners - 1) triangle(0, i, i + 1)
}

// ---------------------------------------------------------------- .fbx (binary)

private class FbxNode(val name: String, val values: List<Any>, val children: List<FbxNode>) {
    fun child(name: String) = children.firstOrNull { it.name == name }
    fun text(i: Int) = (values.getOrNull(i) as? String).orEmpty()

    /** A row of Properties70: its numbers. */
    fun property(name: String): FloatArray? = child("Properties70")?.children?.firstOrNull { it.text(0) == name }
        ?.values?.drop(4)?.mapNotNull { (it as? Number)?.toFloat() }?.takeIf { it.isNotEmpty() }?.toFloatArray()
}

/** Large or unused here; skipped to save memory. */
private val FBX_SKIP = setOf("Video", "Texture", "Deformer", "Pose", "AnimationStack", "AnimationLayer", "AnimationCurve", "AnimationCurveNode",
    "LayerElementUV", "LayerElementTangent", "LayerElementBinormal", "LayerElementColor", "LayerElementSmoothing", "Edges", "Takes", "Definitions", "Shape")

private class FbxReader(private val b: ByteBuffer) {
    private val wide: Boolean

    init {
        b.order(ByteOrder.LITTLE_ENDIAN)
        wide = b.getInt(23) >= 7500
        b.position(27)
    }

    private fun size(): Int = (if (wide) b.long else b.int.toLong() and 0xFFFFFFFFL).also { require(it in 0..b.limit()) { "bad size" } }.toInt()
    private fun bytes(n: Int): ByteArray { require(n in 0..b.remaining()) { "bad length" }; return ByteArray(n).also { b.get(it) } }

    fun all(): List<FbxNode> = nodes(b.limit(), 0)

    private fun nodes(end: Int, depth: Int): List<FbxNode> {
        require(depth < 32) { "too deep" }
        val list = ArrayList<FbxNode>()
        while (b.position() < end) {
            val start = b.position()
            val nodeEnd = size()
            val count = size()
            val valuesLength = size()
            val name = String(bytes(b.get().toInt() and 0xFF), Charsets.UTF_8)
            if (nodeEnd == 0) break // the empty record that closes a list
            require(nodeEnd in start + 1..end) { "bad node" }
            if (name !in FBX_SKIP) {
                val valuesEnd = b.position() + valuesLength
                require(valuesEnd <= nodeEnd) { "bad node" }
                val values = List(count) { value() }
                b.position(valuesEnd)
                list += FbxNode(name, values, if (valuesEnd < nodeEnd) nodes(nodeEnd, depth + 1) else emptyList())
            }
            b.position(nodeEnd)
        }
        return list
    }

    private fun value(): Any = when (val type = b.get().toInt().toChar()) {
        'Y' -> b.short.toInt()
        'C', 'B' -> b.get().toInt()
        'I' -> b.int
        'F' -> b.float
        'D' -> b.double
        'L' -> b.long
        'S', 'R' -> String(bytes(b.int), Charsets.UTF_8)
        'f', 'd', 'l', 'i', 'b' -> array(type)
        else -> error("unknown value $type")
    }

    private fun array(type: Char): Any {
        val n = b.int
        val packed = b.int == 1
        val stored = bytes(b.int)
        val width = when (type) { 'd', 'l' -> 8; 'b' -> 1; else -> 4 }
        require(n in 0..MAX_TRIANGLES * 9) { "too large" }
        val raw = if (!packed) stored else ByteArray(n * width).also { out ->
            val inflater = Inflater()
            inflater.setInput(stored)
            var done = 0
            while (done < out.size) { val k = inflater.inflate(out, done, out.size - done); require(k > 0) { "bad data" }; done += k }
            inflater.end()
        }
        val data = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        return when (type) {
            'f' -> FloatArray(n) { data.float }
            'd' -> FloatArray(n) { data.double.toFloat() }
            'i' -> IntArray(n) { data.int }
            'l' -> IntArray(n) { data.long.toInt() }
            else -> IntArray(n) { data.get().toInt() }
        }
    }
}

internal const val FBX_MAGIC = "Kaydara FBX Binary"

internal fun readFbx(bytes: ByteBuffer): Model {
    val top = FbxReader(bytes).all()
    val objects = top.first { it.name == "Objects" }.children
    fun id(n: FbxNode) = (n.values[0] as Number).toLong()
    val geometries = objects.filter { it.name == "Geometry" }.associateBy(::id)
    val models = objects.filter { it.name == "Model" }
    val index = models.withIndex().associate { (i, m) -> id(m) to i }
    val paints = objects.filter { it.name == "Material" }
    val paintIndex = paints.withIndex().associate { (i, m) -> id(m) to i }
    // What hangs under what; a model's materials are numbered in this order.
    val links = top.firstOrNull { it.name == "Connections" }?.children.orEmpty().filter { it.text(0) == "OO" }
        .map { (it.values[1] as Number).toLong() to (it.values[2] as Number).toLong() }
    val parent = IntArray(models.size) { -1 }
    links.forEach { (child, to) -> index[child]?.let { c -> index[to]?.let { parent[c] = it } } }
    parent.indices.forEach { i -> var p = i; var steps = 0; while (p >= 0) { p = parent[p]; require(steps++ <= models.size) { "goes in a circle" } } }

    val nodes = models.mapIndexed { i, m ->
        val mine = links.filter { it.second == id(m) }.map { it.first }
        val offset = Mat.move(m.property("GeometricTranslation")) * Mat.turn(m.property("GeometricRotation")) * Mat.size(m.property("GeometricScaling"))
        val pieces = mine.mapNotNull(geometries::get).flatMap { fbxPieces(it, mine.mapNotNull(paintIndex::get), paints.size, offset) }
        Model.Node(m.text(1).substringBefore('\u0000'), parent[i], fbxPlace(m).m, pieces)
    }.toMutableList()
    // Some programs count up along z: lay the car down.
    if (top.firstOrNull { it.name == "GlobalSettings" }?.property("UpAxis")?.first() == 2f) {
        val flat = Mat.turn(floatArrayOf(-90f, 0f, 0f))
        nodes.forEachIndexed { i, n -> if (n.parent < 0) nodes[i] = Model.Node(n.name, -1, (flat * Mat(n.matrix!!)).m, n.pieces) }
    }
    require(nodes.any { it.pieces.isNotEmpty() }) { "no meshes" }
    return Model(nodes, paints.map { p ->
        material(p.text(1).substringBefore('\u0000'), (p.property("DiffuseColor") ?: p.property("Diffuse"))?.takeIf { it.size >= 3 }, p.property("Opacity")?.first() ?: 1f)
    } + material("", null, 1f))
}

/** Where a model sits in its parent. shortcut: turns in x, y, z order only, which nearly every file uses. */
private fun fbxPlace(m: FbxNode): Mat {
    val pivot = m.property("RotationPivot")
    val sizePivot = m.property("ScalingPivot")
    fun back(v: FloatArray?) = v?.let { FloatArray(it.size) { i -> -it[i] } }
    return Mat.move(m.property("Lcl Translation")) * Mat.move(m.property("RotationOffset")) * Mat.move(pivot) *
        Mat.turn(m.property("PreRotation")) * Mat.turn(m.property("Lcl Rotation")) * Mat.turn(m.property("PostRotation")).turnedBack() * Mat.move(back(pivot)) *
        Mat.move(m.property("ScalingOffset")) * Mat.move(sizePivot) * Mat.size(m.property("Lcl Scaling")) * Mat.move(back(sizePivot))
}

private fun fbxPieces(g: FbxNode, paints: List<Int>, noPaint: Int, offset: Mat): List<Model.Piece> {
    val points = g.child("Vertices")?.values?.firstOrNull() as? FloatArray ?: return emptyList()
    val corners = g.child("PolygonVertexIndex")?.values?.firstOrNull() as? IntArray ?: return emptyList()
    fun mapping(layer: FbxNode?) = layer?.child("MappingInformationType")?.text(0).orEmpty()
    val normalLayer = g.child("LayerElementNormal")
    val normals = normalLayer?.child("Normals")?.values?.firstOrNull() as? FloatArray
    val normalIndex = normalLayer?.child("NormalsIndex")?.values?.firstOrNull() as? IntArray
    val perPoint = mapping(normalLayer).let { it == "ByVertice" || it == "ByVertex" }
    val usable = normals != null && (perPoint || mapping(normalLayer) == "ByPolygonVertex")
    val materialLayer = g.child("LayerElementMaterial")
    val slots = materialLayer?.child("Materials")?.values?.firstOrNull() as? IntArray
    val perFace = mapping(materialLayer) == "ByPolygon"

    val out = LinkedHashMap<Int, PieceBuilder>()
    var start = 0
    var polygon = 0
    corners.forEachIndexed { at, corner ->
        if (corner >= 0) return@forEachIndexed // a polygon's last corner is stored as -(n + 1)
        val slot = slots?.getOrNull(if (perFace) polygon else 0) ?: 0
        val piece = out.getOrPut(paints.getOrNull(slot) ?: noPaint) { PieceBuilder() }
        fan(at - start + 1) { a, b, c ->
            val places = intArrayOf(start + a, start + b, start + c)
            fun point(place: Int) = corners[place].let { if (it < 0) -it - 1 else it }
            val p = FloatArray(9)
            val n = if (usable) FloatArray(9) else null
            for (k in 0..2) {
                offset.point(points, point(places[k]) * 3, p, k * 3)
                if (n != null) {
                    val i = (if (perPoint) point(places[k]) else places[k]).let { normalIndex?.get(it) ?: it }
                    offset.direction(normals!!, i * 3, n, k * 3)
                }
            }
            piece.triangle(p, n)
        }
        start = at + 1
        polygon++
    }
    return out.map { (m, p) -> p.build(m) }
}

// ---------------------------------------------------------------- .glb

internal fun Model.writeGlb(out: OutputStream) {
    val views = JSONArray()
    val accessors = JSONArray()
    val meshes = JSONArray()
    val arrays = ArrayList<FloatArray>()
    var length = 0L
    fun accessor(data: FloatArray, bounds: Boolean): Int {
        views.put(JSONObject().put("buffer", 0).put("byteOffset", length).put("byteLength", data.size * 4L))
        accessors.put(JSONObject().put("bufferView", arrays.size).put("componentType", 5126).put("count", data.size / 3).put("type", "VEC3").apply {
            if (bounds) {
                val low = FloatArray(3) { Float.MAX_VALUE }
                val high = FloatArray(3) { -Float.MAX_VALUE }
                data.forEachIndexed { i, x -> require(x.isFinite()) { "bad number" }; low[i % 3] = minOf(low[i % 3], x); high[i % 3] = maxOf(high[i % 3], x) }
                put("min", JSONArray(low.map { it.toDouble() })).put("max", JSONArray(high.map { it.toDouble() }))
            }
        })
        arrays += data
        length += data.size * 4L
        return arrays.size - 1
    }
    val json = JSONArray(nodes.mapIndexed { i, n ->
        JSONObject().put("name", n.name).apply {
            n.matrix?.let { put("matrix", JSONArray(it.map { x -> x.toDouble() })) }
            nodes.indices.filter { nodes[it].parent == i }.takeIf { it.isNotEmpty() }?.let { put("children", JSONArray(it)) }
            val pieces = n.pieces.filter { it.positions.isNotEmpty() }
            if (pieces.isNotEmpty()) {
                put("mesh", meshes.length())
                meshes.put(JSONObject().put("primitives", JSONArray(pieces.map { p ->
                    JSONObject().put("material", p.material).put("attributes", JSONObject().put("POSITION", accessor(p.positions, true)).put("NORMAL", accessor(p.normals, false)))
                })))
            }
        }
    })
    require(length < Int.MAX_VALUE) { "too large" }
    fun linear(c: Float) = c.toDouble().pow(2.2)
    val text = JSONObject()
        .put("asset", JSONObject().put("version", "2.0"))
        .put("scene", 0).put("scenes", JSONArray().put(JSONObject().put("nodes", JSONArray(nodes.indices.filter { nodes[it].parent < 0 }))))
        .put("nodes", json).put("meshes", meshes).put("accessors", accessors).put("bufferViews", views)
        .put("buffers", JSONArray().put(JSONObject().put("byteLength", length)))
        .put("materials", JSONArray(materials.map { m ->
            JSONObject().put("name", m.name).put("doubleSided", true).put("alphaMode", if (m.alpha < 1f) "BLEND" else "OPAQUE").put("pbrMetallicRoughness", JSONObject()
                .put("baseColorFactor", JSONArray(listOf(linear(m.red), linear(m.green), linear(m.blue), m.alpha.toDouble()))).put("metallicFactor", 0.0).put("roughnessFactor", 0.4))
        })).toString().toByteArray()
    val pad = (4 - text.size % 4) % 4
    val head = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
    head.putInt(0x46546C67).putInt(2).putInt((28 + text.size + pad + length).toInt()).putInt(text.size + pad).putInt(0x4E4F534A)
    out.write(head.array())
    out.write(text)
    repeat(pad) { out.write(' '.code) }
    out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(length.toInt()).putInt(0x004E4942).array())
    val chunk = ByteBuffer.allocate(64 * 1024).order(ByteOrder.LITTLE_ENDIAN)
    arrays.forEach { a ->
        var i = 0
        while (i < a.size) {
            chunk.clear()
            while (chunk.hasRemaining() && i < a.size) chunk.putFloat(a[i++])
            out.write(chunk.array(), 0, chunk.position())
        }
    }
}
