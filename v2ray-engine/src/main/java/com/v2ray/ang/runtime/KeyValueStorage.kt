package com.v2ray.ang.runtime

import android.content.Context
import com.google.gson.JsonIOException
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig
import com.v2ray.ang.AppConfig.PREF_ROUTING_RULESET
import com.v2ray.ang.dto.ConnectionProfile
import com.v2ray.ang.dto.RulesetItem
import com.v2ray.ang.dto.SubscriptionItem
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.Utils

object KeyValueStorage {
  /** [IllegalStateException.message] when Gson failed to serialize a [ConnectionProfile]. */
  const val ERROR_MESSAGE_PROFILE_JSON_FAILED = "ARKNZBL_PROFILE_JSON_FAILED"

  fun initialize(context: Context) {
    MMKV.initialize(context)
  }

  private const val ID_MAIN = "MAIN"
  private const val ID_PROFILE_FULL_CONFIG = "PROFILE_FULL_CONFIG"
  private const val ID_SERVER_RAW = "SERVER_RAW"
  private const val ID_SUB = "SUB"
  private const val ID_SETTING = "SETTING"
  private const val KEY_SELECTED_SERVER = "SELECTED_SERVER"
  private const val KEY_LAST_CONNECTION_PROFILE = "LAST_CONNECTION_PROFILE"
  private const val KEY_ANG_CONFIGS = "ANG_CONFIGS"
  private val mainStorage by lazy { MMKV.mmkvWithID(ID_MAIN, MMKV.MULTI_PROCESS_MODE) }
  private val profileFullStorage by lazy {
    MMKV.mmkvWithID(
      ID_PROFILE_FULL_CONFIG,
      MMKV.MULTI_PROCESS_MODE,
    )
  }
  private val serverRawStorage by lazy { MMKV.mmkvWithID(ID_SERVER_RAW, MMKV.MULTI_PROCESS_MODE) }
  private val subStorage by lazy { MMKV.mmkvWithID(ID_SUB, MMKV.MULTI_PROCESS_MODE) }
  private val settingsStorage by lazy { MMKV.mmkvWithID(ID_SETTING, MMKV.MULTI_PROCESS_MODE) }

  fun getSelectServer(): String? = mainStorage.decodeString(KEY_SELECTED_SERVER)

  fun setLastConnectionProfile(profile: ConnectionProfile) {
    encodeSettings(KEY_LAST_CONNECTION_PROFILE, JsonUtil.toJson(profile))
  }

  fun getLastConnectionProfile(): ConnectionProfile? =
    decodeSettingsString(KEY_LAST_CONNECTION_PROFILE)?.let {
      JsonUtil.fromJson(it, ConnectionProfile::class.java)
    }

  fun encodeServerList(serverList: List<String>) {
    mainStorage.encode(KEY_ANG_CONFIGS, JsonUtil.toJson(serverList))
  }

  fun decodeServerList(): List<String> {
    val json = mainStorage.decodeString(KEY_ANG_CONFIGS)
    return if (json.isNullOrBlank()) {
      emptyList()
    } else {
      JsonUtil.fromJson(json, Array<String>::class.java)?.toList() ?: emptyList()
    }
  }

  fun decodeServerConfig(guid: String): ConnectionProfile? {
    if (guid.isBlank()) return null
    val json = profileFullStorage.decodeString(guid)
    if (json.isNullOrBlank()) return null
    return JsonUtil.fromJson(json, ConnectionProfile::class.java)
  }

  fun encodeServerConfig(
    guid: String,
    config: ConnectionProfile,
  ): String {
    val key =
      when {
        guid.isNotBlank() -> guid
        else -> {
          val u = Utils.getUuid()
          if (u.isNotBlank()) u else "p${System.nanoTime()}"
        }
      }
    val json =
      try {
        JsonUtil.toJson(config)
      } catch (e: JsonIOException) {
        throw IllegalStateException(ERROR_MESSAGE_PROFILE_JSON_FAILED, e)
      }
    profileFullStorage.encode(key, json)
    val serverList = decodeServerList().toMutableList()
    if (!serverList.contains(key)) {
      serverList.add(0, key)
      encodeServerList(serverList)
      if (getSelectServer().isNullOrBlank()) {
        mainStorage.encode(KEY_SELECTED_SERVER, key)
      }
    }
    return key
  }

  fun decodeServerRaw(guid: String): String? = serverRawStorage.decodeString(guid)

  fun decodeSubscription(subscriptionId: String): SubscriptionItem? {
    val json = subStorage.decodeString(subscriptionId) ?: return null
    return JsonUtil.fromJson(json, SubscriptionItem::class.java)
  }

  fun decodeRoutingRulesets(): List<RulesetItem>? {
    val ruleset = settingsStorage.decodeString(PREF_ROUTING_RULESET)
    if (ruleset.isNullOrEmpty()) return null
    return JsonUtil.fromJson(ruleset, Array<RulesetItem>::class.java)?.toList() ?: emptyList()
  }

  fun encodeRoutingRulesets(rulesetList: List<RulesetItem>?) {
    if (rulesetList.isNullOrEmpty()) {
      encodeSettings(PREF_ROUTING_RULESET, "")
    } else {
      encodeSettings(PREF_ROUTING_RULESET, JsonUtil.toJson(rulesetList))
    }
  }

  fun encodeSettings(
    key: String,
    value: String?,
  ): Boolean = settingsStorage.encode(key, value)

  fun encodeSettings(
    key: String,
    value: Int,
  ): Boolean = settingsStorage.encode(key, value)

  fun encodeSettings(
    key: String,
    value: Long,
  ): Boolean = settingsStorage.encode(key, value)

  fun encodeSettings(
    key: String,
    value: Float,
  ): Boolean = settingsStorage.encode(key, value)

  fun encodeSettings(
    key: String,
    value: Boolean,
  ): Boolean = settingsStorage.encode(key, value)

  fun encodeSettings(
    key: String,
    value: Set<String>,
  ): Boolean = settingsStorage.encode(key, value.toMutableSet())

  fun decodeSettingsString(key: String): String? = settingsStorage.decodeString(key)

  fun decodeSettingsString(
    key: String,
    defaultValue: String?,
  ): String? = settingsStorage.decodeString(key, defaultValue)

  fun decodeSettingsStringAsInt(
    key: String,
    defaultValue: Int,
  ): Int = decodeSettingsString(key)?.toIntOrNull() ?: defaultValue

  fun decodeSettingsInt(
    key: String,
    defaultValue: Int,
  ): Int = settingsStorage.decodeInt(key, defaultValue)

  fun decodeSettingsLong(
    key: String,
    defaultValue: Long,
  ): Long = settingsStorage.decodeLong(key, defaultValue)

  fun decodeSettingsFloat(
    key: String,
    defaultValue: Float,
  ): Float = settingsStorage.decodeFloat(key, defaultValue)

  fun decodeSettingsBool(key: String): Boolean = settingsStorage.decodeBool(key, false)

  fun decodeSettingsBool(
    key: String,
    defaultValue: Boolean,
  ): Boolean = settingsStorage.decodeBool(key, defaultValue)

  fun decodeSettingsStringSet(key: String): Set<String>? = settingsStorage.decodeStringSet(key)?.toSet()

  fun setVpnSessionActive(active: Boolean) {
    mainStorage.encode(AppConfig.PREF_VPN_SESSION_ACTIVE, active)
  }

  fun isVpnSessionActive(): Boolean = mainStorage.decodeBool(AppConfig.PREF_VPN_SESSION_ACTIVE, false)

  fun setVpnSessionStartEpochMs(epochMs: Long) {
    mainStorage.encode(AppConfig.PREF_VPN_SESSION_START_EPOCH_MS, epochMs)
  }

  fun getVpnSessionStartEpochMs(): Long = mainStorage.decodeLong(AppConfig.PREF_VPN_SESSION_START_EPOCH_MS, 0L)

  fun clearVpnSessionRuntime() {
    setVpnSessionActive(false)
    setVpnSessionStartEpochMs(0L)
  }

  private const val KEY_REMOTE_VERSION = "remote_version"
  private const val KEY_REMOTE_VERSION_FETCHED_AT_MS = "remote_version_fetched_at_ms"

  /** Latest remote version string fetched from the update source, or null when never fetched. */
  fun decodeRemoteVersion(): String? = settingsStorage.decodeString(KEY_REMOTE_VERSION)

  /** Epoch millis of the last successful remote-version fetch, or 0L when never fetched. */
  fun decodeRemoteVersionFetchedAtMs(): Long = settingsStorage.decodeLong(KEY_REMOTE_VERSION_FETCHED_AT_MS, 0L)

  /** Persists [versionRaw] together with the current time as its fetch timestamp. */
  fun storeRemoteVersion(
    versionRaw: String,
    fetchedAtMs: Long,
  ) {
    settingsStorage.encode(KEY_REMOTE_VERSION, versionRaw)
    settingsStorage.encode(KEY_REMOTE_VERSION_FETCHED_AT_MS, fetchedAtMs)
  }

  // === Custom source URL (redesigned settings) ===
  // Presence of a non-blank URL means the custom source is active — no separate flag.
  private const val KEY_CUSTOM_SOURCE_URL = "custom_source_url"

  fun getCustomSourceUrl(): String? = decodeSettingsString(KEY_CUSTOM_SOURCE_URL)?.takeIf { it.isNotBlank() }

  /** Persists [url]; null/blank clears the key (disables the custom source). */
  fun setCustomSourceUrl(url: String?) {
    if (url.isNullOrBlank()) {
      settingsStorage.removeValueForKey(KEY_CUSTOM_SOURCE_URL)
    } else {
      encodeSettings(KEY_CUSTOM_SOURCE_URL, url)
    }
  }

  fun getThemeMode(): String? = decodeSettingsString(KEY_THEME_MODE)

  fun setThemeMode(mode: String): Boolean {
    return encodeSettings(KEY_THEME_MODE, mode)
  }
}

private const val KEY_THEME_MODE = "theme_mode"
