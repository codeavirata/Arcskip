import android.graphics.Canvas
import android.graphics.Paint
import app.arcskip.design.Theme
import app.arcskip.engine.render.CosmeticFx
import app.arcskip.engine.render.OrbStyles
import app.arcskip.engine.render.Sprites
import java.awt.Color as JColor
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Dev-only: the six loadouts (orb + trail + glow) drawn by the real classes, one per row, flying right at 2x -> /tmp/preview/cosmetics.png. */
fun main() {
    System.setProperty("java.awt.headless", "true")
    File("/tmp/preview").mkdirs()
    val w = 1080; val rowH = 190; val names = arrayOf("Neutron Star (Pro)", "Glowing Firewall (Rubies)", "Valkyrie Interceptor (Pro)", "Sovereign Crown (Founder)", "Solar Eclipse (Founder)", "Quantum Prism (Rubies)")
    val img = BufferedImage(w, rowH * 6 + 20, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    val c = Canvas(g)
    val sprites = Sprites()
    sprites.sync()
    val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Theme.VOID_EDGE }
    c.drawRect(0f, 0f, w.toFloat(), img.height.toFloat(), bg)
    val n = Theme.RIBBON_SAMPLES
    val xs = FloatArray(n); val ys = FloatArray(n)
    for (row in 0 until 6) {
        val style = row + 1
        val cy = 20f + row * rowH + rowH / 2f
        // logical units: draw at 2x
        c.save()
        c.translate(0f, cy)
        c.scale(2f, 2f)
        val headX = 380f
        for (k in 0 until n) { xs[k] = headX - k * 4.2f; ys[k] = (Math.sin((headX - k * 4.2f) * 0.045 + row).toFloat()) * 7f }
        val hy = ys[0]
        val heading = Math.atan2((ys[0] - ys[1]).toDouble(), (xs[0] - xs[1]).toDouble()).toFloat()
        CosmeticFx.trail(c, sprites, style, xs, ys, n, 19f, 1f, false, 0.7f)
        CosmeticFx.glow(c, sprites, style, headX, hy, 19f, 1f, false, true, heading, 0.7f)
        OrbStyles.draw(c, 7 + style, headX, hy, 19f, 0xFFFFFFFF.toInt(), heading, 0.7f, 1f)
        c.restore()
    }
    g.transform = java.awt.geom.AffineTransform()
    g.font = Font("SansSerif", Font.PLAIN, 22)
    g.color = JColor(0xF1, 0xF5, 0xF9, 200)
    for (row in 0 until 6) g.drawString("${row + 1} ${names[row]}", 20, 40 + row * rowH)
    ImageIO.write(img, "png", File("/tmp/preview/cosmetics.png"))
    println("cosmetics done")
}
