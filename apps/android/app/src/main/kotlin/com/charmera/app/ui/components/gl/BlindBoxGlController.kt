package com.charmera.app.ui.components.gl

import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSeries

/** Draws [BlindBoxScene]: the two blind boxes, and the camera that comes out of the picked one. */
internal class BlindBoxGlController : GlStageController() {
  @Volatile var frame: BlindBoxFrame = BlindBoxFrame()

  /** What each box holds, in the order of the boxes. */
  @Volatile var editions: List<BlindBoxEdition> = emptyList()

  /** Room for the title and the buttons, in pixels. */
  @Volatile var topInset: Int = 0

  @Volatile var bottomInset: Int = 0

  // Render thread only
  private class GpuBoxPart(val source: BlindBoxPart, val part: GpuPart)

  private var boxParts: Map<BlindBoxObject, List<GpuBoxPart>> = emptyMap()
  private var boxTextures: List<Map<BlindBoxTexture, Int>> = emptyList()
  private val cameras = HashMap<BlindBoxEdition, GpuCamera>()
  private var appear = 0f
  private var shadowTexture = 0
  private val tint = FloatArray(3)

  override fun onStart(gl: GlToolkit) {
    // A new surface comes with a new, empty GPU context
    cameras.clear()
    boxParts = BlindBoxScene.buildParts(BlindBoxArt.CardRgb)
      .map { GpuBoxPart(it, gl.uploadPart(CharmeraMeshPart(it.mesh, it.material, renderPass = 1))) }
      .groupBy { it.source.what }
    boxTextures = CharmeraSeries.entries.map { series ->
      BlindBoxTexture.entries.filter { it != BlindBoxTexture.NONE }.associateWith { slot ->
        val bitmap = BlindBoxArt.draw(series, slot)
        gl.uploadTexture(bitmap).also { bitmap.recycle() }
      }
    }
    val shadow = Charmera3dTextureFactory.createShadowBitmap()
    shadowTexture = gl.uploadTexture(shadow, generateMipmaps = false)
    shadow.recycle()
    // Ready before anything moves, so opening a box never waits for its camera
    editions.forEach { cameras[it] = GpuCamera(gl, it) }
  }

  override fun onDraw(gl: GlToolkit, width: Int, height: Int, deltaSeconds: Float) {
    val current = frame
    appear = (appear + deltaSeconds * 4f).coerceAtMost(1f)
    val wanted = editions
    (cameras.keys - wanted.toSet()).forEach { cameras.remove(it)?.delete(gl) }
    // After "Try again" the new cameras load one per picture, while the boxes are still closed
    wanted.firstOrNull { it !in cameras }?.let { cameras[it] = GpuCamera(gl, it) }
    val camera = wanted.getOrNull(current.pickedIndex)?.let(cameras::get)
    val (r, g, b) = current.glowRgb
    tint[0] = r
    tint[1] = g
    tint[2] = b

    gl.beginFrame(width, height, BlindBoxScene.camera(width, height, topInset, bottomInset))
    for (draw in BlindBoxScene.draws(current)) {
      when (draw.what) {
        BlindBoxObject.CAMERA -> camera?.let { loaded ->
          loaded.parts.filter { it.renderPass != 0 }.forEach { gl.drawPart(it, draw.model, loaded.textureFor(it), draw.alpha) }
        }
        BlindBoxObject.SHADOW -> camera?.parts?.filter { it.renderPass == 0 }?.forEach {
          gl.drawPart(it, draw.model, shadowTexture, draw.alpha)
        }
        else -> boxParts[draw.what].orEmpty().forEach {
          gl.drawPart(
            part = it.part,
            model = draw.model,
            texId = boxTextures[draw.boxIndex][it.source.texture] ?: 0,
            alpha = draw.alpha * appear,
            tint = tint.takeIf { draw.what == BlindBoxObject.GLOW },
          )
        }
      }
    }
  }
}
