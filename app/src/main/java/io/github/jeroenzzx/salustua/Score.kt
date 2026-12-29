package io.github.jeroenzzx.salustua

/** The score of a tennis or padel match, worked out from who won each point: '1' for us, '2' for them. */
data class Score(
    val sets: List<Pair<Int, Int>>,
    val games: Pair<Int, Int>,
    val points: Pair<String, String>,
)

private val NAMES = listOf("0", "15", "30", "40")

/** Sets to six games, two clear, with a tie-break at six all. With [golden] the point at deuce decides, as in padel. */
fun score(rallies: String, golden: Boolean): Score {
    val sets = mutableListOf<Pair<Int, Int>>()
    var games = IntArray(2)
    var points = IntArray(2)
    rallies.forEach { winner ->
        val us = if (winner == '1') 0 else 1
        val them = 1 - us
        points[us]++
        val tieBreak = games[0] == 6 && games[1] == 6
        val needed = if (tieBreak) 7 else 4
        val clear = if (golden && !tieBreak) 1 else 2
        if (points[us] >= needed && points[us] - points[them] >= clear) {
            points = IntArray(2)
            games[us]++
            if (tieBreak || games[us] >= 6 && games[us] - games[them] >= 2) {
                sets += games[0] to games[1]
                games = IntArray(2)
            }
        }
    }
    val shown = if (games[0] == 6 && games[1] == 6) {
        "${points[0]}" to "${points[1]}"
    } else if (points[0] >= 3 && points[1] >= 3) {
        when {
            points[0] > points[1] -> "AD" to "40"
            points[1] > points[0] -> "40" to "AD"
            else -> "40" to "40"
        }
    } else {
        NAMES[points[0]] to NAMES[points[1]]
    }
    return Score(sets, games[0] to games[1], shown)
}
