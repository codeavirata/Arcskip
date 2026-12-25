package com.google.android.gms.games
import android.app.Activity
import android.content.Context
import android.content.Intent
import com.google.android.gms.tasks.Task
// Play Games Services v2 (com.google.android.gms:play-services-games-v2). Verified against the Google reference and guides:
// GamesSignInClient.isAuthenticated(), requestServerSideAccess(serverClientId, forceRefreshToken): Task<String>, LeaderboardsClient.getLeaderboardIntent(id).
// NOT verified for Java: submitScoreImmediate(id, score, scoreTag) -> Task<ScoreSubmissionData> (the C++ SDK documents it with a score tag).
object PlayGamesSdk { @JvmStatic fun initialize(context: Context) {} }
object PlayGames {
    @JvmStatic fun getGamesSignInClient(activity: Activity): GamesSignInClient = throw NotImplementedError()
    @JvmStatic fun getLeaderboardsClient(activity: Activity): LeaderboardsClient = throw NotImplementedError()
    @JvmStatic fun getPlayersClient(activity: Activity): PlayersClient = throw NotImplementedError()
}
// PlayersClient.getCurrentPlayer(): Task<Player>, Player.getDisplayName() (play-services-games-v2).
// Player.getIconImageUri(): Uri? (null when the player has no picture).
class Player { val displayName: String? = null; val iconImageUri: android.net.Uri? = null }
interface PlayersClient { val currentPlayer: Task<Player> }
class AuthenticationResult { val isAuthenticated: Boolean = false }
interface GamesSignInClient {
    fun isAuthenticated(): Task<AuthenticationResult>
    fun signIn(): Task<AuthenticationResult>
    fun requestServerSideAccess(serverClientId: String, forceRefreshToken: Boolean): Task<String>
}
class ScoreSubmissionData
interface LeaderboardsClient {
    fun getLeaderboardIntent(leaderboardId: String): Task<Intent>
    fun submitScoreImmediate(leaderboardId: String, rawScore: Long, scoreTag: String): Task<ScoreSubmissionData>
}
