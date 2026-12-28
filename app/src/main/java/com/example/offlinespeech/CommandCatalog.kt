package com.example.offlinespeech

data class CommandCatalog(
    val language: String,
    val triggers: List<String>,
    val stopService: List<String>,
    val serviceWords: List<String>,
    val volumeUp: List<String>,
    val volumeDown: List<String>,
    val volumeMax: List<String>,
    val volumeMin: List<String>,
    val play: List<String>,
    val pause: List<String>,
    val next: List<String>,
    val previous: List<String>,
    val ignore: Set<String>,
) {
    fun contextPhrases(): String {
        return (triggers + stopService + volumeUp + volumeDown + volumeMax + volumeMin +
            play + pause + next + previous).joinToString(" ")
    }

    companion object {
        fun forLanguage(language: String): CommandCatalog {
            return if (language == VoiceSettings.LANG_EN) english() else russian()
        }

        private fun russian() = CommandCatalog(
            language = VoiceSettings.LANG_RU,
            triggers = listOf("помощник", "ассистент", "ассист", "хелпер", "вокс", "бокс", "help", "алиса"),
            stopService = listOf(
                "останови сервис",
                "выключи сервис",
                "стоп сервис",
                "заверши работу",
                "останови помощник",
                "выключи помощник",
                "останови ассистент",
            ),
            serviceWords = listOf("сервис", "помощник", "ассистент", "service"),
            volumeUp = listOf("громче", "погромче", "увеличь громкость", "прибавь громкость", "louder", "volume up"),
            volumeDown = listOf("тише", "потише", "уменьши громкость", "убавь громкость", "quieter", "volume down"),
            volumeMax = listOf("максимум", "максимальная громкость", "максимум громкость", "громкость максимум", "maximum volume", "max volume"),
            volumeMin = listOf("минимум", "минимальная громкость", "минимум громкость", "громкость минимум", "minimum volume", "min volume"),
            play = listOf("включи музыку", "запусти музыку", "включи песню", "запусти песню", "play music", "играй", "плей", "play", "продолжи", "старт"),
            pause = listOf("пауза", "стоп", "stop", "pause", "останови музыку", "останови", "выключи музыку"),
            next = listOf("следующий трек", "дальше трек", "next track", "следующий", "дальше", "next", "далее", "некст"),
            previous = listOf("предыдущий трек", "назад трек", "previous track", "предыдущий", "назад", "previous", "вернись"),
            ignore = setOf("мою", "моя", "мой", "мое", "моего", "моей", "моим", "моих", "моём"),
        )

        private fun english() = CommandCatalog(
            language = VoiceSettings.LANG_EN,
            triggers = listOf("assistant", "helper", "voice", "computer", "help"),
            stopService = listOf(
                "stop service",
                "stop assistant",
                "stop helper",
                "shut down",
                "shutdown service",
                "turn off service",
            ),
            serviceWords = listOf("service", "assistant", "helper"),
            volumeUp = listOf("louder", "volume up", "increase volume", "turn it up"),
            volumeDown = listOf("quieter", "volume down", "decrease volume", "turn it down"),
            volumeMax = listOf("maximum volume", "max volume", "volume max"),
            volumeMin = listOf("minimum volume", "min volume", "volume min"),
            play = listOf("play music", "play song", "play", "resume", "start music", "continue"),
            pause = listOf("pause", "stop", "pause music", "stop music"),
            next = listOf("next track", "next song", "next", "skip"),
            previous = listOf("previous track", "previous song", "previous", "go back"),
            ignore = setOf("the", "a", "an", "to"),
        )
    }
}
