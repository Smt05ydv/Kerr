package com.example.kerr.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

data class SerializedNode(
    val id: Int,
    val summary: String,
    val bounds: Rect,
    val node: AccessibilityNodeInfo
)

data class ScreenSnapshot(
    val packageName: String,
    val promptText: String,
    val nodeMap: Map<Int, SerializedNode>
)

object ScreenSerializer {

    fun serialize(root: AccessibilityNodeInfo?, maxNodes: Int = 45): ScreenSnapshot {
        val pkg = root?.packageName?.toString() ?: "unknown"
        if (root == null) {
            return ScreenSnapshot(pkg, "Screen is empty.", emptyMap())
        }

        val collected = mutableListOf<SerializedNode>()
        traverse(root, collected, maxNodes)

        val promptText = if (collected.isEmpty()) {
            "No visible interactive elements."
        } else {
            collected.joinToString("\n") { it.summary }
        }

        val nodeMap = collected.associateBy { it.id }
        return ScreenSnapshot(
            packageName = pkg,
            promptText = promptText,
            nodeMap = nodeMap
        )
    }

    private fun traverse(
        node: AccessibilityNodeInfo?,
        out: MutableList<SerializedNode>,
        maxNodes: Int
    ) {
        if (node == null || out.size >= maxNodes) return
        if (!node.isVisibleToUser) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val hasValidBounds = !rect.isEmpty && rect.width() > 4 && rect.height() > 4

        val text = node.text?.toString()?.trim()?.replace("\n", " ").orEmpty()
        val desc = node.contentDescription?.toString()?.trim()?.replace("\n", " ").orEmpty()
        val label = when {
            text.isNotEmpty() && desc.isNotEmpty() && !text.equals(desc, ignoreCase = true) -> "$text ($desc)"
            text.isNotEmpty() -> text
            desc.isNotEmpty() -> desc
            else -> ""
        }

        val isInteractive = node.isClickable || node.isEditable || node.isCheckable || node.isScrollable

        if (hasValidBounds && (label.isNotEmpty() || isInteractive)) {
            val id = out.size
            val tags = buildList {
                if (node.isEditable) add("input")
                if (node.isClickable) add("tap")
                if (node.isCheckable) add("toggle:${if (node.isChecked) "on" else "off"}")
                if (node.isScrollable) add("scroll")
            }
            val tagPart = if (tags.isNotEmpty()) " [${tags.joinToString(",")}]" else ""
            val displayLabel = if (label.isNotEmpty()) "\"${label.take(60)}\"" else "(unlabeled)"
            val summary = "[$id] $displayLabel$tagPart @(${rect.centerX()},${rect.centerY()})"

            out.add(SerializedNode(id = id, summary = summary, bounds = rect, node = node))
        }

        for (i in 0 until node.childCount) {
            if (out.size >= maxNodes) break
            traverse(node.getChild(i), out, maxNodes)
        }
    }
}