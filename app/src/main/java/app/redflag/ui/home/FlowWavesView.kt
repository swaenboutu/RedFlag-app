package app.redflag.ui.home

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
import android.view.ViewTreeObserver
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import androidx.core.content.withStyledAttributes
import androidx.core.graphics.ColorUtils
import app.redflag.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Les ondes de papier de l'interruption, qui contournent un rond : sur la carte « Inactive » de l'accueil, quelques
 * lignes fines traversent la carte et s'écartent autour du pictogramme (la vue [flowAround]), comme un courant lent
 * autour d'un galet. Elles s'estompent vers la gauche pour laisser le texte au calme, et ondulent doucement ; l'ondulation
 * s'éteint contre le rond pour ne jamais le toucher.
 *
 * La forme des lignes est celle d'un écoulement autour d'un cylindre (fonction de courant ψ = y − R²·y / (x² + y²)) :
 * chaque ligne garde sa valeur de ψ, et sa hauteur est trouvée par dichotomie, une fois par mise en page. Seule
 * l'ondulation bouge ensuite, en boucle de [periodMillis], les lignes voisines en sens contraire.
 *
 * Les animations désactivées dans les options d'Android (accessibilité) laissent les lignes immobiles. L'animation
 * s'arrête quand la vue n'est plus visible (fenêtre cachée, ou carte masquée).
 */
class FlowWavesView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** Durée d'une boucle complète de l'ondulation. */
    var periodMillis: Long = 8000L

    private val density = resources.displayMetrics.density
    private var obstacleId = NO_ID
    private var obstacle: View? = null

    /** Centre du rond, dans le repère de la vue ; négatif tant qu'il n'est pas connu. */
    private var centerX = -1f
    private var centerY = -1f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = STROKE_DP * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val color = ContextCompat.getColor(context, R.color.ink)
    private var shaders: Array<Shader> = emptyArray()

    /** Abscisses échantillonnées, et pour chaque ligne la hauteur de la ligne de courant (sans ondulation) à ces abscisses. */
    private var xs = FloatArray(0)
    private var baseYs: Array<FloatArray> = emptyArray()
    /** Pour chaque ligne, ampleur de l'ondulation à chaque abscisse : nulle contre le rond, entière à quelques dp de lui. */
    private var wobbleWeights: Array<FloatArray> = emptyArray()

    /** Avancement dans la boucle, de 0 à 1. */
    private var progress = 0f
    private var animator: ValueAnimator? = null

    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener { locateObstacle() }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // décoratif
        context.withStyledAttributes(attrs, R.styleable.FlowWavesView, defStyleAttr) {
            obstacleId = getResourceId(R.styleable.FlowWavesView_flowAround, NO_ID)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        obstacle = if (obstacleId != NO_ID) rootView.findViewById(obstacleId) else null
        viewTreeObserver.addOnGlobalLayoutListener(layoutListener)
    }

    override fun onDetachedFromWindow() {
        stop()
        viewTreeObserver.removeOnGlobalLayoutListener(layoutListener)
        obstacle = null
        super.onDetachedFromWindow()
    }

    /** Retrouve le centre du rond dans le repère de la vue ; recalcule les lignes s'il a bougé. */
    private fun locateObstacle() {
        val target = obstacle ?: return
        if (width == 0 || target.width == 0) return
        val mine = IntArray(2).also { getLocationInWindow(it) }
        val its = IntArray(2).also { target.getLocationInWindow(it) }
        val cx = its[0] - mine[0] + target.width / 2f
        val cy = its[1] - mine[1] + target.height / 2f
        if (cx != centerX || cy != centerY || xs.isEmpty()) {
            centerX = cx
            centerY = cy
            computeLines()
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        shaders = Array(PSI_DP.size) { i ->
            val alpha = ((ALPHA + ALPHA_STEP * i) * 255).toInt()
            LinearGradient(w * FADE_FROM, 0f, w * FADE_TO, 0f, Color.TRANSPARENT, ColorUtils.setAlphaComponent(color, alpha), Shader.TileMode.CLAMP)
        }
        xs = FloatArray(0) // recalculées à la prochaine mise en page
    }

    private fun computeLines() {
        val step = SAMPLE_DP * density
        val n = (width / step).toInt() + 3
        val r = RADIUS_DP * density
        xs = FloatArray(n) { -step + it * step }
        baseYs = Array(PSI_DP.size) { line ->
            val psi = PSI_DP[line] * density
            val q = abs(psi)
            val sign = if (psi < 0) -1f else 1f
            FloatArray(n) { i ->
                val x = xs[i] - centerX
                // Hauteur au-dessus (ou au-dessous) du centre où ψ vaut q : ψ croît avec la hauteur, d'où la dichotomie.
                var lo = sqrt(maxOf(r * r - x * x, 0f)) + 0.001f
                var hi = q + 2 * r + 10 * density
                repeat(BISECTION_STEPS) {
                    val m = (lo + hi) / 2
                    if (m - r * r * m / (x * x + m * m) < q) lo = m else hi = m
                }
                centerY + sign * lo
            }
        }
        // L'ondulation s'éteint contre le rond (pour ne jamais le toucher) et reprend toute son ampleur à WOBBLE_FADE_DP du bord.
        wobbleWeights = Array(PSI_DP.size) { line ->
            FloatArray(n) { i ->
                val dx = xs[i] - centerX
                val dy = baseYs[line][i] - centerY
                smooth((sqrt(dx * dx + dy * dy) - r) / (WOBBLE_FADE_DP * density))
            }
        }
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

    /** Appelé quand la vue, un de ses parents ou la fenêtre devient visible ou caché. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) start() else stop()
    }

    override fun onDraw(canvas: Canvas) {
        if (xs.isEmpty() || centerX < 0f || shaders.size != baseYs.size || wobbleWeights.size != baseYs.size) return
        val amp = WOBBLE_DP * density
        val k = TWO_PI / (WAVELENGTH_DP * density)
        for (line in baseYs.indices) {
            val ys = baseYs[line]
            val weights = wobbleWeights[line]
            val dir = if (line % 2 == 0) -1f else 1f
            val phase = TWO_PI * progress * dir + line
            paint.shader = shaders[line]
            path.rewind()
            for (i in xs.indices) {
                val y = ys[i] + amp * weights[i] * sin(k * xs[i] + phase)
                if (i == 0) path.moveTo(xs[i], y) else path.lineTo(xs[i], y)
            }
            canvas.drawPath(path, paint)
        }
    }

    private companion object {
        /** Valeur de ψ de chaque ligne, en dp : négative au-dessus du rond, positive au-dessous. */
        val PSI_DP = floatArrayOf(-6f, 7f, 15f, 25f, 37f, 51f)
        /** Rayon du « galet » : le pictogramme (22 dp) et un peu d'air autour. */
        const val RADIUS_DP = 27f
        const val WOBBLE_DP = 3.5f
        const val WOBBLE_FADE_DP = 14f
        const val WAVELENGTH_DP = 110f
        const val ALPHA = 0.08f
        const val ALPHA_STEP = 0.008f
        const val FADE_FROM = 0.3f
        const val FADE_TO = 0.75f
        const val STROKE_DP = 1.2f
        const val SAMPLE_DP = 4f
        const val BISECTION_STEPS = 24
        const val TWO_PI = (2 * PI).toFloat()

        fun smooth(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }
    }
}
