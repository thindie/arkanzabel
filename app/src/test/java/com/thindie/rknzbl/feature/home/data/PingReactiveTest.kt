package com.thindie.rknzbl.feature.home.data

import com.thindie.engine.core.WorkState
import com.thindie.rknzbl.appfeatures.home.data.ConnectionProfileRepositoryImpl
import com.thindie.rknzbl.appfeatures.home.data.ProfileHttpGateway
import com.thindie.rknzbl.appfeatures.home.data.VpnServiceGateway
import com.thindie.rknzbl.appfeatures.settings.data.source.SourceMirrorResolver
import com.v2ray.ang.dto.ConnectionProfile
import com.v2ray.ang.enums.Protocol
import com.v2ray.ang.runtime.KeyValueStorage
import com.v2ray.ang.util.JsonUtil
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PingReactiveTest {
  private val httpGateway = mockk<ProfileHttpGateway>()
  private val vpnGateway = mockk<VpnServiceGateway>(relaxed = true)

  @BeforeTest
  fun setUp() {
    mockkObject(KeyValueStorage)
    every { KeyValueStorage.getSelectServer() } returns null
    every { KeyValueStorage.decodeServerList() } returns emptyList()
    every { KeyValueStorage.decodeSettingsBool(any(), any()) } returns false
    every { KeyValueStorage.decodeSettingsInt(any(), any()) } returns 2
    coEvery { httpGateway.fetchSource(any()) } returns ""
    coEvery { httpGateway.ping(any()) } answers { firstArg<ConnectionProfile>().copy(delay = 42L) }
    every { vpnGateway.serviceState } returns MutableStateFlow<WorkState>(WorkState.Running)
  }

  @AfterTest
  fun tearDown() = io.mockk.unmockkAll()

  private fun profile(id: String) =
    ConnectionProfile(protocol = Protocol.Vless, subscriptionId = id, addedTime = 1_000L, server = "srv-$id")

  @Test
  fun `measured re-emits with delay after ping`() =
    runTest {
      val url = "https://example.com/sub"
      val repository =
        ConnectionProfileRepositoryImpl(
          storage = KeyValueStorage,
          httpGateway = httpGateway,
          vpnGateway = vpnGateway,
          mirrorResolver = SourceMirrorResolver(),
        )
      every { KeyValueStorage.getCustomSourceUrl() } returns url
      coEvery { httpGateway.fetchSource(url) } returns json(profile("a"))

      // ping() only measures profiles already fetched into the in-memory source cache.
      repository.fetch(false)
      val before = repository.measured.first()
      assertTrue(before.isNullOrEmpty(), "expected no measured profiles before ping")

      repository.ping()

      val after = repository.measured.first()
      assertEquals(42L, after?.firstOrNull()?.delay, "measured must carry the measured delay after ping")
    }

  private fun json(vararg profiles: ConnectionProfile): String = profiles.joinToString(separator = "########") { JsonUtil.toJson(it) }
}
