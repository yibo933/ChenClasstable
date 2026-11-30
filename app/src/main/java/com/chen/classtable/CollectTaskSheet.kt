package com.chen.classtable

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator

/**
 * 「识别并采集」独立任务面板：任务状态、进度、课程计数与采集日志。
 */
class CollectTaskSheet(
    private val activity: Activity,
    private val onImport: () -> Unit,
    private val onRetry: () -> Unit
) {

    private var dialog: BottomSheetDialog? = null
    private var tvState: TextView? = null
    private var tvStep: TextView? = null
    private var tvFound: TextView? = null
    private var tvSuccess: TextView? = null
    private var tvAbnormal: TextView? = null
    private var tvLog: TextView? = null
    private var logScroll: ScrollView? = null
    private var progress: LinearProgressIndicator? = null
    private var btnImport: MaterialButton? = null
    private var btnRetry: MaterialButton? = null
    private var btnClose: MaterialButton? = null
    private val logLines = StringBuilder()

    fun isShowing(): Boolean = dialog?.isShowing == true

    fun show() {
        val sheetDialog = BottomSheetDialog(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.sheet_collect_task, null)
        sheetDialog.setContentView(view)
        sheetDialog.window?.let { window ->
            SystemBarInsets.configureDialogWindow(window)
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

        tvState = view.findViewById(R.id.tvTaskState)
        tvStep = view.findViewById(R.id.tvTaskStep)
        tvFound = view.findViewById(R.id.tvTaskFound)
        tvSuccess = view.findViewById(R.id.tvTaskSuccess)
        tvAbnormal = view.findViewById(R.id.tvTaskAbnormal)
        tvLog = view.findViewById(R.id.tvTaskLog)
        logScroll = view.findViewById(R.id.taskLogScroll)
        progress = view.findViewById(R.id.taskProgress)
        btnImport = view.findViewById(R.id.btnTaskImport)
        btnRetry = view.findViewById(R.id.btnTaskRetry)
        btnClose = view.findViewById(R.id.btnTaskClose)

        btnImport?.isEnabled = false
        btnRetry?.isEnabled = false
        btnRetry?.setOnClickListener { onRetry() }
        btnImport?.setOnClickListener { onImport() }
        btnClose?.setOnClickListener { dismiss() }
        setChip("进行中", R.drawable.bg_status_chip_neutral, R.color.w_on_surface_variant)

        sheetDialog.setOnShowListener {
            val sheet = sheetDialog.findViewById<View>(
                com.google.android.material.R.id.design_bottom_sheet
            )
            sheet?.setBackgroundResource(R.drawable.bg_bottom_sheet)
            sheetDialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
            sheetDialog.behavior.skipCollapsed = true
        }
        sheetDialog.setOnDismissListener { dialog = null }
        dialog = sheetDialog
        sheetDialog.show()
    }

    fun step(index: Int, total: Int, text: String) {
        val bar = progress ?: return
        bar.max = total.coerceAtLeast(1)
        bar.setProgressCompat(index.coerceIn(0, bar.max), true)
        tvStep?.text = text
    }

    fun log(line: String) {
        if (line.isBlank()) return
        if (logLines.isNotEmpty()) logLines.append('\n')
        logLines.append(line)
        tvLog?.text = logLines.toString()
        logScroll?.post { logScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    fun counts(found: Int, success: Int, abnormal: Int) {
        tvFound?.text = found.toString()
        tvSuccess?.text = success.toString()
        tvAbnormal?.text = abnormal.toString()
    }

    fun finishSuccess(message: String) {
        setChip("完成", R.drawable.bg_status_chip, R.color.w_on_secondary_container)
        tvStep?.text = message
        log("完成：" + message)
        btnImport?.isEnabled = true
        btnRetry?.isEnabled = true
    }

    fun finishFailure(message: String) {
        setChip("失败", R.drawable.bg_status_chip_error, R.color.w_on_error)
        tvStep?.text = message
        log("失败：" + message)
        btnImport?.isEnabled = false
        btnRetry?.isEnabled = true
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    private fun setChip(text: String, backgroundRes: Int, textColorRes: Int) {
        val chip = tvState ?: return
        chip.text = text
        chip.setBackgroundResource(backgroundRes)
        chip.setTextColor(
            androidx.core.content.ContextCompat.getColor(activity, textColorRes)
        )
    }
}
