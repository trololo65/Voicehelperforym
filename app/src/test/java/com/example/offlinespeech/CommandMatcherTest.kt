package com.example.offlinespeech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandMatcherTest {
    private val ru = CommandMatcher(CommandCatalog.forLanguage(VoiceSettings.LANG_RU))
    private val en = CommandMatcher(CommandCatalog.forLanguage(VoiceSettings.LANG_EN))

    @Test
    fun russianPauseDoesNotStopService() {
        assertEquals(
            CommandMatcher.Action.PAUSE,
            ru.match("помощник стоп.", requireTrigger = true, triggerActivated = false),
        )
    }

    @Test
    fun russianStopServiceNeedsServiceWord() {
        assertEquals(
            CommandMatcher.Action.STOP_SERVICE,
            ru.match("помощник останови сервис", requireTrigger = true, triggerActivated = false),
        )
        assertEquals(
            CommandMatcher.Action.PAUSE,
            ru.match("помощник стоп", requireTrigger = true, triggerActivated = false),
        )
    }

    @Test
    fun englishStopDoesNotStopService() {
        assertEquals(
            CommandMatcher.Action.PAUSE,
            en.match("assistant stop", requireTrigger = true, triggerActivated = false),
        )
        assertEquals(
            CommandMatcher.Action.STOP_SERVICE,
            en.match("assistant stop service", requireTrigger = true, triggerActivated = false),
        )
    }

    @Test
    fun englishPlayRequiresTriggerWhenEnabled() {
        assertNull(en.match("play", requireTrigger = true, triggerActivated = false))
        assertEquals(
            CommandMatcher.Action.PLAY,
            en.match("assistant play", requireTrigger = true, triggerActivated = false),
        )
    }

    @Test
    fun punctuationIsNormalized() {
        assertEquals("пауза", ru.normalize("Пауза."))
    }
}
