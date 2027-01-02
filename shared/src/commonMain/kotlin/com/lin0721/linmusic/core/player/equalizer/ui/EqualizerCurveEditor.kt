package com.lin0721.linmusic.core.player.equalizer.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.player.equalizer.EqualizerBand
import com.lin0721.linmusic.core.player.equalizer.EqualizerCurveMath
import com.lin0721.linmusic.core.player.equalizer.EqualizerPreamp
import com.lin0721.linmusic.core.player.equalizer.EqualizerRuntimeSampleRate
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

private val CurveHeight = 236.dp
private val PlotInset = 20.dp
private val PlotTop = 12.dp
private val AxisHeight = 22.dp
private val FrequencyDeadZone = 8.dp

private class PlotArea(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val rangeDb: Float = EqualizerCurveMath.Y_RANGE_DB
) {
    fun x(freqHz: Double): Float = EqualizerCurveMath.frequencyToX(freqHz, left, right)
    fun y(db: Float): Float = EqualizerCurveMath.gainToY(db, top, bottom, rangeDb)
}

private fun Density.plotArea(width: Float, height: Float, rangeDb: Float): PlotArea {
    val left = PlotInset.toPx()
    val top = PlotTop.toPx()
    return PlotArea(
        left = left,
        top = top,
        right = (width - left).coerceAtLeast(left + 1f),
        bottom = (height - AxisHeight.toPx()).coerceAtLeast(top + 1f),
        rangeDb = rangeDb
    )
}

// 多段叠加超出默认刻度时放大范围，避免曲线顶部被压平
private fun displayRange(response: List<Pair<Double, Float>>): Float =
    maxOf(EqualizerCurveMath.Y_RANGE_DB, response.maxOf { abs(it.second) } * 1.1f)

private fun responseOf(bands: List<EqualizerBand>, sampleRate: Int): List<Pair<Double, Float>> =
    EqualizerCurveMath.sampleResponseCurve(bands, sampleRate = sampleRate)

// 总响应曲线与各段圆点；点按选中最近的段，上下拖调增益、左右拖调频率
@Composable
fun EqualizerCurveEditor(
    state: EqualizerEditorState,
    enabled: Boolean,
    curveColor: Color,
    gridColor: Color,
    labelColor: Color,
    knobColor: Color,
    backgroundColor: Color,
    onDragGain: (bandIndex: Int, gainDb: Float) -> Unit,
    onDragEnd: () -> Unit,
    onFrequencyInput: (bandIndex: Int, freqHz: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()
    val sampleRate by EqualizerRuntimeSampleRate.hz.collectAsState()
    val currentOnDragGain by rememberUpdatedState(onDragGain)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnFrequencyInput by rememberUpdatedState(onFrequencyInput)

    val contentAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.4f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "eqCurveAlpha"
    )
    val curveBands = animatedBands(state, enabled)
    val highlights = state.bands.indices.map { index ->
        animateFloatAsState(
            targetValue = if (state.selectedIndex == index && enabled) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "eqKnob_$index"
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(CurveHeight)
            .alpha(contentAlpha)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val plot = plotArea(size.width.toFloat(), size.height.toFloat(), displayRange(responseOf(state.bands, sampleRate)))
                    state.select(
                        EqualizerCurveMath.findNearestBandIndex(
                            x = down.position.x,
                            left = plot.left,
                            right = plot.right,
                            frequencies = state.bands.map { it.freqHz }
                        )
                    )
                    val origin = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        ?: return@awaitEachGesture

                    val index = state.selectedIndex
                    val start = state.selectedBand
                    val startX = EqualizerCurveMath.frequencyToX(start.freqHz.toDouble(), plot.left, plot.right)
                    val deadZone = FrequencyDeadZone.toPx()
                    val gainPerPx = EqualizerCurveMath.knobGainRatio(start.type) *
                        2f * plot.rangeDb / (plot.bottom - plot.top)
                    try {
                        drag(origin.id) { change ->
                            val offset = change.position - origin.position
                            val gain = EqualizerCurveMath.snapGain(start.gainDb - offset.y * gainPerPx)
                            val freq = if (abs(offset.x) <= deadZone) {
                                start.freqHz
                            } else {
                                EqualizerCurveMath.xToFrequency(startX + offset.x - sign(offset.x) * deadZone, plot.left, plot.right)
                            }
                            val previous = state.selectedBand.gainDb
                            state.preview(start.copy(gainDb = gain, freqHz = freq))
                            if (gain != previous) {
                                if (EqualizerCurveMath.crossedZero(previous, gain)) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                currentOnDragGain(index, gain)
                            }
                            change.consume()
                        }
                    } finally {
                        val freq = state.selectedBand.freqHz
                        state.finish()
                        // 频率写入会清掉增益预览，必须先落增益
                        currentOnDragEnd()
                        if (freq != start.freqHz) currentOnFrequencyInput(index, freq)
                    }
                }
            }
    ) {
        val bands = curveBands()
        val response = responseOf(bands, sampleRate)
        val plot = plotArea(size.width, size.height, displayRange(response))
        drawGrid(plot, textMeasurer, gridColor, labelColor)

        // 选中段自身的作用范围
        bands.getOrNull(state.selectedIndex)?.let { selected ->
            drawPath(responsePath(plot, responseOf(listOf(selected), sampleRate), closed = true), color = curveColor.copy(alpha = 0.2f))
        }
        drawPath(
            path = responsePath(plot, response, closed = false),
            color = curveColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        val coeffs = EqualizerPreamp.bandCoeffs(bands, sampleRate)
        // 选中的圆点最后画，频段靠近时不被盖住
        bands.indices.sortedBy { it == state.selectedIndex }.forEach { index ->
            val freq = bands[index].freqHz.toDouble()
            // 圆点取总响应在该频率的值，保证始终落在曲线上
            val db = EqualizerPreamp.responseDb(coeffs, freq, sampleRate).toFloat()
            drawKnob(
                center = Offset(plot.x(freq), plot.y(db)),
                highlight = highlights.getOrNull(index)?.value ?: 0f,
                accent = curveColor,
                color = knobColor,
                backgroundColor = backgroundColor
            )
        }
    }
}

// 预设、设备、开关切换时平滑过渡；本地调节直接跟手
@Composable
private fun animatedBands(state: EqualizerEditorState, enabled: Boolean): () -> List<EqualizerBand> {
    val target = if (enabled) state.bands else state.bands.map { it.copy(gainDb = 0f) }
    var shown by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        val start = shown
        if (state.hasDraft || start.size != target.size) {
            shown = target
            return@LaunchedEffect
        }
        animate(0f, 1f, animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)) { progress, _ ->
            shown = if (progress >= 1f) target else start.zip(target) { from, to -> lerpBand(from, to, progress) }
        }
    }
    val direct = state.hasDraft || shown.size != target.size
    return { if (direct) target else shown }
}

private fun lerpBand(from: EqualizerBand, to: EqualizerBand, progress: Float): EqualizerBand = to.copy(
    freqHz = (from.freqHz * (to.freqHz.toDouble() / from.freqHz).pow(progress.toDouble())).roundToInt(),
    gainDb = from.gainDb + (to.gainDb - from.gainDb) * progress,
    q = from.q + (to.q - from.q) * progress
)

private fun DrawScope.drawGrid(plot: PlotArea, textMeasurer: TextMeasurer, gridColor: Color, labelColor: Color) {
    val axisStyle = TextStyle(color = labelColor, fontSize = 10.sp)

    EqualizerCurveMath.GRID_LINES_DB.forEach { db ->
        val y = plot.y(db)
        drawLine(
            color = if (db == 0f) gridColor else gridColor.copy(alpha = gridColor.alpha * 0.5f),
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 1.dp.toPx()
        )
        val label = textMeasurer.measure(if (db > 0f) "+${db.toInt()}" else "${db.toInt()}", style = axisStyle)
        drawText(label, topLeft = Offset(size.width - label.size.width - 4.dp.toPx(), y - label.size.height - 1.dp.toPx()))
    }

    EqualizerCurveMath.GRID_FREQ_HZ.forEach { freq ->
        val label = textMeasurer.measure(EqualizerCurveMath.formatFrequencyAxisLabel(freq), style = axisStyle)
        drawText(
            textLayoutResult = label,
            topLeft = Offset(plot.x(freq.toDouble()) - label.size.width / 2f, size.height - label.size.height)
        )
    }
}

// 两端按边界值延伸到画布边缘；closed 时收口到 0 dB 线
private fun DrawScope.responsePath(plot: PlotArea, response: List<Pair<Double, Float>>, closed: Boolean): Path {
    val path = Path()
    path.moveTo(0f, plot.y(response.first().second))
    response.forEach { (freq, db) -> path.lineTo(plot.x(freq), plot.y(db)) }
    path.lineTo(size.width, plot.y(response.last().second))
    if (closed) {
        path.lineTo(size.width, plot.y(0f))
        path.lineTo(0f, plot.y(0f))
        path.close()
    }
    return path
}

// 圆点外留一圈底色，与曲线断开
private fun DrawScope.drawKnob(center: Offset, highlight: Float, accent: Color, color: Color, backgroundColor: Color) {
    val progress = highlight.coerceIn(0f, 1f)
    val radius = (4.5.dp + 4.5.dp * highlight).toPx()
    drawCircle(color = backgroundColor, radius = radius + 2.5.dp.toPx(), center = center)
    drawCircle(color = color, radius = radius, center = center)
    if (progress > 0f) drawCircle(color = accent, radius = 4.5.dp.toPx() * progress, center = center)
}
