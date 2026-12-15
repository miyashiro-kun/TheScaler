package com.ian.thescaler

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File

fun profileFile(c: Context) = File(c.filesDir, "profile.png")

/** Crops the picked image to a centred square (max 384 px) and stores it privately. */
fun saveProfileImage(c: Context, uri: Uri): Boolean = runCatching {
    val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val m = minOf(info.size.width, info.size.height)
        if (m > 384) {
            val s = 384f / m
            d.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
        }
    }
    val side = minOf(bmp.width, bmp.height)
    val square = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
    profileFile(c).outputStream().use { check(square.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    true
}.getOrDefault(false)

fun deleteProfileImage(c: Context) { profileFile(c).delete() }
