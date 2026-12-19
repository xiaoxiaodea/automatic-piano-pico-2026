package com.example.automatic_piano_pico.presentation.fullspace.saloon.bake

import com.example.automatic_piano_pico.presentation.fullspace.saloon.PropSpec
import com.example.automatic_piano_pico.presentation.fullspace.saloon.V3
import java.io.DataInputStream
import java.io.InputStream

/** The original furniture scans share UVs across repeated faces and instances.
 * Cycles unwraps them per placement. The vertices stay local to the original
 * prop so the rocking chair can still rotate around its original runners.
 */
internal object FurnitureBake {
    const val LAYOUT_ASSET = "${SaloonBake.ASSET_DIR}/furniture.bin"
    const val TEXTURE_ASSET = "${SaloonBake.ASSET_DIR}/furniture.png"
    private const val MAGIC = 0x53465231 // SFR1
    class Mesh(val xyz: FloatArray, val uv: FloatArray, val indices: IntArray)

    fun read(input: InputStream, props: List<PropSpec>): Map<PropSpec, Mesh> {
        val data = DataInputStream(input.buffered())
        require(data.readInt() == MAGIC)
        val count = data.readInt()
        require(count in 1..props.size)
        val result = mutableMapOf<PropSpec, Mesh>()
        repeat(count) {
            val prop = props[data.readInt()]
            require(prop !in result && data.readUTF() == prop.asset)
            val position = V3(data.readFloat(), data.readFloat(), data.readFloat())
            require(position == prop.position && data.readFloat() == prop.yawDegrees && data.readFloat() == prop.scale) {
                "The placement of ${prop.asset} changed since the furniture bake"
            }
            val nv = data.readInt()
            val ni = data.readInt()
            require(nv in 3..65535 && ni in 3..393210 && ni % 3 == 0)
            val xyz = FloatArray(nv * 3)
            val uv = FloatArray(nv * 2)
            for (v in 0 until nv) {
                for (i in 0..2) xyz[v * 3 + i] = data.readFloat()
                uv[v * 2] = data.readFloat()
                uv[v * 2 + 1] = data.readFloat()
            }
            val indices = IntArray(ni) { data.readInt() }
            require(indices.all { it in 0 until nv })
            result[prop] = Mesh(xyz, uv, indices)
        }
        require(data.read() == -1)
        return result
    }
}
