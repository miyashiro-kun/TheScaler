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

/** Instant (no AI) styles: plain Lanczos with a light sharpen, or Lanczos with an edge "shock" pass for flat art. */
enum class ClassicStyle { Lanczos, Anime }

/** Blocks are small here so the working buffers stay a few MB even at 4×. */
private const val CBLOCK = 512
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

/**
 * Resizes [src] into [out] (already the final size, never smaller than [src]) with Lanczos-3, block by block,
 * then sharpens. Works for any scale factor, uses all cores and does not need a GPU.
 * [alpha]: the image has transparency, which is filtered together with the colours (premultiplied).
 */
internal fun classicUpscale(src: Bitmap, out: Bitmap, style: ClassicStyle, alpha: Boolean, onProgress: (Int, Int) -> Unit) {
    val w = src.width; val h = src.height
    val ow = out.width; val oh = out.height
    val fx = ow.toDouble() / w
    val fy = oh.toDouble() / h
    val xs = cuts(w, CBLOCK); val ys = cuts(h, CBLOCK)
    val parts = (xs.size - 1) * (ys.size - 1)
    fun edgeX(x: Int) = if (x >= w) ow else Math.round(x * fx).toInt()
    fun edgeY(y: Int) = if (y >= h) oh else Math.round(y * fy).toInt()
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
        // One extra result pixel on every side that has a neighbour: the sharpen pass looks at 3 × 3.
        val rx0 = max(0, dx0 - 1); val rx1 = min(ow, dx1 + 1)
        val ry0 = max(0, dy0 - 1); val ry1 = min(oh, dy1 + 1)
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
        val outBuf = IntArray(cw * ch)
        IntStream.range(0, ch).parallel().forEach { y ->
            val cy = dy0 + y - ry0
            val ym = max(0, cy - 1); val yp = min(rh - 1, cy + 1)
            for (x in 0 until cw) {
                val cx = dx0 + x - rx0
                val xm = max(0, cx - 1); val xp = min(rw - 1, cx + 1)
                val c = res[cy * rw + cx]
                if (style == ClassicStyle.Lanczos) {
                    var sr = 0; var sg = 0; var sb = 0
                    for (yy in ym..yp) for (xx in xm..xp) {
                        val p = res[yy * rw + xx]
                        sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255
                    }
                    val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
                    // Unsharp mask: add back 60% of what a 3 × 3 blur removes.
                    val nr = clamp8(r + 0.6f * (r - sr / 9f)); val ng = clamp8(g + 0.6f * (g - sg / 9f)); val nb = clamp8(b + 0.6f * (b - sb / 9f))
                    outBuf[y * cw + x] = (c and (255 shl 24)) or (nr shl 16) or (ng shl 8) or nb
                } else {
                    // Shock filter: a pixel on a soft edge is pulled towards the nearer of the darkest and lightest neighbour.
                    val lc = luma(c)
                    var lmin = 255; var lmax = 0; var pmin = c; var pmax = c
                    for (yy in ym..yp) for (xx in xm..xp) {
                        val p = res[yy * rw + xx]
                        val l = luma(p)
                        if (l < lmin) { lmin = l; pmin = p }
                        if (l > lmax) { lmax = l; pmax = p }
                    }
                    val e = lmax - lmin
                    if (e < 12) { outBuf[y * cw + x] = c } else {
                        val dmin = lc - lmin; val dmax = lmax - lc
                        val target = if (dmin < dmax) pmin else pmax
                        val tt = 0.7f * 2f * min(dmin, dmax) / e       // 0 on a clean edge, up to 0.7 on a blurred one
                        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
                        val nr = clamp8(r + tt * (((target shr 16) and 255) - r))
                        val ng = clamp8(g + tt * (((target shr 8) and 255) - g))
                        val nb = clamp8(b + tt * ((target and 255) - b))
                        outBuf[y * cw + x] = (c and (255 shl 24)) or (nr shl 16) or (ng shl 8) or nb
                    }
                }
            }
        }
        out.setPixels(outBuf, 0, cw, dx0, dy0, cw, ch)
    }
}
