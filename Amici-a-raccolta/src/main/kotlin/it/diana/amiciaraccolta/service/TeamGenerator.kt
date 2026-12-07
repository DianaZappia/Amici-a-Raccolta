package it.diana.amiciaraccolta.service

import kotlin.random.Random

/** Splits players into two teams (1 and 2) of equal size (±1), with strong players spread evenly. */
object TeamGenerator {
    /** [players]: (id, isStrong). Returns id -> team (1 or 2). */
    fun split(players: List<Pair<Long, Boolean>>, random: Random = Random.Default): Map<Long, Int> {
        val teams = HashMap<Long, Int>()
        val size = intArrayOf(0, 0)

        // Strong players alternate between the teams, starting from a random one.
        var next = random.nextInt(2)
        for ((id, _) in players.filter { it.second }.shuffled(random)) {
            teams[id] = next + 1
            size[next]++
            next = 1 - next
        }
        // The others go to the smaller team (random on ties): sizes end up equal.
        for ((id, _) in players.filterNot { it.second }.shuffled(random)) {
            val t = if (size[0] == size[1]) random.nextInt(2) else if (size[0] < size[1]) 0 else 1
            teams[id] = t + 1
            size[t]++
        }
        return teams
    }
}
