package dev.jtrack.core.track

import org.junit.Assert.assertEquals
import org.junit.Test

private val INF = Double.POSITIVE_INFINITY

private fun total(
    cost: List<DoubleArray>,
    pairs: List<Pair<Int, Int>>,
): Double = pairs.sumOf { (i, j) -> cost[i][j] }

/** Cheapest assignment of min(rows, cols) pairs, by brute force. */
private fun brute(cost: List<DoubleArray>): Double {
    val rows = cost.size
    val cols = cost[0].size
    val k = minOf(rows, cols)
    var best = INF

    fun rec(
        i: Int,
        used: MutableSet<Int>,
        count: Int,
        sum: Double,
    ) {
        if (count == k) {
            best = minOf(best, sum)
            return
        }
        if (i >= rows) return
        for (j in 0 until cols) {
            if (j in used) continue
            used.add(j)
            rec(i + 1, used, count + 1, sum + cost[i][j])
            used.remove(j)
        }
        if (rows - i - 1 >= k - count) rec(i + 1, used, count, sum)
    }
    rec(0, mutableSetOf(), 0, 0.0)
    return best
}

class HungarianTest {
    @Test
    fun findsTheOptimumNotTheGreedyChoice() {
        val cost = listOf(doubleArrayOf(1.0, 2.0), doubleArrayOf(1.0, 100.0))
        assertEquals(listOf(0 to 1, 1 to 0), assign(cost))
    }

    @Test
    fun matchesBruteForceOnRandomSquareAndRectangularMatrices() {
        var seed = 5L

        fun rnd(): Double {
            seed = (seed * 1664525 + 1013904223) % 4294967296
            return seed / 4294967296.0
        }
        repeat(200) { _ ->
            val rows = 1 + (rnd() * 5).toInt()
            val cols = 1 + (rnd() * 5).toInt()
            val cost = List(rows) { DoubleArray(cols) { _ -> (rnd() * 50).toInt().toDouble() } }
            val pairs = assign(cost)
            assertEquals(minOf(rows, cols), pairs.size)
            assertEquals(pairs.size, pairs.map { it.first }.toSet().size)
            assertEquals(pairs.size, pairs.map { it.second }.toSet().size)
            assertEquals(brute(cost), total(cost, pairs), 0.0)
        }
    }

    @Test
    fun neverReturnsAForbiddenPair() {
        assertEquals(listOf(1 to 1), assign(listOf(doubleArrayOf(INF, 3.0), doubleArrayOf(INF, 1.0))))
        assertEquals(emptyList<Pair<Int, Int>>(), assign(listOf(doubleArrayOf(INF))))
    }

    @Test
    fun handlesEmptyInput() {
        assertEquals(emptyList<Pair<Int, Int>>(), assign(emptyList()))
        assertEquals(emptyList<Pair<Int, Int>>(), assign(listOf(DoubleArray(0))))
    }
}
