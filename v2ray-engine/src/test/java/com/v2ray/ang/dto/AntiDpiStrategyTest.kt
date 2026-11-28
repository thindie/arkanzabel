package com.v2ray.ang.dto

import kotlin.test.Test
import kotlin.test.assertEquals

class AntiDpiStrategyTest {
  @Test
  fun `fromPreferences - unset preferences reproduce the shipped default`() {
    val strategy = AntiDpiStrategy.fromPreferences(null, null, null)

    assertEquals(AntiDpiStrategy.DEFAULT, strategy)
    assertEquals("default", strategy.id)
  }

  @Test
  fun `fromPreferences - a single override inherits the remaining defaults`() {
    val strategy = AntiDpiStrategy.fromPreferences(packets = "1-3", length = null, interval = null)

    assertEquals("1-3", strategy.packets)
    assertEquals(AntiDpiStrategy.DEFAULT.length, strategy.length)
    assertEquals(AntiDpiStrategy.DEFAULT.interval, strategy.interval)
    assertEquals(AntiDpiStrategy.DEFAULT.noisePacket, strategy.noisePacket)
    assertEquals("custom", strategy.id)
  }

  @Test
  fun `fromPreferences - blank preferences are ignored rather than emitted to the core`() {
    val strategy = AntiDpiStrategy.fromPreferences(packets = "", length = " ", interval = null)

    assertEquals(AntiDpiStrategy.DEFAULT, strategy)
  }
}
