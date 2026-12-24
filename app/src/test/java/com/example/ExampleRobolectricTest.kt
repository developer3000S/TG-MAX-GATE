package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.ChatMappingEntity
import com.example.data.local.GatewayDatabase
import com.example.domain.MessengerTarget
import com.example.domain.RelayHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertTrue("Expected non-blank app_name", appName.isNotBlank())
    }

    @Test
    fun `buildWebChatUrl formats URLs for Telegram and MAX correctly`() {
        val tgUrl = RelayHelper.buildWebChatUrl(MessengerTarget.TELEGRAM, "-1001234567")
        assertEquals("https://web.telegram.org/a/#-1001234567", tgUrl)

        val maxUrl = RelayHelper.buildWebChatUrl(MessengerTarget.MAX, "987654")
        assertEquals("https://web.max.ru/987654", maxUrl)

        val emptyTgUrl = RelayHelper.buildWebChatUrl(MessengerTarget.TELEGRAM, "")
        assertEquals(MessengerTarget.TELEGRAM.webUrl, emptyTgUrl)
    }

    @Test
    fun `database persists and retrieves chat mappings`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = GatewayDatabase.getInstance(context)
        val dao = db.chatMappingDao()

        val mapping = ChatMappingEntity(
            title = "Тестовая связка",
            maxChatId = "111222",
            tgChatId = "-100333444",
            chatType = "GROUP",
            direction = "BIDIRECTIONAL"
        )
        val id = dao.insert(mapping)
        assertTrue("Mapping ID should be positive", id > 0)

        val all = dao.observeAll().first()
        val found = all.firstOrNull { it.id == id }
        assertNotNull("Mapping should exist in database", found)
        assertEquals("Тестовая связка", found?.title)
        assertEquals("111222", found?.maxChatId)
        assertEquals("-100333444", found?.tgChatId)
    }
}
