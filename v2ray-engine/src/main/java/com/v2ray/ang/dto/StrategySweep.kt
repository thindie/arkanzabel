package com.v2ray.ang.dto

/**
 * Scoring core of an anti-DPI strategy sweep: one profile measured once per catalogue strategy.
 * The decision is kept as pure functions over latency samples so it can be unit-tested without a
 * device or a core. The methodology follows strategy-catalogue probing tools such as the zapret
 * companion for Russia: a fixed number of samples per strategy, a strategy is trusted only when
 * every sample reached the server, and the winner is the fastest trusted one.
 */
data class StrategyProbe(
  val strategyId: String,
  val samples: List<Long>,
) {
  /** True when every sample reached the server, so this strategy's latency is comparable. */
  val passed: Boolean get() = samples.isNotEmpty() && samples.all { it > 0L }

  /** True when some but not all samples reached the server: usable, but not trustworthy. */
  val unstable: Boolean get() = !passed && samples.any { it > 0L }

  /** Smallest reachable latency, or [Long.MAX_VALUE] when no sample connected. */
  val bestLatency: Long get() = samples.filter { it > 0L }.minOrNull() ?: Long.MAX_VALUE
}

/**
 * Ranked result of one sweep: [probes] holds a row per measured strategy, [winnerId] is null when
 * nothing connected at all.
 */
data class SweepOutcome(
  val winnerId: String?,
  val probes: List<StrategyProbe>,
) {
  /** Compact one-line-per-strategy summary for the sweep log. */
  fun describeProbes(): String =
    probes.joinToString(separator = "; ") { probe ->
      val verdict =
        when {
          probe.passed -> "pass"
          probe.unstable -> "unstable"
          else -> "fail"
        }
      "${probe.strategyId}:$verdict best=${probe.bestLatency}"
    }
}

/**
 * Picks the winner among [probes]: the lowest [StrategyProbe.bestLatency] of the fully passing
 * strategies, falling back to the unstable ones only when nothing passed, and null when every
 * strategy failed to connect.
 */
fun scoreSweep(probes: List<StrategyProbe>): SweepOutcome {
  val winner =
    probes.filter { it.passed }
      .ifEmpty { probes.filter { it.unstable } }
      .minByOrNull { it.bestLatency }
      ?.strategyId
  return SweepOutcome(winnerId = winner, probes = probes)
}
