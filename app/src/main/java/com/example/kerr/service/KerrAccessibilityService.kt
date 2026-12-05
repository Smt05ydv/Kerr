package com.example.kerr.service
import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.util.Log
import com.example.kerr.ai.AgentCommand
import android.content.Context
import android.content.Intent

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
            val firstApp = command.targetApps.firstOrNull() ?: return
            currentCommand = command
            currentAppIndex = 0
            currentStep = AutomationStep.OPENING_SEARCH

            val launchIntent =
                context.packageManager.getLaunchIntentForPackage(firstApp.packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launchIntent)
                Log.d(TAG, "Launched ${firstApp.displayName} for '${command.productQuery}'")
            } else {
                Log.w(TAG, "${firstApp.displayName} is not installed")
                currentStep = AutomationStep.IDLE

            }

        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "KerrAccessibility Service connected!")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (currentStep==AutomationStep.IDLE)return
        val now= System.currentTimeMillis()
        if (now-lastProccessedTime<600L) return
            lastProccessedTime=now
        val rootNode= rootInActiveWindow?:return
        val command=currentCommand?:return
        val expectedApp=command.targetApps.getOrNull(currentAppIndex)?:return
        if (rootNode.packageName?.toString()!=expectedApp.packageName) return

        when (currentStep){
            AutomationStep.OPENING_SEARCH->{
                if (clickSearchBar(rootNode)){
                    Log.d(TAG,"Tapped SearchBar in ${expectedApp.displayName}")
                    currentStep= AutomationStep.TYPING_QUERY
                }
            }

            AutomationStep.TYPING_QUERY->{
                if (typeIntoFocusedEditText(rootNode,command.productQuery)){
                    Log.d(TAG,"Typed ${command.productQuery} into ${expectedApp.displayName}")
                    currentStep= AutomationStep.READING_PRICES
                }
            }

            AutomationStep.READING_PRICES->{
                val visibleTexts=mutableListOf<String>()
                collectTexts(rootNode,visibleTexts)
                val firstWord=command.productQuery.split(" ").first()
                val priceSnippets= visibleTexts.filter {
                    "₹" in it || it.contains(firstWord, ignoreCase = true)
                }
                if (priceSnippets.isNotEmpty()) {
                    Log.d(TAG, "${expectedApp.displayName} results: $priceSnippets")
                    currentStep = AutomationStep.IDLE
                }

            }

            AutomationStep.IDLE-> Unit
        }
    }


}

