package moe.https.syncthing.storage

interface AppSettingPrivateStorage {
    fun getBoolean(key: String, defaultValue: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)

    fun getInt(key: String, defaultValue: Int): Int
    fun putInt(key: String, value: Int)

    fun getLong(key: String, defaultValue: Long): Long
    fun putLong(key: String, value: Long)

    fun getFloat(key: String, defaultValue: Float): Float
    fun putFloat(key: String, value: Float)

    fun getString(key: String, defaultValue: String? = null): String?
    fun putString(key: String, value: String?)

    fun getStringSet(key: String, defaultValue: Set<String>? = null): Set<String>?
    fun putStringSet(key: String, value: Set<String>?)

    fun contains(key: String): Boolean
    fun remove(key: String)

    companion object {
        const val KEY_DEVELOPER_MODE = "developer_mode"
        const val KEY_AUTO_START_MODE = "auto_start_mode"
        const val KEY_AUTO_START_CONDITION = "auto_start_condition"
        const val KEY_GUI_UNIX_SOCKET = "gui_unix_socket"
        const val KEY_PROTOCOL_STACK = "protocol_stack"
        const val KEY_LISTEN_PREFERENCE = "listen_prefer"
        const val KEY_DISCOVERY_PREFERENCE = "discovery_prefer"
        const val KEY_BOTTOM_BAR_PAGES = "bottom_bar_pages"
        const val KEY_BOTTOM_BAR_DEFAULT_PAGE = "bottom_bar_default_page"
        const val KEY_FLOATING_BOTTOM_BAR = "floating_bottom_bar"
        const val KEY_TOP_BAR_BLUR = "top_bar_blur"
        const val KEY_SHOW_BOTTOM_BAR_LABELS = "show_bottom_bar_labels"
        const val KEY_BOTTOM_BAR_BLUR = "bottom_bar_blur"
        const val KEY_ACCESSIBILITY_SHOW_BORDERS = "accessibility_show_borders"
        const val KEY_ACCESSIBILITY_ENHANCE_CONTRAST = "accessibility_enhance_contrast"
        const val KEY_ACCESSIBILITY_SHOW_STATE_INDICATORS = "accessibility_show_state_indicators"
        const val KEY_MONET_ENABLED = "monet_enabled"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_APP_LANGUAGE = "app_language"
    }
}
