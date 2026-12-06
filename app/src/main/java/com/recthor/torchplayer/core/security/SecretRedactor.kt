package com.recthor.torchplayer.core.security

object SecretRedactor {
    private const val MAX_SAFE_TEXT_LENGTH = 400
    private const val REDACTED_VALUE = "[gizlendi]"
    private const val REDACTED_URL = "[yayın adresi gizlendi]"

    private val urlPattern = Regex(
        pattern = """(?i)\b(?:https?|rtsp)://[^\s\"'<>]+""",
    )
    private val authorizationPattern = Regex(
        pattern = """(?i)\b(?:Bearer|Basic)\s+[A-Za-z0-9._~+/=-]+""",
    )
    private val sensitivePairPattern = Regex(
        pattern = """(?i)\b(username|user|password|passwd|pass|token|access_token|refresh_token|api_?key|auth|authorization)\s*([:=])\s*([^\s,;&]+)""",
    )
    private val queryPairPattern = Regex(
        pattern = """([?&])([^=\s&]+)=([^&\s]*)""",
    )
    private val controlCharacterPattern = Regex(pattern = """[\r\n\t]+""")

    fun redact(value: String): String {
        val normalized = value.replace(controlCharacterPattern, " ").trim()
        val withoutAuthorization = normalized.replace(authorizationPattern) { match ->
            "${match.value.substringBefore(' ')} $REDACTED_VALUE"
        }
        val withoutSensitivePairs = withoutAuthorization.replace(sensitivePairPattern) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}$REDACTED_VALUE"
        }
        val withoutQueryValues = withoutSensitivePairs.replace(queryPairPattern) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}=$REDACTED_VALUE"
        }
        return withoutQueryValues
            .replace(urlPattern, REDACTED_URL)
            .take(MAX_SAFE_TEXT_LENGTH)
    }
}
