package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import app.arcskip.R

/**
 * The Home emblem: the planet with its glowing orb and golden orbit, as a muted 8-second seamless loop baked into res/raw. The meteoroids are
 * not in the clip: they are drawn live over it by [Meteors], so they really fly across.
 * The clip is a square with a flat dark blue behind the planet. The page behind it is a gradient with stars, so no single blue can match it: the
 * dark of the picture is made see-through instead ([keyOutDark]), and only the planet, the rings and the sparks are laid over the page.
 *
 * A still of the same artwork (res/drawable-nodpi/home_art_poster.webp) is always drawn underneath. It is what shows while the player starts, when the
 * system has animations turned off, and if the player cannot start at all, so a device without video support still shows the same picture.
 * The player only runs while this view is on screen: it is released the moment the Home page is detached or the surface goes away.
 */
class HomeVideoArt(ctx: Context) : FrameLayout(ctx) {
    private val picture = FrameLayout(ctx)
    private val poster = Poster(ctx)
    private val video = Square(ctx)
    private val meteors = Meteors(ctx)
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var texture: SurfaceTexture? = null
    private var prepared = false
    private var attached = false
    private var windowShown = true
    private var failed = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        picture.setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = keyOutDark() })
        addView(picture, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        picture.addView(poster, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        video.alpha = 0f
        picture.addView(video, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        addView(meteors, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        video.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) { texture = surface; startPlayer() }
            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean { stopPlayer(); texture = null; return true }
            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        startPlayer()
    }

    override fun onDetachedFromWindow() {
        attached = false
        stopPlayer()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        windowShown = visibility == View.VISIBLE
        val p = player
        if (p == null) { if (windowShown) startPlayer(); return }
        try {
            if (!windowShown) { if (p.isPlaying) p.pause() } else if (prepared) p.start()
        } catch (t: Throwable) { stopPlayer(); failed = true }
    }

    private fun startPlayer() {
        if (player != null || failed || !attached || !windowShown) return
        // animations turned off in the system settings: keep the still picture
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val tex = texture ?: return
        var fd: android.content.res.AssetFileDescriptor? = null
        try {
            fd = resources.openRawResourceFd(R.raw.home_loop) ?: run { failed = true; return }
            val s = Surface(tex)
            val p = MediaPlayer()
            surface = s
            player = p
            p.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            p.setSurface(s)
            p.isLooping = true
            p.setVolume(0f, 0f)
            p.setOnInfoListener { _, what, _ ->
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) video.animate().alpha(1f).setDuration(500L).start()
                false
            }
            p.setOnErrorListener { _, _, _ -> failed = true; stopPlayer(); true }
            p.setOnPreparedListener { m -> prepared = true; if (attached && windowShown) m.start() }
            p.prepareAsync()
        } catch (t: Throwable) {
            failed = true
            stopPlayer()
        } finally {
            try { fd?.close() } catch (t: Throwable) { }
        }
    }

    private fun stopPlayer() {
        prepared = false
        val p = player
        player = null
        try { p?.setOnInfoListener(null); p?.setOnErrorListener(null); p?.setOnPreparedListener(null) } catch (t: Throwable) { }
        try { p?.reset() } catch (t: Throwable) { }
        try { p?.release() } catch (t: Throwable) { }
        try { surface?.release() } catch (t: Throwable) { }
        surface = null
        video.alpha = 0f
    }

    /**
     * A view that keeps the clip's square: 84 percent of the width, never taller than the room and never above 380dp. It asks for no height of
     * its own: Home scrolls, and a scrolling page first asks every view how tall it would like to be. An answer of "302dp" there made the page
     * taller than the window whenever a banner was up, and pushed Play under the tabs instead of making the emblem smaller.
     */
    private class Square(ctx: Context) : TextureView(ctx) {
        private val d = ctx.resources.displayMetrics.density
        override fun onMeasure(wSpec: Int, hSpec: Int) {
            if (View.MeasureSpec.getMode(hSpec) == View.MeasureSpec.UNSPECIFIED) return setMeasuredDimension(1, 1)
            val s = side(View.MeasureSpec.getSize(wSpec), View.MeasureSpec.getSize(hSpec), d)
            setMeasuredDimension(s, s)
        }
    }

    /** The still, centred and square like the clip. */
    private class Poster(ctx: Context) : View(ctx) {
        private val pic = try { ctx.getDrawable(R.drawable.home_art_poster) } catch (t: Throwable) { null }

        private val dens = ctx.resources.displayMetrics.density

        override fun onDraw(c: Canvas) {
            val d = pic ?: return
            val s = side(width, height, dens)
            val l = (width - s) / 2
            val t = (height - s) / 2
            d.setBounds(l, t, l + s, t + s)
            d.draw(c)
        }
    }

    /** Flying specks of ice: a few blue-white meteoroids that streak across the emblem's area on a fixed 8.25 s schedule, drawn live. */
    private class Meteors(ctx: Context) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, intArrayOf(0xB0A8DCFF.toInt(), 0x40508CFF, 0), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
        private var anim: ValueAnimator? = null
        private var t = 0f

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (!ValueAnimator.areAnimatorsEnabled()) return
            val t0 = SystemClock.uptimeMillis()
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 1000
                repeatCount = ValueAnimator.INFINITE
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { t = ((SystemClock.uptimeMillis() - t0) / 1000f) % LOOP_S; invalidate() }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            anim?.cancel()
            anim = null
            super.onDetachedFromWindow()
        }

        override fun onDraw(c: Canvas) {
            if (anim == null) return
            val w = width.toFloat()
            val h = height.toFloat()
            if (w < 8f || h < 8f) return
            for (m in SCHEDULE) {
                // spawn time, lane (fraction of the height at the right edge), angle below horizontal, speed dp/s, tail dp, head radius dp, brightness
                var age = t - m[0]
                if (age < 0f) age += LOOP_S
                if (age > LIFE_S) continue
                val th = Math.toRadians(m[2].toDouble())
                val dx = -Math.cos(th).toFloat()
                val dy = Math.sin(th).toFloat()
                val x = w + 40f * d + dx * m[3] * d * age
                val y = m[1] * h + dy * m[3] * d * age
                val env = minOf(1f, age / 0.15f) * minOf(1f, (LIFE_S - age) / 0.35f) * m[6]
                val tail = m[4] * d
                val hr = m[5] * d
                val n = 24
                for (k in 0 until n) {
                    val f = k / n.toFloat()
                    val a = env * Math.pow((1f - f).toDouble(), 1.6).toFloat()
                    val r = maxOf(0.35f * d, hr * Math.pow((1f - f).toDouble(), 0.8).toFloat() * 0.75f)
                    dot.color = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or (0x78 + (0x87 * (1f - f)).toInt() shl 16) or (0xD2 + (0x2D * (1f - f)).toInt() shl 8) or 0xFF
                    c.drawCircle(x - dx * tail * f, y - dy * tail * f, r, dot)
                }
                halo.alpha = (env * 140f).toInt().coerceIn(0, 255)
                c.save()
                c.translate(x, y)
                c.scale(hr * 3.2f, hr * 3.2f)
                c.drawCircle(0f, 0f, 1f, halo)
                c.restore()
                dot.color = ((env * 255f).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
                c.drawCircle(x, y, maxOf(1f, hr * 0.8f), dot)
            }
        }

        companion object {
            const val LOOP_S = 8.25f
            const val LIFE_S = 1.45f
            val SCHEDULE = arrayOf(
                floatArrayOf(0.2f, 0.12f, 24f, 320f, 85f, 2.5f, 1.0f),
                floatArrayOf(1.3f, 0.41f, 20f, 260f, 60f, 1.8f, 0.8f),
                floatArrayOf(2.5f, 0.05f, 27f, 360f, 100f, 2.8f, 1.0f),
                floatArrayOf(3.6f, 0.72f, 18f, 280f, 65f, 1.9f, 0.75f),
                floatArrayOf(4.6f, 0.22f, 23f, 340f, 90f, 2.6f, 0.95f),
                floatArrayOf(5.8f, 0.0f, 26f, 300f, 75f, 2.2f, 0.9f),
                floatArrayOf(6.7f, 0.57f, 21f, 270f, 55f, 1.7f, 0.7f),
            )
        }
    }

    companion object {
        /** Red + green + blue of the picture's flat background, with a little room for video noise: this and anything darker is not drawn. */
        private const val DARK_SUM = 48f
        /** Red + green + blue from which the picture covers the page completely. In between it fades. */
        private const val SOLID_SUM = 110f

        /** Turns brightness into opacity and leaves the colours alone. */
        private fun keyOutDark(): ColorMatrixColorFilter {
            val gain = 255f / (SOLID_SUM - DARK_SUM)
            return ColorMatrixColorFilter(floatArrayOf(
                1f, 0f, 0f, 0f, 0f,
                0f, 1f, 0f, 0f, 0f,
                0f, 0f, 1f, 0f, 0f,
                gain, gain, gain, 0f, -gain * DARK_SUM,
            ))
        }

        /** The square the clip is shown in, inside a [w] x [h] area. */
        fun side(w: Int, h: Int, d: Float): Int = minOf(h, (w * 0.84f).toInt(), (380f * d).toInt()).coerceAtLeast(1)

        /** The video emblem when its still is in the app, the drawn orbit emblem otherwise. */
        fun create(ctx: Context): View =
            if (try { ctx.getDrawable(R.drawable.home_art_poster) != null } catch (t: Throwable) { false }) HomeVideoArt(ctx) else HomeArt(ctx)
    }
}
