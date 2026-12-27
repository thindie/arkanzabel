package com.thindie.rknzbl.appfeatures.settings.data

import com.thindie.engine.uikit.ThemeSwitcher
import com.thindie.rknzbl.appfeatures.settings.data.theme.toChoice
import com.thindie.rknzbl.appfeatures.settings.data.theme.toStorageString
import com.thindie.rknzbl.domain.SettingsRepository
import com.v2ray.ang.AppConfig
import com.v2ray.ang.runtime.KeyValueStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull

/**
 * [SettingsRepository] backed by [KeyValueStorage].
 *
 * Every option is a [Setting]: a private [MutableStateFlow] seeded from storage, exposed to the UI
 * as a read-only [Flow]. A change is persisted immediately by [Setting.set] / [Setting.toggle],
 * which fixes two latent bugs of the previous inline pattern — a toggle was lost when no subscriber
 * was attached, and string setters could persist without updating the flow (or vice versa).
 */
class SettingsRepositoryImpl(
  private val storage: KeyValueStorage,
) : SettingsRepository {
  // --- Theme mode ---
  // Storage returns null until the user has ever touched settings; default to "auto" so callers get
  // an immediate non-null value instead of a flow that never emits.
  private val themeSetting =
    Setting<ThemeSwitcher.Choice>(
      read = { storage.getThemeMode()?.toChoice() ?: ThemeSwitcher.Choice.Auto },
      write = { storage.setThemeMode(it.toStorageString()) },
    )
  override val themeChoice: Flow<ThemeSwitcher.Choice> get() = themeSetting.flow

  // --- Auto-balance ---
  private val autoBalanceSetting =
    Setting<Boolean>(
      read = { storage.decodeSettingsBool(AppConfig.PREF_AUTO_BALANCE_ENABLED, false) },
      write = { storage.encodeSettings(AppConfig.PREF_AUTO_BALANCE_ENABLED, it) },
    )
  override val autoBalanceEnabled: Flow<Boolean> get() = autoBalanceSetting.flow

  override suspend fun toggleAutoBalance(enabled: Boolean) {
    autoBalanceSetting.set(enabled)
  }

  // --- Auto-balance cross-source fallback ---
  private val autoBalanceSourceFallbackSetting =
    Setting<Boolean>(
      read = { storage.decodeSettingsBool(AppConfig.PREF_AUTO_BALANCE_SOURCE_FALLBACK, false) },
      write = { storage.encodeSettings(AppConfig.PREF_AUTO_BALANCE_SOURCE_FALLBACK, it) },
    )
  override val autoBalanceSourceFallbackEnabled: Flow<Boolean> get() = autoBalanceSourceFallbackSetting.flow

  override suspend fun toggleAutoBalanceSourceFallback(enabled: Boolean) {
    autoBalanceSourceFallbackSetting.set(enabled)
  }

  // --- MUX support ---
  private val muxSetting =
    Setting<Boolean>(
      read = { storage.decodeSettingsBool(AppConfig.PREF_MUX_ENABLED, false) },
      write = { storage.encodeSettings(AppConfig.PREF_MUX_ENABLED, it) },
    )
  override val muxEnabled: Flow<Boolean> get() = muxSetting.flow

  override suspend fun toggleMux(enabled: Boolean) {
    muxSetting.set(enabled)
  }

  // --- Evasive anti-DPI support ---
  private val evasiveAntiDpiSetting =
    Setting<Boolean>(
      read = { storage.decodeSettingsBool(AppConfig.PREF_ANTI_DPI_EVASIVE, false) },
      write = { storage.encodeSettings(AppConfig.PREF_ANTI_DPI_EVASIVE, it) },
    )
  override val evasiveAntiDpiEnabled: Flow<Boolean> get() = evasiveAntiDpiSetting.flow

  override suspend fun toggleEvasiveAntiDpi(enabled: Boolean) {
    evasiveAntiDpiSetting.set(enabled)
  }

  // --- Speed notification support ---
  private val speedSetting =
    Setting<Boolean>(
      read = { storage.decodeSettingsBool(AppConfig.PREF_SPEED_ENABLED, false) },
      write = { storage.encodeSettings(AppConfig.PREF_SPEED_ENABLED, it) },
    )
  override val speedEnabled: Flow<Boolean?> get() = speedSetting.flow

  override suspend fun toggleSpeed(enabled: Boolean) {
    speedSetting.set(enabled)
  }

  // --- Language ---
  private val languageSetting =
    Setting<String>(
      read = { storage.decodeSettingsString(AppConfig.PREF_LANGUAGE).orEmpty() },
      write = { storage.encodeSettings(AppConfig.PREF_LANGUAGE, it) },
    )
  override val language: Flow<String> get() = languageSetting.flow.filterNotNull()

  override fun setLanguage(code: String) {
    languageSetting.set(code)
  }

  // --- Custom source URL support (redesigned design: presence of a non-blank URL means active) ---
  private val customSourceUrlSetting =
    Setting<String?>(
      read = { storage.getCustomSourceUrl() },
      write = { storage.setCustomSourceUrl(it) },
    )
  override val customSourceUrl: Flow<String?> get() = customSourceUrlSetting.flow

  /** Persists [url]; null/blank clears the key and disables the custom source. */
  override fun setCustomSourceUrl(url: String?) {
    customSourceUrlSetting.set(url)
  }

  // --- Parallel ping count (profile measurement concurrency) ---
  private val parallelPingSetting =
    Setting<Int>(
      read = { storage.decodeSettingsInt(AppConfig.PREF_PARALLEL_PING_COUNT, AppConfig.DEFAULT_PARALLEL_PING_COUNT) },
      write = { storage.encodeSettings(AppConfig.PREF_PARALLEL_PING_COUNT, it) },
    )
  override val parallelPingCount: Flow<Int> get() = parallelPingSetting.flow

  override fun setParallelPingCount(count: Int) {
    parallelPingSetting.set(clampParallelPing(count))
  }

  // --- ASAP series size (reachable profiles measured per cycle) ---
  private val asapSeriesSizeSetting =
    Setting<Int>(
      read = { storage.decodeSettingsInt(AppConfig.PREF_ASAP_SERIES_SIZE, AppConfig.DEFAULT_ASAP_SERIES_SIZE) },
      write = { storage.encodeSettings(AppConfig.PREF_ASAP_SERIES_SIZE, it) },
    )
  override val asapSeriesSize: Flow<Int> get() = asapSeriesSizeSetting.flow

  override fun setAsapSeriesSize(size: Int) {
    asapSeriesSizeSetting.set(clampAsapSeries(size))
  }

  // Keep the parallel-ping worker count within a sane range (>=1, capped so it cannot spawn more
  // ephemeral cores than there are profiles to measure).
  private fun clampParallelPing(count: Int): Int = count.coerceIn(AppConfig.MIN_PARALLEL_PING_COUNT, AppConfig.MAX_PARALLEL_PING_COUNT)

  // Keep the ASAP series length within a sane range.
  private fun clampAsapSeries(size: Int): Int = size.coerceIn(AppConfig.MIN_ASAP_SERIES_SIZE, AppConfig.MAX_ASAP_SERIES_SIZE)
}
