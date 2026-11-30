package com.chen.classtable

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.google.android.material.color.MaterialColors

/**
 * 底部 Dock 适配器：四个功能按钮等宽分布，图标 + 文字尺寸统一，
 * 点击有涟漪反馈，执行中的按钮显示青绿色高亮。
 */
class WebViewDockAdapter(
    private val container: LinearLayout,
    private val onAction: (Action) -> Unit
) {

    enum class Action(val label: String, val iconRes: Int) {
        BACK("返回", R.drawable.ic_arrow_back),
        REFRESH("刷新", R.drawable.ic_refresh),
        USER_AGENT("改 UA", R.drawable.ic_devices),
        COLLECT("识别并采集", R.drawable.ic_collect)
    }

    private val items = LinkedHashMap<Action, View>()
    private val idleColor = MaterialColors.getColor(
        container,
        com.google.android.material.R.attr.colorOnSurfaceVariant
    )
    private val activeColor = ContextCompat.getColor(container.context, R.color.w_on_secondary_container)
    private val idleTint = ColorStateList.valueOf(idleColor)
    private val activeTint = ColorStateList.valueOf(activeColor)

    init {
        container.removeAllViews()
        val inflater = LayoutInflater.from(container.context)
        for (action in Action.values()) {
            val item = inflater.inflate(R.layout.item_dock_action, container, false)
            val icon = item.findViewById<ImageView>(R.id.dockIcon)
            val label = item.findViewById<TextView>(R.id.dockLabel)
            icon.setImageResource(action.iconRes)
            label.text = action.label
            item.contentDescription = action.label
            item.setOnClickListener { onAction(action) }
            container.addView(item)
            items[action] = item
        }
        applyState(null)
    }

    private var active: Action? = null

    fun setActive(action: Action?) {
        active = action
        applyState(action)
    }

    fun setActionEnabled(action: Action, enabled: Boolean) {
        val item = items[action] ?: return
        item.isEnabled = enabled
        item.alpha = if (enabled) 1f else 0.4f
    }

    private fun applyState(activeAction: Action?) {
        for ((action, item) in items) {
            val isActive = action == activeAction
            item.setBackgroundResource(
                if (isActive) R.drawable.bg_dock_item_active else R.drawable.bg_dock_item
            )
            val tint = if (isActive) activeTint else idleTint
            ImageViewCompat.setImageTintList(item.findViewById(R.id.dockIcon), tint)
            item.findViewById<TextView>(R.id.dockLabel)
                .setTextColor(if (isActive) activeColor else idleColor)
        }
    }
}
