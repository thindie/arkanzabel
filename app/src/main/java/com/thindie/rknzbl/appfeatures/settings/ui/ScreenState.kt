package com.thindie.rknzbl.appfeatures.settings.ui

import androidx.compose.runtime.Immutable
import com.thindie.engine.core.Section
import com.thindie.engine.core.ViewState
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.WebDavConfig

@Immutable
internal data class ScreenState(
  val section: Section = Section.Leaf,
  val autosaveEnabled: Boolean? = null,
  // Periodic profile auto-balance worker switch, default off
  val autoBalanceEnabled: Boolean? = null,
  // When the active source pool is fully dead, switch to another built-in source of the same
  // routing policy. Only meaningful while auto-balance is on; default off.
  val autoBalanceSourceFallbackEnabled: Boolean? = null,
  val muxEnabled: Boolean? = null,
  // Evasive anti-DPI mode: fragmentation + noise + browser fingerprint on TLS/Reality handshakes
  val evasiveAntiDpiEnabled: Boolean? = null,
  // True while profile delays are being re-measured after an anti-DPI mode change
  val remeasureInProgress: Boolean = false,
  val isLocalSave: Boolean? = null,
  val language: String? = null,
  val legacyRestart: Boolean = false,
  val speedEnabled: Boolean? = null,
  // Presence of a non-blank URL means the custom source is active
  val customSourceUrl: String? = null,
  // WebDAV storage config; null means the endpoint is not configured
  val webDavConfig: WebDavConfig? = null,
  // When true, built-in server settings are used and any stored manual config is ignored for display
  val webDavUseDefaults: Boolean = false,
  // Number of profiles pinged in parallel during measurement (settings feature)
  val parallelPingCount: Int = AppConfig.DEFAULT_PARALLEL_PING_COUNT,
  // Number of reachable profiles checked per ASAP cycle, i.e. the series length (settings feature)
  val asapSeriesSize: Int = AppConfig.DEFAULT_ASAP_SERIES_SIZE,
) : ViewState
