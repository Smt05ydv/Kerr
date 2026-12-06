package com.example.kerr.service
import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.util.Log
import com.example.kerr.ai.AgentCommand
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.graphics.findFirstRoot
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect

enum class AutomationStep {
    IDLE,
    OPENING_SEARCH,
    TYPING_QUERY,
    READING_PRICES
}
class KerrAccessibilityService: AccessibilityService() {
    private var lastProccessedTime = 0L

    companion object {
        private const val TAG = "KerrService"
        var currentCommand: AgentCommand? = null
        var currentAppIndex: Int = 0
        var currentStep: AutomationStep = AutomationStep.IDLE

        fun startTask(context: Context, command: AgentCommand) {
            // Find the first target app that is actually installed on your phone
            val firstInstalledIndex = command.targetApps.indexOfFirst { app ->
                context.packageManager.getLaunchIntentForPackage(app.packageName) != null
            }
            if (firstInstalledIndex == -1) {
                Log.w(TAG, "None of the target apps are installed! Check <queries> in AndroidManifest.xml")
                currentStep = AutomationStep.IDLE
                return
            }

            val firstApp = command.targetApps[firstInstalledIndex]
            currentCommand = command
            currentAppIndex = firstInstalledIndex
            currentStep = AutomationStep.OPENING_SEARCH

            val launchIntent = context.packageManager.getLaunchIntentForPackage(firstApp.packageName)!!
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            Log.d(TAG, "Launched ${firstApp.displayName} (${firstApp.packageName}) for '${command.productQuery}'")
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "KerrAccessibility Service connected!")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (currentStep == AutomationStep.IDLE) return

        val now = System.currentTimeMillis()
        if (now - lastProccessedTime < 700L) return
        lastProccessedTime = now

        val rootNode = rootInActiveWindow ?: return
        val command = currentCommand ?: return
        val expectedApp = command.targetApps.getOrNull(currentAppIndex) ?: return

        val activePkg = rootNode.packageName?.toString()
        if (activePkg != expectedApp.packageName) {
            Log.d(TAG, "Waiting for ${expectedApp.displayName}, current screen is: $activePkg")
            return
        }

        when (currentStep) {
            AutomationStep.OPENING_SEARCH -> {
                if (clickSearchBar(rootNode)) {
                    Log.d(TAG, "Tapped SearchBar in ${expectedApp.displayName}")
                    currentStep = AutomationStep.TYPING_QUERY
                } else {
                    Log.d(TAG, "Could not find SearchBar yet on ${expectedApp.displayName}")
                }
            }

            AutomationStep.TYPING_QUERY -> {
                if (typeIntoFocusedEditText(rootNode, command.productQuery)) {
                    Log.d(TAG, "Typed '${command.productQuery}' into ${expectedApp.displayName}")
                    currentStep = AutomationStep.READING_PRICES
                } else {
                    Log.d(TAG, "Waiting for editable search box on ${expectedApp.displayName}...")
                }
            }

            AutomationStep.READING_PRICES -> {
                val visibleTexts = mutableListOf<String>()
                collectTexts(rootNode, visibleTexts)
                val priceSnippets = visibleTexts.filter { "₹" in it }
                if (priceSnippets.isNotEmpty()) {
                    Log.d(TAG, "${expectedApp.displayName} prices found: $priceSnippets")
                    currentStep = AutomationStep.IDLE
                }
            }

            AutomationStep.IDLE -> Unit
        }
    }

    private fun clickSearchBar(root: AccessibilityNodeInfo): Boolean {
        // If a focused editable box is ALREADY open on screen, we are ready to type!
        if (findFirstEditableNode(root) != null) return true

        val targetNode = findSearchNode(root) ?: return false
        val rect = Rect()
        targetNode.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            tapAt(rect.centerX().toFloat(), rect.centerY().toFloat())
            // Return false on the first tap so onAccessibilityEvent checks again 700ms later
            // and only advances to TYPING_QUERY once the focused EditText actually appears!
        }
        return false
    }

    private fun findSearchNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isVisibleToUser) {
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            val isSearchLabel = (text.contains("search", ignoreCase = true) ||
                    desc.contains("search", ignoreCase = true)) &&
                    !desc.contains("voice", ignoreCase = true)

            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (isSearchLabel && !rect.isEmpty && rect.top > 0) {
                return node
            }
        }
        for (i in 0 until node.childCount) {
            findSearchNode(node.getChild(i))?.let { return it }
        }
        return null
    }

    private fun tapAt(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 50L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private fun typeIntoFocusedEditText(root: AccessibilityNodeInfo, query: String): Boolean {
        val editableNode = findFirstEditableNode(root) ?: return false
        editableNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query)
        }
        val typed = editableNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (typed && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            editableNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return typed
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && node.isVisibleToUser && node.isFocused) return node
        for (i in 0 until node.childCount) {
            findFirstEditableNode(node.getChild(i))?.let { return it }
        }
        return null
    }
    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>)   {
        if (node==null) return
      node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
 for (i in 0 until node.childCount){
     collectTexts(node.getChild(i),out)
 }
    }

    override fun onInterrupt() {
        Log.d(TAG,"Service Interrupted !")
        currentStep= AutomationStep.IDLE
    }
}

