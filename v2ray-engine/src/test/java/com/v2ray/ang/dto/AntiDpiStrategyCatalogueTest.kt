package com.v2ray.ang.dto

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AntiDpiStrategyCatalogueTest {
  private fun catalogueJson(
    schema: String = AntiDpiStrategyCatalogue.SCHEMA,
    rowsJson: String,
  ) = "{\"catalogueInfo\": {\"schema\": \"$schema\", \"version\": \"test\"}, \"strategies\": [$rowsJson]}"

  private fun row(
    id: String,
    packets: String = "tlshello",
    length: String = "50-100",
    interval: String = "10-20",
    noiseType: String = "rand",
    noisePacket: String = "10-20",
    noiseDelay: String = "10-16",
  ) = "{\"id\": \"$id\", \"packets\": \"$packets\", \"length\": \"$length\", \"interval\": \"$interval\", " +
    "\"noiseType\": \"$noiseType\", \"noisePacket\": \"$noisePacket\", \"noiseDelay\": \"$noiseDelay\"}"

  @Test
  fun `parse - accepts a well formed catalogue`() {
    val parsed = AntiDpiStrategyCatalogue.parse(catalogueJson(rowsJson = row("one") + "," + row("two")))

    assertNotNull(parsed)
    assertEquals(AntiDpiStrategyCatalogue.SCHEMA, parsed.catalogueInfo?.schema)
    assertEquals(listOf("one", "two"), parsed.strategies.map { it.id })
  }

  @Test
  fun `parse - rejects a foreign schema`() {
    assertNull(AntiDpiStrategyCatalogue.parse(catalogueJson(schema = "someone.else.v9", rowsJson = row("one"))))
  }

  @Test
  fun `parse - rejects an empty row list`() {
    assertNull(AntiDpiStrategyCatalogue.parse(catalogueJson(rowsJson = "")))
  }

  @Test
  fun `parse - rejects a missing strategies field`() {
    val json = """{"catalogueInfo": {"schema": "${AntiDpiStrategyCatalogue.SCHEMA}", "version": "t"}}"""
    assertNull(AntiDpiStrategyCatalogue.parse(json))
  }

  @Test
  fun `parse - rejects duplicate ids`() {
    assertNull(AntiDpiStrategyCatalogue.parse(catalogueJson(rowsJson = row("dup") + "," + row("dup"))))
  }

  @Test
  fun `parse - rejects an inverted range`() {
    assertNull(AntiDpiStrategyCatalogue.parse(catalogueJson(rowsJson = row("one", length = "100-50"))))
  }

  @Test
  fun `parse - rejects packets that are neither tlshello nor a range`() {
    assertNull(AntiDpiStrategyCatalogue.parse(catalogueJson(rowsJson = row("one", packets = "oops"))))
  }

  @Test
  fun `parse - rejects a row with a missing field`() {
    val json =
      catalogueJson(
        rowsJson = """{"id": "one", "packets": "tlshello", "length": "50-100"}""",
      )
    assertNull(AntiDpiStrategyCatalogue.parse(json))
  }

  @Test
  fun `byId - hits, misses and null`() {
    val catalogue = AntiDpiStrategyCatalogue.BUILTIN

    assertEquals(AntiDpiStrategy.DEFAULT, catalogue.byId("default"))
    assertNull(catalogue.byId("nope"))
    assertNull(catalogue.byId(null))
  }

  @Test
  fun `rotatedFor - same seed always lands on the same row`() {
    val two =
      AntiDpiStrategyCatalogue(
        catalogueInfo = AntiDpiStrategyCatalogue.CatalogueInfo(schema = "t", version = "t"),
        strategies = listOf(AntiDpiStrategy.DEFAULT, AntiDpiStrategy.DEFAULT.copy(id = "alt")),
      )

    val first = two.rotatedFor("subscription-1|node a|1.2.3.4:443")
    val second = two.rotatedFor("subscription-1|node a|1.2.3.4:443")
    assertEquals(first.id, second.id)
    assertTrue(two.strategies.any { it.id == first.id })
  }

  @Test
  fun `rotatedFor - varied seeds spread over more than one row`() {
    val many =
      AntiDpiStrategyCatalogue(
        catalogueInfo = AntiDpiStrategyCatalogue.CatalogueInfo(schema = "t", version = "t"),
        strategies = (1..8).map { AntiDpiStrategy.DEFAULT.copy(id = "s$it") },
      )

    val picked = (1..10).map { many.rotatedFor("subscription-$it|node $it|10.0.0.$it:443").id }.distinct()
    assertTrue(picked.size > 1, "rotation degenerated to a single row: $picked")
  }

  @Test
  fun `shipped asset parses and carries the default row`() {
    // Unit tests run with the module directory as the working directory.
    val asset = File("src/main/assets/" + AntiDpiStrategyCatalogue.ASSET_NAME)
    assertTrue(asset.exists(), "missing asset ${asset.path}")

    val parsed = AntiDpiStrategyCatalogue.parse(asset.readText())
    assertNotNull(parsed, "shipped asset failed validation")
    assertNotNull(parsed.byId(AntiDpiStrategy.DEFAULT.id))
    assertTrue(parsed.strategies.size > 1, "shipped asset should carry alternatives")
  }
}
