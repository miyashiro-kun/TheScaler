package com.ian.thescaler

import android.graphics.Bitmap
import java.util.stream.IntStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Set by the Cancel button; the engines that are not the ncnn GPU one look at it between pieces of work. */
object Cancel { @Volatile var flag = false }

/** Instant (no AI) styles: Lanczos with an unsharp mask, or the same plus an edge "shock" pass for flat art. */
enum class ClassicStyle { Lanczos, Anime }

/** Blocks are small here so the working buffers stay a few MB even at 4×. */
private const val CBLOCK = 256
/** Rows of the result handled by one parallel job. */
private const val STRIP = 32

private fun lanczos3(x: Float): Float {
    val ax = abs(x)
    if (ax >= 3f) return 0f
    if (ax < 1e-6f) return 1f
    val px = (PI * ax).toFloat()
    return 3f * sin(px) * sin(px / 3f) / (px * px)
}

/** Fills 6 normalised taps for result pixel [d] (scale [f]) at [off] and returns the first source index. */
private fun taps(d: Int, f: Double, w: FloatArray, off: Int): Int {
    val sc = (d + 0.5) / f - 0.5
    val i0 = floor(sc).toInt() - 2
    var sum = 0f
    for (k in 0 until 6) { val v = lanczos3((i0 + k - sc).toFloat()); w[off + k] = v; sum += v }
    if (sum != 0f) for (k in 0 until 6) w[off + k] /= sum
    return i0
}

private fun clamp8(v: Float): Int = if (v <= 0f) 0 else if (v >= 255f) 255 else (v + 0.5f).toInt()

private fun luma(p: Int): Int = (((p shr 16) and 255) * 77 + ((p shr 8) and 255) * 150 + (p and 255) * 29) shr 8

/** Box blur of radius [r] along rows (edges replicated). */
private fun boxH(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
    val n = 2 * r + 1
    IntStream.range(0, h).parallel().forEach { y ->
        val b = y * w
        var sum = 0
        for (k in -r..r) sum += src[b + k.coerceIn(0, w - 1)]
        for (x in 0 until w) {
            dst[b + x] = (sum + n / 2) / n
            sum += src[b + min(w - 1, x + r + 1)] - src[b + max(0, x - r)]
        }
    }
}

/** Box blur of radius [r] along columns (edges replicated). */
private fun boxV(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
    val n = 2 * r + 1
    IntStream.range(0, w).parallel().forEach { x ->
        var sum = 0
        for (k in -r..r) sum += src[k.coerceIn(0, h - 1) * w + x]
        for (y in 0 until h) {
            dst[y * w + x] = (sum + n / 2) / n
            sum += src[min(h - 1, y + r + 1) * w + x] - src[max(0, y - r) * w + x]
        }
    }
}

/** Two box blurs in a row look close to a Gaussian. */
private fun softBlur(a: IntArray, w: Int, h: Int, r: Int): IntArray {
    val t = IntArray(a.size); val b = IntArray(a.size)
    boxH(a, t, w, h, r); boxV(t, b, w, h, r)
    boxH(b, t, w, h, r); boxV(t, b, w, h, r)
    return b
}

/** Smallest ([max] false) or largest ([max] true) value in a (2r+1) square, as two passes. */
private fun extreme(a: IntArray, w: Int, h: Int, r: Int, max: Boolean): IntArray {
    val t = IntArray(a.size); val o = IntArray(a.size)
    IntStream.range(0, h).parallel().forEach { y ->
        val b = y * w
        for (x in 0 until w) {
            var v = a[b + x]
            for (k in -r..r) { val q = a[b + (x + k).coerceIn(0, w - 1)]; if (if (max) q > v else q < v) v = q }
            t[b + x] = v
        }
    }
    IntStream.range(0, h).parallel().forEach { y ->
        for (x in 0 until w) {
            var v = t[y * w + x]
            for (k in -r..r) { val q = t[(y + k).coerceIn(0, h - 1) * w + x]; if (if (max) q > v else q < v) v = q }
            o[y * w + x] = v
        }
    }
    return o
}

/**
 * Sharpens the brightness of [res] (rw × rh packed ARGB) and returns the new colours for its centre
 * (cw × ch pixels starting at [cx0],[cy0]). The radius follows the enlargement: a 4× picture is smooth over
 * several pixels, so a 1-pixel mask would change nothing.
 */
private fun sharpen(res: IntArray, rw: Int, rh: Int, cx0: Int, cy0: Int, cw: Int, ch: Int, r: Int, style: ClassicStyle, sharp: Float): IntArray {
    val n = rw * rh
    val y0 = IntArray(n) { luma(res[it]) }
    val blur = softBlur(y0, rw, rh, r)
    val amount = if (style == ClassicStyle.Anime) 0.9f * sharp else 1.3f * sharp
    // Unsharp mask on brightness; tiny differences (noise) are faded out, real edges get the full amount.
    val ys = IntArray(n) {
        val d = (y0[it] - blur[it]).toFloat()
        val g = if (abs(d) >= 4f) 1f else abs(d) / 4f
        clamp8(y0[it] + amount * g * d)
    }
    val yf = if (style == ClassicStyle.Anime) {
        // Shock filter: a pixel on a soft edge is pulled to the nearer of the darkest / lightest value around it.
        val rs = max(1, (r * 2 + 1) / 3)
        val lo = extreme(ys, rw, rh, rs, false)
        val hi = extreme(ys, rw, rh, rs, true)
        val k = 0.85f * min(1f, 0.35f + 0.65f * sharp)
        IntArray(n) {
            val e = hi[it] - lo[it]
            if (e < 14) ys[it] else {
                val dmin = ys[it] - lo[it]; val dmax = hi[it] - ys[it]
                val target = if (dmin < dmax) lo[it] else hi[it]
                val tt = k * 2f * min(dmin, dmax) / e        // 0 on a clean edge, strongest on a blurred one
                clamp8(ys[it] + tt * (target - ys[it]))
            }
        }
    } else ys
    val out = IntArray(cw * ch)
    IntStream.range(0, ch).parallel().forEach { y ->
        for (x in 0 until cw) {
            val i = (cy0 + y) * rw + cx0 + x
            val c = res[i]
            val d = yf[i] - y0[i]                             // the brightness change, added to every colour
            out[y * cw + x] = (c and (255 shl 24)) or
                (clamp8((((c shr 16) and 255) + d).toFloat()) shl 16) or
                (clamp8((((c shr 8) and 255) + d).toFloat()) shl 8) or
                clamp8(((c and 255) + d).toFloat())
        }
    }
    return out
}

/**
 * Resizes [src] into [out] (already the final size, never smaller than [src]) with Lanczos-3, block by block,
 * then sharpens. Works for any scale factor, uses all cores and does not need a GPU.
 * [alpha]: the image has transparency, which is filtered together with the colours (premultiplied).
 */
internal fun classicUpscale(src: Bitmap, out: Bitmap, style: ClassicStyle, alpha: Boolean, sharp: Float, onProgress: (Int, Int) -> Unit) {
    val w = src.width; val h = src.height
    val ow = out.width; val oh = out.height
    val fx = ow.toDouble() / w
    val fy = oh.toDouble() / h
    val xs = cuts(w, CBLOCK); val ys = cuts(h, CBLOCK)
    val parts = (xs.size - 1) * (ys.size - 1)
    fun edgeX(x: Int) = if (x >= w) ow else Math.round(x * fx).toInt()
    fun edgeY(y: Int) = if (y >= h) oh else Math.round(y * fy).toInt()
    // Sharpening radius in result pixels: about 0.7 × the enlargement (1 to 6).
    val rad = Math.round(max(fx, fy) * 0.7).toInt().coerceIn(1, 6)
    var part = 0
    for (yi in 0 until ys.size - 1) for (xi in 0 until xs.size - 1) {
        part++
        onProgress(part, parts)
        if (Cancel.flag) throw IllegalStateException("cancelled")
        val x0 = xs[xi]; val x1 = xs[xi + 1]; val y0 = ys[yi]; val y1 = ys[yi + 1]
        val ex0 = max(0, x0 - OVERLAP); val ex1 = min(w, x1 + OVERLAP)
        val ey0 = max(0, y0 - OVERLAP); val ey1 = min(h, y1 + OVERLAP)
        val bw = ex1 - ex0; val bh = ey1 - ey0
        val px = IntArray(bw * bh)
        src.getPixels(px, 0, bw, ex0, ey0, bw, bh)

        val dx0 = edgeX(x0); val dx1 = edgeX(x1); val dy0 = edgeY(y0); val dy1 = edgeY(y1)
        if (dx1 <= dx0 || dy1 <= dy0) continue
        // A margin of the sharpening radius on every side that has a neighbour, so the blocks join without seams.
        val m = rad * 2 + 1
        val rx0 = max(0, dx0 - m); val rx1 = min(ow, dx1 + m)
        val ry0 = max(0, dy0 - m); val ry1 = min(oh, dy1 + m)
        val rw = rx1 - rx0; val rh = ry1 - ry0

        val cIdx = IntArray(rw); val cW = FloatArray(rw * 6)
        for (c in 0 until rw) cIdx[c] = taps(rx0 + c, fx, cW, c * 6)

        val res = IntArray(rw * rh)
        val strips = (rh + STRIP - 1) / STRIP
        IntStream.range(0, strips).parallel().forEach { si ->
            if (Cancel.flag) throw IllegalStateException("cancelled")
            val sy0 = ry0 + si * STRIP
            val sy1 = min(ry1, sy0 + STRIP)
            val lo = floor((sy0 + 0.5) / fy - 0.5).toInt() - 2
            val hi = floor((sy1 - 1 + 0.5) / fy - 0.5).toInt() + 3
            val tmp = FloatArray((hi - lo + 1) * rw * 4)
            // Horizontal pass for the source rows this strip needs (premultiplied when there is transparency).
            for (r in lo..hi) {
                val rowBase = (r.coerceIn(ey0, ey1 - 1) - ey0) * bw
                var o = (r - lo) * rw * 4
                for (c in 0 until rw) {
                    var a = 0f; var rd = 0f; var g = 0f; var b = 0f
                    val i0 = cIdx[c]
                    for (k in 0 until 6) {
                        val wg = cW[c * 6 + k]
                        val p = px[rowBase + (i0 + k).coerceIn(ex0, ex1 - 1) - ex0]
                        if (alpha) {
                            val pa = (p ushr 24).toFloat()
                            val m = wg * pa / 255f
                            a += wg * pa
                            rd += ((p shr 16) and 255) * m; g += ((p shr 8) and 255) * m; b += (p and 255) * m
                        } else {
                            rd += ((p shr 16) and 255) * wg; g += ((p shr 8) and 255) * wg; b += (p and 255) * wg
                        }
                    }
                    tmp[o] = rd; tmp[o + 1] = g; tmp[o + 2] = b; tmp[o + 3] = if (alpha) a else 255f
                    o += 4
                }
            }
            // Vertical pass.
            val wy = FloatArray(6)
            for (dy in sy0 until sy1) {
                val i0 = taps(dy, fy, wy, 0)
                var o = (dy - ry0) * rw
                for (c in 0 until rw) {
                    var a = 0f; var rd = 0f; var g = 0f; var b = 0f
                    for (k in 0 until 6) {
                        val t = ((i0 + k - lo) * rw + c) * 4
                        val wg = wy[k]
                        rd += tmp[t] * wg; g += tmp[t + 1] * wg; b += tmp[t + 2] * wg; a += tmp[t + 3] * wg
                    }
                    val ai = clamp8(a)
                    val k = if (alpha) (if (a > 0.5f) 255f / a else 0f) else 1f
                    res[o++] = (ai shl 24) or (clamp8(rd * k) shl 16) or (clamp8(g * k) shl 8) or clamp8(b * k)
                }
            }
        }

        // Sharpen pass over the centre of the region only.
        val cw = dx1 - dx0; val ch = dy1 - dy0
        val outBuf = if (sharp <= 0.01f) IntArray(cw * ch) { res[(dy0 - ry0 + it / cw) * rw + dx0 - rx0 + it % cw] }
                     else sharpen(res, rw, rh, dx0 - rx0, dy0 - ry0, cw, ch, rad, style, sharp)
        out.setPixels(outBuf, 0, cw, dx0, dy0, cw, ch)
    }
}
