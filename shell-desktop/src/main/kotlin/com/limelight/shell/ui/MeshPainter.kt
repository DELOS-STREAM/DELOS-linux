package com.limelight.shell.ui

import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.VertexMode

/** Draws a [Mesh]. Skiko takes whole arrays, so the buffers are cut to the border's size and kept while that stays. */
internal class MeshPainter {
    private val paint = Paint()
    private var vertices = FloatArray(0)
    private var colors = IntArray(0)
    private var indices = ShortArray(0)

    fun draw(scope: DrawScope, shape: Mesh) {
        if (vertices.size != shape.vertexCount * 2) {
            vertices = FloatArray(shape.vertexCount * 2)
            colors = IntArray(shape.vertexCount)
            indices = shape.indices.copyOf(shape.indexCount)
        }
        shape.vertices.copyInto(vertices, 0, 0, vertices.size)
        shape.colors.copyInto(colors, 0, 0, colors.size)
        scope.drawContext.canvas.nativeCanvas.drawVertices(VertexMode.TRIANGLES, vertices, colors, null, indices, BlendMode.DST, paint)
    }
}
