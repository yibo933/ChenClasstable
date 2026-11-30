package com.chen.classtable

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText

/**
 * 「改 UA」底部选择菜单：默认 / 手机 / 平板 / 桌面 / 自定义。
 *
 * 选择结果由 [UserAgentManager] 持久化，选中后调用方负责重新加载页面。
 */
class UserAgentSheet(
    private val activity: Activity,
    private val manager: UserAgentManager,
    private val onPicked: (UserAgentManager.Profile) -> Unit
) {

    private var dialog: BottomSheetDialog? = null
    private var options: LinearLayout? = null
    private var tvCurrent: TextView? = null

    fun show() {
        val sheetDialog = BottomSheetDialog(activity)
        val view = LayoutInflater.from(activity).inflate(R.layout.sheet_user_agent, null)
        sheetDialog.setContentView(view)
        sheetDialog.window?.let { window ->
            SystemBarInsets.configureDialogWindow(window)
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }

        options = view.findViewById(R.id.uaOptions)
        tvCurrent = view.findViewById(R.id.tvUaCurrent)
        view.findViewById<MaterialButton>(R.id.btnUaClose).setOnClickListener { dismiss() }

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
        bindOptions()
        sheetDialog.show()
    }

    private fun bindOptions() {
        val container = options ?: return
        container.removeAllViews()
        val inflater = LayoutInflater.from(activity)
        for (profile in UserAgentManager.Profile.values()) {
            val item = inflater.inflate(R.layout.item_ua_option, container, false)
            item.findViewById<TextView>(R.id.uaTitle).text = profile.label
            item.findViewById<TextView>(R.id.uaDesc).text = profile.desc
            item.findViewById<MaterialRadioButton>(R.id.uaRadio).isChecked = profile == manager.profile
            item.setOnClickListener { pick(profile) }
            container.addView(item)
        }
        tvCurrent?.text = "当前：" + manager.summary() + "\n" + manager.currentUa()
    }

    private fun pick(profile: UserAgentManager.Profile) {
        if (profile == UserAgentManager.Profile.CUSTOM) {
            showCustomDialog()
            return
        }
        manager.profile = profile
        dismiss()
        onPicked(profile)
    }

    private fun showCustomDialog() {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_custom_ua, null)
        val input = view.findViewById<TextInputEditText>(R.id.etCustomUa)
        input.setText(manager.customUa)
        input.setSelection(input.text?.length ?: 0)
        MaterialAlertDialogBuilder(activity)
            .setTitle("自定义 UA")
            .setView(view)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存并重载") { _, _ ->
                val value = input.text?.toString()?.trim().orEmpty()
                if (value.isBlank()) {
                    Toast.makeText(activity, "UA 不能为空", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                manager.customUa = value
                manager.profile = UserAgentManager.Profile.CUSTOM
                dismiss()
                onPicked(UserAgentManager.Profile.CUSTOM)
            }
            .show()
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }
}
