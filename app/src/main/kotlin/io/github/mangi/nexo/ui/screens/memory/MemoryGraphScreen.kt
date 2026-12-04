package io.github.mangi.nexo.ui.screens.memory

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.application.memory.MemoryGraphReads
import io.github.mangi.nexo.application.memory.MemorySkillSuggestion
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.components.MiuixBackButton
import io.github.mangi.nexo.ui.components.NexoChoiceChip
import io.github.mangi.nexo.ui.components.NexoCompactAction
import io.github.mangi.nexo.ui.components.NexoGlassIconButton
import io.github.mangi.nexo.ui.components.NexoIconButton
import io.github.mangi.nexo.ui.components.nexoControlSurface
import io.github.mangi.nexo.ui.components.nexoGlassSurface
import io.github.mangi.nexo.ui.components.smoothShape
import io.github.mangi.nexo.ui.navigation.EntryBackHandler
import io.github.zhh_lgtm.nexo.memory.MemoryDomain
import io.github.zhh_lgtm.nexo.memory.MemoryGraphEdge
import io.github.zhh_lgtm.nexo.memory.MemoryGraphNode
import io.github.zhh_lgtm.nexo.memory.MemoryGraphNodeKind
import io.github.zhh_lgtm.nexo.memory.MemoryGraphSnapshot
import io.github.zhh_lgtm.nexo.memory.MemoryTier
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

private enum class GraphFilter(val label: String, val dotColor: Color?) {
    ALL("全部", null),
    CORE("核心", Color(0xFFF59E0B)),
    PROJECT("项目", Color(0xFF60A5FA)),
    KNOWLEDGE("知识", Color(0xFF34D399)),
    EXPERIENCE("经验", Color(0xFFA78BFA)),
    CROSS("跨项目", Color(0xFF2DD4BF)),
}

private data class GraphNeighborChip(
    val node: MemoryGraphNode,
    val relation: String,
    val crossScope: Boolean,
)

private data class LabelBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun intersects(other: LabelBox, pad: Float = 4f): Boolean =
        left - pad < other.right && right + pad > other.left &&
            top - pad < other.bottom && bottom + pad > other.top
}

private data class MeasuredGraphText(
    val nodeNormal: Map<String, TextLayoutResult>,
    val nodeSelected: Map<String, TextLayoutResult>,
    val edgeRelations: Map<String, TextLayoutResult>,
)

/**
 * Dedicated camera & live elastic physics state read strictly inside Canvas draw + gesture loop.
 * Never triggers composable recomposition during 120fps pan, pinch-zoom, or node dragging.
 */
@Stable
private class ObsidianGraphSimulation {
    var zoom by mutableFloatStateOf(1.0f)
    var panX by mutableFloatStateOf(0f)
    var panY by mutableFloatStateOf(0f)
    var physicsTick by mutableIntStateOf(0)

    // Animated target glides & fling velocities
    var flingVx = 0f
    var flingVy = 0f
    var hasTarget = false
    var targetZoom = 1.0f
    var targetPanX = 0f
    var targetPanY = 0f

    // Live node physics buffers in normalized graph space
    var nodeIds: List<String> = emptyList()
    var indexById: Map<String, Int> = emptyMap()
    var px = FloatArray(0)
    var py = FloatArray(0)
    var baseX = FloatArray(0)
    var baseY = FloatArray(0)
    var vx = FloatArray(0)
    var vy = FloatArray(0)
    var edgeU = IntArray(0)
    var edgeV = IntArray(0)
    var edgeWeight = FloatArray(0)
    var draggedIndex = -1

    var active by mutableStateOf(false)

    fun syncGraph(nodes: List<MemoryGraphNode>, edges: List<MemoryGraphEdge>, basePositions: Map<String, Pair<Float, Float>>) {
        val oldIndex = indexById
        val oldPx = px
        val oldPy = py
        val n = nodes.size
        val nextIds = ArrayList<String>(n)
        val nextMap = HashMap<String, Int>(n * 2)
        val nx = FloatArray(n)
        val ny = FloatArray(n)
        val nbx = FloatArray(n)
        val nby = FloatArray(n)
        for (i in 0 until n) {
            val id = nodes[i].id
            nextIds.add(id)
            nextMap[id] = i
            val base = basePositions[id] ?: (0f to 0f)
            nbx[i] = base.first
            nby[i] = base.second
            val prev = oldIndex[id]
            if (prev != null && prev < oldPx.size) {
                nx[i] = oldPx[prev]
                ny[i] = oldPy[prev]
            } else {
                nx[i] = base.first
                ny[i] = base.second
            }
        }
        val validEdges = ArrayList<Triple<Int, Int, Float>>(edges.size)
        for (e in edges) {
            val u = nextMap[e.sourceId] ?: continue
            val v = nextMap[e.targetId] ?: continue
            if (u != v) validEdges.add(Triple(u, v, e.weight.toFloat().coerceIn(0.4f, 1.8f)))
        }
        nodeIds = nextIds
        indexById = nextMap
        px = nx
        py = ny
        baseX = nbx
        baseY = nby
        vx = FloatArray(n)
        vy = FloatArray(n)
        edgeU = IntArray(validEdges.size) { validEdges[it].first }
        edgeV = IntArray(validEdges.size) { validEdges[it].second }
        edgeWeight = FloatArray(validEdges.size) { validEdges[it].third }
        draggedIndex = -1
        physicsTick++
    }

    fun resetPositions() {
        for (i in px.indices) {
            px[i] = baseX[i]
            py[i] = baseY[i]
            vx[i] = 0f
            vy[i] = 0f
        }
        physicsTick++
    }

    fun stopMotion() {
        flingVx = 0f
        flingVy = 0f
        hasTarget = false
    }

    fun glideTo(zoomTo: Float, panXTo: Float, panYTo: Float) {
        flingVx = 0f
        flingVy = 0f
        targetZoom = zoomTo.coerceIn(0.28f, 4.2f)
        targetPanX = panXTo
        targetPanY = panYTo
        hasTarget = true
        active = true
    }

    fun wakePhysics() {
        active = true
    }

    fun step(dtSec: Float, elasticEnabled: Boolean): Boolean {
        var keepRunning = false

        // 1. Inertial fling pan
        if (abs(flingVx) > 8f || abs(flingVy) > 8f) {
            panX += flingVx * dtSec
            panY += flingVy * dtSec
            val decay = exp(-5.8f * dtSec)
            flingVx *= decay
            flingVy *= decay
            keepRunning = true
        } else {
            flingVx = 0f
            flingVy = 0f
        }

        // 2. Smooth animated camera glide (tap focus / reset fit)
        if (hasTarget) {
            val factor = 1f - exp(-11f * dtSec)
            zoom += (targetZoom - zoom) * factor
            panX += (targetPanX - panX) * factor
            panY += (targetPanY - panY) * factor
            if (abs(targetZoom - zoom) < 0.002f && abs(targetPanX - panX) < 0.5f && abs(targetPanY - panY) < 0.5f) {
                zoom = targetZoom
                panX = targetPanX
                panY = targetPanY
                hasTarget = false
            } else {
                keepRunning = true
            }
        }

        // 3. Real-time Obsidian damped elastic neighbor simulation
        val n = px.size
        if (elasticEnabled && n > 1) {
            var maxSpeedSq = 0f
            // Spring back gently toward layout anchor + follow connected edges when dragged
            for (i in 0 until n) {
                if (i == draggedIndex) {
                    vx[i] = 0f
                    vy[i] = 0f
                    continue
                }
                val ax = (baseX[i] - px[i]) * 2.2f
                val ay = (baseY[i] - py[i]) * 2.2f
                vx[i] = (vx[i] + ax * dtSec)
                vy[i] = (vy[i] + ay * dtSec)
            }
            for (e in edgeU.indices) {
                val u = edgeU[e]
                val v = edgeV[e]
                val dx = px[v] - px[u]
                val dy = py[v] - py[u]
                val bx = baseX[v] - baseX[u]
                val by = baseY[v] - baseY[u]
                val targetDist = sqrt(bx * bx + by * by).coerceAtLeast(0.08f)
                val dist = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-4f)
                val stretch = (dist - targetDist) * 5.2f * edgeWeight[e]
                val fx = (dx / dist) * stretch * dtSec
                val fy = (dy / dist) * stretch * dtSec
                if (u != draggedIndex) {
                    vx[u] += fx; vy[u] += fy
                }
                if (v != draggedIndex) {
                    vx[v] -= fx; vy[v] -= fy
                }
            }
            val damping = exp(-8.5f * dtSec)
            for (i in 0 until n) {
                if (i == draggedIndex) continue
                vx[i] *= damping
                vy[i] *= damping
                px[i] += vx[i] * dtSec
                py[i] += vy[i] * dtSec
                val s = vx[i] * vx[i] + vy[i] * vy[i]
                if (s > maxSpeedSq) maxSpeedSq = s
            }
            if (draggedIndex >= 0 || maxSpeedSq > 0.00012f) {
                physicsTick++
                keepRunning = true
            }
        }
        return keepRunning
    }
}

/**
 * Obsidian-grade 120fps interactive relationship graph for Nexo Memory 2.0.
 * Uses a zero-recomposition viewport + damped spring physics + cached text layout + label de-collision.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryGraphScreen(
    names: Map<String, String>,
    onBack: () -> Unit,
    onOpenEntry: (String) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.background.luminance() < 0.5f
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val textMeasurer = rememberTextMeasurer()

    var snapshot by remember { mutableStateOf<MemoryGraphSnapshot?>(null) }
    var skillSuggestions by remember { mutableStateOf<List<MemorySkillSuggestion>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var rebuilding by remember { mutableStateOf(false) }

    var filter by rememberSaveable { mutableStateOf(GraphFilter.ALL) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showLabels by rememberSaveable { mutableStateOf(true) }
    var localOnly by rememberSaveable { mutableStateOf(false) }
    var hopDepth by rememberSaveable { mutableIntStateOf(1) }
    var elasticPhysics by rememberSaveable { mutableStateOf(true) }
    var showSettingsBar by rememberSaveable { mutableStateOf(false) }
    var selectedNodeId by rememberSaveable { mutableStateOf<String?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val sim = remember { ObsidianGraphSimulation() }

    LaunchedEffect(context, names) {
        loading = true
        runCatching {
            val graph = MemoryGraphReads.loadGraph(context, names)
            val suggestions = MemoryGraphReads.loadSkillSuggestions(context)
            snapshot = graph
            skillSuggestions = suggestions
        }
        loading = false
    }

    EntryBackHandler {
        when {
            showSettingsBar -> showSettingsBar = false
            selectedNodeId != null -> {
                selectedNodeId = null
                localOnly = false
            }
            searchOpen -> {
                searchOpen = false
                searchQuery = ""
            }
            else -> onBack()
        }
    }

    val rawGraph = snapshot ?: MemoryGraphSnapshot(emptyList(), emptyList(), emptyMap())

    // Filtered subgraph + optional 1/2-hop neighborhood focus
    val filteredGraph = remember(rawGraph, filter, searchQuery, selectedNodeId, localOnly, hopDepth) {
        val allNodesById = rawGraph.nodes.associateBy { it.id }
        val baseEdges = when (filter) {
            GraphFilter.CROSS -> rawGraph.edges.filter { it.crossScope }
            else -> rawGraph.edges
        }
        val baseSeedIds = when (filter) {
            GraphFilter.ALL -> rawGraph.nodes.map { it.id }.toSet()
            GraphFilter.CORE -> rawGraph.nodes.filter {
                it.tier == MemoryTier.L0_CORE || it.domain == MemoryDomain.USER
            }.map { it.id }.toSet()
            GraphFilter.PROJECT -> rawGraph.nodes.filter {
                it.kind == MemoryGraphNodeKind.PROJECT || it.domain == MemoryDomain.PROJECT || it.scope.startsWith("project:")
            }.map { it.id }.toSet()
            GraphFilter.KNOWLEDGE -> rawGraph.nodes.filter {
                it.kind == MemoryGraphNodeKind.ENTITY || it.domain == MemoryDomain.KNOWLEDGE
            }.map { it.id }.toSet()
            GraphFilter.EXPERIENCE -> rawGraph.nodes.filter {
                it.domain == MemoryDomain.EXPERIENCE
            }.map { it.id }.toSet()
            GraphFilter.CROSS -> baseEdges.flatMap { listOf(it.sourceId, it.targetId) }.toSet()
        }.let { seeded ->
            if (filter == GraphFilter.ALL || filter == GraphFilter.CROSS) seeded
            else {
                val expanded = seeded.toMutableSet()
                rawGraph.edges.forEach { edge ->
                    if (edge.sourceId in seeded || edge.targetId in seeded) {
                        expanded += edge.sourceId
                        expanded += edge.targetId
                    }
                }
                expanded
            }
        }

        val queryTrimmed = searchQuery.trim().lowercase()
        val afterSearchIds = if (queryTrimmed.isEmpty()) baseSeedIds else {
            val matched = rawGraph.nodes.filter { node ->
                node.id in baseSeedIds && (
                    node.label.lowercase().contains(queryTrimmed) ||
                        node.summary.lowercase().contains(queryTrimmed)
                    )
            }.map { it.id }.toSet()
            val expanded = matched.toMutableSet()
            baseEdges.forEach { edge ->
                if (edge.sourceId in matched || edge.targetId in matched) {
                    expanded += edge.sourceId
                    expanded += edge.targetId
                }
            }
            expanded
        }

        val finalIds = if (localOnly && selectedNodeId != null && allNodesById.containsKey(selectedNodeId)) {
            collectNeighborhood(selectedNodeId!!, baseEdges, depth = hopDepth)
        } else {
            afterSearchIds
        }

        val visibleNodes = rawGraph.nodes
            .filter { it.id in finalIds }
            .sortedWith(compareBy<MemoryGraphNode> { it.degree }.thenBy { it.importance })
        val visibleEdges = baseEdges.filter { it.sourceId in finalIds && it.targetId in finalIds }
        Triple(visibleNodes, visibleEdges, allNodesById)
    }

    val visibleNodes = filteredGraph.first
    val visibleEdges = filteredGraph.second
    val allNodesById = filteredGraph.third

    LaunchedEffect(visibleNodes, visibleEdges, rawGraph.positions) {
        sim.syncGraph(visibleNodes, visibleEdges, rawGraph.positions)
    }

    // 120fps physics & momentum frame loop — automatically sleeps at 0% CPU when settled
    LaunchedEffect(sim.active, elasticPhysics) {
        if (!sim.active) return@LaunchedEffect
        var lastNs = withFrameNanos { it }
        while (sim.active) {
            withFrameNanos { nowNs ->
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.034f)
                lastNs = nowNs
                if (!sim.step(dt, elasticPhysics)) {
                    sim.active = false
                }
            }
        }
    }

    val spotlightSet = remember(selectedNodeId, visibleEdges, hopDepth) {
        selectedNodeId?.let { id -> collectNeighborhood(id, visibleEdges, depth = hopDepth) }
    }
    val spotlightStrength by animateFloatAsState(
        targetValue = if (spotlightSet != null) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "spotlight",
    )

    val selectedNode = selectedNodeId?.let { allNodesById[it] }
    val selectedNeighbors = remember(selectedNodeId, rawGraph.edges, allNodesById) {
        val id = selectedNodeId ?: return@remember emptyList()
        rawGraph.edges.mapNotNull { edge ->
            when {
                edge.sourceId == id -> allNodesById[edge.targetId]?.let { GraphNeighborChip(it, edge.relation, edge.crossScope) }
                edge.targetId == id -> allNodesById[edge.sourceId]?.let { GraphNeighborChip(it, edge.relation, edge.crossScope) }
                else -> null
            }
        }.distinctBy { it.node.id }
    }

    fun baseScalePx(size: IntSize): Float = min(size.width, size.height) * 0.41f

    fun focusOnNode(nodeId: String) {
        selectedNodeId = nodeId
        val idx = sim.indexById[nodeId] ?: return
        if (canvasSize.width > 0 && canvasSize.height > 0) {
            val targetZ = sim.zoom.coerceAtLeast(1.32f)
            val baseR = baseScalePx(canvasSize)
            // Keep selected node nicely centered above bottom inspector sheet
            val yOffsetShift = -canvasSize.height * 0.08f
            sim.glideTo(
                zoomTo = targetZ,
                panXTo = -sim.px[idx] * baseR * targetZ,
                panYTo = -sim.py[idx] * baseR * targetZ + yOffsetShift,
            )
        }
    }

    fun fitToScreen() {
        val n = sim.px.size
        if (n == 0 || canvasSize.width == 0 || canvasSize.height == 0) {
            sim.glideTo(1f, 0f, 0f)
            return
        }
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until n) {
            if (sim.px[i] < minX) minX = sim.px[i]
            if (sim.px[i] > maxX) maxX = sim.px[i]
            if (sim.py[i] < minY) minY = sim.py[i]
            if (sim.py[i] > maxY) maxY = sim.py[i]
        }
        val cx = (minX + maxX) * 0.5f
        val cy = (minY + maxY) * 0.5f
        val span = maxOf(maxX - minX, maxY - minY, 0.35f)
        val fitZoom = (1.72f / span).coerceIn(0.65f, 1.85f)
        val baseR = baseScalePx(canvasSize)
        sim.glideTo(
            zoomTo = fitZoom,
            panXTo = -cx * baseR * fitZoom,
            panYTo = -cy * baseR * fitZoom,
        )
    }

    // Color system harmonized with Obsidian & Miuix
    val canvasBackground = if (isDark) Color(0xFF0A0D14) else Color(0xFFF5F7FB)
    val labelNormalColor = if (isDark) Color(0xFFB7C2D4) else Color(0xFF475569)
    val labelFocusColor = if (isDark) Color(0xFFF3F6FC) else Color(0xFF0F172A)
    val baseEdgeColor = if (isDark) Color(0xFF3A4458) else Color(0xFFCBD5E1)
    val crossEdgeColor = Color(0xFF2DD4BF)

    // Pre-measure ALL text layouts once when graph or theme changes (ZERO measurement inside onDraw)
    val measuredText = remember(visibleNodes, visibleEdges, isDark) {
        val normalMap = HashMap<String, TextLayoutResult>(visibleNodes.size)
        val selectedMap = HashMap<String, TextLayoutResult>(visibleNodes.size)
        for (node in visibleNodes) {
            val shortLabel = if (node.label.length > 14) node.label.take(13) + "…" else node.label
            normalMap[node.id] = textMeasurer.measure(
                text = shortLabel,
                style = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
            )
            selectedMap[node.id] = textMeasurer.measure(
                text = shortLabel,
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
            )
        }
        val relMap = HashMap<String, TextLayoutResult>()
        for (edge in visibleEdges) {
            val r = edge.relation.trim()
            if (r.isNotEmpty() && !relMap.containsKey(r)) {
                val shortRel = if (r.length > 10) r.take(9) + "…" else r
                relMap[r] = textMeasurer.measure(
                    text = shortRel,
                    style = TextStyle(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
                )
            }
        }
        MeasuredGraphText(normalMap, selectedMap, relMap)
    }

    val backgroundBrush = remember(canvasSize, isDark) {
        val w = canvasSize.width.toFloat().coerceAtLeast(1f)
        val h = canvasSize.height.toFloat().coerceAtLeast(1f)
        Brush.radialGradient(
            colors = if (isDark) listOf(Color(0xFF151E30), canvasBackground)
            else listOf(Color(0xFFFFFFFF), canvasBackground),
            center = Offset(w * 0.5f, h * 0.44f),
            radius = maxOf(w, h) * 0.72f,
        )
    }

    val latestNodes by rememberUpdatedState(visibleNodes)
    val latestOnSelectNode by rememberUpdatedState<(String?) -> Unit> { id ->
        if (id != null) {
            focusOnNode(id)
        } else {
            selectedNodeId = null
            localOnly = false
        }
    }
    val latestOnFit by rememberUpdatedState { fitToScreen() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasBackground),
    ) {
        if (visibleNodes.isNotEmpty()) {
            val reusablePlacedLabels = remember { ArrayList<LabelBox>(64) }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(Unit) {
                        var lastTapMs = 0L
                        var lastTapWasBg = false
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            sim.stopMotion()
                            val startPos = down.position
                            val downMs = System.currentTimeMillis()
                            val nodes = latestNodes
                            val baseR = min(size.width, size.height) * 0.41f
                            val cx = size.width * 0.5f + sim.panX
                            val cy = size.height * 0.5f + sim.panY

                            // Hit test top-most drawn nodes first
                            var hitIdx = -1
                            for (i in nodes.lastIndex downTo 0) {
                                if (i >= sim.px.size) continue
                                val sx = cx + sim.px[i] * baseR * sim.zoom
                                val sy = cy + sim.py[i] * baseR * sim.zoom
                                val r = (nodeRadiusPx(nodes[i], sim.zoom) + 22f).coerceAtLeast(32f)
                                if (hypot(startPos.x - sx, startPos.y - sy) <= r) {
                                    hitIdx = i
                                    break
                                }
                            }

                            var mode = 0 // 0=pending, 1=pan, 2=dragNode, 3=pinch
                            var lastCentroid = startPos
                            var lastMoveNs = System.nanoTime()
                            var vx = 0f
                            var vy = 0f

                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break

                                if (pressed.size >= 2) {
                                    if (mode != 3) {
                                        mode = 3
                                        sim.draggedIndex = -1
                                        lastCentroid = event.calculateCentroid(useCurrent = false)
                                    }
                                    val zoomChange = event.calculateZoom()
                                    val panDelta = event.calculatePan()
                                    val centroid = event.calculateCentroid(useCurrent = true)
                                    val oldZ = sim.zoom
                                    val newZ = (oldZ * zoomChange).coerceIn(0.25f, 4.5f)
                                    val scx = size.width * 0.5f
                                    val scy = size.height * 0.5f
                                    val ratio = newZ / oldZ
                                    sim.panX = (sim.panX + scx - centroid.x) * ratio - (scx - centroid.x) + panDelta.x
                                    sim.panY = (sim.panY + scy - centroid.y) * ratio - (scy - centroid.y) + panDelta.y
                                    sim.zoom = newZ
                                    lastCentroid = centroid
                                    vx = 0f; vy = 0f
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                } else {
                                    val ch = pressed.first()
                                    val delta = ch.position - ch.previousPosition
                                    val totalDist = hypot(ch.position.x - startPos.x, ch.position.y - startPos.y)
                                    if (mode == 0 && totalDist > viewConfiguration.touchSlop) {
                                        mode = if (hitIdx >= 0) 2 else 1
                                        if (mode == 2) {
                                            sim.draggedIndex = hitIdx
                                            selectedNodeId = nodes[hitIdx].id
                                            sim.wakePhysics()
                                        }
                                    }
                                    when (mode) {
                                        1 -> {
                                            sim.panX += delta.x
                                            sim.panY += delta.y
                                            val nowNs = System.nanoTime()
                                            val dt = ((nowNs - lastMoveNs) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                                            lastMoveNs = nowNs
                                            vx = vx * 0.45f + (delta.x / dt) * 0.55f
                                            vy = vy * 0.45f + (delta.y / dt) * 0.55f
                                            if (ch.positionChanged()) ch.consume()
                                        }
                                        2 -> {
                                            val idx = sim.draggedIndex
                                            if (idx in sim.px.indices) {
                                                val scaleDiv = (baseR * sim.zoom).coerceAtLeast(1f)
                                                sim.px[idx] += delta.x / scaleDiv
                                                sim.py[idx] += delta.y / scaleDiv
                                                sim.physicsTick++
                                                sim.wakePhysics()
                                            }
                                            if (ch.positionChanged()) ch.consume()
                                        }
                                    }
                                }
                            } while (true)

                            sim.draggedIndex = -1
                            if (mode == 2) {
                                sim.wakePhysics()
                            } else if (mode == 1) {
                                val speed = hypot(vx, vy)
                                if (speed > 180f) {
                                    sim.flingVx = vx.coerceIn(-4800f, 4800f)
                                    sim.flingVy = vy.coerceIn(-4800f, 4800f)
                                    sim.active = true
                                }
                            } else if (mode == 0) {
                                if (hitIdx >= 0 && hitIdx < nodes.size) {
                                    latestOnSelectNode(nodes[hitIdx].id)
                                    lastTapWasBg = false
                                } else {
                                    if (lastTapWasBg && (downMs - lastTapMs) < 300L) {
                                        latestOnFit()
                                        lastTapWasBg = false
                                    } else {
                                        latestOnSelectNode(null)
                                        lastTapWasBg = true
                                        lastTapMs = downMs
                                    }
                                }
                            }
                        }
                    },
            ) {
                // Subscribe cleanly only to simulation viewport + tick inside DrawScope (0 recompositions!)
                @Suppress("UNUSED_VARIABLE")
                val tickObserver = sim.physicsTick
                val curZoom = sim.zoom
                val curPanX = sim.panX
                val curPanY = sim.panY

                drawRect(brush = backgroundBrush)

                val n = min(visibleNodes.size, sim.px.size)
                if (n == 0) return@Canvas
                val baseR = min(size.width, size.height) * 0.41f
                val cx = size.width * 0.5f + curPanX
                val cy = size.height * 0.5f + curPanY
                val focusDimAlpha = 1f - 0.85f * spotlightStrength

                // 1. Draw all edges smoothly with straight hardware-accelerated AA lines
                for (edge in visibleEdges) {
                    val u = sim.indexById[edge.sourceId] ?: continue
                    val v = sim.indexById[edge.targetId] ?: continue
                    if (u >= n || v >= n) continue
                    val sx = cx + sim.px[u] * baseR * curZoom
                    val sy = cy + sim.py[u] * baseR * curZoom
                    val ex = cx + sim.px[v] * baseR * curZoom
                    val ey = cy + sim.py[v] * baseR * curZoom

                    // Frustum cull completely off-screen edges
                    if ((sx < -60f && ex < -60f) || (sx > size.width + 60f && ex > size.width + 60f) ||
                        (sy < -60f && ey < -60f) || (sy > size.height + 60f && ey > size.height + 60f)
                    ) continue

                    val touchesSelected = selectedNodeId != null &&
                        (edge.sourceId == selectedNodeId || edge.targetId == selectedNodeId)
                    val inSpotlight = spotlightSet == null ||
                        (edge.sourceId in spotlightSet && edge.targetId in spotlightSet)

                    val edgeColor = when {
                        touchesSelected -> if (edge.crossScope) crossEdgeColor else scheme.primary
                        edge.crossScope -> crossEdgeColor
                        else -> baseEdgeColor
                    }
                    val alpha = when {
                        touchesSelected -> 0.90f
                        spotlightSet != null && !inSpotlight -> 0.08f
                        spotlightSet != null -> 0.50f
                        edge.crossScope -> 0.72f
                        else -> 0.48f
                    }
                    if (touchesSelected) {
                        drawLine(
                            color = edgeColor.copy(alpha = 0.16f),
                            start = Offset(sx, sy),
                            end = Offset(ex, ey),
                            strokeWidth = 7.5f,
                            cap = StrokeCap.Round,
                        )
                    }
                    drawLine(
                        color = edgeColor.copy(alpha = alpha),
                        start = Offset(sx, sy),
                        end = Offset(ex, ey),
                        strokeWidth = if (touchesSelected) 2.2f else if (edge.crossScope) 1.7f else 1.25f,
                        cap = StrokeCap.Round,
                    )

                    if (touchesSelected && showLabels && curZoom >= 0.75f) {
                        val relLayout = measuredText.edgeRelations[edge.relation]
                        if (relLayout != null) {
                            val mx = (sx + ex) * 0.5f - relLayout.size.width * 0.5f
                            val my = (sy + ey) * 0.5f - relLayout.size.height * 0.5f
                            if (mx in 8f..(size.width - relLayout.size.width - 8f) &&
                                my in 8f..(size.height - relLayout.size.height - 8f)
                            ) {
                                drawRoundRect(
                                    color = canvasBackground.copy(alpha = 0.88f),
                                    topLeft = Offset(mx - 5f, my - 2f),
                                    size = Size(relLayout.size.width + 10f, relLayout.size.height + 4f),
                                    cornerRadius = CornerRadius(6f, 6f),
                                )
                                drawText(relLayout, color = edgeColor, topLeft = Offset(mx, my))
                            }
                        }
                    }
                }

                // 2. Draw all nodes with Obsidian cutout rim + subtle ambient halo
                for (i in 0 until n) {
                    val node = visibleNodes[i]
                    val nx = cx + sim.px[i] * baseR * curZoom
                    val ny = cy + sim.py[i] * baseR * curZoom
                    val radius = nodeRadiusPx(node, curZoom) * if (node.id == selectedNodeId) 1.26f else 1f
                    if (nx + radius * 3f < 0f || nx - radius * 3f > size.width ||
                        ny + radius * 3f < 0f || ny - radius * 3f > size.height
                    ) continue

                    val isSelected = node.id == selectedNodeId
                    val isSpotlight = spotlightSet == null || node.id in spotlightSet
                    val baseColor = nodeColor(node, scheme.primary)
                    val nodeAlpha = if (isSpotlight) 1f else focusDimAlpha
                    val center = Offset(nx, ny)

                    if (isSelected || (isSpotlight && (node.kind == MemoryGraphNodeKind.PROJECT || node.degree >= 4))) {
                        drawCircle(
                            color = baseColor.copy(alpha = if (isSelected) 0.14f else 0.08f),
                            radius = radius * if (isSelected) 2.35f else 1.8f,
                            center = center,
                        )
                        drawCircle(
                            color = baseColor.copy(alpha = if (isSelected) 0.24f else 0.14f),
                            radius = radius * if (isSelected) 1.60f else 1.35f,
                            center = center,
                        )
                    }

                    // Subtle dark/light Obsidian cutout ring separating edges from node dot
                    drawCircle(
                        color = canvasBackground.copy(alpha = nodeAlpha * 0.92f),
                        radius = radius + 2.4f,
                        center = center,
                    )

                    if (node.kind == MemoryGraphNodeKind.PROJECT) {
                        drawCircle(
                            color = baseColor.copy(alpha = nodeAlpha * 0.45f),
                            radius = radius + 4.5f,
                            center = center,
                            style = Stroke(width = 1.6f),
                        )
                    }

                    drawCircle(
                        color = baseColor.copy(alpha = nodeAlpha),
                        radius = radius,
                        center = center,
                    )

                    if (isSelected) {
                        drawCircle(
                            color = Color.White.copy(alpha = 0.92f),
                            radius = radius + 1.5f,
                            center = center,
                            style = Stroke(width = 2.0f),
                        )
                    }
                }

                // 3. Draw de-collided labels cleanly in priority order (Selected -> Spotlight -> Hubs -> High Degree)
                if (showLabels) {
                    reusablePlacedLabels.clear()
                    // Pass A: selected & spotlighted nodes
                    // Pass B: project hubs & high-degree nodes -> remaining nodes when zoomed in
                    for (pass in 0..2) {
                        for (i in n - 1 downTo 0) {
                            val node = visibleNodes[i]
                            val isSelected = node.id == selectedNodeId
                            val isSpotlight = spotlightSet != null && node.id in spotlightSet
                            val isHub = node.kind == MemoryGraphNodeKind.PROJECT || node.degree >= 3
                            val matchesPass = when (pass) {
                                0 -> isSelected || isSpotlight
                                1 -> !isSelected && !isSpotlight && isHub && (spotlightSet == null || curZoom >= 1.0f)
                                else -> !isSelected && !isSpotlight && !isHub && spotlightSet == null &&
                                    (curZoom >= 0.92f || (curZoom >= 0.65f && node.degree >= 2))
                            }
                            if (!matchesPass) continue

                            val nx = cx + sim.px[i] * baseR * curZoom
                            val ny = cy + sim.py[i] * baseR * curZoom
                            val radius = nodeRadiusPx(node, curZoom) * if (isSelected) 1.26f else 1f
                            val layout = (if (isSelected) measuredText.nodeSelected[node.id] else measuredText.nodeNormal[node.id])
                                ?: continue
                            val lw = layout.size.width.toFloat()
                            val lh = layout.size.height.toFloat()
                            val lx = nx - lw * 0.5f
                            val ly = ny + radius + 5f
                            if (lx < 4f || ly < 4f || lx + lw > size.width - 4f || ly + lh > size.height - 4f) continue

                            val box = LabelBox(lx, ly, lx + lw, ly + lh)
                            if (!isSelected && reusablePlacedLabels.any { it.intersects(box) }) continue
                            reusablePlacedLabels.add(box)

                            val textColor = when {
                                isSelected || isSpotlight -> labelFocusColor
                                spotlightSet != null -> labelNormalColor.copy(alpha = 0.25f)
                                else -> labelNormalColor
                            }
                            drawText(layout, color = textColor, topLeft = Offset(lx, ly))
                        }
                    }
                }
            }
        } else if (!loading) {
            // Minimal Obsidian Empty State
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .clip(smoothShape(24.dp))
                        .then(
                            if (glass) Modifier.nexoGlassSurface(24.dp)
                            else Modifier.nexoControlSurface(24.dp),
                        )
                        .padding(horizontal = 24.dp, vertical = 22.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = if (filter == GraphFilter.ALL && searchQuery.isBlank()) "图谱正在等待第一条记忆"
                        else "当前筛选下暂无关联节点",
                        style = MiuixTheme.textStyles.title3,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "对话中沉淀偏好、项目结论或因果链路（如 A -> B -> C）后，会自动生成可交互的知识星座。",
                        style = MiuixTheme.textStyles.footnote1,
                        color = scheme.onSurfaceVariantSummary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (filter != GraphFilter.ALL || searchQuery.isNotBlank()) {
                            NexoCompactAction(
                                text = "显示全部",
                                onClick = { filter = GraphFilter.ALL; searchQuery = ""; localOnly = false },
                            )
                        }
                        NexoCompactAction(
                            text = if (rebuilding) "重建中…" else "重建索引",
                            enabled = !rebuilding,
                            onClick = {
                                rebuilding = true
                                scope.launch {
                                    runCatching { snapshot = MemoryGraphReads.rebuildGraph(context, names) }
                                    rebuilding = false
                                }
                            },
                        )
                    }
                }
            }
        }

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                InfiniteProgressIndicator(size = 28.dp)
            }
        }

        // Top Floating Obsidian HUD (Slim & Unobtrusive)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(smoothShape(22.dp))
                    .then(
                        if (glass) Modifier.nexoGlassSurface(22.dp)
                        else Modifier.background(scheme.surfaceContainer.copy(alpha = 0.88f)),
                    )
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiuixBackButton(onClick = onBack)
                if (searchOpen) {
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { next ->
                            searchQuery = next
                            val firstHit = rawGraph.nodes.firstOrNull {
                                next.isNotBlank() && it.label.lowercase().contains(next.trim().lowercase())
                            }
                            if (firstHit != null) focusOnNode(firstHit.id)
                        },
                        singleLine = true,
                        textStyle = MiuixTheme.textStyles.body1.copy(color = scheme.onSurface),
                        cursorBrush = SolidColor(scheme.primary),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (searchQuery.isEmpty()) {
                                    Text(
                                        "定位节点、实体或项目…",
                                        style = MiuixTheme.textStyles.body2,
                                        color = scheme.onSurfaceVariantSummary,
                                    )
                                }
                                inner()
                            }
                        },
                    )
                    GraphHudIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "关闭搜索",
                        glass = glass,
                        onClick = { searchOpen = false; searchQuery = "" },
                    )
                } else {
                    Row(
                        modifier = Modifier.weight(1f).padding(start = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "记忆关系图谱",
                            style = MiuixTheme.textStyles.title4,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            text = "${visibleNodes.size}·${visibleEdges.size}",
                            style = MiuixTheme.textStyles.footnote2,
                            color = scheme.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                    }
                    GraphHudIconButton(
                        icon = Icons.Rounded.Search,
                        contentDescription = "搜索图谱",
                        glass = glass,
                        onClick = { searchOpen = true },
                    )
                    GraphHudIconButton(
                        icon = Icons.Rounded.Tune,
                        contentDescription = "显示与物理设置",
                        glass = glass,
                        selected = showSettingsBar,
                        onClick = { showSettingsBar = !showSettingsBar },
                    )
                }
            }

            // Compact filter chips with embedded color dots (also serves cleanly as legend)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GraphFilter.entries.forEach { entry ->
                    val active = filter == entry
                    Row(
                        modifier = Modifier
                            .clip(smoothShape(14.dp))
                            .background(
                                if (active) scheme.primary.copy(alpha = 0.16f)
                                else scheme.surfaceContainer.copy(alpha = 0.78f),
                            )
                            .border(
                                width = 0.8.dp,
                                color = if (active) scheme.primary.copy(alpha = 0.55f)
                                else scheme.dividerLine.copy(alpha = 0.4f),
                                shape = smoothShape(14.dp),
                            )
                            .clickable { filter = entry }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (entry.dotColor != null) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(entry.dotColor))
                        }
                        Text(
                            text = entry.label,
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) scheme.primary else scheme.onSurface,
                        )
                    }
                }
            }

            // Expandable Obsidian display & physics control panel
            AnimatedVisibility(visible = showSettingsBar) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(smoothShape(18.dp))
                        .then(
                            if (glass) Modifier.nexoGlassSurface(18.dp)
                            else Modifier.background(scheme.surfaceContainer.copy(alpha = 0.94f)),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NexoChoiceChip(
                        text = if (showLabels) "显示标签" else "隐藏标签",
                        selected = showLabels,
                        onClick = { showLabels = !showLabels },
                    )
                    NexoChoiceChip(
                        text = if (elasticPhysics) "弹性力学: 开" else "弹性力学: 关",
                        selected = elasticPhysics,
                        onClick = { elasticPhysics = !elasticPhysics },
                    )
                    NexoChoiceChip(
                        text = "深度: ${hopDepth}跳",
                        selected = hopDepth == 2,
                        onClick = { hopDepth = if (hopDepth == 1) 2 else 1 },
                    )
                    NexoChoiceChip(
                        text = "仅 ${hopDepth} 跳局部",
                        selected = localOnly,
                        enabled = selectedNode != null,
                        onClick = { if (selectedNode != null) localOnly = !localOnly },
                    )
                    NexoCompactAction(
                        text = "复位布局",
                        icon = Icons.Rounded.AccountTree,
                        onClick = { sim.resetPositions(); fitToScreen() },
                    )
                    NexoCompactAction(
                        text = if (rebuilding) "整理中…" else "重建图谱索引",
                        icon = Icons.Rounded.Refresh,
                        enabled = !rebuilding,
                        onClick = {
                            rebuilding = true
                            scope.launch {
                                runCatching {
                                    snapshot = MemoryGraphReads.rebuildGraph(context, names)
                                    skillSuggestions = MemoryGraphReads.loadSkillSuggestions(context)
                                }
                                rebuilding = false
                            }
                        },
                    )
                }
            }
        }

        // Unobtrusive bottom-right micro dock (Fit to Screen / Skill tip) when no inspector sheet is blocking
        if (selectedNode == null && visibleNodes.isNotEmpty() && !loading) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(end = 14.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (skillSuggestions.isNotEmpty()) {
                    GraphPill("${skillSuggestions.size} 条经验可进化为 Skill", Color(0xFFA78BFA))
                }
                Row(
                    modifier = Modifier
                        .clip(smoothShape(16.dp))
                        .then(
                            if (glass) Modifier.nexoGlassSurface(16.dp)
                            else Modifier.background(scheme.surfaceContainer.copy(alpha = 0.88f)),
                        )
                        .border(0.8.dp, scheme.dividerLine.copy(alpha = 0.4f), smoothShape(16.dp))
                        .clickable { fitToScreen() }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountTree,
                        contentDescription = "适应视野",
                        tint = scheme.onSurface,
                        modifier = Modifier.size(16.dp),
                    )
                    Text("适应屏幕", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Sleek Floating Bottom Inspector Sheet (when a node is focused)
        AnimatedVisibility(
            visible = selectedNode != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut(),
        ) {
            selectedNode?.let { node ->
                val accent = nodeColor(node, scheme.primary)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(smoothShape(24.dp))
                        .then(
                            if (glass) Modifier.nexoGlassSurface(24.dp)
                            else Modifier.background(scheme.surfaceContainer.copy(alpha = 0.96f)),
                        )
                        .border(1.dp, accent.copy(alpha = 0.30f), smoothShape(24.dp))
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(accent),
                            )
                            Text(
                                text = node.label,
                                style = MiuixTheme.textStyles.title3,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        GraphHudIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = "取消选中",
                            glass = glass,
                            onClick = { selectedNodeId = null; localOnly = false },
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        GraphPill(nodeKindLabel(node), accent)
                        node.tier?.let { GraphPill(it.label, scheme.primary) }
                        node.domain?.let { GraphPill(it.label, scheme.onSurfaceVariantSummary) }
                        if (node.scope.isNotBlank()) {
                            GraphPill(memoryScopeName(node.scope, names), scheme.onSurfaceVariantSummary)
                        }
                        GraphPill("${node.degree} 个关联", scheme.onSurfaceVariantSummary)
                    }

                    if (node.summary.isNotBlank()) {
                        Text(
                            text = node.summary,
                            style = MiuixTheme.textStyles.body2,
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (selectedNeighbors.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            selectedNeighbors.take(12).forEach { neighbor ->
                                val chipAccent = nodeColor(neighbor.node, scheme.primary)
                                Row(
                                    modifier = Modifier
                                        .clip(smoothShape(14.dp))
                                        .background(chipAccent.copy(alpha = if (neighbor.crossScope) 0.16f else 0.10f))
                                        .border(
                                            width = 0.8.dp,
                                            color = chipAccent.copy(alpha = 0.35f),
                                            shape = smoothShape(14.dp),
                                        )
                                        .clickable { focusOnNode(neighbor.node.id) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(chipAccent))
                                    Text(
                                        text = "${neighbor.relation} · ${neighbor.node.label}",
                                        style = MiuixTheme.textStyles.footnote1,
                                        color = scheme.onSurface,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (node.entryId != null) {
                            NexoCompactAction(
                                text = "打开记忆详情",
                                icon = Icons.Rounded.AutoAwesome,
                                onClick = { onOpenEntry(node.entryId!!) },
                            )
                        }
                        NexoCompactAction(
                            text = if (localOnly) "回到全局图谱" else "仅看局部子图",
                            icon = Icons.Rounded.Hub,
                            onClick = { localOnly = !localOnly },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GraphPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(smoothShape(10.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text = text, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = color)
    }
}

@Composable
private fun GraphHudIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    glass: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    if (glass) {
        NexoGlassIconButton(onClick = onClick, selected = selected, size = 38.dp) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(19.dp))
        }
    } else {
        NexoIconButton(onClick = onClick, holdDownState = selected, minWidth = 38.dp, minHeight = 38.dp) {
            Icon(icon, contentDescription = contentDescription, modifier = Modifier.size(19.dp))
        }
    }
}

private fun nodeKindLabel(node: MemoryGraphNode): String = when (node.kind) {
    MemoryGraphNodeKind.PROJECT -> "项目枢纽"
    MemoryGraphNodeKind.ENTITY -> "知识实体"
    MemoryGraphNodeKind.MEMORY -> "记忆节点"
}

private fun nodeColor(node: MemoryGraphNode, primaryColor: Color): Color = when (node.kind) {
    MemoryGraphNodeKind.PROJECT -> Color(0xFF60A5FA)
    MemoryGraphNodeKind.ENTITY -> Color(0xFF34D399)
    MemoryGraphNodeKind.MEMORY -> when (node.domain) {
        MemoryDomain.USER -> Color(0xFFF59E0B)
        MemoryDomain.KNOWLEDGE -> Color(0xFF34D399)
        MemoryDomain.EXPERIENCE -> Color(0xFFA78BFA)
        MemoryDomain.PROJECT -> Color(0xFF60A5FA)
        MemoryDomain.EVENT, MemoryDomain.TASK -> Color(0xFFF472B6)
        null -> primaryColor
    }
}

private fun nodeRadiusPx(node: MemoryGraphNode, zoom: Float): Float {
    val base = when (node.kind) {
        MemoryGraphNodeKind.PROJECT -> 13.5f
        MemoryGraphNodeKind.ENTITY -> 8.5f + min(8, node.degree) * 1.15f
        MemoryGraphNodeKind.MEMORY -> 8.0f + (node.importance.toFloat() * 4.5f) + min(5, node.degree) * 0.7f
    }
    return (base * zoom.coerceIn(0.55f, 1.85f)).coerceIn(5.5f, 36f)
}

private fun collectNeighborhood(
    rootId: String,
    edges: List<MemoryGraphEdge>,
    depth: Int,
): Set<String> {
    val visited = linkedSetOf(rootId)
    var frontier = setOf(rootId)
    repeat(depth.coerceIn(1, 2)) {
        val next = linkedSetOf<String>()
        for (edge in edges) {
            if (edge.sourceId in frontier && visited.add(edge.targetId)) next += edge.targetId
            if (edge.targetId in frontier && visited.add(edge.sourceId)) next += edge.sourceId
        }
        frontier = next
        if (frontier.isEmpty()) return visited
    }
    return visited
}
