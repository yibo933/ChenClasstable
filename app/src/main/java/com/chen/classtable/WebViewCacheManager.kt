package com.chen.classtable

import android.content.Context
import android.os.Build
import android.util.Log
import android.webkit.WebView
import java.io.File

/**
 * 网页缓存治理。
 *
 * 1) 采集快照（整页 HTML 的 JSON）放在 cache/webview_capture，导入完成后立即删除，
 *    启动时再清理 10 分钟前的残留，避免每次采集都多出几 MB；
 * 2) WebView 的磁盘缓存（HTTP Cache / Code Cache / GPUCache）超过阈值时清理。
 *
 * 清理只针对缓存文件：不删除 Cookie、不清理 localStorage/IndexedDB，登录状态不受影响。
 */
object WebViewCacheManager {

    private const val TAG = "WakeUpCache"

    /** 超过该大小就在打开网页前清理磁盘缓存（不含 Cookie）。 */
    const val MAX_CACHE_BYTES = 64L * 1024 * 1024

    /** 快照保留时长：足够导入页读取，超时即视为残留。 */
    const val CAPTURE_KEEP_MS = 10L * 60 * 1000

    private const val CAPTURE_DIR = "webview_capture"

    fun captureDir(context: Context): File {
        val dir = File(context.cacheDir, CAPTURE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun captureFile(context: Context, requestId: String): File =
        File(captureDir(context), "capture_" + requestId + ".json")

    /** 删除一次采集快照（导入页读取完成后调用）。 */
    fun deleteCapture(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return runCatching {
            val file = File(path)
            val cacheRoot = context.cacheDir.canonicalPath + File.separator
            // 只允许删除 cache 目录内的文件，避免误删
            file.canonicalPath.startsWith(cacheRoot) && file.isFile && file.delete()
        }.getOrDefault(false)
    }

    /**
     * 清理过期快照，返回删除数量。
     * 同时兼容旧版本直接写在 cacheDir 根目录的 capture_*.json。
     */
    fun pruneCaptures(context: Context, keepMillis: Long = CAPTURE_KEEP_MS): Int {
        val deadline = System.currentTimeMillis() - keepMillis
        var removed = 0
        captureDir(context).listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < deadline && file.delete()) removed++
        }
        context.cacheDir.listFiles()?.forEach { file ->
            val legacy = file.isFile && file.name.startsWith("capture_") && file.name.endsWith(".json")
            if (legacy && file.lastModified() < deadline && file.delete()) removed++
        }
        return removed
    }

    /** WebView 维护的缓存占用；超过 [limit] 立即返回，避免遍历大量文件。 */
    fun cacheBytes(context: Context, limit: Long = MAX_CACHE_BYTES + 1): Long {
        var total = 0L
        val stack = ArrayList<File>()
        stack.add(File(context.cacheDir, "WebView"))
        stack.add(File(dataDir(context), "app_webview"))
        while (stack.isNotEmpty()) {
            val dir = stack.removeAt(stack.size - 1)
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.add(child)
                } else {
                    total += child.length()
                    if (total > limit) return total
                }
            }
        }
        return total
    }

    /**
     * 达到阈值时清理磁盘缓存。必须在 UI 线程调用（WebView API 限制）。
     * @return 清理前的字节数；未达到阈值时返回 0。
     */
    fun trimIfNeeded(webView: WebView, context: Context): Long {
        val before = cacheBytes(context)
        if (before <= MAX_CACHE_BYTES) return 0
        trim(webView, context)
        Log.i(TAG, "trimmed before=" + (before / 1024) + "KB after=" + (cacheBytes(context) / 1024) + "KB")
        return before
    }

    /** 无条件清理 WebView 磁盘缓存（保留 Cookie 与站点登录状态）。 */
    fun trim(webView: WebView, context: Context) {
        runCatching { webView.clearCache(true) }
        // V8 Code Cache / GPU Cache 不受 clearCache 影响，单独删除（会按需重建）
        runCatching { File(context.cacheDir, "WebView/Default/HTTP Cache/Code Cache").deleteRecursively() }
        runCatching { File(context.cacheDir, "WebView/Default/GPUCache").deleteRecursively() }
    }

    private fun dataDir(context: Context): File =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.dataDir
        } else {
            context.filesDir.parentFile ?: context.cacheDir
        }
}
