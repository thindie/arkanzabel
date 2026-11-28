package com.thindie.rknzbl.appfeatures.settings.data.source

/**
 * Routing policy family of a built-in subscription source.
 *
 * Blacklist sources proxy all traffic except listed domestic ranges; whitelist sources send
 * traffic direct except listed targets. Crossing families silently changes which networks see
 * the user's traffic, so automatic source fallback only ever moves within one family.
 */
enum class SourcePolicy { Blacklist, Whitelist }

data class ProfileSourcePreset(
  val url: String,
  val policy: SourcePolicy,
)

/**
 * The built-in subscription sources selectable in Settings -> Source.
 *
 * Mirrored here without UI dependencies so background profile balancing can reason about routing
 * policy. Keep in sync with [com.thindie.rknzbl.appfeatures.settings.ui.source.SourceScreenContent].
 */
object ProfileSourcePresets {
  val all: List<ProfileSourcePreset> =
    listOf(
      ProfileSourcePreset(BLACK_SS_ALL_RUS, SourcePolicy.Blacklist),
      ProfileSourcePreset(BLACK_VLESS_RUS, SourcePolicy.Blacklist),
      ProfileSourcePreset(BLACK_VLESS_RUS_MOBILE, SourcePolicy.Blacklist),
      ProfileSourcePreset(WHITE_CIDR_RU_ALL, SourcePolicy.Whitelist),
      ProfileSourcePreset(WHITE_REALITY_RUS_MOBILE, SourcePolicy.Whitelist),
      ProfileSourcePreset(WHITE_REALITY_RUS_MOBILE_2, SourcePolicy.Whitelist),
      ProfileSourcePreset(WHITE_CIDR_RU_CHECKED, SourcePolicy.Whitelist),
    )

  /** The [SourcePolicy] of [url], or null when it is not one of the built-in presets. */
  fun policyOf(url: String?): SourcePolicy? = all.firstOrNull { it.url == url }?.policy

  /** Built-in presets of the same [policy] the current source belongs to, excluding [url] itself. */
  fun alternatives(
    url: String,
    policy: SourcePolicy,
  ): List<ProfileSourcePreset> = all.filter { it.policy == policy && it.url != url }

  const val BLACK_SS_ALL_RUS =
    "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/refs/heads/main/BLACK_SS%2BAll_RUS.txt"
  const val BLACK_VLESS_RUS =
    "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/refs/heads/main/BLACK_VLESS_RUS.txt"
  const val BLACK_VLESS_RUS_MOBILE =
    "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/refs/heads/main/BLACK_VLESS_RUS_mobile.txt"
  const val WHITE_CIDR_RU_ALL =
    "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/refs/heads/main/WHITE-CIDR-RU-all.txt"
  const val WHITE_REALITY_RUS_MOBILE =
    "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/refs/heads/main/Vless-Reality-White-Lists-Rus-Mobile.txt"
  const val WHITE_REALITY_RUS_MOBILE_2 =
    "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/refs/heads/main/Vless-Reality-White-Lists-Rus-Mobile-2.txt"
  const val WHITE_CIDR_RU_CHECKED =
    "https://raw.githubusercontent.com/igareck/vpn-configs-for-russia/refs/heads/main/WHITE-CIDR-RU-checked.txt"
}
