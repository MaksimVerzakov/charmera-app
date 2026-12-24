package com.charmera.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import com.charmera.app.data.media.PhoneMediaItem
import com.charmera.app.data.media.SharedItemsProvider
import com.charmera.core.model.MediaType

/** Opens Android's own share sheet, which shows a preview of everything in [items]. */
internal fun shareMedia(context: Context, items: List<PhoneMediaItem>) {
  if (items.isEmpty()) return
  try {
    context.startActivity(chooserIntent(context, items))
  } catch (_: RuntimeException) {
    // Android limits how much one intent can carry, which a very large selection can exceed
    val message = if (items.size > 1) "Couldn't share. Try fewer items." else "Couldn't share this item"
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
  }
}

internal fun chooserIntent(context: Context, items: List<PhoneMediaItem>): Intent {
  val chooser = Intent.createChooser(shareIntent(items), null)
  if (items.size > 1 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
    // Adds a check mark to every preview, so items can still be left out
    val sharedItems = SharedItemsProvider.uri(context)
    chooser.putExtra(Intent.EXTRA_CHOOSER_ADDITIONAL_CONTENT_URI, sharedItems)
    // A copy, because the receiving app must not get access to the list
    chooser.clipData = ClipData(chooser.clipData).apply { addItem(ClipData.Item(sharedItems)) }
  }
  return chooser
}

internal fun shareIntent(items: List<PhoneMediaItem>): Intent {
  val uris = items.map { Uri.parse(it.contentUriString) }
  val mimeType = commonMimeType(items.map { it.shareMimeType })
  val intent = if (uris.size == 1) {
    Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
  } else {
    // Apps such as Instagram only offer one post with several pictures for this action
    Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
  }
  return intent.apply {
    type = mimeType
    // The read permission covers the clip data, and the share sheet needs it to draw the previews
    clipData = ClipData(null, arrayOf(mimeType), ClipData.Item(uris.first())).apply {
      uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  }
}

private val PhoneMediaItem.shareMimeType: String
  get() = mimeType.ifBlank { if (type == MediaType.Video) "video/mp4" else "image/jpeg" }

/** The narrowest type that fits all of [types]: `image/jpeg`, one family such as all images, or anything. */
private fun commonMimeType(types: List<String>): String {
  types.distinct().singleOrNull()?.let { return it }
  val family = types.map { it.substringBefore('/') }.distinct().singleOrNull()
  return if (family != null) "$family/*" else "*/*"
}
