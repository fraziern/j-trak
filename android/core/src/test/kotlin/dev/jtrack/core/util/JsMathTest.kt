package dev.jtrack.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JsMathTest {
    @Test
    fun `hypot matches Node's Math hypot bit for bit`() {
        // Expected values printed by Node (V8) for Math.hypot on these inputs.
        val pairs =
            listOf(
                doubleArrayOf(65.51540484651923, 30.481433868408203, 72.25915916254117),
                doubleArrayOf(99.58810806274414, 67.94614791870117, 120.5589908903804),
                doubleArrayOf(17.26980209350586, 88.31720650196075, 89.98986069918566),
                doubleArrayOf(82.7534556388855, 73.94193410873413, 110.97542088191138),
                doubleArrayOf(79.38960790634155, 19.221007823944092, 81.68327237134154),
                doubleArrayOf(23.37620258331299, 20.894840359687805, 31.353487858178195),
            )
        for ((a, b, expected) in pairs) assertEquals(expected, jsHypot(a, b), 0.0)
        val triples =
            listOf(
                doubleArrayOf(65.51540484651923, 30.481433868408203, 63.248348236083984, 96.02988929219072),
                doubleArrayOf(99.58810806274414, 67.94614791870117, 67.31233596801758, 138.0775899919248),
                doubleArrayOf(17.26980209350586, 88.31720650196075, 70.72738409042358, 114.45758117719046),
                doubleArrayOf(82.7534556388855, 73.94193410873413, 33.77417325973511, 116.0010293889497),
                doubleArrayOf(79.38960790634155, 19.221007823944092, 57.98715651035309, 100.17318655931312),
                doubleArrayOf(23.37620258331299, 20.894840359687805, 78.7573516368866, 84.76887186773888),
            )
        for (t in triples) assertEquals(t[3], jsHypot(t[0], t[1], t[2]), 0.0)
    }

    @Test
    fun `hypot handles zero, infinity and NaN like JavaScript`() {
        assertEquals(0.0, jsHypot(0.0, 0.0), 0.0)
        assertEquals(Double.POSITIVE_INFINITY, jsHypot(Double.NaN, Double.POSITIVE_INFINITY), 0.0)
        assertTrue(jsHypot(Double.NaN, 1.0).isNaN())
        assertEquals(5.0, jsHypot(-3.0, 4.0), 0.0)
    }
}
