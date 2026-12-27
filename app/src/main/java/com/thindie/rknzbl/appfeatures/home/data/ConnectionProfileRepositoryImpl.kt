package com.thindie.rknzbl.appfeatures.home.data

import com.thindie.engine.core.Cache
import com.thindie.engine.core.Log
import com.thindie.engine.core.WorkState
import com.thindie.rknzbl.appfeatures.settings.data.source.ProfileSourcePresets
import com.thindie.rknzbl.appfeatures.settings.data.source.SourceKind
import com.thindie.rknzbl.appfeatures.settings.data.source.SourceMirrorResolver
import com.thindie.rknzbl.domain.ConnectionProfileRepository
import com.thindie.rknzbl.domain.RebalanceState
import com.thindie.rknzbl.error.AppError
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.AntiDpiStrategy
import com.v2ray.ang.dto.AntiDpiStrategyCatalogue
import com.v2ray.ang.dto.ConnectionProfile
import com.v2ray.ang.dto.StrategyProbe
import com.v2ray.ang.dto.SweepOutcome
import com.v2ray.ang.dto.scoreSweep
import com.v2ray.ang.runtime.KeyValueStorage
import com.v2ray.ang.runtime.ProfileUriParser
import com.v2ray.ang.util.JsonUtil
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

class ConnectionProfileRepositoryImpl(
  private val storage: KeyValueStorage,
  private val httpGateway: ProfileHttpGateway,
  private val vpnGateway: VpnServiceGateway,
  private val mirrorResolver: SourceMirrorResolver,
  private val antiDpiCatalogue: () -> AntiDpiStrategyCatalogue = { AntiDpiStrategyCatalogue.current },
) : ConnectionProfileRepository {
  private val cacheLock: Any = Any()
  private val profilesInMemoryCache = mutableMapOf<String, Cache<List<ConnectionProfile>?>>()

  // Bumped on every [profilesInMemoryCache] mutation so the derived flows re-read current values.
  private val cacheVersion = MutableStateFlow(0)

  private fun cacheValueSyncInternal(k: String): List<ConnectionProfile>? {
    return synchronized(cacheLock) { profilesInMemoryCache[k]?.value?.value }
  }

  private fun setCacheInternal(
    k: String,
    v: List<ConnectionProfile>,
  ) {
    synchronized(cacheLock) {
      val current = profilesInMemoryCache[k]
      if (current != null) {
        current.updateValue { v }
      } else {
        profilesInMemoryCache[k] = Cache(v)
      }
    }
    cacheVersion.update { it + 1 }
  }

  private fun invalidateInternal(k: String) {
    synchronized(cacheLock) {
      val current = profilesInMemoryCache[k]
      current?.clear()
    }
    cacheVersion.update { it + 1 }
  }

  private val activeProfileCache = Cache<ConnectionProfile?>(null)

  private val rebalanceStateInternal = MutableStateFlow<RebalanceState>(RebalanceState.NotLaunched)

  override val rebalanceState: StateFlow<RebalanceState> = rebalanceStateInternal

  override fun reportRebalanceFailure(message: String) {
    rebalanceStateInternal.value = RebalanceState.Error(message)
  }

  // Emits null while the VPN service reports an error, so a failed start does not look connected.
  override val connected: Flow<ConnectionProfile?> =
    combine(activeProfileCache.value, vpnGateway.serviceState) { profile, state ->
      if (state is WorkState.Error) null else profile
    }

  override val measured: Flow<List<ConnectionProfile>?> =
    cacheVersion.map {
      cacheValueSyncInternal(MEASURED_PROFILES_CACHE_KEY)
    }

  override suspend fun ping() {
    pingInternal()
  }

  private val measurementMutex = Mutex()

  private suspend fun pingInternal(cap: Int? = null): List<ConnectionProfile> =
    measurementMutex.withLock {
      val measured =
        profilesInMemoryCache.entries.firstOrNull { entry ->
          entry.key != MEASURED_PROFILES_CACHE_KEY &&
            entry.key != SKIPPED_PROFILES_CACHE_KEY &&
            entry.key == storage.getCustomSourceUrl()
        }?.let { (_, cache) ->
          val profiles = cache.value.value ?: return@let null
          if (!ensureVpnRunning(profiles)) return@let null
          measureProfilesConcurrently(
            profiles = profiles,
            cap = cap,
            parallelCount = storage.decodeSettingsInt(AppConfig.PREF_PARALLEL_PING_COUNT, AppConfig.DEFAULT_PARALLEL_PING_COUNT),
          )
        }
      measured.orEmpty()
    }

  /**
   * Measures outbound delay for [profiles] concurrently, capping simultaneous ephemeral cores at
   * [parallelCount] because one running VPN core plus several ephemeral cores share `libgojni.so`.
   * Each result is written back at its index and the measured cache refreshes after every
   * completion so the UI updates progressively. Stops pulling new profiles once [cap] reachable ones
   * are found, matching the previous sequential early-stop.
   */
  private suspend fun measureProfilesConcurrently(
    profiles: List<ConnectionProfile>,
    cap: Int?,
    parallelCount: Int,
  ): List<ConnectionProfile> {
    val results = Array(profiles.size) { profiles[it] }
    val nextIndex = AtomicInteger(0)
    val reachable = AtomicInteger(0)
    val limit = cap ?: Int.MAX_VALUE
    coroutineScope {
      repeat(minOf(parallelCount, profiles.size)) {
        launch {
          while (true) {
            val index = nextIndex.getAndIncrement()
            if (index >= profiles.size) return@launch
            val measuredProfile = httpGateway.ping(profiles[index])
            results[index] = measuredProfile
            setCacheInternal(MEASURED_PROFILES_CACHE_KEY, results.toList())
            if (
              measuredProfile.delay != null &&
              measuredProfile.delay!! > 0 &&
              reachable.incrementAndGet() >= limit
            ) {
              nextIndex.set(profiles.size)
              return@launch
            }
          }
        }
      }
    }
    return results.toList()
  }

  /**
   * Measures every shipped anti-DPI strategy against one [profile] and stamps the winner onto the
   * profile's own JSON, the channel the config builder already reads. Each strategy gets
   * [SAMPLES_PER_STRATEGY] delay samples through the same ephemeral-core measure path as [ping],
   * capped at the parallel-ping setting because the probes share `libgojni.so` with the running
   * VPN core. Stops pulling new strategies once [MAX_CONSECUTIVE_SWEEP_FAILURES] consecutive ones
   * failed to connect, which almost always means the server itself is unreachable rather than the
   * fragment combinations being blocked.
   */
  override suspend fun sweepAntiDpiStrategy(profile: ConnectionProfile): SweepOutcome? =
    measurementMutex.withLock {
      if (!ensureVpnRunning(listOf(profile))) return@withLock null
      val probes =
        measureStrategiesConcurrently(
          profile = profile,
          strategies = antiDpiCatalogue().strategies,
          parallelCount = storage.decodeSettingsInt(AppConfig.PREF_PARALLEL_PING_COUNT, AppConfig.DEFAULT_PARALLEL_PING_COUNT),
        )
      val outcome = scoreSweep(probes)
      Log.i({ "anti-DPI sweep [${profile.subscriptionId}]: ${outcome.describeProbes()}" }, LOG_TAG)
      outcome.winnerId?.let { winner ->
        stampSweptStrategy(profile, winner)
        // Delays taken through other strategies no longer describe this profile's connection.
        invalidateMeasuredCaches()
      }
      outcome
    }

  private suspend fun measureStrategiesConcurrently(
    profile: ConnectionProfile,
    strategies: List<AntiDpiStrategy>,
    parallelCount: Int,
  ): List<StrategyProbe> {
    val probes = arrayOfNulls<StrategyProbe>(strategies.size)
    val nextIndex = AtomicInteger(0)
    val consecutiveFailures = AtomicInteger(0)
    coroutineScope {
      repeat(minOf(parallelCount.coerceAtLeast(1), strategies.size)) {
        launch {
          while (true) {
            if (consecutiveFailures.get() >= MAX_CONSECUTIVE_SWEEP_FAILURES) return@launch
            val index = nextIndex.getAndIncrement()
            if (index >= strategies.size) return@launch
            val samples =
              List(SAMPLES_PER_STRATEGY) {
                httpGateway.ping(profile.copy(antiDpiStrategyId = strategies[index].id, delay = null)).delay ?: -1L
              }
            val probe = StrategyProbe(strategyId = strategies[index].id, samples = samples)
            probes[index] = probe
            if (probe.passed || probe.unstable) consecutiveFailures.set(0) else consecutiveFailures.incrementAndGet()
          }
        }
      }
    }
    return probes.filterNotNull()
  }

  /**
   * Writes the swept strategy into the in-memory copy of the source list. The in-memory copy decides
   * the next connection in this session. It rides the same
   * [ConnectionProfile.antiDpiStrategyId] field the daemon resolves at config-build time, so no
   * extra storage key is needed for the decision to reach the next connection.
   */
  private fun stampSweptStrategy(
    profile: ConnectionProfile,
    strategyId: String,
  ) {
    val sourceUrl = storage.getCustomSourceUrl()
    val sourceProfiles = sourceUrl?.let { cacheValueSyncInternal(it) }
    if (sourceUrl != null && sourceProfiles != null) {
      setCacheInternal(
        sourceUrl,
        sourceProfiles.map {
          if (it.subscriptionId == profile.subscriptionId) it.copy(antiDpiStrategyId = strategyId) else it
        },
      )
    }
  }

  override suspend fun rebalance(): Boolean {
    if (!vpnGateway.isRunning()) return false
    val active =
      activeProfileCache.value.value ?: activeProfileInternal() ?: storage.getLastConnectionProfile()
        ?: return false
    rebalanceStateInternal.value = RebalanceState.Running
    val measured = pingInternal()
    val current =
      measured.firstOrNull { it.subscriptionId == active.subscriptionId }
        ?: cacheValueSyncInternal(MEASURED_PROFILES_CACHE_KEY)
          ?.firstOrNull { it.subscriptionId == active.subscriptionId }
    val currentDelay = current?.delay ?: -1L
    val best =
      measured
        .filter { it.delay?.let { d -> d > 0 } == true && it.subscriptionId != active.subscriptionId }
        .minByOrNull { it.delay ?: Long.MAX_VALUE }
    if (best != null) {
      val bestDelay =
        best.delay ?: run {
          rebalanceStateInternal.value = RebalanceState.KeptCurrent
          return false
        }
      if (!shouldRebalance(currentDelay, bestDelay)) {
        rebalanceStateInternal.value = RebalanceState.KeptCurrent
        return false
      }
      Log.i(
        { "Auto-balance: switching, current delay=$currentDelay, best delay=$bestDelay" },
        LOG_TAG,
      )
      connect(best)
      rebalanceStateInternal.value = RebalanceState.Switched
      return true
    }
    if (fallbackToLiveSource(currentDelay)) {
      rebalanceStateInternal.value = RebalanceState.Switched
      return true
    }
    rebalanceStateInternal.value =
      if (currentDelay > 0L) RebalanceState.KeptCurrent else RebalanceState.NoReachable
    return false
  }

  /**
   * Cross-source fallback for the "whole pool is dead" case: probes the other built-in presets of
   * the same [SourcePolicy][com.thindie.rknzbl.appfeatures.settings.data.source.SourcePolicy],
   * measures their pools and hot-switches to the fastest reachable server, promoting that source to
   * the active one. Never crosses routing-policy families, and a custom (unknown-policy) source is
   * left alone. Gated on its own user setting because changing source also changes the server pool
   * provenance, even within one family.
   */
  private suspend fun fallbackToLiveSource(currentDelay: Long): Boolean {
    if (currentDelay > 0L) return false
    if (!storage.decodeSettingsBool(AppConfig.PREF_AUTO_BALANCE_SOURCE_FALLBACK, false)) return false
    val currentUrl = storage.getCustomSourceUrl() ?: return false
    val policy = ProfileSourcePresets.policyOf(currentUrl) ?: return false
    val parallelCount =
      storage.decodeSettingsInt(AppConfig.PREF_PARALLEL_PING_COUNT, AppConfig.DEFAULT_PARALLEL_PING_COUNT)
    for (preset in ProfileSourcePresets.alternatives(currentUrl, policy)) {
      val profiles = probeSourceInternal(preset.url)
      if (profiles.isEmpty()) continue
      val best =
        probeDelaysInternal(profiles, parallelCount)
          .filter { it.delay?.let { d -> d > 0 } == true }
          .minByOrNull { it.delay ?: Long.MAX_VALUE }
          ?: continue
      Log.i(
        { "Auto-balance: source pool exhausted, falling back to ${preset.url}" },
        LOG_TAG,
      )
      // Drop the stale measurements of the dead pool before the source switch re-points the views.
      invalidateInternal(MEASURED_PROFILES_CACHE_KEY)
      storage.setCustomSourceUrl(preset.url)
      connect(best)
      return true
    }
    return false
  }

  /**
   * Fetches [url] bypassing its cache. An unreachable source is an expected outcome of probing a
   * list of third-party endpoints, so it yields an empty list instead of aborting the sweep; the
   * gateway already funnels every network failure into [AppError].
   */
  private suspend fun probeSourceInternal(url: String): List<ConnectionProfile> =
    try {
      invalidateInternal(url)
      fetchFromSource(url)
    } catch (e: AppError) {
      Log.w({ "Auto-balance: source unreachable ($url): ${e.message}" }, LOG_TAG)
      emptyList()
    }

  /**
   * Measures [profiles] without touching the measured cache: candidates of a not-yet-active source
   * must not leak into the UI views that render the active source's measurements.
   */
  private suspend fun probeDelaysInternal(
    profiles: List<ConnectionProfile>,
    parallelCount: Int,
  ): List<ConnectionProfile> =
    coroutineScope {
      val permits = Semaphore(parallelCount)
      profiles
        .map { profile -> async { permits.withPermit { httpGateway.ping(profile) } } }
        .awaitAll()
    }

  override suspend fun asapProfile() {
    val cachedMeasured = cacheValueSyncInternal(MEASURED_PROFILES_CACHE_KEY)?.ifEmpty { null }
    if (cachedMeasured != null) {
      val active = activeProfileCache.value.value
      val skipped = cacheValueSyncInternal(SKIPPED_PROFILES_CACHE_KEY)
      val updatedSkipped = (skipped.orEmpty() + active).filterNotNull()
      val skippedIds =
        updatedSkipped
          .map { it.subscriptionId }
      val candidates =
        cachedMeasured
          .filterNot { it.subscriptionId in skippedIds || it.subscriptionId == active?.subscriptionId }
      // Only reachable profiles (delay > 0) are eligible; minByOrNull would otherwise
      // prefer an unreachable one (-1) over a working server with positive latency.
      val reachable = candidates.filter { it.delay?.let { d -> d > 0 } == true }
      if (reachable.isEmpty()) {
        invalidateCacheInternal()
        asapProfile()
      } else {
        val best = reachable.minByOrNull { it.delay ?: Long.MAX_VALUE }
        setCacheInternal(SKIPPED_PROFILES_CACHE_KEY, updatedSkipped)
        connect(requireNotNull(best))
      }
    } else {
      val url = storage.getCustomSourceUrl() ?: return
      val profiles = fetchFromSource(url)
      if (profiles.isEmpty() || !ensureVpnRunning(profiles)) return
      val seriesSize =
        storage.decodeSettingsInt(AppConfig.PREF_ASAP_SERIES_SIZE, AppConfig.DEFAULT_ASAP_SERIES_SIZE)
      val measured = pingInternal(seriesSize)
      val best =
        measured.filter { it.delay?.let { d -> d > 0 } == true }
          .minByOrNull { it.delay ?: Long.MAX_VALUE }
      setCacheInternal(MEASURED_PROFILES_CACHE_KEY, measured)
      best?.let { connect(it) }
    }
  }

  private suspend fun ensureVpnRunning(profiles: List<ConnectionProfile>): Boolean {
    if (vpnGateway.isRunning()) return true
    val bootstrapProfile = profiles.firstOrNull() ?: return false
    warmupWithAnyProfile(bootstrapProfile)
    return withTimeoutOrNull(VPN_START_TIMEOUT_MS) {
      vpnGateway.serviceState.first { it is WorkState.Running }
    } != null
  }

  init {
    // Restore active profile from storage if VPN service is already running.
    // This handles the case where the activity was killed but the process survived
    // due to the background VPN service, so reopening the app shows the correct state.
    if (vpnGateway.isRunning()) {
      val restored = activeProfileInternal() ?: storage.getLastConnectionProfile()
      if (restored != null) {
        activeProfileCache.set(restored)
      }
    }
  }

  // Profiles received from remote sources: view of the active source URL's cache entry.
  override val received: Flow<List<ConnectionProfile>?> =
    cacheVersion.map { storage.getCustomSourceUrl()?.let { url -> cacheValueSyncInternal(url) } }

  override fun invalidateCaches() {
    invalidateCacheInternal()
  }

  override fun invalidateMeasuredCaches() {
    invalidateInternal(MEASURED_PROFILES_CACHE_KEY)
    invalidateInternal(SKIPPED_PROFILES_CACHE_KEY)
  }

  // VPN service operations
  override suspend fun connect(profile: ConnectionProfile) {
    activeProfileCache.set(profile)
    vpnGateway.startVService(profile)
  }

  private fun warmupWithAnyProfile(profile: ConnectionProfile) {
    vpnGateway.startVService(profile)
  }

  override suspend fun disconnect() {
    activeProfileCache.clear()
    vpnGateway.stopVService()
  }

  override val vpnState: Flow<WorkState> = vpnGateway.serviceState

  override suspend fun fetch(force: Boolean) {
    val url = storage.getCustomSourceUrl()
    url?.let { url ->
      if (force) invalidateInternal(url)
      if (cacheValueSyncInternal(url) != null) return
      fetchFromSource(url)
    }
  }

  private fun activeProfileInternal(): ConnectionProfile? {
    val guid = storage.getSelectServer() ?: return null
    val profilePretty = storage.decodeServerConfig(guid)
    return profilePretty
  }

  private suspend fun fetchFromSource(url: String): List<ConnectionProfile> {
    val cached = cacheValueSyncInternal(url)
    if (cached != null) {
      Log.d({ "Read from source: cache hit (${cached.size} profiles)" }, LOG_TAG)
      return cached
    }

    val kind = SourceKind.kindOf(url)
    val mirrors = kind?.let { mirrorResolver.mirrorsFor(it, url) } ?: listOf(url)
    val startIndex = kind?.let { mirrorResolver.startIndex(it) } ?: 0
    var lastError: AppError? = null
    for (index in startIndex until mirrors.size) {
      try {
        Log.d({ "Read from source: fetching from network ${mirrors[index]}" }, LOG_TAG)
        val profiles = parseAndDeduplicate(httpGateway.fetchSource(mirrors[index]), FETCH_PROFILES_SEPARATOR)
        Log.d({ "Read from source: parsed ${profiles.size} profiles" }, LOG_TAG)
        if (profiles.isNotEmpty()) {
          kind?.let { mirrorResolver.remember(it, index) }
          setCacheInternal(url, profiles)
          return requireNotNull(cacheValueSyncInternal(url))
        }
        kind?.let { mirrorResolver.remember(it, index + 1) }
      } catch (e: AppError) {
        lastError = e
        kind?.let { mirrorResolver.remember(it, index + 1) }
      }
    }
    kind?.let { mirrorResolver.reset(it) }
    if (lastError != null) throw lastError
    setCacheInternal(url, emptyList())
    return emptyList()
  }

  private fun invalidateCacheInternal() {
    synchronized(cacheLock) {
      profilesInMemoryCache.clear()
    }
    cacheVersion.update { it + 1 }
    activeProfileCache.clear()
  }
}

private fun parseRemote(
  trimmedBody: String,
  delimeter: String,
): List<String> {
  if (trimmedBody.isEmpty()) return emptyList()
  return trimmedBody
    .split(delimeter)
    .map { it.trim() }
    .filter { it.isNotEmpty() }
}

private const val FETCH_PROFILES_SEPARATOR = "\n"

internal fun shouldRebalance(
  currentDelay: Long,
  bestDelay: Long,
): Boolean {
  if (currentDelay <= 0L) return true
  if (bestDelay <= 0L) return false
  if (currentDelay - bestDelay < AppConfig.AUTO_BALANCE_MIN_ADVANTAGE_MS) return false
  return bestDelay * 100L <= currentDelay * (100L - AppConfig.AUTO_BALANCE_ADVANTAGE_PERCENT)
}

private const val SKIPPED_PROFILES_CACHE_KEY = "skipped_measured_cache"
private const val MEASURED_PROFILES_CACHE_KEY = "measured_profiles_measured_cache"

// An anti-DPI strategy is trusted only when both delay samples connected: a single reachable sample
// can be a transient route rather than a working fragment combination.
private const val SAMPLES_PER_STRATEGY = 2

// Consecutive totally unreachable strategies mean the server is dead, so further probes are waste.
private const val MAX_CONSECUTIVE_SWEEP_FAILURES = 10

// Bounds simultaneous ephemeral measurement cores sharing libgojni.so with the running VPN core.
// Read live from settings (AppConfig.DEFAULT_PARALLEL_PING_COUNT) so it stays configurable.
private const val VPN_START_TIMEOUT_MS = 30_000L
private val LOG_TAG = AppConfig.TAG

private fun parseAndDeduplicate(
  body: String,
  delimeter: String,
): List<ConnectionProfile> {
  return parseRemote(trimmedBody = body, delimeter = delimeter)
    .flatMap { parseChunk(it) }
    .toSet()
    .toList()
}

/**
 * Lenient chunk parsing: a malformed chunk is logged and skipped instead of failing the whole fetch.
 *
 * Supports two formats:
 * - JSON chunks (local-save format, `########`-separated)
 * - subscription share lines (one URI per line, `#` lines are comments/headers)
 */
private fun parseChunk(chunk: String): List<ConnectionProfile> {
  if (chunk.startsWith("{")) {
    return listOfNotNull(JsonUtil.fromJsonOrNull(chunk, ConnectionProfile::class.java))
  }
  return chunk.lineSequence()
    .map { it.trim() }
    .filter { it.isNotEmpty() && !it.startsWith("#") }
    .mapNotNull { ProfileUriParser.parse(it) }
    .toList()
}
