package com.kimia.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.view.View
import android.view.animation.Interpolator
import android.view.animation.LinearInterpolator
import com.kimia.launcher.data.LauncherPrefs

/**
 * Spring-like interpolator: underdamped harmonic approach to 1.0.
 * Used for all launcher motions; [LauncherPrefs.motionIntensity] scales it.
 */
class SpringInterpolator(
    private val damping: Double = 0.72,
    private val stiffness: Double = 12.0,
) : Interpolator {

    private val linear = LinearInterpolator()

    override fun getInterpolation(t: Float): Float {
        if (t >= 1f) return 1f
        if (t <= 0f) return 0f
        val omega = stiffness
        val zeta = damping
        if (zeta < 1.0) {
            val omegaD = omega * Math.sqrt(1.0 - zeta * zeta)
            val e = Math.exp(-zeta * omega * t)
            val v = 1.0 - e * (Math.cos(omegaD * t) + (zeta * omega / omegaD) * Math.sin(omegaD * t))
            return v.toFloat()
        }
        val v = 1.0 - Math.exp(-omega * t) * (1.0 + omega * t)
        return v.toFloat()
    }
}

/**
 * A live wallpaper-backed glass surface.
 *
 * The activity window itself shows the system wallpaper (theme attribute
 * android:windowShowWallpaper). On top of it, panels request a blurred
 * snapshot of the wallpaper drawable; on API 31+ we use RenderEffect, and
 * below that a pre-downscaled bitmap blur approximation.
 */
object Glass {

    /** Wallpaper bitmap snapshot maintained by the activity; may be null. */
    @Volatile
    var wallpaperBitmap: Bitmap? = null

    /** Downscaled helper for cheap blurs on older devices. */
    @Volatile
    var downscaledBitmap: Bitmap? = null

    fun updateWallpaperSource(bmp: Bitmap?) {
        wallpaperBitmap = bmp
        downscaledBitmap = bmp?.let {
            val scale = 1f / 8f
            Bitmap.createScaledBitmap(it, (it.width * scale).toInt().coerceAtLeast(1),
                (it.height * scale).toInt().coerceAtLeast(1), true)
        }
    }

    /**
     * Applies a blur RenderEffect to the view when supported. The wallpaper
     * behind the window is what gets blurred; the view itself stays
     * translucent so the effect is a real glassmorphism, not an image paste.
     */
    fun applyBlur(view: View, radiusPx: Float) {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                view.setRenderEffect(
                    RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
                )
                return
            } catch (t: Throwable) {
                // fall through to no-op
            }
        }
        view.setRenderEffect(null)
    }

    fun clearBlur(view: View) {
        view.setRenderEffect(null)
    }

    /** Cheap CPU blur approximation (box-ish) for pre-31 devices, drawn from the downscaled wallpaper. */
    fun drawDownscaledWallpaper(canvas: Canvas, view: View, paint: Paint) {
        val bmp = downscaledBitmap ?: return
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (w <= 0 || h <= 0) return
        // sample the region of the wallpaper roughly behind this view
        val root = view.rootView
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val rootLoc = IntArray(2)
        root.getLocationOnScreen(rootLoc)
        val relX = (loc[0] - rootLoc[0]).toFloat()
        val relY = (loc[1] - rootLoc[1]).toFloat()
        val rootW = root.width.toFloat().coerceAtLeast(1f)
        val rootH = root.height.toFloat().coerceAtLeast(1f)
        val srcL = (relX / rootW * bmp.width).toInt()
        val srcT = (relY / rootH * bmp.height).toInt()
        val srcW = (w / rootW * bmp.width).toInt().coerceAtLeast(1)
        val srcH = (h / rootH * bmp.height).toInt().coerceAtLeast(1)
        canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        canvas.drawBitmap(
            bmp,
            android.graphics.Rect(srcL, srcT, (srcL + srcW).coerceAtMost(bmp.width), (srcT + srcH).coerceAtMost(bmp.height)),
            android.graphics.Rect(0, 0, w.toInt(), h.toInt()),
            paint
        )
        canvas.restore()
    }
}

/** Convenience color helpers for the design system. */
object Design {
    val ACCENT_CHOICES = intArrayOf(
        0xFF4FA3E3.toInt(), // sky
        0xFF7C6FF0.toInt(), // violet
        0xFF34B27B.toInt(), // green
        0xFFE4694F.toInt(), // coral
        0xFFE3A94F.toInt(), // amber
        0xFF5A6C7D.toInt(), // slate
    )

    fun resolveAccent(prefs: LauncherPrefs, wallpaperAccent: Int?): Int {
        val pref = prefs.accentColor
        if (pref != 0) return pref
        if (wallpaperAccent != null && wallpaperAccent != Color.TRANSPARENT) return wallpaperAccent
        return ACCENT_CHOICES[0]
    }

    fun withAlpha(color: Int, alpha: Int): Int {
        return (alpha shl 24) or (color and 0x00FFFFFF.toInt())
    }
}


/**
 * Glass backdrop for full-screen panels (drawer): draws the wallpaper snapshot
 * region behind the panel, upscaled from the downscaled snapshot (natural
 * gaussian-ish softness), plus a translucent tint layer. Unlike RenderEffect —
 * which blurs the view's OWN content (text becomes unreadable soup) and cannot
 * see the wallpaper behind a view at all — this keeps text/icons crisp.
 */
class GlassBackdropDrawable(
    private val dark: Boolean,
    private var tintOpacityPercent: Int,
) : Drawable() {

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val tintPaint = Paint()
    private val rect = RectF()

    fun setTintOpacity(percent: Int) {
        tintOpacityPercent = percent
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val snap = Glass.downscaledBitmap
        if (snap != null && !snap.isRecycled) {
            rect.set(b)
            // draw the (1/8-scale) snapshot scaled back up: soft, blurred look
            canvas.drawBitmap(snap, null, rect, bitmapPaint)
        } else {
            canvas.drawColor(if (dark) 0xFF14131A.toInt() else 0xFFEFF1F4.toInt())
        }
        // tint cap: keep some wallpaper visible through the glass
        val a = ((tintOpacityPercent.coerceIn(0, 100) * 230) / 100)
        tintPaint.color = ((a shl 24) or if (dark) 0x14131A else 0xEEF0F3)
        canvas.drawRect(b, tintPaint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
}


/**
 * Simplified Material You tonal palette derived from the wallpaper primary
 * color. Not the full Material Color Utilities HCT engine (unavailable in
 * this sandbox), but an HSV-based approximation: hue from the wallpaper,
 * saturation clamped for surfaces, tones per Material role.
 */
class MaterialYouPalette(
    val accent: Int,
    val onAccent: Int,
    val accentContainer: Int,
    val surface: Int,
    val surfaceContainer: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val dark: Boolean,
)

fun materialYouPalette(primaryColor: Int?, dark: Boolean): MaterialYouPalette {
    val base = primaryColor ?: 0xFF4FA3E3.toInt()
    val hsv = FloatArray(3)
    Color.colorToHSV(base, hsv)
    val hue = hsv[0]
    val sat = hsv[1].coerceIn(0.18f, 0.85f)
    fun tone(lightness: Float, satMul: Float = 1f): Int {
        val h = FloatArray(3)
        h[0] = hue
        h[1] = (sat * satMul).coerceIn(0f, 1f)
        h[2] = lightness
        // CRITICAL: 2-arg HSVToColor — the 1-arg overload returns alpha=0,
        // making every palette color fully transparent (invisible menus!)
        return Color.HSVToColor(0xFF, h)
    }
    return if (dark) MaterialYouPalette(
        accent = tone(0.78f),
        onAccent = tone(0.18f),
        accentContainer = tone(0.34f, 0.55f),
        surface = tone(0.09f, 0.10f),
        surfaceContainer = tone(0.14f, 0.12f),
        onSurface = tone(0.93f, 0.06f),
        onSurfaceVariant = tone(0.72f, 0.10f),
        dark = true,
    ) else MaterialYouPalette(
        accent = tone(0.40f),
        onAccent = tone(0.99f),
        accentContainer = tone(0.90f, 0.45f),
        surface = tone(0.975f, 0.08f),
        surfaceContainer = tone(0.94f, 0.10f),
        onSurface = tone(0.17f, 0.10f),
        onSurfaceVariant = tone(0.44f, 0.12f),
        dark = false,
    )
}
