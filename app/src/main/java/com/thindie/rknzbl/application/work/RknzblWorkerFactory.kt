package com.thindie.rknzbl.application.work

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.thindie.rknzbl.application.di.ApplicationScope

class RknzblWorkerFactory(
  private val applicationScope: ApplicationScope,
) : WorkerFactory() {
  override fun createWorker(
    appContext: Context,
    workerClassName: String,
    workerParameters: WorkerParameters,
  ): ListenableWorker? {
    when (workerClassName) {
      ActiveProfileAutoSaveWorker::class.java.name -> {
        return ActiveProfileAutoSaveWorker(
          appContext = appContext,
          params = workerParameters,
          repository = applicationScope.connectionProfileRepository,
        )
      }

      ProfileBalanceWorker::class.java.name -> {
        return ProfileBalanceWorker(
          appContext = appContext,
          params = workerParameters,
          repository = applicationScope.connectionProfileRepository,
          globalJobManager = applicationScope.globalJobManager,
        )
      }

      else -> return null
    }
  }
}
