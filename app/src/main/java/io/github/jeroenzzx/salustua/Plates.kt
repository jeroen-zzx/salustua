package io.github.jeroenzzx.salustua

import kotlin.math.floor

/** A bar of [bar] kilos and the plates there are, in pairs. */
data class Barbell(val bar: Double = 20.0, val plates: List<Double> = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)) {
    /** What to put on each side, the heaviest first, and what the whole then weighs. */
    data class Load(val side: List<Double>, val kg: Double)

    /** As close to [kg] as can be without going over it, with as few plates as possible. Null when the bar alone is heavier. */
    fun load(kg: Double): Load? {
        if (kg < bar || kg > 999) return null
        // In quarters of a kilo, so nothing gets lost in rounding.
        val target = floor((kg - bar) / 2 * 4 + 1e-6).toInt()
        val sizes = plates.map { (it * 4).toInt() }.filter { it > 0 }.distinct().sortedDescending()
        val count = IntArray(target + 1) { if (it == 0) 0 else Int.MAX_VALUE }
        val last = IntArray(target + 1)
        for (weight in 1..target) for (size in sizes) {
            if (size <= weight && count[weight - size] < Int.MAX_VALUE && count[weight - size] + 1 < count[weight]) {
                count[weight] = count[weight - size] + 1
                last[weight] = size
            }
        }
        var left = (target downTo 0).first { count[it] < Int.MAX_VALUE }
        val whole = bar + left / 2.0
        val side = buildList {
            while (left > 0) {
                add(last[left] / 4.0)
                left -= last[left]
            }
        }
        return Load(side.sortedDescending(), whole)
    }

    fun asText() = "$bar;${plates.joinToString(",")}"

    companion object {
        val BARS = listOf(7.5, 10.0, 15.0, 20.0)
        val PLATES = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 2.0, 1.25, 1.0, 0.5)

        fun from(text: String?): Barbell {
            val parts = text?.split(';')?.takeIf { it.size == 2 } ?: return Barbell()
            val bar = parts[0].toDoubleOrNull()?.takeIf { it in BARS } ?: return Barbell()
            return Barbell(bar, parts[1].split(',').mapNotNull { it.toDoubleOrNull() }.filter { it in PLATES })
        }
    }
}

/** Light sets to begin with before lifting [kg], as repetitions and kilos. With a [barbell] only what it can be loaded to. */
fun warmups(kg: Double, barbell: Barbell?): List<Pair<Int, Double>> {
    fun near(weight: Double) = if (barbell != null) barbell.load(maxOf(weight, barbell.bar))?.kg ?: 0.0
    else if (weight < 20) floor(weight) else floor(weight / 2.5) * 2.5
    val empty = listOfNotNull(barbell?.bar?.takeIf { it < 0.35 * kg }?.let { 10 to it })
    return (empty + listOf(8 to 0.4, 5 to 0.6, 3 to 0.8).map { (reps, share) -> reps to near(share * kg) })
        .filter { it.second > 0 && it.second <= 0.9 * kg }.distinctBy { it.second }
}
