package com.thindie.rknzbl.application.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.thindie.rknzbl.domain.ConnectionProfileRepository
import com.v2ray.ang.AppConfig
import com.v2ray.ang.runtime.KeyValueStorage

/**
 * Periodic profile auto-balance. While a VPN session is active and the user enabled the setting,
 * re-measures the source profiles and hot-switches the tunnel to a materially faster one
 * (hysteresis lives in the repository). The sweep runs as a [GlobalJobManager] job under
 * [GlobalJobManager.BALANCE_KEY] so it participates in the app-wide job dedup and the Home screen
 * can gate its traffic controls on the same key; the worker just joins the job and exits.
 */
class ProfileBalanceWorker(
  appContext: Context,
  params: WorkerParameters,
  private val repository: ConnectionProfileRepository,
  private val globalJobManager: GlobalJobManager,
) : CoroutineWorker(appContext, params) {
  override suspend fun doWork(): Result {
    val enabledRaw =
      KeyValueStorage.decodeSettingsString(AppConfig.PREF_AUTO_BALANCE_ENABLED, "0")
    if (enabledRaw != "1") {
      return Result.success()
    }

    if (!KeyValueStorage.isVpnSessionActive()) {
      return Result.success()
    }

    // A session younger than the minimum has no stable baseline yet: the user may have just
    // picked this profile manually, and early pings are the noisiest.
    val sessionStartMs = KeyValueStorage.getVpnSessionStartEpochMs()
    if (sessionStartMs <= 0L) {
      return Result.success()
    }
    val elapsed = System.currentTimeMillis() - sessionStartMs
    if (elapsed < AppConfig.AUTO_BALANCE_MIN_SESSION_MS) {
      return Result.success()
    }

    // Never race interactive VPN operations or UI measurement sweeps; the next tick retries.
    val interactiveKeys =
      listOf(
        GlobalJobManager.CONNECT_KEY,
        GlobalJobManager.DISCONNECT_KEY,
        GlobalJobManager.NEXT_BEST_KEY,
        GlobalJobManager.PING_KEY,
        GlobalJobManager.FETCH_KEY,
        GlobalJobManager.FETCH_KEY_HOME,
      )
    if (interactiveKeys.any { globalJobManager.isRunningSync(it) }) {
      return Result.success()
    }

    val job =
      globalJobManager.launchGlobal(GlobalJobManager.BALANCE_KEY) {
        repository.fetch(false)
        repository.rebalance()
      } ?: return Result.success()
    job.join()
    return Result.success()
  }
}
