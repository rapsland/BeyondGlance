package de.rapsland.huaweiwatch

import de.rapsland.huaweiwatch.data.MarketOverviewParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketOverviewParserTest {

    @Test
    fun parsesSixItemsChecksP2pUnder1KbAndHandlesPartialErrorAndStalePacket() {
        val nowMs = 1_798_641_900_000L
        val rawSix = """
        {
          "v": 1,
          "slot": "2026-12-30T15:45:00+01:00",
          "scheduledAtMs": 1798641900000,
          "fetchedAtMs": 1798641900000,
          "items": [
            {"id":"nasdaq","page":1,"label":"Nasdaq","kind":"INDEX","symbol":"^IXIC","currency":"USD","changeBp":80,"asOfMs":1798641600000,"tradingDay":"2026-12-30","status":"DELAYED","source":"yahoo"},
            {"id":"dow","page":1,"label":"Dow","kind":"INDEX","symbol":"^DJI","currency":"USD","changeBp":-30,"asOfMs":1798641600000,"tradingDay":"2026-12-30","status":"DELAYED","source":"yahoo"},
            {"id":"sp500","page":1,"label":"S&P 500","kind":"INDEX","symbol":"^GSPC","currency":"USD","changeBp":40,"asOfMs":1798641600000,"tradingDay":"2026-12-30","status":"DELAYED","source":"yahoo"},
            {"id":"dax","page":1,"label":"DAX","kind":"INDEX","symbol":"^GDAXI","currency":"EUR","changeBp":10,"asOfMs":1798641500000,"tradingDay":"2026-12-30","status":"LIVE","source":"yahoo"},
            {"id":"msci_world","page":2,"label":"MSCI World","kind":"INDEX","symbol":"^990100-USD-STRD","currency":"USD","changeBp":60,"asOfMs":1798641600000,"tradingDay":"2026-12-30","status":"DELAYED","source":"yahoo"},
            {"id":"msci_semi","page":3,"label":"Global Semi ETF","kind":"ETF","symbol":"SEC0.DE","currency":"EUR","changeBp":-120,"asOfMs":1798641500000,"tradingDay":"2026-12-30","status":"LIVE","source":"yahoo"}
          ]
        }
        """.trimIndent()

        val snap1 = MarketOverviewParser.parseAndMerge(rawSix, existing = null, nowMs = nowMs)
        assertNotNull(snap1)
        assertEquals(6, snap1!!.items.size)
        assertEquals("Global Semi ETF", snap1.items.single { it.id == "msci_semi" }.label)
        assertEquals("ETF", snap1.items.single { it.id == "msci_semi" }.kind)

        // Stage 2 P2P payload MUST be well below 1 KB UTF-8
        val p2pBytes = MarketOverviewParser.buildWatchP2pPayloadJson(snap1).toString().toByteArray(Charsets.UTF_8)
        assertTrue("Expected P2P payload < 1024 B, was ${p2pBytes.size}", p2pBytes.size < 1024)

        // Partial failure on DAX keeps last valid DAX with staleFallback=true
        val partialFail = """
        {
          "v": 1,
          "slot": "2026-12-30T22:00:00+01:00",
          "scheduledAtMs": 1798664400000,
          "fetchedAtMs": 1798664400000,
          "items": [
            {"id":"dax","page":1,"label":"DAX","kind":"INDEX","symbol":"^GDAXI","currency":"EUR","status":"ERROR","source":"yahoo"},
            {"id":"nvda","page":3,"label":"NVIDIA","kind":"STOCK","symbol":"NVDA","currency":"USD","changeBp":215,"asOfMs":1798664300000,"status":"CLOSED","source":"yahoo"}
          ]
        }
        """.trimIndent()
        val snap2 = MarketOverviewParser.parseAndMerge(partialFail, existing = snap1, nowMs = 1_798_664_500_000L)
        assertNotNull(snap2)
        val dax = snap2!!.items.single { it.id == "dax" }
        assertEquals(10, dax.changeBp)
        assertEquals("STALE", dax.status)
        assertTrue(dax.staleFallback)
        // Simulated future STOCK entry is accepted cleanly
        val nvda = snap2.items.single { it.id == "nvda" }
        assertEquals("STOCK", nvda.kind)
        assertEquals(215, nvda.changeBp)

        // Stale older packet must NOT overwrite newer snap2
        val olderReplay = MarketOverviewParser.parseAndMerge(rawSix, existing = snap2, nowMs = 1_798_664_600_000L)
        assertEquals(snap2.fetchedAtMs, olderReplay!!.fetchedAtMs)

        // Invalid version & oversized payloads rejected
        assertNull(MarketOverviewParser.parseAndMerge("""{"v":2,"fetchedAtMs":$nowMs,"items":[]}""", null, nowMs))
        assertNull(MarketOverviewParser.parseAndMerge(" ".repeat(9000), null, nowMs))
    }

    @Test
    fun formatsGermanSignedOneDecimalAndNeutralZero() {
        assertEquals("+0,8 %", MarketOverviewParser.formatChangeBp(80))
        assertEquals("−0,3 %", MarketOverviewParser.formatChangeBp(-30))
        assertEquals("0,0 %", MarketOverviewParser.formatChangeBp(-4))
        assertEquals(0, MarketOverviewParser.roundedSign(-4))
        assertEquals("–", MarketOverviewParser.formatChangeBp(null))
        assertFalse(MarketOverviewParser.formatChangeBp(-4).contains("−"))
    }
}
