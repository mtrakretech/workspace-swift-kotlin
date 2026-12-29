package com.violakrd.workspace

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.isRoot

/** What somebody with TalkBack or large fingers would stumble over: things to press without a name, or too small. */
internal fun ComposeTestRule.touchProblems(): List<String> {
    // A sheet or a menu is a tree of its own.
    val roots = onAllNodes(isRoot()).fetchSemanticsNodes()
    val least = with(density) { 40f * density }
    val screen = roots.first().boundsInRoot
    val found = mutableListOf<String>()
    fun words(node: SemanticsNode): String = listOfNotNull(
        node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "), node.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text },
        node.config.getOrNull(SemanticsProperties.EditableText)?.text, node.config.getOrNull(SemanticsProperties.StateDescription),
    ).joinToString(" ").trim()
    fun look(node: SemanticsNode) {
        val config = node.config
        // A link inside words is read with them.
        val isLink = config.contains(SemanticsProperties.LinkTestMarker)
        if (!isLink && config.contains(SemanticsActions.OnClick) && !config.contains(SemanticsProperties.HideFromAccessibility)) {
            // What somebody typed does not say which field it stands in.
            val isField = config.contains(SemanticsActions.SetText)
            val name = if (!isField) words(node) else listOfNotNull(config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(), config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }).joinToString("").trim()
            val area = node.touchBoundsInRoot
            if (name.isEmpty()) found += "no name at ${node.boundsInRoot} role ${config.getOrNull(SemanticsProperties.Role)}${if (isField) " field \"${words(node)}\"" else ""}"
            // What the edge of the screen or a row cuts off is not small, only not wholly in view.
            val isWhole = node.size.width <= node.boundsInRoot.width + 1 && node.size.height <= node.boundsInRoot.height + 1 && area.bottom < screen.bottom && area.right < screen.right
            if (isWhole && (area.width < least - 1 || area.height < least - 1)) found += "small ${(area.width / density.density).toInt()}x${(area.height / density.density).toInt()} \"$name\""
        }
        node.children.forEach(::look)
    }
    roots.forEach(::look)
    return found.distinct()
}
