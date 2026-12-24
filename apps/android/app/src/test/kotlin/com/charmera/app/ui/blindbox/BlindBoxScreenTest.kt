package com.charmera.app.ui.blindbox

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.charmera.app.data.prefs.AppPreferences
import com.charmera.app.ui.CharmeraAppShell
import com.charmera.app.ui.components.gl.BlindBoxFrame
import com.charmera.app.ui.components.gl.BlindBoxObject
import com.charmera.app.ui.components.gl.BlindBoxScene
import com.charmera.app.ui.components.gl.BlindBoxTimeline
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSeries
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-xhdpi")
class BlindBoxScreenTest {

  @get:Rule
  val compose = createComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private var opened: BlindBoxEdition? = null
  private var doneCount = 0

  private fun showApp() = compose.setContent {
    CharmeraAppShell(startWithBlindBox = true, onBlindBoxDone = { doneCount++ }, onSelectEdition = { opened = it })
  }

  private fun openBox(series: CharmeraSeries) {
    compose.onNodeWithContentDescription("${series.displayName} blind box").performClick()
    compose.waitForIdle()
  }

  @Test
  fun openingABoxPicksACameraOfThatSeries() {
    showApp()
    openBox(CharmeraSeries.MILLENNIUM)

    assertEquals(CharmeraSeries.MILLENNIUM, opened?.series)
    assertEquals("a box opened and then closed with the app must not come back", 1, doneCount)
    compose.onNodeWithText(opened!!.displayName).assertIsDisplayed()

    compose.onNodeWithText("Start").performClick()
    compose.waitForIdle()
    compose.onAllNodesWithText("Start").assertCountEquals(0)
    compose.onNodeWithText("Charmera Gallery").assertIsDisplayed()
  }

  @Test
  fun chooseAnotherOpensSettings() {
    showApp()
    openBox(CharmeraSeries.FLING_1987)
    compose.onNodeWithText("Choose another").performClick()
    compose.waitForIdle()
    compose.onNodeWithText("Settings").assertIsDisplayed()
  }

  @Test
  fun tryAgainStartsOverWithNewBoxes() {
    var openedCount = 0
    compose.setContent {
      BlindBoxScreen(onOpened = { openedCount++ }, onDone = {}, onChooseAnother = {}, scene = { _, _, _ -> })
    }
    openBox(CharmeraSeries.MILLENNIUM)
    compose.onNodeWithText("Try again").performClick()
    compose.waitForIdle()
    compose.onNodeWithText("Pick a blind box").assertIsDisplayed()
    openBox(CharmeraSeries.FLING_1987)
    assertEquals(2, openedCount)
    compose.onNodeWithText("Try again").assertIsDisplayed()
  }

  @Test
  fun thePickerInSettingsLeadsToTheBlindBoxAndBack() {
    compose.setContent {
      CharmeraAppShell(initialShowSettings = true, onSelectEdition = { opened = it })
    }
    compose.onAllNodesWithText("Blind box").onLast().performClick()
    compose.waitForIdle()
    compose.onAllNodesWithText("Settings").assertCountEquals(0)
    compose.onNodeWithText("Choose myself").performClick()
    compose.waitForIdle()
    compose.onNodeWithText("Settings").assertIsDisplayed()

    compose.onAllNodesWithText("Blind box").onLast().performClick()
    compose.waitForIdle()
    openBox(CharmeraSeries.MILLENNIUM)
    assertEquals(CharmeraSeries.MILLENNIUM, opened?.series)
    compose.onNodeWithText("Start").performClick()
    compose.waitForIdle()
    compose.onAllNodesWithText("Settings").assertCountEquals(0)
    compose.onNodeWithText("Charmera Gallery").assertIsDisplayed()
  }

  @Test
  fun skippingKeepsTheCurrentCamera() {
    showApp()
    compose.onNodeWithText("Skip").performClick()
    compose.waitForIdle()
    assertEquals(null, opened)
    assertEquals(1, doneCount)
    compose.onNodeWithText("Charmera Gallery").assertIsDisplayed()
  }

  @Test
  fun rotatingThePhoneKeepsTheRevealedCamera() {
    val restoration = StateRestorationTester(compose)
    restoration.setContent {
      BlindBoxScreen(onOpened = { opened = it }, onDone = {}, onChooseAnother = {}, scene = { _, _, _ -> })
    }
    openBox(CharmeraSeries.MILLENNIUM)
    val camera = opened!!
    restoration.emulateSavedInstanceStateRestore()
    compose.onNodeWithText(camera.displayName).assertIsDisplayed()
    compose.onNodeWithText("Start").assertIsDisplayed()
  }

  @Test
  fun withAnimationsOffTheCameraAppearsAtOnce() {
    Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    var latest = BlindBoxFrame()
    compose.setContent {
      BlindBoxScreen(
        onOpened = { opened = it },
        onDone = {},
        onChooseAnother = {},
        scene = { _, _, frame -> latest = frame() },
      )
    }
    compose.mainClock.autoAdvance = false
    compose.onNodeWithContentDescription("1987 blind box").performClick()
    compose.mainClock.advanceTimeByFrame()
    compose.mainClock.advanceTimeByFrame()
    assertEquals(BlindBoxTimeline(opened!!.isSecret).end, latest.openSeconds)
  }

  @Test
  fun secretCamerasAreRareAndEveryOtherOneIsEquallyLikely() {
    val random = Random(1987)
    for (series in CharmeraSeries.entries) {
      val draws = List(48_000) { drawBlindBox(series, null, random) }.groupingBy { it }.eachCount()
      assertEquals(series.editions.toSet(), draws.keys)
      draws.forEach { (edition, count) ->
        val expected = if (edition.isSecret) 1_000 else 47_000 / 6
        assertEquals("$edition", expected.toDouble(), count.toDouble(), expected * 0.12)
      }
    }
  }

  @Test
  fun aBoxNeverBringsTheCurrentCamera() {
    val random = Random(2000)
    for (current in BlindBoxEdition.entries) {
      val draws = List(2_000) { drawBlindBox(current.series, current, random) }.toSet()
      assertFalse("$current", current in draws)
      assertTrue("every other standard camera can still come", draws.containsAll(current.series.editions.filter { it != current && !it.isSecret }))
    }
  }

  @Test
  fun tryAgainBringsAnotherCameraEveryTimeInNoFixedOrder() {
    fun play(): List<BlindBoxEdition> {
      val cameras = mutableListOf<BlindBoxEdition>()
      repeat(12) {
        openBox(CharmeraSeries.MILLENNIUM)
        cameras += opened!!
        compose.onNodeWithText("Try again").performClick()
        compose.waitForIdle()
      }
      return cameras
    }
    compose.setContent {
      BlindBoxScreen(onOpened = { opened = it }, onDone = {}, onChooseAnother = {}, scene = { _, _, _ -> })
    }
    val first = play()
    val second = play()
    (first + second).zipWithNext().forEach { (one, next) -> assertNotEquals(one, next) }
    // Two equal runs of 12 draws have a chance of about one in 5^11
    assertNotEquals(first, second)
  }

  @Test
  fun onlyTheCameraIsLeftAtTheEnd() {
    val timeline = BlindBoxTimeline(isSecret = false)
    fun objectsAt(seconds: Float?) = BlindBoxScene.draws(BlindBoxFrame(pick = 1f, openSeconds = seconds)).map { it.what }.toSet()

    assertEquals(setOf(BlindBoxObject.BASE, BlindBoxObject.LID), objectsAt(null))
    assertFalse(BlindBoxObject.CAMERA in objectsAt(timeline.shakeEnd))
    assertTrue(BlindBoxObject.CAMERA in objectsAt(timeline.burst + 0.1f))
    assertEquals(setOf(BlindBoxObject.SHADOW, BlindBoxObject.CAMERA), objectsAt(timeline.end))
  }

  @Test
  fun theGameIsOnlyForAFirstLaunch() {
    val prefs = context.getSharedPreferences("blind_box_test", Context.MODE_PRIVATE)
    assertFalse(AppPreferences.isBlindBoxDone(prefs))
    prefs.edit().putString("blind_box_edition_key", "retroBlue").commit()
    assertTrue("someone who already chose a camera", AppPreferences.isBlindBoxDone(prefs))
  }
}
