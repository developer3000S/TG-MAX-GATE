package com.example.domain

enum class ChatSource(val label: String) {
    WEB_SESSION("Веб-сессия"),
    BOT_API("Bot API"),
    EXISTING_MAPPING("Из связок")
}

data class DiscoveredChat(
    val id: String,
    val title: String,
    val chatType: String, // GROUP | CHANNEL | BOT_DIALOG
    val platform: MessengerTarget,
    val source: ChatSource,
    val detail: String = ""
)

data class ChatDiscoveryResult(
    val chats: List<DiscoveredChat> = emptyList(),
    val ok: Boolean = false,
    val statusNote: String = "",
    val errorNote: String? = null,
    val requiresToken: Boolean = false,
    val needsRussianCaHint: Boolean = false
)
