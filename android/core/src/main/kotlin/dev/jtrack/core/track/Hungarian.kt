package dev.jtrack.core.track

import kotlin.math.max

/**
 * Minimum-cost assignment (Hungarian algorithm, O(n^2 m)) for a rectangular cost matrix. Port of
 * `src/track/hungarian.ts`, same comparisons in the same order, so ties break the same way. `cost[i][j]` may be
 * infinite for a forbidden pairing; such pairs are never returned, even when that leaves a row or column unassigned.
 * Returns (row, column) pairs sorted by row.
 */
fun assign(cost: List<DoubleArray>): List<Pair<Int, Int>> {
    val rows = cost.size
    val cols = if (rows == 0) 0 else cost[0].size
    if (rows == 0 || cols == 0) return emptyList()
    // The solver needs rows <= cols; transpose otherwise.
    if (rows > cols) {
        val t = List(cols) { j -> DoubleArray(rows) { i -> cost[i].getOrElse(j) { Double.POSITIVE_INFINITY } } }
        return assign(t).map { (r, c) -> c to r }.sortedBy { it.first }
    }
    // Forbidden pairs get a finite cost larger than any real total, then are dropped at the end.
    var maxFinite = 0.0
    for (r in cost) for (c in r) if (c.isFinite()) maxFinite = max(maxFinite, c)
    val big = (maxFinite + 1) * (rows + 1)

    fun a(
        i: Int,
        j: Int,
    ): Double {
        val c = cost[i - 1].getOrElse(j - 1) { Double.POSITIVE_INFINITY }
        return if (c.isFinite()) c else big
    }
    // 1-based potentials u (rows) and v (columns); p[j] is the row matched to column j.
    val u = DoubleArray(rows + 1)
    val v = DoubleArray(cols + 1)
    val p = IntArray(cols + 1)
    val way = IntArray(cols + 1)
    for (i in 1..rows) {
        p[0] = i
        var j0 = 0
        val minv = DoubleArray(cols + 1) { Double.POSITIVE_INFINITY }
        val used = BooleanArray(cols + 1)
        do {
            used[j0] = true
            val i0 = p[j0]
            var delta = Double.POSITIVE_INFINITY
            var j1 = 0
            for (j in 1..cols) {
                if (used[j]) continue
                val cur = a(i0, j) - u[i0] - v[j]
                if (cur < minv[j]) {
                    minv[j] = cur
                    way[j] = j0
                }
                if (minv[j] < delta) {
                    delta = minv[j]
                    j1 = j
                }
            }
            for (j in 0..cols) {
                if (used[j]) {
                    u[p[j]] += delta
                    v[j] -= delta
                } else {
                    minv[j] -= delta
                }
            }
            j0 = j1
        } while (p[j0] != 0)
        do {
            val j1 = way[j0]
            p[j0] = p[j1]
            j0 = j1
        } while (j0 != 0)
    }
    val out = ArrayList<Pair<Int, Int>>()
    for (j in 1..cols) {
        val i = p[j]
        if (i != 0 && cost[i - 1].getOrElse(j - 1) { Double.POSITIVE_INFINITY }.isFinite()) out.add((i - 1) to (j - 1))
    }
    return out.sortedBy { it.first }
}
