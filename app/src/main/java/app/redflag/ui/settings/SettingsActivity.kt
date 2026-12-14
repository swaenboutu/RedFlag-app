package app.redflag.ui.settings

import android.app.ActivityManager
import android.content.res.ColorStateList
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import app.redflag.R
import app.redflag.container
import app.redflag.data.Appearance
import app.redflag.data.ProblemCatalog
import app.redflag.data.SampleData
import app.redflag.data.SettingsStore
import app.redflag.databinding.ActivitySettingsBinding
import app.redflag.databinding.ItemSettingRowBinding
import app.redflag.service.isFrictionServiceEnabled
import app.redflag.ui.common.AccessibilityDisclosureDialog
import app.redflag.ui.apps.ScheduleSheet
import app.redflag.ui.common.formatBlockingHoursShort
import app.redflag.ui.common.formatPause
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings: appearance, "Don't ask again" duration, default blocking hours, apps list, permissions, help. (The pause of the interruption is on the home screen.) */
class SettingsActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySettingsBinding
    private val settings get() = container.settings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.back.setOnClickListener { finish() }

        // Coins arrondis + effets tactiles contenus dans les cartes : `clipToOutline` en XML exige Android 12.
        listOf(binding.cardDisplay, binding.cardInterruption, binding.cardApps)
            .forEach { it.clipToOutline = true }
        binding.cardDebug.clipToOutline = true

        setupRow(binding.rowAppearance, R.string.settings_appearance_title) { showAppearanceDialog() }
        setupRow(binding.rowPause, R.string.settings_pause_title, R.string.settings_pause_subtitle) { SnoozeSheet.show(this) }
        setupRow(binding.rowSchedule, R.string.schedule_title, R.string.settings_schedule_subtitle) { ScheduleSheet.showDefault(this) }
        setupRow(binding.rowList, R.string.settings_list_title) { showListDialog() }
        setupRow(binding.rowPermissions, R.string.settings_permissions_title) {
            AccessibilityDisclosureDialog.show(this)
        }
        setupDebug()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(settings.pauseMinutes, settings.hideSystemApps) { pause, hide -> pause to hide }.collect { (pause, hide) ->
                        binding.rowPause.value.text = formatPause(this@SettingsActivity, pause)
                        binding.rowList.value.text = getString(if (hide) R.string.list_no_system else R.string.list_all)
                    }
                }
                launch {
                    settings.defaultBlockingHours.collect {
                        binding.rowSchedule.value.text = formatBlockingHoursShort(this@SettingsActivity, it)
                    }
                }
                launch { settings.appearance.collect { binding.rowAppearance.value.setText(appearanceLabel(it)) } }
                launch { settings.debugMode.collect { binding.debugGroup.visibility = if (it) View.VISIBLE else View.GONE } }
                launch { settings.alwaysShowOnboarding.collect { binding.rowOnboarding.toggle.isChecked = it } }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        showPermissionStatus()
    }

    private fun setupRow(row: ItemSettingRowBinding, title: Int, subtitle: Int? = null, clickable: Boolean = true, onClick: () -> Unit = {}) {
        row.title.setText(title)
        if (subtitle != null) {
            row.subtitle.setText(subtitle)
            row.subtitle.visibility = View.VISIBLE
        }
        row.root.isClickable = clickable
        row.root.isFocusable = clickable
        if (clickable) row.root.setOnClickListener { onClick() } else row.root.background = null
    }

    /** Section « Debug » : cachée tant que le mode debug n'est pas activé (voir le tiroir, `AppDrawer`) ; elle l'est ensuite, pour de bon. */
    private fun setupDebug() {
        with(binding.rowOnboarding) {
            title.setText(R.string.settings_debug_onboarding_title)
            subtitle.setText(R.string.settings_debug_onboarding_subtitle)
            // Toute la ligne bascule l'interrupteur, pas seulement le bouton.
            root.setOnClickListener { toggle.toggle() }
            toggle.setOnCheckedChangeListener { _, checked -> settings.setAlwaysShowOnboarding(checked) }
        }
        setupRow(binding.rowSampleData, R.string.settings_debug_sample_title, R.string.settings_debug_sample_subtitle) { addSampleData() }
        binding.rowSampleData.chevron.visibility = View.GONE
        setupRow(binding.rowReset, R.string.settings_debug_reset_title, R.string.settings_debug_reset_subtitle) { confirmReset() }
        binding.rowReset.chevron.visibility = View.GONE
    }

    /**
     * Debug: fake statistics for a few installed apps picked at random, over the last 3 months (see [SampleData]). An app that is
     * not flagged yet gets a random issue of the catalog: otherwise it would never have been interrupted. Each tap adds more.
     */
    private fun addSampleData() {
        val c = container
        val self = packageName
        c.applicationScope.launch {
            val apps = withContext(Dispatchers.IO) { c.installedApps.list(hideSystemApps = false) }
                // Not Red Flag itself, nor another copy of it installed next to it (`app.redflag.android.usage`, for example).
                .filter { !it.packageName.startsWith(self) }
                .shuffled()
                .take(SAMPLE_APPS)
            apps.forEach { app ->
                if (c.repository.find(app.packageName) == null) {
                    c.repository.linkProblem(app.packageName, app.label, ProblemCatalog.allRefs.random())
                }
            }
            val events = SampleData.events(apps.map { it.packageName }, System.currentTimeMillis())
            c.repository.addChoices(events)
            withContext(Dispatchers.Main) {
                val message = getString(R.string.settings_debug_sample_done, events.size, apps.size)
                Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Efface toutes les données de l'app (base, réglages), comme « Effacer les données » d'Android ; l'app se ferme. */
    private fun confirmReset() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_debug_reset_confirm_title)
            .setMessage(R.string.settings_debug_reset_confirm_message)
            .setPositiveButton(R.string.settings_debug_reset_confirm_action) { _, _ ->
                (getSystemService(ACTIVITY_SERVICE) as ActivityManager).clearApplicationUserData()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Pastille verte « Accordées » ou rouge « Non accordées » selon l'état du service d'accessibilité. */
    private fun showPermissionStatus() = with(binding.rowPermissions) {
        val granted = isFrictionServiceEnabled(this@SettingsActivity)
        value.setText(if (granted) R.string.permissions_granted else R.string.permissions_missing)
        dot.visibility = View.VISIBLE
        dot.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this@SettingsActivity, if (granted) R.color.status_ok else R.color.status_warning),
        )
    }

    private fun appearanceLabel(appearance: Appearance): Int = when (appearance) {
        Appearance.SYSTEM -> R.string.appearance_system
        Appearance.LIGHT -> R.string.appearance_light
        Appearance.DARK -> R.string.appearance_dark
    }

    private fun showAppearanceDialog() {
        val choices = Appearance.entries
        val labels = choices.map { getString(appearanceLabel(it)) }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_appearance_title)
            .setSingleChoiceItems(labels, choices.indexOf(settings.appearance.value)) { dialog, which ->
                dialog.dismiss()
                // Applying recreates the open screens, so the choice is saved first.
                settings.setAppearance(choices[which])
                choices[which].apply()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showListDialog() {
        val labels = arrayOf(getString(R.string.list_all), getString(R.string.list_no_system))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_list_title)
            .setSingleChoiceItems(labels, if (settings.hideSystemApps.value) 1 else 0) { dialog, which ->
                settings.setHideSystemApps(which == 1)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private companion object {
        /** How many apps get fake statistics at each tap. */
        const val SAMPLE_APPS = 5
    }
}
