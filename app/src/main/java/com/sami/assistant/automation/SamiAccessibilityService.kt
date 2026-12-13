package com.sami.assistant.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class SamiAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun activePackageName(): String =
        rootInActiveWindow?.packageName?.toString().orEmpty()

    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)

    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)

    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun openPowerDialog(): Boolean = performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)

    fun lockScreen(): Boolean = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)

    fun takeScreenshotGlobal(): Boolean = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)

    fun performSwipe(direction: String): Boolean {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat().coerceAtLeast(720f)
        val h = metrics.heightPixels.toFloat().coerceAtLeast(1280f)
        val path = Path()
        when (direction.lowercase()) {
            "up" -> {
                path.moveTo(w * 0.5f, h * 0.78f)
                path.lineTo(w * 0.5f, h * 0.22f)
            }
            "down" -> {
                path.moveTo(w * 0.5f, h * 0.25f)
                path.lineTo(w * 0.5f, h * 0.78f)
            }
            "left" -> {
                path.moveTo(w * 0.85f, h * 0.5f)
                path.lineTo(w * 0.15f, h * 0.5f)
            }
            "right" -> {
                path.moveTo(w * 0.15f, h * 0.5f)
                path.lineTo(w * 0.85f, h * 0.5f)
            }
            else -> return false
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 280L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun clickAnyMatchingButton(candidates: List<String>): Boolean {
        for (label in candidates) {
            if (clickNodeByText(label)) return true
        }
        return false
    }

    fun clickNodeByViewIdOrLabel(
        idFragments: List<String>,
        labelFragments: List<String>
    ): Boolean {
        val root = rootInActiveWindow ?: return false
        for (idFrag in idFragments) {
            if (findNodeByViewId(root, idFrag)) return true
        }
        for (label in labelFragments) {
            if (clickNodeByText(label)) return true
        }
        return false
    }

    private fun findNodeByViewId(node: AccessibilityNodeInfo, idFragment: String): Boolean {
        val viewId = node.viewIdResourceName?.lowercase().orEmpty()
        if (viewId.isNotBlank() && viewId.contains(idFragment.lowercase())) {
            if (clickNearestClickable(node)) return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findNodeByViewId(child, idFragment)) return true
        }
        return false
    }

    fun clickMatchingListRow(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val cleaned = ContactResolver.normalizeBengaliSuffix(query)
        val phonetic = ContactResolver.toLatinPhonetic(cleaned).replace(" ", "")
        return findMatchingRow(root, cleaned.lowercase(), phonetic)
    }

    private fun findMatchingRow(node: AccessibilityNodeInfo, queryLower: String, phonetic: String): Boolean {
        val nodeText = node.text?.toString().orEmpty()
        val nodeDesc = node.contentDescription?.toString().orEmpty()
        val combined = "$nodeText $nodeDesc".trim()
        if (combined.isNotBlank() && !node.isEditable) {
            val lower = combined.lowercase()
            val rowPhonetic = ContactResolver.toLatinPhonetic(combined).replace(" ", "")
            val matched = (queryLower.isNotBlank() && lower.contains(queryLower)) ||
                (phonetic.length >= 2 && rowPhonetic.contains(phonetic))
            if (matched && clickNearestClickable(node)) {
                return true
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findMatchingRow(child, queryLower, phonetic)) return true
        }
        return false
    }

    fun clickNodeByText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(text)
        for (node in matches) {
            if (clickNearestClickable(node)) return true
        }
        return findNodeByTextOrDescription(root, text)
    }

    private fun findNodeByTextOrDescription(node: AccessibilityNodeInfo, query: String): Boolean {
        val nodeText = node.text?.toString().orEmpty()
        val nodeDesc = node.contentDescription?.toString().orEmpty()
        if (nodeText.contains(query, ignoreCase = true) || nodeDesc.contains(query, ignoreCase = true)) {
            if (clickNearestClickable(node)) return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findNodeByTextOrDescription(child, query)) return true
        }
        return false
    }

    private fun clickNearestClickable(start: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = start
        while (current != null) {
            if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
            current = current.parent
        }
        return tapNodeCenterGesture(start)
    }

    private fun tapNodeCenterGesture(node: AccessibilityNodeInfo): Boolean {
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.isEmpty || rect.centerX() <= 0 || rect.centerY() <= 0) return false
        val path = Path().apply { moveTo(rect.centerX().toFloat(), rect.centerY().toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun scroll(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return findScrollableAndPerform(root, action)
    }

    private fun findScrollableAndPerform(node: AccessibilityNodeInfo, action: Int): Boolean {
        if (node.isScrollable) return node.performAction(action)
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (findScrollableAndPerform(child, action)) return true
        }
        return false
    }

    fun setTextOnFocusedInput(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.takeIf { it.isEditable }
            ?: findFirstEditableNode(root)?.also {
                it.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable && node.isEnabled) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val hit = findFirstEditableNode(child)
            if (hit != null) return hit
        }
        return null
    }

    fun captureVisibleText(): String {
        val root = rootInActiveWindow ?: return ""
        val sb = StringBuilder()
        collectText(root, sb, 0)
        return sb.toString().trim()
    }

    private fun collectText(node: AccessibilityNodeInfo, sb: StringBuilder, depth: Int) {
        if (depth > 15 || sb.length > 1500) return
        val content = node.text?.takeIf { it.isNotBlank() } ?: node.contentDescription?.takeIf { it.isNotBlank() }
        content?.let { sb.append(it).append(" · ") }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { collectText(it, sb, depth + 1) }
        }
    }

    companion object {
        @Volatile
        var instance: SamiAccessibilityService? = null
            private set
    }
}
