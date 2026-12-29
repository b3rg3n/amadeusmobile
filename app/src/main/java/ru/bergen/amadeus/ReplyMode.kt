package ru.bergen.amadeus

internal enum class ReplyMode {
    Stream, Whole, Search, Tools;

    fun allows(name: String) = this == Tools || (this == Search && name == "search_public_web")
}

private val explicitSearch = Regex(
    """(?<![\p{L}\p{N}])(загугли|погугли|гугли|найди в (сети|интернете)|поищи|проверь в (сети|интернете)|amadeus search|search the web)(?![\p{L}\p{N}])""",
    RegexOption.IGNORE_CASE
)

internal fun replyMode(provider: Provider, signedIn: Boolean, tools: Boolean, prompt: String): ReplyMode = when {
    tools -> ReplyMode.Tools
    signedIn && (provider == Provider.Plus || explicitSearch.containsMatchIn(prompt)) -> ReplyMode.Search
    // PlusVibe can emit replacement characters at token boundaries in SSE deltas.
    provider == Provider.Plus -> ReplyMode.Whole
    else -> ReplyMode.Stream
}
