package com.thindie.rknzbl.feature.home.data

import com.thindie.engine.core.WorkState
import com.thindie.rknzbl.appfeatures.home.data.ConnectionProfileRepositoryImpl
import com.thindie.rknzbl.appfeatures.home.data.ProfileHttpGateway
import com.thindie.rknzbl.appfeatures.home.data.VpnServiceGateway
import com.thindie.rknzbl.appfeatures.home.data.shouldRebalance
import com.thindie.rknzbl.appfeatures.settings.data.source.ProfileSourcePresets
import com.thindie.rknzbl.error.AppError
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.AntiDpiStrategy
import com.v2ray.ang.dto.AntiDpiStrategyCatalogue
import com.v2ray.ang.dto.ConnectionProfile
import com.v2ray.ang.dto.WebDavConfig
import com.v2ray.ang.enums.Protocol
import com.v2ray.ang.runtime.KeyValueStorage
import com.v2ray.ang.util.JsonUtil
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectionProfileRepositoryImplTest {
  private val httpGateway = mockk<ProfileHttpGateway>()
  private val vpnGateway = mockk<VpnServiceGateway>(relaxed = true)

  // The relaxed mock's chained StateFlow would never emit, so [connected] (which combines with it)
  // needs a real controllable flow.
  private val serviceState = MutableStateFlow<WorkState>(WorkState.Idle)

  @BeforeTest
  fun setUp() {
    // mockkObject spies the singleton: unstubbed calls fall through to the real implementation,
    // so side-effecting methods must be stubbed explicitly (they would otherwise hit MMKV).
    mockkObject(KeyValueStorage)
    every { KeyValueStorage.getSelectServer() } returns null
    every { KeyValueStorage.getLastConnectionProfile() } returns null
    every { KeyValueStorage.decodeServerList() } returns emptyList()
    every { KeyValueStorage.setLocalProfiles(any()) } just Runs
    every { KeyValueStorage.setLastAutoSaveProfilesJson(any()) } just Runs
    every { KeyValueStorage.setCustomSourceUrl(any()) } just Runs
    every { KeyValueStorage.decodeSettingsBool(any(), any()) } returns false
    every { KeyValueStorage.decodeSettingsInt(any(), any()) } returns 2
    every { KeyValueStorage.decodeWebDavConfig() } returns null
    coEvery { httpGateway.writeWebDav(any()) } just Runs
    every { vpnGateway.serviceState } returns serviceState
  }

  @AfterTest
  fun tearDown() = unmockkAll()

  private fun createRepository(
    localSave: Boolean,
    sourceUrl: String? = null,
    antiDpiCatalogue: () -> AntiDpiStrategyCatalogue = { AntiDpiStrategyCatalogue.current },
  ): ConnectionProfileRepositoryImpl {
    every { KeyValueStorage.isLocalSaveEnabled() } returns localSave
    every { KeyValueStorage.getCustomSourceUrl() } returns sourceUrl
    return ConnectionProfileRepositoryImpl(
      storage = KeyValueStorage,
      httpGateway = httpGateway,
      vpnGateway = vpnGateway,
      antiDpiCatalogue = antiDpiCatalogue,
    )
  }

  // server must differ per id so profiles survive the repository's dedup via toSet(); addedTime
  // is pinned because ConnectionProfile's generated equals compares it, and the same logical
  // profile is built both inside a json() stub and in assertions.
  private fun profile(id: String) =
    ConnectionProfile(
      protocol = Protocol.Vless,
      subscriptionId = id,
      addedTime = 1_000L,
      server = "srv-$id",
    )

  // read()

  @Test
  fun `read local save parses stored body and caches it`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p1 = profile("a")
      val p2 = profile("b")
      every { KeyValueStorage.getLocalProfiles() } returns json(p1, p2)

      assertEquals(listOf(p1, p2), repository.read())
      // Second read is served from the in-memory cache.
      assertEquals(listOf(p1, p2), repository.read())
      verify(exactly = 1) { KeyValueStorage.getLocalProfiles() }
    }

  @Test
  fun `read local save with empty body returns empty list`() =
    runTest {
      val repository = createRepository(localSave = true)
      every { KeyValueStorage.getLocalProfiles() } returns null

      assertTrue(repository.read().isEmpty())
    }

  @Test
  fun `read remote falls back to the built-in webdav default when no manual config is set`() =
    runTest {
      // Since the built-in defaults landed, a webdav-mode read always reaches the endpoint instead
      // of short-circuiting when the user stored no config.
      val repository = createRepository(localSave = false)
      coEvery { httpGateway.readWebDav() } returns ""

      assertTrue(repository.read().isEmpty())
      coVerify(exactly = 1) { httpGateway.readWebDav() }
      coVerify(exactly = 0) { httpGateway.fetchSource(any()) }
    }

  @Test
  fun `read remote reads the webdav body and caches it in the stored view`() =
    runTest {
      val repository = createRepository(localSave = false)
      every { KeyValueStorage.decodeWebDavConfig() } returns WebDavConfig(baseUrl = "https://example.com/dav")
      val p1 = profile("a")
      val p2 = profile("b")
      coEvery { httpGateway.readWebDav() } returns json(p1, p2)

      assertEquals(listOf(p1, p2), repository.read())
      // Second read is served from the in-memory cache.
      assertEquals(listOf(p1, p2), repository.read())
      coVerify(exactly = 1) { httpGateway.readWebDav() }
      assertEquals(listOf(p1, p2), repository.stored.first())
    }

  // save()

  @Test
  fun `save with blank guid or undecodable profile returns false`() =
    runTest {
      val repository = createRepository(localSave = true)
      every { KeyValueStorage.decodeServerConfig("bad") } returns null

      assertFalse(repository.save(""))
      assertFalse(repository.save("bad"))
      verify(exactly = 0) { KeyValueStorage.setLocalProfiles(any()) }
    }

  @Test
  fun `save local appends new profile and updates stored cache`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p = profile("new")
      every { KeyValueStorage.decodeServerConfig("g1") } returns p
      every { KeyValueStorage.getLocalProfiles() } returns ""

      assertTrue(repository.save("g1"))

      val written = slot<String>()
      verify(exactly = 1) { KeyValueStorage.setLocalProfiles(capture(written)) }
      assertEquals(SEP + json(p), written.captured)
      assertEquals(listOf(p), repository.stored.first())
    }

  @Test
  fun `save local returns false when profile is already stored`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p = profile("dup")
      every { KeyValueStorage.decodeServerConfig("g1") } returns p
      every { KeyValueStorage.getLocalProfiles() } returns json(p)

      assertFalse(repository.save("g1"))
      verify(exactly = 0) { KeyValueStorage.setLocalProfiles(any()) }
    }

  @Test
  fun `save webdav returns false when profile is already stored remotely`() =
    runTest {
      val repository = createRepository(localSave = false, sourceUrl = "https://example.com/dav")
      val p = profile("dup")
      every { KeyValueStorage.decodeServerConfig("g1") } returns p
      coEvery { httpGateway.readWebDav() } returns json(p)

      assertFalse(repository.save("g1"))
      coVerify(exactly = 0) { httpGateway.writeWebDav(any()) }
    }

  @Test
  fun `save webdav appends to remote body instead of local storage`() =
    runTest {
      val repository = createRepository(localSave = false, sourceUrl = "https://example.com/dav")
      val p = profile("new")
      every { KeyValueStorage.decodeServerConfig("g1") } returns p
      coEvery { httpGateway.readWebDav() } returns ""

      assertTrue(repository.save("g1"))

      val written = slot<String>()
      coVerify(exactly = 1) { httpGateway.writeWebDav(capture(written)) }
      assertEquals(SEP + json(p), written.captured)
      verify(exactly = 0) { KeyValueStorage.setLocalProfiles(any()) }
    }

  @Test
  fun `switching storage mode at runtime switches the stored cache key`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p1 = profile("local")
      every { KeyValueStorage.getLocalProfiles() } returns json(p1)
      repository.read()
      assertEquals(listOf(p1), repository.stored.first())

      // Flip to webdav mode at runtime: the stored view must follow the new cache key.
      every { KeyValueStorage.isLocalSaveEnabled() } returns false
      every { KeyValueStorage.getCustomSourceUrl() } returns "https://example.com/dav"
      assertNull(repository.stored.first())

      val p2 = profile("dav")
      every { KeyValueStorage.decodeServerConfig("g1") } returns p2
      coEvery { httpGateway.readWebDav() } returns ""
      assertTrue(repository.save("g1"))
      assertEquals(listOf(p2), repository.stored.first())
    }

  // delete()

  @Test
  fun `delete local removes profile and collapses double separators`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p1 = profile("a")
      val p2 = profile("b")
      val p3 = profile("c")
      every { KeyValueStorage.getLocalProfiles() } returns json(p1, p2, p3)

      repository.delete(p2)

      val written = slot<String>()
      verify(exactly = 1) { KeyValueStorage.setLocalProfiles(capture(written)) }
      assertEquals(json(p1, p3), written.captured)
      assertEquals(listOf(p1, p3), repository.stored.first())
    }

  @Test
  fun `delete webdav rewrites remote body and skips local storage`() =
    runTest {
      val repository = createRepository(localSave = false, sourceUrl = "https://example.com/dav")
      val p1 = profile("a")
      val p2 = profile("b")
      coEvery { httpGateway.readWebDav() } returns json(p1, p2)

      repository.delete(p1)

      val written = slot<String>()
      coVerify(exactly = 1) { httpGateway.writeWebDav(capture(written)) }
      assertEquals(SEP + json(p2), written.captured)
      verify(exactly = 0) { KeyValueStorage.setLocalProfiles(any()) }
    }

  // fetch / flows

  @Test
  fun `fetch with force refetches`() =
    runTest {
      val url = "https://example.com/sub"
      val repository = createRepository(localSave = false, sourceUrl = url)
      val p1 = profile("a")
      val p2 = profile("b")
      coEvery { httpGateway.fetchSource(url) } returns json(p1) andThen json(p2)

      repository.fetch(force = false)
      repository.fetch(force = true)

      coVerify(exactly = 2) { httpGateway.fetchSource(url) }
    }

  @Test
  fun `fetch without source url is a no-op`() =
    runTest {
      val repository = createRepository(localSave = true, sourceUrl = null)

      repository.fetch(force = true)

      coVerify(exactly = 0) { httpGateway.fetchSource(any()) }
    }

  @Test
  fun `stored flow reflects saved profiles`() =
    runTest {
      val repository = createRepository(localSave = true)
      every { KeyValueStorage.getLocalProfiles() } returns null

      assertNull(repository.stored.first())
      repository.read()
      assertEquals(emptyList<ConnectionProfile>(), repository.stored.first())
    }

  @Test
  fun `invalidateCaches forces a re-read from storage`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p1 = profile("a")
      every { KeyValueStorage.getLocalProfiles() } returns json(p1)
      repository.read()

      val p2 = profile("b")
      repository.invalidateCaches()
      every { KeyValueStorage.getLocalProfiles() } returns json(p2)

      assertEquals(listOf(p2), repository.read())
      verify(exactly = 2) { KeyValueStorage.getLocalProfiles() }
    }

  @Test
  fun `fetch without force skips network when the source cache is warm`() =
    runTest {
      val url = "https://example.com/sub"
      val repository = createRepository(localSave = false, sourceUrl = url)
      coEvery { httpGateway.fetchSource(url) } returns json(profile("a"))

      repository.fetch(force = false)
      repository.fetch(force = false)

      coVerify(exactly = 1) { httpGateway.fetchSource(url) }
    }

  // invalidateStoredCache / invalidateRemoteCache

  @Test
  fun `invalidateStoredCache forces a re-read of stored profiles`() =
    runTest {
      val repository = createRepository(localSave = true)
      every { KeyValueStorage.getLocalProfiles() } returns json(profile("a"))
      repository.read()

      every { KeyValueStorage.getLocalProfiles() } returns json(profile("b"))
      assertEquals(listOf(profile("a")), repository.read()) // still cached

      repository.invalidateStoredCache()
      assertEquals(listOf(profile("b")), repository.read())
    }

  // connect / disconnect via the gateway

  @Test
  fun `connect starts the service with the profile and marks it connected`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p = profile("c1")

      repository.connect(p)

      verify(exactly = 1) { vpnGateway.startVService(p) }
      assertEquals(p, repository.connected.first())
    }

  @Test
  fun `connect does not persist server config`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p = profile("c2")

      repository.connect(p)

      verify(exactly = 1) { vpnGateway.startVService(p) }
      verify(exactly = 0) { KeyValueStorage.encodeServerConfig(any(), any()) }
    }

  @Test
  fun `disconnect stops service and clears connected profile`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p = profile("d1")
      every { KeyValueStorage.encodeServerConfig(any(), p) } answers { firstArg<String>() }
      repository.connect(p)
      assertEquals(p, repository.connected.first())

      repository.disconnect()

      verify(exactly = 1) { vpnGateway.stopVService() }
      assertNull(repository.connected.first())
    }

  @Test
  fun `connected emits null while the vpn service reports an error`() =
    runTest {
      val repository = createRepository(localSave = true)
      val p = profile("e1")
      every { KeyValueStorage.encodeServerConfig(any(), p) } answers { firstArg<String>() }
      repository.connect(p)
      assertEquals(p, repository.connected.first())

      serviceState.value = WorkState.Error(message = "boom")
      assertNull(repository.connected.first())

      serviceState.value = WorkState.Running
      assertEquals(p, repository.connected.first())
    }

  // rebalance()

  @Test
  fun `rebalance without active profile does nothing`() =
    runTest {
      val repository = createRepository(localSave = true, sourceUrl = SOURCE_URL)

      assertFalse(repository.rebalance())
      coVerify(exactly = 0) { httpGateway.ping(any()) }
    }

  @Test
  fun `rebalance restores the active profile from the last connection after a process restart`() =
    runTest {
      val repository = createRepository(localSave = true, sourceUrl = SOURCE_URL)
      val active = profile("a")
      val other = profile("b")
      coEvery { httpGateway.fetchSource(SOURCE_URL) } returns jsonLines(active, other)
      every { vpnGateway.isRunning() } returns true
      every { KeyValueStorage.getLastConnectionProfile() } returns active
      coEvery { httpGateway.ping(any()) } answers {
        firstArg<ConnectionProfile>().copy(delay = if (firstArg<ConnectionProfile>().subscriptionId == "b") 100L else 400L)
      }
      repository.fetch(true)

      assertTrue(repository.rebalance())
      verify(exactly = 1) { vpnGateway.startVService(match { it.subscriptionId == "b" }) }
    }

  @Test
  fun `rebalance switches to a materially faster profile`() =
    runTest {
      val repository = prepareMeasuredSweep(400L, 100L)

      assertTrue(repository.rebalance())
      verify(exactly = 1) { vpnGateway.startVService(match { it.subscriptionId == "b" }) }
    }

  @Test
  fun `rebalance keeps current profile within hysteresis margins`() =
    runTest {
      // Only 20 ms faster: inside ping jitter, a TUN rebuild is not worth it.
      val repository = prepareMeasuredSweep(200L, 180L)

      assertFalse(repository.rebalance())
      // Exactly one startVService call: the initial connect, no switch.
      verify(exactly = 1) { vpnGateway.startVService(any()) }
    }

  @Test
  fun `rebalance switches away from an unreachable active profile`() =
    runTest {
      val repository = prepareMeasuredSweep(-1L, 300L)

      assertTrue(repository.rebalance())
      verify(exactly = 1) { vpnGateway.startVService(match { it.subscriptionId == "b" }) }
    }

  @Test
  fun `rebalance falls back to a sibling built-in source when the whole pool is dead`() =
    runTest {
      val current = ProfileSourcePresets.BLACK_VLESS_RUS
      val unreachableSibling = ProfileSourcePresets.BLACK_SS_ALL_RUS
      val liveSibling = ProfileSourcePresets.BLACK_VLESS_RUS_MOBILE
      val repository = prepareMeasuredSweep(-1L, -1L, sourceUrl = current)
      every { KeyValueStorage.decodeSettingsBool(AppConfig.PREF_AUTO_BALANCE_SOURCE_FALLBACK, false) } returns true
      coEvery { httpGateway.fetchSource(unreachableSibling) } throws AppError.ServerError.TimeOut
      coEvery { httpGateway.fetchSource(liveSibling) } returns jsonLines(profile("x"))
      coEvery { httpGateway.ping(match { it.subscriptionId == "x" }) } answers {
        firstArg<ConnectionProfile>().copy(delay = 250L)
      }

      assertTrue(repository.rebalance())
      verify(exactly = 1) { KeyValueStorage.setCustomSourceUrl(liveSibling) }
      verify(exactly = 1) { vpnGateway.startVService(match { it.subscriptionId == "x" }) }
    }

  @Test
  fun `rebalance does not fall back when the source fallback toggle is off`() =
    runTest {
      val repository = prepareMeasuredSweep(-1L, -1L, sourceUrl = ProfileSourcePresets.BLACK_VLESS_RUS)

      assertFalse(repository.rebalance())
      coVerify(exactly = 0) { httpGateway.fetchSource(ProfileSourcePresets.BLACK_SS_ALL_RUS) }
      verify(exactly = 0) { KeyValueStorage.setCustomSourceUrl(any()) }
    }

  @Test
  fun `rebalance never crosses routing policy when falling back`() =
    runTest {
      val current = ProfileSourcePresets.WHITE_CIDR_RU_ALL
      val repository = prepareMeasuredSweep(-1L, -1L, sourceUrl = current)
      every { KeyValueStorage.decodeSettingsBool(AppConfig.PREF_AUTO_BALANCE_SOURCE_FALLBACK, false) } returns true
      coEvery { httpGateway.fetchSource(match { it != current }) } throws AppError.ServerError.TimeOut

      assertFalse(repository.rebalance())
      coVerify(exactly = 0) { httpGateway.fetchSource(ProfileSourcePresets.BLACK_SS_ALL_RUS) }
      coVerify(exactly = 0) { httpGateway.fetchSource(ProfileSourcePresets.BLACK_VLESS_RUS) }
      coVerify(exactly = 0) { httpGateway.fetchSource(ProfileSourcePresets.BLACK_VLESS_RUS_MOBILE) }
    }

  @Test
  fun `rebalance does not fall back from a custom source`() =
    runTest {
      val repository = prepareMeasuredSweep(-1L, -1L, sourceUrl = SOURCE_URL)
      every { KeyValueStorage.decodeSettingsBool(AppConfig.PREF_AUTO_BALANCE_SOURCE_FALLBACK, false) } returns true

      assertFalse(repository.rebalance())
      coVerify(exactly = 0) { httpGateway.fetchSource(ProfileSourcePresets.BLACK_VLESS_RUS) }
      verify(exactly = 0) { KeyValueStorage.setCustomSourceUrl(any()) }
    }

  /**
   * Populates the source cache, reports the VPN as running, connects [active]=profile("a") and
   * makes the sweep measure the given delays, so [ConnectionProfileRepositoryImpl.rebalance] has a
   * complete baseline to decide on.
   */
  private suspend fun prepareMeasuredSweep(
    delayA: Long,
    delayB: Long,
    sourceUrl: String = SOURCE_URL,
  ): ConnectionProfileRepositoryImpl {
    val repository = createRepository(localSave = true, sourceUrl = sourceUrl)
    val active = profile("a")
    val other = profile("b")
    coEvery { httpGateway.fetchSource(sourceUrl) } returns jsonLines(active, other)
    every { vpnGateway.isRunning() } returns true
    coEvery { httpGateway.ping(any()) } answers {
      val measured = firstArg<ConnectionProfile>()
      measured.copy(delay = if (measured.subscriptionId == "b") delayB else delayA)
    }
    repository.fetch(true)
    repository.connect(active)
    return repository
  }

  // sweepAntiDpiStrategy

  @Test
  fun `sweep stamps the fastest catalogue strategy onto the stored profile`() =
    runTest {
      val target = profile("sw")
      val repository =
        createRepository(
          localSave = true,
          antiDpiCatalogue = { catalogueOf(listOf("slow", "fast", "broken")) },
        )
      every { vpnGateway.isRunning() } returns true
      every { KeyValueStorage.getLocalProfiles() } returns json(target)
      val saved = slot<String>()
      every { KeyValueStorage.setLocalProfiles(capture(saved)) } just Runs
      // Only the delay is read back by the sweep; the match on antiDpiStrategyId identifies the probe.
      coEvery { httpGateway.ping(match { it.antiDpiStrategyId == "slow" }) } returns target.copy(delay = 300L)
      coEvery { httpGateway.ping(match { it.antiDpiStrategyId == "fast" }) } returns target.copy(delay = 100L)
      coEvery { httpGateway.ping(match { it.antiDpiStrategyId == "broken" }) } returns target.copy(delay = -1L)

      val outcome = repository.sweepAntiDpiStrategy(target)

      assertEquals("fast", outcome?.winnerId)
      coVerify(exactly = 2) { httpGateway.ping(match { it.antiDpiStrategyId == "fast" }) }
      assertTrue(saved.captured.contains("\"antiDpiStrategyId\":\"fast\""))
    }

  @Test
  fun `sweep keeps the in-memory stamp when the remote stored body cannot be read`() =
    runTest {
      val target = profile("sw")
      val repository =
        createRepository(
          localSave = false,
          sourceUrl = SOURCE_URL,
          antiDpiCatalogue = { catalogueOf(listOf("slow", "fast")) },
        )
      coEvery { httpGateway.fetchSource(SOURCE_URL) } returns jsonLines(target)
      every { vpnGateway.isRunning() } returns true
      repository.fetch(true)
      coEvery { httpGateway.ping(match { it.antiDpiStrategyId == "slow" }) } returns target.copy(delay = 300L)
      coEvery { httpGateway.ping(match { it.antiDpiStrategyId == "fast" }) } returns target.copy(delay = 100L)
      coEvery { httpGateway.readWebDav() } throws AppError.ServerError.TimeOut

      assertFailsWith<AppError> { repository.sweepAntiDpiStrategy(target) }

      // The next connect in this session reads the source cache, so the stamp must have been
      // written before the unreachable storage side aborted the sweep.
      assertEquals(listOf(target.copy(antiDpiStrategyId = "fast")), repository.received.first())
    }

  @Test
  fun `sweep with no reachable strategy leaves the stored profile untouched`() =
    runTest {
      val target = profile("sw")
      val repository =
        createRepository(
          localSave = true,
          antiDpiCatalogue = { catalogueOf(listOf("a", "b")) },
        )
      every { vpnGateway.isRunning() } returns true
      coEvery { httpGateway.ping(any()) } returns target.copy(delay = -1L)

      val outcome = repository.sweepAntiDpiStrategy(target)

      assertNull(outcome?.winnerId)
      verify(exactly = 0) { KeyValueStorage.setLocalProfiles(any()) }
    }

  @Test
  fun `sweep stops early after ten unreachable strategies`() =
    runTest {
      val target = profile("sw")
      val repository =
        createRepository(
          localSave = true,
          antiDpiCatalogue = { catalogueOf(List(12) { "s$it" }) },
        )
      every { vpnGateway.isRunning() } returns true
      every { KeyValueStorage.decodeSettingsInt(AppConfig.PREF_PARALLEL_PING_COUNT, any()) } returns 1
      coEvery { httpGateway.ping(any()) } returns target.copy(delay = -1L)

      val outcome = repository.sweepAntiDpiStrategy(target)

      assertNull(outcome?.winnerId)
      // 10 failed strategies x 2 samples: the 11th probe is skipped.
      coVerify(exactly = 20) { httpGateway.ping(any()) }
    }

  // shouldRebalance: pure hysteresis rule

  @Test
  fun `shouldRebalance switches when the current profile is unreachable`() {
    assertTrue(shouldRebalance(currentDelay = -1L, bestDelay = 50L))
    assertTrue(shouldRebalance(currentDelay = 0L, bestDelay = 50L))
  }

  @Test
  fun `shouldRebalance ignores unreachable candidates`() {
    assertFalse(shouldRebalance(currentDelay = 400L, bestDelay = -1L))
  }

  @Test
  fun `shouldRebalance requires the absolute ms margin`() {
    assertFalse(shouldRebalance(currentDelay = 200L, bestDelay = 180L))
    assertFalse(shouldRebalance(currentDelay = 100L, bestDelay = 51L))
    assertTrue(shouldRebalance(currentDelay = 100L, bestDelay = 50L))
  }

  @Test
  fun `shouldRebalance requires the relative percent margin`() {
    // 100 ms faster but only 10%: too small to justify a hot-switch.
    assertFalse(shouldRebalance(currentDelay = 1000L, bestDelay = 900L))
    assertTrue(shouldRebalance(currentDelay = 1000L, bestDelay = 700L))
  }

  private fun catalogueOf(ids: List<String>) =
    AntiDpiStrategyCatalogue(
      catalogueInfo = AntiDpiStrategyCatalogue.CatalogueInfo(schema = AntiDpiStrategyCatalogue.SCHEMA, version = "test"),
      strategies = ids.map { AntiDpiStrategy.DEFAULT.copy(id = it) },
    )

  private fun json(vararg profiles: ConnectionProfile): String = profiles.joinToString(separator = SEP) { JsonUtil.toJson(it) }

  private fun jsonLines(vararg profiles: ConnectionProfile): String = profiles.joinToString(separator = "\n") { JsonUtil.toJson(it) }

  private companion object {
    const val SEP = "########"
    const val SOURCE_URL = "http://source.example/sub"
  }
}
