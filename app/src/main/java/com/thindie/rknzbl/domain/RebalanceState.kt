package com.thindie.rknzbl.domain

import androidx.compose.runtime.Immutable

@Immutable
sealed interface RebalanceState {
  @Immutable
  data object NotLaunched : RebalanceState

  @Immutable
  data object Running : RebalanceState

  @Immutable
  data object Switched : RebalanceState

  @Immutable
  data object KeptCurrent : RebalanceState

  @Immutable
  data object NoReachable : RebalanceState

  @Immutable
  data class Error(val message: String) : RebalanceState
}
