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
    fun playbackConfirmed() {
        // A removal may already have arrived during playback verification.
        if (pending == null) reset(true)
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

/** One pause belongs to a single route and wear cycle. All times use elapsedRealtime. */
internal class PauseWindow {
    private var requested: Long? = null
    private var confirmed = false
    fun clear() { requested = null; confirmed = false }
    fun request(now: Long) { requested = now; confirmed = false }
    fun check(now: Long, active: Boolean): Boolean {
        val start = requested ?: return false
        if (now-start !in 0L..30000L || (active && confirmed)) {
            clear()
            return false
        }
        if (!active && now-start <= 2500) confirmed = true
        if (!confirmed && now-start > 2500) clear()
        return confirmed
    }
    fun consume(now: Long, active: Boolean): Boolean {
        val ok = check(now,active) && !active
        clear()
        return ok
    }
}
