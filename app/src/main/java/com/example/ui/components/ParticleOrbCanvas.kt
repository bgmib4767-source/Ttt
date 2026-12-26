package com.example.ui.components

import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.semantics
import com.example.data.AssistantState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * High-performance 3D Fibonacci particle orb rendered directly with native `drawPoints`
 * and zero per-frame heap allocations.
 *
 * Features:
 * - 3,600 precomputed 3D dots (auto-scales down to 2,400 / 1,600 if FPS drops below 50).
 * - Additive blending for luminous core & brighter rim.
 * - 600 ms smooth morph with color cross-fade across IDLE / LISTENING / THINKING / SPEAKING.
 * - Listening -> Thinking morph squashes into horizontal bands before twisting into 3D torus-knot ribbons.
 * - Speaking creates sharp bright pink rim, liquid bulge with audio loudness, and downward dripping dots.
 * - Stops animating automatically when [isVisible] is false.
 */
@Composable
fun ParticleOrbCanvas(
    state: AssistantState,
    audioLevel: Float,
    isVisible: Boolean,
    contentDesc: String,
    onTap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val engine = remember { OrbParticleEngine(MAX_PARTICLES) }
    var frameNanos by remember { mutableLongStateOf(0L) }

    LaunchedEffect(state) {
        engine.transitionTo(state)
    }

    LaunchedEffect(isVisible) {
        if (!isVisible) return@LaunchedEffect
        var lastNanos = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (lastNanos == 0L) 1f / 60f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0.001f, 0.08f)
                lastNanos = now
                engine.update(dt, audioLevel)
                frameNanos = now
            }
        }
    }

    val interaction = remember { MutableInteractionSource() }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .semantics {
                contentDescription = contentDesc
                testTag = "jarvis_orb"
            }
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onTap
            )
    ) {
        // Read frameNanos to trigger frame redraw cleanly
        val _tick = frameNanos
        val cx = size.width * 0.5f
        val cy = size.height * 0.50f
        // Orb diameter ~65% of screen width
        val baseRadius = size.width * 0.325f

        drawIntoCanvas { canvas ->
            engine.draw(canvas.nativeCanvas, cx, cy, baseRadius)
        }
    }
}

private const val MAX_PARTICLES = 3600
private const val DRIP_COUNT = 84
private const val MORPH_DURATION = 0.60f

private class OrbParticleEngine(private val maxCount: Int) {
    // Precomputed Fibonacci sphere coordinates
    private val sx = FloatArray(maxCount)
    private val sy = FloatArray(maxCount)
    private val sz = FloatArray(maxCount)
    private val seed = FloatArray(maxCount)
    private val latNorm = FloatArray(maxCount) // 0..1 vertical coordinate
    private val bandIndex = IntArray(maxCount)

    // Precomputed multi-strand 3D torus knot ribbon coordinates (THINKING)
    private val kx = FloatArray(maxCount)
    private val ky = FloatArray(maxCount)
    private val kz = FloatArray(maxCount)

    // Current interpolated local coords (reused every frame)
    private val curX = FloatArray(maxCount)
    private val curY = FloatArray(maxCount)
    private val curZ = FloatArray(maxCount)

    // 3 brightness buckets for additive drawPoints (no per-point Paint/Color allocation!)
    private val bucketDim = FloatArray(maxCount * 2)
    private val bucketMid = FloatArray(maxCount * 2)
    private val bucketHot = FloatArray(maxCount * 2)
    private val dripPoints = FloatArray(DRIP_COUNT * 2)

    // Drip particle state
    private val dripX = FloatArray(DRIP_COUNT)
    private val dripY = FloatArray(DRIP_COUNT)
    private val dripSpeed = FloatArray(DRIP_COUNT)
    private val dripPhase = FloatArray(DRIP_COUNT)

    private val addMode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val paintDim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3.2f
        xfermode = addMode
    }
    private val paintMid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4.4f
        xfermode = addMode
    }
    private val paintHot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 6.0f
        xfermode = addMode
    }
    private val paintDrip = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 4.6f
        xfermode = addMode
    }

    private var activeCount = maxCount
    private var fpsAvg = 60f
    private var lowFpsTimer = 0f

    private var time = 0f
    private var smoothAudio = 0f

    private var fromState = AssistantState.IDLE
    private var targetState = AssistantState.IDLE
    private var morphProgress = 1f

    // Cross-fade colors (RGB floats 0..255)
    private var curR = 160f
    private var curG = 148f
    private var curB = 220f

    init {
        val rng = Random(42)
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        for (i in 0 until maxCount) {
            val y = 1.0 - (i.toDouble() / (maxCount - 1).toDouble()) * 2.0
            val radiusAtY = sqrt((1.0 - y * y).coerceAtLeast(0.0))
            val theta = goldenAngle * i
            sx[i] = (cos(theta) * radiusAtY).toFloat()
            sy[i] = y.toFloat()
            sz[i] = (sin(theta) * radiusAtY).toFloat()
            seed[i] = rng.nextFloat() * 6.283185f
            latNorm[i] = ((y + 1.0) * 0.5).toFloat()
            bandIndex[i] = (i % 7)

            // 3 twisting torus-knot ribbon strips (p=3, q=5)
            val strand = i % 3
            val t = ((i / 3).toDouble() / (maxCount / 3.0)) * 2.0 * PI
            val phaseShift = strand * (2.0 * PI / 3.0)
            val ribbonWidth = (rng.nextFloat() - 0.5f) * 0.14f
            val rMajor = 0.62 + 0.24 * cos(5.0 * t + phaseShift)
            val xk = rMajor * cos(3.0 * t)
            val yk = rMajor * sin(3.0 * t)
            val zk = 0.28 * sin(5.0 * t + phaseShift)
            kx[i] = (xk + ribbonWidth * cos(t * 7.0)).toFloat()
            ky[i] = (yk + ribbonWidth * sin(t * 7.0)).toFloat()
            kz[i] = (zk + ribbonWidth * 0.7f).toFloat()
        }

        for (d in 0 until DRIP_COUNT) {
            dripX[d] = (rng.nextFloat() - 0.5f) * 1.15f
            dripY[d] = rng.nextFloat() * 1.25f
            dripSpeed[d] = 0.35f + rng.nextFloat() * 0.55f
            dripPhase[d] = rng.nextFloat() * 6.28f
        }
    }

    fun transitionTo(next: AssistantState) {
        if (next == targetState) return
        fromState = targetState
        targetState = next
        morphProgress = 0f
    }

    fun update(dt: Float, rawAudio: Float) {
        time += dt
        val audioTarget = rawAudio.coerceIn(0f, 1f)
        val lerpRate = if (audioTarget > smoothAudio) 14f else 6f
        smoothAudio += (audioTarget - smoothAudio) * (dt * lerpRate).coerceIn(0f, 1f)

        if (morphProgress < 1f) {
            morphProgress = (morphProgress + dt / MORPH_DURATION).coerceIn(0f, 1f)
        }

        // Smooth color cross-fade
        val (tr, tg, tb) = stateColor(targetState)
        val cRate = (dt * 4.5f).coerceIn(0f, 1f)
        curR += (tr - curR) * cRate
        curG += (tg - curG) * cRate
        curB += (tb - curB) * cRate

        // Adaptive FPS governor: lower particle count automatically below 50 FPS
        val instFps = (1f / dt).coerceIn(10f, 120f)
        fpsAvg = fpsAvg * 0.92f + instFps * 0.08f
        if (fpsAvg < 50f) {
            lowFpsTimer += dt
            if (lowFpsTimer > 1.2f) {
                activeCount = when {
                    activeCount > 2400 -> 2400
                    activeCount > 1600 -> 1600
                    else -> activeCount
                }
                lowFpsTimer = 0f
            }
        } else {
            lowFpsTimer = (lowFpsTimer - dt).coerceAtLeast(0f)
        }

        // Update speaking drips
        val dripActive = targetState == AssistantState.SPEAKING
        val speedBoost = if (dripActive) (0.7f + smoothAudio * 1.4f) else 0.4f
        for (d in 0 until DRIP_COUNT) {
            dripY[d] += dt * dripSpeed[d] * speedBoost
            if (dripY[d] > 1.35f) {
                dripY[d] = 0f
            }
        }
    }

    fun draw(canvas: android.graphics.Canvas, cx: Float, cy: Float, baseRadius: Float) {
        val m = easeInOutCubic(morphProgress)
        val listenToThinkSquash =
            fromState == AssistantState.LISTENING && targetState == AssistantState.THINKING

        // Rotation speeds per state
        val rotSpeedY = when (targetState) {
            AssistantState.IDLE -> 0.18f
            AssistantState.LISTENING -> 0.34f
            AssistantState.THINKING -> 0.85f
            AssistantState.SPEAKING -> 0.45f
        }
        val rotSpeedX = when (targetState) {
            AssistantState.THINKING -> 0.48f
            else -> 0.12f
        }
        val ry = time * rotSpeedY
        val rx = time * rotSpeedX
        val cosY = cos(ry)
        val sinY = sin(ry)
        val cosX = cos(rx)
        val sinX = sin(rx)

        // Subtle breathing & mic/voice scale
        val breath = 1f + sin(time * 1.1f) * 0.025f
        val stateScale = when (targetState) {
            AssistantState.IDLE -> 0.94f * breath
            AssistantState.LISTENING -> 0.98f + smoothAudio * 0.17f
            AssistantState.THINKING -> 1.04f + sin(time * 2.1f) * 0.02f
            AssistantState.SPEAKING -> 1.00f + smoothAudio * 0.14f
        }
        val radius = baseRadius * stateScale

        // Morph blend toward torus knot (1.0 in THINKING, 0.0 otherwise)
        val knotFrom = if (fromState == AssistantState.THINKING) 1f else 0f
        val knotTo = if (targetState == AssistantState.THINKING) 1f else 0f
        val knotBlend = knotFrom + (knotTo - knotFrom) * m

        // Horizontal band squash envelope for Listening -> Thinking transition
        val bandSquash = if (listenToThinkSquash && morphProgress < 0.75f) {
            val u = (morphProgress / 0.75f).coerceIn(0f, 1f)
            sin(u * PI).toFloat()
        } else 0f

        val grainAmp = if (targetState == AssistantState.LISTENING) {
            0.03f + smoothAudio * 0.14f
        } else 0.008f

        val liquidAmp = if (targetState == AssistantState.SPEAKING) {
            0.025f + smoothAudio * 0.16f
        } else 0f

        var dimIdx = 0
        var midIdx = 0
        var hotIdx = 0

        val isIdle = targetState == AssistantState.IDLE && morphProgress >= 0.8f
        val isSpeaking = targetState == AssistantState.SPEAKING

        for (i in 0 until activeCount) {
            val bX = sx[i]
            val bY = sy[i]
            val bZ = sz[i]

            // Blend sphere <-> 3D torus knot ribbons
            var x = bX + (kx[i] - bX) * knotBlend
            var y = bY + (ky[i] - bY) * knotBlend
            var z = bZ + (kz[i] - bZ) * knotBlend

            // Listening -> Thinking horizontal band squash
            if (bandSquash > 0.01f) {
                val targetBandY = ((bandIndex[i] - 3) / 3.4f)
                y = y * (1f - bandSquash * 0.72f) + targetBandY * (bandSquash * 0.72f)
                val flare = 1f + bandSquash * 0.28f
                x *= flare
                z *= flare
            }

            // Listening grain & fuzzy edge
            if (grainAmp > 0.01f) {
                val jitter = sin(time * 9.5f + seed[i]) * grainAmp
                val factor = 1f + jitter
                x *= factor
                y *= factor
                z *= factor
            }

            // Speaking liquid surface wobble & bulge
            if (liquidAmp > 0.005f) {
                val wave = sin(bY * 5.2f - time * 8.0f + seed[i] * 0.4f) *
                    cos(bX * 4.4f + time * 6.0f)
                val factor = 1f + wave * liquidAmp
                x *= factor
                y *= factor
                z *= factor
            }

            // Rotate 3D (Y then X)
            val rx1 = x * cosY - z * sinY
            val rz1 = x * sinY + z * cosY
            val ry2 = y * cosX - rz1 * sinX
            val rz2 = y * sinX + rz1 * cosX

            // Perspective projection
            val depth = 2.85f + rz2
            val persp = 2.85f / depth
            val px = cx + rx1 * radius * persp
            val py = cy + ry2 * radius * persp

            // Rim brightness: brighter at outer silhouette
            val radialSq = (rx1 * rx1 + ry2 * ry2).coerceAtMost(1.3f)
            val rim = exp(-(1f - radialSq) * (1f - radialSq) * (if (isSpeaking) 4.2f else 2.2f))
            val frontBias = ((rz2 + 1f) * 0.5f).coerceIn(0f, 1f)
            val brightness = (frontBias * 0.52f + rim * 0.75f).coerceIn(0f, 1f)

            // Cull very dim back particles slightly in idle for calm aesthetic
            if (isIdle && rz2 < -0.55f && (i and 1) == 0) continue

            when {
                brightness > 0.72f -> {
                    bucketHot[hotIdx++] = px
                    bucketHot[hotIdx++] = py
                }
                brightness > 0.36f -> {
                    bucketMid[midIdx++] = px
                    bucketMid[midIdx++] = py
                }
                else -> {
                    bucketDim[dimIdx++] = px
                    bucketDim[dimIdx++] = py
                }
            }
        }

        val r = curR.toInt().coerceIn(0, 255)
        val g = curG.toInt().coerceIn(0, 255)
        val b = curB.toInt().coerceIn(0, 255)
        val dimAlpha = if (isIdle) 42 else 78
        val midAlpha = if (isIdle) 82 else 148
        val hotAlpha = if (isIdle) 138 else (if (isSpeaking) 248 else 225)

        // Brighten hot core toward white for additive sparkle
        val hr = (r + (255 - r) * 0.45f).toInt().coerceIn(0, 255)
        val hg = (g + (255 - g) * 0.45f).toInt().coerceIn(0, 255)
        val hb = (b + (255 - b) * 0.45f).toInt().coerceIn(0, 255)

        paintDim.color = android.graphics.Color.argb(dimAlpha, r, g, b)
        paintMid.color = android.graphics.Color.argb(midAlpha, r, g, b)
        paintHot.color = android.graphics.Color.argb(hotAlpha, hr, hg, hb)

        if (dimIdx > 0) canvas.drawPoints(bucketDim, 0, dimIdx, paintDim)
        if (midIdx > 0) canvas.drawPoints(bucketMid, 0, midIdx, paintMid)
        if (hotIdx > 0) canvas.drawPoints(bucketHot, 0, hotIdx, paintHot)

        // Speaking dripping dots flowing downward toward captions
        val dripAlpha = if (targetState == AssistantState.SPEAKING) {
            ((120 + smoothAudio * 120) * morphProgress).toInt().coerceIn(0, 240)
        } else 0
        if (dripAlpha > 8) {
            var dIdx = 0
            for (d in 0 until DRIP_COUNT) {
                val p = dripY[d] / 1.35f
                val sway = sin(time * 3.0f + dripPhase[d]) * 0.08f * p
                val xLocal = (dripX[d] * (1f - p * 0.65f)) + sway
                val px = cx + xLocal * radius * 0.92f
                val py = cy + radius * (0.72f + p * 0.62f)
                dripPoints[dIdx++] = px
                dripPoints[dIdx++] = py
            }
            paintDrip.color = android.graphics.Color.argb(dripAlpha, hr, hg, hb)
            canvas.drawPoints(dripPoints, 0, dIdx, paintDrip)
        }
    }

    private fun stateColor(state: AssistantState): Triple<Float, Float, Float> = when (state) {
        AssistantState.IDLE -> Triple(156f, 146f, 214f)      // Dim lavender-white
        AssistantState.LISTENING -> Triple(255f, 181f, 71f)  // Amber #FFB547
        AssistantState.THINKING -> Triple(167f, 139f, 250f)  // Violet #A78BFA
        AssistantState.SPEAKING -> Triple(244f, 114f, 182f)  // Pink #F472B6
    }

    private fun easeInOutCubic(t: Float): Float =
        if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f
}
