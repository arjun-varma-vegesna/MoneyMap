package com.jlees.mibudget.domain

/** Pure geometry for the round charts (donut, pie), so tiny categories still draw as proper segments. Unit-tested. */
object ChartGeometry {
    /**
     * Each value's angle on a full circle (360°), in proportion, except that none is smaller than [minDeg]: what the
     * small ones gain comes out of the bigger ones, in proportion. When even that doesn't fit, all get equal angles.
     */
    fun sweeps(values: List<Long>, minDeg: Float): List<Float> {
        val full = 360f
        if (values.isEmpty()) return emptyList()
        val clean = values.map { maxOf(0L, it).toDouble() }
        val total = clean.sum()
        if (total <= 0.0 || minDeg * values.size >= full) return List(values.size) { full / values.size }
        val floor = minDeg.coerceAtLeast(0f)
        val fixed = BooleanArray(values.size)
        while (true) {
            val free = full - floor * fixed.count { it }
            val rest = clean.indices.filter { !fixed[it] }.sumOf { clean[it] }
            // Every unfixed value at least floor? Then the proportional split of what's left holds.
            val newlyFixed = clean.indices.filter { !fixed[it] && (rest <= 0.0 || clean[it] / rest * free < floor) }
            if (newlyFixed.isEmpty()) {
                return clean.indices.map { if (fixed[it]) floor else (clean[it] / rest * free).toFloat() }
            }
            newlyFixed.forEach { fixed[it] = true }
            if (fixed.all { it }) return List(values.size) { full / values.size }
        }
    }

    /**
     * Keeps the [max]-1 biggest of [values] (already biggest first) and adds up the rest into one, so a round chart
     * never has more segments than fit. Returns how many are kept as they are; the rest become one "Other".
     */
    fun keptCount(size: Int, max: Int): Int = if (size <= max) size else (max - 1).coerceAtLeast(0)

    /**
     * Value labels for a line chart's grid: 0 and up to 3 round steps (1, 2 or 5 × a power of ten, in cents)
     * reaching at least [max].
     */
    fun gridSteps(max: Long, minStep: Long = if (Money.wholeAmounts) 100L else 1L): List<Long> {
        val count = 3
        if (max <= 0) return listOf(0)
        val raw = max.toDouble() / count
        val mag = Math.pow(10.0, Math.floor(Math.log10(raw)))
        val candidate = listOf(1.0, 2.0, 5.0, 10.0).map { it * mag }.first { it >= raw }
        val step = if (candidate >= (Long.MAX_VALUE / count).toDouble()) Long.MAX_VALUE / count
        else candidate.toLong().coerceAtLeast(minStep.coerceAtLeast(1L))
        val out = ArrayList<Long>(count + 1)
        for (i in 0..count) {
            val v = i * step
            out += v
            if (v >= max) break
        }
        return out
    }

    /** The day with the least and the most spent (days with nothing spent don't count as lowest). */
    fun <T> extremes(daily: List<Pair<T, Long>>): Pair<Pair<T, Long>, Pair<T, Long>>? {
        val spent = daily.filter { it.second > 0 }
        if (spent.isEmpty()) return null
        return spent.minBy { it.second } to spent.maxBy { it.second }
    }
}
