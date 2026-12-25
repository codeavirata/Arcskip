package app.arcskip.boards.android

import android.app.Activity
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import app.arcskip.boards.AuthCodeSource
import app.arcskip.boards.PgsPort
import com.google.android.gms.common.images.ImageManager
import com.google.android.gms.games.PlayGames
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

/** The foreground Activity, if any. Play Games v2 clients are created from an Activity, so background pumps wait for one. */
fun interface ActivitySource { fun current(): Activity? }

/**
 * [PgsPort] over Play Games Services v2: submits the packed score with the receipt as the score tag and waits for Google's
 * answer, so the outbox marks a board done only when it was accepted. With no Activity, or without a signed-in player, it
 * answers false and the outbox retries later (after three days it closes the run as ranked anyway; the server already has it).
 * Blocking: call from the worker thread. submitScoreImmediate with a score tag is documented for the C++ SDK; its Java signature is NOT verified here.
 */
class PlayGamesPort(private val activities: ActivitySource, private val timeoutSec: Long = 20) : PgsPort {
    override fun submit(boardId: String, packedScore: Long, scoreTag: String): Boolean {
        val a = activities.current() ?: return false
        return try {
            if (!await(PlayGames.getGamesSignInClient(a).isAuthenticated()).isAuthenticated) return false
            await(PlayGames.getLeaderboardsClient(a).submitScoreImmediate(boardId, packedScore, scoreTag))
            true
        } catch (e: Exception) {
            Log.w(TAG, "score submission failed: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun <T> await(t: Task<T>): T = Tasks.await(t, timeoutSec, TimeUnit.SECONDS)
    private companion object { const val TAG = "ArcSkipPgs" }
}

/**
 * The one-time server auth code the game server exchanges for the player's identity (verified: GamesSignInClient.requestServerSideAccess
 * (serverClientId, forceRefreshToken) -> Task<String>). [serverClientId] is the OAuth "web" client id created for the game server in Play Console.
 */
class PlayGamesAuthCodes(private val activities: ActivitySource, private val serverClientId: String, private val timeoutSec: Long = 20) : AuthCodeSource {
    override fun authCode(): String? {
        val a = activities.current() ?: return null
        if (serverClientId.isEmpty()) return null
        return try {
            val client = PlayGames.getGamesSignInClient(a)
            if (!Tasks.await(client.isAuthenticated(), timeoutSec, TimeUnit.SECONDS).isAuthenticated) null
            else Tasks.await(client.requestServerSideAccess(serverClientId, false), timeoutSec, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.w("ArcSkipPgs", "no server auth code: ${e.javaClass.simpleName}")
            null
        }
    }
}

/** Opens Google's own leaderboard screen (verified: LeaderboardsClient.getLeaderboardIntent(id) -> Task<Intent>). */
object LeaderboardLauncher {
    const val REQUEST_CODE = 9004

    fun show(activity: Activity, leaderboardId: String) {
        PlayGames.getLeaderboardsClient(activity).getLeaderboardIntent(leaderboardId)
            .addOnSuccessListener { intent -> activity.startActivityForResult(intent, REQUEST_CODE) }
            .addOnFailureListener { e -> Log.w("ArcSkipPgs", "leaderboard intent failed: ${e.javaClass.simpleName}") }
    }
}

/** The signed-in Play Games player: the name they chose, and where their picture is (null when they have none). */
class PlayGamesPlayer(val name: String, internal val picture: Uri?)

/** Who is signed in to Play Games (verified: PlayGames.getPlayersClient(activity).currentPlayer -> Task<Player>, Player.getDisplayName(), Player.getIconImageUri()). */
object PlayGamesProfile {
    private const val TAG = "ArcSkipPgs"

    /** Calls [done] on the main thread with the player, or null when nobody is signed in or the lookup fails. */
    fun load(activity: Activity, done: (PlayGamesPlayer?) -> Unit) {
        try {
            PlayGames.getGamesSignInClient(activity).isAuthenticated().addOnCompleteListener { auth ->
                if (!auth.isSuccessful || auth.result?.isAuthenticated != true) { done(null); return@addOnCompleteListener }
                PlayGames.getPlayersClient(activity).currentPlayer
                    .addOnSuccessListener { p -> done(p.displayName?.takeIf { it.isNotBlank() }?.let { PlayGamesPlayer(it, p.iconImageUri) }) }
                    .addOnFailureListener { e -> Log.w(TAG, "player lookup failed: ${e.javaClass.simpleName}: ${e.message}"); done(null) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "profile lookup failed: ${e.javaClass.simpleName}")
            done(null)
        }
    }

    /** Loads the player's picture (Google's image cache keeps it). Calls [done] on the main thread, only when there is one. */
    fun picture(activity: Activity, player: PlayGamesPlayer, done: (Drawable) -> Unit) {
        val uri = player.picture ?: return
        ImageManager.create(activity).loadImage(ImageManager.OnImageLoadedListener { _, d, _ -> if (d != null) done(d) }, uri)
    }

    /**
     * Asks Google to sign the player in (its own consent sheet appears when needed), then reads who it is.
     * Calls [done] on the main thread with the player, or null when they declined or sign-in failed. (verified: GamesSignInClient.signIn() -> Task<AuthenticationResult>)
     * Google answers "not signed in" without a reason both when the player closes the sheet and when Play Console has no matching Android credential
     * (package name and the SHA-1 this copy is signed with), so check the credentials there first when it never works.
     */
    fun signIn(activity: Activity, done: (PlayGamesPlayer?) -> Unit) {
        try {
            PlayGames.getGamesSignInClient(activity).signIn().addOnCompleteListener { r ->
                if (!r.isSuccessful || r.result?.isAuthenticated != true) {
                    Log.w(TAG, "sign-in not completed: ${r.exception?.let { it.javaClass.simpleName + ": " + it.message } ?: "declined, or no matching credential in Play Console"}")
                    done(null)
                } else load(activity, done)
            }
        } catch (e: Exception) {
            Log.w(TAG, "sign-in failed: ${e.javaClass.simpleName}")
            done(null)
        }
    }
}
