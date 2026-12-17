package com.ian.thescaler

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

const val DEFAULT_PROFILE_NAME = "The Scaler"

/** Hues of the old preset accents, so an existing choice carries over to the slider. */
private val LEGACY_HUES = floatArrayOf(247f, 217f, 331f, 171f, 17f, 215f)

/** Persistent settings. Every value is Compose state, so the UI updates instantly. */
class Prefs(c: Context) {
    private val sp = c.getSharedPreferences("thescaler_prefs", Context.MODE_PRIVATE)

    // Theme
    var mode by mutableIntStateOf(sp.getInt("mode", 1))            // 0 system, 1 light, 2 dark
        private set
    var hue by mutableFloatStateOf(sp.getFloat("hue", LEGACY_HUES[sp.getInt("accent", 0).coerceIn(0, LEGACY_HUES.lastIndex)]))
        private set                                                // accent hue 0..360
    var sat by mutableFloatStateOf(sp.getFloat("sat", 0.58f))      // accent intensity 0.2..1
        private set
    var dynamic by mutableStateOf(sp.getBoolean("dynamic", false)) // Material You (Android 12+)
        private set
    var glass by mutableFloatStateOf(sp.getFloat("glass", 0.5f))   // card transparency 0..1
        private set
    var gradient by mutableStateOf(sp.getBoolean("gradient", true))
        private set

    // Engine
    var tile by mutableFloatStateOf(sp.getFloat("tile", 100f))
        private set
    var tta by mutableStateOf(sp.getBoolean("tta", false))
    var sharp by mutableFloatStateOf(sp.getFloat("sharp", 1f))      // sharpening of the instant modes, 0..2
        private set

    // Output defaults
    var outScale by mutableIntStateOf(sp.getInt("outScale", 4))
        private set
    var format by mutableStateOf(sp.getString("format", "PNG") ?: "PNG")
        private set
    var quality by mutableFloatStateOf(sp.getFloat("quality", 90f))
        private set
    var modelId by mutableStateOf(sp.getString("modelId", "") ?: "")
        private set
    var targetMode by mutableIntStateOf(sp.getInt("targetMode", T_SCALE))   // 0 scale, 1 width, 2 longest side
        private set
    var targetPx by mutableIntStateOf(sp.getInt("targetPx", 1920))
        private set

    // Profile (home header)
    var profileName by mutableStateOf(sp.getString("profileName", DEFAULT_PROFILE_NAME) ?: DEFAULT_PROFILE_NAME)
        private set
    var profileHasImage by mutableStateOf(sp.getBoolean("profileHasImage", false))
        private set
    var profileRev by mutableIntStateOf(sp.getInt("profileRev", 0))    // bump to reload the photo
        private set

    // Language: "en", "id" or "jv". First launch follows the phone language.
    var lang by mutableStateOf(sp.getString("lang", null) ?: I18n.systemDefault())
        private set
    init { I18n.lang = lang }
    fun updateLang(v: String) { lang = v; I18n.lang = v; sp.edit().putString("lang", v).apply() }

    // Tab transition, stored by enum name
    var pageFx by mutableStateOf(PageFx.entries.firstOrNull { it.name == sp.getString("pageFx", null) } ?: PageFx.LIQUID)
        private set
    fun updatePageFx(v: PageFx) { pageFx = v; sp.edit().putString("pageFx", v.name).apply() }

    // Update prompt: build number the user chose to ignore
    var ignoredBuild by mutableIntStateOf(sp.getInt("ignoredBuild", 0))
        private set
    fun updateIgnoredBuild(v: Int) { ignoredBuild = v; sp.edit().putInt("ignoredBuild", v).apply() }

    fun updateProfileName(v: String) {
        val n = v.trim().ifEmpty { DEFAULT_PROFILE_NAME }
        profileName = n; sp.edit().putString("profileName", n).apply()
    }
    fun updateProfileImage(has: Boolean) {
        profileHasImage = has; profileRev += 1
        sp.edit().putBoolean("profileHasImage", has).putInt("profileRev", profileRev).apply()
    }

    fun updateMode(v: Int) { mode = v; sp.edit().putInt("mode", v).apply() }
    fun updateHue(v: Float) { hue = v; sp.edit().putFloat("hue", v).apply() }
    fun updateSat(v: Float) { sat = v; sp.edit().putFloat("sat", v).apply() }
    fun updateDynamic(v: Boolean) { dynamic = v; sp.edit().putBoolean("dynamic", v).apply() }
    fun updateGlass(v: Float) { glass = v; sp.edit().putFloat("glass", v).apply() }
    fun updateGradient(v: Boolean) { gradient = v; sp.edit().putBoolean("gradient", v).apply() }
    fun updateTile(v: Float) { tile = v; sp.edit().putFloat("tile", v).apply() }
    fun updateSharp(v: Float) { sharp = v; sp.edit().putFloat("sharp", v).apply() }
    fun updateTta(v: Boolean) { tta = v; sp.edit().putBoolean("tta", v).apply() }
    fun updateOutScale(v: Int) { outScale = v; sp.edit().putInt("outScale", v).apply() }
    fun updateFormat(v: String) { format = v; sp.edit().putString("format", v).apply() }
    fun updateQuality(v: Float) { quality = v; sp.edit().putFloat("quality", v).apply() }
    fun updateModelId(v: String) { modelId = v; sp.edit().putString("modelId", v).apply() }
    fun updateTargetMode(v: Int) { targetMode = v.coerceIn(T_SCALE, T_LONG); sp.edit().putInt("targetMode", targetMode).apply() }
    fun updateTargetPx(v: Int) { targetPx = v.coerceIn(16, 16384); sp.edit().putInt("targetPx", targetPx).apply() }

    fun resetTheme() {
        updateMode(1); updateHue(247f); updateSat(0.58f); updateDynamic(false); updateGlass(0.5f); updateGradient(true)
    }
}
