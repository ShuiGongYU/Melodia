package com.lin0721.linmusic.core.player.equalizer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.player.equalizer.EqualizerBand
import com.lin0721.linmusic.core.player.equalizer.EqualizerBandType
import com.lin0721.linmusic.core.player.equalizer.EqualizerBands
import com.lin0721.linmusic.core.player.equalizer.EqualizerCurveMath
import com.lin0721.linmusic.core.player.equalizer.bandsFromLegacy
import com.lin0721.linmusic.core.player.equalizer.normalizeBandList
import kotlinx.coroutines.launch
import com.lin0721.linmusic.core.player.equalizer.EqualizerRuntimeSampleRate
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

private const val MIN_DB = -12f
private const val MAX_DB = 12f

// 可手动输入的参数项
private enum class EqEditTarget { FREQ, Q, GAIN }

private data class EqFieldSpec(
    val title: String,
    val initialText: String,
    val isValid: (String) -> Boolean,
    val onConfirm: (String) -> Unit
)

@Composable
fun EqualizerCurveEditor(
    bands: List<EqualizerBand>,
    enabled: Boolean,
    curveColor: Color,
    gridColor: Color,
    zeroLineColor: Color,
    labelColor: Color,
    knobFillColor: Color,
    valueTextColor: Color,
    onDragGain: (bandIndex: Int, gainDb: Float) -> Unit,
    onDragEnd: () -> Unit,
    onGainInput: (bandIndex: Int, gainDb: Float) -> Unit,
    onFrequencyInput: (bandIndex: Int, freqHz: Int) -> Unit,
    onQInput: (bandIndex: Int, q: Float) -> Unit,
    onTypeInput: (bandIndex: Int, type: EqualizerBandType) -> Unit,
    onAddBand: () -> Unit,
    onRemoveBand: (bandIndex: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val audio = S.player.audio
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    // 配置异步加载前可能先收到空 bands；兜底为默认平直五段，避免空列表导致索引/区间崩溃
    val normalizedBands = remember(bands) {
        normalizeBandList(bands).ifEmpty {
            bandsFromLegacy(EqualizerBands.FLAT_GAINS, EqualizerBands.FREQUENCIES_HZ, EqualizerBands.DEFAULT_QS)
        }
    }
    val bandCount = normalizedBands.size.coerceAtLeast(1)
    val currentGains = normalizedBands.map { it.gainDb }
    val currentFrequencies = normalizedBands.map { it.freqHz }
    val currentQs = normalizedBands.map { it.q }

    var activeBand by remember { mutableIntStateOf(0) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // 曲面正在拖拽的频段（-1 表示未拖拽）；与常驻选中段 activeBand 区分，手势直接驱动该段动画
    var draggingBand by remember { mutableIntStateOf(-1) }

    // 频率 / 增益 / Q 拖动中的本地预览；松手才落库，避免拖动过程中选中段位移
    var previewFreq by remember { mutableStateOf<Int?>(null) }
    var previewGain by remember { mutableStateOf<Float?>(null) }
    var previewQ by remember { mutableStateOf<Float?>(null) }

    // 当前打开的数值输入弹窗（null 表示未打开）
    var editingTarget by remember { mutableStateOf<EqEditTarget?>(null) }

    val currentOnDragGain by rememberUpdatedState(onDragGain)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    val currentOnFrequencyInput by rememberUpdatedState(onFrequencyInput)
    val currentOnQInput by rememberUpdatedState(onQInput)
    val currentOnTypeInput by rememberUpdatedState(onTypeInput)
    val currentOnAddBand by rememberUpdatedState(onAddBand)
    val currentOnRemoveBand by rememberUpdatedState(onRemoveBand)
    // 手势闭包只在 (enabled, bandCount) 变化时重建，直接读 currentFrequencies/currentGains 会拿到旧列表：
    // 连续第二次拖动会按上一次的旧频率算圆点起点，圆点像被拽回去一样跳一下
    val latestFrequencies by rememberUpdatedState(currentFrequencies)
    val latestGains by rememberUpdatedState(currentGains)

    val animatedGains = remember(bandCount) {
        List(bandCount) { index ->
            Animatable(if (enabled) currentGains.getOrElse(index) { 0f } else 0f)
        }
    }

    // 点「+」时的段数，新段落库后据此选中它；-1 表示没有待选中的新段
    var countBeforeAdd by remember { mutableIntStateOf(-1) }

    // 段数或选中段变化后，复位本地预览并纠正越界索引
    LaunchedEffect(activeBand, bandCount) {
        val added = countBeforeAdd in 0 until bandCount
        if (added) countBeforeAdd = -1
        if (added || activeBand !in normalizedBands.indices) activeBand = normalizedBands.lastIndex
        previewFreq = null
        previewGain = null
        previewQ = null
    }

    LaunchedEffect(currentGains, enabled) {
        normalizedBands.forEachIndexed { index, band ->
            // 正在被曲面手势拖拽的段由手势直接驱动动画，不在此平滑过渡
            if (draggingBand == index && enabled) return@forEachIndexed
            val target = if (enabled) band.gainDb else 0f
            launch {
                animatedGains[index].animateTo(
                    targetValue = target,
                    animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing)
                )
            }
        }
    }

    val contentAlpha by animateFloatAsState(
        targetValue = if (enabled) 1f else 0.4f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        label = "eqCurveAlpha"
    )

    val pressProgresses = List(bandCount) { index ->
        animateFloatAsState(
            targetValue = if (activeBand == index && enabled) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "eqKnobPress_$index"
        ).value
    }

    val padLeftPx = with(density) { 28.dp.toPx() }
    val padRightPx = with(density) { 10.dp.toPx() }
    val padTopPx = with(density) { 10.dp.toPx() }
    // 底部留白给频率轴刻度
    val padBottomPx = with(density) { 24.dp.toPx() }
    // 曲面高度调高，纵向 dB 分辨率更高，抬升/衰减看得更清楚
    val curveHeight = 280.dp

    val selectedIndex = if (normalizedBands.isEmpty()) 0 else activeBand.coerceIn(0, normalizedBands.lastIndex)
    val selectedBand = normalizedBands[selectedIndex]
    // 选中段的本地预览值：拖动中优先显示预览，松手落库后再回落到持久化值
    val previewFreqValue = previewFreq ?: selectedBand.freqHz
    val previewGainValue = previewGain ?: selectedBand.gainDb
    val previewQValue = previewQ ?: selectedBand.q

    // 松手落库后，等回显的频率/增益/Q 与本地预览一致再释放预览；不一致期间界面保持预览值，避免回弹到旧值
    LaunchedEffect(selectedBand.freqHz, activeBand, draggingBand) {
        val preview = previewFreq ?: return@LaunchedEffect
        if (draggingBand >= 0) return@LaunchedEffect
        if (preview == selectedBand.freqHz) {
            previewFreq = null
            return@LaunchedEffect
        }
        // 落库时被"与相邻段重合"的保护拒绝，回显永远不会等于预览值：等一小会儿放掉预览，
        // 否则滑杆读数和曲线圆点会长期停在一个并未生效的频率上，直到切换选中段
        delay(320)
        if (previewFreq == preview) previewFreq = null
    }
    LaunchedEffect(selectedBand.gainDb, activeBand) {
        if (previewGain != null && previewGain == selectedBand.gainDb) previewGain = null
    }
    LaunchedEffect(selectedBand.q, activeBand) {
        // 用容差比较：滑杆产出任意浮点、落库保留三位小数，严格相等可能永远不匹配导致预览不释放
        val preview = previewQ
        if (preview != null && abs(preview - selectedBand.q) < 1e-3f) previewQ = null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .alpha(contentAlpha)
    ) {
        // —— 顶部：响应曲线；点按/拖动圆点：垂直调增益、水平调频率 ——
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(curveHeight)
                .onSizeChanged { canvasSize = it }
                .pointerInput(enabled, bandCount) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val left = padLeftPx
                        val right = (canvasSize.width - padRightPx).coerceAtLeast(left + 1f)
                        val top = padTopPx
                        val bottom = (canvasSize.height - padBottomPx).coerceAtLeast(top + 1f)

                        val bandIndex = EqualizerCurveMath.findNearestBandIndex(
                            x = down.position.x,
                            left = left,
                            right = right,
                            frequencies = latestFrequencies
                        )
                        activeBand = bandIndex
                        draggingBand = bandIndex
                        // 频率不随按下位置跳转：记录圆点当前水平位置，拖动超过死区后按相对位移调整频率
                        val currentFreq = latestFrequencies.getOrElse(bandIndex) { EqualizerBands.MIN_FREQ_HZ }
                        val knobX = EqualizerCurveMath.frequencyToX(currentFreq.toDouble(), left, right)
                        val deadZonePx = with(density) { 8.dp.toPx() }
                        val initGain = EqualizerCurveMath.snapGain(
                            EqualizerCurveMath.yToGain(down.position.y, top, bottom)
                        )
                        val prevGain = latestGains.getOrElse(bandIndex) { 0f }
                        previewGain = initGain
                        scope.launch {
                            animatedGains[bandIndex].snapTo(initGain.coerceIn(MIN_DB, MAX_DB))
                        }
                        if (EqualizerCurveMath.crossedZero(prevGain, initGain)) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        currentOnDragGain(bandIndex, initGain)
                        down.consume()

                        try {
                            drag(down.id) { change ->
                                val nextGain = EqualizerCurveMath.snapGain(
                                    EqualizerCurveMath.yToGain(change.position.y, top, bottom)
                                )
                                val dx = change.position.x - down.position.x
                                val nextFreq = if (abs(dx) > deadZonePx) {
                                    EqualizerCurveMath.xToFrequency(knobX + dx, left, right)
                                } else {
                                    previewFreq ?: currentFreq
                                }
                                val lastGain = previewGain ?: nextGain
                                if (EqualizerCurveMath.crossedZero(lastGain, nextGain)) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                previewGain = nextGain
                                previewFreq = nextFreq
                                scope.launch {
                                    animatedGains[bandIndex].snapTo(nextGain.coerceIn(MIN_DB, MAX_DB))
                                }
                                currentOnDragGain(bandIndex, nextGain)
                                change.consume()
                            }
                        } finally {
                            draggingBand = -1
                            // 先落增益（onDragEnd 依赖 dragGains 预览），再落频率；顺序反了会清空增益预览
                            currentOnDragEnd()
                            // 纯纵向拖动时预览频率仍是原值，不必多写一次 DataStore
                            val pendingFreq = previewFreq
                            if (pendingFreq != null && pendingFreq != latestFrequencies.getOrElse(bandIndex) { pendingFreq }) {
                                currentOnFrequencyInput(bandIndex, pendingFreq)
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(curveHeight)) {
                val left = padLeftPx
                val right = (size.width - padRightPx).coerceAtLeast(left + 1f)
                val top = padTopPx
                val bottom = (size.height - padBottomPx).coerceAtLeast(top + 1f)

                val axisStyle = TextStyle(color = labelColor, fontSize = 10.sp)
                val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                EqualizerCurveMath.GRID_LINES_DB.forEach { db ->
                    val y = EqualizerCurveMath.gainToY(db, top, bottom)
                    drawLine(
                        color = gridColor,
                        start = Offset(left, y),
                        end = Offset(right, y),
                        strokeWidth = 1.dp.toPx()
                    )
                    val text = if (db > 0f) "+${db.toInt()}" else "${db.toInt()}"
                    val measured = textMeasurer.measure(text, style = axisStyle)
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(
                            x = (left - measured.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                            y = y - measured.size.height / 2f
                        )
                    )
                }

                // 频率轴：竖向网格 + 底部刻度，方便判断每段落在哪个频段
                EqualizerCurveMath.GRID_FREQ_HZ.forEach { freq ->
                    val x = EqualizerCurveMath.frequencyToX(freq.toDouble(), left, right)
                    drawLine(
                        color = gridColor.copy(alpha = gridColor.alpha * 0.45f),
                        start = Offset(x, top),
                        end = Offset(x, bottom),
                        strokeWidth = 1.dp.toPx()
                    )
                    val label = textMeasurer.measure(
                        EqualizerCurveMath.formatFrequencyAxisLabel(freq),
                        style = axisStyle
                    )
                    val labelX = (x - label.size.width / 2f)
                        .coerceIn(0f, (size.width - label.size.width).coerceAtLeast(0f))
                    drawText(
                        textLayoutResult = label,
                        topLeft = Offset(labelX, bottom + 6.dp.toPx())
                    )
                }

                val zeroY = EqualizerCurveMath.gainToY(0f, top, bottom)
                drawLine(
                    color = zeroLineColor,
                    start = Offset(left, zeroY),
                    end = Offset(right, zeroY),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dashEffect
                )
                val zeroMeasured = textMeasurer.measure("0", style = axisStyle)
                drawText(
                    textLayoutResult = zeroMeasured,
                    topLeft = Offset(
                        x = (left - zeroMeasured.size.width - 6.dp.toPx()).coerceAtLeast(0f),
                        y = zeroY - zeroMeasured.size.height / 2f
                    )
                )

                val currentFrameGains = animatedGains.map { it.value }
                val displayedFrequencies = currentFrequencies.mapIndexed { index, freq ->
                    if (index == selectedIndex) previewFreqValue else freq
                }
                val animatedBands = normalizedBands.mapIndexed { index, band ->
                    band.copy(
                        gainDb = currentFrameGains.getOrElse(index) { 0f },
                        freqHz = displayedFrequencies.getOrElse(index) { band.freqHz },
                        // 选中段跟随预览 Q，拖动 Q 时曲线即时响应，松手落库后再回落
                        q = if (index == selectedIndex) previewQValue else currentQs.getOrElse(index) { band.q }
                    )
                }
                val samples = EqualizerCurveMath.sampleResponseCurve(
                    bands = animatedBands,
                    sampleRate = EqualizerRuntimeSampleRate.hz
                )
                val linePath = Path()
                val areaPath = Path()

                samples.forEachIndexed { index, (freq, db) ->
                    val x = EqualizerCurveMath.frequencyToX(freq, left, right)
                    val y = EqualizerCurveMath.gainToY(db, top, bottom)
                    if (index == 0) {
                        linePath.moveTo(x, y)
                        areaPath.moveTo(x, zeroY)
                        areaPath.lineTo(x, y)
                    } else {
                        linePath.lineTo(x, y)
                        areaPath.lineTo(x, y)
                    }
                    if (index == samples.lastIndex) {
                        areaPath.lineTo(x, zeroY)
                        areaPath.close()
                    }
                }

                drawPath(
                    path = areaPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            curveColor.copy(alpha = 0.22f),
                            curveColor.copy(alpha = 0.05f),
                            curveColor.copy(alpha = 0.22f)
                        ),
                        startY = top,
                        endY = bottom
                    )
                )
                drawPath(
                    path = linePath,
                    color = curveColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )

                displayedFrequencies.forEachIndexed { index, freq ->
                    val cx = EqualizerCurveMath.frequencyToX(freq.toDouble(), left, right)
                    val cy = EqualizerCurveMath.gainToY(currentFrameGains[index], top, bottom)
                    val center = Offset(cx, cy)
                    val press = pressProgresses[index]

                    if (press > 0.01f) {
                        drawCircle(
                            color = curveColor.copy(alpha = 0.20f * press),
                            radius = (7.dp + 4.dp * press).toPx(),
                            center = center
                        )
                    }
                    val radiusPx = (4.5.dp + 1.5.dp * press).toPx()
                    drawCircle(
                        color = if (press > 0.35f) curveColor else knobFillColor,
                        radius = radiusPx,
                        center = center
                    )
                    drawCircle(
                        color = curveColor,
                        radius = radiusPx,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                // 选中段在圆点上方标出实时频率，拖动时跟着走
                val selectedFreq = displayedFrequencies.getOrElse(selectedIndex) { EqualizerBands.MIN_FREQ_HZ }
                val selectedCx = EqualizerCurveMath.frequencyToX(selectedFreq.toDouble(), left, right)
                val selectedCy = EqualizerCurveMath.gainToY(
                    currentFrameGains.getOrElse(selectedIndex) { 0f }, top, bottom
                )
                val freqLabel = textMeasurer.measure(
                    "${EqualizerCurveMath.formatFrequencyHz(selectedFreq)}Hz",
                    style = TextStyle(color = curveColor, fontSize = 10.sp)
                )
                val freqLabelX = (selectedCx - freqLabel.size.width / 2f)
                    .coerceIn(left, (right - freqLabel.size.width).coerceAtLeast(left))
                val freqLabelY = (selectedCy - 6.dp.toPx() - freqLabel.size.height).coerceAtLeast(0f)
                drawText(
                    textLayoutResult = freqLabel,
                    topLeft = Offset(freqLabelX, freqLabelY)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // —— 段选择行：横向滚动，点击切换当前编辑段 ——
        BandChipRow(
            bandCount = bandCount,
            selectedIndex = selectedIndex,
            enabled = enabled,
            accentColor = curveColor,
            labelColor = labelColor,
            onSelect = { activeBand = it }
        )

        Spacer(modifier = Modifier.height(8.dp))

        // —— 选中段参数面板：频率 / Q / 增益 三条独立滑杆，数值可点击手动输入 ——
        EqSliderRow(
            caption = audio.eqCaptionFrequency,
            valueText = EqualizerCurveMath.formatFrequencyHz(previewFreqValue),
            ratio = freqToRatio(previewFreqValue),
            enabled = enabled,
            accentColor = curveColor,
            trackColor = gridColor,
            valueTextColor = valueTextColor,
            labelColor = labelColor,
            onRatioChange = { ratio ->
                previewFreq = ratioToFreq(ratio)
            },
            onDragFinish = {
                previewFreq?.let { currentOnFrequencyInput(selectedIndex, it) }
                // 不在此处清空本地预览；等下方对齐效果检测到回显频率与预览一致后再释放，避免松手瞬间回弹到旧值
            },
            onEditRequest = { editingTarget = EqEditTarget.FREQ }
        )

        EqSliderRow(
            caption = audio.eqCaptionQ,
            valueText = EqualizerCurveMath.formatQ(previewQValue),
            ratio = EqualizerCurveMath.logToRatio(previewQValue, EqualizerBands.MIN_Q, EqualizerBands.MAX_Q),
            enabled = enabled,
            accentColor = curveColor,
            trackColor = gridColor,
            valueTextColor = valueTextColor,
            labelColor = labelColor,
            onRatioChange = { ratio ->
                previewQ = EqualizerCurveMath.ratioToLog(ratio, EqualizerBands.MIN_Q, EqualizerBands.MAX_Q)
            },
            onDragFinish = {
                previewQ?.let { currentOnQInput(selectedIndex, it) }
            },
            onEditRequest = { editingTarget = EqEditTarget.Q }
        )

        EqSliderRow(
            caption = audio.eqCaptionGain,
            valueText = EqualizerCurveMath.formatGainDb(previewGainValue),
            ratio = linearToRatio(previewGainValue, MIN_DB, MAX_DB),
            enabled = enabled,
            accentColor = curveColor,
            trackColor = gridColor,
            valueTextColor = valueTextColor,
            labelColor = labelColor,
            onRatioChange = { ratio ->
                val gain = EqualizerCurveMath.snapGain(ratioToLinear(ratio, MIN_DB, MAX_DB))
                previewGain = gain
                scope.launch { animatedGains[selectedIndex].snapTo(gain.coerceIn(MIN_DB, MAX_DB)) }
                currentOnDragGain(selectedIndex, gain)
            },
            onDragFinish = { currentOnDragEnd() },
            onEditRequest = { editingTarget = EqEditTarget.GAIN }
        )

        Spacer(modifier = Modifier.height(6.dp))

        // —— 类型三选一 ——
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = audio.eqTypeLabel,
                style = TextStyle(color = labelColor, fontSize = 13.sp),
                modifier = Modifier.width(56.dp)
            )
            EqualizerBandType.entries.forEach { type ->
                val selected = selectedBand.type == type
                TypeChip(
                    label = bandTypeLabel(type),
                    selected = selected,
                    enabled = enabled,
                    accentColor = curveColor,
                    labelColor = labelColor,
                    modifier = Modifier.weight(1f)
                ) {
                    currentOnTypeInput(selectedIndex, type)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // —— 段数与增删段 ——
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = S.player.audio.eqBandCount(bandCount),
                style = TextStyle(color = labelColor, fontSize = 12.sp)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    text = "+",
                    style = TextStyle(
                        color = if (enabled && bandCount < EqualizerBands.MAX_BAND_COUNT) curveColor else labelColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    modifier = Modifier
                        .semantics {
                            contentDescription = audio.eqAddBand
                        }
                        .clickable(enabled = enabled && bandCount < EqualizerBands.MAX_BAND_COUNT) {
                            countBeforeAdd = bandCount
                            currentOnAddBand()
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                )
                BasicText(
                    text = "−",
                    style = TextStyle(
                        color = if (enabled && bandCount > 1) curveColor else labelColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    modifier = Modifier
                        .semantics {
                            contentDescription = audio.eqRemoveBand
                        }
                        .clickable(enabled = enabled && bandCount > 1) { currentOnRemoveBand(selectedIndex) }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        }
    }

    // —— 数值手动输入弹窗 ——
    editingTarget?.let { target ->
        val spec = when (target) {
            EqEditTarget.FREQ -> EqFieldSpec(
                title = audio.eqCaptionFrequency,
                initialText = EqualizerCurveMath.formatFrequencyHz(selectedBand.freqHz),
                isValid = { text -> EqualizerCurveMath.parseFrequencyInput(text) != null },
                onConfirm = { text ->
                    EqualizerCurveMath.parseFrequencyInput(text)?.let { parsed ->
                        previewFreq = parsed
                        currentOnFrequencyInput(selectedIndex, parsed)
                    }
                }
            )
            EqEditTarget.Q -> EqFieldSpec(
                title = audio.eqCaptionQ,
                initialText = EqualizerCurveMath.formatQ(selectedBand.q),
                isValid = { text -> EqualizerCurveMath.parseQInput(text) != null },
                onConfirm = { text ->
                    EqualizerCurveMath.parseQInput(text)?.let { parsed ->
                        previewQ = parsed
                        currentOnQInput(selectedIndex, parsed)
                    }
                }
            )
            EqEditTarget.GAIN -> EqFieldSpec(
                title = audio.eqCaptionGain,
                initialText = EqualizerCurveMath.formatGainDb(selectedBand.gainDb),
                isValid = { text -> EqualizerCurveMath.parseGainInput(text) != null },
                onConfirm = { text ->
                    EqualizerCurveMath.parseGainInput(text)?.let { onGainInput(selectedIndex, it) }
                }
            )
        }
        EqValueDialog(
            title = spec.title,
            initialText = spec.initialText,
            accentColor = curveColor,
            surfaceColor = knobFillColor,
            valueTextColor = valueTextColor,
            labelColor = labelColor,
            trackColor = gridColor,
            isValid = spec.isValid,
            onConfirm = { text ->
                spec.onConfirm(text)
                editingTarget = null
            },
            onDismiss = { editingTarget = null }
        )
    }
}

@Composable
private fun BandChipRow(
    bandCount: Int,
    selectedIndex: Int,
    enabled: Boolean,
    accentColor: Color,
    labelColor: Color,
    onSelect: (Int) -> Unit
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(selectedIndex, bandCount) {
        if (selectedIndex != bandCount - 1) return@LaunchedEffect
        // 等新段完成布局，maxValue 才是最新的
        withFrameNanos { }
        scrollState.animateScrollTo(scrollState.maxValue)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val bandAudio = S.player.audio
        for (index in 0 until bandCount) {
            val selected = index == selectedIndex
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (selected) accentColor.copy(alpha = 0.14f) else Color.Transparent)
                    .clickable(enabled = enabled) { onSelect(index) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                BasicText(
                    text = bandAudio.eqBandLabel(index),
                    style = TextStyle(
                        color = if (selected) accentColor else labelColor,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) accentColor else labelColor.copy(alpha = 0.6f))
                )
            }
        }
    }
}

@Composable
private fun EqSliderRow(
    caption: String,
    valueText: String,
    ratio: Float,
    enabled: Boolean,
    accentColor: Color,
    trackColor: Color,
    valueTextColor: Color,
    labelColor: Color,
    onRatioChange: (Float) -> Unit,
    onDragFinish: (() -> Unit)? = null,
    onEditRequest: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            text = caption,
            style = TextStyle(color = labelColor, fontSize = 13.sp),
            modifier = Modifier.width(56.dp)
        )
        BasicText(
            text = valueText,
            style = TextStyle(color = valueTextColor, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            modifier = Modifier
                .width(72.dp)
                .clip(RoundedCornerShape(6.dp))
                .clickable(enabled = enabled && onEditRequest != null) { onEditRequest?.invoke() }
                .padding(horizontal = 6.dp, vertical = 4.dp)
        )
        EqSlider(
            ratio = ratio,
            enabled = enabled,
            accentColor = accentColor,
            trackColor = trackColor,
            modifier = Modifier
                .weight(1f)
                .height(28.dp),
            onRatioChange = onRatioChange,
            onDragFinish = onDragFinish
        )
    }
}

@Composable
private fun EqSlider(
    ratio: Float,
    enabled: Boolean,
    accentColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    onRatioChange: (Float) -> Unit,
    onDragFinish: (() -> Unit)? = null
) {
    val currentOnRatioChange by rememberUpdatedState(onRatioChange)
    val currentOnDragFinish by rememberUpdatedState(onDragFinish)
    val density = LocalDensity.current
    val knobRpx = with(density) { 8.dp.toPx() }
    // 取值映射与圆点绘制使用同一套两端各留 knobR 内边距的坐标，避免抓住圆点瞬间行程跳变
    fun ratioAt(x: Float, w: Float): Float {
        val inner = (w - knobRpx * 2f).coerceAtLeast(1f)
        return ((x - knobRpx) / inner).coerceIn(0f, 1f)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(ratio.coerceIn(0f, 1f), 0f..1f, 0)
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    currentOnRatioChange(ratioAt(offset.x, size.width.toFloat()))
                    currentOnDragFinish?.invoke()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        currentOnRatioChange(ratioAt(offset.x, size.width.toFloat()))
                    },
                    onDragEnd = { currentOnDragFinish?.invoke() },
                    onDragCancel = { currentOnDragFinish?.invoke() }
                ) { change, _ ->
                    currentOnRatioChange(ratioAt(change.position.x, size.width.toFloat()))
                    change.consume()
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(28.dp)) {
            val w = size.width
            val trackY = size.height / 2f
            val knobR = knobRpx
            val r = ratio.coerceIn(0f, 1f)
            val knobX = knobR + r * (w - knobR * 2f)

            drawLine(
                color = trackColor,
                start = Offset(knobR, trackY),
                end = Offset(w - knobR, trackY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = accentColor,
                start = Offset(knobR, trackY),
                end = Offset(knobX, trackY),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = accentColor, radius = knobR, center = Offset(knobX, trackY))
        }
    }
}

@Composable
private fun EqValueDialog(
    title: String,
    initialText: String,
    accentColor: Color,
    surfaceColor: Color,
    valueTextColor: Color,
    labelColor: Color,
    trackColor: Color,
    isValid: (String) -> Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember(initialText) { mutableStateOf(initialText) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .width(280.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(surfaceColor)
                .border(1.dp, trackColor, RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            BasicText(
                text = title,
                style = TextStyle(color = valueTextColor, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            )
            Spacer(modifier = Modifier.height(14.dp))
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (isValid(text)) onConfirm(text) }
                ),
                textStyle = TextStyle(color = valueTextColor, fontSize = 14.sp),
                cursorBrush = SolidColor(valueTextColor),
                modifier = Modifier.focusRequester(focusRequester).fillMaxWidth(),
                decorationBox = { inner ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(trackColor.copy(alpha = 0.15f))
                            .border(1.dp, trackColor, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        inner()
                    }
                }
            )
            Spacer(modifier = Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText(
                    text = S.player.audio.eqCancelAction,
                    style = TextStyle(color = labelColor, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
                BasicText(
                    text = S.player.audio.eqConfirmAction,
                    style = TextStyle(
                        color = if (isValid(text)) accentColor else labelColor.copy(alpha = 0.5f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = isValid(text)) { onConfirm(text) }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun TypeChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    accentColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    BasicText(
        text = label,
        style = TextStyle(
            color = if (selected) accentColor else labelColor,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        ),
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accentColor.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp)
    )
}

private fun freqToRatio(freqHz: Int): Float {
    val logMin = log10(EqualizerBands.MIN_FREQ_HZ.toDouble())
    val logSpan = log10(EqualizerBands.MAX_FREQ_HZ.toDouble()) - logMin
    val safe = freqHz.coerceIn(EqualizerBands.MIN_FREQ_HZ, EqualizerBands.MAX_FREQ_HZ)
    return ((log10(safe.toDouble()) - logMin) / logSpan).toFloat().coerceIn(0f, 1f)
}

private fun ratioToFreq(ratio: Float): Int {
    val logMin = log10(EqualizerBands.MIN_FREQ_HZ.toDouble())
    val logSpan = log10(EqualizerBands.MAX_FREQ_HZ.toDouble()) - logMin
    val freq = 10.0.pow(logMin + ratio.coerceIn(0f, 1f) * logSpan)
    return freq.roundToInt().coerceIn(EqualizerBands.MIN_FREQ_HZ, EqualizerBands.MAX_FREQ_HZ)
}

private fun linearToRatio(value: Float, min: Float, max: Float): Float {
    if (max <= min) return 0f
    return ((value - min) / (max - min)).coerceIn(0f, 1f)
}

private fun ratioToLinear(ratio: Float, min: Float, max: Float): Float =
    min + ratio.coerceIn(0f, 1f) * (max - min)

@Composable
private fun bandTypeLabel(type: EqualizerBandType): String = when (type) {
    EqualizerBandType.LOW_SHELF -> S.player.audio.eqBandTypeLowShelf
    EqualizerBandType.PEAKING -> S.player.audio.eqBandTypePeaking
    EqualizerBandType.HIGH_SHELF -> S.player.audio.eqBandTypeHighShelf
}
