package app.arcskip.integrity.android

import android.content.Context
import app.arcskip.integrity.IntegrityError
import app.arcskip.integrity.IntegrityPort
import app.arcskip.integrity.PortResult
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.play.core.integrity.IntegrityManagerFactory
import com.google.android.play.core.integrity.StandardIntegrityException
import com.google.android.play.core.integrity.StandardIntegrityManager
import com.google.android.play.core.integrity.StandardIntegrityManager.PrepareIntegrityTokenRequest
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenProvider
import com.google.android.play.core.integrity.StandardIntegrityManager.StandardIntegrityTokenRequest
import com.google.android.play.core.integrity.model.StandardIntegrityErrorCode
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * [IntegrityPort] over the Play Integrity standard API. Blocking: it waits on the Task, so call it from the upload worker
 * thread, never the main thread. The lifecycle (prepare once, keep the provider, re-prepare when Play invalidates it, never
 * block an upload) is IntegrityClient's, tested on a JVM. The two request shapes are from the standard-request guide; the
 * error-code names are recalled from the reference and are NOT verified here, so a wrong name fails the first Gradle build.
 */
class PlayIntegrityPort(context: Context, private val cloudProjectNumber: Long, private val timeoutSec: Long = 20) : IntegrityPort {
    private val manager: StandardIntegrityManager = IntegrityManagerFactory.createStandard(context.applicationContext)
    @Volatile private var provider: StandardIntegrityTokenProvider? = null

    override fun prepare(): PortResult<Unit> = try {
        val request = PrepareIntegrityTokenRequest.builder().setCloudProjectNumber(cloudProjectNumber).build()
        provider = await(manager.prepareIntegrityToken(request))
        PortResult.Ok(Unit)
    } catch (e: Exception) {
        PortResult.Err(classify(e), e.javaClass.simpleName)
    }

    override fun request(requestHash: String): PortResult<String> {
        val p = provider ?: return PortResult.Err(IntegrityError.PROVIDER_INVALID, "not prepared")
        return try {
            val req = StandardIntegrityTokenRequest.builder().setRequestHash(requestHash).build()
            PortResult.Ok(await(p.request(req)).token())
        } catch (e: Exception) {
            val err = classify(e)
            if (err == IntegrityError.PROVIDER_INVALID) provider = null
            PortResult.Err(err, e.javaClass.simpleName)
        }
    }

    private fun <T> await(t: Task<T>): T = Tasks.await(t, timeoutSec, TimeUnit.SECONDS)

    private fun classify(e: Exception): IntegrityError {
        if (e is TimeoutException) return IntegrityError.NETWORK
        val cause = (if (e is ExecutionException) e.cause else e) as? StandardIntegrityException ?: return IntegrityError.OTHER
        return when (cause.errorCode) {
            StandardIntegrityErrorCode.INTEGRITY_TOKEN_PROVIDER_INVALID -> IntegrityError.PROVIDER_INVALID
            StandardIntegrityErrorCode.NETWORK_ERROR, StandardIntegrityErrorCode.GOOGLE_SERVER_UNAVAILABLE, StandardIntegrityErrorCode.CLIENT_TRANSIENT_ERROR -> IntegrityError.NETWORK
            StandardIntegrityErrorCode.TOO_MANY_REQUESTS -> IntegrityError.TOO_MANY_REQUESTS
            StandardIntegrityErrorCode.PLAY_SERVICES_NOT_FOUND, StandardIntegrityErrorCode.PLAY_SERVICES_VERSION_OUTDATED,
            StandardIntegrityErrorCode.PLAY_STORE_NOT_FOUND, StandardIntegrityErrorCode.PLAY_STORE_VERSION_OUTDATED, StandardIntegrityErrorCode.CANNOT_BIND_TO_SERVICE -> IntegrityError.PLAY_SERVICES_UNAVAILABLE
            // A device or install that will never get a token; the run is still uploaded, and the server quarantines it.
            StandardIntegrityErrorCode.API_NOT_AVAILABLE, StandardIntegrityErrorCode.APP_NOT_INSTALLED, StandardIntegrityErrorCode.APP_UID_MISMATCH,
            StandardIntegrityErrorCode.PLAY_STORE_ACCOUNT_NOT_FOUND -> IntegrityError.API_NOT_AVAILABLE
            else -> IntegrityError.OTHER
        }
    }
}
