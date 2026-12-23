package com.charmera.app.data.prefs

import android.content.Context
import com.charmera.app.ui.theme.BlindBoxEdition
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppUiPrefs(
  val selectedEdition: BlindBoxEdition = BlindBoxEdition.FLING_1987,
  val deleteFromCharmeraByDefault: Boolean = false,
)

class AppPreferences private constructor(
  context: Context,
) {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val _uiPrefs = MutableStateFlow(readCurrent())
  val uiPrefs: StateFlow<AppUiPrefs> = _uiPrefs.asStateFlow()

  fun setEdition(edition: BlindBoxEdition) {
    prefs.edit().putString(KEY_EDITION, edition.tokenKey).apply()
    _uiPrefs.value = readCurrent()
  }

  fun setDeleteFromCharmeraByDefault(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_DELETE_FROM_CHARMERA, enabled).apply()
    _uiPrefs.value = readCurrent()
  }

  private fun readCurrent(): AppUiPrefs {
    val savedKey = prefs.getString(KEY_EDITION, null)
    val edition = BlindBoxEdition.entries.firstOrNull { it.tokenKey == savedKey }
      ?: BlindBoxEdition.FLING_1987
    val deleteFromCamera = prefs.getBoolean(KEY_DELETE_FROM_CHARMERA, false)
    return AppUiPrefs(
      selectedEdition = edition,
      deleteFromCharmeraByDefault = deleteFromCamera,
    )
  }

  companion object {
    private const val PREFS_NAME = "charmera_app_ui_prefs"
    private const val KEY_EDITION = "blind_box_edition_key"
    private const val KEY_DELETE_FROM_CHARMERA = "delete_from_charmera_by_default"

    @Volatile
    private var instance: AppPreferences? = null

    fun getInstance(context: Context): AppPreferences =
      instance ?: synchronized(this) {
        instance ?: AppPreferences(context).also { instance = it }
      }
  }
}
