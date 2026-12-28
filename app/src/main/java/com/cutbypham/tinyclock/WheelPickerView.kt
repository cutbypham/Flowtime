package com.cutbypham.tinyclock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Tiny, zero-dependency iOS-style vertical wheel picker for pure OLED black UIs.
 */
class WheelPickerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var items: List<String> = emptyList()
        set(value) {
            field = value
            if (value.isNotEmpty()) {
                selectedIndex = selectedIndex.coerceIn(0, value.lastIndex)
                scrollOffset = selectedIndex * itemHeightPx
            } else {
                selectedIndex = 0
                scrollOffset = 0f
            }
            invalidate()
        }

    var wrap: Boolean = true
    var selectedIndex: Int = 0
        private set

    var onValueChanged: ((Int) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val itemHeightPx = 42f * density
    private val visibleItems = 7

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT
        fontFeatureSettings = "tnum"
    }

    private val baseTextSize = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_SP,
        22f,
        resources.displayMetrics
    )

    private val fadePaint = Paint()
    private val scroller = OverScroller(context)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFlingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maxFlingVelocity = ViewConfiguration.get(context).scaledMaximumFlingVelocity

    private var velocityTracker: VelocityTracker? = null
    private var scrollOffset = 0f
    private var lastTouchY = 0f
    private var downTouchY = 0f
    private var isDragging = false
    private var lastHapticIndex = -1

    fun setSelectedIndex(index: Int, animate: Boolean = false) {
        if (items.isEmpty()) return
        val clamped = index.coerceIn(0, items.lastIndex)
        selectedIndex = clamped
        lastHapticIndex = clamped
        val target = clamped * itemHeightPx
        if (animate) {
            scroller.forceFinished(true)
            scroller.startScroll(0, scrollOffset.roundToInt(), 0, (target - scrollOffset).roundToInt(), 200)
            postInvalidateOnAnimation()
        } else {
            scroller.forceFinished(true)
            scrollOffset = target
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredH = (itemHeightPx * visibleItems).roundToInt()
        val desiredW = (76f * density).roundToInt()
        setMeasuredDimension(
            resolveSize(desiredW, widthMeasureSpec),
            resolveSize(desiredH, heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (items.isEmpty()) return

        val cx = width / 2f
        val cy = height / 2f
        val count = items.size
        val centerPos = scrollOffset / itemHeightPx
        val halfRange = visibleItems / 2 + 2

        val start = centerPos.roundToInt() - halfRange
        val end = centerPos.roundToInt() + halfRange

        for (i in start..end) {
            val idx = if (wrap) {
                ((i % count) + count) % count
            } else {
                if (i < 0 || i >= count) continue
                i
            }

            val distance = i - centerPos
            val yOffset = distance * itemHeightPx
            val y = cy + yOffset
            if (y < -itemHeightPx || y > height + itemHeightPx) continue

            val absDist = abs(distance)
            val norm = (absDist / (visibleItems / 2f)).coerceIn(0f, 1f)

            val scale = 1f - 0.16f * norm
            val alpha = when {
                absDist < 0.35f -> 255
                else -> ((1f - norm * 0.82f) * 180).roundToInt().coerceIn(22, 180)
            }

            textPaint.textSize = baseTextSize * scale
            textPaint.color = if (absDist < 0.35f) {
                Color.WHITE
            } else {
                Color.argb(alpha, 210, 210, 210)
            }

            val baseline = y - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(items[idx], cx, baseline, textPaint)
        }

        // Subtle top & bottom OLED fade edges
        val fadeH = itemHeightPx * 1.45f
        fadePaint.shader = LinearGradient(
            0f, 0f, 0f, fadeH,
            Color.BLACK, Color.TRANSPARENT,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), fadeH, fadePaint)

        fadePaint.shader = LinearGradient(
            0f, height - fadeH, 0f, height.toFloat(),
            Color.TRANSPARENT, Color.BLACK,
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, height - fadeH, width.toFloat(), height.toFloat(), fadePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (items.isEmpty()) return false
        if (velocityTracker == null) velocityTracker = VelocityTracker.obtain()
        velocityTracker?.addMovement(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                scroller.forceFinished(true)
                downTouchY = event.y
                lastTouchY = event.y
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = lastTouchY - event.y
                if (!isDragging && abs(event.y - downTouchY) > touchSlop) {
                    isDragging = true
                }
                if (isDragging) {
                    scrollByOffset(dy)
                    lastTouchY = event.y
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val vt = velocityTracker
                velocityTracker = null
                if (isDragging && vt != null) {
                    vt.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
                    val vy = vt.yVelocity.roundToInt()
                    vt.recycle()
                    if (abs(vy) > minFlingVelocity) {
                        val minY = if (wrap) Int.MIN_VALUE / 4 else 0
                        val maxY = if (wrap) Int.MAX_VALUE / 4 else ((items.lastIndex) * itemHeightPx).roundToInt()
                        scroller.fling(0, scrollOffset.roundToInt(), 0, -vy, 0, 0, minY, maxY)
                        postInvalidateOnAnimation()
                    } else {
                        snapToNearest()
                    }
                } else {
                    vt?.recycle()
                    // Tap above/below center nudges by 1 row
                    val dyFromCenter = event.y - height / 2f
                    if (abs(dyFromCenter) > itemHeightPx * 0.45f) {
                        val step = if (dyFromCenter > 0) 1 else -1
                        val targetPos = (scrollOffset / itemHeightPx).roundToInt() + step
                        animateToPos(targetPos)
                    } else {
                        snapToNearest()
                    }
                }
                isDragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollOffset = scroller.currY.toFloat()
            clampIfNeeded()
            updateSelectionFromOffset()
            postInvalidateOnAnimation()
        } else if (!isDragging) {
            val nearest = (scrollOffset / itemHeightPx).roundToInt()
            val target = nearest * itemHeightPx
            if (abs(scrollOffset - target) > 0.5f) {
                scroller.startScroll(0, scrollOffset.roundToInt(), 0, (target - scrollOffset).roundToInt(), 140)
                postInvalidateOnAnimation()
            } else {
                scrollOffset = target
                updateSelectionFromOffset()
            }
        }
    }

    private fun scrollByOffset(dy: Float) {
        scrollOffset += dy
        clampIfNeeded()
        updateSelectionFromOffset()
        invalidate()
    }

    private fun clampIfNeeded() {
        if (!wrap && items.isNotEmpty()) {
            val max = items.lastIndex * itemHeightPx
            scrollOffset = scrollOffset.coerceIn(0f, max)
        }
    }

    private fun snapToNearest() {
        val nearest = (scrollOffset / itemHeightPx).roundToInt()
        animateToPos(nearest)
    }

    private fun animateToPos(rawPos: Int) {
        val pos = if (wrap) rawPos else rawPos.coerceIn(0, items.lastIndex)
        val target = pos * itemHeightPx
        scroller.startScroll(
            0,
            scrollOffset.roundToInt(),
            0,
            (target - scrollOffset).roundToInt(),
            180
        )
        postInvalidateOnAnimation()
    }

    private fun updateSelectionFromOffset() {
        if (items.isEmpty()) return
        val count = items.size
        val raw = (scrollOffset / itemHeightPx).roundToInt()
        val idx = if (wrap) ((raw % count) + count) % count else raw.coerceIn(0, count - 1)
        if (idx != selectedIndex) {
            selectedIndex = idx
            if (idx != lastHapticIndex) {
                lastHapticIndex = idx
                buzzTick()
            }
            onValueChanged?.invoke(idx)
        }
    }

    @Suppress("DEPRECATION")
    private fun buzzTick() {
        try {
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(18L, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                vibrator.vibrate(18L)
            }
        } catch (_: Exception) {
        }
    }
}
