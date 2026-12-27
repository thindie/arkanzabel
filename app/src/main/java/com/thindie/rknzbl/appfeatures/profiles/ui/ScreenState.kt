package com.thindie.rknzbl.appfeatures.profiles.ui

import androidx.compose.runtime.Immutable
import com.thindie.engine.core.ViewState
import com.v2ray.ang.dto.ConnectionProfile

@Immutable
data class ScreenState(
  val profiles: List<ConnectionProfile> = emptyList(),
  val connectedProfile: ConnectionProfile? = null,
  val profilesLoading: Boolean = false,
  val pingInProgress: Boolean = false,
  val serviceConnection: Boolean = false,
) : ViewState
