package app.redflag.ui.interruption

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import app.redflag.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Le drapeau Red Flag qui flotte, pour l'écran d'interruption : le mât oscille légèrement autour de sa base et la toile
 * ondule, de la hampe vers le bord libre. Après [waves] oscillations, le mouvement s'éteint et le drapeau se pose sur le
 * dessin fixe de `ic_flag` (même forme, mêmes couleurs de thème).
 *
 * La vue est un peu plus grande que le drapeau au repos, pour que le mouvement tienne dedans sans être rogné : le drapeau
 * au repos occupe la zone (0, 0) – (71, 81) d'un repère qui va de ([BOUND_LEFT], [BOUND_TOP]) à (76, 84). Pour un drapeau
 * de 28 × 32 dp, la vue fait donc 34,8 × 39,5 dp et dépasse de 6,3 dp en haut et de 2 dp à droite. Si seule la hauteur
 * est imposée, la largeur est calculée.
 *
 * Les animations désactivées dans les options d'Android (accessibilité) laissent le drapeau fixe.
 */
class WavingFlagView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** Nombre d'oscillations avant de se poser ; 0 ou moins = en boucle. */
    var waves: Int = 3

    /** Durée d'une oscillation. */
    var periodMillis: Long = 1400L

    /** Délai avant le premier mouvement, pour que l'écran soit lu avant que le drapeau ne bouge. */
    var startDelayMillis: Long = 500L

    private val polePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.interruption_flag_pole) }
    private val clothPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ContextCompat.getColor(context, R.color.interruption_flag_head) }
    private val poleRect = RectF(0f, 0f, POLE_W, POLE_H)
    private val clothPath = Path()
    private val perimeter: FloatArray = clothPerimeter()

    /** Temps écoulé, en oscillations (1 = une oscillation complète). */
    private var cycles = 0f
    private var animator: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // décoratif, comme l'ancienne image
    }

    /** Relance l'animation (par exemple quand l'écran est réaffiché ou réutilisé pour une autre app). */
    fun replay() {
        animator?.cancel()
        animator = null
        cycles = 0f
        invalidate()
        if (!ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow) return
        val loop = waves <= 0
        animator = ValueAnimator.ofFloat(0f, if (loop) 1f else waves.toFloat()).apply {
            duration = if (loop) periodMillis else periodMillis * waves
            startDelay = startDelayMillis
            interpolator = LinearInterpolator()
            if (loop) repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                cycles = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        replay()
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val defaultH = (DEFAULT_HEIGHT_DP * resources.displayMetrics.density).roundToInt()
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val h = if (hMode == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else resolveSize(defaultH, heightMeasureSpec)
        val w = if (wMode == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthMeasureSpec)
        else resolveSize((h * VIEW_W / VIEW_H).roundToInt(), widthMeasureSpec)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        val s = min(width / VIEW_W, height / VIEW_H)
        // Calé en bas à droite : le drapeau au repos reste à la même place quelle que soit la taille de la vue.
        val ox = width - (VIEW_W + BOUND_LEFT) * s
        val oy = height - (VIEW_H + BOUND_TOP) * s

        val loop = waves <= 0
        val envelope = when {
            animator == null -> 0f
            loop -> smooth(cycles * 2f)
            cycles < waves - 1 -> smooth(cycles * 2f) // monte en une demi-oscillation
            else -> 1f - smooth(cycles - (waves - 1)) // s'éteint pendant la dernière
        }
        val swingDeg = -SWING_MAX_DEG * envelope * sin(TWO_PI * cycles)

        canvas.save()
        canvas.translate(ox, oy)
        canvas.scale(s, s)
        canvas.rotate(swingDeg, POLE_W / 2f, POLE_H)

        canvas.drawRoundRect(poleRect, POLE_R, POLE_R, polePaint)

        clothPath.rewind()
        var i = 0
        while (i < perimeter.size) {
            val x = perimeter[i]
            val u = ((x - CLOTH_X) / CLOTH_W).coerceIn(0f, 1f) // 0 côté mât, 1 au bord libre : la hampe ne bouge pas
            val y = perimeter[i + 1] + envelope * RIPPLE_AMP * u * sin(TWO_PI * (1.1f * u - RIPPLES_PER_SWING * cycles))
            if (i == 0) clothPath.moveTo(x, y) else clothPath.lineTo(x, y)
            i += 2
        }
        clothPath.close()
        canvas.drawPath(clothPath, clothPaint)

        canvas.restore()
    }

    private companion object {
        // Géométrie de ic_flag.xml (viewport 71 × 81).
        const val POLE_W = 19f
        const val POLE_H = 81f
        const val POLE_R = 9.5f
        const val CLOTH_X = 30f
        const val CLOTH_W = 41f
        const val CLOTH_H = 47f
        const val CLOTH_R = 9f

        // Zone balayée par le mouvement, dans le même repère : x de -12 à 76, y de -16 à 84.
        const val VIEW_W = 88f
        const val VIEW_H = 100f
        const val BOUND_LEFT = -12f
        const val BOUND_TOP = -16f
        const val DEFAULT_HEIGHT_DP = 39.5f

        // Réglages du mouvement : doux, pour accompagner la lecture sans la capter.
        const val SWING_MAX_DEG = 6f
        const val RIPPLE_AMP = 7f
        const val RIPPLES_PER_SWING = 1.6f
        const val TWO_PI = (2 * PI).toFloat()

        fun smooth(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        /** Contour de la toile (rectangle à coins arrondis), en points x, y rapprochés pour une onde lisse. */
        fun clothPerimeter(stepsPerCorner: Int = 8, maxSegment: Float = 2.5f): FloatArray {
            val corners = arrayOf(
                floatArrayOf(CLOTH_X + CLOTH_W - CLOTH_R, CLOTH_R, -90f),
                floatArrayOf(CLOTH_X + CLOTH_W - CLOTH_R, CLOTH_H - CLOTH_R, 0f),
                floatArrayOf(CLOTH_X + CLOTH_R, CLOTH_H - CLOTH_R, 90f),
                floatArrayOf(CLOTH_X + CLOTH_R, CLOTH_R, 180f),
            )
            val raw = ArrayList<Float>()
            for ((cx, cy, a0) in corners.map { Triple(it[0], it[1], it[2]) }) {
                for (k in 0..stepsPerCorner) {
                    val a = Math.toRadians((a0 + 90f * k / stepsPerCorner).toDouble())
                    raw += cx + CLOTH_R * cos(a).toFloat()
                    raw += cy + CLOTH_R * sin(a).toFloat()
                }
            }
            val out = ArrayList<Float>()
            val n = raw.size / 2
            for (k in 0 until n) {
                val ax = raw[2 * k]; val ay = raw[2 * k + 1]
                val bx = raw[(2 * k + 2) % raw.size]; val by = raw[(2 * k + 3) % raw.size]
                val steps = (kotlin.math.hypot(bx - ax, by - ay) / maxSegment).toInt().coerceAtLeast(1)
                for (j in 0 until steps) {
                    out += ax + (bx - ax) * j / steps
                    out += ay + (by - ay) * j / steps
                }
            }
            return out.toFloatArray()
        }
    }
}
