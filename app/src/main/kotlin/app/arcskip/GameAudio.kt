package app.arcskip

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import app.arcskip.engine.render.AudioSynth
import app.arcskip.engine.render.GameCues
import app.arcskip.engine.render.UiState

/**
 * Plays [AudioSynth] through one streaming AudioTrack on its own thread, and turns the game's cues into sound. Nothing here is on the
 * game thread's critical path: cues only post a tiny event. If the device cannot open an audio track the game is simply silent.
 *
 * Not heard by the tests: sound can only be judged by ear on a device.
 */
class GameAudio : GameCues {
    private val synth = AudioSynth()
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false
    private var locks = 0

    fun setEnabled(sound: Boolean, music: Boolean) {
        synth.sfxOn = sound
        synth.musicOn = music
    }

    /** Main thread: the screen changed; the music follows. */
    fun onUiState(state: Int) {
        synth.mode = when (state) {
            UiState.PLAYING -> AudioSynth.PLAY
            UiState.OVER -> AudioSynth.OVER
            else -> AudioSynth.MENU
        }
    }

    /** A button tap. */
    fun click() = synth.sfx(AudioSynth.CLICK)

    @Synchronized fun start() {
        if (running) return
        running = true
        val t = Thread({ pump() }, "arcskip-audio")
        t.isDaemon = true
        thread = t
        t.start()
    }

    @Synchronized fun stop() {
        running = false
        thread = null
    }

    private fun pump() {
        var track: AudioTrack? = null
        try {
            val min = AudioTrack.getMinBufferSize(AudioSynth.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(AudioSynth.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(min, 2048 * 2))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            val buf = ShortArray(512)
            while (running) {
                synth.render(buf, buf.size)
                if (track.write(buf, 0, buf.size) < 0) break
            }
        } catch (t: Throwable) {
            Log.w("ArcSkip", "audio unavailable", t)
        } finally {
            try { track?.stop(); track?.release() } catch (e: Throwable) {}
        }
    }

    // ---- GameCues (game thread) ----
    override fun runStarted() { locks = 0; synth.score = 0; synth.mode = AudioSynth.PLAY }
    override fun launched() = synth.sfx(AudioSynth.LAUNCH)
    override fun locked(skip: Boolean, fever: Boolean) {
        synth.sfx(if (skip) AudioSynth.SKIP else AudioSynth.LOCK, locks)
        if (fever) synth.sfx(AudioSynth.FEVER)
        locks++
    }
    override fun died() = synth.sfx(AudioSynth.DEATH)
    override fun score(score: Int) { synth.score = score }
}
