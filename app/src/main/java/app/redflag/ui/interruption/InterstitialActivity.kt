package app.redflag.ui.interruption

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.redflag.R
import app.redflag.container
import app.redflag.data.displayLabel
import app.redflag.databinding.ActivityInterstitialBinding
import app.redflag.ui.common.formatPause
import app.redflag.ui.common.iconOf
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Écran de friction : affiché avant qu'une app labelisée ne soit utilisée. */
class InterstitialActivity : AppCompatActivity() {
    private lateinit var binding: ActivityInterstitialBinding
    private var loadJob: Job? = null

    /** App actuellement concernée. Change si l'écran est relancé pour une autre app (voir [onNewIntent]). */
    private var targetPackage: String = ""

    /**
     * Vrai dès que l'utilisateur a répondu (Oui, Non, retour ou pause) pour l'affichage en cours. Si l'écran est quitté sans
     * réponse (bouton Accueil, écran qui s'éteint, autre app…), ce départ compte comme un refus : voir [onStop].
     */
    private var answered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityInterstitialBinding.inflate(layoutInflater)
        setContentView(binding.root)

        targetPackage = intent.getStringExtra(EXTRA_PACKAGE) ?: return finish()
        // The process can live for weeks (accessibility service): the history is kept small from here too, at most once a day.
        container.compactHistoryIfDue()

        // Le bouton retour équivaut à « Non » : ne jamais laisser l'app cible à découvert.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = decline()
        })

        binding.appIcon.clipToOutline = true
        binding.btnContinue.setOnClickListener { proceed() }
        binding.btnBack.setOnClickListener { decline() }
        binding.btnPause.text = getString(R.string.btn_pause, formatPause(this, container.settings.pauseMinutes.value))
        binding.btnPause.paintFlags = binding.btnPause.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        binding.btnPause.setOnClickListener { pause() }
        placePaperWaves()

        load(targetPackage)
    }

    /**
     * L'écran est en `singleTask` : si l'utilisateur le quitte sans répondre (Accueil) puis ouvre une autre app à
     * interrompre, Android réutilise cette instance au lieu d'en créer une, et appelle ceci. Sans cela, l'écran
     * resterait figé sur la première app.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: return
        if (pkg != targetPackage) {
            targetPackage = pkg
            load(pkg)
            binding.flag.replay()
        }
    }

    override fun onStart() {
        super.onStart()
        answered = false
        // Each time the screen comes back (after Home, or for the same app), the flag waves again.
        binding.flag.replay()
    }

    /**
     * The paper waves sit just under the issues, above the question: their lowest line follows the bottom of the issues'
     * area whenever the layout changes (rotation, text size, window insets).
     */
    private fun placePaperWaves() {
        val gap = PAPER_WAVES_GAP_DP * resources.displayMetrics.density
        binding.problemsScroll.addOnLayoutChangeListener { scroll, _, _, _, _, _, _, _, _ ->
            val bottom = binding.content.top + scroll.bottom - binding.paperWaves.top
            binding.paperWaves.lowestLineY = bottom - gap
        }
    }

    /**
     * Quitter l'écran sans répondre (Accueil, extinction de l'écran…) est un refus : l'utilisateur n'a pas ouvert l'app. Il est
     * compté une seule fois par affichage. Une rotation ne compte pas (l'écran est simplement recréé), ni une fermeture
     * après une réponse.
     */
    override fun onStop() {
        super.onStop()
        if (answered || isFinishing || isChangingConfigurations || targetPackage.isEmpty()) return
        answered = true
        val pkg = targetPackage
        // Portée de l'app et non de l'écran : l'écran peut être détruit juste après.
        container.applicationScope.launch { container.repository.recordChoice(pkg, proceeded = false) }
    }

    /** Affiche l'app [pkg] ; une demande plus récente annule la précédente. */
    private fun load(pkg: String) {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val monitored = container.repository.find(pkg)
            val overrides = container.repository.labelOverrides.first()
            val appName = monitored?.app?.appName ?: pkg
            val labels = monitored?.problems.orEmpty().mapNotNull { it.displayLabel(this@InterstitialActivity, overrides) }

            binding.appIcon.setImageDrawable(iconOf(pkg))
            binding.subtitle.text = subtitleFor(appName)
            // Every issue is listed, none is summarised; the dot stays glued to the issue before it so a line never starts with one.
            binding.problems.text = labels.joinToString("\u00A0· ")
            binding.problems.contentDescription = labels.joinToString(", ")
        }
    }

    /** "You flagged <app> for:", with the app's name in bold. */
    private fun subtitleFor(appName: String): CharSequence {
        val text = getString(R.string.interstitial_subtitle, appName)
        val start = text.indexOf(appName)
        return SpannableString(text).apply {
            if (start < 0) return@apply
            val end = start + appName.length
            setSpan(StyleSpan(Typeface.BOLD), start, end, 0)
            setSpan(ForegroundColorSpan(ContextCompat.getColor(this@InterstitialActivity, R.color.interruption_text)), start, end, 0)
        }
    }

    /** [snoozed] : le passage vient du lien « Ne plus demander pendant… » (compté à part dans les statistiques). */
    private fun proceed(snoozed: Boolean = false) {
        answered = true
        container.frictionGate.allow(targetPackage)
        lifecycleScope.launch {
            container.repository.recordChoice(targetPackage, proceeded = true, snoozed = snoozed)
            finish()
        }
    }

    private fun decline() {
        answered = true
        // Renvoyée à l'accueil, l'app peut émettre des événements parasites : le portier les ignore un court instant.
        container.frictionGate.declined(targetPackage)
        lifecycleScope.launch {
            container.repository.recordChoice(targetPackage, proceeded = false)
            startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            finish()
        }
    }

    private fun pause() {
        answered = true
        lifecycleScope.launch {
            val pauseMillis = container.settings.pauseMinutes.value * 60_000L
            container.repository.snooze(targetPackage, System.currentTimeMillis() + pauseMillis)
            proceed(snoozed = true)
        }
    }

    companion object {
        private const val EXTRA_PACKAGE = "package"

        /** Space between the lowest paper wave and the bottom of the issues' area (the question starts there). */
        private const val PAPER_WAVES_GAP_DP = 34f

        fun intent(context: Context, packageName: String) =
            Intent(context, InterstitialActivity::class.java)
                .putExtra(EXTRA_PACKAGE, packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
