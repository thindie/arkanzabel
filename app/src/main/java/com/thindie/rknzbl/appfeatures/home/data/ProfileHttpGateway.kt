package com.thindie.rknzbl.appfeatures.home.data

import com.thindie.engine.core.Log
import com.thindie.rknzbl.error.AppError
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.ConnectionProfile
import com.v2ray.ang.ipc.DaemonToMain
import com.v2ray.ang.ipc.FromMainToDaemon
import com.v2ray.ang.ipc.IpcMainBroadcastReceiver
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.http.isSuccess
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds

/**
 * Thin HTTP layer for profile sources: plain subscription and version fetch.
 *
 * Keeps all Ktor clients and request plumbing out of [ConnectionProfileRepositoryImpl] so the
 * repository can be unit-tested with a fake gateway.
 */
interface ProfileHttpGateway {
  suspend fun fetchSource(url: String): String

  suspend fun ping(profile: ConnectionProfile): ConnectionProfile
}

class ProfileHttpGatewayImpl(
  private val ipcMainBroadcastReceiver: IpcMainBroadcastReceiver,
) : ProfileHttpGateway {
  private val httpClient: HttpClient by lazy {
    HttpClient(CIO) {
      engine {
        maxConnectionsCount = MAX_CONNECTIONS_COUNT
      }
      install(HttpTimeout) {
        requestTimeoutMillis = REQUEST_TIMEOUT_MS
        connectTimeoutMillis = CONNECT_TIMEOUT_MS
        socketTimeoutMillis = SOCKET_TIMEOUT_MS
      }
    }
  }

  override suspend fun fetchSource(url: String): String =
    withTimeoutOrNull(REQUEST_TIMEOUT) {
      try {
        val response = httpClient.get(url)
        if (!response.status.isSuccess()) {
          throw AppError.ServerError.HttpRequestFailed(response.status.value)
        }
        val result = response.body<String>().trim()
        Log.d({ "Remote GET: status=${response.status}, body length=${result.length}" }, LOG_TAG)
        if (result.isNotEmpty()) {
          Log.d({ "Remote GET body: ${result.take(500)}" }, LOG_TAG)
        }
        result
      } catch (e: CancellationException) {
        throw e
      } catch (_: HttpRequestTimeoutException) {
        throw AppError.ServerError.TimeOut
      } catch (_: IOException) {
        throw AppError.ServerError.ConnectionFailed
      }
    } ?: throw AppError.ServerError.TimeOut

  override suspend fun ping(profile: ConnectionProfile): ConnectionProfile {
    val requestId = UUID.randomUUID().toString()
    return coroutineScope {
      val response =
        async(start = CoroutineStart.UNDISPATCHED) {
          withTimeoutOrNull(PROFILE_PING_TIMEOUT_MS) {
            IpcMainBroadcastReceiver.events
              .filterIsInstance<DaemonToMain.ProfileMeasured>()
              .first { it.requestId == requestId }
          }
        }
      ipcMainBroadcastReceiver.send(FromMainToDaemon.MeasureProfile(profile, requestId))
      response.await()?.profile ?: profile.copy(delay = -1L)
    }
  }
}

private const val MAX_CONNECTIONS_COUNT = 32
private const val REQUEST_TIMEOUT_MS = 300_000L
private const val CONNECT_TIMEOUT_MS = 30_000L
private const val SOCKET_TIMEOUT_MS = 300_000L
private const val PROFILE_PING_TIMEOUT_MS = 35_000L
private val REQUEST_TIMEOUT = 5.seconds

private val LOG_TAG = AppConfig.TAG
