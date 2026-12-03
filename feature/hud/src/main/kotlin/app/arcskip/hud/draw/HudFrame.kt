package app.arcskip.hud.draw

import app.arcskip.adaptive.ResumeGate

/** What the host tells the HUD each frame besides the snapshots. Plain fields, filled in place. */
class HudFrame {
    @JvmField var phase: ResumeGate.Phase = ResumeGate.Phase.RUNNING
    @JvmField var secondsLeft = 0
    @JvmField var fractionLeft = 0f

    /** At least one player is still alive. */
    @JvmField var inProgress = true

    /** Milliseconds since the run ended, 0 while it is live. Drives the skippable death screen. */
    @JvmField var sinceDeathMs = 0L

    /** Split-Orbit result once both are dead: 0 undecided or solo, 1 P1, 2 P2, 3 draw. */
    @JvmField var outcome = 0

    /** 1 right after a launch-pad tap, falling to 0: a brief flash that confirms the tap. */
    @JvmField var padFlash = 0f

    /** True when the app draws its own pause, game-over and result cards as views: the HUD then leaves those texts out. */
    @JvmField var hideEndCards = false
}
