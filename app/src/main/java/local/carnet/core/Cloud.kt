package local.carnet.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * A folder's cloud in the graph: a free outline around its notes, the same as desktop Carnet's.
 * It starts as the hull of a ring around each note, then each point of the hull sinks toward the
 * group's middle until it is [pad] from its nearest note, at most a pad and a quarter deep and
 * never nearer than half a pad to the lines joining the notes, and the outline is smoothed. So it hugs the notes, bends in where they leave a gap and has no set shape.
 */
object Cloud {
    /** The outline around the points (x, y pairs) as x, y pairs, or empty without points. */
    fun outline(xs: FloatArray, ys: FloatArray, pad: Float): FloatArray {
        val n = xs.size
        if (n == 0 || pad <= 0f) return FloatArray(0)
        // The hull of a ring of points around each note.
        val ring = ArrayList<Pair<Float, Float>>(n * RING)
        for (i in 0 until n) for (k in 0 until RING) {
            val a = 2 * PI.toFloat() * k / RING
            ring += xs[i] + cos(a) * pad to ys[i] + sin(a) * pad
        }
        val hull = hull(ring)
        // Even steps along the hull.
        var perimeter = 0f
        for (i in hull.indices) {
            val (ax, ay) = hull[i]; val (bx, by) = hull[(i + 1) % hull.size]
            perimeter += hypot(bx - ax, by - ay)
        }
        val step = max(pad / 3, perimeter / MAX_POINTS)
        val px = ArrayList<Float>(); val py = ArrayList<Float>()
        var carry = 0f
        for (i in hull.indices) {
            val (ax, ay) = hull[i]; val (bx, by) = hull[(i + 1) % hull.size]
            val len = hypot(bx - ax, by - ay)
            var t = carry
            while (t < len) { px += ax + (bx - ax) * t / len; py += ay + (by - ay) * t / len; t += step }
            carry = t - len
        }
        val m = px.size
        val x = px.toFloatArray(); val y = py.toFloatArray()
        // Sink each point toward the middle until it is a pad from its nearest note.
        var cx = 0f; var cy = 0f
        for (i in 0 until n) { cx += xs[i]; cy += ys[i] }
        cx /= n; cy /= n
        // Points never come nearer than half a pad to the lines joining the notes, so the outline
        // cannot pinch shut between two notes far apart.
        val joins = spine(xs, ys)
        fun spineDistance(px: Float, py: Float): Float {
            var d = Float.MAX_VALUE
            for ((a, b) in joins) d = min(d, segmentDistance(px, py, xs[a], ys[a], xs[b], ys[b]))
            return d
        }
        val sunk = FloatArray(m)
        repeat(SINK_STEPS) {
            for (j in 0 until m) {
                var near = Float.MAX_VALUE
                for (i in 0 until n) near = min(near, hypot(x[j] - xs[i], y[j] - ys[i]))
                val toMiddle = hypot(cx - x[j], cy - y[j])
                val move = minOf((near - pad) * 0.5f, 1.25f * pad - sunk[j], toMiddle * 0.5f, spineDistance(x[j], y[j]) - pad * 0.5f)
                if (move <= 0.25f || toMiddle == 0f) continue
                x[j] += (cx - x[j]) / toMiddle * move; y[j] += (cy - y[j]) / toMiddle * move
                sunk[j] += move
            }
        }
        // Smooth the outline.
        repeat(SMOOTH_STEPS) {
            val sx = x.copyOf(); val sy = y.copyOf()
            for (j in 0 until m) {
                val a = (j + m - 1) % m; val b = (j + 1) % m
                x[j] = (sx[a] + 2 * sx[j] + sx[b]) / 4; y[j] = (sy[a] + 2 * sy[j] + sy[b]) / 4
            }
        }
        return FloatArray(m * 2) { if (it % 2 == 0) x[it / 2] else y[it / 2] }
    }

    /** Distance from (px, py) to the segment a-b. */
    private fun segmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
        val dx = bx - ax; val dy = by - ay
        val length = dx * dx + dy * dy
        val t = if (length > 0) (((px - ax) * dx + (py - ay) * dy) / length).coerceIn(0f, 1f) else 0f
        return hypot(px - ax - t * dx, py - ay - t * dy)
    }

    /** The shortest lines joining all the notes (Prim's minimum spanning tree), as index pairs. */
    private fun spine(xs: FloatArray, ys: FloatArray): List<Pair<Int, Int>> {
        val n = xs.size
        val out = ArrayList<Pair<Int, Int>>()
        val joined = BooleanArray(n)
        val best = FloatArray(n) { Float.MAX_VALUE }
        val from = IntArray(n)
        var next = 0
        for (round in 0 until n) {
            joined[next] = true
            if (round > 0) out += from[next] to next
            val at = next
            var nearest = Float.MAX_VALUE
            for (i in 0 until n) {
                if (joined[i]) continue
                val d = hypot(xs[i] - xs[at], ys[i] - ys[at])
                if (d < best[i]) { best[i] = d; from[i] = at }
                if (best[i] < nearest) { nearest = best[i]; next = i }
            }
        }
        return out
    }

    /** The convex hull, counter-clockwise (Andrew's monotone chain). */
    private fun hull(points: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        val p = points.sortedWith(compareBy({ it.first }, { it.second }))
        fun cross(o: Pair<Float, Float>, a: Pair<Float, Float>, b: Pair<Float, Float>) =
            (a.first - o.first) * (b.second - o.second) - (a.second - o.second) * (b.first - o.first)
        val out = ArrayList<Pair<Float, Float>>()
        for (pass in 0..1) {
            val start = out.size
            for (q in if (pass == 0) p else p.asReversed()) {
                while (out.size >= start + 2 && cross(out[out.size - 2], out.last(), q) <= 0) out.removeAt(out.size - 1)
                out += q
            }
            out.removeAt(out.size - 1)
        }
        return out
    }

    private const val RING = 16
    private const val MAX_POINTS = 240f
    private const val SINK_STEPS = 8
    private const val SMOOTH_STEPS = 5
}
