package com.thindie.rknzbl.application.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.thindie.engine.core.WorkState
import com.thindie.rknzbl.domain.ConnectionProfileRepository
import com.v2ray.ang.AppConfig
import com.v2ray.ang.runtime.KeyValueStorage
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

class ProfileBalanceWorker(
  appContext: Context,
  params: WorkerParameters,
  private val repository: ConnectionProfileRepository,
  private val globalJobManager: GlobalJobManager,
) : CoroutineWorker(appContext, params) {
  override suspend fun doWork(): Result {
    if (!KeyValueStorage.decodeSettingsBool(AppConfig.PREF_AUTO_BALANCE_ENABLED, false)) {
      return Result.success()
    }

    if (!KeyValueStorage.isVpnSessionActive()) {
      return Result.success()
    }

    if (repository.vpnState.first() !is WorkState.Running) {
      return Result.success()
    }

    val sessionStartMs = KeyValueStorage.getVpnSessionStartEpochMs()
    if (sessionStartMs <= 0L) {
      return Result.success()
    }
    val elapsed = System.currentTimeMillis() - sessionStartMs
    if (elapsed < AppConfig.AUTO_BALANCE_MIN_SESSION_MS) {
      return Result.success()
    }

    val interactiveKeys =
      listOf(
        GlobalJobManager.CONNECT_KEY,
        GlobalJobManager.DISCONNECT_KEY,
        GlobalJobManager.NEXT_BEST_KEY,
        GlobalJobManager.PING_KEY,
        GlobalJobManager.FETCH_KEY,
        GlobalJobManager.FETCH_KEY_HOME,
        GlobalJobManager.BALANCE_KEY,
      )
    if (interactiveKeys.any { globalJobManager.isRunningSync(it) }) {
      return Result.success()
    }

    val failed = AtomicBoolean(false)
    val job =
      globalJobManager.launchGlobal(GlobalJobManager.BALANCE_KEY) {
        try {
          repository.fetch(false)
          repository.rebalance()
        } catch (cancellation: CancellationException) {
          throw cancellation
        } catch (e: Exception) {
          failed.set(true)
          repository.reportRebalanceFailure(e.message ?: "Auto-balance failed")
        }
      } ?: return Result.success()
    job.join()
    return if (failed.get()) Result.retry() else Result.success()
  }
}
