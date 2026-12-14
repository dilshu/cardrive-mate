package org.mdchub.cardrivemate.feature.calls

data class ParsedWhatsappCall(
    val state: String,
    val callerName: String,
    val callTypeLabel: String
)

object WhatsappNotificationParser {

    private val whatsappPackages = setOf("com.whatsapp", "com.whatsapp.w4b")

    fun parse(
        packageName: String,
        category: String?,
        isOngoing: Boolean,
        title: String?,
        text: String?,
        actionTitles: List<String>
    ): ParsedWhatsappCall? {
        if (packageName !in whatsappPackages) return null

        val cleanTitle = title?.trim().orEmpty()
        val cleanText = text?.trim().orEmpty()
        val lowerText = cleanText.lowercase()
        val lowerActions = actionTitles.map { it.lowercase() }

        val hasAnswerAction = lowerActions.any {
            it.contains("answer") || it.contains("accept")
        }
        val hasDeclineOrHangup = lowerActions.any {
            it.contains("decline") || it.contains("hang up") || it.contains("hangup") || it.contains("end")
        }
        val textLooksLikeCall = lowerText.contains("voice call") ||
            lowerText.contains("video call") ||
            lowerText.contains("incoming call") ||
            lowerText.contains("ongoing call") ||
            lowerText.contains("ringing") ||
            lowerText.contains("whatsapp call")

        val isCall = category == "call" ||
            hasAnswerAction ||
            (isOngoing && (hasDeclineOrHangup || textLooksLikeCall))

        if (!isCall) return null

        val callState = when {
            hasAnswerAction || lowerText.contains("incoming") || lowerText.contains("ringing") -> "RINGING"
            isOngoing || hasDeclineOrHangup || lowerText.contains("ongoing") -> "ACTIVE"
            else -> "RINGING"
        }

        val callerName = cleanTitle
            .removeSuffix("(WhatsApp)")
            .removeSuffix("WhatsApp")
            .trim()
            .ifBlank { "WhatsApp Caller" }

        val typeLabel = if (lowerText.contains("video")) "WhatsApp Video" else "WhatsApp"

        return ParsedWhatsappCall(
            state = callState,
            callerName = callerName,
            callTypeLabel = typeLabel
        )
    }
}
