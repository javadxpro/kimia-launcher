package com.kimia.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView

/**
 * Window-internal drag & drop: long-press on an icon lifts it into a floating
 * drag view inside the activity's root layout; drop targets report cells.
 */
class DragController(
    private val context: Context,
    private val root: ViewGroup,
) {

    interface DropTarget {
        /** @return true when this target consumed the drop. */
        fun onDrop(dragTag: Any, screenX: Float, screenY: Float): Boolean

        fun onHover(dragTag: Any, screenX: Float, screenY: Float)

        fun onDragExit()
    }

    private var dragView: ImageView? = null
    private var dragTag: Any? = null
    private var targets: MutableList<DropTarget> = mutableListOf()
    private var downX = 0f
    private var downY = 0f
    private var scale = 1.05f

    val isDragging: Boolean get() = dragView != null

    fun setTargets(list: List<DropTarget>) {
        targets = list.toMutableList()
    }

    /** Starts dragging the given bitmap; tag identifies the payload. */
    fun startDrag(source: View, bitmap: Bitmap, tag: Any, touchX: Float, touchY: Float) {
        cancelDrag()
        dragTag = tag
        val loc = IntArray(2)
        source.getLocationOnScreen(loc)
        val rootLoc = IntArray(2)
        root.getLocationOnScreen(rootLoc)

        val view = ImageView(context)
        view.setImageBitmap(bitmap)
        view.scaleType = ImageView.ScaleType.FIT_CENTER
        val lp = FrameLayout.LayoutParams(bitmap.width, bitmap.height, Gravity.TOP or Gravity.START)
        root.addView(view, lp)
        view.x = (loc[0] - rootLoc[0]) + touchX - bitmap.width / 2f
        view.y = (loc[1] - rootLoc[1]) + touchY - bitmap.height / 2f
        view.alpha = 0.9f
        view.scaleX = scale
        view.scaleY = scale
        view.animate().scaleX(1.15f).scaleY(1.15f).setDuration(160)
            .setInterpolator(SpringInterpolator()).start()
        dragView = view
        downX = view.x
        downY = view.y
    }

    /** Move the drag view; called on touch move while dragging. */
    fun moveDrag(x: Float, y: Float) {
        val view = dragView ?: return
        view.x = x - view.layoutParams.width / 2f
        view.y = y - view.layoutParams.height / 2f
        for (t in targets) t.onHover(dragTag!!, view.x, view.y)
    }

    /** Ends the drag, returning true if a target consumed it. */
    fun finishDrag(x: Float, y: Float): Boolean {
        val view = dragView ?: return false
        var consumed = false
        for (t in targets) {
            if (t.onDrop(dragTag!!, view.x, view.y)) {
                consumed = true
                break
            }
        }
        val finalView = view
        val finalTag = dragTag
        dragView = null
        dragTag = null
        if (!consumed) {
            // spring back to origin then remove
            finalView.animate()
                .x(downX).y(downY)
                .setDuration(240)
                .setInterpolator(SpringInterpolator())
                .withEndAction { root.removeView(finalView) }
                .start()
        } else {
            finalView.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(120)
                .withEndAction { root.removeView(finalView) }
                .start()
        }
        if (!consumed && finalTag is WorkspaceDragData) {
            // caller decides; we only report
        }
        return consumed
    }

    fun cancelDrag() {
        dragView?.let { root.removeView(it) }
        dragView = null
        dragTag = null
        for (t in targets) t.onDragExit()
    }

    /** Payload describing a draggable workspace or drawer item. */
    class WorkspaceDragData(
        val kind: Kind,
        val item: com.kimia.launcher.data.WorkspaceItem?,
        val pkg: String,
        val componentFlat: String,
        val label: String,
    ) {
        enum class Kind { WORKSPACE_APP, WORKSPACE_FOLDER, DRAWER_APP }
    }

    companion object {
        /** Standard long-press duration used to lift icons. */
        const val LONG_PRESS_MS = 320L
    }
}

/** Attach a drag-friendly long-press + move pipeline to any icon view. */
class DragGestureHelper(
    private val root: ViewGroup,
    private val controller: DragController,
) {
    private var downTime = 0L
    private var downX = 0f
    private var downY = 0f
    private var lifted = false
    private var pendingBitmap: Bitmap? = null
    private var pendingTag: Any? = null

    fun onTouchEvent(v: View, ev: MotionEvent, provide: () -> Pair<Bitmap, Any>?): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downTime = System.currentTimeMillis()
                downX = ev.x
                downY = ev.y
                lifted = false
                pendingBitmap = null
                pendingTag = null
            }
            MotionEvent.ACTION_MOVE -> {
                if (!lifted && System.currentTimeMillis() - downTime >= DragController.LONG_PRESS_MS) {
                    val pair = provide()
                    if (pair != null) {
                        pendingBitmap = pair.first
                        pendingTag = pair.second
                        controller.startDrag(v, pair.first, pair.second, ev.x, ev.y)
                        lifted = true
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    }
                }
                if (lifted) {
                    val loc = IntArray(2)
                    v.getLocationOnScreen(loc)
                    val rootLoc = IntArray(2)
                    root.getLocationOnScreen(rootLoc)
                    controller.moveDrag((loc[0] - rootLoc[0]) + ev.x, (loc[1] - rootLoc[1]) + ev.y)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (lifted) {
                    val loc = IntArray(2)
                    v.getLocationOnScreen(loc)
                    val rootLoc = IntArray(2)
                    root.getLocationOnScreen(rootLoc)
                    controller.finishDrag((loc[0] - rootLoc[0]) + ev.x, (loc[1] - rootLoc[1]) + ev.y)
                    lifted = false
                    return true
                }
            }
        }
        return lifted
    }
}
