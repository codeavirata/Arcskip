package app.arcskip.engine.render

import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * All the game's sound, made from maths: no audio files. Pure Kotlin (no Android types) so it can be exercised on a JVM; the app feeds
 * [render] into an AudioTrack.
 *
 * Music is adaptive. A calm pad and bass play from the menu on. During a run more layers join as the score climbs (an arpeggio at 10,
 * drums at 25, a lead at 50), and a layer only changes at the start of a bar so it always lands on the beat. Dying fades the music out.
 *
 * Sound effects (launch, lock, skip, fever, death, click) are short voices mixed on top. Other threads only post events and set a few
 * volatile fields; [render] runs on one audio thread.
 */
class AudioSynth(private val rate: Int = RATE) {
    @Volatile var musicOn = true
    @Volatile var sfxOn = true

    /** What the music should be doing: [MENU] pad only, [PLAY] layers follow the score, [OVER] fades out. */
    @Volatile var mode = MENU
    @Volatile var score = 0

    private val events = ConcurrentLinkedQueue<Int>()

    /** Any thread. [arg] is a small number the effect may use (for a lock: how many in a row, so the notes climb). */
    fun sfx(kind: Int, arg: Int = 0) {
        if (events.size < 64) events.add(kind or (arg shl 8))
    }

    // ---- music state (audio thread only) ----
    private var pos = 0L
    private val stepLen = rate * 60 / (BPM * 4)
    private val gain = floatArrayOf(1f, 0f, 0f, 0f)
    private val target = floatArrayOf(1f, 0f, 0f, 0f)
    private var master = 0f
    private var noise = 12345
    private var lastHat = 0f

    // ---- voices ----
    private val vKind = IntArray(VOICES)
    private val vAge = IntArray(VOICES)
    private val vLen = IntArray(VOICES)
    private val vFreq = FloatArray(VOICES)
    private var nextVoice = 0

    private fun startVoice(kind: Int, arg: Int) {
        val v = nextVoice
        nextVoice = (nextVoice + 1) % VOICES
        vKind[v] = kind
        vAge[v] = 0
        when (kind) {
            LOCK -> { vLen[v] = rate * 3 / 10; vFreq[v] = pent(arg) }
            SKIP -> { vLen[v] = rate * 45 / 100; vFreq[v] = pent(arg + 2) }
            FEVER -> { vLen[v] = rate * 6 / 10; vFreq[v] = 523.25f }
            LAUNCH -> { vLen[v] = rate * 16 / 100; vFreq[v] = 0f }
            DEATH -> { vLen[v] = rate * 55 / 100; vFreq[v] = 0f }
            else -> { vLen[v] = rate * 4 / 100; vFreq[v] = 1400f }
        }
    }

    /** Fills [out] with [n] mono 16-bit samples. */
    fun render(out: ShortArray, n: Int) {
        while (true) {
            val e = events.poll() ?: break
            if (sfxOn) startVoice(e and 0xFF, e shr 8)
        }
        val inv = 1.0 / rate
        for (i in 0 until n) {
            val step = (pos / stepLen).toInt()
            val inStep = (pos % stepLen).toInt()
            val bar = step / 16
            val s16 = step % 16
            if (s16 == 0 && inStep == 0) retarget()

            val musicTarget = if (!musicOn || mode == OVER) 0f else if (mode == MENU) 0.55f else 1f
            master += (musicTarget - master) * (if (musicTarget < master) 0.0004f else 0.0002f)
            for (l in 0..3) gain[l] += (target[l] - gain[l]) * 0.00012f

            var x = 0f
            if (master > 0.0005f) x = music(bar, s16, inStep, pos * inv) * master

            for (v in 0 until VOICES) {
                if (vAge[v] >= vLen[v]) continue
                x += voice(v) * 0.9f
                vAge[v]++
            }
            pos++
            // soft clip, then to 16-bit
            val y = if (x > 1f) 1f else if (x < -1f) -1f else x - x * x * x * 0.3333f
            out[i] = (y * 30000f).toInt().toShort()
        }
    }

    /** At the start of a bar: which layers should be playing. */
    private fun retarget() {
        val sc = score
        val playing = mode == PLAY
        target[0] = 1f
        target[1] = if (playing && sc >= LAYER1) 1f else 0f
        target[2] = if (playing && sc >= LAYER2) 1f else 0f
        target[3] = if (playing && sc >= LAYER3) 1f else 0f
    }

    private fun music(bar: Int, s16: Int, inStep: Int, t: Double): Float {
        val chord = bar and 3
        val root = ROOTS[chord]
        val inBar = s16 * stepLen + inStep
        val barLen = stepLen * 16
        var x = 0f

        // pad: octave, fifth and a detuned octave, faded in and out at the bar edges so the chord change is smooth
        val edge = minOf(inBar, barLen - inBar).toFloat()
        val padEnv = if (edge < 2200f) edge / 2200f else 1f
        val pad = (sin(TWO_PI * root * 2 * t) + 0.6 * sin(TWO_PI * root * 3.003 * t) + 0.5 * sin(TWO_PI * root * 4.01 * t)).toFloat()
        x += pad * padEnv * 0.07f

        // bass on every beat
        val inBeat = (s16 % 4) * stepLen + inStep
        val bAge = inBeat.toFloat() / rate
        val bEnv = (1f - exp(-bAge * 300f)) * exp(-bAge * 3.2f)
        x += (sin(TWO_PI * root * t)).toFloat() * bEnv * 0.28f

        if (gain[1] > 0.002f) { // arpeggio on every 8th note
            val a = (inStep + (s16 and 1) * stepLen).toFloat() / rate
            val note = ARP[(s16 / 2) and 3]
            val f = root * 4 * 2.0.pow((CHORD_NOTES[chord][note]) / 12.0).toFloat()
            val env = (1f - exp(-a * 400f)) * exp(-a * 7f)
            x += (sin(TWO_PI * f * t) + 0.25 * sin(TWO_PI * 2 * f * t)).toFloat() * env * 0.12f * gain[1]
        }
        if (gain[2] > 0.002f) { // kick on the beat, hat on the off-beat
            if (s16 % 4 == 0) {
                val k = inStep.toFloat() / rate
                if (k < 0.2f) {
                    val fr = 48f + 90f * exp(-k * 30f)
                    x += sin(TWO_PI * fr * k).toFloat() * exp(-k * 14f) * 0.34f * gain[2]
                }
            } else if (s16 % 4 == 2) {
                val h = inStep.toFloat() / rate
                if (h < 0.05f) {
                    noise = noise * 1664525 + 1013904223
                    val nz = ((noise shr 16) and 0x7FFF) / 16384f - 1f
                    val hp = nz - lastHat
                    lastHat = nz
                    x += hp * exp(-h * 90f) * 0.07f * gain[2]
                }
            }
        }
        if (gain[3] > 0.002f && LEAD[s16] >= 0) { // lead: A minor pentatonic
            val l = inStep.toFloat() / rate
            val f = 440f * 2.0.pow((PENT[LEAD[s16] % 5] + 12 * (LEAD[s16] / 5)) / 12.0).toFloat()
            val env = (1f - exp(-l * 500f)) * exp(-l * 5f)
            x += (sin(TWO_PI * f * t) + 0.3 * sin(TWO_PI * 3 * f * t)).toFloat() * env * 0.1f * gain[3]
        }
        return x
    }

    private fun voice(v: Int): Float {
        val age = vAge[v]
        val t = age.toFloat() / rate
        val k = age.toFloat() / vLen[v]
        val att = 1f - exp(-t * 600f)
        return when (vKind[v]) {
            LOCK -> {
                val f = vFreq[v]
                (sin(TWO_PI * f * t) + 0.3 * sin(TWO_PI * 2 * f * t)).toFloat() * att * exp(-t * 9f) * 0.3f
            }
            SKIP -> {
                val f = vFreq[v]
                val second = if (t > 0.09f) 1f else 0f
                val f2 = f * 1.5f
                val a = sin(TWO_PI * f * t).toFloat() * exp(-t * 7f)
                val b = if (second > 0f) sin(TWO_PI * f2 * t).toFloat() * exp(-(t - 0.09f) * 6f) else 0f
                (a + b) * att * 0.3f
            }
            FEVER -> {
                val n1 = sin(TWO_PI * vFreq[v] * t).toFloat()
                val n2 = if (t > 0.08f) sin(TWO_PI * vFreq[v] * 1.26 * t).toFloat() else 0f
                val n3 = if (t > 0.16f) sin(TWO_PI * vFreq[v] * 1.5 * t).toFloat() else 0f
                (n1 + n2 + n3) * att * exp(-t * 4f) * 0.16f
            }
            LAUNCH -> {
                val f = 260f + 900f * k
                sin(TWO_PI * f * t).toFloat() * (1f - k) * att * 0.22f
            }
            DEATH -> {
                noise = noise * 1664525 + 1013904223
                val nz = ((noise shr 16) and 0x7FFF) / 16384f - 1f
                val f = 380f * exp(-t * 4.5f) + 40f
                (sin(TWO_PI * f * t).toFloat() * 0.8f + nz * 0.25f) * (1f - k) * att * 0.38f
            }
            else -> sin(TWO_PI * vFreq[v] * t).toFloat() * (1f - k) * 0.14f
        }
    }

    /** A pentatonic note for lock number [i]: they climb over two octaves, then start again. */
    private fun pent(i: Int): Float {
        val j = ((i % 10) + 10) % 10
        return 440f * 2.0.pow((PENT[j % 5] + 12 * (j / 5)) / 12.0).toFloat()
    }

    companion object {
        const val RATE = 22050
        private const val TWO_PI = 2 * PI
        const val BPM = 100

        const val MENU = 0
        const val PLAY = 1
        const val OVER = 2

        const val LAUNCH = 1
        const val LOCK = 2
        const val SKIP = 3
        const val FEVER = 4
        const val DEATH = 5
        const val CLICK = 6

        const val LAYER1 = 10
        const val LAYER2 = 25
        const val LAYER3 = 50

        private const val VOICES = 8
        private val ROOTS = floatArrayOf(110f, 87.31f, 130.81f, 98f) // A, F, C, G
        private val CHORD_NOTES = arrayOf(floatArrayOf(0f, 3f, 7f), floatArrayOf(0f, 4f, 7f), floatArrayOf(0f, 4f, 7f), floatArrayOf(0f, 4f, 7f))
        private val ARP = intArrayOf(0, 1, 2, 1)
        private val PENT = intArrayOf(0, 3, 5, 7, 10)
        private val LEAD = intArrayOf(5, -1, 7, -1, 6, -1, 4, -1, 5, -1, 3, 4, 2, -1, 3, -1)
    }
}
