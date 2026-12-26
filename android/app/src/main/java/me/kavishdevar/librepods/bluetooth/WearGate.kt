package me.kavishdevar.librepods.bluetooth

/** A transition can settle even if the transmitter goes quiet after one report. */
internal class WearGate {
    var baseline: Boolean? = null
        private set
    private var pending: Boolean? = null
    private var generation = 0L
    fun reset(both: Boolean? = null) {
        baseline = both
        pending = null
        generation++
    }
    fun observe(both: Boolean): Long? {
        if (baseline == null || baseline == both) {
            reset(both)
            return null
        }
        if (pending == both) return null
        pending = both
        return ++generation
    }
    fun settle(ticket: Long): Boolean? {
        if (ticket != generation) return null
        val result = pending ?: return null
        reset(result)
        return result
    }
}
