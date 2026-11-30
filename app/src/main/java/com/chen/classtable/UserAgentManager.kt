package com.chen.classtable

import android.content.Context
import android.webkit.WebSettings

/**
 * 浏览器标识（User-Agent）管理。
 *
 * 这里只切换网页识别到的浏览器标识：不读取、不构造设备真实硬件信息，
 * 也不作为绕过网站安全验证的手段。选择结果会持久化，下次进入网页页继续生效。
 */
class UserAgentManager(context: Context) {

    enum class Profile(val label: String, val desc: String) {
        DEFAULT("默认 WebView UA", "系统 WebView 自带标识"),
        PHONE("Android 手机 UA", "通用 Android 手机 Chrome 标识"),
        TABLET("Android 平板 UA", "通用 Android 平板 Chrome 标识"),
        DESKTOP("桌面浏览器 UA", "桌面 Chrome 标识，适合电脑版教务页面"),
        CUSTOM("自定义 UA", "手动填写 User-Agent 字符串")
    }

    private val prefs = context.applicationContext
        .getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private val defaultUa: String = runCatching {
        WebSettings.getDefaultUserAgent(context)
    }.getOrElse { FALLBACK_UA }

    var profile: Profile
        get() {
            val raw = prefs.getString(KEY_PROFILE, DEFAULT_PROFILE.name) ?: DEFAULT_PROFILE.name
            return runCatching { Profile.valueOf(raw) }.getOrDefault(DEFAULT_PROFILE)
        }
        set(value) {
            prefs.edit().putString(KEY_PROFILE, value.name).apply()
        }

    var customUa: String
        get() = (prefs.getString(KEY_CUSTOM, "") ?: "").trim()
        set(value) {
            prefs.edit().putString(KEY_CUSTOM, value.trim().take(MAX_CUSTOM_LENGTH)).apply()
        }

    fun systemDefaultUa(): String = defaultUa

    fun currentUa(): String = uaFor(profile)

    fun uaFor(target: Profile): String = when (target) {
        Profile.DEFAULT -> defaultUa
        Profile.PHONE -> PHONE_UA
        Profile.TABLET -> TABLET_UA
        Profile.DESKTOP -> DESKTOP_UA
        Profile.CUSTOM -> customUa.ifBlank { defaultUa }
    }

    /** 面板上展示的当前选择摘要。 */
    fun summary(target: Profile = profile): String = when (target) {
        Profile.CUSTOM -> customUa.ifBlank { "未填写，暂用默认 UA" }
        else -> target.label
    }

    companion object {
        private const val PREF = "webview_ua"
        private const val KEY_PROFILE = "ua_profile"
        private const val KEY_CUSTOM = "ua_custom"
        const val MAX_CUSTOM_LENGTH = 512

        /**
         * 旧版本固定使用桌面 UA 打开教务页面，首次升级保持同样的默认值，
         * 避免页面渲染方式突变；用户可在「改 UA」中改回默认 WebView UA。
         */
        private val DEFAULT_PROFILE = Profile.DESKTOP

        private const val FALLBACK_UA =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36"

        private const val PHONE_UA =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Mobile Safari/537.36"

        private const val TABLET_UA =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"

        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Safari/537.36"
    }
}
