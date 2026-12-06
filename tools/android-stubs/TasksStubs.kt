package com.google.android.gms.tasks
// Approximation of play-services-tasks. Tasks.await blocks and must not run on the main thread.
open class Task<T> {
    val isSuccessful: Boolean = false
    val isComplete: Boolean = false
    val result: T get() = throw NotImplementedError()
    val exception: Exception? = null
    fun addOnSuccessListener(l: OnSuccessListener<in T>): Task<T> = this
    fun addOnFailureListener(l: OnFailureListener): Task<T> = this
    fun addOnCompleteListener(l: OnCompleteListener<T>): Task<T> = this
}
fun interface OnCompleteListener<T> { fun onComplete(task: Task<T>) }
fun interface OnSuccessListener<T> { fun onSuccess(result: T) }
fun interface OnFailureListener { fun onFailure(e: Exception) }
object Tasks {
    @JvmStatic fun <T> await(task: Task<T>, timeout: Long, unit: java.util.concurrent.TimeUnit): T = throw NotImplementedError()
}
