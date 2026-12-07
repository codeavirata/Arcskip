package app.arcskip.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

enum class Icon { PLAY, GEAR, HELP, TROPHY, BAG, HOME, RESTART, BACK, CLOSE, DUEL, SHARE, HEART, AD, CHECK, EDIT, STAR, CALENDAR, TARGET, GEM, LOCK, RUBY, MUSIC, MUSIC_OFF, SPEAKER, SPEAKER_OFF }

/**
 * Icons drawn by hand on a 24 x 24 grid with paths, so they are sharp at any size, take the tint of the screen and cost no assets.
 * Outline icons use a 2 unit round stroke; PLAY, HEART and STAR are solid.
 */
class IconView(ctx: Context, icon: Icon, tint: Int = Ui.TEXT) : View(ctx) {
    var icon: Icon = icon
        set(v) { field = v; invalidate() }
    var tint: Int = tint
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val s = minOf(width, height) / 24f
        c.save()
        c.translate((width - 24f * s) / 2f, (height - 24f * s) / 2f)
        c.scale(s, s)
        draw(c, icon, tint, p, path, rect)
        c.restore()
    }

    companion object {
        /** Draw [icon] into the 24 x 24 box at the canvas origin. Shared with buttons that paint their own icon. */
        fun draw(c: Canvas, icon: Icon, tint: Int, p: Paint, path: Path, rect: RectF) {
            p.color = tint
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            path.reset()
            when (icon) {
                Icon.PLAY -> {
                    p.style = Paint.Style.FILL_AND_STROKE
                    p.strokeWidth = 1.6f
                    path.moveTo(8f, 5.2f); path.lineTo(19f, 12f); path.lineTo(8f, 18.8f); path.close()
                    c.drawPath(path, p)
                }
                Icon.GEAR -> {
                    c.drawCircle(12f, 12f, 3f, p)
                    c.drawCircle(12f, 12f, 7f, p)
                    for (i in 0 until 8) {
                        val a = i * 0.7853982f
                        val cs = Math.cos(a.toDouble()).toFloat()
                        val sn = Math.sin(a.toDouble()).toFloat()
                        c.drawLine(12f + cs * 7f, 12f + sn * 7f, 12f + cs * 10f, 12f + sn * 10f, p)
                    }
                }
                Icon.HELP -> {
                    c.drawCircle(12f, 12f, 9.5f, p)
                    p.style = Paint.Style.FILL
                    p.textAlign = Paint.Align.CENTER
                    p.typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    p.textSize = 14f
                    c.drawText("?", 0, 1, 12f, 17f, p)
                }
                Icon.TROPHY -> {
                    path.moveTo(7f, 4f); path.lineTo(17f, 4f); path.lineTo(17f, 9f)
                    path.cubicTo(17f, 12f, 14.8f, 14f, 12f, 14f)
                    path.cubicTo(9.2f, 14f, 7f, 12f, 7f, 9f); path.close()
                    path.moveTo(7f, 6f); path.cubicTo(3f, 6f, 3f, 11f, 7.4f, 11.4f)
                    path.moveTo(17f, 6f); path.cubicTo(21f, 6f, 21f, 11f, 16.6f, 11.4f)
                    path.moveTo(12f, 14f); path.lineTo(12f, 18f)
                    path.moveTo(8f, 20f); path.lineTo(16f, 20f)
                    c.drawPath(path, p)
                }
                Icon.BAG -> {
                    rect.set(4.5f, 8f, 19.5f, 20.5f)
                    c.drawRoundRect(rect, 3f, 3f, p)
                    path.moveTo(8.5f, 8f); path.cubicTo(8.5f, 3.5f, 15.5f, 3.5f, 15.5f, 8f)
                    c.drawPath(path, p)
                }
                Icon.HOME -> {
                    path.moveTo(3.5f, 11.5f); path.lineTo(12f, 4f); path.lineTo(20.5f, 11.5f)
                    path.moveTo(6f, 10f); path.lineTo(6f, 20f); path.lineTo(18f, 20f); path.lineTo(18f, 10f)
                    path.moveTo(10f, 20f); path.lineTo(10f, 14f); path.lineTo(14f, 14f); path.lineTo(14f, 20f)
                    c.drawPath(path, p)
                }
                Icon.RESTART -> {
                    rect.set(5f, 5f, 19f, 19f)
                    c.drawArc(rect, -60f, 290f, false, p)
                    path.moveTo(15.5f, 2.5f); path.lineTo(17.2f, 6.4f); path.lineTo(13f, 7.2f)
                    c.drawPath(path, p)
                }
                Icon.BACK -> {
                    path.moveTo(15f, 4.5f); path.lineTo(7.5f, 12f); path.lineTo(15f, 19.5f)
                    c.drawPath(path, p)
                }
                Icon.CLOSE -> {
                    c.drawLine(6f, 6f, 18f, 18f, p)
                    c.drawLine(18f, 6f, 6f, 18f, p)
                }
                Icon.DUEL -> {
                    c.drawCircle(8.5f, 12f, 5.5f, p)
                    c.drawCircle(15.5f, 12f, 5.5f, p)
                }
                Icon.SHARE -> {
                    p.style = Paint.Style.FILL
                    c.drawCircle(6f, 12f, 2.6f, p)
                    c.drawCircle(18f, 5.5f, 2.6f, p)
                    c.drawCircle(18f, 18.5f, 2.6f, p)
                    p.style = Paint.Style.STROKE
                    c.drawLine(7.8f, 11f, 16.2f, 6.5f, p)
                    c.drawLine(7.8f, 13f, 16.2f, 17.5f, p)
                }
                Icon.HEART -> {
                    p.style = Paint.Style.FILL
                    path.moveTo(12f, 21f)
                    path.cubicTo(5f, 15f, 3f, 10f, 6f, 6.5f)
                    path.cubicTo(8.5f, 4f, 11f, 5f, 12f, 7.5f)
                    path.cubicTo(13f, 5f, 15.5f, 4f, 18f, 6.5f)
                    path.cubicTo(21f, 10f, 19f, 15f, 12f, 21f)
                    path.close()
                    c.drawPath(path, p)
                }
                Icon.AD -> {
                    rect.set(3f, 5.5f, 21f, 18.5f)
                    c.drawRoundRect(rect, 3.5f, 3.5f, p)
                    p.style = Paint.Style.FILL
                    path.moveTo(10f, 9f); path.lineTo(15f, 12f); path.lineTo(10f, 15f); path.close()
                    c.drawPath(path, p)
                }
                Icon.LOCK -> {
                    rect.set(5f, 10.5f, 19f, 20.5f)
                    c.drawRoundRect(rect, 2f, 2f, p)
                    path.moveTo(8f, 10.5f); path.lineTo(8f, 8f); path.cubicTo(8f, 2.5f, 16f, 2.5f, 16f, 8f); path.lineTo(16f, 10.5f)
                    c.drawPath(path, p)
                    c.drawLine(12f, 14f, 12f, 17f, p)
                }
                Icon.RUBY -> {
                    // a faceted red stone, solid with light facets: clearly not the outline Star Shard
                    p.style = Paint.Style.FILL
                    path.moveTo(12f, 2.5f); path.lineTo(20f, 8f); path.lineTo(17f, 19f); path.lineTo(12f, 21.5f); path.lineTo(7f, 19f); path.lineTo(4f, 8f); path.close()
                    c.drawPath(path, p)
                    p.style = Paint.Style.STROKE
                    p.strokeWidth = 1.2f
                    p.color = Color.argb(160, 0, 0, 0)
                    path.reset()
                    path.moveTo(4f, 8f); path.lineTo(20f, 8f); path.moveTo(12f, 2.5f); path.lineTo(9f, 8f); path.lineTo(12f, 21.5f); path.moveTo(12f, 2.5f); path.lineTo(15f, 8f); path.lineTo(12f, 21.5f)
                    c.drawPath(path, p)
                }
                Icon.MUSIC, Icon.MUSIC_OFF -> {
                    path.moveTo(9f, 17.5f); path.lineTo(9f, 5f); path.lineTo(19f, 3.5f); path.lineTo(19f, 15.5f)
                    c.drawPath(path, p)
                    p.style = Paint.Style.FILL
                    c.drawCircle(6.6f, 17.6f, 2.6f, p)
                    c.drawCircle(16.6f, 15.6f, 2.6f, p)
                    if (icon == Icon.MUSIC_OFF) { p.style = Paint.Style.STROKE; p.strokeWidth = 2.4f; c.drawLine(3.5f, 3.5f, 20.5f, 20.5f, p) }
                }
                Icon.SPEAKER, Icon.SPEAKER_OFF -> {
                    path.moveTo(4f, 9.5f); path.lineTo(8f, 9.5f); path.lineTo(13f, 5.5f); path.lineTo(13f, 18.5f); path.lineTo(8f, 14.5f); path.lineTo(4f, 14.5f); path.close()
                    c.drawPath(path, p)
                    if (icon == Icon.SPEAKER) {
                        rect.set(11f, 7.5f, 19f, 16.5f); c.drawArc(rect, -50f, 100f, false, p)
                        rect.set(11f, 3.5f, 23f, 20.5f); c.drawArc(rect, -50f, 100f, false, p)
                    } else {
                        c.drawLine(16f, 9.5f, 21f, 14.5f, p); c.drawLine(21f, 9.5f, 16f, 14.5f, p)
                    }
                }
                Icon.CHECK -> {
                    path.moveTo(5f, 12.5f); path.lineTo(10f, 17.5f); path.lineTo(19f, 7f)
                    c.drawPath(path, p)
                }
                Icon.EDIT -> {
                    path.moveTo(4.5f, 19.5f); path.lineTo(5.5f, 15f); path.lineTo(15.5f, 5f); path.lineTo(19f, 8.5f); path.lineTo(9f, 18.5f); path.close()
                    c.drawPath(path, p)
                }
                Icon.CALENDAR -> {
                    rect.set(4f, 5.5f, 20f, 20f)
                    c.drawRoundRect(rect, 3f, 3f, p)
                    c.drawLine(4f, 10f, 20f, 10f, p)
                    c.drawLine(8.5f, 3.5f, 8.5f, 7.5f, p)
                    c.drawLine(15.5f, 3.5f, 15.5f, 7.5f, p)
                    p.style = Paint.Style.FILL
                    c.drawCircle(12f, 15f, 1.8f, p)
                }
                Icon.TARGET -> {
                    c.drawCircle(12f, 12f, 9f, p)
                    c.drawCircle(12f, 12f, 5f, p)
                    p.style = Paint.Style.FILL
                    c.drawCircle(12f, 12f, 1.6f, p)
                }
                Icon.GEM -> {
                    path.moveTo(7f, 4.5f); path.lineTo(17f, 4.5f); path.lineTo(21f, 10f); path.lineTo(12f, 20.5f); path.lineTo(3f, 10f); path.close()
                    path.moveTo(3f, 10f); path.lineTo(21f, 10f)
                    path.moveTo(9.5f, 4.5f); path.lineTo(12f, 10f); path.lineTo(14.5f, 4.5f)
                    c.drawPath(path, p)
                }
                Icon.STAR -> {
                    p.style = Paint.Style.FILL
                    for (i in 0 until 10) {
                        val r = if (i % 2 == 0) 10f else 4.4f
                        val a = -1.5707964f + i * 0.62831855f
                        val x = 12f + Math.cos(a.toDouble()).toFloat() * r
                        val y = 12.6f + Math.sin(a.toDouble()).toFloat() * r
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                    c.drawPath(path, p)
                }
            }
        }
    }
}
