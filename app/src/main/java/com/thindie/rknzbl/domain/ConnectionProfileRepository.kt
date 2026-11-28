package com.thindie.rknzbl.domain

import com.thindie.engine.core.WorkState
import com.v2ray.ang.dto.ConnectionProfile
import kotlinx.coroutines.flow.Flow

interface ConnectionProfileRepository {
  suspend fun read(): List<ConnectionProfile>

  suspend fun save(guid: String): Boolean

  suspend fun delete(profile: ConnectionProfile)

  suspend fun saveAuto(guid: String)

  fun invalidateCaches()

  /**
   * Drops measured delays (and the ASAP skip list) without touching the profile lists themselves.
   * Used when the anti-DPI mode changes: delays measured under the previous mode are no longer
   * comparable, so they must be re-taken rather than reused.
   */
  fun invalidateMeasuredCaches()

  fun invalidateStoredCache()

  // VPN service operations
  suspend fun connect(profile: ConnectionProfile)

  suspend fun disconnect()

  val vpnState: Flow<WorkState>

  suspend fun fetch(force: Boolean)

  val received: Flow<List<ConnectionProfile>?>
  val stored: Flow<List<ConnectionProfile>?>

  val connected: Flow<ConnectionProfile?>

  val measured: Flow<List<ConnectionProfile>?>

  suspend fun ping()

  fun isLocalStorage(): Boolean

  suspend fun asapProfile()

  /**
   * Re-measures profiles and hot-switches the running VPN to a materially faster one, applying
   * hysteresis so ping jitter never triggers a switch. Returns whether a switch was made.
   */
  suspend fun rebalance(): Boolean
}
