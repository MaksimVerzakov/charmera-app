package com.charmera.app

import com.charmera.app.ui.components.gl.Charmera3dMeshBuilder
import com.charmera.app.ui.components.gl.CharmeraTextureSlot
import com.charmera.app.ui.components.gl.GlMeshData
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies the procedural OpenGL ES 3.0 Charmera 3D geometry: valid triangle indices,
 * unit-length vertex normals, finite coordinates, and Secret Clear internal PCB parts.
 */
class Charmera3dMeshBuilderTest {

  private fun assertValidMesh(mesh: GlMeshData) {
    assertTrue("Mesh has no vertices", mesh.vertexCount > 0)
    assertTrue("Mesh has no indices", mesh.indexCount > 0)
    assertEquals("Indices must be triangles (multiple of 3)", 0, mesh.indexCount % 3)

    for (i in 0 until mesh.vertexCount) {
      val base = i * GlMeshData.FLOATS_PER_VERTEX
      for (f in 0 until GlMeshData.FLOATS_PER_VERTEX) {
        assertTrue("Non-finite float at vertex $i field $f", mesh.vertices[base + f].isFinite())
      }
      val nx = mesh.vertices[base + 3]
      val ny = mesh.vertices[base + 4]
      val nz = mesh.vertices[base + 5]
      val len = sqrt(nx * nx + ny * ny + nz * nz)
      assertTrue("Vertex $i normal length $len is not unit length", abs(len - 1f) < 1e-3f)
    }

    for (rawIdx in mesh.indices) {
      val idx = rawIdx.toInt() and 0xFFFF
      assertTrue("Index $idx out of bounds (vertexCount=${mesh.vertexCount})", idx < mesh.vertexCount)
    }
  }

  @Test
  fun solidEditionPartsHaveValidGeometryAndWraparoundTextures() {
    val parts = Charmera3dMeshBuilder.buildCameraParts(
      bodyRgb = Triple(1f, 0.72f, 0f),
      bodyRoughness = 0.26f,
      isSecretClear = false,
    )
    assertTrue("Expected solid camera to include body, lens, viewfinder, flash, buttons & shadow", parts.size >= 18)
    parts.forEach { assertValidMesh(it.mesh) }

    val slots = parts.map { it.material.textureSlot }.toSet()
    assertTrue(CharmeraTextureSlot.FRONT in slots)
    assertTrue(CharmeraTextureSlot.RIGHT in slots)
    assertTrue(CharmeraTextureSlot.LEFT in slots)
    assertTrue(CharmeraTextureSlot.TOP in slots)
    assertTrue(CharmeraTextureSlot.SHADOW in slots)
  }

  @Test
  fun secretClearEditionIncludesInternalPcbAndTranslucentShell() {
    val parts = Charmera3dMeshBuilder.buildCameraParts(
      bodyRgb = Triple(0.71f, 0.78f, 0.85f),
      bodyRoughness = 0.08f,
      isSecretClear = true,
    )
    assertTrue("Expected Secret Clear camera to include internal PCB & electronics", parts.size >= 24)
    parts.forEach { assertValidMesh(it.mesh) }

    assertTrue(parts.any { it.material.textureSlot == CharmeraTextureSlot.PCB })
    assertTrue(parts.any { it.renderPass == 3 && it.material.alpha < 0.5f && !it.material.depthWrite })
  }
}
