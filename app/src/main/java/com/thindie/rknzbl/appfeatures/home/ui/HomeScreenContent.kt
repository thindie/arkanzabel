package com.thindie.rknzbl.appfeatures.home.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.thindie.engine.core.ScreenScope
import com.thindie.engine.core.ServiceCommand
import com.thindie.engine.uikit.AppScreen
import com.thindie.engine.uikit.AppTheme
import com.thindie.engine.uikit.CircularProgress
import com.thindie.engine.uikit.VSpacer
import com.thindie.engine.uikit.WSpacer
import com.thindie.engine.uikit.surface
import com.thindie.rknzbl.R
import com.thindie.rknzbl.domain.RebalanceState
import com.v2ray.ang.dto.ConnectionProfile
import com.v2ray.ang.enums.Protocol

/**
 * Simple home screen: one big connect/disconnect button with pulse animation when connected.
 */
@Composable
internal fun HomeScreenContent(scope: ScreenScope<ScreenState, ScreenCommand>) {
  val state = scope.state.collectAsState().value
  val nextBestSeekingSnackText = stringResource(R.string.home_next_best_profile_seeking_snack)
  AppScreen(scope) {
    PullToRefreshBox(
      modifier = Modifier.fillMaxSize(),
      isRefreshing = scope.processing.value is ScreenCommand.RefreshProfiles,
      onRefresh = { scope.send(ScreenCommand.RefreshProfiles) },
    ) {
      Box(
        modifier =
          Modifier
            .background(AppTheme.colors.backgroundPrimary)
            .systemBarsPadding()
            .fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        // Animated nebula background, visible only when connected
        AnimatedVisibility(
          visible = state.connectedProfile != null,
          enter = fadeIn(animationSpec = tween(800)),
          exit = fadeOut(animationSpec = tween(600)),
        ) {
          NebulaBackground(modifier = Modifier.fillMaxSize())
        }

        HomeContent(
          state = state,
          onConnect = { scope.send(ScreenCommand.ToggleConnect) },
        )

        AnimatedVisibility(
          modifier =
            Modifier
              .padding(end = 16.dp, bottom = 24.dp)
              .surface(
                onClick = {
                  if (!state.nextBestProfileSeeking && !state.autoBalancing) {
                    run {
                      scope.send(ScreenCommand.NextBestProfile)
                      scope.sendEvent(ServiceCommand.UiEvent.SnackText(text = nextBestSeekingSnackText))
                    }
                  }
                },
              )
              .align(Alignment.BottomEnd),
          visible = state.connectedProfile != null && !state.profilesLoading,
          enter = fadeIn(animationSpec = tween(300)),
          exit = fadeOut(animationSpec = tween(200)),
        ) {
          if (state.nextBestProfileSeeking) {
            CircularProgress(
              modifier =
                Modifier
                  .background(
                    color = AppTheme.colors.successPrimary.copy(alpha = 0.05f),
                  )
                  .padding(
                    horizontal = 24.dp,
                    vertical = 32.dp,
                  )
                  .size(24.dp),
              color = AppTheme.colors.successPrimary,
            )
          } else {
            Icon(
              modifier =
                Modifier
                  .background(
                    color = AppTheme.colors.successPrimary.copy(alpha = 0.05f),
                  )
                  .padding(
                    horizontal = 24.dp,
                    vertical = 32.dp,
                  )
                  .size(24.dp),
              painter = painterResource(R.drawable.ic_chevron_right_24),
              contentDescription = null,
              tint = AppTheme.colors.successPrimary,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun HomeContent(
  state: ScreenState,
  onConnect: () -> Unit,
) {
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    VSpacer(24.dp)
    AnimatedVisibility(
      modifier = Modifier.padding(horizontal = 16.dp),
      visible = state.rebalanceState !is RebalanceState.NotLaunched,
      enter = fadeIn(animationSpec = tween(300)),
      exit = fadeOut(animationSpec = tween(200)),
    ) {
      RebalanceBanner(state = state.rebalanceState)
    }
    WSpacer()
    if (state.connectedProfile != null) {
      Text(
        text = stringResource(R.string.home_connected),
        style = AppTheme.typography.labelMedium,
        color = AppTheme.colors.successPrimary,
      )
      Text(
        text = state.connectedProfile.remarks.ifEmpty { "${state.connectedProfile.server}:${state.connectedProfile.serverPort}" },
        style = AppTheme.typography.bodySmall,
        color = AppTheme.colors.contentSecondary,
      )
    }
    ConnectButton(state = state, onClick = onConnect)
    WSpacer()
  }
}

@Composable
internal fun ConnectButton(
  state: ScreenState,
  onClick: () -> Unit,
) {
  val isConnected = state.connectedProfile != null && state.screenVpnState == ScreenVpnState.Running
  val isWorking =
    state.profilesLoading ||
      state.autoBalancing ||
      state.screenVpnState == ScreenVpnState.TurningOn ||
      state.screenVpnState == ScreenVpnState.TurningOff
  val hasError = state.screenVpnState == ScreenVpnState.Error
  val showEmpty = !isConnected && !isWorking && !hasError && !state.hasProfiles
  val targetScale = if (isConnected) 1.05f else 1f
  val scale =
    animateFloatAsState(
      targetValue = targetScale,
      animationSpec = spring(dampingRatio = 0.6f),
      label = "scale",
    ).value

  val borderColor =
    when {
      isConnected -> AppTheme.colors.successPrimary
      hasError -> AppTheme.colors.errorPrimary
      showEmpty -> AppTheme.colors.contentSecondary
      else -> AppTheme.colors.accentPrimary
    }
  val bgColor = if (isConnected) AppTheme.colors.successPrimary.copy(alpha = 0.15f) else AppTheme.colors.backgroundSecondary

  Box(
    modifier =
      Modifier
        .size(160.dp)
        .scale(scale)
        .surface(
          border = BorderStroke(2.dp, borderColor),
          shape = CircleShape,
          // Tappable in Error state: a tap retries the connect.
          onClick = onClick.takeIf { !isWorking },
          backgroundColor = bgColor,
        ),
    contentAlignment = Alignment.Center,
  ) {
    if (isWorking) {
      CircularProgressIndicator(color = borderColor, modifier = Modifier.size(48.dp))
    } else {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
          painter = painterResource(id = R.drawable.ic_home_24),
          contentDescription = null,
          tint = borderColor,
          modifier = Modifier.size(48.dp),
        )
        VSpacer(8.dp)
        Text(
          text =
            when {
              isConnected -> stringResource(R.string.home_btn_disconnect)
              hasError -> stringResource(R.string.home_vpn_connection_error)
              showEmpty -> stringResource(R.string.home_no_profiles_cache)
              else -> stringResource(R.string.home_btn_connect)
            },
          style = AppTheme.typography.labelLarge,
          color = borderColor,
        )
      }
    }
  }
}

@Composable
private fun RebalanceBanner(state: RebalanceState) {
  val backgroundColor =
    when (state) {
      is RebalanceState.Running -> AppTheme.colors.accentPrimary.copy(alpha = 0.12f)
      is RebalanceState.Switched -> AppTheme.colors.successPrimary.copy(alpha = 0.12f)
      is RebalanceState.Error -> AppTheme.colors.errorPrimary.copy(alpha = 0.12f)
      else -> AppTheme.colors.backgroundSecondary
    }
  val textColor =
    when (state) {
      is RebalanceState.Running -> AppTheme.colors.accentPrimary
      is RebalanceState.Switched -> AppTheme.colors.successPrimary
      is RebalanceState.Error -> AppTheme.colors.errorPrimary
      else -> AppTheme.colors.contentSecondary
    }
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .surface(
          shape = RoundedCornerShape(16.dp),
          backgroundColor = backgroundColor,
          shadowElevation = 0f,
          onClick = null,
        )
        .padding(horizontal = 16.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (state is RebalanceState.Running) {
      CircularProgress(modifier = Modifier.size(20.dp), color = textColor)
    }
    Text(
      text =
        when (state) {
          is RebalanceState.Running -> stringResource(R.string.home_rebalance_running)
          is RebalanceState.Switched -> stringResource(R.string.home_rebalance_switched)
          is RebalanceState.KeptCurrent -> stringResource(R.string.home_rebalance_kept)
          is RebalanceState.NoReachable -> stringResource(R.string.home_rebalance_no_reachable)
          is RebalanceState.Error -> stringResource(R.string.home_rebalance_error, state.message)
          is RebalanceState.NotLaunched -> ""
        },
      style = AppTheme.typography.bodySmall,
      color = textColor,
    )
  }
}

@Preview(showBackground = true)
@Composable
private fun RebalanceBannerRunningPreview() {
  AppTheme {
    RebalanceBanner(state = RebalanceState.Running)
  }
}

@Preview(showBackground = true)
@Composable
private fun RebalanceBannerSwitchedPreview() {
  AppTheme {
    RebalanceBanner(state = RebalanceState.Switched)
  }
}

@Preview(showBackground = true)
@Composable
private fun RebalanceBannerErrorPreview() {
  AppTheme {
    RebalanceBanner(state = RebalanceState.Error(message = "Connection failed"))
  }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenRebalanceSwitchedPreview() {
  AppTheme {
    Box(
      modifier =
        Modifier
          .background(AppTheme.colors.backgroundPrimary)
          .systemBarsPadding()
          .fillMaxSize(),
      contentAlignment = Alignment.Center,
    ) {
      HomeContent(
        state =
          ScreenState(
            screenVpnState = ScreenVpnState.Running,
            connectedProfile = ConnectionProfile(protocol = Protocol.Vmess, subscriptionId = "test", remarks = "Test Server"),
            rebalanceState = RebalanceState.Switched,
          ),
        onConnect = {},
      )
    }
  }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenRebalanceRunningPreview() {
  AppTheme {
    Box(
      modifier =
        Modifier
          .background(AppTheme.colors.backgroundPrimary)
          .systemBarsPadding()
          .fillMaxSize(),
      contentAlignment = Alignment.Center,
    ) {
      HomeContent(
        state =
          ScreenState(
            screenVpnState = ScreenVpnState.Running,
            autoBalancing = true,
            connectedProfile = ConnectionProfile(protocol = Protocol.Vmess, subscriptionId = "test", remarks = "Test Server"),
            rebalanceState = RebalanceState.Running,
          ),
        onConnect = {},
      )
    }
  }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenRebalanceErrorPreview() {
  AppTheme {
    Box(
      modifier =
        Modifier
          .background(AppTheme.colors.backgroundPrimary)
          .systemBarsPadding()
          .fillMaxSize(),
      contentAlignment = Alignment.Center,
    ) {
      HomeContent(
        state =
          ScreenState(
            screenVpnState = ScreenVpnState.Running,
            connectedProfile = ConnectionProfile(protocol = Protocol.Vmess, subscriptionId = "test", remarks = "Test Server"),
            rebalanceState = RebalanceState.Error(message = "Connection failed"),
          ),
        onConnect = {},
      )
    }
  }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenNoProfilesPreview() {
  AppTheme {
    ConnectButton(state = ScreenState(hasProfiles = false)) {}
  }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenConnectPreview() {
  AppTheme {
    ConnectButton(state = ScreenState(hasProfiles = true)) {}
  }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenConnectedPreview() {
  AppTheme {
    ConnectButton(
      state =
        ScreenState(
          screenVpnState = ScreenVpnState.Running,
          connectedProfile = ConnectionProfile(protocol = Protocol.Vmess, subscriptionId = "test", remarks = "Test Server"),
        ),
    ) {}
  }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenMeasuringPreview() {
  AppTheme {
    ConnectButton(state = ScreenState(profilesLoading = true)) {}
  }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenConnectingPreview() {
  AppTheme {
    ConnectButton(state = ScreenState(screenVpnState = ScreenVpnState.TurningOn)) {}
  }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenErrorPreview() {
  AppTheme {
    ConnectButton(state = ScreenState(screenVpnState = ScreenVpnState.Error, vpnError = "Connection failed")) {}
  }
}
