package com.thindie.rknzbl.application.work

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.annotations.TestOnly

class GlobalJobManager(private val coroutineScope: CoroutineScope) {
  private val jobs = MutableStateFlow<Map<Any, Job>>(mutableMapOf())

  // Cold view over the registry. Since [jobs] is a MutableStateFlow, a subscriber attaching while
  // a task runs receives the current status as its first emission, so no shared hot wrapper is
  // needed and nothing stays attached to the application scope after the subscriber is gone.
  fun isRunning(key: Any): Flow<Boolean> = jobs.map { it[key] != null }

  @TestOnly
  fun isRunningSync(key: Any) = jobs.value[key] != null

  fun launchGlobal(
    key: Any,
    block: suspend () -> Unit,
  ): Job? {
    if (jobs.value.containsKey(key)) return null
    val job = coroutineScope.launch { block() }
    jobs.update { current ->
      if (current.containsKey(key)) current else current + (key to job)
    }
    // Checked before registering the completion handler: a fast-completed job's handler only fires
    // at registration, so the entry is still in the map here. If it is not ours, another launch
    // won the race and this job is dropped.
    if (jobs.value[key] !== job) {
      job.cancel()
      return null
    }
    // Registered after insertion: for an already-completed job this fires immediately,
    // so a fast-failing task never leaves a stale entry behind.
    job.invokeOnCompletion {
      jobs.update { current ->
        if (current[key] === job) current - key else current
      }
    }
    return job
  }

  fun cancel(key: Any) {
    val job = jobs.value[key] ?: return
    job.cancel()
    // Remove synchronously so a relaunch with the same key is not blocked by the dying entry.
    jobs.update { current ->
      if (current[key] === job) current - key else current
    }
  }

  companion object {
    const val FETCH_KEY = "profiles-fetch"
    const val FETCH_KEY_HOME = "profiles-fetch-home"
    const val CONNECT_KEY = "vpn-connect"
    const val PING_KEY = "ping-profiles"
    const val NEXT_BEST_KEY = "next-best-profile-vpn-connect"
    const val DISCONNECT_KEY = "vpn-disconnect"
    const val BALANCE_KEY = "auto-balance-profiles"
  }
}
