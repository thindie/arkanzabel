package com.v2ray.ang.runtimebuilder

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.AntiDpiStrategy
import com.v2ray.ang.dto.AntiDpiStrategyCatalogue
import com.v2ray.ang.dto.ConnectionProfile
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.dto.V2rayConfig.Outbound
import com.v2ray.ang.dto.V2rayConfig.Outbound.StreamSettings
import com.v2ray.ang.enums.Protocol
import com.v2ray.ang.runtime.KeyValueStorage
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OutboundConfigStepTest {
  private fun createSettings(
    muxEnabled: Boolean = false,
    muxConcurrency: String = "8",
    xudpConcurrency: String = "16",
    xudpProxyUDP443: String = "reject",
    preferIpv6: Boolean = false,
    fragmentEnabled: Boolean = false,
    fragmentPackets: String? = null,
    fragmentLength: String? = null,
    evasiveEnabled: Boolean = false,
  ) = mockk<SettingsReader>(relaxed = true).also {
    every { it.getBool(AppConfig.PREF_MUX_ENABLED, any()) } returns muxEnabled
    every { it.getString(AppConfig.PREF_MUX_CONCURRENCY, any()) } returns muxConcurrency
    every { it.getString(AppConfig.PREF_MUX_XUDP_CONCURRENCY, any()) } returns xudpConcurrency
    every { it.getString(AppConfig.PREF_MUX_XUDP_QUIC, any()) } returns xudpProxyUDP443
    every { it.getBool(AppConfig.PREF_PREFER_IPV6, any()) } returns preferIpv6
    every { it.getBool(AppConfig.PREF_FRAGMENT_ENABLED, any()) } returns fragmentEnabled
    every { it.getBool(AppConfig.PREF_ANTI_DPI_EVASIVE, any()) } returns evasiveEnabled
    every { it.getString(AppConfig.PREF_FRAGMENT_PACKETS) } returns fragmentPackets
    every { it.getString(AppConfig.PREF_FRAGMENT_LENGTH) } returns fragmentLength
    every { it.getString(AppConfig.PREF_FRAGMENT_INTERVAL) } returns null
  }

  private fun step(
    settings: SettingsReader,
    catalogue: AntiDpiStrategyCatalogue = AntiDpiStrategyCatalogue.BUILTIN,
  ) = OutboundConfigStep(
    settings,
    convertProfile2Outbound = { null },
    antiDpiCatalogue = { catalogue },
  )

  private fun profile(antiDpiStrategyId: String? = null) =
    ConnectionProfile(
      protocol = Protocol.Vless,
      subscriptionId = "subscription-1",
      remarks = "node a",
      server = "1.2.3.4",
      serverPort = "443",
      antiDpiStrategyId = antiDpiStrategyId,
    )

  private fun catalogueWith(vararg extra: AntiDpiStrategy) =
    AntiDpiStrategyCatalogue(
      catalogueInfo = AntiDpiStrategyCatalogue.CatalogueInfo(schema = "t", version = "t"),
      strategies = listOf(AntiDpiStrategy.DEFAULT) + extra.toList(),
    )

  @Test
  fun `applyGlobalOutboundSettings - mux enabled sets concurrency for a plain protocol`() {
    val outbound = Outbound(protocol = Protocol.Vless.name.lowercase())
    val ok = step(createSettings(muxEnabled = true, muxConcurrency = "4")).applyGlobalOutboundSettings(outbound)

    assertTrue(ok)
    assertTrue(outbound.mux?.enabled == true)
    assertEquals(4, outbound.mux?.concurrency)
  }

  @Test
  fun `applyGlobalOutboundSettings - mux is forced off for protocols that do not support it`() {
    val outbound = Outbound(protocol = Protocol.Trojan.name.lowercase())
    step(createSettings(muxEnabled = true)).applyGlobalOutboundSettings(outbound)

    assertFalse(outbound.mux?.enabled == true)
    assertEquals(-1, outbound.mux?.concurrency)
  }

  @Test
  fun `applyGlobalOutboundSettings - mux is forced off for xhttp network regardless of protocol`() {
    val outbound =
      Outbound(
        protocol = Protocol.Vless.name.lowercase(),
        streamSettings = StreamSettings(network = "xhttp"),
      )
    step(createSettings(muxEnabled = true)).applyGlobalOutboundSettings(outbound)

    assertFalse(outbound.mux?.enabled == true)
  }

  @Test
  fun `applyGlobalOutboundSettings - always sets tcp keepalive idle`() {
    val outbound = Outbound(protocol = Protocol.Vless.name.lowercase())
    step(createSettings()).applyGlobalOutboundSettings(outbound)

    assertEquals(AppConfig.OUTBOUND_TCP_KEEPALIVE_IDLE_SECONDS, outbound.streamSettings?.sockopt?.tcpKeepAliveIdle)
  }

  @Test
  fun `applyGlobalOutboundSettings - wireguard address truncated to one entry when ipv6 not preferred`() {
    val outbound =
      Outbound(
        protocol = Protocol.WireGuard.name.lowercase(),
        settings = Outbound.OutSettings(address = listOf("10.0.0.2/32", "fd00::2/128")),
      )
    step(createSettings(preferIpv6 = false)).applyGlobalOutboundSettings(outbound)

    assertEquals(listOf("10.0.0.2/32"), outbound.settings?.address)
  }

  @Test
  fun `applyOutboundFragment - disabled leaves config untouched`() {
    val config = configWithOutbound(security = AppConfig.TLS)
    val result = step(createSettings(fragmentEnabled = false)).applyOutboundFragment(config, profile())

    assertEquals(1, result.outbounds.size)
  }

  @Test
  fun `applyOutboundFragment - non-TLS non-Reality security leaves config untouched`() {
    val config = configWithOutbound(security = null)
    val result = step(createSettings(fragmentEnabled = true)).applyOutboundFragment(config, profile())

    assertEquals(1, result.outbounds.size)
  }

  @Test
  fun `applyOutboundFragment - evasive anti-DPI mode enables the fragment outbound without the expert toggle`() {
    val config = configWithOutbound(security = AppConfig.TLS)
    val result =
      step(createSettings(fragmentEnabled = false, evasiveEnabled = true)).applyOutboundFragment(config, profile())

    val fragment = result.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }
    assertEquals("tlshello", fragment.settings?.fragment?.packets)
    assertEquals(AppConfig.TAG_FRAGMENT, config.outbounds[0].streamSettings?.sockopt?.dialerProxy)
  }

  @Test
  fun `applyOutboundFragment - reality forces tlshello default to 1-3`() {
    val config = configWithOutbound(security = AppConfig.REALITY)
    val result =
      step(createSettings(fragmentEnabled = true, fragmentPackets = null)).applyOutboundFragment(config, profile())

    val fragment = result.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }
    assertEquals("1-3", fragment.settings?.fragment?.packets)
  }

  @Test
  fun `applyOutboundFragment - tls forces any non-tlshello packets back to tlshello`() {
    val config = configWithOutbound(security = AppConfig.TLS)
    val result =
      step(createSettings(fragmentEnabled = true, fragmentPackets = "1-3")).applyOutboundFragment(config, profile())

    val fragment = result.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }
    assertEquals("tlshello", fragment.settings?.fragment?.packets)
  }

  @Test
  fun `applyOutboundFragment - expert length overrides the strategy default without touching noise`() {
    val config = configWithOutbound(security = AppConfig.TLS)
    val result =
      step(createSettings(fragmentEnabled = true, fragmentLength = "200-400")).applyOutboundFragment(config, profile())

    val fragment = result.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }
    assertEquals("200-400", fragment.settings?.fragment?.length)
    assertEquals("10-20", fragment.settings?.fragment?.interval)
    assertEquals(listOf("rand"), fragment.settings?.noises?.map { it.type })
  }

  @Test
  fun `applyOutboundFragment - expert packets for reality are kept as a record range`() {
    val config = configWithOutbound(security = AppConfig.REALITY)
    val result =
      step(createSettings(fragmentEnabled = true, fragmentPackets = "2-4")).applyOutboundFragment(config, profile())

    val fragment = result.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }
    assertEquals("2-4", fragment.settings?.fragment?.packets)
  }

  @Test
  fun `applyOutboundFragment - profile strategy id wins over rotation and default`() {
    val tight = AntiDpiStrategy("tight", "tlshello", "20-50", "5-10", "rand", "10-20", "10-16")
    val config = configWithOutbound(security = AppConfig.TLS)
    val result =
      step(
        createSettings(fragmentEnabled = true, evasiveEnabled = true),
        catalogueWith(tight),
      ).applyOutboundFragment(config, profile(antiDpiStrategyId = "tight"))

    val fragment = result.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }
    assertEquals("20-50", fragment.settings?.fragment?.length)
  }

  @Test
  fun `applyOutboundFragment - evasive rotation is deterministic for equal seeds`() {
    val tight = AntiDpiStrategy("tight", "tlshello", "20-50", "5-10", "rand", "10-20", "10-16")
    val settings = createSettings(fragmentEnabled = false, evasiveEnabled = true)
    val first =
      step(settings, catalogueWith(tight)).applyOutboundFragment(configWithOutbound(security = AppConfig.TLS), profile())
    val second =
      step(settings, catalogueWith(tight)).applyOutboundFragment(configWithOutbound(security = AppConfig.TLS), profile())

    val firstLength = first.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }.settings?.fragment?.length
    val secondLength = second.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }.settings?.fragment?.length
    assertEquals(firstLength, secondLength)
    assertTrue(firstLength == "50-100" || firstLength == "20-50")
  }

  @Test
  fun `applyOutboundFragment - unknown profile strategy id falls back to default row`() {
    val tight = AntiDpiStrategy("tight", "tlshello", "20-50", "5-10", "rand", "10-20", "10-16")
    val config = configWithOutbound(security = AppConfig.TLS)
    val result =
      step(
        createSettings(fragmentEnabled = true),
        catalogueWith(tight),
      ).applyOutboundFragment(config, profile(antiDpiStrategyId = "ghost"))

    val fragment = result.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }
    assertEquals("50-100", fragment.settings?.fragment?.length)
  }

  @Test
  fun `applyOutboundFragment - expert override wins over a profile strategy id`() {
    val tight = AntiDpiStrategy("tight", "tlshello", "20-50", "5-10", "rand", "10-20", "10-16")
    val config = configWithOutbound(security = AppConfig.TLS)
    val result =
      step(
        createSettings(fragmentEnabled = true, fragmentLength = "200-400"),
        catalogueWith(tight),
      ).applyOutboundFragment(config, profile(antiDpiStrategyId = "tight"))

    val fragment = result.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }
    assertEquals("200-400", fragment.settings?.fragment?.length)
  }

  @Test
  fun `applyOutboundFragment - stamped profile strategy enables the fragment without any global toggle`() {
    val tight = AntiDpiStrategy("tight", "tlshello", "20-50", "5-10", "rand", "10-20", "10-16")
    val config = configWithOutbound(security = AppConfig.TLS)
    val result =
      step(
        createSettings(fragmentEnabled = false, evasiveEnabled = false),
        catalogueWith(tight),
      ).applyOutboundFragment(config, profile(antiDpiStrategyId = "tight"))

    val fragment = result.outbounds.first { it.tag == AppConfig.TAG_FRAGMENT }
    assertEquals("20-50", fragment.settings?.fragment?.length)
    assertEquals(AppConfig.TAG_FRAGMENT, config.outbounds[0].streamSettings?.sockopt?.dialerProxy)
  }

  @Test
  fun `applyMoreOutbounds - does not chain subscription proxies once the fragment owns the dial`() {
    unmockkObject(KeyValueStorage)
    mockkObject(KeyValueStorage)
    every { KeyValueStorage.decodeSubscription(any()) } returns null

    val config = configWithOutbound(security = AppConfig.TLS)
    config.outbounds.add(Outbound(protocol = AppConfig.PROTOCOL_FREEDOM, tag = AppConfig.TAG_FRAGMENT))
    val result = step(createSettings()).applyMoreOutbounds(config, profile().subscriptionId)

    assertEquals(2, result.outbounds.size)
    assertNull(config.outbounds[0].streamSettings?.sockopt?.dialerProxy)
    verify(exactly = 0) { KeyValueStorage.decodeSubscription(any()) }
    unmockkObject(KeyValueStorage)
  }

  private fun configWithOutbound(security: String?) =
    V2rayConfig(
      log = V2rayConfig.Log(),
      inbounds = arrayListOf(),
      outbounds =
        arrayListOf(
          Outbound(
            protocol = Protocol.Vless.name.lowercase(),
            streamSettings = StreamSettings(security = security),
          ),
        ),
      routing = V2rayConfig.Routing(domainStrategy = "AsIs", rules = arrayListOf()),
    )
}
