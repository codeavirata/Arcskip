package app.arcskip.backend.boards

import app.arcskip.wire.ReceiptTag

/** What the server remembers about a receipt it issued. */
class ReceiptView(val playerId: String, val packedScore: Long, val shadow: Boolean)

fun interface ReceiptLookup {
    fun byRid(ridHex: String): ReceiptView?
}

/** One row of a Play Games leaderboard as the audit reads it: who, the packed score, and the score tag the phone attached. */
class PgsEntry(val boardId: String, val playerId: String, val packedScore: Long, val scoreTag: String?)

enum class AuditReason { NO_RECEIPT, BAD_RECEIPT, UNKNOWN_RECEIPT, SCORE_MISMATCH, SHADOW_RECEIPT }

class AuditFinding(val entry: PgsEntry, val reason: AuditReason)

/** What to do with the Play Games boards: the players to hide, once each, with every reason found. */
class AuditReport(val findings: List<AuditFinding>) {
    val hidePlayers: List<String> get() = findings.map { it.entry.playerId }.distinct().sorted()
    fun reasonsFor(playerId: String): Set<AuditReason> = findings.filter { it.entry.playerId == playerId }.map { it.reason }.toSet()

    /** One line per player for the operator who runs the hide call from a Play Console account. */
    fun toCsv(): String = "player_id,reasons\n" + hidePlayers.joinToString("\n") { p -> p + "," + reasonsFor(p).map { it.name }.sorted().joinToString("|") }
}

/**
 * The receipt audit (design doc 7.1). An entry is clean only when its score tag is a receipt this server issued for exactly
 * this player and packed score, and the receipt belongs to a run that was ranked publicly. The Play Games management call
 * that hides a player works only with a Play Console user account, so this produces a report; it hides nobody itself.
 */
object PgsAudit {
    fun audit(entries: List<PgsEntry>, secret: ByteArray, receipts: ReceiptLookup): AuditReport {
        val out = ArrayList<AuditFinding>()
        for (e in entries) {
            val tag = e.scoreTag
            if (tag == null) { out.add(AuditFinding(e, AuditReason.NO_RECEIPT)); continue }
            val parts = ReceiptTag.parse(tag)
            if (parts == null || !ReceiptTag.verify(secret, tag, e.packedScore, e.playerId)) {
                // distinguish a tag for another score or player (bad) from a tag that is not ours at all
                out.add(AuditFinding(e, if (parts == null) AuditReason.NO_RECEIPT else AuditReason.BAD_RECEIPT)); continue
            }
            val rec = receipts.byRid(hex(parts.rid))
            if (rec == null) { out.add(AuditFinding(e, AuditReason.UNKNOWN_RECEIPT)); continue }
            if (rec.playerId != e.playerId || rec.packedScore != e.packedScore) { out.add(AuditFinding(e, AuditReason.SCORE_MISMATCH)); continue }
            if (rec.shadow) out.add(AuditFinding(e, AuditReason.SHADOW_RECEIPT))
        }
        return AuditReport(out)
    }

    private fun hex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) { sb.append("0123456789abcdef"[(x.toInt() shr 4) and 15]); sb.append("0123456789abcdef"[x.toInt() and 15]) }
        return sb.toString()
    }
}
