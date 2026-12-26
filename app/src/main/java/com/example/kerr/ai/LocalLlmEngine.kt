package com.example.kerr.ai

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class LocalLlmEngine {

    companion object {
        private const val TAG = "KerrLLM"
        private const val MODEL_FILE_NAME = "qwen2.5-1.5b-instruct-q4_k_m.gguf"

        init {
            try {
                System.loadLibrary("kerr_llm")
                Log.d(TAG, "Loaded native library: kerr_llm")
            } catch (e: UnsatisfiedLinkError) {
                Log.e(TAG, "Failed to load kerr_llm native library", e)
            }
        }
    }

    @Volatile
    private var isModelLoaded = false

    // JNI declarations matching kerr_llm.cpp exactly
    private external fun nativeInitModel(modelPath: String): Boolean
    private external fun nativeGenerate(promptStr: String, maxTokens: Int): String
    private external fun nativeRelease()

    /**
     * Loads the GGUF model from app-specific external files directory:
     * /sdcard/Android/data/com.example.kerr/files/qwen2.5-1.5b-instruct-q4_k_m.gguf
     */
    suspend fun init(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (isModelLoaded) return@withContext true

        val modelFile = File(context.getExternalFilesDir(null), MODEL_FILE_NAME)
        if (!modelFile.exists()) {
            Log.e(TAG, "Model file not found at: ${modelFile.absolutePath}")
            return@withContext false
        }

        val ok = nativeInitModel(modelFile.absolutePath)
        isModelLoaded = ok
        Log.d(TAG, "Model init result: $ok (${modelFile.length() / (1024 * 1024)} MB)")
        ok
    }

    /**
     * Asks Qwen2.5-1.5B for the single next action as JSON and parses it into AgentAction.
     */
    suspend fun decideNextAction(
        goal: String,
        installedAppsPrompt: String,
        history: List<String>,
        screenState: String
    ): AgentAction = withContext(Dispatchers.IO) {
        if (!isModelLoaded) {
            return@withContext AgentAction.Done("Model not loaded yet. Push $MODEL_FILE_NAME to app files.")
        }

        val prompt = buildChatMlPrompt(goal, installedAppsPrompt, history, screenState)
        val rawOutput = nativeGenerate(prompt, maxTokens = 96).trim()
        Log.d(TAG, "Qwen raw output: $rawOutput")

        parseActionJson(rawOutput)
    }

    fun release() {
        if (isModelLoaded) {
            nativeRelease()
            isModelLoaded = false
            Log.d(TAG, "Released LLM resources")
        }
    }

    private fun buildChatMlPrompt(
        goal: String,
        installedAppsPrompt: String,
        history: List<String>,
        screenState: String
    ): String {
        val historyBlock = if (history.isEmpty()) {
            "None yet."
        } else {
            history.takeLast(5).joinToString("\n")
        }

        return """
            <|im_start|>system
            You are Kerr, an Android phone control agent. Reply with ONLY a single valid JSON object—no markdown, no explanation.
            Allowed JSON actions:
            {"action":"OPEN_APP","package":"com.example.app"}
            {"action":"TAP","nodeId":0}
            {"action":"TYPE","nodeId":0,"text":"query","submit":true}
            {"action":"SCROLL","direction":"DOWN"}
            {"action":"SYSTEM","command":"BACK"}
            {"action":"DONE","summary":"final result"}

            Installed apps: $installedAppsPrompt<|im_end|>
            <|im_start|>user
            Goal: $goal
            Previous steps:
            $historyBlock

            Current screen:
            $screenState

            Output the next JSON action:<|im_end|>
            <|im_start|>assistant
        """.trimIndent() + "\n"
    }

    private fun parseActionJson(raw: String): AgentAction {
        return try {
            // Safely extract JSON object even if the model adds extra whitespace/text
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start == -1 || end == -1 || end <= start) {
                return AgentAction.Done("Could not parse action: $raw")
            }

            val json = JSONObject(raw.substring(start, end + 1))
            when (json.optString("action").uppercase()) {
                "OPEN_APP" -> AgentAction.OpenApp(json.getString("package"))
                "TAP" -> AgentAction.Tap(json.getInt("nodeId"))
                "TYPE" -> AgentAction.Type(
                    nodeId = json.getInt("nodeId"),
                    text = json.getString("text"),
                    submit = json.optBoolean("submit", true)
                )
                "SCROLL" -> AgentAction.Scroll(json.optString("direction", "DOWN"))
                "SYSTEM" -> AgentAction.SystemAction(json.optString("command", "BACK"))
                "DONE" -> AgentAction.Done(json.optString("summary", "Task completed"))
                else -> AgentAction.Done("Unknown action from model: $raw")
            }
        } catch (e: Exception) {
            Log.e(TAG, "JSON parse failed for: $raw", e)
            AgentAction.Done("Invalid JSON: $raw")
        }
    }
}
