package com.kimia.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.kimia.launcher.data.GridModel
import com.kimia.launcher.data.GridSpec
import com.kimia.launcher.data.WorkspaceItem

/**
 * Grid cell layout for one workspace page. Children carry their own
 * [CellLayoutParams] (x, y, spanX, spanY); onLayout maps them to pixels.
 */
class WorkspaceCellLayout : ViewGroup {

    class CellLayoutParams(
        val item: WorkspaceItem,
    ) : ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)

    var gridSpec: GridSpec = GridSpec(5, 5)
        set(value) {
            field = value
            requestLayout()
        }

    /** Cell the drag is currently hovering over, used by DragController. */
    var hoverCell: Pair<Int, Int>? = null

    private val hoverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    var hoverColor: Int = 0x335FA8DC.toInt()
        set(value) {
            field = value
            invalidate()
        }

    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

    fun cellWidth(): Int = width / gridSpec.columns
    fun cellHeight(): Int = height / gridSpec.rows

    fun cellFromPoint(px: Int, py: Int): Pair<Int, Int> {
        val cw = cellWidth().coerceAtLeast(1)
        val ch = cellHeight().coerceAtLeast(1)
        return Pair(
            (px / cw).coerceIn(0, gridSpec.columns - 1),
            (py / ch).coerceIn(0, gridSpec.rows - 1)
        )
    }

    fun cellFor(item: WorkspaceItem): Rect {
        val cw = cellWidth()
        val ch = cellHeight()
        val left = item.cellX * cw
        val top = item.cellY * ch
        return Rect(left, top, left + item.spanX * cw, top + item.spanY * ch)
    }

    fun itemViewFor(item: WorkspaceItem): View? {
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams
            if (lp is CellLayoutParams && lp.item === item) return child
        }
        return null
    }

    fun itemAt(x: Int, y: Int): WorkspaceItem? {
        val cell = cellFromPoint(x, y)
        for (i in 0 until childCount) {
            val lp = getChildAt(i).layoutParams as? CellLayoutParams ?: continue
            val item = lp.item
            if (cell.first in item.cellX until (item.cellX + item.spanX) &&
                cell.second in item.cellY until (item.cellY + item.spanY)
            ) {
                return item
            }
        }
        return null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val cw = (w / gridSpec.columns).coerceAtLeast(1)
        val ch = (h / gridSpec.rows).coerceAtLeast(1)
        // Children MUST be measured: the default ViewGroup.onMeasure does not
        // measure children, leaving them with zero size (nothing renders).
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as? CellLayoutParams ?: continue
            child.measure(
                MeasureSpec.makeMeasureSpec(lp.item.spanX * cw, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(lp.item.spanY * ch, MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = cellWidth().coerceAtLeast(1)
        val ch = cellHeight().coerceAtLeast(1)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as? CellLayoutParams ?: continue
            val item = lp.item
            val left = item.cellX * cw
            val top = item.cellY * ch
            child.layout(
                left,
                top,
                left + item.spanX * cw,
                top + item.spanY * ch
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val hover = hoverCell
        if (hover != null) {
            hoverPaint.color = hoverColor
            val cw = cellWidth()
            val ch = cellHeight()
            canvas.drawRect(
                hover.first * cw + 4f, hover.second * ch + 4f,
                (hover.first + 1) * cw - 4f, (hover.second + 1) * ch - 4f,
                hoverPaint
            )
        }
    }

    /** Model-side occupancy check + release of the source slot. */
    fun canPlace(item: WorkspaceItem, x: Int, y: Int, ignoreItem: WorkspaceItem?): Boolean {
        val model = GridModel(gridSpec.columns, gridSpec.rows)
        for (i in 0 until childCount) {
            val lp = getChildAt(i).layoutParams as? CellLayoutParams ?: continue
            if (lp.item === ignoreItem || lp.item === item) continue
            model.occupy(lp.item.cellX, lp.item.cellY, lp.item.spanX, lp.item.spanY)
        }
        return model.isFree(x, y, item.spanX, item.spanY)
    }

    fun nearestFreeCell(item: WorkspaceItem, fromX: Int, fromY: Int): Pair<Int, Int>? {
        val model = GridModel(gridSpec.columns, gridSpec.rows)
        for (i in 0 until childCount) {
            val lp = getChildAt(i).layoutParams as? CellLayoutParams ?: continue
            if (lp.item === item) continue
            model.occupy(lp.item.cellX, lp.item.cellY, lp.item.spanX, lp.item.spanY)
        }
        return model.findNearestFree(fromX, fromY, item.spanX, item.spanY)
    }
}

/**
 * Horizontal workspace pager: swipe between pages with fling + snap,
 * built on a plain ViewGroup + Scroller (no androidx).
 */
class HomePager : ViewGroup {

    interface PageListener {
        fun onPageChanged(page: Int, total: Int)
    }

    private var scroller: android.widget.Scroller =
        android.widget.Scroller(context, SpringInterpolator())

    private var velocityTracker: android.view.VelocityTracker? = null
    private var touching = false
    private var horizontalCapture = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var scrollStart = 0
    private var currentPage = 0

    var pageListener: PageListener? = null
    var touchSlopPx: Int = 24

    /** Fired once per gesture when the user swipes up vertically. */
    var swipeUpListener: (() -> Unit)? = null

    private var verticalGestureMode = false

    constructor(context: Context) : super(context)
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

    fun pageWidth(): Int = width.coerceAtLeast(1)

    fun currentPage(): Int = currentPage.coerceIn(0, (childCount - 1).coerceAtLeast(0))

    fun pageAt(index: Int): View? =
        if (index in 0 until childCount) getChildAt(index) else null

    fun addPage(view: View, index: Int = childCount) {
        addView(view, index, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        notifyPage()
    }

    fun removePage(index: Int) {
        if (index in 0 until childCount) {
            removeViewAt(index)
            currentPage = currentPage.coerceIn(0, (childCount - 1).coerceAtLeast(0))
            snapTo(currentPage, animate = false)
            notifyPage()
        }
    }

    fun snapTo(page: Int, animate: Boolean = true) {
        val target = page.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val dx = target * pageWidth() - scrollX
        currentPage = target
        if (animate) {
            val intensity = prefsMotion
            val duration = (420 * intensity / 100.0).toInt().coerceIn(180, 800)
            scroller.startScroll(scrollX, 0, dx, 0, duration)
            postInvalidateOnAnimation()
        } else {
            scrollTo(target * pageWidth(), 0)
        }
        notifyPage()
    }

    var prefsMotion: Int = 50

    private fun notifyPage() {
        pageListener?.onPageChanged(currentPage, childCount)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.layout(i * w, 0, (i + 1) * w, b - t)
        }
        scrollTo(currentPage.coerceIn(0, (childCount - 1).coerceAtLeast(0)) * w, 0)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touching = true
                horizontalCapture = false
                downX = ev.x
                downY = ev.y
                lastX = ev.x
                if (!scroller.isFinished) {
                    scroller.abortAnimation()
                }
                velocityTracker?.recycle()
                velocityTracker = android.view.VelocityTracker.obtain()
                velocityTracker?.addMovement(ev)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!horizontalCapture && !verticalGestureMode) {
                    val dx = Math.abs(ev.x - downX)
                    val dy = ev.y - downY
                    if (dx > touchSlopPx && dx > Math.abs(dy) * 1.2f) {
                        horizontalCapture = true
                        scrollStart = scrollX
                    } else if (dy < -touchSlopPx * 2.5f && dx < touchSlopPx * 1.5f) {
                        // vertical swipe up: take over the gesture and fire once
                        verticalGestureMode = true
                    }
                }
                if (horizontalCapture || verticalGestureMode) {
                    velocityTracker?.addMovement(ev)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                if (verticalGestureMode) {
                    verticalGestureMode = false
                    swipeUpListener?.invoke()
                }
            }
        }
        return horizontalCapture || verticalGestureMode
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        velocityTracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (verticalGestureMode) return true
                if (!scroller.isFinished) scroller.abortAnimation()
                downX = ev.x
                lastX = ev.x
                scrollStart = scrollX
                velocityTracker?.recycle()
                velocityTracker = android.view.VelocityTracker.obtain()
                velocityTracker?.addMovement(ev)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (lastX - ev.x).toInt()
                lastX = ev.x
                scrollBy(dx, 0)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.computeCurrentVelocity(1000, 8000f)
                val vx = velocityTracker?.xVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null
                if (verticalGestureMode) {
                    verticalGestureMode = false
                    swipeUpListener?.invoke()
                    touching = false
                    horizontalCapture = false
                    return true
                }
                settleFling(vx)
                touching = false
                horizontalCapture = false
            }
        }
        return true
    }

    private fun settleFling(velocityX: Float) {
        val pw = pageWidth()
        val current = (scrollX + pw / 2) / pw
        var target = current
        if (Math.abs(velocityX) > 700f) {
            target = if (velocityX < 0) current + 1 else current - 1
        }
        target = target.coerceIn(0, (childCount - 1).coerceAtLeast(0))
        val dx = target * pw - scrollX
        val duration = (380 * prefsMotion / 100.0).toInt().coerceIn(150, 700)
        scroller.startScroll(scrollX, 0, dx, 0, duration)
        postInvalidateOnAnimation()
        currentPage = target
        notifyPage()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, 0)
            postInvalidateOnAnimation()
        } else {
            val page = (scrollX + pageWidth() / 2) / pageWidth()
            if (page != currentPage) {
                currentPage = page
                notifyPage()
            }
        }
    }
}

/** Vertical icon + label. Everything visual goes through here for consistency. */
class AppIconView : FrameLayout {

    constructor(context: Context) : super(context)

    var itemId: Long = -1

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun setHighlighted(highlight: Boolean) {
        scaleX = if (highlight) 1.12f else 1f
        scaleY = if (highlight) 1.12f else 1f
        invalidate()
    }
}
