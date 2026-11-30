package com.chen.classtable

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.widget.ImageViewCompat
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * 移动端浏览器式网页页：
 * 顶部地址栏 + 中间 WebView + 底部四功能 Dock（解析 / 刷新 / 改 UA / 识别并采集）。
 *
 * 采集到的课程以「小陈课表标准 JSON」回传给导入页，沿用现有的覆盖/新建课表流程，
 * 不重写课程模型，也不改动教务网站页面内容。
 */
class WebViewActivity : BaseActivity() {

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_FINAL_URL = "final_url"
        const val EXTRA_CAPTURE_JSON = "capture_json"
        const val EXTRA_CAPTURE_PATH = "capture_path"
        const val EXTRA_COLLECT_JSON = "collect_json"
        const val DEMO_ASSET = "file:///android_asset/demo_school.html"

        private const val COLLECT_STEPS = 6
    }

    private lateinit var webView: WebView
    private lateinit var addressBarContainer: LinearLayout
    private lateinit var dockContainer: LinearLayout
    private lateinit var tvAddress: TextView
    private lateinit var tvPageInfo: TextView
    private lateinit var ivSecurity: ImageButton
    private lateinit var loadProgress: LinearProgressIndicator

    private lateinit var controller: WebViewController
    private lateinit var parser: WebPageParser
    private lateinit var uaManager: UserAgentManager
    private lateinit var dock: WebViewDockAdapter

    private val worker = Executors.newSingleThreadExecutor()

    private var pageTitle = ""
    private var statusText = ""
    private var analysisRunning = false
    private var collectRunning = false
    private var lastCapture: com.chen.classtable.capture.CaptureResult? = null
    private var lastCollectedJson: String? = null
    private var lastCapturePath: String? = null
    private var parseSheet: ParseSheet? = null
    private var collectSheet: CollectTaskSheet? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_webview)
        AppSettings.load(this)

        webView = findViewById(R.id.webView)
        addressBarContainer = findViewById(R.id.addressBarContainer)
        dockContainer = findViewById(R.id.dockContainer)
        tvAddress = findViewById(R.id.tvAddress)
        tvPageInfo = findViewById(R.id.tvPageInfo)
        ivSecurity = findViewById(R.id.ivSecurity)
        loadProgress = findViewById(R.id.loadProgress)

        webView.setBackgroundColor(ContextCompat.getColor(this, R.color.w_surface))

        val requestedUrl = intent.getStringExtra(EXTRA_URL)?.takeIf { it.isNotBlank() } ?: DEMO_ASSET
        val allowLocalAsset = requestedUrl.startsWith("file:///android_asset/")

        uaManager = UserAgentManager(this)
        controller = WebViewController(this, webView)
        controller.listener = browserListener
        controller.configure(allowLocalAsset, uaManager.currentUa())
        parser = WebPageParser(webView)

        dock = WebViewDockAdapter(dockContainer) { action -> onDockAction(action) }

        findViewById<View>(R.id.btnCopyUrl).setOnClickListener { copyAddress() }
        findViewById<View>(R.id.btnClosePage).setOnClickListener { closePage() }
        // 地址栏左侧的页面信息入口：打开「网页解析」面板
        ivSecurity.setOnClickListener { openParseSheet() }

        // 缓存治理：清理过期采集快照，并在 WebView 缓存超过阈值时先清磁盘缓存
        // （只清缓存文件，Cookie 与登录状态保持不变）
        WebViewCacheManager.pruneCaptures(this)
        WebViewCacheManager.trimIfNeeded(webView, this)

        setupInsets()
        refreshAddressBar()
        updateBackAvailability()
        controller.load(requestedUrl)
    }

    // ---------------- 顶部地址栏 ----------------

    private val browserListener = object : WebViewController.Listener {

        override fun onPageStarted(url: String) {
            pageTitle = ""
            statusText = "加载中…"
            lastCollectedJson = null
            showProgress(0)
            dock.setActive(WebViewDockAdapter.Action.REFRESH)
            updateBackAvailability()
            refreshAddressBar()
        }

        override fun onProgress(progress: Int) {
            if (!controller.isLoading && progress >= 100) return
            showProgress(progress)
        }

        override fun onPageFinished(url: String, title: String, canGoBack: Boolean) {
            pageTitle = title
            statusText = "已加载"
            hideProgress()
            dock.setActive(null)
            updateBackAvailability()
            refreshAddressBar()
        }

        override fun onLoadFailed(message: String) {
            statusText = message
            hideProgress()
            dock.setActive(null)
            updateBackAvailability()
            refreshAddressBar()
            toast(message)
        }

        override fun onTitleChanged(title: String) {
            if (title.isNotBlank()) {
                pageTitle = title
                refreshAddressBar()
            }
        }

        override fun onBlockedScheme(scheme: String) {
            toast("已拦截外部协议链接：" + scheme)
        }
    }

    private fun refreshAddressBar() {
        val url = controller.currentUrl()
        tvAddress.text = url.ifBlank { "未加载页面" }
        updateSecurity(url)
        val parts = ArrayList<String>(2)
        if (pageTitle.isNotBlank()) parts.add(pageTitle)
        if (statusText.isNotBlank()) parts.add(statusText)
        tvPageInfo.text = parts.joinToString(" · ")
    }

    private fun updateSecurity(url: String) {
        val color: Int
        val icon: Int
        when {
            url.startsWith("https://") -> {
                icon = R.drawable.ic_lock
                color = ContextCompat.getColor(this, R.color.w_secondary)
            }
            url.startsWith("http://") -> {
                icon = R.drawable.ic_lock_open
                color = ContextCompat.getColor(this, R.color.w_error)
            }
            url.startsWith("file://") -> {
                icon = R.drawable.ic_note
                color = ContextCompat.getColor(this, R.color.w_on_surface_variant)
            }
            else -> {
                icon = R.drawable.ic_info
                color = ContextCompat.getColor(this, R.color.w_on_surface_variant)
            }
        }
        ivSecurity.setImageResource(icon)
        ImageViewCompat.setImageTintList(ivSecurity, ColorStateList.valueOf(color))
        ivSecurity.contentDescription = when {
            url.startsWith("https://") -> "安全连接（HTTPS）"
            url.startsWith("http://") -> "不安全连接（HTTP 未加密）"
            url.startsWith("file://") -> "本地页面"
            else -> "未知连接状态"
        }
    }

    private fun showProgress(progress: Int) {
        loadProgress.visibility = View.VISIBLE
        loadProgress.isIndeterminate = false
        loadProgress.setProgressCompat(progress.coerceIn(0, 100), true)
        statusText = "加载中 " + progress.coerceIn(0, 100) + "%"
        refreshAddressBar()
    }

    private fun hideProgress() {
        loadProgress.visibility = View.INVISIBLE
    }

    private fun copyAddress() {
        val url = controller.currentUrl().ifBlank { tvAddress.text.toString() }
        if (url.isBlank() || url == "未加载页面") {
            toast("当前没有可复制的地址")
            return
        }
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (manager == null) {
            toast("当前设备不支持剪贴板")
            return
        }
        manager.setPrimaryClip(ClipData.newPlainText("网页地址", url))
        toast("已复制网页地址")
    }

    private fun closePage() {
        setResult(RESULT_CANCELED)
        finish()
    }

    // ---------------- Dock ----------------

    private fun onDockAction(action: WebViewDockAdapter.Action) {
        when (action) {
            WebViewDockAdapter.Action.BACK -> goBackPage()
            WebViewDockAdapter.Action.REFRESH -> reloadPage()
            WebViewDockAdapter.Action.USER_AGENT -> openUserAgentSheet()
            WebViewDockAdapter.Action.COLLECT -> startCollect()
        }
    }

    /** 返回上一页网页；没有历史栈时给出提示而不是直接退出。 */
    private fun goBackPage() {
        if (collectRunning) {
            toast("正在采集，请稍候")
            return
        }
        if (!controller.canGoBack()) {
            toast("没有上一页了")
            return
        }
        dock.setActive(WebViewDockAdapter.Action.BACK)
        controller.goBack()
    }

    private fun updateBackAvailability() {
        dock.setActionEnabled(WebViewDockAdapter.Action.BACK, controller.canGoBack())
    }

    private fun reloadPage() {
        if (collectRunning) {
            toast("正在采集，请稍候")
            return
        }
        if (controller.isLoading) {
            toast("页面正在加载，请稍候")
            return
        }
        if (controller.currentUrl().isBlank()) {
            toast("当前没有可刷新的页面")
            return
        }
        dock.setActive(WebViewDockAdapter.Action.REFRESH)
        statusText = "正在刷新…"
        refreshAddressBar()
        controller.reload()
    }

    private fun openUserAgentSheet() {
        if (collectRunning) {
            toast("正在采集，请稍候")
            return
        }
        UserAgentSheet(this, uaManager) { profile ->
            dock.setActive(WebViewDockAdapter.Action.USER_AGENT)
            controller.applyUserAgent(uaManager.currentUa())
            statusText = "已切换 UA：" + profile.label
            refreshAddressBar()
            toast("已切换为" + profile.label + "，正在重新加载")
            if (controller.currentUrl().isNotBlank()) {
                controller.reload()
            } else {
                dock.setActive(null)
            }
        }.show()
    }

    // ---------------- 解析 ----------------

    private fun openParseSheet() {
        if (analysisRunning) {
            toast("正在解析页面，请稍候")
            return
        }
        if (collectRunning) {
            toast("正在采集，请稍候")
            return
        }
        val sheet = ParseSheet(
            activity = this,
            onRefresh = { runAnalysis() },
            onCollect = {
                parseSheet?.dismiss()
                startCollect()
            }
        )
        parseSheet = sheet
        sheet.show()
        sheet.renderLoading()
        runAnalysis()
    }

    private fun runAnalysis() {
        if (analysisRunning || collectRunning) return
        analysisRunning = true
        parseSheet?.renderLoading()
        val requestId = UUID.randomUUID().toString()
        parser.capture(requestId) { result, error ->
            if (result == null || error != null) {
                analysisRunning = false
                parseSheet?.renderError(error ?: "页面数据为空")
                return@capture
            }
            worker.execute {
                val analysis = runCatching { parser.analyze(result, AppSettings.maxWeek) }.getOrNull()
                runOnUiThread {
                    analysisRunning = false
                    if (analysis == null) {
                        parseSheet?.renderError("页面结构分析失败")
                    } else {
                        parseSheet?.render(analysis)
                    }
                }
            }
        }
    }

    // ---------------- 识别并采集 ----------------

    private fun startCollect() {
        if (collectRunning) {
            toast("正在采集中，请稍候")
            return
        }
        if (analysisRunning) {
            toast("正在解析页面，请稍候")
            return
        }
        collectRunning = true
        dock.setActive(WebViewDockAdapter.Action.COLLECT)

        val sheet = CollectTaskSheet(
            activity = this,
            onImport = { importCollectedCourses() },
            onRetry = {
                collectSheet?.dismiss()
                collectSheet = null
                collectRunning = false
                startCollect()
            }
        )
        collectSheet = sheet
        sheet.show()
        sheet.step(1, COLLECT_STEPS, "检查页面加载状态…")
        sheet.log("开始识别并采集：" + controller.currentUrl())

        if (controller.isLoading || controller.progress() < 100) {
            finishCollectFailure("页面尚未加载完成（进度 " + controller.progress() + "%），请稍后重试")
            return
        }
        sheet.log("页面已加载完成，标题：" + pageTitle.ifBlank { "（无标题）" })
        sheet.step(2, COLLECT_STEPS, "读取 DOM 与 iframe…")

        val requestId = UUID.randomUUID().toString()
        parser.capture(requestId) { result, error ->
            if (result == null || error != null) {
                finishCollectFailure(error ?: "页面数据为空，可能尚未加载完成")
                return@capture
            }
            lastCapture = result
            sheet.step(2, COLLECT_STEPS, "已读取 " + result.documents.size + " 个文档，正在分析…")
            sheet.log("捕获文档 " + result.documents.size + " 个")
            worker.execute {
                val analysis = runCatching { parser.analyze(result, AppSettings.maxWeek) }.getOrNull()
                runOnUiThread {
                    if (analysis == null) {
                        finishCollectFailure("页面结构分析失败")
                    } else {
                        onAnalysisReady(analysis, sheet, requestId)
                    }
                }
            }
        }
    }

    private fun onAnalysisReady(
        analysis: WebPageParser.PageAnalysis,
        sheet: CollectTaskSheet,
        requestId: String
    ) {
        sheet.step(3, COLLECT_STEPS, "检查登录状态与课表页…")
        sheet.log("登录状态：" + analysis.loginState)
        sheet.log(
            "页面统计：表格 " + analysis.tableCount + " 个，课程候选单元格 " +
                analysis.candidateCells + " 个"
        )

        if (analysis.loginPage && analysis.parsedCourses == 0) {
            finishCollectFailure("当前仍停留在登录页，请先完成登录后再采集")
            return
        }

        // 即使没有解析到课程，也继续走采集器：它会把每个文档（含跨域 iframe）
        // 的真实状态写进日志，避免只给出笼统的失败原因。
        sheet.step(4, COLLECT_STEPS, "提取课程…")
        worker.execute {
            val collector = CourseCollector(AppSettings.maxWeek, AppSettings.dayPeriods)
            val outcome = runCatching { collector.collect(analysis) }.getOrNull()
            runOnUiThread {
                if (outcome == null) {
                    finishCollectFailure("课程提取失败")
                    return@runOnUiThread
                }
                outcome.log.forEach { sheet.log(it) }
                sheet.counts(outcome.found, outcome.success, outcome.abnormal)
                if (!outcome.ok) {
                    finishCollectFailure(outcome.failure ?: "未采集到课程")
                    return@runOnUiThread
                }
                sheet.step(5, COLLECT_STEPS, "校验并生成标准课程 JSON…")
                lastCollectedJson = outcome.json
                persistCaptureSnapshot(requestId)
                sheet.step(COLLECT_STEPS, COLLECT_STEPS, "完成")
                val extra = if (outcome.abnormal > 0) "，异常 " + outcome.abnormal + " 条" else ""
                sheet.finishSuccess("采集完成：" + outcome.success + " 条课程" + extra)
                collectRunning = false
                dock.setActive(null)
            }
        }
    }

    private fun finishCollectFailure(message: String) {
        collectSheet?.finishFailure(message)
        collectRunning = false
        dock.setActive(null)
        toast(message)
    }

    private fun persistCaptureSnapshot(requestId: String) {
        val capture = lastCapture ?: return
        runCatching {
            val file = WebViewCacheManager.captureFile(this, requestId)
            file.writeText(capture.toJson())
            lastCapturePath = file.absolutePath
        }
    }

    private fun importCollectedCourses() {
        val json = lastCollectedJson
        if (json.isNullOrBlank()) {
            toast("还没有可导入的采集结果")
            return
        }
        val data = Intent().apply {
            putExtra(EXTRA_COLLECT_JSON, json)
            putExtra(EXTRA_FINAL_URL, controller.currentUrl())
            lastCapturePath?.let { putExtra(EXTRA_CAPTURE_PATH, it) }
        }
        setResult(RESULT_OK, data)
        collectSheet?.dismiss()
        finish()
    }

    // ---------------- Insets ----------------

    private fun setupInsets() {
        val root = findViewById<View>(R.id.webRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = SystemBarInsets.resolve(insets, includeIme = true)
            applyChromeGeometry(safe)
            insets
        }
        val layoutListener = object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                v: View,
                left: Int,
                top: Int,
                right: Int,
                bottom: Int,
                oldLeft: Int,
                oldTop: Int,
                oldRight: Int,
                oldBottom: Int
            ) {
                updateWebViewInsets()
            }
        }
        addressBarContainer.addOnLayoutChangeListener(layoutListener)
        dockContainer.addOnLayoutChangeListener(layoutListener)
        ViewCompat.requestApplyInsets(root)
        root.post { updateWebViewInsets() }
    }

    /**
     * 只在这里应用一次系统安全区：
     * - 地址栏：顶部/左右安全区 → 状态栏内边距；
     * - Dock：底部安全区 → 外边距（手势导航与三键导航都能正确避让）；
     * - WebView：按地址栏/Dock 的实际高度设置内容内边距，避免遮挡网页内容。
     * 不使用固定 dp 模拟导航栏高度。
     */
    private fun applyChromeGeometry(safe: SystemBarInsets.Values) {
        if (addressBarContainer.paddingTop != safe.top ||
            addressBarContainer.paddingLeft != safe.left ||
            addressBarContainer.paddingRight != safe.right
        ) {
            addressBarContainer.setPadding(safe.left, safe.top, safe.right, 0)
        }
        val params = dockContainer.layoutParams as FrameLayout.LayoutParams
        val side = dp(14) + maxOf(safe.left, safe.right)
        val bottom = dp(12) + safe.bottom
        if (params.leftMargin != side || params.rightMargin != side || params.bottomMargin != bottom) {
            params.leftMargin = side
            params.rightMargin = side
            params.bottomMargin = bottom
            dockContainer.layoutParams = params
        }
        updateWebViewInsets()
    }

    /**
     * WebView 用外边距让出地址栏与 Dock 的位置。
     * WebView 自身不支持用 padding 内缩页面视口，因此这里改成布局边距；
     * 页面容器仍然铺满整屏，背景会延伸到系统安全区之外。
     */
    private fun updateWebViewInsets() {
        val top = addressBarContainer.height
        val dockParams = dockContainer.layoutParams as FrameLayout.LayoutParams
        val bottom = dockContainer.height + dockParams.bottomMargin + dp(4)
        val params = webView.layoutParams as FrameLayout.LayoutParams
        if (params.topMargin == top && params.bottomMargin == bottom) return
        params.topMargin = top
        params.bottomMargin = bottom
        webView.layoutParams = params
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // ---------------- 生命周期 ----------------

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        ViewCompat.requestApplyInsets(findViewById(R.id.webRoot))
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        // 离开网页页时再检查一次：长时间浏览后缓存不会一直留在高处。
        // 只清理缓存文件，Cookie 与登录状态保持不变。
        if (!isChangingConfigurations) {
            WebViewCacheManager.trimIfNeeded(webView, this)
        }
    }

    @Deprecated("Deprecated in API 33")
    override fun onBackPressed() {
        if (controller.canGoBack()) {
            controller.goBack()
            return
        }
        setResult(RESULT_CANCELED)
        super.onBackPressed()
    }

    override fun onDestroy() {
        worker.shutdownNow()
        // 面板必须显式关闭，避免 Activity 销毁后遗留窗口
        parseSheet?.dismiss()
        collectSheet?.dismiss()
        parseSheet = null
        collectSheet = null
        controller.destroy()
        super.onDestroy()
    }
}
