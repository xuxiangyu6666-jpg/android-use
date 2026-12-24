package dev.pegoku.androiduse.agent

/** Extensions are local to this run. The configured budget also bounds all extra turns combined. */
internal class StepBudget(private val initial: Int) {
    var limit = initial
        private set
    var step = 0
        private set
    private var denied = false
    val available get() = if (denied) 0 else initial - (limit - initial)
    val canRequest get() = available > 0 && step > 0 && limit - step < minOf(8, initial)

    fun advance(): Boolean {
        if (step >= limit) return false
        step++
        return true
    }

    suspend fun request(count: Int, reason: String, review: suspend () -> GuardDecision): String {
        if (!canRequest) return "No extension available now. Current limit: $limit."
        if (count !in 1..available || reason.isBlank()) return "Specify 1 to $available extra steps and justify the remaining work."
        val decision = review()
        if (!decision.allowed) {
            denied = true
            return "Extension denied. Finish within $limit steps. ${decision.message}"
        }
        limit += count
        return "Approved $count additional steps. New limit: $limit. ${decision.message}"
    }
}
