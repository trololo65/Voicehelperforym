package com.example.offlinespeech

class CommandMatcher(
    private val catalog: CommandCatalog,
) {
    enum class Action {
        STOP_SERVICE,
        VOLUME_UP,
        VOLUME_DOWN,
        VOLUME_MAX,
        VOLUME_MIN,
        PLAY,
        PAUSE,
        NEXT,
        PREVIOUS,
    }

    fun normalize(text: String): String {
        return text.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun containsTrigger(text: String): Boolean {
        val normalized = normalize(text)
        return catalog.triggers.any { trigger -> containsPhrase(normalized, trigger) }
    }

    fun match(
        text: String,
        requireTrigger: Boolean,
        triggerActivated: Boolean,
    ): Action? {
        val normalized = normalize(text)
        if (normalized.isEmpty() || normalized in catalog.ignore || normalized.length < 3) {
            return null
        }
        val unlocked = triggerActivated || !requireTrigger || containsTrigger(normalized)
        if (!unlocked) return null

        if (matchesStopService(normalized, requireTrigger, triggerActivated)) {
            return Action.STOP_SERVICE
        }
        if (matchesAny(normalized, catalog.volumeMax, requireTrigger, triggerActivated)) return Action.VOLUME_MAX
        if (matchesAny(normalized, catalog.volumeMin, requireTrigger, triggerActivated)) return Action.VOLUME_MIN
        if (matchesAny(normalized, catalog.volumeUp, requireTrigger, triggerActivated)) return Action.VOLUME_UP
        if (matchesAny(normalized, catalog.volumeDown, requireTrigger, triggerActivated)) return Action.VOLUME_DOWN
        if (matchesAny(normalized, catalog.next, requireTrigger, triggerActivated)) return Action.NEXT
        if (matchesAny(normalized, catalog.previous, requireTrigger, triggerActivated)) return Action.PREVIOUS
        if (matchesAny(normalized, catalog.play, requireTrigger, triggerActivated)) return Action.PLAY
        if (matchesAny(normalized, catalog.pause, requireTrigger, triggerActivated)) return Action.PAUSE
        return null
    }

    private fun matchesStopService(
        text: String,
        requireTrigger: Boolean,
        triggerActivated: Boolean,
    ): Boolean {
        if (matchesAny(text, catalog.stopService, requireTrigger = false, triggerActivated = true)) {
            return true
        }
        // Wake words such as «помощник» / «assistant» must not turn a music «стоп»/«stop»
        // into a service shutdown. Only an explicit service noun does that.
        val stopWords = listOf("останови", "выключи", "стоп", "stop", "заверши")
        val serviceNouns = listOf("сервис", "service")
        val hasStop = stopWords.any { containsPhrase(text, it) }
        val hasServiceNoun = serviceNouns.any { containsPhrase(text, it) }
        val triggerOk = !requireTrigger || triggerActivated || containsTrigger(text)
        return hasStop && hasServiceNoun && triggerOk
    }

    private fun matchesAny(
        text: String,
        commands: List<String>,
        requireTrigger: Boolean,
        triggerActivated: Boolean,
    ): Boolean {
        val ordered = commands.sortedByDescending { it.length }
        for (command in ordered) {
            val needle = normalize(command)
            if (needle.isEmpty()) continue
            if (triggerActivated || !requireTrigger) {
                if (containsPhrase(text, needle)) return true
            } else {
                for (trigger in catalog.triggers) {
                    if (containsPhrase(text, "$trigger $needle") ||
                        containsPhrase(text, "$needle $trigger")
                    ) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun containsPhrase(text: String, phrase: String): Boolean {
        val needle = normalize(phrase)
        if (needle.isEmpty()) return false
        if (needle.length <= 6 && !needle.contains(' ')) {
            return text.split(' ').any { it == needle } || text == needle
        }
        return text.contains(needle)
    }
}
