package android.media
// Type-only shape of the part of MediaPlayer the Home emblem uses (the real class ships with Android); nothing here plays anything.
class MediaPlayer {
    fun interface OnPreparedListener { fun onPrepared(mp: MediaPlayer) }
    fun interface OnInfoListener { fun onInfo(mp: MediaPlayer, what: Int, extra: Int): Boolean }
    fun interface OnErrorListener { fun onError(mp: MediaPlayer, what: Int, extra: Int): Boolean }
    var isLooping: Boolean = false
    val isPlaying: Boolean get() = false
    fun setDataSource(fd: java.io.FileDescriptor, offset: Long, length: Long) {}
    fun setSurface(surface: android.view.Surface?) {}
    fun setVolume(left: Float, right: Float) {}
    fun setOnPreparedListener(l: OnPreparedListener?) {}
    fun setOnInfoListener(l: OnInfoListener?) {}
    fun setOnErrorListener(l: OnErrorListener?) {}
    fun prepareAsync() {}
    fun start() {}
    fun pause() {}
    fun reset() {}
    fun release() {}
    companion object { const val MEDIA_INFO_VIDEO_RENDERING_START = 3 }
}
