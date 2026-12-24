package com.charmera.app.ui.components.gl

import android.opengl.Matrix
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** When things happen after the tap that opens a blind box, in seconds. */
internal class BlindBoxTimeline(isSecret: Boolean) {
  /** The box shakes harder and harder. A secret camera keeps people waiting a little longer. */
  val shakeEnd = if (isSecret) 2.0f else 1.2f

  /** After a short, still moment the lid flies off. */
  val burst = shakeEnd + 0.14f

  /** The camera has turned to face the front and its name appears. */
  val named = burst + 0.75f

  /** Everything has come to rest. */
  val end = burst + 2.6f
}

/** Everything that decides what one picture of the blind-box scene looks like. */
internal data class BlindBoxFrame(
  /** Runs all the time, for gentle floating. */
  val idleSeconds: Float = 0f,
  /** 0 = both boxes side by side, 1 = the picked box in the middle. */
  val pick: Float = 0f,
  val pickedIndex: Int = 0,
  /** Seconds since the tap that opens the box, or null while it is closed. */
  val openSeconds: Float? = null,
  val isSecret: Boolean = false,
  val yawDeg: Float = 0f,
  val pitchDeg: Float = 0f,
  /** Color of the light inside the box: red, green and blue from 0 to 1. */
  val glowRgb: Triple<Float, Float, Float> = Triple(1f, 1f, 1f),
)

internal enum class BlindBoxObject { BASE, LID, GLOW, SHADOW, CAMERA }

internal class BlindBoxDraw(
  val what: BlindBoxObject,
  val boxIndex: Int,
  val model: FloatArray,
  val alpha: Float = 1f,
)

internal enum class BlindBoxTexture { NONE, FRONT, SIDE, LID_FRONT, LID_SIDE, LID_TOP }

internal class BlindBoxPart(
  val what: BlindBoxObject,
  val mesh: GlMeshData,
  val texture: BlindBoxTexture,
  val material: CharmeraMaterialSpec,
)

/**
 * The blind-box opening as pure math: which objects stand where at any moment. The app draws it with
 * [BlindBoxGlController]; tests and recordings step through the same function.
 */
internal object BlindBoxScene {
  const val BOX_W = 3.5f
  const val BOX_D = 2.4f
  const val BASE_H = 3.7f
  const val LID_H = 1.15f
  private const val SEAM_Y = (BASE_H - LID_H) / 2f
  private const val BASE_BOTTOM = SEAM_Y - BASE_H
  private const val LID_CENTER_Y = SEAM_Y + LID_H / 2f
  private const val BOX_SCALE = 1.12f
  private const val EYE_Z = 22f
  private const val EYE_Y = 3.4f

  /** The scene keeps this much room, in scene units, between the title and the buttons. */
  private const val ROOM_W = 7.0f
  private const val ROOM_H = 7.4f

  /** Fits the scene into the part of the screen between [topInset] and [bottomInset], in pixels. */
  fun camera(width: Int, height: Int, topInset: Int, bottomInset: Int): GlCamera {
    val free = max(height - topInset - bottomInset, height / 4).toFloat()
    val unitsPerPixel = max(ROOM_W / width, ROOM_H / free)
    val halfHeight = unitsPerPixel * height / 2f
    return GlCamera.lookAt(
      fovDeg = Math.toDegrees(2.0 * kotlin.math.atan((halfHeight / EYE_Z).toDouble())).toFloat(),
      aspect = width.toFloat() / height,
      eyeY = EYE_Y,
      eyeZ = EYE_Z,
      targetY = 0f,
      shiftY = (bottomInset - topInset).toFloat() / height,
    )
  }

  /** What to draw for [frame], in drawing order. */
  fun draws(frame: BlindBoxFrame): List<BlindBoxDraw> = buildList {
    val open = frame.openSeconds
    val timeline = BlindBoxTimeline(frame.isSecret)
    val sinceBurst = if (open == null) -1f else open - timeline.burst

    for (index in 0..1) {
      if (index != frame.pickedIndex) {
        if (frame.pick < 1f) addClosedBox(frame, index)
      } else if (open == null) {
        addClosedBox(frame, index)
      } else if (sinceBurst < 0f) {
        addShakingBox(frame, index, open, timeline)
      } else {
        addBurstingBox(frame, index, sinceBurst)
      }
    }
    if (sinceBurst >= 0f) addCamera(frame, sinceBurst)
  }

  private fun MutableList<BlindBoxDraw>.addClosedBox(frame: BlindBoxFrame, index: Int) {
    val side = if (index == 0) -1f else 1f
    val isPicked = index == frame.pickedIndex
    val idle = frame.idleSeconds
    val bob = sin(idle * 1.7f + index * 1.9f) * 0.07f
    val sway = sin(idle * 1.1f + index * 2.3f) * 3f
    // Once picked, the box gives a small impatient wiggle every few seconds
    val wiggle = (idle % 2.6f).let { if (it < 0.5f) sin(it * 44f) * (1f - it / 0.5f) else 0f } *
      (if (isPicked) frame.pick else 0f)

    val box = matrix(
      x = if (isPicked) mix(side * 1.78f, 0f, frame.pick) else side * mix(1.78f, 8f, frame.pick),
      y = bob,
      pitch = frame.pitchDeg * 0.5f,
      yaw = mix(-side * 13f, -16f, if (isPicked) frame.pick else 0f) + sway + frame.yawDeg * 0.6f,
      roll = wiggle * 2.6f,
      scale = mix(0.78f, BOX_SCALE, if (isPicked) frame.pick else 0f),
    )
    add(BlindBoxDraw(BlindBoxObject.BASE, index, box))
    add(BlindBoxDraw(BlindBoxObject.LID, index, box))
  }

  private fun MutableList<BlindBoxDraw>.addShakingBox(
    frame: BlindBoxFrame,
    index: Int,
    open: Float,
    timeline: BlindBoxTimeline,
  ) {
    val progress = (open / timeline.shakeEnd).coerceIn(0f, 1f)
    val still = smoothStep(timeline.shakeEnd - 0.05f, timeline.shakeEnd + 0.03f, open)
    val force = (0.12f + 0.88f * progress.pow(1.6f)) * (1f - still)
    // Pressed down by the tap, and again just before the lid goes
    val press = 0.09f * sin(PI.toFloat() * (open / 0.18f).coerceIn(0f, 1f)) + 0.12f * still
    val wide = 1f + press * 0.45f

    val box = matrix(
      x = sin(open * 49f) * 0.10f * force,
      y = -press * BASE_H * 0.5f,
      pitch = frame.pitchDeg * 0.5f + sin(open * 31f) * 2f * force,
      yaw = mix(-16f, 0f, smoothStep(0f, timeline.shakeEnd, open)) + sin(open * 23f) * 5f * force,
      roll = sin(open * 41f) * 6f * force,
      scale = BOX_SCALE,
      stretchX = wide,
      stretchY = 1f - press,
    )
    val gap = lidGap(open, timeline)
    val lid = box.copyOf().also {
      Matrix.translateM(it, 0, 0f, gap, 0f)
      Matrix.rotateM(it, 0, sin(open * 37f) * 3.5f * force * progress, 0f, 0f, 1f)
    }
    add(BlindBoxDraw(BlindBoxObject.BASE, index, box))
    add(BlindBoxDraw(BlindBoxObject.LID, index, lid))
    add(BlindBoxDraw(BlindBoxObject.GLOW, index, box, (gap * 6f).coerceIn(0f, 1f)))
  }

  /** How far the lid has been pushed up while the box shakes. */
  private fun lidGap(open: Float, timeline: BlindBoxTimeline): Float {
    val progress = (open / timeline.shakeEnd).coerceIn(0f, 1f)
    val still = smoothStep(timeline.shakeEnd - 0.05f, timeline.shakeEnd + 0.03f, open)
    val rattle = abs(sin(open * 21f)) * 0.16f * progress
    return (0.20f * progress.pow(2f) + rattle) * (1f - still) + 0.10f * still
  }

  /** How bright the light around the box is, from 0 to 1. */
  fun glow(frame: BlindBoxFrame): Float {
    val open = frame.openSeconds ?: return 0f
    val timeline = BlindBoxTimeline(frame.isSecret)
    return if (open < timeline.burst) {
      val progress = (open / timeline.shakeEnd).coerceIn(0f, 1f)
      progress.pow(2f) * (0.8f + 0.2f * abs(sin(open * 21f)))
    } else {
      1f
    }
  }

  private fun MutableList<BlindBoxDraw>.addBurstingBox(frame: BlindBoxFrame, index: Int, t: Float) {
    // By then both halves are far outside the screen
    if (t > 1f) return
    val lid = matrix(
      x = t * 3.4f,
      y = LID_CENTER_Y * BOX_SCALE + t * 15f,
      z = t * 2f,
      pitch = -t * 210f,
      yaw = t * 160f,
      roll = -t * 150f,
      scale = BOX_SCALE,
    ).also { Matrix.translateM(it, 0, 0f, -LID_CENTER_Y, 0f) }

    // Kicked down by the lid, bounces, then drops away under the camera
    val kick = 0.16f * exp(-t * 9f) * cos(t * 26f)
    val fall = max(t - 0.16f, 0f)
    val base = matrix(
      y = -kick * BASE_H * 0.6f - fall * fall * 24f,
      pitch = frame.pitchDeg * 0.5f + fall * 16f,
      scale = BOX_SCALE,
      stretchX = 1f + kick * 0.5f,
      stretchY = 1f - kick,
    )
    add(BlindBoxDraw(BlindBoxObject.BASE, index, base))
    add(BlindBoxDraw(BlindBoxObject.LID, index, lid))
    val light = 1f - t / 0.45f
    if (light > 0f) add(BlindBoxDraw(BlindBoxObject.GLOW, index, base, light))
  }

  private fun MutableList<BlindBoxDraw>.addCamera(frame: BlindBoxFrame, t: Float) {
    // Shoots up out of the box standing on its side, then tips over, turns and comes to rest
    val up = easeOutCubic(t / 0.42f)
    val down = smoothStep(0.34f, 1.05f, t)
    val height = 2.2f * up * (1f - down) - 0.25f * (1f - up)
    val float = sin(frame.idleSeconds * 1.5f) * 0.05f * smoothStep(1f, 2.2f, t)
    val turn = 1f - easeOutCubic(t / 1.35f)
    val tip = 1f - easeOutBack((t - 0.12f) / 0.6f)
    val size = mix(0.56f, 1f, easeOutBack((t - 0.08f) / 0.72f))

    val shadow = smoothStep(0.8f, 1.3f, t)
    if (shadow > 0f) {
      add(
        BlindBoxDraw(
          BlindBoxObject.SHADOW,
          frame.pickedIndex,
          matrix(y = -0.9f, x = -frame.yawDeg * 0.012f, pitch = frame.pitchDeg * 0.45f, yaw = frame.yawDeg * 0.55f, scale = CAMERA_SCALE),
          shadow,
        ),
      )
    }
    add(
      BlindBoxDraw(
        BlindBoxObject.CAMERA,
        frame.pickedIndex,
        matrix(
          y = height + float,
          z = 1.2f * up * (1f - down),
          pitch = mix(8f, frame.pitchDeg + 6f, 1f - turn),
          yaw = frame.yawDeg - 540f * turn,
          roll = 90f * tip,
          scale = size * CAMERA_SCALE,
        ),
      ),
    )
  }

  private const val CAMERA_SCALE = 1.02f

  /** Printed cardboard around a hollow, glowing middle. */
  fun buildParts(cardRgb: Triple<Float, Float, Float>): List<BlindBoxPart> = buildList {
    val card = CharmeraMaterialSpec(r = 1f, g = 1f, b = 1f, roughness = 0.42f, metalness = 0f, clearCoat = 0.10f, fresnelStrength = 0.05f)
    val plain = card.copy(r = cardRgb.first * 0.62f, g = cardRgb.second * 0.62f, b = cardRgb.third * 0.62f, roughness = 0.8f)

    addWalls(BlindBoxObject.BASE, BASE_BOTTOM, BASE_H, 0f, card, BlindBoxTexture.FRONT, BlindBoxTexture.SIDE)
    addWalls(BlindBoxObject.BASE, BASE_BOTTOM, BASE_H, 0.05f, plain, BlindBoxTexture.NONE, BlindBoxTexture.NONE)
    add(BlindBoxPart(BlindBoxObject.BASE, level(BASE_BOTTOM + 0.02f, 0f, up = true), BlindBoxTexture.NONE, plain))

    addWalls(BlindBoxObject.LID, SEAM_Y, LID_H, 0f, card, BlindBoxTexture.LID_FRONT, BlindBoxTexture.LID_SIDE)
    addWalls(BlindBoxObject.LID, SEAM_Y, LID_H, 0.05f, plain, BlindBoxTexture.NONE, BlindBoxTexture.NONE)
    add(BlindBoxPart(BlindBoxObject.LID, level(SEAM_Y + LID_H, 0f, up = true), BlindBoxTexture.LID_TOP, card))
    add(BlindBoxPart(BlindBoxObject.LID, level(SEAM_Y + LID_H - 0.03f, 0.05f, up = false), BlindBoxTexture.NONE, plain))

    add(
      BlindBoxPart(
        BlindBoxObject.GLOW,
        Charmera3dMeshBuilder.buildRoundedBox(BOX_W - 0.14f, 1.0f, BOX_D - 0.14f, radius = 0.05f, cy = SEAM_Y + 0.02f, bevelSegments = 1),
        BlindBoxTexture.NONE,
        CharmeraMaterialSpec(r = 1f, g = 1f, b = 1f, unlit = true, depthWrite = false),
      ),
    )
  }

  private fun MutableList<BlindBoxPart>.addWalls(
    what: BlindBoxObject,
    bottom: Float,
    height: Float,
    inset: Float,
    material: CharmeraMaterialSpec,
    front: BlindBoxTexture,
    side: BlindBoxTexture,
  ) {
    val halfW = BOX_W / 2f - inset
    val halfD = BOX_D / 2f - inset
    // The inside of a wall faces the other way
    val out = if (inset > 0f) -1f else 1f
    fun wall(x: Float, z: Float, ux: Float, uz: Float, halfU: Float, texture: BlindBoxTexture) = add(
      BlindBoxPart(
        what,
        Charmera3dMeshBuilder.buildQuad(
          cx = x * halfW, cy = bottom + height / 2f, cz = z * halfD,
          ux = ux, uy = 0f, uz = uz,
          vx = 0f, vy = 1f, vz = 0f,
          halfU = halfU, halfV = height / 2f,
          nx = x * out, ny = 0f, nz = z * out,
        ),
        texture,
        material,
      ),
    )
    wall(x = 0f, z = 1f, ux = 1f, uz = 0f, halfU = halfW, texture = front)
    wall(x = 0f, z = -1f, ux = -1f, uz = 0f, halfU = halfW, texture = front)
    wall(x = 1f, z = 0f, ux = 0f, uz = -1f, halfU = halfD, texture = side)
    wall(x = -1f, z = 0f, ux = 0f, uz = 1f, halfU = halfD, texture = side)
  }

  private fun level(y: Float, inset: Float, up: Boolean) = Charmera3dMeshBuilder.buildQuad(
    cx = 0f, cy = y, cz = 0f,
    ux = 1f, uy = 0f, uz = 0f,
    vx = 0f, vy = 0f, vz = -1f,
    halfU = BOX_W / 2f - inset, halfV = BOX_D / 2f - inset,
    nx = 0f, ny = if (up) 1f else -1f, nz = 0f,
  )

  private fun matrix(
    x: Float = 0f,
    y: Float = 0f,
    z: Float = 0f,
    pitch: Float = 0f,
    yaw: Float = 0f,
    roll: Float = 0f,
    scale: Float = 1f,
    stretchX: Float = 1f,
    stretchY: Float = 1f,
  ): FloatArray = FloatArray(16).also {
    Matrix.setIdentityM(it, 0)
    Matrix.translateM(it, 0, x, y, z)
    Matrix.rotateM(it, 0, pitch, 1f, 0f, 0f)
    Matrix.rotateM(it, 0, yaw, 0f, 1f, 0f)
    Matrix.rotateM(it, 0, roll, 0f, 0f, 1f)
    Matrix.scaleM(it, 0, scale * stretchX, scale * stretchY, scale * stretchX)
  }

  private fun mix(from: Float, to: Float, amount: Float) = from + (to - from) * amount

  private fun smoothStep(from: Float, to: Float, value: Float): Float {
    val x = ((value - from) / (to - from)).coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
  }

  private fun easeOutCubic(value: Float): Float = 1f - (1f - value.coerceIn(0f, 1f)).pow(3f)

  /** Overshoots by about a tenth before it settles at 1. */
  private fun easeOutBack(value: Float): Float {
    val x = min(max(value, 0f), 1f) - 1f
    return 1f + 2.70158f * x * x * x + 1.70158f * x * x
  }
}
