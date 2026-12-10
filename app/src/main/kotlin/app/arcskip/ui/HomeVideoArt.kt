package app.arcskip.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import app.arcskip.R

/**
 * The Home emblem: the planet with its glowing orb, orbit trails and comets, as a muted 9-second seamless loop baked into res/raw.
 * The clip is square and its edges already fade into the Home background colour, so it simply sits on the page with no frame.
 *
 * A still of the same artwork (res/drawable-nodpi/home_art_poster.webp) is always drawn underneath. It is what shows while the player starts, when the
 * system has animations turned off, and if the player cannot start at all, so a device without video support still shows the same picture.
 * The player only runs while this view is on screen: it is released the moment the Home page is detached or the surface goes away.
 */
class HomeVideoArt(ctx: Context) : FrameLayout(ctx) {
    private val poster = Poster(ctx)
    private val video = Square(ctx)
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var texture: SurfaceTexture? = null
    private var prepared = false
    private var attached = false
    private var windowShown = true
    private var failed = false

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        addView(poster, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        video.alpha = 0f
        addView(video, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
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

    /** A view that keeps a square of the biggest side that fits: the clip is square, and square is how it is shown. */
    private class Square(ctx: Context) : TextureView(ctx) {
        override fun onMeasure(wSpec: Int, hSpec: Int) {
            val s = minOf(View.MeasureSpec.getSize(wSpec), View.MeasureSpec.getSize(hSpec))
            setMeasuredDimension(s, s)
        }
    }

    /** The still, centred and square like the clip. */
    private class Poster(ctx: Context) : View(ctx) {
        private val pic = try { ctx.getDrawable(R.drawable.home_art_poster) } catch (t: Throwable) { null }

        override fun onDraw(c: Canvas) {
            val d = pic ?: return
            val s = minOf(width, height)
            val l = (width - s) / 2
            val t = (height - s) / 2
            d.setBounds(l, t, l + s, t + s)
            d.draw(c)
        }
    }

    companion object {
        /** The video emblem when its still is in the app, the drawn orbit emblem otherwise. */
        fun create(ctx: Context): View =
            if (try { ctx.getDrawable(R.drawable.home_art_poster) != null } catch (t: Throwable) { false }) HomeVideoArt(ctx) else HomeArt(ctx)
    }
}
