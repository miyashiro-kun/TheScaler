package com.ian.thescaler

/** One-tap combinations of model, tile size and TTA. [tile] is null when the preset keeps the user's own value. */
class Preset(val id: String, val label: String, val desc: String, val modelId: String, val tta: Boolean, val tile: Int? = null)

val PRESETS = listOf(
    Preset("photo", "Photo", "General photos", "upscayl-standard-4x", false, 100),
    Preset("fast", "Fast", "Fast and light", "upscayl-lite-4x", false, 200),
    Preset("art", "Art", "Art and illustration", "digital-art-4x", false, 100),
    Preset("natural", "Natural", "Natural textures", "remacri-4x", false, 100),
    Preset("instant", "Instant", "No AI: instant, adds no new detail", "classic-lanczos", false, null),
    Preset("max", "Max quality", "Best quality, much slower", "high-fidelity-4x", true, 100),
)

/** The preset that matches the current settings exactly, or null when the user mixed their own. */
fun activePreset(modelId: String, tta: Boolean, tile: Int): Preset? =
    PRESETS.firstOrNull { it.modelId == modelId && it.tta == tta && (it.tile == null || it.tile == tile) }
