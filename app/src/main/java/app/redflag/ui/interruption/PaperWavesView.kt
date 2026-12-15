package app.redflag.ui.interruption

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.withStyledAttributes
import androidx.core.graphics.ColorUtils
import app.redflag.R
import kotlin.math.PI
import kotlin.math.sin

/**
 * Quelques lignes fines, à peine visibles, qui ondulent lentement d'un bord à l'autre de la vue, comme les fibres d'une
 * feuille de papier. Sur l'écran d'interruption, elles sont sous la liste des problèmes : la ligne du bas est à
 * [lowestLineY] (en pixels, dans le repère de la vue), placée par l'écran. Sur la carte « Activée » de l'accueil, elles
 * occupent le coin droit, placées par `wavesFirstLineY` et estompées vers la gauche (`wavesFadeFrom`, `wavesFadeTo`) ;
 * sur la carte « En pause », ce sont les mêmes, figées à un instant de la boucle où elles se croisent (`wavesStillAt`).
 * Les attributs sont décrits dans `res/values/attrs.xml` ; sans eux, ce sont les ondes de l'interruption.
 *
 * Le mouvement boucle sans à-coup toutes les [periodMillis] ; les lignes voisines vont en sens contraire. Les animations
 * désactivées dans les options d'Android (accessibilité) laissent les lignes immobiles. L'animation s'arrête quand la vue
 * n'est plus visible (fenêtre cachée, ou carte masquée).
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
    private var color = ContextCompat.getColor(context, R.color.interruption_text)
    private var lines = 5
    private var gap = 18f * density
    private var amplitude = 7f * density
    private var amplitudeStep = 1.5f * density
    private var alpha0 = 0.07f
    private var alphaStep = 0.012f
    private var fadeFrom = -1f
    private var fadeTo = -1f
    /** Faux : les lignes restent figées à l'instant `wavesStillAt` de la boucle (carte « En pause » de l'accueil). */
    private var animated = true

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = STROKE_DP * density
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()
    /** Couleur de chaque ligne (opacité comprise), et son dégradé horizontal si la vue s'estompe. */
    private var lineColors = IntArray(0)
    private var lineShaders: Array<Shader?> = emptyArray()

    /** Avancement dans la boucle, de 0 à 1. */
    private var progress = 0f
    private var animator: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // décoratif
        context.withStyledAttributes(attrs, R.styleable.PaperWavesView, defStyleAttr) {
            color = getColor(R.styleable.PaperWavesView_wavesColor, color)
            lines = getInt(R.styleable.PaperWavesView_wavesCount, lines)
            val firstLine = getDimension(R.styleable.PaperWavesView_wavesFirstLineY, -1f)
            gap = getDimension(R.styleable.PaperWavesView_wavesGap, gap)
            amplitude = getDimension(R.styleable.PaperWavesView_wavesAmplitude, amplitude)
            amplitudeStep = getDimension(R.styleable.PaperWavesView_wavesAmplitudeStep, amplitudeStep)
            alpha0 = getFloat(R.styleable.PaperWavesView_wavesAlpha, alpha0)
            alphaStep = getFloat(R.styleable.PaperWavesView_wavesAlphaStep, alphaStep)
            fadeFrom = getFloat(R.styleable.PaperWavesView_wavesFadeFrom, fadeFrom)
            fadeTo = getFloat(R.styleable.PaperWavesView_wavesFadeTo, fadeTo)
            val stillAt = getFloat(R.styleable.PaperWavesView_wavesStillAt, -1f)
            if (stillAt >= 0f) {
                animated = false
                progress = stillAt % 1f
            }
            if (firstLine >= 0f) lowestLineY = firstLine + (lines - 1) * gap
        }
        lineColors = IntArray(lines) { i -> ColorUtils.setAlphaComponent(color, ((alpha0 + alphaStep * i).coerceIn(0f, 1f) * 255).toInt()) }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        lineShaders = if (fadeFrom < 0f || fadeTo <= fadeFrom) arrayOfNulls(lines)
        else Array(lines) { i ->
            LinearGradient(w * fadeFrom, 0f, w * fadeTo, 0f, Color.TRANSPARENT, lineColors[i], Shader.TileMode.CLAMP)
        }
    }

    private fun start() {
        if (animator != null || !animated || !ValueAnimator.areAnimatorsEnabled()) return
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

    /** Appelé quand la vue, un de ses parents ou la fenêtre devient visible ou caché. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) start() else stop()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        if (lowestLineY < 0f || lineColors.isEmpty()) return
        val step = SAMPLE_DP * density
        val from = -step
        val to = width + step
        for (i in 0 until lines) {
            val base = lowestLineY - (lines - 1 - i) * gap
            val amp = amplitude + amplitudeStep * i
            val k = TWO_PI / ((WAVELENGTH_DP + WAVELENGTH_STEP_DP * i) * density) // une onde un peu plus longue par ligne
            val dir = if (i % 2 == 0) -1f else 1f
            val phase = TWO_PI * progress * dir + i
            val shader = lineShaders.getOrNull(i)
            paint.shader = shader
            paint.color = if (shader != null) Color.BLACK else lineColors[i] // avec un dégradé, seule l'opacité de la couleur compte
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
        const val WAVELENGTH_DP = 176f
        const val WAVELENGTH_STEP_DP = 24f
        const val STROKE_DP = 1.2f
        const val SAMPLE_DP = 6f
        const val TWO_PI = (2 * PI).toFloat()
    }
}
