package com.v2ray.ang.runtimebuilder

import com.thindie.engine.core.Log
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.AntiDpiStrategy
import com.v2ray.ang.dto.AntiDpiStrategyCatalogue
import com.v2ray.ang.dto.ConnectionProfile
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.dto.V2rayConfig.Outbound
import com.v2ray.ang.dto.V2rayConfig.Outbound.OutSettings
import com.v2ray.ang.dto.V2rayConfig.Outbound.StreamSettings
import com.v2ray.ang.enums.NetworkType
import com.v2ray.ang.enums.Protocol
import com.v2ray.ang.error.OutboundConfigError
import com.v2ray.ang.runtime.KeyValueStorage
import com.v2ray.ang.runtime.SettingsManager
import com.v2ray.ang.util.JsonUtil

internal class OutboundConfigStep(
  private val settings: SettingsReader,
  private val convertProfile2Outbound: (ConnectionProfile) -> Outbound?,
  private val antiDpiCatalogue: () -> AntiDpiStrategyCatalogue = { AntiDpiStrategyCatalogue.current },
) {
  fun applyOutbounds(
    v2rayConfig: V2rayConfig,
    connectionProfile: ConnectionProfile,
  ): V2rayConfig {
    val outbound =
      convertProfile2Outbound(connectionProfile) ?: throw OutboundConfigError(
        message = "Outbound mapping failed for protocol ${connectionProfile.protocol}",
        source = "OutboundConfigStep.applyOutbounds",
      )
    val ret = applyGlobalOutboundSettings(outbound)
    if (!ret) {
      throw OutboundConfigError(
        message = "Failed to apply global outbound settings",
        source = "OutboundConfigStep.applyGlobalOutboundSettings",
      )
    }

    if (v2rayConfig.outbounds.isNotEmpty()) {
      v2rayConfig.outbounds[0] = outbound
    } else {
      v2rayConfig.outbounds.add(outbound)
    }
    return applyOutboundFragment(v2rayConfig, connectionProfile)
  }

  fun applyMoreOutbounds(
    v2rayConfig: V2rayConfig,
    subscriptionId: String,
  ): V2rayConfig {
    if (isFragmentEnabled() || fragmentOwnsTheDial(v2rayConfig)) {
      return v2rayConfig
    }
    if (subscriptionId.isEmpty()) return v2rayConfig

    try {
      val subItem = KeyValueStorage.decodeSubscription(subscriptionId) ?: return v2rayConfig
      val outbound = v2rayConfig.outbounds[0]

      val prevNode = SettingsManager.getServerViaRemarks(subItem.prevProfile)
      if (prevNode != null) {
        val prevOutbound = convertProfile2Outbound(prevNode)
        if (prevOutbound != null) {
          applyGlobalOutboundSettings(prevOutbound)
          prevOutbound.tag = AppConfig.TAG_PROXY + "2"
          v2rayConfig.outbounds.add(prevOutbound)
          outbound.ensureSockopt().dialerProxy = prevOutbound.tag
        }
      }

      val nextNode = SettingsManager.getServerViaRemarks(subItem.nextProfile)
      if (nextNode != null) {
        val nextOutbound = convertProfile2Outbound(nextNode)
        if (nextOutbound != null) {
          applyGlobalOutboundSettings(nextOutbound)
          nextOutbound.tag = AppConfig.TAG_PROXY
          v2rayConfig.outbounds.add(0, nextOutbound)
          outbound.tag = AppConfig.TAG_PROXY + "1"
          nextOutbound.ensureSockopt().dialerProxy = outbound.tag
        }
      }
    } catch (runtime: RuntimeException) {
      Log.e({ "Failed to configure more outbounds" }, AppConfig.TAG, runtime)
      throw OutboundConfigError(
        message = "Failed to configure more outbounds",
        source = "OutboundConfigStep.applyMoreOutbounds",
        cause = runtime,
      )
    }
    return v2rayConfig
  }

  fun applyGlobalOutboundSettings(outbound: Outbound): Boolean {
    try {
      var muxEnabled = settings.getBool(AppConfig.PREF_MUX_ENABLED, false)
      val protocol = outbound.protocol
      if (protocol.equals(Protocol.ShadowSocks.name, true) ||
        protocol.equals(Protocol.Socks.name, true) ||
        protocol.equals(Protocol.Http.name, true) ||
        protocol.equals(Protocol.Trojan.name, true) ||
        protocol.equals(Protocol.WireGuard.name, true) ||
        protocol.equals(Protocol.Hysteria2.name, true)
      ) {
        muxEnabled = false
      } else if (outbound.streamSettings?.network == NetworkType.XHTTP.type) {
        muxEnabled = false
      }

      if (muxEnabled) {
        outbound.mux?.enabled = true
        outbound.mux?.concurrency =
          settings.getString(AppConfig.PREF_MUX_CONCURRENCY, "8").orEmpty().toInt()
        outbound.mux?.xudpConcurrency =
          settings.getString(AppConfig.PREF_MUX_XUDP_CONCURRENCY, "16").orEmpty().toInt()
        outbound.mux?.xudpProxyUDP443 =
          settings.getString(AppConfig.PREF_MUX_XUDP_QUIC, "reject")
        if (protocol.equals(Protocol.Vless.name, true) &&
          outbound.settings?.vnext?.first()?.users?.first()?.flow?.isNotEmpty() == true
        ) {
          outbound.mux?.concurrency = -1
        }
      } else {
        outbound.mux?.enabled = false
        outbound.mux?.concurrency = -1
      }

      // Keep the outbound TCP connection alive between packets so idle connections are not
      // closed by the server / caught by DPI as "dead".
      outbound.ensureSockopt().tcpKeepAliveIdle = AppConfig.OUTBOUND_TCP_KEEPALIVE_IDLE_SECONDS

      if (protocol.equals(Protocol.WireGuard.name, true)) {
        var localTunAddr =
          if (outbound.settings?.address == null) {
            listOf(AppConfig.WIREGUARD_LOCAL_ADDRESS_V4)
          } else {
            outbound.settings?.address as List<*>
          }
        if (!settings.getBool(AppConfig.PREF_PREFER_IPV6, false)) {
          localTunAddr = listOf(localTunAddr.first())
        }
        outbound.settings?.address = localTunAddr
      }

      if (outbound.streamSettings?.network == AppConfig.DEFAULT_NETWORK &&
        outbound.streamSettings?.tcpSettings?.header?.type == AppConfig.HEADER_TYPE_HTTP
      ) {
        val path = outbound.streamSettings?.tcpSettings?.header?.request?.path
        val host = outbound.streamSettings?.tcpSettings?.header?.request?.headers?.host

        val requestString: String by lazy {
          """
          {"version":"1.1","method":"GET","headers":
          {
          "User-Agent"
          :["Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko)
          Chrome/126.0.6478.122 Mobile Safari/537.36"],
          "Accept-Encoding":["gzip, deflate"],
          "Connection":["keep-alive"],
          "Pragma":"no-cache"}}
          """.trimIndent()
        }
        outbound.streamSettings?.tcpSettings?.header?.request =
          JsonUtil.fromJson(
            requestString,
            StreamSettings.TcpSettings.Header.Request::class.java,
          )
        outbound.streamSettings?.tcpSettings?.header?.request?.path = if (path.isNullOrEmpty()) listOf("/") else path
        outbound.streamSettings?.tcpSettings?.header?.request?.headers?.host = host
      }
    } catch (runtime: RuntimeException) {
      Log.e({ "Failed to update outbound with global settings" }, AppConfig.TAG, runtime)
      return false
    }
    return true
  }

  fun applyOutboundFragment(
    v2rayConfig: V2rayConfig,
    connectionProfile: ConnectionProfile,
  ): V2rayConfig {
    try {
      if (!fragmentAppliesTo(connectionProfile)) {
        return v2rayConfig
      }
      if (v2rayConfig.outbounds[0].streamSettings?.security != AppConfig.TLS &&
        v2rayConfig.outbounds[0].streamSettings?.security != AppConfig.REALITY
      ) {
        return v2rayConfig
      }

      val fragmentOutbound =
        Outbound(
          protocol = AppConfig.PROTOCOL_FREEDOM,
          tag = AppConfig.TAG_FRAGMENT,
          mux = null,
        )

      val strategy =
        adaptedTo(
          resolveStrategy(connectionProfile),
          v2rayConfig.outbounds[0].streamSettings?.security,
        )

      fragmentOutbound.settings =
        OutSettings(
          fragment =
            OutSettings.Fragment(
              packets = strategy.packets,
              length = strategy.length,
              interval = strategy.interval,
            ),
          noises =
            listOf(
              OutSettings.Noise(
                type = strategy.noiseType,
                packet = strategy.noisePacket,
                delay = strategy.noiseDelay,
              ),
            ),
        )
      fragmentOutbound.streamSettings =
        StreamSettings(
          sockopt =
            StreamSettings.Sockopt(
              tcpNoDelay = true,
              mark = 255,
            ),
        )
      v2rayConfig.outbounds.add(fragmentOutbound)

      v2rayConfig.outbounds[0].streamSettings?.sockopt =
        StreamSettings.Sockopt(
          dialerProxy = AppConfig.TAG_FRAGMENT,
          tcpKeepAliveIdle = AppConfig.OUTBOUND_TCP_KEEPALIVE_IDLE_SECONDS,
        )
    } catch (runtime: RuntimeException) {
      Log.e({ "Failed to update outbound fragment" }, AppConfig.TAG, runtime)
      throw OutboundConfigError(
        message = "Failed to update outbound fragment",
        source = "OutboundConfigStep.applyOutboundFragment",
        cause = runtime,
      )
    }
    return v2rayConfig
  }

  /**
   * Chooses the fragment strategy for one profile. Expert preferences win outright. Otherwise a
   * catalogue id the profile carries, e.g. from a future measurement sweep, is taken from the
   * catalogue. Otherwise evasive mode rotates the catalogue deterministically for the profile.
   * The fallback is the catalogue's default row, which under the builtin catalogue is exactly the
   * combination shipped before catalogues existed.
   */
  private fun resolveStrategy(connectionProfile: ConnectionProfile): AntiDpiStrategy {
    val fromPreferences =
      AntiDpiStrategy.fromPreferences(
        packets = settings.getString(AppConfig.PREF_FRAGMENT_PACKETS),
        length = settings.getString(AppConfig.PREF_FRAGMENT_LENGTH),
        interval = settings.getString(AppConfig.PREF_FRAGMENT_INTERVAL),
      )
    if (fromPreferences != AntiDpiStrategy.DEFAULT) return fromPreferences
    val catalogue = antiDpiCatalogue()
    connectionProfile.antiDpiStrategyId
      ?.let { catalogue.byId(it) }
      ?.let { return it }
    if (evasiveEnabled()) return catalogue.rotatedFor(connectionProfile.evasiveSeed())
    return catalogue.byId(AntiDpiStrategy.DEFAULT.id) ?: AntiDpiStrategy.DEFAULT
  }

  private fun evasiveEnabled(): Boolean = settings.getBool(AppConfig.PREF_ANTI_DPI_EVASIVE, false)

  /**
   * The fragment outbound owns the proxy connection through `dialerProxy`, so it is enabled by
   * either the explicit expert setting or evasive anti-DPI mode. Keeping one predicate here means
   * `applyMoreOutbounds` (which must not chain outbounds once fragment proxies the dial) stays
   * consistent with `applyOutboundFragment`.
   */
  private fun isFragmentEnabled(): Boolean =
    settings.getBool(AppConfig.PREF_FRAGMENT_ENABLED, false) ||
      evasiveEnabled()

  /**
   * A strategy id stamped on the profile by an anti-DPI sweep enables the fragment outbound on its
   * own. The sweep measures strategies through this same config path, so the strategy it stamps
   * must also apply to ordinary connects, without the expert toggle or evasive mode.
   */
  private fun fragmentAppliesTo(connectionProfile: ConnectionProfile): Boolean =
    isFragmentEnabled() || connectionProfile.antiDpiStrategyId != null

  /**
   * True once `applyOutbounds` has installed the fragment outbound that proxies the dial through
   * `dialerProxy`, regardless of which gate enabled it.
   */
  private fun fragmentOwnsTheDial(v2rayConfig: V2rayConfig): Boolean =
    v2rayConfig.outbounds
      .any { it.tag == AppConfig.TAG_FRAGMENT }

  /**
   * Constrains a [AntiDpiStrategy] to the security layer of the main outbound. Under `tls` only the
   * ClientHello is a useful thing to split, so a count range is reverted to `tlshello`; under
   * `reality` the ClientHello is already bound into the handshake, so `tlshello` is replaced by a
   * record count range.
   */
  private fun adaptedTo(
    strategy: AntiDpiStrategy,
    security: String?,
  ): AntiDpiStrategy {
    val reality = security == AppConfig.REALITY && strategy.packets == AntiDpiStrategy.PACKETS_TLS_HELLO
    val tls = security == AppConfig.TLS && strategy.packets != AntiDpiStrategy.PACKETS_TLS_HELLO
    return when {
      reality -> strategy.copy(packets = REALITY_FRAGMENT_PACKETS)
      tls -> strategy.copy(packets = AntiDpiStrategy.PACKETS_TLS_HELLO)
      else -> strategy
    }
  }
}

private const val REALITY_FRAGMENT_PACKETS = "1-3"
