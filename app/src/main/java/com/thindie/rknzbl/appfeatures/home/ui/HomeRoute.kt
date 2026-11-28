package com.thindie.rknzbl.appfeatures.home.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.thindie.engine.core.RouteFactory
import com.thindie.engine.core.ServiceCommand
import com.thindie.engine.core.WorkState
import com.thindie.engine.core.sub
import com.thindie.engine.core.transition
import com.thindie.engine.uikit.Action
import com.thindie.rknzbl.R
import com.thindie.rknzbl.appfeatures.home.HomeSection
import com.thindie.rknzbl.application.work.GlobalJobManager
import com.thindie.rknzbl.application.work.GlobalJobManager.Companion.BALANCE_KEY
import com.thindie.rknzbl.application.work.GlobalJobManager.Companion.CONNECT_KEY
import com.thindie.rknzbl.application.work.GlobalJobManager.Companion.DISCONNECT_KEY
import com.thindie.rknzbl.application.work.GlobalJobManager.Companion.FETCH_KEY_HOME
import com.thindie.rknzbl.application.work.GlobalJobManager.Companion.NEXT_BEST_KEY
import com.thindie.rknzbl.appversion.AppVersionResolver
import com.thindie.rknzbl.domain.ConnectionProfileRepository
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterIsInstance
import kotlin.time.Duration.Companion.seconds

@Suppress("FunctionName", "MagicNumber")
internal fun HomeRoute(
  repository: ConnectionProfileRepository,
  globalJobManager: GlobalJobManager,
  context: Context,
  appVersionResolver: AppVersionResolver,
) = RouteFactory.create(
  id = "HomeFlow-home",
  initialState = ScreenState(),
  execute = { c: ScreenCommand, s: ScreenState ->
    when (c) {
      ScreenCommand.ToggleConnect -> {
        when (s.screenVpnState) {
          ScreenVpnState.NotStarted, ScreenVpnState.Error -> {
            if (s.hasProfiles) {
              globalJobManager.launchGlobal(CONNECT_KEY) {
                repository.asapProfile()
              }
            } else {
              globalJobManager.launchGlobal(FETCH_KEY_HOME) {
                repository.fetch(true)
                repository.asapProfile()
              }
            }
          }
          ScreenVpnState.TurningOff, ScreenVpnState.TurningOn -> null // busy: ignore taps
          ScreenVpnState.Running ->
            globalJobManager.launchGlobal(DISCONNECT_KEY) {
              repository.disconnect()
            }
        }
        null
      }

      ScreenCommand.RefreshProfiles -> {
        repository.fetch(true)
        null
      }

      ScreenCommand.NextBestProfile -> {
        globalJobManager.launchGlobal(NEXT_BEST_KEY) {
          repository.asapProfile()
        }
        null
      }
    }
  },
  section = HomeSection.Home,
  stateSink = { screenScope ->
    screenScope.sub(repository.connected).transition { state, connected ->
      state.copy(connectedProfile = connected)
    }

    screenScope.sub(globalJobManager.isRunning(FETCH_KEY_HOME)).transition { state, running ->
      state.copy(profilesLoading = running)
    }

    screenScope.sub(globalJobManager.isRunning(NEXT_BEST_KEY)).transition { state, seeking ->
      state.copy(nextBestProfileSeeking = seeking)
    }

    screenScope.sub(globalJobManager.isRunning(BALANCE_KEY)).transition { state, running ->
      state.copy(autoBalancing = running)
    }

    val connectRunning = globalJobManager.isRunning(CONNECT_KEY)
    screenScope.sub(connectRunning).transition { state, running ->
      if (running) state.copy(screenVpnState = ScreenVpnState.TurningOn) else state
    }

    val disconnectRunning = globalJobManager.isRunning(DISCONNECT_KEY)
    screenScope.sub(disconnectRunning).transition { state, running ->
      if (running) state.copy(screenVpnState = ScreenVpnState.TurningOff) else state
    }

    screenScope.sub(repository.vpnState).transition { state, vpn ->
      state.copy(
        screenVpnState =
          when (vpn) {
            is WorkState.Running -> ScreenVpnState.Running
            is WorkState.Idle -> ScreenVpnState.NotStarted
            is WorkState.Error -> ScreenVpnState.Error
          },
      )
    }

    screenScope.sub(repository.vpnState.filterIsInstance<WorkState.Error>())
      .transition(
        action = { _, _, vpn -> screenScope.sendEvent(ServiceCommand.UiEvent.SnackText(text = vpn.message)) },
      ) { state, vpn ->
        state.copy(
          vpnError = vpn.message,
        )
      }

    screenScope.sub(
      repository.stored.combine(repository.received) { stored, received ->
        (stored?.isNotEmpty() == true) || (received?.isNotEmpty() == true)
      },
    ).transition { state, hasProfiles ->
      state.copy(hasProfiles = hasProfiles)
    }

    screenScope.sub(appVersionResolver.remoteVersion.debounce(3.seconds)).transition(
      block = { state, remote ->
        if (!state.updateShown && appVersionResolver.isUpdateAvailable(remote)) {
          state.copy(updateShown = true)
        } else {
          state
        }
      },
      action = { s, ns, _ ->
        if (!s.updateShown && ns.updateShown) {
          screenScope.sendEvent(
            ServiceCommand.UiEvent.Snack(
              Action(
                listener = { openReleaseInBrowser(context) },
                resRef = R.string.app_version_update_snack,
              ),
              duration = 6.seconds,
            ),
          )
        }
      },
    )
  },
  routeContent = ::HomeScreenContent,
)

/** Opens [RELEASE_URL] in the default browser. Application context is enough with NEW_TASK. */
private fun openReleaseInBrowser(context: Context) {
  context.startActivity(
    Intent(Intent.ACTION_VIEW, Uri.parse(RELEASE_URL))
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
  )
}

/** Where a tap on the update prompt lands: the project's release page in the browser. */
private const val RELEASE_URL = "https://github.com/thindie/arkanzabel/releases"
