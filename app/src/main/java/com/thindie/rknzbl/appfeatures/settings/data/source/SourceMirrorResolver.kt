package com.thindie.rknzbl.appfeatures.settings.data.source

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class SourceKind(val fileName: String) {
  ShadowSocks("BLACK_SS%2BAll_RUS.txt"),
  Vless("BLACK_VLESS_RUS.txt"),
  VlessMobile("BLACK_VLESS_RUS_mobile.txt"),
  WhiteCidr("WHITE-CIDR-RU-all.txt"),
  WhiteReality("Vless-Reality-White-Lists-Rus-Mobile.txt"),
  WhiteChecked("WHITE-CIDR-RU-checked.txt"),
  ;

  companion object {
    fun kindOf(url: String): SourceKind? = entries.firstOrNull { url.substringAfterLast('/') == it.fileName }
  }
}

class SourceMirrorResolver {
  private val currentMirrorIndex = MutableStateFlow<Map<SourceKind, Int>>(emptyMap())

  fun mirrorsFor(
    kind: SourceKind,
    primaryUrl: String,
  ): List<String> {
    if (kind == SourceKind.ShadowSocks) {
      return listOf(primaryUrl)
    }
    return listOf(
      primaryUrl,
      "https://gitlab.com/igareck/vpn-configs-for-russia/-/raw/main/${kind.fileName}",
      "https://bitbucket.org/igareck/vpn-configs-for-russia/raw/main/${kind.fileName}",
      "https://codeberg.org/igareck/vpn-configs-for-russia/raw/branch/main/${kind.fileName}",
      "https://gitea.com/igareck/vpn-configs-for-russia/raw/branch/main/${kind.fileName}",
      "https://git.sr.ht/~igareck/vpn-configs-for-russia/blob/main/${kind.fileName}",
      "https://raw.githack.com/igareck/vpn-configs-for-russia/main/${kind.fileName}",
    )
  }

  fun startIndex(kind: SourceKind): Int = currentMirrorIndex.value[kind] ?: 0

  fun remember(
    kind: SourceKind,
    index: Int,
  ) {
    currentMirrorIndex.update { it + (kind to index) }
  }

  fun reset(kind: SourceKind) {
    currentMirrorIndex.update { it - kind }
  }
}
