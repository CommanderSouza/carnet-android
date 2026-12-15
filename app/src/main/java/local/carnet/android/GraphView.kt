package local.carnet.android

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import local.carnet.core.Cloud
import local.carnet.core.Graph

/** The graph's display options and view, kept per vault as on the desktop. */
class GraphOptions(m: Map<String, Any?>) {
    var grouped by mutableStateOf(m["grouped"] as? Boolean ?: false)
    var clouds by mutableStateOf(m["clouds"] as? Boolean ?: true)
    var shade by mutableStateOf(m["shade"] as? Boolean ?: true)
    var tags by mutableStateOf(m["tags"] as? Boolean ?: true)
    var spacing by mutableFloatStateOf((m["spacing"] as? Number)?.toFloat() ?: 1f)
    var groupSpacing by mutableFloatStateOf((m["groupSpacing"] as? Number)?.toFloat() ?: 0.5f)
    var zoom by mutableFloatStateOf((m["zoom"] as? Number)?.toFloat() ?: 1f)
    var panX by mutableFloatStateOf((m["panX"] as? Number)?.toFloat() ?: 0f)
    var panY by mutableFloatStateOf((m["panY"] as? Number)?.toFloat() ?: 0f)
    var folder by mutableStateOf(m["folder"] as? String ?: "")

    fun save() = Hub.vputJson("graph", linkedMapOf(
        "grouped" to grouped, "clouds" to clouds, "shade" to shade, "tags" to tags, "spacing" to spacing.toDouble(),
        "groupSpacing" to groupSpacing.toDouble(), "zoom" to zoom.toDouble(), "panX" to panX.toDouble(), "panY" to panY.toDouble(), "folder" to folder,
    ))
}

/** Hues spread from the palette's tertiary, one per top-level folder. */
fun groupColors(base: Color, count: Int): List<Color> {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(base.toArgb(), hsv)
    return List(count) { g ->
        val h = (hsv[0] + 360f * g / count.coerceAtLeast(1)) % 360f
        Color(android.graphics.Color.HSVToColor(floatArrayOf(h, hsv[1].coerceAtLeast(0.35f), hsv[2].coerceAtLeast(0.6f))))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GraphView(onTag: (String) -> Unit) {
    val v = Hub.vault ?: return
    val o = remember(v) { GraphOptions(Hub.vjson("graph")) }
    val graph = remember(v, Hub.revision, o.folder, o.grouped, o.tags) {
        Graph(v, o.folder, o.grouped, o.tags) { Hub.text(it) }.also { it.spacing = o.spacing; it.groupSpacing = o.groupSpacing }
    }
    var tick by remember { mutableIntStateOf(0) }
    var lit by remember { mutableIntStateOf(-1) }
    var heldAt by remember { mutableStateOf(0L) }
    var display by remember { mutableStateOf(false) }
    var pickFolder by remember { mutableStateOf(false) }
    val fade by animateFloatAsState(if (lit >= 0) 1f else 0f, label = "light")
    androidx.compose.runtime.DisposableEffect(o) { onDispose { o.save() } }
    LaunchedEffect(graph) {
        while (isActive) { withFrameNanos { }; if (graph.step()) tick++ }
    }
    val colors = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current.density
    val palette = remember(graph, colors.tertiary) { groupColors(colors.tertiary, graph.groups.size) }
    val open = Hub.tabs.mapNotNull { (it.history.getOrNull(it.index - 1) as? Place.Note)?.path }.toSet()
    val labelStyle = TextStyle(fontSize = 11.sp, color = colors.onSurface)

    Box(Modifier.fillMaxSize()) {
        var size by remember { mutableStateOf(Size.Zero) }
        fun toGraph(p: Offset) = Offset((p.x - size.width / 2 - o.panX) / (o.zoom * density), (p.y - size.height / 2 - o.panY) / (o.zoom * density))
        fun hit(p: Offset): Int { val g = toGraph(p); return graph.hit(g.x, g.y, 22f / o.zoom) }
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(graph) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val nz = (o.zoom * zoom).coerceIn(0.15f, 6f)
                        val k = nz / o.zoom
                        // Zoom around the fingers.
                        val cx = centroid.x - size.width / 2
                        val cy = centroid.y - size.height / 2
                        o.panX = cx - (cx - o.panX) * k + pan.x
                        o.panY = cy - (cy - o.panY) * k + pan.y
                        o.zoom = nz
                    }
                }
                .pointerInput(graph) {
                    detectTapGestures(onTap = { p ->
                        if (System.currentTimeMillis() - heldAt < 300) return@detectTapGestures
                        val i = hit(p)
                        if (i < 0) { lit = -1; return@detectTapGestures }
                        val n = graph.nodes[i]
                        if (n.tag) onTag("#" + n.path) else Hub.openNote(n.path)
                    })
                }
                .pointerInput(graph) {
                    // A long press holds a note and lights its links; dragging then moves it.
                    detectDragGesturesAfterLongPress(
                        onDragStart = { p -> val i = hit(p); graph.held = i; lit = i; heldAt = System.currentTimeMillis() },
                        onDrag = { change, _ ->
                            val i = graph.held
                            if (i >= 0) {
                                change.consume()
                                val g = toGraph(change.position)
                                graph.nodes[i].x = g.x; graph.nodes[i].y = g.y
                                if (graph.settled) graph.resettle()
                                tick++
                            }
                        },
                        onDragEnd = { graph.held = -1; lit = -1; heldAt = System.currentTimeMillis(); o.save() },
                        onDragCancel = { graph.held = -1; lit = -1 },
                    )
                },
        ) {
            tick
            size = this.size
            val scale = o.zoom * density
            fun at(n: Graph.Node) = Offset(this.size.width / 2 + o.panX + n.x * scale, this.size.height / 2 + o.panY + n.y * scale)
            val near = if (lit >= 0) graph.neighbours[lit] + lit else emptySet()
            fun dim(i: Int) = if (lit >= 0 && i !in near) 1f - 0.8f * fade else 1f
            // Folder clouds under everything.
            if (o.grouped && o.clouds && graph.groups.size > 1) {
                for (g in graph.groups.indices) {
                    val members = graph.nodes.filter { it.group == g }
                    if (members.isEmpty()) continue
                    val pts = members.map(::at)
                    val pad = 18f * density
                    val line = Cloud.outline(FloatArray(pts.size) { pts[it].x }, FloatArray(pts.size) { pts[it].y }, pad)
                    val count = line.size / 2
                    fun mid(j: Int) = Offset((line[2 * (j % count)] + line[2 * ((j + 1) % count)]) / 2, (line[2 * (j % count) + 1] + line[2 * ((j + 1) % count) + 1]) / 2)
                    val outline = Path().apply {
                        mid(0).let { moveTo(it.x, it.y) }
                        for (j in 1..count) { val c = j % count; val e = mid(j); quadraticTo(line[2 * c], line[2 * c + 1], e.x, e.y) }
                        close()
                    }
                    drawPath(outline, palette[g].copy(alpha = 0.12f))
                    drawPath(outline, palette[g].copy(alpha = 0.4f), style = Stroke(1.2f * density))
                    var top = 0
                    for (j in 1 until count) if (line[2 * j + 1] < line[2 * top + 1]) top = j
                    val name = graph.groups[g].ifEmpty { if (o.folder.isEmpty()) v.name else o.folder.substringAfterLast('/') }
                    val label = measurer.measure(name, TextStyle(fontSize = 12.sp, color = palette[g], fontWeight = FontWeight.SemiBold))
                    drawText(label, topLeft = Offset(line[2 * top] - label.size.width / 2, line[2 * top + 1] - label.size.height - 2f * density))
                }
            }
            for ((a, b) in graph.edges) {
                val on = lit >= 0 && (a == lit || b == lit)
                drawLine(
                    if (on) colors.primary.copy(alpha = 0.8f) else colors.onSurface.copy(alpha = 0.18f * (if (lit >= 0) 1f - 0.7f * fade else 1f)),
                    at(graph.nodes[a]), at(graph.nodes[b]), strokeWidth = (if (on) 2f else 1f) * density,
                )
            }
            graph.nodes.forEachIndexed { i, n ->
                val p = at(n)
                val radius = (3.5f + kotlin.math.min(n.degree, 12) * 0.45f) * density * kotlin.math.sqrt(o.zoom).coerceIn(0.6f, 1.6f)
                val shade = if (o.shade && graph.maxDegree > 0 && !n.tag) 0.35f + 0.65f * n.degree / graph.maxDegree else 1f
                val base = when {
                    i == lit || n.path in open -> colors.primary
                    n.tag -> colors.secondary
                    o.grouped && graph.groups.size > 1 && n.group >= 0 -> palette[n.group]
                    else -> colors.tertiary
                }
                val color = base.copy(alpha = (if (i == lit) 1f else shade) * dim(i))
                if (n.tag) {
                    val d = radius * 1.1f
                    drawPath(Path().apply { moveTo(p.x, p.y - d); lineTo(p.x + d, p.y); lineTo(p.x, p.y + d); lineTo(p.x - d, p.y); close() }, color)
                } else drawCircle(color, radius, p)
                if (o.zoom >= 0.7f || i in near) {
                    val text = measurer.measure(n.label, labelStyle.copy(color = colors.onSurface.copy(alpha = dim(i) * if (i in near) 1f else 0.85f)))
                    drawText(text, topLeft = Offset(p.x - text.size.width / 2, p.y + radius + 2f * density))
                }
            }
        }
        // The folder shown, Display options and the panel.
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AssistChip({ pickFolder = true }, { Text(o.folder.ifEmpty { v.name }) }, leadingIcon = { Sym(R.drawable.sym_folder, null, Modifier.size(18.dp)) })
            Spacer(Modifier.weight(1f))
            FilledTonalIconButton({ display = true }) { Sym(R.drawable.sym_tune, "Display") }
        }
        if (o.grouped && graph.groups.size > 1) {
            Surface(Modifier.align(Alignment.BottomStart).padding(12.dp), shape = RoundedCornerShape(12.dp), color = colors.surfaceContainer.copy(alpha = 0.9f)) {
                Column(Modifier.padding(10.dp)) {
                    graph.groups.forEachIndexed { g, name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).background(palette[g], CircleShape))
                            Spacer(Modifier.width(8.dp))
                            Text(name.ifEmpty { if (o.folder.isEmpty()) v.name else o.folder.substringAfterLast('/') }, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
    if (pickFolder) VaultFolderPicker("Show the notes of", onDismiss = { pickFolder = false }) { o.folder = it; pickFolder = false; o.save() }
    if (display) ModalBottomSheet({ display = false; o.save() }) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text("Display", style = MaterialTheme.typography.titleMedium)
            @Composable fun toggle(label: String, value: Boolean, enabled: Boolean = true, set: (Boolean) -> Unit) =
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.4f))
                    Switch(value, set, enabled = enabled)
                }
            toggle("Group by folder", o.grouped) { o.grouped = it }
            toggle("Folder clouds", o.clouds, o.grouped) { o.clouds = it }
            toggle("Shade by links", o.shade) { o.shade = it }
            toggle("Show tags", o.tags) { o.tags = it }
            Text("Spacing")
            Slider(o.spacing, { o.spacing = it; graph.spacing = it; graph.resettle() }, valueRange = 0.3f..3f)
            Text("Group spacing", color = if (o.grouped) colors.onSurface else colors.onSurface.copy(alpha = 0.4f))
            Slider(o.groupSpacing, { o.groupSpacing = it; graph.groupSpacing = it; graph.resettle() }, valueRange = 0f..2f, enabled = o.grouped)
        }
    }
}
