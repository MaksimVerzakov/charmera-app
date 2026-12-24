package com.charmera.app.simulated

import android.content.Context
import com.charmera.app.data.usb.PluggedInCamera
import com.charmera.app.data.usb.UsbMassStorageBlockDevice
import java.io.Closeable
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArraySet

/** What goes wrong while the simulated camera is plugged in. */
internal data class SimulatedFaults(
  /** Pulls the cable once this many bytes were read. */
  val unplugAfterBytes: Long? = null,
  /** Slows reading down, so that progress can be watched. */
  val bytesPerSecond: Long? = null,
  /** The person has not allowed the app to use the camera yet. */
  val needsPermission: Boolean = false,
)

/**
 * A Charmera made of a card image on the phone, for emulators, which have no USB port. The app reads it
 * through the same USB storage protocol, file system and sync as the real camera. Only Android's own USB
 * calls are left out. The card keeps its content between connections, so clean up can be checked.
 */
internal class SimulatedCamera(private val cardFile: File) {

  inner class Connection(override val deviceId: Int, val faults: SimulatedFaults) : PluggedInCamera {
    @Volatile
    override var hasPermission: Boolean = !faults.needsPermission
      internal set

    /** Android's own dialog can't be simulated. Answer it with [allow]. */
    override fun requestPermission() = Unit

    override fun openStorage(): Result<UsbMassStorageBlockDevice> = runCatching {
      UsbMassStorageBlockDevice.open(
        link = SimulatedUsbLink(cardFile, faults, isPluggedIn = { connection === this }, unplug = ::unplug),
        productName = "Charmera",
      )
    }
  }

  @Volatile
  var connection: Connection? = null
    private set

  private val listeners = CopyOnWriteArraySet<() -> Unit>()
  private var lastDeviceId = FIRST_DEVICE_ID

  fun observe(listener: () -> Unit): Closeable {
    listeners += listener
    return Closeable { listeners -= listener }
  }

  /** Plugs in the camera with the card it already has, or with a card that holds a few shots. */
  @Synchronized
  fun plugIn(faults: SimulatedFaults = SimulatedFaults()) {
    unplug()
    if (!cardFile.exists()) insertCard(photos = DEFAULT_PHOTOS, videos = DEFAULT_VIDEOS)
    connection = Connection(++lastDeviceId, faults)
    notifyListeners()
  }

  fun unplug() {
    if (connection == null) return
    connection = null
    notifyListeners()
  }

  fun allow() {
    connection?.hasPermission = true
    notifyListeners()
  }

  /** Swaps the card for a new one. The newest shot is from a few minutes ago. */
  @Synchronized
  fun insertCard(photos: Int, videos: Int, damagedPhotos: Int = 0) {
    unplug()
    SimulatedCard.format(cardFile)
    takeShots(photos, videos, damagedPhotos)
  }

  /** Swaps the card for one that has no file system the app knows. */
  @Synchronized
  fun insertUnreadableCard() {
    unplug()
    cardFile.delete()
    SimulatedCard.createBlank(cardFile)
  }

  /** Adds shots to the card, as if the person took more between two connections. */
  @Synchronized
  fun takeShots(photos: Int, videos: Int, damagedPhotos: Int = 0) {
    unplug()
    if (!cardFile.exists()) SimulatedCard.format(cardFile)
    val total = photos + videos + damagedPhotos
    SimulatedCard.open(cardFile).use { card ->
      repeat(total) { index ->
        val number = card.nextShotNumber
        val takenAt = shotTime(index, total)
        when {
          index < photos -> card.addFile("PICT", "JPG", SyntheticShots.photo(number, takenAt), takenAt)
          index < photos + videos -> card.addFile("MOVI", "AVI", SyntheticShots.video(number), takenAt)
          else -> card.addFile("PICT", "JPG", SyntheticShots.photo(number, takenAt).copyOf(DAMAGED_PHOTO_BYTES), takenAt)
        }
      }
    }
  }

  private fun notifyListeners() = listeners.forEach { it() }

  companion object {
    const val DEFAULT_PHOTOS = 8
    const val DEFAULT_VIDEOS = 2
    private const val FIRST_DEVICE_ID = 1000
    private const val DAMAGED_PHOTO_BYTES = 400

    /** Spreads the shots over a few weeks: half of them are new, and the rest are older by days. */
    private fun shotTime(index: Int, total: Int): LocalDateTime {
      val age = total - 1 - index
      val recent = (total + 1) / 2
      val now = LocalDateTime.now()
      return if (age < recent) now.minusMinutes(2L + age) else now.minusDays(1L + (age - recent) * 6L)
    }

    @Volatile
    private var instance: SimulatedCamera? = null

    fun getInstance(context: Context): SimulatedCamera =
      instance ?: synchronized(this) {
        instance ?: SimulatedCamera(File(context.applicationContext.noBackupFilesDir, "simulated-charmera.img"))
          .also { instance = it }
      }
  }
}
