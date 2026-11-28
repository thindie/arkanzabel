package com.v2ray.ang.dto

import android.content.Context
import com.thindie.engine.core.Log
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.Utils

/**
 * The fragment-and-noise combinations evasive anti-DPI mode can pick from, shipped as a versioned
 * asset rather than hardcoded in the config builder. The layout follows the catalogue-as-data shape
 * of zapret-style strategy catalogues: an info header plus strategy rows. The rows themselves are
 * written in the parameter space Xray's `freedom` fragment actually supports: chunk ranges, chunk
 * intervals and noise records. Raw TCP tricks such as timestamp or sequence rewriting stay outside
 * what a [android.net.VpnService] tunnel can express, so they are not modelled here.
 *
 * A missing or malformed asset never takes the tunnel down: [current] answers with [BUILTIN], the
 * single combination that shipped before the catalogue existed.
 */
data class AntiDpiStrategyCatalogue(
  val catalogueInfo: CatalogueInfo?,
  val strategies: List<AntiDpiStrategy>,
) {
  data class CatalogueInfo(
    val schema: String,
    val version: String,
  )

  /** The row with [id], or null when the catalogue does not carry it. */
  fun byId(id: String?): AntiDpiStrategy? = id?.let { wanted -> strategies.firstOrNull { it.id == wanted } }

  /**
   * Deterministic rotation over the catalogue for one profile seed, the same bucketing as
   * [EvasiveFingerprint.forSeed] so both evasive axes stay stable per profile.
   */
  fun rotatedFor(seed: String): AntiDpiStrategy = strategies[rotateIndex(seed, strategies.size)]

  companion object {
    /** Asset holding the shipped rows, next to the config templates at the assets root. */
    const val ASSET_NAME = "anti_dpi_strategies.json"

    /** JSON schema id this loader accepts; bump it together with any row-shape change. */
    const val SCHEMA = "arkanzabel.anti-dpi.catalogue.v1"

    /** Today's known-good combination, and the whole catalogue until the asset is loaded. */
    val BUILTIN =
      AntiDpiStrategyCatalogue(
        catalogueInfo = CatalogueInfo(schema = SCHEMA, version = "builtin"),
        strategies = listOf(AntiDpiStrategy.DEFAULT),
      )

    private const val MAX_STRATEGIES = 64
    private val RANGE = Regex("^(\\d+)-(\\d+)$")

    private var cached: AntiDpiStrategyCatalogue? = null

    /** Catalogue config builds resolve strategies from: the asset once read, otherwise [BUILTIN]. */
    val current: AntiDpiStrategyCatalogue
      get() = cached ?: BUILTIN

    /**
     * Reads and caches the asset on first use. Called from the config-template entry point where a
     * [Context] is available, mirroring how the base config asset itself is cached. A broken asset
     * keeps [current] on [BUILTIN] and is reported rather than fatal.
     */
    fun initialize(context: Context) {
      if (cached != null) return
      val parsed =
        Utils.readTextFromAssets(context, ASSET_NAME)
          .takeIf { it.isNotBlank() }
          ?.let { parse(it) }
      if (parsed == null) {
        Log.e({ "anti-DPI strategy catalogue missing or invalid; using builtin" }, AppConfig.TAG)
        return
      }
      cached = parsed
      Log.i({ "anti-DPI catalogue ${parsed.catalogueInfo?.version}: ${parsed.strategies.size} strategies" }, AppConfig.TAG)
    }

    /**
     * Parses and validates catalogue JSON: schema match, non-empty rows, unique ids, sane `min-max`
     * ranges, and packets that are either `tlshello` or a count range. Null on any violation so a
     * bad release asset falls back to [BUILTIN] instead of producing a broken tunnel config.
     */
    fun parse(json: String): AntiDpiStrategyCatalogue? {
      val parsed = JsonUtil.fromJsonOrNull(json, AntiDpiStrategyCatalogue::class.java) ?: return null
      val info = parsed.catalogueInfo ?: return null
      if (info.schema != SCHEMA) return null
      val rows: List<AntiDpiStrategy>? = parsed.strategies
      if (rows.isNullOrEmpty() || rows.size > MAX_STRATEGIES) return null
      if (rows.map { it.id }.distinct().size != rows.size) return null
      if (rows.any { !isValid(it) }) return null
      return parsed
    }

    private fun isValid(strategy: AntiDpiStrategy): Boolean {
      // Gson populates fields by reflection, so every declared-non-blank String can still arrive
      // null from hand-edited JSON.
      val values: List<String?> =
        listOf(
          strategy.id,
          strategy.packets,
          strategy.length,
          strategy.interval,
          strategy.noiseType,
          strategy.noisePacket,
          strategy.noiseDelay,
        )
      if (values.any { it.isNullOrEmpty() }) return false
      return (strategy.packets == AntiDpiStrategy.PACKETS_TLS_HELLO || isValidRange(strategy.packets)) &&
        isValidRange(strategy.length) &&
        isValidRange(strategy.interval) &&
        isValidRange(strategy.noisePacket) &&
        isValidRange(strategy.noiseDelay)
    }

    private fun isValidRange(value: String): Boolean {
      val match = RANGE.matchEntire(value) ?: return false
      val (low, high) = match.destructured
      return low.toLong() <= high.toLong()
    }
  }
}
