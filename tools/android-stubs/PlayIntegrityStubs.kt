package com.google.android.play.core.integrity
import android.content.Context
import com.google.android.gms.tasks.Task
// Play Integrity standard API (com.google.android.play:integrity). Verified from developer.android.com/google/play/integrity/standard:
// IntegrityManagerFactory.createStandard(context), PrepareIntegrityTokenRequest.builder().setCloudProjectNumber(n).build(),
// manager.prepareIntegrityToken(request): Task<StandardIntegrityTokenProvider>, StandardIntegrityTokenRequest.builder().setRequestHash(h).build(),
// provider.request(req): Task<StandardIntegrityToken>.
// NOT verified in this session: that the request/provider/token types are nested in StandardIntegrityManager (as the docs' imports suggest),
// StandardIntegrityException.getErrorCode(), and the error code names (see the .model stub).
object IntegrityManagerFactory { @JvmStatic fun createStandard(context: Context): StandardIntegrityManager = throw NotImplementedError() }
interface StandardIntegrityManager {
    fun prepareIntegrityToken(request: PrepareIntegrityTokenRequest): Task<StandardIntegrityTokenProvider>
    class PrepareIntegrityTokenRequest private constructor() {
        class Builder { fun setCloudProjectNumber(n: Long): Builder = this; fun build(): PrepareIntegrityTokenRequest = PrepareIntegrityTokenRequest() }
        companion object { @JvmStatic fun builder(): Builder = Builder() }
    }
    interface StandardIntegrityTokenProvider { fun request(request: StandardIntegrityTokenRequest): Task<StandardIntegrityToken> }
    class StandardIntegrityTokenRequest private constructor() {
        class Builder { fun setRequestHash(h: String): Builder = this; fun build(): StandardIntegrityTokenRequest = StandardIntegrityTokenRequest() }
        companion object { @JvmStatic fun builder(): Builder = Builder() }
    }
    class StandardIntegrityToken { fun token(): String = throw NotImplementedError() }
}
class StandardIntegrityException : Exception() { val errorCode: Int = 0 }
