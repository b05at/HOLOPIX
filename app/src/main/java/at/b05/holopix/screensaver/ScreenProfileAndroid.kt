package at.b05.holopix.screensaver

/** Ganze Bildschirmfläche (inkl. Bereich der Systemleisten – der Bildschirmschoner läuft im Vollbild). */
@Suppress("DEPRECATION")
fun ScreenProfile.Companion.of(context: android.content.Context): ScreenProfile {
    val dm = context.resources.displayMetrics
    val wm = context.getSystemService(android.view.WindowManager::class.java)
    var w = dm.widthPixels; var h = dm.heightPixels
    try {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val b = wm.maximumWindowMetrics.bounds; w = b.width(); h = b.height()
        } else {
            val real = android.util.DisplayMetrics(); wm.defaultDisplay.getRealMetrics(real); w = real.widthPixels; h = real.heightPixels
        }
    } catch (e: Exception) { }
    return ScreenProfile(w, h, dm.density)
}
