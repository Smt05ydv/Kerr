package com.example.kerr.ai

import android.content.Context
import android.util.Log
import com.example.kerr.service.ActionExecutor
import com.example.kerr.service.InstalledAppsRegistry
import com.example.kerr.service.KerrAccessibilityService
import com.example.kerr.service.ScreenSerializer
import com.example.kerr.service.SystemIntentRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AgentOrchestrator(private val llmEngine: LocalLlmEngine) {

    companion object {
        private const val TAG = "KerrLoop"
        private const val MAX_STEPS = 12
        private const val STEP_SETTLE_DELAY_MS = 1200L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var activeJob: Job? = null

    fun startTask(
        context: Context,
        goal: String,
        onStatusUpdate: (String) -> Unit,
        onComplete: (String) -> Unit
    ) {
        // 1. Check instant Android system intents first (Wi-Fi, Bluetooth, Navigation, etc.)
        SystemIntentRouter.tryHandleDirectIntent(context, goal)?.let { result ->
            onComplete(result)
            return
        }

        val service = KerrAccessibilityService.instance
        if (service == null) {
            onComplete("Please enable Kerr Accessibility Service first.")
            return
        }

        stopTask()
        activeJob = scope.launch {
            onStatusUpdate("Loading Qwen2.5-1.5B...")
            val ready = llmEngine.init(context)
            if (!ready) {
                onComplete("Failed to load model from internal storage.")
                return@launch
            }

            val appsPrompt = InstalledAppsRegistry.formatForPrompt(context, goal)
            val history = mutableListOf<String>()

            for (step in 1..MAX_STEPS) {
                onStatusUpdate("Step $step/$MAX_STEPS: Reading screen...")
                val root = service.rootInActiveWindow
                val activePkg = root?.packageName?.toString().orEmpty()

                val snapshot = if (activePkg == "com.android.launcher" || activePkg == "com.android.systemui") {
                    ScreenSerializer.serialize(null)
                } else {
                    ScreenSerializer.serialize(root)
                }

                onStatusUpdate("Step $step/$MAX_STEPS: Thinking...")
                val action = llmEngine.decideNextAction(
                    goal = goal,
                    installedAppsPrompt = appsPrompt,
                    history = history,
                    screenState = snapshot.promptText
                )

                Log.d(TAG, "Step $step -> $action")

                if (action is AgentAction.Done) {
                    onComplete(action.summary)
                    return@launch
                }

                val ok = ActionExecutor.execute(service, action, snapshot)
                history.add("Step $step: $action (ok=$ok)")

                // Give the app UI time to animate/load before reading the next frame
                delay(STEP_SETTLE_DELAY_MS)
            }

            onComplete("Reached max steps ($MAX_STEPS) without finishing.")
        }
    }

    fun stopTask() {
        activeJob?.cancel()
        activeJob = null
    }
}
