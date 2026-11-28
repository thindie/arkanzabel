package com.v2ray.ang.dto

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StrategySweepTest {
  private fun probe(
    id: String,
    vararg samples: Long,
  ) = StrategyProbe(strategyId = id, samples = samples.toList())

  @Test
  fun `probe with every sample reachable passes`() {
    val p = probe("a", 100L, 120L)
    assertTrue(p.passed)
    assertFalse(p.unstable)
    assertEquals(100L, p.bestLatency)
  }

  @Test
  fun `probe with one unreachable sample is unstable`() {
    val p = probe("a", 100L, -1L)
    assertFalse(p.passed)
    assertTrue(p.unstable)
    assertEquals(100L, p.bestLatency)
  }

  @Test
  fun `probe with no reachable sample fails`() {
    val p = probe("a", -1L, -1L)
    assertFalse(p.passed)
    assertFalse(p.unstable)
    assertEquals(Long.MAX_VALUE, p.bestLatency)
  }

  @Test
  fun `winner is the fastest passing strategy`() {
    val outcome =
      scoreSweep(
        listOf(
          probe("slow", 300L, 320L),
          probe("fast", 100L, 110L),
          probe("broken", -1L, -1L),
        ),
      )
    assertEquals("fast", outcome.winnerId)
    assertEquals(3, outcome.probes.size)
  }

  @Test
  fun `unstable strategies win only when nothing passed`() {
    val outcome =
      scoreSweep(
        listOf(
          probe("flaky", 150L, -1L),
          probe("broken", -1L, -1L),
        ),
      )
    assertEquals("flaky", outcome.winnerId)
  }

  @Test
  fun `fully passing strategies outrank unstable ones`() {
    val outcome =
      scoreSweep(
        listOf(
          probe("flaky", 50L, -1L),
          probe("solid", 200L, 210L),
        ),
      )
    assertEquals("solid", outcome.winnerId)
  }

  @Test
  fun `no reachable strategy leaves no winner`() {
    val outcome = scoreSweep(listOf(probe("a", -1L, -1L), probe("b", -1L, -1L)))
    assertNull(outcome.winnerId)
  }

  @Test
  fun `empty probes leave no winner`() = assertEmptySweep(scoreSweep(emptyList()))

  private fun assertEmptySweep(outcome: SweepOutcome) {
    assertNull(outcome.winnerId)
    assertTrue(outcome.probes.isEmpty())
  }
}
