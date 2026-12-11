package com.mimo.journal.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.mimo.journal.R
import com.mimo.journal.domain.Mood
import com.mimo.journal.ui.drawFace

private val portraits = mutableMapOf<Mood?, Bitmap>()

internal fun mascotBitmap(context: Context, mood: Mood?): Bitmap = synchronized(portraits) {
    portraits.getOrPut(mood) {
        val size = 384
        val canvasSize = size.toFloat()
        val drawing = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val resource = BitmapFactory.decodeResource(context.resources, R.drawable.mimo_mascot_painted,
            BitmapFactory.Options().apply { inSampleSize = 2 })
        android.graphics.Canvas(drawing).drawBitmap(resource, null, android.graphics.Rect(0, 0, size, size),
            Paint(Paint.FILTER_BITMAP_FLAG))
        resource.recycle()
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr,
            androidx.compose.ui.graphics.Canvas(drawing.asImageBitmap()), Size(canvasSize, canvasSize)) {
            val ink = Color(0xFF6D4951)
            if (mood == null || mood == Mood.OKAY) {
                drawArc(ink, 200f, 140f, false, Offset(size * .391f, size * .318f),
                    Size(size * .068f, size * .059f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(size * .0105f, cap = StrokeCap.Round))
                drawArc(ink, 200f, 140f, false, Offset(size * .548f, size * .293f),
                    Size(size * .068f, size * .059f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(size * .0105f, cap = StrokeCap.Round))
            } else {
                drawFace(mood, ink, Offset(size * .497f, size * .347f), size * .084f, size * .0105f)
            }
        }
        drawing
    }
}

internal fun moodBackdrop(mood: Mood?): Int =
    lerp(Color(0xFF242A3D), mood?.let { Color(it.color) } ?: Color(0xFF242A3D), .38f).toArgb()
