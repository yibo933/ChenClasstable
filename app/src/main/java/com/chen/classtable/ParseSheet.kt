package com.chen.classtable

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton

/**
 * 底部半屏「解析」面板：展示当前网页的真实结构分析。
 *
 * 只做展示，不修改网页内容；分析动作由 [WebViewActivity] 通过 WebPageParser 执行。
 */
class ParseSheet(
    private val activity: Activity,
    private val onRefresh: () -> Unit,
    private val onCollect: () -> Unit
) {

    private var dialog: BottomSheetDialog? = null

    private var tvState: TextView? = null
    private var tvTitle: TextView? = null
    private var tvUrl: TextView? = null
    private var tvLogin: TextView? = null
    private var tvDom: TextView? = null
    private var tvFrames: TextView? = null
    private var tvTables: TextView? = null
    private var tvNodes: TextView? = null
    private var tvStructure: TextView? = null
    private var tvDocs: TextView? = null
    private var tvDiag: TextView? = null

    fun isShowing(): Boolean = dialog?.isShowing == true

    fun show() {
        val sheetDialog = BottomSheetDialog(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.sheet_page_parse, null)
        sheetDialog.setContentView(view)
        sheetDialog.window?.let { window ->
            SystemBarInsets.configureDialogWindow(window)
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

        tvState = view.findViewById(R.id.tvParseState)
        tvTitle = view.findViewById(R.id.tvParseTitle)
        tvUrl = view.findViewById(R.id.tvParseUrl)
        tvLogin = view.findViewById(R.id.tvParseLogin)
        tvDom = view.findViewById(R.id.tvParseDom)
        tvFrames = view.findViewById(R.id.tvParseFrames)
        tvTables = view.findViewById(R.id.tvParseTables)
        tvNodes = view.findViewById(R.id.tvParseNodes)
        tvStructure = view.findViewById(R.id.tvParseStructure)
        tvDocs = view.findViewById(R.id.tvParseDocs)
        tvDiag = view.findViewById(R.id.tvParseDiag)

        view.findViewById<MaterialButton>(R.id.btnParseRefresh).setOnClickListener { onRefresh() }
        view.findViewById<MaterialButton>(R.id.btnParseCollect).setOnClickListener { onCollect() }

        val scroll = view.findViewById<MaxHeightScrollView>(R.id.parseScroll)
        sheetDialog.setOnShowListener {
            val sheet = sheetDialog.findViewById<View>(
                com.google.android.material.R.id.design_bottom_sheet
            )
            sheet?.setBackgroundResource(R.drawable.bg_bottom_sheet)
            sheetDialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            sheetDialog.behavior.skipCollapsed = true
            val screenHeight = activity.resources.displayMetrics.heightPixels
            scroll.maxHeightPx = (screenHeight * 0.45f).toInt()
        }
        sheetDialog.setOnDismissListener { dialog = null }
        dialog = sheetDialog
        sheetDialog.show()
    }

    fun renderLoading() {
        setChip("分析中…", R.drawable.bg_status_chip_neutral, R.color.w_on_surface_variant)
        tvStructure?.text = "正在读取页面 DOM（主文档 + 同源 iframe）…"
        tvDiag?.visibility = View.GONE
    }

    fun renderError(message: String) {
        setChip("分析失败", R.drawable.bg_status_chip_error, R.color.w_on_error)
        tvTitle?.text = "—"
        tvUrl?.text = "—"
        tvLogin?.text = "—"
        tvDom?.text = "—"
        tvFrames?.text = "—"
        tvTables?.text = "—"
        tvNodes?.text = "—"
        tvStructure?.text = "无法分析当前页面。"
        tvDocs?.text = "—"
        tvDiag?.text = message
        tvDiag?.visibility = View.VISIBLE
    }

    fun render(analysis: WebPageParser.PageAnalysis) {
        if (analysis.ok) {
            setChip("可采集", R.drawable.bg_status_chip, R.color.w_on_secondary_container)
        } else {
            setChip("未发现课表", R.drawable.bg_status_chip_neutral, R.color.w_on_surface_variant)
        }
        tvTitle?.text = analysis.title.ifBlank { "（无标题）" }
        tvUrl?.text = analysis.url.ifBlank { "—" }
        tvLogin?.text = analysis.loginState
        tvDom?.text = if (analysis.domAccessible) "可访问" else "不可访问"
        tvFrames?.text = if (analysis.iframeTotal == 0) {
            "0 个"
        } else {
            analysis.iframeTotal.toString() + " 个（可读 " + analysis.iframeReadable + "）"
        }
        tvTables?.text = analysis.tableCount.toString() + " 个"
        tvNodes?.text = "候选 " + analysis.candidateCells + " 个 · 解析 " + analysis.parsedCourses + " 条"
        tvStructure?.text = analysis.structure.joinToString("\n")
        tvDocs?.text = analysis.docs.joinToString("\n") { doc ->
            val prefix = if (doc.level == 0) "主文档" else "iframe #" + doc.level
            if (doc.accessible) {
                prefix + " · " + doc.typeName + " · 表格 " + doc.tableCount +
                    " · 课程 " + doc.courses.size + " 条"
            } else {
                prefix + " · " + doc.status +
                    (if (doc.message.isNotBlank()) " · " + doc.message else "")
            }
        }
        val diag = analysis.diagnostics.filter { it.isNotBlank() }
        if (diag.isEmpty()) {
            tvDiag?.visibility = View.GONE
        } else {
            tvDiag?.text = "诊断信息\n" + diag.take(8).joinToString("\n") { "· " + it }
            tvDiag?.visibility = View.VISIBLE
        }
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    private fun setChip(text: String, backgroundRes: Int, textColorRes: Int) {
        val chip = tvState ?: return
        chip.text = text
        chip.setBackgroundResource(backgroundRes)
        chip.setTextColor(ContextCompat.getColor(activity, textColorRes))
    }
}
