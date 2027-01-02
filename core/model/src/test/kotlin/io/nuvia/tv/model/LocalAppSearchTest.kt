package io.nuvia.tv.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LocalAppSearchTest {
    private fun app(label: String, pkg: String) = LauncherApp(AppId(pkg, "Main"), label)
    private val video = app("Vidéo", "org.video")
    private val player = app("Vidéo Player", "org.player")
    private val music = app("Musique", "org.audio")
    private val apps = listOf(player, music, video)

    @Test fun exactBeforePrefix() {
        assertEquals(listOf(video, player), LocalAppSearch.find(apps, "VIDEO"))
    }

    @Test fun packageAndMultipleTokens() {
        assertEquals(listOf(player), LocalAppSearch.find(apps, "video org player"))
        assertEquals(listOf(music), LocalAppSearch.find(apps, "audio"))
    }

    @Test fun stableOrderingAndDeduplication() {
        assertEquals(LocalAppSearch.find(apps, ""), LocalAppSearch.find(apps.reversed() + video, " "))
    }

    @Test fun limitsAndNoMatch() {
        assertEquals(listOf(video), LocalAppSearch.find(apps, "video", 1))
        assertEquals(emptyList(), LocalAppSearch.find(apps, "video", 0))
        assertEquals(emptyList(), LocalAppSearch.find(apps, "unknown"))
        assertFailsWith<IllegalArgumentException> { LocalAppSearch.find(apps, "", -1) }
    }
    @Test fun searchesActivityAndUnicodeWithoutArtificialLimit() {
        val apps = (1..80).map { LauncherApp(AppId("pkg.$it", "PlayerActivity"), "Écran $it") }
        assertEquals(80, LocalAppSearch.find(apps, "ecran playeractivity", apps.size).size)
        assertEquals(false, LocalAppSearch.hasTerms(" ... "))
    }
}
