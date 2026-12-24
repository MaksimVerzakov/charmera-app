package com.charmera.app.ui.components.gl

import android.graphics.Bitmap
import com.charmera.app.ui.theme.BlindBoxEdition
import com.charmera.app.ui.theme.CharmeraSeries
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * Not a check: writes the live 3D camera's meshes, textures and shaders to `CHARMERA_SCENE_DIR` for
 * `scripts/render-millennium-previews.mjs`, which draws the still pictures from them. Skipped in
 * normal test runs, where that variable is not set.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CharmeraSceneExport {

  @Test
  fun writeScenes() {
    val path = System.getenv("CHARMERA_SCENE_DIR").orEmpty()
    assumeTrue("CHARMERA_SCENE_DIR is not set", path.isNotEmpty())
    val root = File(path).apply { mkdirs() }

    root.resolve("vertex.glsl").writeText(CharmeraGlController.VERTEX_SHADER)
    root.resolve("fragment.glsl").writeText(CharmeraGlController.FRAGMENT_SHADER)
    Charmera3dTextureFactory.createShadowBitmap().save(root.resolve("SHADOW.png"))
    root.resolve("editions.json").writeText(
      buildJsonArray { CharmeraSeries.MILLENNIUM.editions.forEach { add(JsonPrimitive(it.tokenKey)) } }.toString(),
    )
    BlindBoxEdition.entries.forEach { writeEdition(it, root.resolve(it.tokenKey).apply { mkdirs() }) }
  }

  private fun writeEdition(edition: BlindBoxEdition, dir: File) {
    val textures = Charmera3dTextureFactory.createEditionTextures(edition)
    textures.front.save(dir.resolve("FRONT.png"))
    textures.right?.save(dir.resolve("RIGHT.png"))
    textures.left?.save(dir.resolve("LEFT.png"))
    textures.top?.save(dir.resolve("TOP.png"))
    textures.pcb?.save(dir.resolve("PCB.png"))

    val style = Charmera3dTextureFactory.shellStyle(edition)
    val parts = Charmera3dMeshBuilder.buildCameraParts(
      bodyRgb = style.bodyRgb,
      bodyRoughness = style.roughness,
      isSecretClear = style.isSecretClear,
      bodyReflection = style.reflection,
      hasSilverTrim = style.hasSilverTrim,
    ).sortedBy { it.renderPass }

    val json = buildJsonArray {
      for (part in parts) {
        val material = part.material
        add(
          buildJsonObject {
            put("pass", part.renderPass)
            put("slot", material.textureSlot.name)
            put("holePunch", material.isHolePunch)
            put("depthWrite", material.depthWrite)
            put("cullFrontFaces", material.cullFrontFaces)
            put("unlit", material.unlit)
            put("roughness", material.roughness)
            put("metalness", material.metalness)
            put("clearCoat", material.clearCoat)
            put("fresnel", material.fresnelStrength)
            put("reflection", material.reflection)
            put("alpha", material.alpha)
            putJsonArray("color") { listOf(material.r, material.g, material.b).forEach { add(JsonPrimitive(it)) } }
            putJsonArray("vertices") { part.mesh.vertices.forEach { add(JsonPrimitive(it)) } }
            putJsonArray("indices") { part.mesh.indices.forEach { add(JsonPrimitive(it.toInt() and 0xFFFF)) } }
          },
        )
      }
    }
    dir.resolve("parts.json").writeText(Json.encodeToString(json))
  }

  private fun Bitmap.save(file: File) {
    file.outputStream().use { compress(Bitmap.CompressFormat.PNG, 100, it) }
  }
}
