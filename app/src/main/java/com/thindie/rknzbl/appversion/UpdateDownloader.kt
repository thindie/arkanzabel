package com.thindie.rknzbl.appversion

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.core.content.getSystemService
import com.thindie.rknzbl.R

/**
 * Serves the newest published build straight from the GitHub release asset, so a tap on an update
 * prompt lands on the APK itself instead of a web page the user has to read.
 *
 * [LATEST_APK_URL] works because the release workflow publishes every APK under the stable
 * [STABLE_ASSET_NAME] alias next to its tag-named copy. The `releases/latest/download` form demands
 * an exact asset name, and the tag-named one changes with every release.
 */
object UpdateDownloader {
  /** Name the release workflow gives the APK alias on every tag, and the local file name. */
  private const val STABLE_ASSET_NAME = "Arkanzabel-latest.apk"

  /** Direct link to the APK of the newest release; GitHub redirects it to the asset storage. */
  private const val LATEST_APK_URL =
    "https://github.com/thindie/arkanzabel/releases/latest/download/$STABLE_ASSET_NAME"

  /** Returned when nothing could be enqueued: no DownloadManager, or no storage to write to. */
  const val UNAVAILABLE: Long = -1L

  private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

  /**
   * Enqueues the newest APK into the system [DownloadManager]. The download starts right away, and
   * progress plus completion are reported by the system notification, from which the build can be
   * installed. The file goes into the app-private Downloads directory, so no storage permission is
   * required and DownloadManager keeps serving it to the installer through its own content provider.
   *
   * Returns the download id, or [UNAVAILABLE] when the download could not be enqueued.
   */
  fun start(context: Context): Long {
    val manager = context.getSystemService<DownloadManager>() ?: return UNAVAILABLE
    val request =
      DownloadManager.Request(Uri.parse(LATEST_APK_URL))
        .setTitle(context.getString(R.string.app_name))
        .setDescription(context.getString(R.string.app_update_download_description))
        .setMimeType(APK_MIME_TYPE)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, STABLE_ASSET_NAME)
    return try {
      manager.enqueue(request)
    } catch (e: IllegalStateException) {
      // Thrown when the external storage is unavailable or DownloadManager is disabled.
      UNAVAILABLE
    }
  }
}

/**
 * [UpdateDownloader.start] with the feedback both the home update snack and the FAQ row need. A
 * failed start is handed to [onUnavailable] as a localized message: a tap that silently does
 * nothing reads as a dead control.
 */
fun startLatestUpdate(
  context: Context,
  onUnavailable: (message: String) -> Unit,
) {
  when (UpdateDownloader.start(context)) {
    UpdateDownloader.UNAVAILABLE ->
      onUnavailable(context.getString(R.string.app_update_download_failed))

    else -> Unit
  }
}
