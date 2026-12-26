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

internal fun wearLabel(flags: Int): String {
    if (flags and 4 != 0) return "—"
    val swapped = (flags and 32 != 0) xor (flags and 64 != 0)
    return when (flags and 10) {
        10 -> "L + R"
        8 -> if (swapped) "L" else "R"
        2 -> if (swapped) "R" else "L"
        else -> "—"
    }
}

internal class CandidateWindow {
    private var start = -1L
    private var last = -1L
    private var count = 0
    fun ready(at: Long, old: Long): Boolean {
        if (at <= last || at <= old) return false
        if (start <= old || at-last > 15000 || at-start > 20000) {
            start = at
            count = 0
        }
        last = at
        count++
        val late = at-old > 45000
        return at-old >= 2200 && count >= (if (late) 3 else 2) &&
            at-start >= (if (late) 1000 else 150)
    }
}

internal class WearSources {
    private val missing = mutableSetOf<Int>()
    fun clear() = missing.clear()
    fun update(id: Int, both: Boolean): Boolean {
        if (both) missing.remove(id) else missing.add(id)
        return missing.isEmpty()
    }
}
