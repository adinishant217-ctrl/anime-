package com.anistream.app.domain.model

enum class ThemeMode {
    MIDNIGHT,
    DARK,
    AMOLED
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.MIDNIGHT,
    val autoplayNext: Boolean = true,
    val preferHighestQuality: Boolean = true,
    val searchHistory: List<String> = emptyList(),
    /** Jellyfin server base URL, or blank when no library provider is configured. */
    val jellyfinServerUrl: String = "",
    /** Jellyfin API key created by the user; stored only on this device. */
    val jellyfinApiKey: String = ""
) {
    val hasJellyfinLibrary: Boolean
        get() = jellyfinServerUrl.isNotBlank() && jellyfinApiKey.isNotBlank()
}
