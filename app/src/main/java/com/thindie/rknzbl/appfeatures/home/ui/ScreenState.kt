package com.thindie.rknzbl.appfeatures.home.ui

import androidx.compose.runtime.Immutable
import com.thindie.engine.core.ViewState
import com.thindie.rknzbl.domain.RebalanceState
import com.v2ray.ang.dto.ConnectionProfile

@Immutable
internal data class ScreenState(
  val connectedProfile: ConnectionProfile? = null,
  val profilesLoading: Boolean = false,
  val hasProfiles: Boolean = false,
  val nextBestProfileSeeking: Boolean = false,
  // True while the periodic auto-balance worker sweep holds the job: traffic controls are gated
  val autoBalancing: Boolean = false,
  val rebalanceState: RebalanceState = RebalanceState.NotLaunched,
  val screenVpnState: ScreenVpnState = ScreenVpnState.NotStarted,
  val vpnError: String? = null,
  val updateShown: Boolean = false,
) : ViewState

enum class ScreenVpnState {
  NotStarted,
  TurningOff,
  TurningOn,
  Running,
  Error,
}
