package local.carnet.core

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** The graph view's model and forces, ported from the desktop's window_graph.cpp. */
class Graph(
    vault: Vault,
    folder: String,
    val grouped: Boolean,
    withTags: Boolean,
    texts: (String) -> String?,
) {
    class Node(val path: String, var x: Float, var y: Float, val group: Int, val tag: Boolean = false) {
        var vx = 0f
        var vy = 0f
        var degree = 0
        val label get() = if (tag) "#$path" else noteName(path)
    }

    val nodes = ArrayList<Node>()
    val edges: List<Pair<Int, Int>>
    /** Top-level folders under the shown one; "" for notes directly in it. */
    val groups: List<String>
    val maxDegree: Int
    val neighbours: List<Set<Int>>

    var spacing = 1f
    var groupSpacing = 0.5f
    var held = -1
    var steps = 0

    init {
        val random = Random(42) // the same start every time, so the graph keeps its shape
        fun spread() = random.nextFloat() * 400f - 200f
        val inside = if (folder.isEmpty()) "" else "$folder/"
        // TSV and CSV tables open in Carnet, so they are dots too; other files are not.
        val found = vault.entries.filter { !it.folder && (it.note || Table.formatFor(it.path) != null) && it.path.startsWith(inside) }.map { e ->
            val rest = e.path.substring(inside.length)
            e.path to (if ('/' in rest) rest.substringBefore('/') else "")
        }
        groups = found.map { it.second }.toSortedSet().toList()
        val index = HashMap<String, Int>()
        for ((path, group) in found) {
            val g = groups.indexOf(group)
            var x = spread()
            var y = spread()
            if (grouped && groups.size > 1) {
                // Start each group in its own sector, so the clusters form quickly.
                val angle = 6.2831853f * g / groups.size
                x = x * 0.4f + cos(angle) * 260f
                y = y * 0.4f + sin(angle) * 260f
            }
            index[path] = nodes.size
            nodes.add(Node(path, x, y, g))
        }
        val set = LinkedHashSet<Pair<Int, Int>>()
        val tagIndex = HashMap<String, Int>()
        val noteCount = nodes.size
        for (n in 0 until noteCount) {
            if (Table.formatFor(nodes[n].path) != null) continue // a table's cells are data, not links or tags
            val text = texts(nodes[n].path) ?: continue
            if (withTags) {
                for (tag in Notes.tags(text)) {
                    val at = tagIndex.getOrPut(tag) { nodes.add(Node(tag, spread(), spread(), -1, tag = true)); nodes.size - 1 }
                    set.add(n to at)
                }
            }
            for (link in linkTargets(text)) {
                val b = vault.resolve(link.target)?.let { index[it] } ?: continue
                if (b != n) set.add(minOf(n, b) to maxOf(n, b))
            }
        }
        edges = set.toList()
        val nb = List(nodes.size) { HashSet<Int>() }
        for ((a, b) in edges) {
            nodes[a].degree++; nodes[b].degree++
            nb[a].add(b); nb[b].add(a)
        }
        neighbours = nb
        // Shading compares notes with notes: a tag used everywhere would make every note faint.
        maxDegree = nodes.filter { !it.tag }.maxOfOrNull { it.degree } ?: 0
    }

    val settled get() = steps > SIMULATION_STEPS

    fun resettle() { steps = SIMULATION_STEPS / 2 }

    /** One step of the forces; false once settled. */
    fun step(): Boolean {
        if (steps++ > SIMULATION_STEPS || nodes.isEmpty()) return false
        val cooling = 1f - steps.toFloat() / SIMULATION_STEPS
        val count = nodes.size
        val fx = FloatArray(count)
        val fy = FloatArray(count)
        // Every pair pushes apart, notes of different folders harder; links pull together;
        // everything drifts to the middle.
        val isGrouped = grouped && groups.size > 1
        val push = 9000f * spacing
        val apart = 1f + 4f * groupSpacing
        val rest = 90f * sqrt(spacing)
        for (i in 0 until count) for (j in i + 1 until count) {
            var dx = nodes[i].x - nodes[j].x
            var dy = nodes[i].y - nodes[j].y
            val d2 = max(dx * dx + dy * dy, 25f)
            val gi = nodes[i].group
            val gj = nodes[j].group
            val force = push / d2 * (if (isGrouped && gi >= 0 && gj >= 0 && gi != gj) apart else 1f)
            val d = sqrt(d2)
            dx /= d; dy /= d
            fx[i] += dx * force; fy[i] += dy * force
            fx[j] -= dx * force; fy[j] -= dy * force
        }
        for ((a, b) in edges) {
            val p = nodes[a]
            val q = nodes[b]
            val dx = q.x - p.x
            val dy = q.y - p.y
            val d = max(sqrt(dx * dx + dy * dy), 1f)
            val force = (d - rest) * 0.05f
            fx[a] += dx / d * force; fy[a] += dy / d * force
            fx[b] -= dx / d * force; fy[b] -= dy / d * force
        }
        if (isGrouped) {
            val cx = FloatArray(groups.size)
            val cy = FloatArray(groups.size)
            val members = IntArray(groups.size)
            for (n in nodes) if (n.group >= 0) { cx[n.group] += n.x; cy[n.group] += n.y; members[n.group]++ }
            for (i in 0 until count) {
                val g = nodes[i].group
                if (g < 0) continue
                fx[i] += (cx[g] / members[g] - nodes[i].x) * 0.04f
                fy[i] += (cy[g] / members[g] - nodes[i].y) * 0.04f
            }
        }
        for (i in 0 until count) {
            if (i == held) continue // the finger places it
            val n = nodes[i]
            fx[i] -= n.x * 0.012f
            fy[i] -= n.y * 0.012f
            n.vx = (n.vx + fx[i]) * 0.6f
            n.vy = (n.vy + fy[i]) * 0.6f
            val speed = sqrt(n.vx * n.vx + n.vy * n.vy)
            val limit = 30f * cooling + 0.5f
            if (speed > limit) { n.vx *= limit / speed; n.vy *= limit / speed }
            n.x += n.vx
            n.y += n.vy
        }
        return true
    }

    /** The node nearest to (x, y) within [radius], in graph units. */
    fun hit(x: Float, y: Float, radius: Float): Int {
        var best = -1
        var bestD = radius * radius
        nodes.forEachIndexed { i, n ->
            val d = (n.x - x) * (n.x - x) + (n.y - y) * (n.y - y)
            if (d <= bestD) { best = i; bestD = d }
        }
        return best
    }

    companion object {
        const val SIMULATION_STEPS = 300
    }
}
