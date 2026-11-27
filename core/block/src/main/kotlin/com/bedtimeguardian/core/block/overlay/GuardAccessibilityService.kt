package com.bedtimeguardian.core.block.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.CopyOnWriteArrayList

object AccessibilityForegroundBus {
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()

    /** 最近一次窗口状态变化的包名；无障碍开启时作为“当前前台”的兜底来源。 */
    @Volatile
    var lastPackage: String? = null
        private set

    fun addListener(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (String) -> Unit) {
        listeners.remove(listener)
    }

    internal fun emit(packageName: String) {
        lastPackage = packageName
        listeners.forEach { it(packageName) }
    }
}

/**
 * 可选增强：收到窗口变化事件时通知轮询器立即检查；同时为“返回桌面”提供全局动作。
 * 未开启时不影响轮询主路径。
 */
class GuardAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        event.packageName?.toString()?.takeIf { it.isNotEmpty() }?.let(AccessibilityForegroundBus::emit)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: GuardAccessibilityService? = null
            private set
    }
}

object AccessibilityHome {
    fun goHome(context: Context): Boolean {
        val service = GuardAccessibilityService.instance
        if (service != null) {
            val handled = runCatching {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            }.getOrDefault(false)
            if (handled) return true
        }
        return try {
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (t: Throwable) {
            false
        }
    }
}
