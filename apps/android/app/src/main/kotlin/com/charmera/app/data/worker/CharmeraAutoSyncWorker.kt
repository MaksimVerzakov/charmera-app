package com.charmera.app.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.charmera.app.R
import com.charmera.app.data.sync.OneWaySyncEngine
import com.charmera.app.data.sync.SyncPreferences
import com.charmera.app.data.sync.SyncRunReport
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.core.usb.CharmeraUsb
import kotlinx.coroutines.CancellationException

/**
 * Expedited foreground [CoroutineWorker] running non-destructive One-Way Auto-Sync directly from
 * the connected Kodak Charmera USB Mass Storage session into `Pictures/Charmera` & `Movies/Charmera`.
 */
class CharmeraAutoSyncWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  private val prefs = SyncPreferences.getInstance(appContext)

  override suspend fun doWork(): Result = try {
    prefs.startSync()
    val report = sync()
    val problem = report.problem
    if (problem == null) {
      prefs.setSyncComplete(report.summary)
      Result.success()
    } else {
      prefs.setSyncProblem(problem)
      Result.failure()
    }
  } catch (unavailable: CameraUnavailableException) {
    prefs.setSyncProblem(unavailable.message)
    Result.failure()
  } catch (cancelled: CancellationException) {
    throw cancelled
  } catch (_: Exception) {
    prefs.setSyncProblem("Sync didn't finish.")
    Result.failure()
  }

  private suspend fun sync(): SyncRunReport {
    ensureNotificationChannel()
    runCatching { setForeground(buildForegroundInfo("Scanning Charmera...", null)) }

    val session = UsbMassStorageSessionManager.getInstance(applicationContext)
    val items = if (session.hasActiveSession) {
      session.getCachedItems()
    } else {
      val usbManager = applicationContext.getSystemService(Context.USB_SERVICE) as? UsbManager
      val device = usbManager?.deviceList?.values?.firstOrNull { dev ->
        CharmeraUsb.isCharmera(dev.vendorId, dev.productId) && usbManager.hasPermission(dev)
      } ?: throw CameraUnavailableException("Connect your Charmera over USB-C first.")

      session.mountAndScanReadOnly(device).getOrElse { err ->
        throw CameraUnavailableException(err.message ?: "Unable to read Charmera over USB.")
      }.second
    }

    val engine = OneWaySyncEngine(applicationContext)
    return engine.syncItemsOneWay(items) { prog ->
      setProgressAsync(
        workDataOf(
          KEY_PROGRESS_TEXT to prog.label,
          KEY_PROGRESS_FRACTION to prog.fraction,
        ),
      )
      runCatching { setForegroundAsync(buildForegroundInfo(prog.label, prog.fraction)) }
    }
  }

  private class CameraUnavailableException(override val message: String) : Exception(message)

  private fun ensureNotificationChannel() {
    val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    val channel = NotificationChannel(
      CHANNEL_ID,
      "Charmera Sync",
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      description = "Progress while importing photos and videos from Charmera."
    }
    mgr.createNotificationChannel(channel)
  }

  private fun buildForegroundInfo(text: String, fraction: Float?): ForegroundInfo {
    val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("Charmera Sync")
      .setContentText(text)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setProgress(100, ((fraction ?: 0f) * 100).toInt(), fraction == null)
      .build()

    return ForegroundInfo(
      NOTIFICATION_ID,
      notification,
      ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )
  }

  companion object {
    const val UNIQUE_WORK_NAME = "charmera_one_way_sync"
    const val CHANNEL_ID = "charmera_sync_channel"
    private const val NOTIFICATION_ID = 1987

    const val KEY_PROGRESS_TEXT = "progress_text"
    const val KEY_PROGRESS_FRACTION = "progress_fraction"

    fun enqueue(context: Context) {
      val request = OneTimeWorkRequestBuilder<CharmeraAutoSyncWorker>()
        .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
        .build()

      WorkManager.getInstance(context.applicationContext)
        .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request)
    }

    fun cancel(context: Context) {
      WorkManager.getInstance(context.applicationContext)
        .cancelUniqueWork(UNIQUE_WORK_NAME)
    }
  }
}
