package com.chen.classtable

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Build
import android.os.Message
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * WebView 的加载、刷新与导航控制。
 *
 * 只负责“浏览器”这一层：设置项、UA、Cookie、错误与进度回调。
 * 页面结构解析和课程采集分别交给 [WebPageParser] 与 [CourseCollector]。
 *
 * 不注册 JavascriptInterface：所有 DOM 结果都通过 evaluateJavascript 回调取回，
 * 不可信网页没有任何可以调用的本地接口。
 */
class WebViewController(
    private val activity: Activity,
    private val webView: WebView
) {

    interface Listener {
        fun onPageStarted(url: String)
        fun onProgress(progress: Int)
        fun onPageFinished(url: String, title: String, canGoBack: Boolean)
        fun onLoadFailed(message: String)
        fun onTitleChanged(title: String)
        fun onBlockedScheme(scheme: String)
    }

    var listener: Listener? = null

    var isLoading: Boolean = false
        private set

    fun currentUrl(): String = webView.url ?: ""

    fun progress(): Int = webView.progress

    fun pageTitle(): String = webView.title ?: ""

    fun canGoBack(): Boolean = webView.canGoBack()

    fun goBack(): Boolean {
        if (!webView.canGoBack()) return false
        webView.goBack()
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(allowLocalAsset: Boolean, userAgent: String) {
        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // 最小权限：只有本地演示页才允许文件访问
        settings.allowFileAccess = allowLocalAsset
        settings.allowContentAccess = false
        settings.databaseEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            settings.allowFileAccessFromFileURLs = allowLocalAsset
            settings.allowUniversalAccessFromFileURLs = false
        }
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportMultipleWindows(false)
        settings.setGeolocationEnabled(false)
        @Suppress("DEPRECATION")
        settings.setSavePassword(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        settings.userAgentString = userAgent

        val cookies = CookieManager.getInstance()
        cookies.setAcceptCookie(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookies.setAcceptThirdPartyCookies(webView, true)
        }

        webView.webViewClient = client
        webView.webChromeClient = chrome
    }

    fun applyUserAgent(userAgent: String) {
        webView.settings.userAgentString = userAgent
    }

    fun load(rawUrl: String) {
        val url = normalizeUrl(rawUrl)
        if (url.isEmpty()) return
        isLoading = true
        webView.loadUrl(url)
    }

    fun reload() {
        val url = webView.url
        if (url.isNullOrBlank()) return
        isLoading = true
        webView.reload()
    }

    fun destroy() {
        webView.stopLoading()
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = null
        webView.destroy()
    }

    /** 补全协议；只接受 WebView 能安全处理的协议。 */
    private fun normalizeUrl(raw: String): String {
        val url = raw.trim()
        if (url.isEmpty()) return ""
        val lower = url.lowercase()
        val known = listOf(
            "http://", "https://", "file://", "about:", "data:", "content://"
        )
        if (known.any { lower.startsWith(it) }) return url
        if (!url.contains("://") && !url.contains(' ')) return "https://$url"
        return url
    }

    private fun isAllowedScheme(scheme: String): Boolean =
        scheme == "http" || scheme == "https" || scheme == "file" ||
            scheme == "about" || scheme == "data" || scheme == "blob"

    private val client = object : WebViewClient() {

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            isLoading = true
            listener?.onPageStarted(url.orEmpty())
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            isLoading = false
            listener?.onPageFinished(
                url.orEmpty(),
                view?.title.orEmpty(),
                view?.canGoBack() == true
            )
        }

        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val uri = request?.url ?: return false
            val scheme = uri.scheme?.lowercase().orEmpty()
            if (isAllowedScheme(scheme)) return false
            listener?.onBlockedScheme(scheme)
            return true
        }

        @Suppress("DEPRECATION", "OverridingDeprecatedMember")
        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
            val scheme = url?.substringBefore(":", "")?.lowercase().orEmpty()
            if (scheme.isEmpty() || isAllowedScheme(scheme)) return false
            listener?.onBlockedScheme(scheme)
            return true
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            if (request?.isForMainFrame != true) return
            isLoading = false
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) error?.errorCode ?: -1 else -1
            val desc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                error?.description?.toString().orEmpty()
            } else {
                ""
            }
            listener?.onLoadFailed(
                if (desc.isBlank()) "网页加载失败（错误码 $code）" else "网页加载失败：$desc（$code）"
            )
        }

        @Suppress("DEPRECATION", "OverridingDeprecatedMember")
        override fun onReceivedError(
            view: WebView?,
            errorCode: Int,
            description: String?,
            failingUrl: String?
        ) {
            if (failingUrl != null && failingUrl != view?.url) return
            isLoading = false
            listener?.onLoadFailed(
                "网页加载失败：${description ?: "未知错误"}（$errorCode）"
            )
        }

        override fun onReceivedHttpError(
            view: WebView?,
            request: WebResourceRequest?,
            errorResponse: WebResourceResponse?
        ) {
            if (request?.isForMainFrame != true) return
            val status = errorResponse?.statusCode ?: 0
            if (status >= 400) listener?.onLoadFailed("服务器返回 HTTP $status")
        }

        /**
         * 证书异常一律阻断：不提供“继续访问”，也不把 UA 之类的手段当成绕过方式。
         */
        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler?,
            error: SslError?
        ) {
            handler?.cancel()
            val reason = when (error?.primaryError) {
                SslError.SSL_DATE_INVALID -> "证书日期无效"
                SslError.SSL_EXPIRED -> "证书已过期"
                SslError.SSL_IDMISMATCH -> "证书与站点不一致"
                SslError.SSL_NOTYETVALID -> "证书尚未生效"
                SslError.SSL_UNTRUSTED -> "证书不受信任"
                else -> "证书校验失败"
            }
            listener?.onLoadFailed("$reason，已阻止加载")
        }
    }

    private val chrome = object : WebChromeClient() {

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            listener?.onProgress(newProgress)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            listener?.onTitleChanged(title.orEmpty())
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean = false
    }
}
