package android.media

class AudioAttributes {
    class Builder {
        fun setUsage(u: Int): Builder = this
        fun setContentType(c: Int): Builder = this
        fun build(): AudioAttributes = AudioAttributes()
    }
    companion object {
        const val USAGE_GAME = 14
        const val CONTENT_TYPE_SONIFICATION = 4
    }
}

class AudioFormat {
    class Builder {
        fun setEncoding(e: Int): Builder = this
        fun setSampleRate(r: Int): Builder = this
        fun setChannelMask(m: Int): Builder = this
        fun build(): AudioFormat = AudioFormat()
    }
    companion object {
        const val ENCODING_PCM_16BIT = 2
        const val CHANNEL_OUT_MONO = 4
    }
}

class AudioTrack {
    class Builder {
        fun setAudioAttributes(a: AudioAttributes): Builder = this
        fun setAudioFormat(f: AudioFormat): Builder = this
        fun setBufferSizeInBytes(n: Int): Builder = this
        fun setTransferMode(m: Int): Builder = this
        fun build(): AudioTrack = AudioTrack()
    }
    fun play() {}
    fun pause() {}
    fun stop() {}
    fun release() {}
    fun write(data: ShortArray, offset: Int, size: Int): Int = size
    fun setVolume(v: Float): Int = 0
    companion object {
        const val MODE_STREAM = 1
        fun getMinBufferSize(rate: Int, channels: Int, encoding: Int): Int = 4096
    }
}
