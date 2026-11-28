package com.thindie.rknzbl.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.thindie.engine.core.Log
import com.thindie.rknzbl.application.Application
import com.thindie.rknzbl.error.AppError
import com.v2ray.ang.AppConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Debug-only adb entry point for the anti-DPI strategy sweep: no UI trigger exists yet, so a
 * connected device runs
 * `am broadcast -n com.thindie.rknzbl.debug/.debug.AntiDpiSweepDebugReceiver`
 * to sweep the currently connected profile, or the first available one. This source set is not
 * packaged into release builds.
 */
class AntiDpiSweepDebugReceiver : BroadcastReceiver() {
  override fun onReceive(
    context: Context,
    intent: Intent,
  ) {
    val app = context.applicationContext as? Application ?: return
    val scope = app.applicationScope
    val repository = scope.connectionProfileRepository
    scope.coroutineScope.launch {
      if (intent.getBooleanExtra(EXTRA_DISCONNECT, false)) {
        Log.i({ "anti-DPI sweep: disconnecting first" }, AppConfig.TAG)
        repository.disconnect()
      }
      val forceFetch = intent.getBooleanExtra(EXTRA_FORCE_FETCH, false)
      if (forceFetch ||
        repository.received.first()?.isNotEmpty() != true && repository.stored.first()?.isNotEmpty() != true
      ) {
        Log.i({ "anti-DPI sweep: fetching profiles from source first" }, AppConfig.TAG)
        repository.fetch(force = true)
      }
      val target =
        repository.connected.first()
          ?: repository.stored.first()?.firstOrNull()
          ?: repository.received.first()?.firstOrNull()
      if (target == null) {
        Log.w({ "anti-DPI sweep: no profile available" }, AppConfig.TAG)
        return@launch
      }
      Log.i({ "anti-DPI sweep: starting for ${target.subscriptionId}" }, AppConfig.TAG)
      try {
        val outcome = repository.sweepAntiDpiStrategy(target)
        Log.i({ "anti-DPI sweep: winner ${outcome?.winnerId ?: "none"}" }, AppConfig.TAG)
      } catch (appError: AppError) {
        Log.e({ "anti-DPI sweep: failed with ${appError::class.simpleName}" }, AppConfig.TAG, appError)
      }
    }
  }

  private companion object {
    /** `--ez force_fetch true` re-pulls the source even when a stale profile list is cached. */
    const val EXTRA_FORCE_FETCH = "force_fetch"

    /** `--ez disconnect true` stops a running VPN so the sweep starts from a fresh connect. */
    const val EXTRA_DISCONNECT = "disconnect"
  }
}
