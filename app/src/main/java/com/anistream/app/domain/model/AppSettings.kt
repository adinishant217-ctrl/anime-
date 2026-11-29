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
    /**
     * Base URL of the user's Anivexa deployment. Anivexa is self-hosted and
     * publishes no public instance, so this is configurable in Settings.
     */
    val anivexaBaseUrl: String = DEFAULT_ANIVEXA_BASE_URL
) {
    val hasAnivexaServer: Boolean
        get() = anivexaBaseUrl.isNotBlank()

    companion object {
        /**
         * `10.0.2.2` is the Android emulator's alias for the host machine, where
         * Anivexa's documented `npm start` / `node server.js` listens on 4000.
         * A device build needs the user's own LAN or HTTPS address.
         */
        const val DEFAULT_ANIVEXA_BASE_URL = "http://10.0.2.2:4000/"
    }
}
