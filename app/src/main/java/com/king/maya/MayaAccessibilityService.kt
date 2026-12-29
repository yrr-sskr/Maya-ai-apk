package com.king.maya

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class MayaAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MayaAccessibilityService? = null
    }

    @Volatile
    private var lastPackage: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event?.packageName?.toString()?.let {
            if (it.isNotBlank()) lastPackage = it
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    fun currentPackage(): String = lastPackage

    fun doGlobalBack(): String =
        if (performGlobalAction(GLOBAL_ACTION_BACK)) "Back dabaa diya." else "Back fail hua."

    fun doGlobalHome(): String =
        if (performGlobalAction(GLOBAL_ACTION_HOME)) "Home screen par aa gaye." else "Home fail hua."

    fun doGlobalRecents(): String =
        if (performGlobalAction(GLOBAL_ACTION_RECENTS)) "Recents khol diya." else "Recents fail hua."

    fun doNotifications(): String =
        if (performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)) "Notification panel khol diya." else "Fail hua."

    fun doLockScreen(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)) "Screen lock kar di." else "Lock fail hua."
        } else {
            "Lock screen API Android 9+ par support hota hai."
        }
    }

    fun doScreenshot(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            if (performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)) "Screenshot le liya." else "Screenshot fail hua."
        } else {
            "Screenshot Android 9+ par support hota hai."
        }
    }

    fun readScreenText(): String {
        val root = rootInActiveWindow ?: return "Screen padh nahi paya."
        val sb = StringBuilder()
        collectText(root, sb, 0)
        return sb.toString().trim().take(2400).ifBlank { "Screen par koi readable text nahi mila." }
    }

    private fun collectText(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (node == null || depth > 25 || sb.length > 2400) return
        val txt = node.text?.toString()?.trim()
        val desc = node.contentDescription?.toString()?.trim()
        if (!txt.isNullOrBlank()) sb.append(txt).append(" | ")
        else if (!desc.isNullOrBlank()) sb.append(desc).append(" | ")
        for (i in 0 until node.childCount) {
            collectText(node.getChild(i), sb, depth + 1)
        }
    }

    fun clickByText(query: String): String {
        val root = rootInActiveWindow ?: return "Screen access nahi mila."
        if (query.isBlank()) return "Button text khali hai."
        val nodes = root.findAccessibilityNodeInfosByText(query)
        for (node in nodes) {
            var curr: AccessibilityNodeInfo? = node
            while (curr != null) {
                if (curr.isClickable) {
                    curr.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return "'$query' par click kar diya."
                }
                curr = curr.parent
            }
        }
        return "'$query' button screen par nahi mila."
    }

    fun typeFocusedText(text: String): String {
        val root = rootInActiveWindow ?: return "Screen access nahi mila."
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return "Koi text box selected nahi hai."
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            "Text type kar diya."
        } else {
            "Type nahi ho paya."
        }
    }

    fun doTap(x: Float, y: Float): String {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        dispatchGesture(gesture, null, null)
        return "Screen par tap kar diya."
    }

    fun doSwipe(up: Boolean): String {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val startY = if (up) dm.heightPixels * 0.72f else dm.heightPixels * 0.30f
        val endY = if (up) dm.heightPixels * 0.28f else dm.heightPixels * 0.72f
        val path = Path().apply {
            moveTo(cx, startY)
            lineTo(cx, endY)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 320))
            .build()
        dispatchGesture(gesture, null, null)
        return if (up) "Upar swipe kar diya." else "Neeche swipe kar diya."
    }
}
