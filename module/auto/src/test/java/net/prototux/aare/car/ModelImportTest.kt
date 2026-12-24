package net.prototux.aare.car

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelImportTest {
    @Test fun objKeepsPartsAndColours() {
        val colours = readMtl("newmtl red\nKd 1 0 0\nnewmtl window\nKd 0 0 0\n".reader().buffered())
        val m = readObj("""
            v 0 0 0
            v 1 0 0
            v 1 1 0
            v 0 1 0
            vn 0 0 1
            o body
            usemtl red
            f 1//1 2//1 3//1 4//1
            g door left
            usemtl window
            f -4 -3 -2
        """.trimIndent().reader().buffered(), colours)
        assertEquals(listOf("body", "door left"), m.nodes.map { it.name })
        assertEquals(18, m.nodes[0].pieces[0].positions.size) // the square became two triangles
        assertArrayEquals(floatArrayOf(0f, 0f, 1f), m.nodes[1].pieces[0].normals.copyOf(3), 0f) // worked out: the file gave none
        assertEquals(1f, m.materials[0].red)
        assertTrue(m.materials[1].alpha < 1f)
        assertThrows(IllegalArgumentException::class.java) { readObj("v 0 0 0\nf 1 2 3".reader().buffered()) }
    }

    @Test fun glbIsWellFormed() {
        val out = ByteArrayOutputStream()
        Model(listOf(
            Model.Node("a", -1, null, emptyList()),
            Model.Node("b", 0, null, listOf(Model.Piece(0, FloatArray(9) { it.toFloat() }, FloatArray(9)))),
        ), listOf(Model.Material("m", 1f, 0f, 0f, 1f))).writeGlb(out)
        val b = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(out.size(), b.getInt(8))
        val length = b.getInt(12)
        assertEquals(0, length % 4)
        val json = JSONObject(String(out.toByteArray(), 20, length))
        assertEquals(1, json.getJSONArray("nodes").getJSONObject(0).getJSONArray("children").getInt(0))
        assertEquals(72, b.getInt(20 + length))
        assertEquals(8f, b.getFloat(28 + length + 32))
    }

    @Test fun fbxReadsPlacesPolygonsAndMaterials() {
        for (version in listOf(7400, 7500)) for (packed in listOf(false, true)) {
            val m = readFbx(ByteBuffer.wrap(Fbx(version, packed).file()))
            assertEquals(listOf("Car", "Door"), m.nodes.map { it.name })
            assertEquals(0, m.nodes[1].parent)
            assertEquals(5f, m.nodes[1].matrix!![12])
            val piece = m.nodes[1].pieces.single()
            assertEquals(18, piece.positions.size)
            assertEquals(1f, m.materials[piece.material].blue)
        }
        val broken = Fbx(7400, false).file()
        assertThrows(Exception::class.java) { readFbx(ByteBuffer.wrap(broken.copyOf(broken.size / 2))) }
    }

    /** Writes a small binary .fbx: a door with one square, in a car. */
    private class Fbx(val version: Int, val packed: Boolean) {
        private fun ints(vararg v: Int) = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { b -> v.forEach(b::putInt) }.array()
        private fun size(v: Int) = if (version >= 7500) ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v.toLong()).array() else ints(v)
        private fun value(v: Any): ByteArray = when (v) {
            is Int -> byteArrayOf('I'.code.toByte()) + ints(v)
            is Long -> byteArrayOf('L'.code.toByte()) + ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()
            is Double -> byteArrayOf('D'.code.toByte()) + ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(v).array()
            is String -> byteArrayOf('S'.code.toByte()) + ints(v.toByteArray().size) + v.toByteArray()
            is DoubleArray -> array('d', v.size, ByteBuffer.allocate(v.size * 8).order(ByteOrder.LITTLE_ENDIAN).also { b -> v.forEach(b::putDouble) }.array())
            is IntArray -> array('i', v.size, ints(*v))
            else -> error("")
        }
        private fun array(type: Char, n: Int, raw: ByteArray): ByteArray {
            val data = if (!packed) raw else ByteArray(1000).let { out -> Deflater().run { setInput(raw); finish(); out.copyOf(deflate(out)) } }
            return byteArrayOf(type.code.toByte()) + ints(n, if (packed) 1 else 0, data.size) + data
        }
        private inner class Node(val name: String, vararg val values: Any, val children: List<Node> = emptyList()) {
            fun bytes(at: Int): ByteArray {
                val v = values.fold(ByteArray(0)) { a, x -> a + value(x) }
                val headSize = size(0).size * 3 + 1 + name.length
                var inside = ByteArray(0)
                children.forEach { inside += it.bytes(at + headSize + v.size + inside.size) }
                if (children.isNotEmpty()) inside += ByteArray(size(0).size * 3 + 1)
                return size(at + headSize + v.size + inside.size) + size(values.size) + size(v.size) + byteArrayOf(name.length.toByte()) + name.toByteArray() + v + inside
            }
        }
        fun file(): ByteArray {
            val place = Node("Properties70", children = listOf(Node("P", "Lcl Translation", "", "", "A", 5.0, 0.0, 0.0)))
            val blue = Node("Properties70", children = listOf(Node("P", "DiffuseColor", "Color", "", "A", 0.0, 0.0, 1.0)))
            val top = listOf(
                Node("Objects", children = listOf(
                    Node("Geometry", 1L, "g\u0000\u0001Geometry", "Mesh", children = listOf(
                        Node("Vertices", doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 1.0, 1.0, 0.0, 0.0, 1.0, 0.0)), Node("PolygonVertexIndex", intArrayOf(0, 1, 2, -4)))),
                    Node("Model", 2L, "Car\u0000\u0001Model", "Null"), Node("Model", 3L, "Door\u0000\u0001Model", "Mesh", children = listOf(place)),
                    Node("Material", 4L, "paint\u0000\u0001Material", "", children = listOf(blue)))),
                Node("Connections", children = listOf(Node("C", "OO", 2L, 0L), Node("C", "OO", 3L, 2L), Node("C", "OO", 1L, 3L), Node("C", "OO", 4L, 3L))),
            )
            var out = (FBX_MAGIC + "  \u0000").toByteArray() + byteArrayOf(0x1A, 0) + ints(version)
            top.forEach { out += it.bytes(out.size) }
            return out + ByteArray(size(0).size * 3 + 1)
        }
    }
}
