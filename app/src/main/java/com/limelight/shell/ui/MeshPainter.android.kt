package com.limelight.shell.ui

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas

/** Draws a [Mesh] as it is, from its own arrays: the GPU fills its triangles, a colour in each corner (Android 10 on). */
internal class MeshPainter {
    private val paint = Paint().apply { color = -1 }

    fun draw(scope: DrawScope, shape: Mesh) = scope.drawContext.canvas.nativeCanvas.drawVertices(
        Canvas.VertexMode.TRIANGLES, shape.vertexCount * 2, shape.vertices, 0, null, 0, shape.colors, 0, shape.indices, 0, shape.indexCount, paint,
    )
}
