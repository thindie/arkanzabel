package com.thindie.rknzbl.application.di

import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import com.thindie.rknzbl.BuildConfig
import com.thindie.rknzbl.appfeatures.home.HomeFlow
import com.thindie.rknzbl.appfeatures.home.data.ConnectionProfileRepositoryImpl
import com.thindie.rknzbl.appfeatures.home.data.ProfileHttpGateway
import com.thindie.rknzbl.appfeatures.home.data.ProfileHttpGatewayImpl
import com.thindie.rknzbl.appfeatures.home.data.V2RayVpnServiceGateway
import com.thindie.rknzbl.appfeatures.home.data.VpnServiceGateway
import com.thindie.rknzbl.appfeatures.home.di.HomeFlowModule
import com.thindie.rknzbl.appfeatures.profiles.ProfilesFlow
import com.thindie.rknzbl.appfeatures.profiles.di.ProfilesFlowModule
import com.thindie.rknzbl.appfeatures.settings.SettingsFlow
import com.thindie.rknzbl.appfeatures.settings.data.PerAppProxyRepositoryImpl
import com.thindie.rknzbl.appfeatures.settings.data.SettingsRepositoryImpl
import com.thindie.rknzbl.appfeatures.settings.data.source.SourceMirrorResolver
import com.thindie.rknzbl.appfeatures.settings.di.SettingsFlowModule
import com.thindie.rknzbl.appfeatures.settings.domain.PerAppProxyRepository
import com.thindie.rknzbl.application.Application
import com.thindie.rknzbl.application.work.GlobalJobManager
import com.thindie.rknzbl.appversion.AppVersion
import com.thindie.rknzbl.appversion.AppVersionResolver
import com.thindie.rknzbl.appversion.AppVersionResolverImpl
import com.thindie.rknzbl.domain.ConnectionProfileRepository
import com.thindie.rknzbl.domain.SettingsRepository
import com.v2ray.ang.runtime.KeyValueStorage
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Root dependency graph.
 *
 * One flow == one module. Feature-specific modules ([HomeFlowModule], [ProfilesFlowModule],
 * [SettingsFlowModule]) are created once here and injected into flows via [inject].
 * Flows only need the Router; repositories come from this scope.
 *
 */
class ApplicationScope private constructor(application: Application) {
  val coroutineScope =
    CoroutineScope(
      SupervisorJob() + Dispatchers.Default +
        CoroutineExceptionHandler { _, e -> "${e.message}" },
    )

  val globalJobManager = GlobalJobManager(coroutineScope)
  val vpnStateTracker: VpnServiceGateway = V2RayVpnServiceGateway.instance(application)

  private val profileHttpGateway: ProfileHttpGateway by lazy {
    ProfileHttpGatewayImpl(
      userNameDefault = WEBDAV_DEFAULT_USERNAME.orEmpty(),
      passwordDefault = WEBDAV_DEFAULT_PASSWORD.orEmpty(),
      ipcMainBroadcastReceiver = application.mainBroadcastReceiver,
    )
  }

  private val appVersionResolver: AppVersionResolver =
    AppVersionResolverImpl(
      gateway = profileHttpGateway,
      versionUrl = BuildConfig.WEBDAV_VERSION_TXT_URL,
      localVersion = AppVersion.parse(BuildConfig.VERSION_NAME) ?: AppVersion(0),
      storage = KeyValueStorage,
    ).also { it.start(coroutineScope) }

  private val mirrorResolver = SourceMirrorResolver()

  val connectionProfileRepository: ConnectionProfileRepository =
    ConnectionProfileRepositoryImpl(
      storage = KeyValueStorage,
      httpGateway = profileHttpGateway,
      vpnGateway = vpnStateTracker,
      mirrorResolver = mirrorResolver,
    )

  val settingsRepository: SettingsRepository =
    SettingsRepositoryImpl(
      storage = KeyValueStorage,
    )

  private val updateLocaleFn: (String) -> Unit = { code ->
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val localeManager = application.getSystemService(LocaleManager::class.java)
      localeManager.applicationLocales = LocaleList.forLanguageTags(code)
    }
  }

  val homeFlowModule =
    HomeFlowModule(
      connectionProfileRepository = connectionProfileRepository,
      globalJobManager = globalJobManager,
      context = application,
      appVersionResolver = appVersionResolver,
    )

  val profilesFlowModule =
    ProfilesFlowModule(
      connectionProfileRepository = connectionProfileRepository,
      globalJobManager = globalJobManager,
    )

  private val perAppProxyRepository: PerAppProxyRepository =
    PerAppProxyRepositoryImpl(appContext = application, storage = KeyValueStorage)

  val settingsFlowModule =
    SettingsFlowModule(
      settingsRepository = settingsRepository,
      connectionsProfileRepository = connectionProfileRepository,
      perAppProxyRepository = perAppProxyRepository,
      globalJobManager = globalJobManager,
      updateLocale = updateLocaleFn,
    )

  fun inject(homeFlow: HomeFlow) {
    homeFlow.flowModule = homeFlowModule
  }

  fun inject(settingsFlow: SettingsFlow) {
    settingsFlow.flowModule = settingsFlowModule
  }

  fun inject(profilesFlow: ProfilesFlow) {
    profilesFlow.flowModule = profilesFlowModule
  }

  companion object {
    private val WEBDAV_DEFAULT_USERNAME: String? = BuildConfig.WEBDAV_DEFAULT_USERNAME.takeIf { it.isNotBlank() }
    private val WEBDAV_DEFAULT_PASSWORD: String? = BuildConfig.WEBDAV_DEFAULT_PASSWORD.takeIf { it.isNotBlank() }

    fun configure(application: Application): ApplicationScope {
      return ApplicationScope(application)
    }
  }
}
