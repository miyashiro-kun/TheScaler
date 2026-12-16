package com.ian.thescaler

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** Current app language ("en", "id", "jv"). Compose state: reading it inside a composable re-renders on change. */
object I18n {
    var lang by mutableStateOf("en")
    val languages = listOf("en" to "English", "id" to "Bahasa Indonesia", "jv" to "Basa Jawa")

    fun systemDefault(): String = when (Locale.getDefault().language) {
        "in", "id" -> "id"
        "jv" -> "jv"
        else -> "en"
    }
}

/** Translate an English UI string. Use %s / %d placeholders with args; English text is the key and the fallback. */
fun t(key: String, vararg args: Any): String {
    val s = TR[I18n.lang]?.get(key) ?: key
    return if (args.isEmpty()) s else String.format(Locale.ROOT, s, *args)
}

// English -> translation. Missing key falls back to English.
private val ID = mapOf(
    "Change photo" to "Ganti foto", "Change name" to "Ganti nama", "Reset profile" to "Reset profil",
    "Display name" to "Nama tampilan", "Leave empty to restore \"%s\"" to "Kosongkan untuk mengembalikan \"%s\"",
    "Save" to "Simpan", "Cancel" to "Batal", "Couldn't use that image" to "Gambar tidak bisa dipakai",
    "Profile photo" to "Foto profil", "Selected" to "Dipilih",
    "Make your photos\nsharper" to "Bikin fotomu\nlebih tajam", "Choose photos" to "Pilih foto",
    "JPG, PNG or WEBP. Pick several for a batch." to "JPG, PNG atau WEBP. Pilih beberapa untuk proses massal.",
    "Model: %s" to "Model: %s", "Models" to "Model", "Recent projects" to "Proyek terbaru", "See all" to "Lihat semua",
    "Nothing upscaled yet. Tap + to start." to "Belum ada yang di-upscale. Ketuk + untuk mulai.",
    "History" to "Riwayat", "%d upscaled image" to "%d gambar di-upscale", "%d upscaled images" to "%d gambar di-upscale",
    "No upscaled images yet. Tap + to choose photos." to "Belum ada gambar hasil upscale. Ketuk + untuk memilih foto.",
    "Settings" to "Pengaturan", "Models and performance" to "Model dan performa",
    "Custom model" to "Model kustom", "Custom model, %d×" to "Model kustom, %d×", "Delete model" to "Hapus model",
    "Import custom model (.param + .bin)" to "Impor model kustom (.param + .bin)",
    "For models that are not 4×, put x2 or 2x in the file name. %s" to "Untuk model selain 4×, tulis x2 atau 2x pada nama file. %s",
    "Performance" to "Performa", "Tile size: %d" to "Ukuran tile: %d",
    "Lower values use less memory but are slower." to "Nilai lebih kecil memakai lebih sedikit memori tapi lebih lambat.",
    "TTA mode" to "Mode TTA", "Better quality, about 8× slower" to "Kualitas lebih baik, sekitar 8× lebih lambat",
    "Output" to "Hasil", "Default scale" to "Skala bawaan", "4× (best)" to "4× (terbaik)", "Default format" to "Format bawaan",
    "Quality: %d%%" to "Kualitas: %d%%", "Language" to "Bahasa", "Choose the app language" to "Pilih bahasa aplikasi",
    "About" to "Tentang", "The Scaler %s" to "The Scaler %s",
    "Unofficial port based on Upscayl (AGPL-3.0). Engine: upscayl-ncnn, Real-ESRGAN and ncnn." to
        "Port tidak resmi berbasis Upscayl (AGPL-3.0). Mesin: upscayl-ncnn, Real-ESRGAN dan ncnn.",
    "Source code" to "Kode sumber", "Theme" to "Tema", "Make it yours" to "Sesuaikan sesukamu", "Mode" to "Mode",
    "System" to "Sistem", "Light" to "Terang", "Dark" to "Gelap", "Accent color" to "Warna aksen", "Hue" to "Rona", "Intensity" to "Intensitas",
    "Material You colors" to "Warna Material You", "Use your wallpaper colors (Android 12+)" to "Pakai warna wallpaper (Android 12+)",
    "Look" to "Tampilan", "Card transparency" to "Transparansi kartu", "Gradient background" to "Latar gradien",
    "Turn off for a plain background" to "Matikan untuk latar polos", "Reset theme" to "Reset tema",
    "%d images" to "%d gambar", "Edit" to "Edit", "Reset" to "Reset", "Selected image" to "Gambar terpilih",
    "Scale factor" to "Faktor skala", "Result: %d × %d" to "Hasil: %d × %d", "Model" to "Model",
    "Upscale now" to "Upscale sekarang", "Result ready" to "Hasil siap", "Share" to "Bagikan",
    "Drag the line to compare" to "Geser garis untuk membandingkan", "Resolution upgrade" to "Peningkatan resolusi",
    "Format and quality" to "Format dan kualitas", "PNG (lossless)" to "PNG (tanpa kompresi)",
    "Saved" to "Tersimpan", "Save to gallery" to "Simpan ke galeri",
    "Upscaled" to "Hasil upscale", "Original" to "Asli", "Before" to "Sebelum", "After" to "Sesudah",
    "Unknown" to "Tidak diketahui", "Resolution" to "Resolusi", "File name" to "Nama file", "Location" to "Lokasi",
    "Size" to "Ukuran", "Format" to "Format", "Delete" to "Hapus", "Back" to "Kembali",
    "Original not available for this image" to "Gambar asli tidak tersedia untuk gambar ini",
    "Delete this image?" to "Hapus gambar ini?",
    "It will be removed from your gallery and can't be restored." to "Gambar akan dihapus dari galeri dan tidak bisa dikembalikan.",
    "Home" to "Beranda", "Cancelled" to "Dibatalkan",
    "New build available" to "Build baru tersedia", "Build %d is available. You have build %d." to "Build %d telah dirilis. Kamu memakai build %d.",
    "Downloading… %d%%" to "Mengunduh… %d%%", "Download and install" to "Unduh dan pasang", "Ignore" to "Abaikan",
    "Download failed. Check your connection." to "Unduhan gagal. Periksa koneksi internet.",
    "Allow installs from this app, then tap Download and install again." to "Izinkan aplikasi ini memasang aplikasi, lalu ketuk Unduh dan pasang lagi.", "Something went wrong" to "Terjadi kesalahan", "Model removed" to "Model dihapus",
    "Model imported" to "Model diimpor", "Pick both the .param and .bin files" to "Pilih file .param dan .bin sekaligus",
    "Upscaling %d of %d… keep the app open" to "Meng-upscale %d dari %d… biarkan aplikasi tetap terbuka",
    "Saved %d images to Pictures/TheScaler" to "%d gambar disimpan ke Pictures/TheScaler",
    "Saved to Pictures/TheScaler" to "Disimpan ke Pictures/TheScaler",
    "Upscaling failed. A Vulkan GPU is required, or try a smaller tile size." to
        "Upscale gagal. Dibutuhkan GPU Vulkan, atau coba ukuran tile yang lebih kecil.",
    "General photos" to "Foto umum", "Fast and light" to "Cepat dan ringan", "Art and illustration" to "Seni dan ilustrasi",
    "Maximum detail" to "Detail maksimal", "Natural textures" to "Tekstur alami", "Crisp edges" to "Tepi tajam", "Balanced" to "Seimbang",
    "Updates" to "Pembaruan",
    "Update" to "Pembaruan",
    "Check for updates" to "Periksa pembaruan",
    "Checking for updates…" to "Memeriksa pembaruan…",
    "You have the latest build." to "Kamu sudah memakai build terbaru.",
    "Couldn't check for updates. Check your connection." to "Gagal memeriksa pembaruan. Periksa koneksi internet.",
    "Build %d is available." to "Build %d tersedia.",
    "Installed build: %d" to "Build terpasang: %d",
    "Download" to "Unduh",
    "Pause" to "Jeda",
    "Resume" to "Lanjutkan",
    "Install" to "Pasang",
    "Paused" to "Dijeda",
    "Ready to install" to "Siap dipasang",
    "You can close this window. Follow the download in Settings." to "Jendela ini boleh ditutup. Pantau unduhan di Pengaturan.",
    "Retrying with a smaller tile (%d)…" to "Mengulang dengan tile lebih kecil (%d)…",
    "Output size" to "Ukuran hasil", "Scale" to "Skala", "Width" to "Lebar", "Longest side" to "Sisi terpanjang",
    "Size in pixels" to "Ukuran dalam piksel", "Limited to 4× the size of the image." to "Dibatasi maksimal 4× ukuran gambar.",
    "Finish the current job first" to "Selesaikan proses yang sedang berjalan dulu",
)

private val JV = mapOf(
    "Change photo" to "Ganti foto", "Change name" to "Ganti jeneng", "Reset profile" to "Reset profil",
    "Display name" to "Jeneng tampilan", "Leave empty to restore \"%s\"" to "Kosongna kanggo mbalekake \"%s\"",
    "Save" to "Simpen", "Cancel" to "Batal", "Couldn't use that image" to "Gambare ora bisa dienggo",
    "Profile photo" to "Foto profil", "Selected" to "Dipilih",
    "Make your photos\nsharper" to "Gawe fotomu\nluwih landhep", "Choose photos" to "Pilih foto",
    "JPG, PNG or WEBP. Pick several for a batch." to "JPG, PNG utawa WEBP. Pilih akeh kanggo diproses bebarengan.",
    "Model: %s" to "Model: %s", "Models" to "Model", "Recent projects" to "Proyek anyar", "See all" to "Deleng kabeh",
    "Nothing upscaled yet. Tap + to start." to "Durung ana sing di-upscale. Pencet + kanggo miwiti.",
    "History" to "Riwayat", "%d upscaled image" to "%d gambar wis di-upscale", "%d upscaled images" to "%d gambar wis di-upscale",
    "No upscaled images yet. Tap + to choose photos." to "Durung ana gambar asil upscale. Pencet + kanggo milih foto.",
    "Settings" to "Pengaturan", "Models and performance" to "Model lan kinerja",
    "Custom model" to "Model kustom", "Custom model, %d×" to "Model kustom, %d×", "Delete model" to "Busak model",
    "Import custom model (.param + .bin)" to "Impor model kustom (.param + .bin)",
    "For models that are not 4×, put x2 or 2x in the file name. %s" to "Kanggo model sing udu 4×, tulisen x2 utawa 2x ing jeneng file. %s",
    "Performance" to "Kinerja", "Tile size: %d" to "Ukuran tile: %d",
    "Lower values use less memory but are slower." to "Nilai sing luwih cilik nganggo memori luwih sithik nanging luwih alon.",
    "TTA mode" to "Mode TTA", "Better quality, about 8× slower" to "Kualitas luwih apik, kira-kira 8× luwih alon",
    "Output" to "Asil", "Default scale" to "Skala bawaan", "4× (best)" to "4× (paling apik)", "Default format" to "Format bawaan",
    "Quality: %d%%" to "Kualitas: %d%%", "Language" to "Basa", "Choose the app language" to "Pilih basa aplikasi",
    "About" to "Babagan", "The Scaler %s" to "The Scaler %s",
    "Unofficial port based on Upscayl (AGPL-3.0). Engine: upscayl-ncnn, Real-ESRGAN and ncnn." to
        "Port ora resmi adhedhasar Upscayl (AGPL-3.0). Mesin: upscayl-ncnn, Real-ESRGAN lan ncnn.",
    "Source code" to "Kode sumber", "Theme" to "Tema", "Make it yours" to "Sesuaikan karepmu", "Mode" to "Mode",
    "System" to "Sistem", "Light" to "Padhang", "Dark" to "Peteng", "Accent color" to "Warna aksen", "Hue" to "Rona", "Intensity" to "Intensitas",
    "Material You colors" to "Warna Material You", "Use your wallpaper colors (Android 12+)" to "Nganggo warna wallpaper (Android 12+)",
    "Look" to "Tampilan", "Card transparency" to "Transparansi kertu", "Gradient background" to "Latar gradien",
    "Turn off for a plain background" to "Pateni kanggo latar polos", "Reset theme" to "Reset tema",
    "%d images" to "%d gambar", "Edit" to "Edit", "Reset" to "Reset", "Selected image" to "Gambar sing dipilih",
    "Scale factor" to "Faktor skala", "Result: %d × %d" to "Asil: %d × %d", "Model" to "Model",
    "Upscale now" to "Upscale saiki", "Result ready" to "Asil wis siap", "Share" to "Bagekake",
    "Drag the line to compare" to "Geser garis kanggo mbandhingake", "Resolution upgrade" to "Paningkatan resolusi",
    "Format and quality" to "Format lan kualitas", "PNG (lossless)" to "PNG (tanpa kompresi)",
    "Saved" to "Wis disimpen", "Save to gallery" to "Simpen menyang galeri",
    "Upscaled" to "Asil upscale", "Original" to "Asli", "Before" to "Sadurunge", "After" to "Sawise",
    "Unknown" to "Ora dingerteni", "Resolution" to "Resolusi", "File name" to "Jeneng file", "Location" to "Lokasi",
    "Size" to "Ukuran", "Format" to "Format", "Delete" to "Busak", "Back" to "Bali",
    "Original not available for this image" to "Gambar asli ora kasedhiya kanggo gambar iki",
    "Delete this image?" to "Busak gambar iki?",
    "It will be removed from your gallery and can't be restored." to "Bakal dibusak saka galeri lan ora bisa dibalekake.",
    "Home" to "Ngarep", "Cancelled" to "Dibatalake",
    "New build available" to "Build anyar kasedhiya", "Build %d is available. You have build %d." to "Build %d wis dirilis. Sampeyan nganggo build %d.",
    "Downloading… %d%%" to "Lagi ngundhuh… %d%%", "Download and install" to "Undhuh lan pasang", "Ignore" to "Abaikan",
    "Download failed. Check your connection." to "Undhuhan gagal. Priksa sambungan internet.",
    "Allow installs from this app, then tap Download and install again." to "Wenehi ijin aplikasi iki masang aplikasi, banjur pencet Undhuh lan pasang maneh.", "Something went wrong" to "Ana masalah", "Model removed" to "Model dibusak",
    "Model imported" to "Model wis diimpor", "Pick both the .param and .bin files" to "Pilih file .param lan .bin bebarengan",
    "Upscaling %d of %d… keep the app open" to "Lagi upscale %d saka %d… aplikasi aja ditutup",
    "Saved %d images to Pictures/TheScaler" to "%d gambar disimpen menyang Pictures/TheScaler",
    "Saved to Pictures/TheScaler" to "Disimpen menyang Pictures/TheScaler",
    "Upscaling failed. A Vulkan GPU is required, or try a smaller tile size." to
        "Upscale gagal. Butuh GPU Vulkan, utawa coba ukuran tile sing luwih cilik.",
    "General photos" to "Foto umum", "Fast and light" to "Cepet lan entheng", "Art and illustration" to "Seni lan ilustrasi",
    "Maximum detail" to "Detail maksimal", "Natural textures" to "Tekstur alami", "Crisp edges" to "Pinggir landhep", "Balanced" to "Imbang",
    "Updates" to "Nganyari",
    "Update" to "Nganyari",
    "Check for updates" to "Priksa pembaruan",
    "Checking for updates…" to "Lagi mriksa pembaruan…",
    "You have the latest build." to "Sampeyan wis nganggo build paling anyar.",
    "Couldn't check for updates. Check your connection." to "Gagal mriksa pembaruan. Priksa sambungan internet.",
    "Build %d is available." to "Build %d kasedhiya.",
    "Installed build: %d" to "Build sing kepasang: %d",
    "Download" to "Undhuh",
    "Pause" to "Setop sedhela",
    "Resume" to "Terusake",
    "Install" to "Pasang",
    "Paused" to "Disetop sedhela",
    "Ready to install" to "Siap dipasang",
    "You can close this window. Follow the download in Settings." to "Jendela iki oleh ditutup. Tulungi undhuhan ing Pengaturan.",
    "Retrying with a smaller tile (%d)…" to "Nyoba maneh nganggo tile sing luwih cilik (%d)…",
    "Output size" to "Ukuran asil", "Scale" to "Skala", "Width" to "Jembar", "Longest side" to "Sisi paling dawa",
    "Size in pixels" to "Ukuran ing piksel", "Limited to 4× the size of the image." to "Diwatesi paling akeh 4× ukuran gambar.",
    "Finish the current job first" to "Rampungke proses sing lagi mlaku dhisik",
)

private val TR = mapOf("id" to ID, "jv" to JV)
