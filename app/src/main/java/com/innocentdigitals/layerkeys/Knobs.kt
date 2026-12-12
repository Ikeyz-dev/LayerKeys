package com.innocentdigitals.layerkeys

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

/** Rotary knob: drag up/down to change, normalised value t in 0..1. */
@Composable
fun Knob(label: String, t: Float, valueText: String, onChange: (Float) -> Unit, onCommit: () -> Unit, modifier: Modifier = Modifier) {
    val p = LocalLk.current
    val curT = rememberUpdatedState(t)
    val onChangeState = rememberUpdatedState(onChange)
    val onCommitState = rememberUpdatedState(onCommit)
    val dragT = remember { floatArrayOf(0f) }
    Column(modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            Modifier
                .size(58.dp)
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragStart = { dragT[0] = curT.value },
                        onDragEnd = { onCommitState.value() },
                        onDragCancel = { onCommitState.value() },
                        onVerticalDrag = { pointer, dy ->
                            pointer.consume()
                            dragT[0] = (dragT[0] - dy / 380f).coerceIn(0f, 1f)
                            onChangeState.value(dragT[0])
                        }
                    )
                }
        ) {
            val stroke = 5.dp.toPx()
            val inset = stroke / 2f + 2.dp.toPx()
            val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
            val tl = Offset(inset, inset)
            drawArc(p.border, 135f, 270f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            val tt = t.coerceIn(0f, 1f)
            if (tt > 0.001f) drawArc(p.accent, 135f, 270f * tt, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            val ang = Math.toRadians(135.0 + 270.0 * tt)
            val r = (size.width / 2f) - inset - 9.dp.toPx()
            val c = Offset(size.width / 2f, size.height / 2f)
            drawLine(
                p.text,
                Offset(c.x + (r * 0.35f * cos(ang)).toFloat(), c.y + (r * 0.35f * sin(ang)).toFloat()),
                Offset(c.x + (r * cos(ang)).toFloat(), c.y + (r * sin(ang)).toFloat()),
                strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round
            )
        }
        Text(valueText, fontSize = 11.sp, textAlign = TextAlign.Center)
        Text(label, fontSize = 10.sp, color = p.muted, textAlign = TextAlign.Center)
    }
}

@Composable
fun KnobRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, content = content)
}

@Composable
fun RowScope.LinKnob(label: String, value: Float, min: Float, max: Float, fmt: (Float) -> String, onChange: (Float) -> Unit, onCommit: () -> Unit) {
    Knob(
        label, ((value - min) / (max - min)).coerceIn(0f, 1f), fmt(value),
        { onChange(min + it * (max - min)) }, onCommit, Modifier.weight(1f)
    )
}

@Composable
fun RowScope.LogKnob(label: String, value: Float, min: Float, max: Float, fmt: (Float) -> String, onChange: (Float) -> Unit, onCommit: () -> Unit) {
    val span = ln(max / min)
    Knob(
        label, (ln(value.coerceIn(min, max) / min) / span).coerceIn(0f, 1f), fmt(value),
        { onChange(min * exp(it * span)) }, onCommit, Modifier.weight(1f)
    )
}
