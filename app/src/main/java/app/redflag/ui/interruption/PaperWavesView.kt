package app.redflag.ui.interruption

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import app.redflag.R
import kotlin.math.PI
import kotlin.math.sin

/**
 * Fond de l'écran d'interruption : quelques lignes fines, à peine visibles, qui ondulent lentement d'un bord à l'autre
 * de l'écran, comme les fibres d'une feuille de papier. Elles occupent une bande horizontale dont la ligne du bas est
 * à [lowestLineY] (en pixels, dans le repère de la vue) : l'écran la place sous la liste des problèmes.
 *
 * Le mouvement boucle sans à-coup toutes les [periodMillis] ; les lignes voisines vont en sens contraire. Les animations
 * désactivées dans les options d'Android (accessibilité) laissent les lignes immobiles. L'animation s'arrête quand la
 * fenêtre n'est plus visible.
 */
class PaperWavesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** Durée d'une boucle complète du mouvement. */
    var periodMillis: Long = 8000L

    /** Position de la ligne la plus basse ; les autres sont au-dessus. Négatif = rien n'est dessiné. */
    var lowestLineY: Float = -1f
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val density = resources.displayMetrics.density
    private val ink = ContextCompat.getColor(context, R.color.interruption_text)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = STROKE_DP * density
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()

    /** Avancement dans la boucle, de 0 à 1. */
    private var progress = 0f
    private var animator: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // décoratif
    }

    private fun start() {
        if (animator != null || !ValueAnimator.areAnimatorsEnabled()) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = periodMillis
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            // Reprend là où le mouvement s'était arrêté.
            currentPlayTime = (progress * periodMillis).toLong()
            start()
        }
    }

    private fun stop() {
        animator?.cancel()
        animator = null
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && isAttachedToWindow) start() else stop()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (windowVisibility == VISIBLE) start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (lowestLineY < 0f) return
        val step = SAMPLE_DP * density
        val from = -step
        val to = width + step
        for (i in 0 until LINES) {
            val base = lowestLineY - (LINES - 1 - i) * GAP_DP * density
            val amp = (AMP_DP + AMP_STEP_DP * i) * density
            val k = TWO_PI / ((WAVELENGTH_DP + WAVELENGTH_STEP_DP * i) * density) // une onde un peu plus longue par ligne
            val dir = if (i % 2 == 0) -1f else 1f
            val phase = TWO_PI * progress * dir + i
            paint.color = ColorUtils.setAlphaComponent(ink, ((ALPHA + ALPHA_STEP * i) * 255).toInt())
            path.rewind()
            var x = from
            path.moveTo(x, base + amp * sin(k * x + phase))
            while (x < to) {
                x += step
                path.lineTo(x, base + amp * sin(k * x + phase))
            }
            canvas.drawPath(path, paint)
        }
    }

    private companion object {
        const val LINES = 5
        const val GAP_DP = 18f
        const val AMP_DP = 7f
        const val AMP_STEP_DP = 1.5f
        const val WAVELENGTH_DP = 176f
        const val WAVELENGTH_STEP_DP = 24f
        const val STROKE_DP = 1.2f
        const val SAMPLE_DP = 6f

        // Encre du texte, très diluée : la plus haute ligne est la plus pâle.
        const val ALPHA = 0.07f
        const val ALPHA_STEP = 0.012f
        const val TWO_PI = (2 * PI).toFloat()
    }
}
