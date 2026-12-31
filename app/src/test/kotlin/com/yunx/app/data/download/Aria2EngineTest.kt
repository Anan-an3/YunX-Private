package com.yunx.app.data.download

import org.junit.Assert.*
import org.junit.Test

class Aria2EngineTest {
    @Test fun directInputUsesFixedOutputAndPreservesQuery() {
        val url = "https://example.org/a?x=1&y=2"
        assertEquals("$url\n  out=aria.bin\n  header=User-Agent: YunX\n",
            Aria2Engine.input(url, mapOf("User-Agent" to "YunX")))
    }
    @Test fun rejectCredentialsAndInjectedOptions() {
        for (url in listOf("file:///etc", "http://u:p@example.org/", "https://example.org\n  dir=/tmp"))
            assertNull(Aria2Engine.input(url, emptyMap()))
        for (name in listOf("COOKIE", "Authorization", "Range", "Host"))
            assertNull(Aria2Engine.input("https://example.org", mapOf(name to "x")))
        assertNull(Aria2Engine.input("https://example.org", mapOf("Origin" to "x\n  out=y")))
    }
    @Test fun speedAndConnectionsComeFromActiveTransfer() {
        val sample = "[#123456 2000B/6000B(33%) CN:4 DL:2000B ETA:2s]"
        assertEquals(DownloadStats(2000L, 2000L, 4), Aria2Engine.statistics(sample, 6000L))
        assertNull(Aria2Engine.statistics("Download complete", 6000L))
    }
    @Test fun readsLongProgress() {
        assertEquals(5000000000L, Aria2Engine.transferred("[#123456 5000000000B/6000000000B(83%)]"))
        assertNull(Aria2Engine.transferred("Download complete"))
    }
}
