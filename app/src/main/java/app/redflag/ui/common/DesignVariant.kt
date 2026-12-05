package app.redflag.ui.common

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.StyleRes
import app.redflag.R
import com.google.android.material.color.MaterialColors

/**
 * Debug: the design proposals (Settings > Debug > Design). Each one is a full theme generated from its design branch
 * (`Design01.Theme.Conscience`, ...): the screens reach its colors, shapes and fonts through the `rf_*` theme attributes.
 */
enum class DesignVariant(val key: String, val label: String?, @StyleRes val theme: Int, @StyleRes val interstitialTheme: Int) {
    ORIGINAL("original", null, R.style.Theme_Conscience, R.style.Theme_Conscience_Interstitial),
    CLAY("d01", "Clay", R.style.Design01_Theme_Conscience, R.style.Design01_Theme_Conscience_Interstitial),
    FJORD("d02", "Fjord", R.style.Design02_Theme_Conscience, R.style.Design02_Theme_Conscience_Interstitial),
    EDITORIAL_RED("d03", "Editorial Red", R.style.Design03_Theme_Conscience, R.style.Design03_Theme_Conscience_Interstitial),
    SAGE("d04", "Sage", R.style.Design04_Theme_Conscience, R.style.Design04_Theme_Conscience_Interstitial),
    INK_MONO("d05", "Ink Mono", R.style.Design05_Theme_Conscience, R.style.Design05_Theme_Conscience_Interstitial),
    DUSK("d06", "Dusk", R.style.Design06_Theme_Conscience, R.style.Design06_Theme_Conscience_Interstitial),
    OCEAN_GLASS("d07", "Ocean Glass", R.style.Design07_Theme_Conscience, R.style.Design07_Theme_Conscience_Interstitial),
    SUNRISE("d08", "Sunrise", R.style.Design08_Theme_Conscience, R.style.Design08_Theme_Conscience_Interstitial),
    PAPER("d09", "Paper", R.style.Design09_Theme_Conscience, R.style.Design09_Theme_Conscience_Interstitial),
    TONAL_ROSE("d10", "Tonal Rose", R.style.Design10_Theme_Conscience, R.style.Design10_Theme_Conscience_Interstitial);

    fun label(context: Context): String = label ?: context.getString(R.string.settings_debug_design_original)

    companion object {
        fun fromKey(key: String?): DesignVariant = entries.firstOrNull { it.key == key } ?: ORIGINAL
    }
}

/** Gives each activity the theme of the selected design, before it inflates its views. */
class DesignVariantApplier(private val current: () -> DesignVariant) : Application.ActivityLifecycleCallbacks {
    override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) = apply(activity)

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        // Before Android 10 there is no "pre-created" step: still before setContentView.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) apply(activity)
    }

    private fun apply(activity: Activity) {
        val variant = current()
        if (variant == DesignVariant.ORIGINAL) return
        val manifestTheme = activity.packageManager.getActivityInfo(activity.componentName, 0).themeResource
        activity.setTheme(if (manifestTheme == R.style.Theme_Conscience_Interstitial) variant.interstitialTheme else variant.theme)
    }

    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

/** A color of the current design (an `rf_*` theme attribute). */
fun Context.themeColor(@AttrRes attr: Int): Int = MaterialColors.getColor(this, attr, "DesignVariant")

/** A resource of the current design (an `rf_*` theme attribute that points to a drawable, for example). */
fun Context.themeResId(@AttrRes attr: Int): Int = TypedValue().also { theme.resolveAttribute(attr, it, true) }.resourceId

/** An integer of the current design (a value that some designs change in code, such as a corner radius in dp). */
fun Context.themeInt(@AttrRes attr: Int): Int = TypedValue().also { theme.resolveAttribute(attr, it, true) }.data
