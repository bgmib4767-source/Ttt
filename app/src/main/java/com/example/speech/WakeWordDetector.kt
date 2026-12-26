package com.example.speech

/**
 * Multilingual wake-word detector supporting English, Telugu, Hindi, and common ASR near-misses.
 */
object WakeWordDetector {

    data class DetectionResult(
        val detected: Boolean,
        val wakeWordOnly: Boolean = false,
        val trailingCommand: String = ""
    )

    private val wakePatterns = listOf(
        // English with prefixes and near-misses
        Regex("(?i)\\b(?:hey|ok|okay|hi|yo)?\\s*(?:jarvis|jarves|jervis|jarvish|jarvas|jarviz|charvis|garvis|jarviss|j\\.a\\.r\\.v\\.i\\.s\\.?)\\b[,:;.!?\\-]*\\s*(.*)"),
        // Telugu script
        Regex("(?:హే|ఓకే|ఒకే|హాయ్)?\\s*(?:జార్విస్|జార్విజ్|జర్విస్|జార్వెస్|జావిస్)[,:;.!?\\-\\s]*(.*)"),
        // Hindi script
        Regex("(?:हे|ओके|हाय|अरे)?\\s*(?:जार्विस|जर्विस|जारविस|ज़ार्विस|जार्वीस)[,:;.!?\\-\\s]*(.*)")
    )

    fun detect(rawTranscript: String): DetectionResult {
        val text = rawTranscript.trim()
        if (text.isEmpty()) return DetectionResult(detected = false)

        for (pattern in wakePatterns) {
            val match = pattern.find(text)
            if (match != null) {
                val trailing = match.groupValues.getOrNull(1)?.trim().orEmpty()
                return DetectionResult(
                    detected = true,
                    wakeWordOnly = trailing.isEmpty(),
                    trailingCommand = trailing
                )
            }
        }
        return DetectionResult(detected = false)
    }
}
