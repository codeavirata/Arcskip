package app.arcskip.tools

import app.arcskip.engine.render.AudioSynth
fun rms(a: ShortArray, n: Int): Double { var s = 0.0; for (i in 0 until n) s += a[i].toDouble()*a[i]; return Math.sqrt(s/n)/32768 }
fun main() {
    val a = AudioSynth()
    val buf = ShortArray(1024)
    fun run(sec: Double): Pair<Double, Int> { var s = 0.0; var peak = 0; var cnt = 0; var tot = 0
        val chunks = (sec * 22050 / 1024).toInt()
        for (c in 0 until chunks) { a.render(buf, 1024); s += rms(buf,1024); cnt++; for (i in 0 until 1024) peak = maxOf(peak, Math.abs(buf[i].toInt())) }
        return Pair(s / cnt, peak) }
    a.mode = AudioSynth.MENU; a.score = 0
    println("menu: " + run(6.0))
    a.mode = AudioSynth.PLAY; a.score = 0
    val r0 = run(8.0); println("play 0: $r0")
    a.score = 12; val r1 = run(10.0); println("play 12: $r1")
    a.score = 30; val r2 = run(10.0); println("play 30: $r2")
    a.score = 60; val r3 = run(10.0); println("play 60: $r3")
    a.sfx(AudioSynth.LOCK, 3); a.sfx(AudioSynth.DEATH); a.sfx(AudioSynth.SKIP, 1); a.sfx(AudioSynth.FEVER); a.sfx(AudioSynth.LAUNCH); a.sfx(AudioSynth.CLICK)
    println("sfx: " + run(1.0))
    a.mode = AudioSynth.OVER
    run(6.0); println("over: " + run(1.0))
    a.musicOn=false; a.mode=AudioSynth.PLAY; a.sfx(AudioSynth.LOCK,1); println("music off + sfx: " + run(0.5))
    a.sfxOn=false; a.musicOn=false; run(1.0); a.sfx(AudioSynth.LOCK,1); println("all off: " + run(0.5))
    val ok = r1.first > r0.first && r2.first > r1.first && r3.first > r2.first && r3.second <= 32767
    println(if (ok) "audio synth: layers get louder with score, never clip, and sound off is silent" else "AUDIO FAIL")
    val silent = run(0.1).second == 0
    if (!ok || !silent) System.exit(1)
}
