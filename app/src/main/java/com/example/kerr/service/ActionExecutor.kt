package com.example.kerr.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.example.kerr.ai.AgentAction

object ActionExecutor {
    private const val TAG = "KerrHands"

    fun execute(
        service: AccessibilityService,
        action: AgentAction,
        snapshot: ScreenSnapshot
    ): Boolean {
        return when (action) {
            is AgentAction.OpenApp -> {
                val intent = service.packageManager.getLaunchIntentForPackage(action.packageName)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    service.startActivity(intent)
                    Log.d(TAG, "Opened app: ${action.packageName}")
                    true
                } else {
                    Log.w(TAG, "App not installed: ${action.packageName}")
                    false
                }
            }

            is AgentAction.Tap -> {
                val target = snapshot.nodeMap[action.nodeId] ?: return false
                var clickable: AccessibilityNodeInfo? = target.node
                while (clickable != null && !clickable.isClickable) {
                    clickable = clickable.parent
                }
                if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    Log.d(TAG, "Clicked node [${action.nodeId}] via ACTION_CLICK")
                    true
                } else {
                    tapAt(service, target.bounds.centerX().toFloat(), target.bounds.centerY().toFloat())
                    Log.d(TAG, "Tapped node [${action.nodeId}] via gesture at (${target.bounds.centerX()}, ${target.bounds.centerY()})")
                    true
                }
            }

            is AgentAction.Type -> {
                val target = snapshot.nodeMap[action.nodeId] ?: return false
                // Tap first so custom search bars/inputs focus & open Gboard
                tapAt(service, target.bounds.centerX().toFloat(), target.bounds.centerY().toFloat())

                Handler(Looper.getMainLooper()).postDelayed({
                    val editable = findEditable(target.node) ?: target.node
                    editable.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.text)
                    }
                    editable.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

                    if (action.submit) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            editable.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                        }
                        Handler(Looper.getMainLooper()).postDelayed({
                            val metrics = service.resources.displayMetrics
                            tapAt(service, metrics.widthPixels * 0.92f, metrics.heightPixels * 0.91f)
                        }, 300L)
                    }
                    Log.d(TAG, "Typed '${action.text}' into node [${action.nodeId}] (submit=${action.submit})")
                }, 250L)
                true
            }

            is AgentAction.Scroll -> {
                val metrics = service.resources.displayMetrics
                val x = metrics.widthPixels * 0.5f
                val startY = if (action.direction.equals("UP", true)) metrics.heightPixels * 0.30f else metrics.heightPixels * 0.75f
                val endY = if (action.direction.equals("UP", true)) metrics.heightPixels * 0.75f else metrics.heightPixels * 0.30f
                swipe(service, x, startY, x, endY, 300L)
                Log.d(TAG, "Scrolled ${action.direction}")
                true
            }

            is AgentAction.SystemAction -> {
                val globalId = when (action.command.uppercase()) {
                    "BACK" -> AccessibilityService.GLOBAL_ACTION_BACK
                    "HOME" -> AccessibilityService.GLOBAL_ACTION_HOME
                    "NOTIFICATIONS" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                    "QUICK_SETTINGS" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                    else -> return false
                }
                Log.d(TAG, "Performed system action: ${action.command}")
                service.performGlobalAction(globalId)
            }

            is AgentAction.Done -> {
                Log.d(TAG, "Task completed: ${action.summary}")
                true
            }
        }
    }

    private fun findEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            findEditable(node.getChild(i))?.let { return it }
        }
        return null
    }

    private fun tapAt(service: AccessibilityService, x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 50L)
        service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    private fun swipe(service: AccessibilityService, x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }
}