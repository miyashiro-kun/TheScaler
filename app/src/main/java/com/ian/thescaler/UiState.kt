package com.ian.thescaler

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

val LocalUiState = staticCompositionLocalOf<UiState> { error("UiState not provided") }

/**
 * State that must survive the activity being recreated. Android 12+ does that when the wallpaper changes
 * (new Material You colours), which would otherwise close the preview and swallow the result toast.
 */
class UiState : ViewModel() {
    var tab by mutableIntStateOf(0)
    var open by mutableStateOf<Item?>(null)
    var updateChecked = false

    /** Scroll positions live here so a page that gets rebuilt comes back exactly where it was. */
    val homeScroll = ScrollState(0)
    val modelScroll = ScrollState(0)
    val settingsScroll = ScrollState(0)
    val themeScroll = ScrollState(0)
    val historyGrid = LazyStaggeredGridState()

    var wallpaperPhase by mutableStateOf<FeedbackPhase?>(null)
    var wallpaperWhere by mutableStateOf("")
        private set

    fun applyWallpaper(c: Context, uri: Uri, flag: Int, where: String) {
        wallpaperWhere = where
        wallpaperPhase = FeedbackPhase.Loading
        viewModelScope.launch {
            val t0 = System.currentTimeMillis()
            val ok = withContext(Dispatchers.IO) { setWallpaper(c.applicationContext, uri, flag) }
            // Keeps the spinner up while the system applies its new colours.
            val rest = 1500 - (System.currentTimeMillis() - t0)
            if (rest > 0) delay(rest)
            wallpaperPhase = if (ok) FeedbackPhase.Success else FeedbackPhase.Failure
        }
    }
}
