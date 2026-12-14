package app.redflag.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import app.redflag.container
import app.redflag.data.BlockingSchedule
import app.redflag.data.MonitoredAppWithProblems
import app.redflag.data.effectiveHours
import app.redflag.data.isBlockingAt
import app.redflag.ui.interruption.InterstitialActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * Détecte uniquement le nom du paquet qui passe au premier plan (canRetrieveWindowContent=false :
 * aucun contenu d'écran n'est lu) et affiche l'interstitiel pour les apps labelisées.
 */
class FrictionAccessibilityService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var monitored: Map<String, MonitoredAppWithProblems> = emptyMap()

    /** The apps with their own blocking hours; the others follow the default hours of the settings. */
    @Volatile
    private var schedules: Map<String, BlockingSchedule> = emptyMap()

    /** Écran éteint : tous les « Oui » sont oubliés, l'app redemandera à la reprise. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = container.frictionGate.revokeAll()
    }

    /**
     * The keyboards' packages, kept in memory: asking the system at each window event would cost an IPC for every app of the phone.
     * Refreshed when the user changes keyboard.
     */
    @Volatile
    private var inputMethods: Set<String> = emptySet()

    private val inputMethodChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshInputMethods()
    }

    private fun refreshInputMethods() {
        val imm = getSystemService(InputMethodManager::class.java)
        inputMethods = imm?.enabledInputMethodList.orEmpty().map { it.packageName }.toSet()
    }

    override fun onServiceConnected() {
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        registerReceiver(inputMethodChanged, IntentFilter(Intent.ACTION_INPUT_METHOD_CHANGED))
        refreshInputMethods()
        scope.launch {
            container.repository.monitoredApps.collect { list ->
                monitored = list.associateBy { it.app.packageName }
            }
        }
        scope.launch {
            container.repository.blockingSchedules.collect { schedules = it }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (!container.settings.isInterceptionActive()) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg == SYSTEM_UI || isInputMethod(pkg)) return

        val gate = container.frictionGate
        // After a "No", the launcher coming to the foreground tells that the user is elsewhere: opening the app again must ask.
        gate.otherAppInForeground(pkg)
        val target = monitored[pkg] ?: return
        // Outside the hours chosen for this app (or, without its own choice, the default hours), it opens normally.
        val hours = effectiveHours(schedules[pkg], container.settings.defaultBlockingHours.value)
        if (!hours.isBlockingAt(LocalTime.now())) return

        if (gate.isDeclineGuarded(pkg)) return
        if (gate.isAllowed(pkg) || target.app.snoozedUntil > System.currentTimeMillis()) return
        startActivity(InterstitialActivity.intent(this, pkg))
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOff) }
        runCatching { unregisterReceiver(inputMethodChanged) }
        scope.cancel()
        super.onDestroy()
    }

    private fun isInputMethod(pkg: String): Boolean = pkg in inputMethods

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
    }
}
