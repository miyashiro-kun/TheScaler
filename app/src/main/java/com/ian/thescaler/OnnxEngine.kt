package com.ian.thescaler

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.min

/**
 * Runs a custom .onnx super-resolution model (input 1×3×H×W, RGB 0..1; output the same, larger) on the CPU
 * with ONNX Runtime, in tiles. Works without a Vulkan GPU. Every call must happen while holding [nativeLock].
 */
object OnnxEngine {
    private var key = ""
    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var inName = ""
    private var fixedH = -1
    private var fixedW = -1

    private const val PAD = 8

    fun acquire(c: Context, m: Model) {
        EngineCache.releaseNative()                       // the GPU engine and this one never stay loaded together
        val f = File(File(c.filesDir, "custom"), "${m.id}.onnx")
        val k = f.path + "|" + f.lastModified()
        if (session != null && k == key) return
        release()
        val e = OrtEnvironment.getEnvironment()
        fun options(xnn: Boolean) = OrtSession.SessionOptions().also { o ->
            o.setIntraOpNumThreads(min(4, Runtime.getRuntime().availableProcessors()))
            o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            if (xnn) o.addXnnpack(mapOf("intra_op_num_threads" to min(4, Runtime.getRuntime().availableProcessors()).toString()))
        }
        // XNNPACK is faster on ARM CPUs; when it is not usable the plain CPU provider takes over.
        val s = runCatching { e.createSession(f.path, options(true)) }.getOrElse { e.createSession(f.path, options(false)) }
        env = e; session = s
        inName = s.inputNames.first()
        val shape = (s.inputInfo[inName]!!.info as TensorInfo).shape
        fixedH = shape.getOrNull(2)?.toInt() ?: -1
        fixedW = shape.getOrNull(3)?.toInt() ?: -1
        key = k
    }

    fun release() {
        runCatching { session?.close() }
        session = null; key = ""
    }

    private fun to8(v: Float): Int = if (v <= 0f) 0 else if (v >= 1f) 255 else (v * 255f + 0.5f).toInt()

    /** Upscales [block] and returns the bigger bitmap (the scale is read from the model's output). */
    fun run(block: Bitmap, tile: Int): Bitmap {
        val s = checkNotNull(session)
        val e = checkNotNull(env)
        val bw = block.width; val bh = block.height
        val px = IntArray(bw * bh)
        block.getPixels(px, 0, bw, 0, 0, bw, bh)
        val t8 = (tile.coerceIn(64, 256) / 8) * 8
        val tw = if (fixedW > 0) fixedW else t8
        val th = if (fixedH > 0) fixedH else t8
        val stepW = tw - 2 * PAD; val stepH = th - 2 * PAD
        check(stepW > 0 && stepH > 0) { "ONNX model input is too small" }
        var big: Bitmap? = null
        var ty = 0
        while (ty < bh) {
            var tx = 0
            while (tx < bw) {
                if (Cancel.flag) { big?.recycle(); throw IllegalStateException("cancelled") }
                val plane = th * tw
                val input = FloatArray(3 * plane)
                for (y in 0 until th) {
                    val sy = (ty - PAD + y).coerceIn(0, bh - 1)
                    for (x in 0 until tw) {
                        val p = px[sy * bw + (tx - PAD + x).coerceIn(0, bw - 1)]
                        val i = y * tw + x
                        input[i] = ((p shr 16) and 255) / 255f
                        input[plane + i] = ((p shr 8) and 255) / 255f
                        input[2 * plane + i] = (p and 255) / 255f
                    }
                }
                OnnxTensor.createTensor(e, FloatBuffer.wrap(input), longArrayOf(1, 3, th.toLong(), tw.toLong())).use { t ->
                    s.run(mapOf(inName to t)).use { res ->
                        val out = res[0] as OnnxTensor
                        val shp = out.info.shape
                        val oh = shp[2].toInt(); val ow = shp[3].toInt()
                        val sc = ow / tw
                        check(sc >= 1 && oh == th * sc) { "ONNX model output size is not a whole multiple of its input" }
                        val dst = big ?: Bitmap.createBitmap(bw * sc, bh * sc, Bitmap.Config.ARGB_8888).also { big = it }
                        check(dst.width == bw * sc) { "ONNX model changed its scale" }
                        val fb = out.floatBuffer
                        val cw = min(stepW, bw - tx); val chh = min(stepH, bh - ty)
                        val line = IntArray(cw * sc)
                        val oPlane = oh * ow
                        for (yy in 0 until chh * sc) {
                            val rowBase = (PAD * sc + yy) * ow + PAD * sc
                            for (xx in 0 until cw * sc) {
                                val i = rowBase + xx
                                line[xx] = (255 shl 24) or (to8(fb.get(i)) shl 16) or (to8(fb.get(oPlane + i)) shl 8) or to8(fb.get(2 * oPlane + i))
                            }
                            dst.setPixels(line, 0, cw * sc, tx * sc, ty * sc + yy, cw * sc, 1)
                        }
                    }
                }
                tx += stepW
            }
            ty += stepH
        }
        return checkNotNull(big)
    }
}
