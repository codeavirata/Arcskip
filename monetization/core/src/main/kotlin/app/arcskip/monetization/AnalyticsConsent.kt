package app.arcskip.monetization

/** May usage analytics run? Anything unknown (no answer yet, no network on the first launch, a string that makes no sense) means no. */
object AnalyticsConsent {
    /** IAB TCF purposes, counted from 1: store information on the device, measure content performance, develop and improve services. */
    private val PURPOSES = intArrayOf(1, 8, 10)

    /** [purposeConsents] is the TCF "PurposeConsents" string: character n-1 is '1' when the player consented to purpose n. */
    fun allowed(notRequired: Boolean, obtained: Boolean, purposeConsents: String?): Boolean =
        notRequired || (obtained && purposeConsents != null && PURPOSES.all { purposeConsents.getOrNull(it - 1) == '1' })
}
