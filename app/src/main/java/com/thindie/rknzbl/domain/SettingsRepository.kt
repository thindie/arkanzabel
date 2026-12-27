package com.thindie.rknzbl.domain

import com.thindie.engine.uikit.ThemeSwitcher
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
  val autoBalanceEnabled: Flow<Boolean>

  suspend fun toggleAutoBalance(enabled: Boolean)

  val autoBalanceSourceFallbackEnabled: Flow<Boolean>

  suspend fun toggleAutoBalanceSourceFallback(enabled: Boolean)

  val themeChoice: Flow<ThemeSwitcher.Choice>

  val muxEnabled: Flow<Boolean>

  suspend fun toggleMux(enabled: Boolean)

  // --- Evasive anti-DPI ---

  /**
   * Evasive anti-DPI mode. Toggling it changes how the core builds TLS handshakes, so delays
   * measured earlier become stale; the caller is responsible for re-measuring.
   */
  val evasiveAntiDpiEnabled: Flow<Boolean>

  suspend fun toggleEvasiveAntiDpi(enabled: Boolean)

  val speedEnabled: Flow<Boolean?>

  suspend fun toggleSpeed(enabled: Boolean)

  val language: Flow<String?>

  fun setLanguage(code: String)

  // Custom source URL (redesigned design): presence of a non-blank URL means the source is active.

  val customSourceUrl: Flow<String?>

  /** Persists [url]; null/blank clears it and disables the custom source. */
  fun setCustomSourceUrl(url: String?)

  // --- Profile measurement tuning ---

  /** Number of profiles pinged in parallel during measurement. */
  val parallelPingCount: Flow<Int>

  fun setParallelPingCount(count: Int)

  /** Number of reachable profiles measured per ASAP cycle (the series length). */
  val asapSeriesSize: Flow<Int>

  fun setAsapSeriesSize(size: Int)
}
