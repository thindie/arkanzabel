package com.thindie.rknzbl.domain

import com.thindie.engine.core.WorkState
import com.v2ray.ang.dto.ConnectionProfile
import com.v2ray.ang.dto.SweepOutcome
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

  /**
   * Probes every shipped anti-DPI strategy against one profile through the ephemeral-core measure
   * path and stamps the winner into the profile's own JSON: the stored copy and the in-memory
   * source-list copy, so the next connect of that profile resolves to the measured strategy.
   * Null when the VPN required for measuring cannot be started.
   */
  suspend fun sweepAntiDpiStrategy(profile: ConnectionProfile): SweepOutcome?

  fun isLocalStorage(): Boolean

  suspend fun asapProfile()

  suspend fun rebalance(): Boolean
}
