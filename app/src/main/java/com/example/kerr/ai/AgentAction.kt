package com.example.kerr.ai

sealed class AgentAction {
    data class OpenApp(val packageName: String) : AgentAction()
    data class Tap(val nodeId: Int) : AgentAction()
    data class Type(val nodeId: Int, val text: String, val submit: Boolean = true) : AgentAction()
    data class Scroll(val direction: String = "DOWN") : AgentAction() // "DOWN" or "UP"
    data class SystemAction(val command: String) : AgentAction() // "BACK", "HOME", "NOTIFICATIONS", "QUICK_SETTINGS"
    data class Done(val summary: String) : AgentAction()
}