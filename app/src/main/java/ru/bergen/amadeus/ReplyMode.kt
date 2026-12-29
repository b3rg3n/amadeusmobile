package ru.bergen.amadeus

internal enum class ReplyMode {
    Whole, Guest, Tools;

    fun allows(name: String) = when (name) {
        "search_public_web" -> this == Tools
        "web_fetch", "local_time", "attachment_info" -> this != Whole
        else -> false
    }
}

internal fun replyMode(signedIn: Boolean) = if (signedIn) ReplyMode.Tools else ReplyMode.Guest

internal fun rejectsTools(message: String) = listOf("tool", "function calling", "function_call").any {
    message.contains(it, ignoreCase = true)
}
