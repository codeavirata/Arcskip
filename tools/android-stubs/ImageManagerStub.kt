package com.google.android.gms.common.images
import android.content.Context
import android.graphics.drawable.Drawable
import android.net.Uri
// play-services-base (comes with play-services-games-v2): ImageManager.create(context).loadImage(listener, uri); the listener is called on the main thread.
class ImageManager private constructor() {
    fun interface OnImageLoadedListener { fun onImageLoaded(uri: Uri, drawable: Drawable?, isRequestedDrawable: Boolean) }
    fun loadImage(listener: OnImageLoadedListener, uri: Uri) {}
    companion object { @JvmStatic fun create(context: Context): ImageManager = ImageManager() }
}
