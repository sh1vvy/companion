package com.sh1vvy.companion

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.getAllSemanticsNodes

/** Capture the merged tree during layout, while the Paparazzi host is attached. */
internal class SemanticsProbe {
    class Node(val config: SemanticsConfiguration, val parentId: Int?, val id: Int, val bounds: Rect)

    lateinit var nodes: List<Node>
}

@Composable
internal fun Modifier.captureSemantics(probe: SemanticsProbe?): Modifier {
    if (probe == null) return this
    val owner = (LocalView.current as RootForTest).semanticsOwner
    return onGloballyPositioned {
        probe.nodes = owner.getAllSemanticsNodes(mergingEnabled = true).map {
            SemanticsProbe.Node(it.config, it.parent?.id, it.id, it.boundsInRoot)
        }
    }
}
