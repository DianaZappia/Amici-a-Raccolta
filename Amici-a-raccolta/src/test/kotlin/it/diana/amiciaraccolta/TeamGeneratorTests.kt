package it.diana.amiciaraccolta

import it.diana.amiciaraccolta.service.TeamGenerator
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TeamGeneratorTests {
    private fun players(n: Int, strong: Int) = (1..n).map { it.toLong() to (it <= strong) }

    @Test
    fun `12 players give 6 and 6 with balanced strong players for any number of strong`() {
        for (strong in 0..12) for (seed in 0 until 50) {
            val p = players(12, strong)
            val teams = TeamGenerator.split(p, Random(seed))
            assertEquals(12, teams.size)
            val a = p.filter { teams[it.first] == 1 }
            val b = p.filter { teams[it.first] == 2 }
            assertEquals(6, a.size, "strong=$strong seed=$seed")
            assertEquals(6, b.size)
            assertTrue(abs(a.count { it.second } - b.count { it.second }) <= 1, "strong=$strong seed=$seed")
        }
    }

    @Test
    fun `odd number of players differs by one`() {
        for (seed in 0 until 50) {
            val teams = TeamGenerator.split(players(7, 3), Random(seed))
            assertEquals(setOf(3, 4), teams.values.groupingBy { it }.eachCount().values.toSet())
        }
    }

    @Test
    fun `teams are random, not always the same`() {
        val results = (0 until 30).map { TeamGenerator.split(players(12, 4), Random(it)) }.toSet()
        assertTrue(results.size > 5)
    }

    @Test
    fun `no players gives no teams`() {
        assertEquals(emptyMap(), TeamGenerator.split(emptyList()))
    }
}
