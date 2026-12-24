package com.example.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WebBridgeLogicTest {

    @Test
    fun `normalizeChatId handles hashes prefixes and casing`() {
        assertEquals("-1001234567890", WebBridgeLogic.normalizeChatId("  #-1001234567890  "))
        assertEquals("@testchannel", WebBridgeLogic.normalizeChatId("@TestChannel"))
        assertEquals("789123", WebBridgeLogic.normalizeChatId("789123"))
        assertEquals("", WebBridgeLogic.normalizeChatId(null))
        assertEquals("", WebBridgeLogic.normalizeChatId("  #  "))
    }

    @Test
    fun `idsMatch compares normalized IDs accurately`() {
        assertTrue(WebBridgeLogic.idsMatch("#-100999", "-100999"))
        assertTrue(WebBridgeLogic.idsMatch("@MyChat", "@mychat"))
        assertTrue(WebBridgeLogic.idsMatch("123456", "123456"))
        assertTrue(WebBridgeLogic.idsMatch("-100123456", "123456"))
        assertTrue(WebBridgeLogic.idsMatch("-123456", "123456"))
        assertTrue(WebBridgeLogic.idsMatch("https://web.max.ru/98765", "98765"))
        assertTrue(WebBridgeLogic.idsMatch("https://t.me/my_channel", "my_channel"))
        assertFalse(WebBridgeLogic.idsMatch("123456", "123457"))
        assertFalse(WebBridgeLogic.idsMatch("", ""))
        assertFalse(WebBridgeLogic.idsMatch(null, "123"))
    }

    @Test
    fun `normalizeMessageText strips trailing timestamps and extra whitespace`() {
        val raw = "  Привет! Как дела?   14:35  "
        val normalized = WebBridgeLogic.normalizeMessageText(raw)
        assertEquals("Привет! Как дела?", normalized)

        val rawWithAmPm = "Meeting tomorrow at 10 11:20 AM"
        val normalizedAmPm = WebBridgeLogic.normalizeMessageText(rawWithAmPm)
        assertEquals("Meeting tomorrow at 10", normalizedAmPm)

        val multiline = "Line 1\n\n   Line 2   18:00"
        val normalizedMulti = WebBridgeLogic.normalizeMessageText(multiline)
        assertEquals("Line 1 Line 2", normalizedMulti)
    }

    @Test
    fun `antiEcho detects duplicates within TTL and expires old ones`() {
        val map = mutableMapOf<String, Long>()
        val dir = "MAX_TO_TG"
        val chatId = "-1001234"
        val text = "Важное сообщение для проверки дублирования"

        val t0 = 100_000L
        val key = WebBridgeLogic.antiEchoKey(dir, chatId, text)
        map[key] = t0

        // Duplicate detected immediately (including URL / prefix variants of same chatId)
        assertTrue(WebBridgeLogic.isEcho(map, dir, chatId, text, t0 + 1_000L))
        assertTrue(WebBridgeLogic.isEcho(map, dir, "1234", text, t0 + 1_000L))
        assertTrue(WebBridgeLogic.isEcho(map, dir, "https://web.max.ru/-1001234", text, t0 + 1_000L))
        // Duplicate detected near boundary (179 seconds)
        assertTrue(WebBridgeLogic.isEcho(map, dir, chatId, text, t0 + 179_000L))
        // Not an echo after 181 seconds (TTL 180s expired)
        assertFalse(WebBridgeLogic.isEcho(map, dir, chatId, text, t0 + 181_000L))

        // Different text is not an echo
        assertFalse(WebBridgeLogic.isEcho(map, dir, chatId, "Другой текст", t0 + 1_000L))

        // Prune removes expired entry
        WebBridgeLogic.pruneAntiEcho(map, t0 + 185_000L)
        assertFalse(map.containsKey(key))
    }

    @Test
    fun `normalizeMessageText and antiEcho match across checkmarks markdown edited tags and collapsed newlines`() {
        assertEquals(
            "Тестовое сообщение",
            WebBridgeLogic.normalizeMessageText("Тестовое сообщение 15:10 ✓✓")
        )
        assertEquals(
            "Проверка",
            WebBridgeLogic.normalizeMessageText("Проверка изменено 15:12 ✔")
        )
        assertEquals(
            "Hello",
            WebBridgeLogic.normalizeMessageText("Hello edited")
        )

        val map = mutableMapOf<String, Long>()
        val t0 = 200_000L
        val original = "**Привет**\n__мир__!"
        map[WebBridgeLogic.antiEchoKey("MAX_TO_TG", "-100555", original)] = t0
        map[WebBridgeLogic.antiEchoCompactKey("MAX_TO_TG", "-100555", original)] = t0

        // DOM-rendered plain text with timestamp and checkmarks must be recognized as echo
        assertTrue(
            WebBridgeLogic.isEcho(
                map,
                "MAX_TO_TG",
                "555",
                "Привет мир! 14:22 ✓✓",
                t0 + 2_000L
            )
        )
        // Collapsed newline without space (e.g. from adjacent <div> blocks) must also be caught as echo
        assertTrue(
            WebBridgeLogic.isEcho(
                map,
                "MAX_TO_TG",
                "555",
                "Приветмир! 14:22 ✓",
                t0 + 3_000L
            )
        )
        // Converted MAX underline syntax (++мир++) must also match
        assertEquals(
            WebBridgeLogic.textHash("Привет мир"),
            WebBridgeLogic.textHash("**Привет** ++мир++")
        )
    }

    @Test
    fun `isFatalMainFrameError filters out transient cancellations`() {
        assertFalse(WebBridgeLogic.isFatalMainFrameError(-999, "net::ERR_ABORTED"))
        assertFalse(WebBridgeLogic.isFatalMainFrameError(-1, "Operation cancelled by user"))
        assertFalse(WebBridgeLogic.isFatalMainFrameError(-10, "unknown_url_scheme: intent://"))
        assertTrue(WebBridgeLogic.isFatalMainFrameError(-2, "net::ERR_NAME_NOT_RESOLVED"))
        assertTrue(WebBridgeLogic.isFatalMainFrameError(-6, "net::ERR_CONNECTION_REFUSED"))
    }

    @Test
    fun `mergeLoggedInFlag preserves persisted session during SPA boots`() {
        // If user already logged in, a transient blank scan on page load must NOT reset it to false
        assertTrue(WebBridgeLogic.mergeLoggedInFlag(persisted = true, detected = false))
        // New detection logs in
        assertTrue(WebBridgeLogic.mergeLoggedInFlag(persisted = false, detected = true))
        // Both true stays true
        assertTrue(WebBridgeLogic.mergeLoggedInFlag(persisted = true, detected = true))
        // Both false stays false
        assertFalse(WebBridgeLogic.mergeLoggedInFlag(persisted = false, detected = false))
    }

    @Test
    fun `computeBridgeHint guides user clearly`() {
        val pausedHint = WebBridgeLogic.computeBridgeHint(
            autoRelayEnabled = false,
            maxWsConnected = true,
            tgReady = true,
            tgOpenChatId = "123",
            activeMappingsCount = 1
        )
        assertTrue(pausedHint.contains("паузе"))

        val noMappingsHint = WebBridgeLogic.computeBridgeHint(
            autoRelayEnabled = true,
            maxWsConnected = true,
            tgReady = true,
            tgOpenChatId = "123",
            activeMappingsCount = 0
        )
        assertTrue(noMappingsHint.contains("Нет активных связок"))

        val noMaxWsHint = WebBridgeLogic.computeBridgeHint(
            autoRelayEnabled = true,
            maxWsConnected = false,
            tgReady = true,
            tgOpenChatId = "123",
            activeMappingsCount = 1
        )
        assertTrue(noMaxWsHint.contains("MAX WebSocket не подключён"))

        val allReadyHint = WebBridgeLogic.computeBridgeHint(
            autoRelayEnabled = true,
            maxWsConnected = true,
            tgReady = true,
            tgOpenChatId = "777",
            activeMappingsCount = 1
        )
        assertTrue(allReadyHint.contains("Мост готов"))
    }

    @Test
    fun `json decode helpers handle null and malformed input gracefully`() {
        assertNull(WebBridgeLogic.decodeJsonObject(null))
        assertNull(WebBridgeLogic.decodeJsonObject(""))
        assertNull(WebBridgeLogic.decodeJsonObject("not-a-json"))
        val validObj = WebBridgeLogic.decodeJsonObject("{\"ok\":true,\"chatId\":\"123\"}")
        assertNotNull(validObj)
        assertTrue(validObj!!.optBoolean("ok"))
        assertEquals("123", validObj.optString("chatId"))

        assertNull(WebBridgeLogic.decodeJsonArray("null"))
        val validArr = WebBridgeLogic.decodeJsonArray("[\"msg1\", \"msg2\"]")
        assertNotNull(validArr)
        assertEquals(2, validArr!!.length())
        assertEquals("msg1", validArr.optString(0))
    }
}
