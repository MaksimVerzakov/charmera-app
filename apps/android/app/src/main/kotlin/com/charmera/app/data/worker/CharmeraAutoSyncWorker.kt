package com.charmera.app.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.os.Build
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
import com.charmera.app.data.usb.UsbMassStorageSessionManager
import com.charmera.core.usb.CharmeraUsbClassifier
import com.charmera.core.usb.UsbDeviceDescriptor
import com.charmera.core.usb.UsbDeviceMatch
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
    val problem = sync()
    prefs.setSyncProblem(problem)
    if (problem == null) Result.success() else Result.failure()
  } catch (cancelled: CancellationException) {
    throw cancelled
  } catch (_: Exception) {
    prefs.setSyncProblem("Sync didn't finish.")
    Result.failure()
  }

  /** Runs one sync and returns what to tell the user when something was not saved, or null. */
  private suspend fun sync(): String? {
    ensureNotificationChannel()
    runCatching { setForeground(buildForegroundInfo("Scanning Charmera...", 0, 0)) }

    val session = UsbMassStorageSessionManager.getInstance(applicationContext)
    val items = if (session.hasActiveSession) {
      session.getCachedItems()
    } else {
      val usbManager = applicationContext.getSystemService(Context.USB_SERVICE) as? UsbManager
      val device = usbManager?.deviceList?.values?.firstOrNull { dev ->
        val classes = buildList {
          add(dev.deviceClass)
          for (i in 0 until dev.interfaceCount) add(dev.getInterface(i).interfaceClass)
        }
        val match = CharmeraUsbClassifier.classify(
          UsbDeviceDescriptor(dev.vendorId, dev.productId, dev.deviceName, dev.productName, classes),
        )
        (match == UsbDeviceMatch.KodakCharmera || match == UsbDeviceMatch.MassStorageReader) &&
          usbManager.hasPermission(dev)
      } ?: return "Connect your Charmera over USB-C first."

      session.mountAndScanReadOnly(device).getOrElse { err ->
        return err.message ?: "Unable to read Charmera over USB."
      }.second
    }

    val engine = OneWaySyncEngine(applicationContext)
    val report = engine.syncItemsOneWay(items) { prog ->
      val text = buildString {
        append("${prog.phase} ${prog.completed}/${prog.total}")
        prog.currentFileName?.let { append(" · $it") }
        prog.itemPercent?.let { append(" ($it%)") }
      }
      setProgressAsync(
        workDataOf(
          KEY_PROGRESS_TEXT to text,
          KEY_PROGRESS_DONE to prog.completed,
          KEY_PROGRESS_TOTAL to prog.total,
        ),
      )
      runCatching { setForegroundAsync(buildForegroundInfo(text, prog.completed, prog.total)) }
    }

    return report.problem
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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
  }

  private fun buildForegroundInfo(text: String, done: Int, total: Int): ForegroundInfo {
    val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle("Charmera Sync")
      .setContentText(text)
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setProgress(total.coerceAtLeast(1), done.coerceAtLeast(0), total <= 0)
      .build()

    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      ForegroundInfo(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
    } else {
      ForegroundInfo(NOTIFICATION_ID, notification)
    }
  }

  companion object {
    const val UNIQUE_WORK_NAME = "charmera_one_way_sync"
    const val CHANNEL_ID = "charmera_sync_channel"
    private const val NOTIFICATION_ID = 1987

    const val KEY_PROGRESS_TEXT = "progress_text"
    const val KEY_PROGRESS_DONE = "progress_done"
    const val KEY_PROGRESS_TOTAL = "progress_total"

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
