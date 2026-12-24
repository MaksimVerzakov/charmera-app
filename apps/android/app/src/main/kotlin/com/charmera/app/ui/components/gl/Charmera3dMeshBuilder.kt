package com.charmera.app.ui.components.gl

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interleaved vertex buffer (`px, py, pz, nx, ny, nz, u, v` — 8 floats per vertex) + triangle
 * index buffer ready for OpenGL ES 3.0 upload.
 */
internal data class GlMeshData(
  val vertices: FloatArray,
  val indices: ShortArray,
) {
  val vertexCount: Int get() = vertices.size / FLOATS_PER_VERTEX
  val indexCount: Int get() = indices.size

  companion object {
    const val FLOATS_PER_VERTEX = 8
    const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4
  }
}

internal enum class CharmeraTextureSlot {
  NONE,
  FRONT,
  RIGHT,
  LEFT,
  TOP,
  PCB,
  SHADOW,
}

internal data class CharmeraMaterialSpec(
  val r: Float,
  val g: Float,
  val b: Float,
  val alpha: Float = 1f,
  val roughness: Float = 0.28f,
  val metalness: Float = 0.04f,
  val clearCoat: Float = 0.22f,
  val fresnelStrength: Float = 0.15f,
  /** How much of the studio the surface mirrors: 0 = painted plastic, 1 = chrome. */
  val reflection: Float = 0f,
  val unlit: Boolean = false,
  val isHolePunch: Boolean = false,
  val textureSlot: CharmeraTextureSlot = CharmeraTextureSlot.NONE,
  val depthWrite: Boolean = true,
  val cullFrontFaces: Boolean = false,
)

internal data class CharmeraMeshPart(
  val mesh: GlMeshData,
  val material: CharmeraMaterialSpec,
  val renderPass: Int, // 0 = shadow, 1 = opaque inner/body, 2 = opaque details, 3 = transparent glass/clear shell
)

/**
 * Pure-Kotlin 3D procedural geometry builder for the Keychain Camera (`58 × 24.5 × 20 mm`,
 * 1 scene unit = 10 mm, no keychain loop/hole).
 */
internal object Charmera3dMeshBuilder {
  const val BODY_W = 5.80f
  const val BODY_H = 2.45f
  const val BODY_D = 2.00f
  const val CHAMFER = 0.13f
  const val MILLENNIUM_CHAMFER = 0.20f

  private class Builder {
    private val verts = ArrayList<Float>(1024)
    private val idxs = ArrayList<Short>(1024)

    fun addVertex(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float): Int {
      val index = verts.size / GlMeshData.FLOATS_PER_VERTEX
      verts.add(px)
      verts.add(py)
      verts.add(pz)
      verts.add(nx)
      verts.add(ny)
      verts.add(nz)
      verts.add(u)
      verts.add(v)
      return index
    }

    fun addTriangle(a: Int, b: Int, c: Int) {
      idxs.add(a.toShort())
      idxs.add(b.toShort())
      idxs.add(c.toShort())
    }

    fun addQuad(a: Int, b: Int, c: Int, d: Int) {
      addTriangle(a, b, c)
      addTriangle(a, c, d)
    }

    fun build(): GlMeshData = GlMeshData(
      vertices = verts.toFloatArray(),
      indices = idxs.toShortArray(),
    )
  }

  /**
   * Builds a textured flat quad facing +Z, +X, -X, +Y, -Y, or -Z.
   */
  fun buildQuad(
    cx: Float,
    cy: Float,
    cz: Float,
    ux: Float,
    uy: Float,
    uz: Float,
    vx: Float,
    vy: Float,
    vz: Float,
    halfU: Float,
    halfV: Float,
    nx: Float,
    ny: Float,
    nz: Float,
  ): GlMeshData {
    val b = Builder()
    // v=0 at top (+v axis), v=1 at bottom (-v axis) to match Android Bitmap top-down layout
    val i0 = b.addVertex(cx - ux * halfU + vx * halfV, cy - uy * halfU + vy * halfV, cz - uz * halfU + vz * halfV, nx, ny, nz, 0f, 0f)
    val i1 = b.addVertex(cx - ux * halfU - vx * halfV, cy - uy * halfU - vy * halfV, cz - uz * halfU - vz * halfV, nx, ny, nz, 0f, 1f)
    val i2 = b.addVertex(cx + ux * halfU - vx * halfV, cy + uy * halfU - vy * halfV, cz + uz * halfU - vz * halfV, nx, ny, nz, 1f, 1f)
    val i3 = b.addVertex(cx + ux * halfU + vx * halfV, cy + uy * halfU + vy * halfV, cz + uz * halfU + vz * halfV, nx, ny, nz, 1f, 0f)
    b.addQuad(i0, i1, i2, i3)
    return b.build()
  }

  /**
   * Builds a smooth beveled/rounded rectangular box (`width × height × depth`) with curved corner
   * edges and smooth normals so studio specular highlights roll naturally along every bevel.
   */
  fun buildRoundedBox(
    width: Float,
    height: Float,
    depth: Float,
    radius: Float,
    cx: Float = 0f,
    cy: Float = 0f,
    cz: Float = 0f,
    bevelSegments: Int = 3,
  ): GlMeshData {
    val b = Builder()
    val r = radius.coerceAtMost(minOf(width, height, depth) * 0.45f)
    val hx = width * 0.5f - r
    val hy = height * 0.5f - r
    val hz = depth * 0.5f - r

    // Sample a unit cube-sphere grid (6 faces subdivided with bevel rings mapped onto the rounded box)
    val n = bevelSegments * 2 + 1 // points along each face axis
    fun sampleCoord(t: Float): Float {
      // Cluster samples tightly near +/-1 edges for crisp bevel curvature while keeping flat centers lean
      return when {
        t <= -1f -> -1f
        t >= 1f -> 1f
        else -> t
      }
    }

    // Build 6 faces of a subdivided unit cube, then project each point onto the rounded box surface
    val stops = FloatArray(n + 1) { i ->
      val f = i.toFloat() / n.toFloat()
      val s = f * 2f - 1f
      // Non-uniform spacing: push inner stops near +/-0.72..1.0 so bevel edges get extra segments
      val sign = if (s < 0f) -1f else 1f
      val a = kotlin.math.abs(s)
      val shaped = if (a < 0.001f) 0f else (1f - (1f - a) * (1f - a) * (1f - a))
      sign * shaped
    }

    data class FaceDef(
      val nx: Float, val ny: Float, val nz: Float,
      val ux: Float, val uy: Float, val uz: Float,
      val vx: Float, val vy: Float, val vz: Float,
    )

    val faces = listOf(
      FaceDef(0f, 0f, 1f, 1f, 0f, 0f, 0f, 1f, 0f),   // +Z front
      FaceDef(0f, 0f, -1f, -1f, 0f, 0f, 0f, 1f, 0f), // -Z back
      FaceDef(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f),  // +X right
      FaceDef(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f),  // -X left
      FaceDef(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, -1f),  // +Y top
      FaceDef(0f, -1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f),  // -Y bottom
    )

    for (face in faces) {
      val baseIndex = b.build().vertexCount // unused; track via explicit grid
      val grid = Array(n + 1) { IntArray(n + 1) }
      for (iy in 0..n) {
        val sv = sampleCoord(stops[iy])
        for (ix in 0..n) {
          val su = sampleCoord(stops[ix])
          // Point on unit cube surface
          val qx = face.nx + face.ux * su + face.vx * sv
          val qy = face.ny + face.uy * su + face.vy * sv
          val qz = face.nz + face.uz * su + face.vz * sv

          // Normalize direction to project onto the corner sphere, then offset by inner core box
          val len = sqrt(qx * qx + qy * qy + qz * qz).coerceAtLeast(1e-6f)
          val dx = qx / len
          val dy = qy / len
          val dz = qz / len

          // Map cube point onto rounded box: inner core clamped + sphere normal * radius
          val px = cx + (if (qx >= 0f) hx else -hx) * kotlin.math.min(1f, kotlin.math.abs(qx) * 1.35f).let {
            if (kotlin.math.abs(qx) < 0.999f) qx * hx else (if (qx > 0f) hx else -hx)
          } + dx * r
          // Cleaner exact Minkowski sum of core box [-hx..hx, -hy..hy, -hz..hz] + sphere(r):
          val coreX = (qx * (hx + r)).coerceIn(-hx, hx)
          val coreY = (qy * (hy + r)).coerceIn(-hy, hy)
          val coreZ = (qz * (hz + r)).coerceIn(-hz, hz)
          val offX = qx * (hx + r) - coreX
          val offY = qy * (hy + r) - coreY
          val offZ = qz * (hz + r) - coreZ
          val offLen = sqrt(offX * offX + offY * offY + offZ * offZ)
          val (fnx, fny, fnz) = if (offLen > 1e-5f) {
            Triple(offX / offLen, offY / offLen, offZ / offLen)
          } else {
            Triple(face.nx, face.ny, face.nz)
          }
          val fx = cx + coreX + fnx * r
          val fy = cy + coreY + fny * r
          val fz = cz + coreZ + fnz * r
          @Suppress("UNUSED_VARIABLE")
          val unusedPx = px

          val u = (su + 1f) * 0.5f
          val v = (1f - sv) * 0.5f
          grid[iy][ix] = b.addVertex(fx, fy, fz, fnx, fny, fnz, u, v)
        }
      }
      @Suppress("UNUSED_VARIABLE")
      val unusedBase = baseIndex
      for (iy in 0 until n) {
        for (ix in 0 until n) {
          val i0 = grid[iy][ix]
          val i1 = grid[iy + 1][ix]
          val i2 = grid[iy + 1][ix + 1]
          val i3 = grid[iy][ix + 1]
          b.addQuad(i0, i3, i2, i1)
        }
      }
    }

    return b.build()
  }

  /**
   * Builds a cylinder or tapered cone aligned along the Z axis (for lens barrels) or Y axis (for top buttons).
   */
  fun buildFrustum(
    rBottom: Float,
    rTop: Float,
    height: Float,
    cx: Float,
    cy: Float,
    cz: Float,
    alongY: Boolean = false,
    segments: Int = 40,
    capTop: Boolean = true,
    capBottom: Boolean = true,
  ): GlMeshData {
    val b = Builder()
    val halfH = height * 0.5f
    val slope = (rBottom - rTop) / height
    val nLen = sqrt(1f + slope * slope)
    val nr = 1f / nLen
    val nh = slope / nLen

    // Side wall
    val ringStart = Array(2) { IntArray(segments + 1) }
    for (i in 0..segments) {
      val a = (i.toDouble() / segments.toDouble()) * 2.0 * PI
      val ca = cos(a).toFloat()
      val sa = sin(a).toFloat()
      val u = i.toFloat() / segments.toFloat()

      if (alongY) {
        ringStart[0][i] = b.addVertex(cx + ca * rBottom, cy - halfH, cz + sa * rBottom, ca * nr, nh, sa * nr, u, 1f)
        ringStart[1][i] = b.addVertex(cx + ca * rTop, cy + halfH, cz + sa * rTop, ca * nr, nh, sa * nr, u, 0f)
      } else {
        ringStart[0][i] = b.addVertex(cx + ca * rBottom, cy + sa * rBottom, cz - halfH, ca * nr, sa * nr, nh, u, 1f)
        ringStart[1][i] = b.addVertex(cx + ca * rTop, cy + sa * rTop, cz + halfH, ca * nr, sa * nr, nh, u, 0f)
      }
    }
    for (i in 0 until segments) {
      if (alongY) {
        b.addQuad(ringStart[0][i], ringStart[1][i], ringStart[1][i + 1], ringStart[0][i + 1])
      } else {
        b.addQuad(ringStart[0][i], ringStart[0][i + 1], ringStart[1][i + 1], ringStart[1][i])
      }
    }

    if (capTop && rTop > 0.001f) {
      val center = if (alongY) {
        b.addVertex(cx, cy + halfH, cz, 0f, 1f, 0f, 0.5f, 0.5f)
      } else {
        b.addVertex(cx, cy, cz + halfH, 0f, 0f, 1f, 0.5f, 0.5f)
      }
      val capRing = IntArray(segments + 1) { i ->
        val a = (i.toDouble() / segments.toDouble()) * 2.0 * PI
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        if (alongY) {
          b.addVertex(cx + ca * rTop, cy + halfH, cz + sa * rTop, 0f, 1f, 0f, 0.5f + ca * 0.5f, 0.5f + sa * 0.5f)
        } else {
          b.addVertex(cx + ca * rTop, cy + sa * rTop, cz + halfH, 0f, 0f, 1f, 0.5f + ca * 0.5f, 0.5f - sa * 0.5f)
        }
      }
      for (i in 0 until segments) {
        if (alongY) {
          b.addTriangle(center, capRing[i + 1], capRing[i])
        } else {
          b.addTriangle(center, capRing[i], capRing[i + 1])
        }
      }
    }

    if (capBottom && rBottom > 0.001f) {
      val center = if (alongY) {
        b.addVertex(cx, cy - halfH, cz, 0f, -1f, 0f, 0.5f, 0.5f)
      } else {
        b.addVertex(cx, cy, cz - halfH, 0f, 0f, -1f, 0.5f, 0.5f)
      }
      val capRing = IntArray(segments + 1) { i ->
        val a = (i.toDouble() / segments.toDouble()) * 2.0 * PI
        val ca = cos(a).toFloat()
        val sa = sin(a).toFloat()
        if (alongY) {
          b.addVertex(cx + ca * rBottom, cy - halfH, cz + sa * rBottom, 0f, -1f, 0f, 0.5f + ca * 0.5f, 0.5f + sa * 0.5f)
        } else {
          b.addVertex(cx + ca * rBottom, cy + sa * rBottom, cz - halfH, 0f, 0f, -1f, 0.5f + ca * 0.5f, 0.5f - sa * 0.5f)
        }
      }
      for (i in 0 until segments) {
        if (alongY) {
          b.addTriangle(center, capRing[i], capRing[i + 1])
        } else {
          b.addTriangle(center, capRing[i + 1], capRing[i])
        }
      }
    }

    return b.build()
  }

  /**
   * Builds a torus ring facing +Z (used for inner lens aperture trim & Secret Clear screw bosses).
   */
  fun buildTorusZ(
    majorR: Float,
    minorR: Float,
    cx: Float,
    cy: Float,
    cz: Float,
    majorSegments: Int = 36,
    minorSegments: Int = 12,
  ): GlMeshData {
    val b = Builder()
    val grid = Array(majorSegments + 1) { IntArray(minorSegments + 1) }
    for (i in 0..majorSegments) {
      val u = (i.toDouble() / majorSegments.toDouble()) * 2.0 * PI
      val cu = cos(u).toFloat()
      val su = sin(u).toFloat()
      for (j in 0..minorSegments) {
        val v = (j.toDouble() / minorSegments.toDouble()) * 2.0 * PI
        val cv = cos(v).toFloat()
        val sv = sin(v).toFloat()
        val r = majorR + minorR * cv
        val px = cx + r * cu
        val py = cy + r * su
        val pz = cz + minorR * sv
        val nx = cv * cu
        val ny = cv * su
        val nz = sv
        grid[i][j] = b.addVertex(px, py, pz, nx, ny, nz, i.toFloat() / majorSegments, j.toFloat() / minorSegments)
      }
    }
    for (i in 0 until majorSegments) {
      for (j in 0 until minorSegments) {
        b.addQuad(grid[i][j], grid[i + 1][j], grid[i + 1][j + 1], grid[i][j + 1])
      }
    }
    return b.build()
  }

  /**
   * Builds a convex spherical dome facing +Z (for the glossy glass lens element).
   */
  fun buildLensDome(
    radius: Float,
    zScale: Float,
    cx: Float,
    cy: Float,
    cz: Float,
    rings: Int = 8,
    sectors: Int = 28,
  ): GlMeshData {
    val b = Builder()
    val grid = Array(rings + 1) { IntArray(sectors + 1) }
    for (r in 0..rings) {
      val phi = (r.toDouble() / rings.toDouble()) * (PI * 0.48)
      val sinP = sin(phi).toFloat()
      val cosP = cos(phi).toFloat()
      for (s in 0..sectors) {
        val theta = (s.toDouble() / sectors.toDouble()) * 2.0 * PI
        val ct = cos(theta).toFloat()
        val st = sin(theta).toFloat()
        val nx = sinP * ct
        val ny = sinP * st
        val nz = cosP
        val px = cx + nx * radius
        val py = cy + ny * radius
        val pz = cz + nz * radius * zScale
        grid[r][s] = b.addVertex(px, py, pz, nx, ny, nz, 0.5f + nx * 0.5f, 0.5f - ny * 0.5f)
      }
    }
    for (r in 0 until rings) {
      for (s in 0 until sectors) {
        b.addQuad(grid[r][s], grid[r + 1][s], grid[r + 1][s + 1], grid[r][s + 1])
      }
    }
    return b.build()
  }

  /**
   * Assembles the complete Charmera scene graph for a given edition style.
   *
   * @param bodyReflection how much of the studio the shell mirrors, from 0 (plastic) to 1 (chrome).
   * @param hasSilverTrim the Millennium build: silver lens ring, buttons and flash frame, rounder edges.
   */
  fun buildCameraParts(
    bodyRgb: Triple<Float, Float, Float>,
    bodyRoughness: Float,
    isSecretClear: Boolean,
    bodyReflection: Float = 0f,
    hasSilverTrim: Boolean = false,
  ): List<CharmeraMeshPart> {
    val parts = ArrayList<CharmeraMeshPart>(24)
    val frontZ = BODY_D * 0.5f
    val topY = BODY_H * 0.5f
    val rightX = BODY_W * 0.5f
    val leftX = -BODY_W * 0.5f

    // 0. Soft grounded studio contact shadow directly under camera
    parts += CharmeraMeshPart(
      mesh = buildQuad(
        cx = 0f, cy = -1.34f, cz = -0.04f,
        ux = 1f, uy = 0f, uz = 0f,
        vx = 0f, vy = 0f, vz = -1f,
        halfU = 3.45f, halfV = 1.45f,
        nx = 0f, ny = 1f, nz = 0f,
      ),
      material = CharmeraMaterialSpec(
        r = 1f, g = 1f, b = 1f,
        alpha = 1f,
        unlit = true,
        textureSlot = CharmeraTextureSlot.SHADOW,
        depthWrite = false,
      ),
      renderPass = 0,
    )

    // 1. Main Camera Body Shell + Wraparound Faceplates
    if (isSecretClear) {
      // Inner acrylic back wall for physical depth
      parts += CharmeraMeshPart(
        mesh = buildRoundedBox(BODY_W - 0.12f, BODY_H - 0.12f, BODY_D - 0.12f, radius = 0.09f, bevelSegments = 2),
        material = CharmeraMaterialSpec(
          r = 0.50f, g = 0.58f, b = 0.67f,
          alpha = 0.22f,
          roughness = 0.14f,
          metalness = 0.08f,
          clearCoat = 0.8f,
          fresnelStrength = 0.45f,
          depthWrite = false,
          cullFrontFaces = true,
        ),
        renderPass = 1,
      )

      // Internal 3D PCB & hardware electronics (rendered opaque before translucent outer shell!)
      parts += CharmeraMeshPart(
        mesh = buildQuad(
          cx = 0f, cy = 0.20f, cz = 0.34f,
          ux = 1f, uy = 0f, uz = 0f,
          vx = 0f, vy = 1f, vz = 0f,
          halfU = 2.58f, halfV = 0.77f,
          nx = 0f, ny = 0f, nz = 1f,
        ),
        material = CharmeraMaterialSpec(
          r = 1f, g = 1f, b = 1f,
          roughness = 0.38f,
          metalness = 0.15f,
          textureSlot = CharmeraTextureSlot.PCB,
        ),
        renderPass = 1,
      )
      // PCB solid backing thickness
      parts += CharmeraMeshPart(
        mesh = buildRoundedBox(5.16f, 1.54f, 0.14f, radius = 0.02f, cy = 0.20f, cz = 0.26f, bevelSegments = 1),
        material = CharmeraMaterialSpec(r = 0.12f, g = 0.46f, b = 0.28f, roughness = 0.42f, metalness = 0.12f),
        renderPass = 1,
      )
      // Lower frosted internal cradle
      parts += CharmeraMeshPart(
        mesh = buildRoundedBox(5.18f, 0.54f, 1.24f, radius = 0.04f, cy = -0.78f, cz = -0.04f, bevelSegments = 2),
        material = CharmeraMaterialSpec(r = 0.84f, g = 0.86f, b = 0.90f, roughness = 0.38f, metalness = 0.08f),
        renderPass = 1,
      )
      // Main black CMOS/SoC chip left
      parts += CharmeraMeshPart(
        mesh = buildRoundedBox(1.02f, 0.82f, 0.20f, radius = 0.03f, cx = -1.52f, cy = -0.02f, cz = 0.42f, bevelSegments = 1),
        material = CharmeraMaterialSpec(r = 0.11f, g = 0.12f, b = 0.15f, roughness = 0.32f, metalness = 0.16f),
        renderPass = 1,
      )
      // Silver brushed microSD cage right
      parts += CharmeraMeshPart(
        mesh = buildRoundedBox(1.04f, 0.80f, 0.22f, radius = 0.03f, cx = 1.74f, cy = -0.14f, cz = 0.42f, bevelSegments = 1),
        material = CharmeraMaterialSpec(r = 0.81f, g = 0.84f, b = 0.88f, roughness = 0.24f, metalness = 0.84f),
        renderPass = 1,
      )
      // Copper cylindrical capacitor
      parts += CharmeraMeshPart(
        mesh = buildFrustum(0.18f, 0.18f, 0.36f, cx = -0.62f, cy = 0.62f, cz = 0.44f, alongY = false, segments = 24),
        material = CharmeraMaterialSpec(r = 0.87f, g = 0.62f, b = 0.20f, roughness = 0.22f, metalness = 0.88f),
        renderPass = 1,
      )
      // Silver battery behind PCB
      parts += CharmeraMeshPart(
        mesh = buildRoundedBox(3.10f, 1.36f, 0.50f, radius = 0.06f, cx = -0.20f, cy = 0.10f, cz = -0.32f, bevelSegments = 1),
        material = CharmeraMaterialSpec(r = 0.68f, g = 0.72f, b = 0.78f, roughness = 0.28f, metalness = 0.72f),
        renderPass = 1,
      )
      // Two silver lens alignment rings flanking lens
      for (bx in floatArrayOf(-0.74f, 0.90f)) {
        parts += CharmeraMeshPart(
          mesh = buildTorusZ(0.15f, 0.038f, cx = bx, cy = -0.22f, cz = 0.54f, majorSegments = 24, minorSegments = 10),
          material = CharmeraMaterialSpec(r = 0.58f, g = 0.63f, b = 0.70f, roughness = 0.25f, metalness = 0.60f),
          renderPass = 1,
        )
      }

      // Translucent clear outer polycarbonate shell (drawn last over internal PCB!)
      parts += CharmeraMeshPart(
        mesh = buildRoundedBox(BODY_W, BODY_H, BODY_D, radius = CHAMFER, bevelSegments = 3),
        material = CharmeraMaterialSpec(
          r = 0.78f, g = 0.84f, b = 0.91f,
          alpha = 0.28f,
          roughness = 0.06f,
          metalness = 0.10f,
          clearCoat = 1.0f,
          fresnelStrength = 0.62f,
          depthWrite = false,
        ),
        renderPass = 3,
      )
      // Front clear ribbed faceplate silkscreen
      parts += CharmeraMeshPart(
        mesh = buildQuad(
          cx = 0f, cy = 0f, cz = frontZ + 0.006f,
          ux = 1f, uy = 0f, uz = 0f,
          vx = 0f, vy = 1f, vz = 0f,
          halfU = (BODY_W - CHAMFER * 1.4f) * 0.5f,
          halfV = (BODY_H - CHAMFER * 1.4f) * 0.5f,
          nx = 0f, ny = 0f, nz = 1f,
        ),
        material = CharmeraMaterialSpec(
          r = 1f, g = 1f, b = 1f,
          alpha = 1f,
          roughness = 0.08f,
          clearCoat = 0.8f,
          textureSlot = CharmeraTextureSlot.FRONT,
          depthWrite = false,
        ),
        renderPass = 3,
      )
    } else {
      // The Millennium shell is rounder, and its print stops where the edge starts to curve
      val chamfer = if (hasSilverTrim) MILLENNIUM_CHAMFER else CHAMFER

      // Solid opaque rounded ABS shell
      parts += CharmeraMeshPart(
        mesh = buildRoundedBox(BODY_W, BODY_H, BODY_D, radius = chamfer, bevelSegments = if (hasSilverTrim) 5 else 3),
        material = CharmeraMaterialSpec(
          r = bodyRgb.first,
          g = bodyRgb.second,
          b = bodyRgb.third,
          roughness = bodyRoughness,
          metalness = 0.02f,
          clearCoat = 0.16f,
          fresnelStrength = 0.10f,
          reflection = bodyReflection,
        ),
        renderPass = 1,
      )

      // Flush high-res front graphic faceplate (satin-matte print, zero milky glare)
      val inset = if (hasSilverTrim) chamfer * 2f else chamfer * 1.18f
      parts += CharmeraMeshPart(
        mesh = buildQuad(
          cx = 0f, cy = 0f, cz = frontZ + 0.005f,
          ux = 1f, uy = 0f, uz = 0f,
          vx = 0f, vy = 1f, vz = 0f,
          halfU = (BODY_W - inset) * 0.5f,
          halfV = (BODY_H - inset) * 0.5f,
          nx = 0f, ny = 0f, nz = 1f,
        ),
        material = CharmeraMaterialSpec(
          r = 1f, g = 1f, b = 1f,
          roughness = if (bodyReflection > 0f) bodyRoughness else (bodyRoughness + 0.18f).coerceAtMost(0.55f),
          metalness = 0.0f,
          clearCoat = 0.06f,
          fresnelStrength = 0.04f,
          reflection = bodyReflection,
          textureSlot = CharmeraTextureSlot.FRONT,
        ),
        renderPass = 2,
      )

      // Flush right-side wraparound faceplate
      parts += CharmeraMeshPart(
        mesh = buildQuad(
          cx = rightX + 0.005f, cy = 0f, cz = 0f,
          ux = 0f, uy = 0f, uz = -1f,
          vx = 0f, vy = 1f, vz = 0f,
          halfU = (BODY_D - inset) * 0.5f,
          halfV = (BODY_H - inset) * 0.5f,
          nx = 1f, ny = 0f, nz = 0f,
        ),
        material = CharmeraMaterialSpec(
          r = 1f, g = 1f, b = 1f,
          roughness = if (bodyReflection > 0f) bodyRoughness else (bodyRoughness + 0.16f).coerceAtMost(0.55f),
          metalness = 0.0f,
          clearCoat = 0.06f,
          fresnelStrength = 0.04f,
          reflection = bodyReflection,
          textureSlot = CharmeraTextureSlot.RIGHT,
        ),
        renderPass = 2,
      )

      // Flush left-side wraparound faceplate
      parts += CharmeraMeshPart(
        mesh = buildQuad(
          cx = leftX - 0.005f, cy = 0f, cz = 0f,
          ux = 0f, uy = 0f, uz = 1f,
          vx = 0f, vy = 1f, vz = 0f,
          halfU = (BODY_D - inset) * 0.5f,
          halfV = (BODY_H - inset) * 0.5f,
          nx = -1f, ny = 0f, nz = 0f,
        ),
        material = CharmeraMaterialSpec(
          r = 1f, g = 1f, b = 1f,
          roughness = if (bodyReflection > 0f) bodyRoughness else (bodyRoughness + 0.16f).coerceAtMost(0.55f),
          metalness = 0.0f,
          clearCoat = 0.06f,
          fresnelStrength = 0.04f,
          reflection = bodyReflection,
          textureSlot = CharmeraTextureSlot.LEFT,
        ),
        renderPass = 2,
      )

      // Flush top faceplate (subtle seam & 35mm spec)
      parts += CharmeraMeshPart(
        mesh = buildQuad(
          cx = 0f, cy = topY + 0.005f, cz = 0f,
          ux = 1f, uy = 0f, uz = 0f,
          vx = 0f, vy = 0f, vz = -1f,
          halfU = (BODY_W - inset) * 0.5f,
          halfV = (BODY_D - inset) * 0.5f,
          nx = 0f, ny = 1f, nz = 0f,
        ),
        material = CharmeraMaterialSpec(
          r = 1f, g = 1f, b = 1f,
          roughness = if (bodyReflection > 0f) bodyRoughness else (bodyRoughness + 0.16f).coerceAtMost(0.55f),
          metalness = 0.0f,
          clearCoat = 0.06f,
          fresnelStrength = 0.04f,
          reflection = bodyReflection,
          textureSlot = CharmeraTextureSlot.TOP,
        ),
        renderPass = 2,
      )
    }

    val silver = CharmeraMaterialSpec(
      r = 0.86f, g = 0.87f, b = 0.89f,
      roughness = 0.12f,
      metalness = 0.5f,
      clearCoat = 0.3f,
      reflection = 1f,
    )

    // 2. Compact Matte-Black Multi-Stepped Lens (x=+0.08, y=-0.22)
    // Authentic matte ABS barrel & aperture ring (no metallic spinning-bearing glare on tilt)
    val lensX = 0.08f
    val lensY = -0.22f
    val darkMatte = CharmeraMaterialSpec(
      r = 0.16f, g = 0.17f, b = 0.20f,
      roughness = 0.78f,
      metalness = 0.0f,
      clearCoat = 0.0f,
      fresnelStrength = 0.03f,
    )
    val darkerCone = CharmeraMaterialSpec(
      r = 0.11f, g = 0.12f, b = 0.14f,
      roughness = 0.82f,
      metalness = 0.0f,
      clearCoat = 0.0f,
      fresnelStrength = 0.02f,
    )

    if (hasSilverTrim) {
      // Turned metal disc: a rounded rim around two cone steps, which catch the light as rings
      parts += CharmeraMeshPart(
        mesh = buildFrustum(0.57f, 0.55f, 0.10f, lensX, lensY, frontZ + 0.05f, alongY = false, segments = 56),
        material = silver,
        renderPass = 2,
      )
      parts += CharmeraMeshPart(
        mesh = buildTorusZ(0.535f, 0.035f, lensX, lensY, frontZ + 0.10f, majorSegments = 56, minorSegments = 12),
        material = silver,
        renderPass = 2,
      )
      parts += CharmeraMeshPart(
        mesh = buildFrustum(0.50f, 0.33f, 0.07f, lensX, lensY, frontZ + 0.135f, alongY = false, segments = 56),
        material = silver.copy(r = 0.78f, g = 0.79f, b = 0.81f, roughness = 0.22f),
        renderPass = 2,
      )
      parts += CharmeraMeshPart(
        mesh = buildTorusZ(0.29f, 0.035f, lensX, lensY, frontZ + 0.175f, majorSegments = 44, minorSegments = 12),
        material = silver,
        renderPass = 2,
      )
      parts += CharmeraMeshPart(
        mesh = buildFrustum(0.26f, 0.26f, 0.04f, lensX, lensY, frontZ + 0.17f, alongY = false, segments = 32),
        material = darkerCone,
        renderPass = 2,
      )
    } else {
      parts += CharmeraMeshPart(
        mesh = buildFrustum(0.56f, 0.55f, 0.16f, lensX, lensY, frontZ + 0.06f, alongY = false, segments = 44),
        material = darkMatte,
        renderPass = 2,
      )
      parts += CharmeraMeshPart(
        mesh = buildFrustum(0.52f, 0.40f, 0.16f, lensX, lensY, frontZ + 0.15f, alongY = false, segments = 44),
        material = darkerCone,
        renderPass = 2,
      )
      parts += CharmeraMeshPart(
        mesh = buildTorusZ(0.31f, 0.032f, lensX, lensY, frontZ + 0.22f, majorSegments = 36, minorSegments = 10),
        material = CharmeraMaterialSpec(
          r = 0.18f, g = 0.20f, b = 0.23f,
          roughness = 0.74f,
          metalness = 0.02f,
          clearCoat = 0.0f,
          fresnelStrength = 0.03f,
        ),
        renderPass = 2,
      )
      parts += CharmeraMeshPart(
        mesh = buildFrustum(0.26f, 0.26f, 0.04f, lensX, lensY, frontZ + 0.21f, alongY = false, segments = 32),
        material = CharmeraMaterialSpec(
          r = 0.04f, g = 0.05f, b = 0.07f,
          roughness = 0.50f,
          metalness = 0.04f,
          clearCoat = 0.0f,
          fresnelStrength = 0.04f,
        ),
        renderPass = 2,
      )
    }
    // Quiet coated dark-blue central glass lens dome (subtle sheen, no orbiting flash)
    parts += CharmeraMeshPart(
      mesh = buildLensDome(0.18f, zScale = 0.28f, cx = lensX, cy = lensY, cz = frontZ + if (hasSilverTrim) 0.18f else 0.22f),
      material = CharmeraMaterialSpec(
        r = 0.07f, g = 0.13f, b = 0.22f,
        alpha = 0.86f,
        roughness = 0.22f,
        metalness = 0.06f,
        clearCoat = 0.28f,
        fresnelStrength = 0.14f,
        depthWrite = false,
      ),
      renderPass = 3,
    )

    // 3. Top-Right Optical Through-Hole Viewfinder (x=+2.20, y=+0.66)
    // Punches a transparent hole straight through the body + recessed 3D dark tunnel walls + 4-bar bezel
    val vfX = 2.20f
    val vfY = 0.66f
    val vfOuterW = 0.84f
    val vfOuterH = 0.56f
    val vfInnerW = 0.54f
    val vfInnerH = 0.34f
    val vfHalfInnerW = vfInnerW * 0.5f
    val vfHalfInnerH = vfInnerH * 0.5f
    val vfFrameT = (vfOuterW - vfInnerW) * 0.5f // 0.15f side walls
    val vfFrameV = (vfOuterH - vfInnerH) * 0.5f // 0.11f top/bottom walls

    // Pass 4: Transparent hole punch through front face (clears alpha to 0 and resets depth to 1.0)
    parts += CharmeraMeshPart(
      mesh = buildQuad(
        cx = vfX, cy = vfY, cz = frontZ + 0.012f,
        ux = 1f, uy = 0f, uz = 0f,
        vx = 0f, vy = 1f, vz = 0f,
        halfU = vfHalfInnerW, halfV = vfHalfInnerH,
        nx = 0f, ny = 0f, nz = 1f,
      ),
      material = CharmeraMaterialSpec(
        r = 0f, g = 0f, b = 0f,
        alpha = 0f,
        unlit = true,
        isHolePunch = true,
        depthWrite = true,
      ),
      renderPass = 4,
    )

    // Pass 5: 4 recessed inner dark tunnel walls (depth-clipped automatically by surrounding body!)
    val vfTunnelDepth = 0.88f
    val vfTunnelCenterZ = frontZ + 0.012f - vfTunnelDepth * 0.5f
    val vfTunnelMat = CharmeraMaterialSpec(r = 0.14f, g = 0.15f, b = 0.18f, roughness = 0.45f, metalness = 0.08f)
    // Top inner wall (normal pointing -Y into tunnel)
    parts += CharmeraMeshPart(
      mesh = buildQuad(
        cx = vfX, cy = vfY + vfHalfInnerH, cz = vfTunnelCenterZ,
        ux = 1f, uy = 0f, uz = 0f,
        vx = 0f, vy = 0f, vz = 1f,
        halfU = vfHalfInnerW + 0.01f, halfV = vfTunnelDepth * 0.5f,
        nx = 0f, ny = -1f, nz = 0f,
      ),
      material = vfTunnelMat,
      renderPass = 5,
    )
    // Bottom inner wall (normal pointing +Y into tunnel)
    parts += CharmeraMeshPart(
      mesh = buildQuad(
        cx = vfX, cy = vfY - vfHalfInnerH, cz = vfTunnelCenterZ,
        ux = 1f, uy = 0f, uz = 0f,
        vx = 0f, vy = 0f, vz = -1f,
        halfU = vfHalfInnerW + 0.01f, halfV = vfTunnelDepth * 0.5f,
        nx = 0f, ny = 1f, nz = 0f,
      ),
      material = vfTunnelMat,
      renderPass = 5,
    )
    // Left inner wall (normal pointing +X into tunnel)
    parts += CharmeraMeshPart(
      mesh = buildQuad(
        cx = vfX - vfHalfInnerW, cy = vfY, cz = vfTunnelCenterZ,
        ux = 0f, uy = 0f, uz = -1f,
        vx = 0f, vy = 1f, vz = 0f,
        halfU = vfTunnelDepth * 0.5f, halfV = vfHalfInnerH + 0.01f,
        nx = 1f, ny = 0f, nz = 0f,
      ),
      material = vfTunnelMat,
      renderPass = 5,
    )
    // Right inner wall (normal pointing -X into tunnel)
    parts += CharmeraMeshPart(
      mesh = buildQuad(
        cx = vfX + vfHalfInnerW, cy = vfY, cz = vfTunnelCenterZ,
        ux = 0f, uy = 0f, uz = 1f,
        vx = 0f, vy = 1f, vz = 0f,
        halfU = vfTunnelDepth * 0.5f, halfV = vfHalfInnerH + 0.01f,
        nx = -1f, ny = 0f, nz = 0f,
      ),
      material = vfTunnelMat,
      renderPass = 5,
    )

    // Pass 5: 4-bar hollow dark charcoal outer bezel frame surrounding the open viewfinder hole
    val vfFrameMat = CharmeraMaterialSpec(r = 0.14f, g = 0.15f, b = 0.18f, roughness = 0.36f, metalness = 0.12f)
    val vfFrameZ = frontZ + 0.008f
    parts += CharmeraMeshPart(
      mesh = buildRoundedBox(vfOuterW, vfFrameV, 0.05f, radius = 0.015f, cx = vfX, cy = vfY + vfHalfInnerH + vfFrameV * 0.5f, cz = vfFrameZ, bevelSegments = 1),
      material = vfFrameMat,
      renderPass = 5,
    )
    parts += CharmeraMeshPart(
      mesh = buildRoundedBox(vfOuterW, vfFrameV, 0.05f, radius = 0.015f, cx = vfX, cy = vfY - vfHalfInnerH - vfFrameV * 0.5f, cz = vfFrameZ, bevelSegments = 1),
      material = vfFrameMat,
      renderPass = 5,
    )
    parts += CharmeraMeshPart(
      mesh = buildRoundedBox(vfFrameT, vfInnerH + 0.02f, 0.05f, radius = 0.015f, cx = vfX - vfHalfInnerW - vfFrameT * 0.5f, cy = vfY, cz = vfFrameZ, bevelSegments = 1),
      material = vfFrameMat,
      renderPass = 5,
    )
    parts += CharmeraMeshPart(
      mesh = buildRoundedBox(vfFrameT, vfInnerH + 0.02f, 0.05f, radius = 0.015f, cx = vfX + vfHalfInnerW + vfFrameT * 0.5f, cy = vfY, cz = vfFrameZ, bevelSegments = 1),
      material = vfFrameMat,
      renderPass = 5,
    )

    // 4. Top-Left Compact Horizontal LED Flash Capsule (x=-2.02, y=+0.78) with CENTERED LED emitter
    val flX = -2.02f
    val flY = 0.78f
    parts += CharmeraMeshPart(
      mesh = buildRoundedBox(0.62f, 0.22f, 0.045f, radius = 0.04f, cx = flX, cy = flY, cz = frontZ - 0.004f, bevelSegments = 1),
      material = if (hasSilverTrim) silver else CharmeraMaterialSpec(r = 0.10f, g = 0.11f, b = 0.13f, roughness = 0.34f, metalness = 0.16f),
      renderPass = 2,
    )
    if (hasSilverTrim) {
      parts += CharmeraMeshPart(
        mesh = buildRoundedBox(0.54f, 0.14f, 0.03f, radius = 0.04f, cx = flX, cy = flY, cz = frontZ + 0.006f, bevelSegments = 1),
        material = CharmeraMaterialSpec(r = 0.07f, g = 0.07f, b = 0.08f, roughness = 0.34f),
        renderPass = 2,
      )
    }
    parts += CharmeraMeshPart(
      mesh = buildRoundedBox(0.28f, if (hasSilverTrim) 0.09f else 0.14f, 0.03f, radius = 0.02f, cx = flX, cy = flY, cz = frontZ + 0.008f, bevelSegments = 1),
      material = CharmeraMaterialSpec(r = 0.86f, g = 0.84f, b = 0.42f, roughness = 0.14f, metalness = 0.10f, clearCoat = 0.9f),
      renderPass = 2,
    )

    // 5. Top Controls — Low-profile matte charcoal buttons on left-center of top face
    val topBtnMat = if (hasSilverTrim) silver.copy(r = 0.74f, g = 0.75f, b = 0.77f) else CharmeraMaterialSpec(r = 0.15f, g = 0.16f, b = 0.19f, roughness = 0.32f, metalness = 0.14f, clearCoat = 0.22f)
    val topWellMat = CharmeraMaterialSpec(r = 0.09f, g = 0.10f, b = 0.12f, roughness = 0.42f, metalness = 0.16f)

    parts += CharmeraMeshPart(
      mesh = buildFrustum(0.36f, 0.36f, 0.04f, -1.18f, topY + 0.01f, 0.06f, alongY = true, segments = 32),
      material = topWellMat,
      renderPass = 2,
    )
    parts += CharmeraMeshPart(
      mesh = buildFrustum(0.31f, 0.30f, 0.09f, -1.18f, topY + 0.045f, 0.06f, alongY = true, segments = 32),
      material = topBtnMat,
      renderPass = 2,
    )
    parts += CharmeraMeshPart(
      mesh = buildFrustum(0.26f, 0.26f, 0.04f, -0.16f, topY + 0.01f, 0.06f, alongY = true, segments = 28),
      material = topWellMat,
      renderPass = 2,
    )
    parts += CharmeraMeshPart(
      mesh = buildFrustum(0.22f, 0.21f, 0.075f, -0.16f, topY + 0.040f, 0.06f, alongY = true, segments = 28),
      material = topBtnMat,
      renderPass = 2,
    )
    parts += CharmeraMeshPart(
      mesh = buildRoundedBox(0.28f, 0.03f, 0.14f, radius = 0.02f, cx = 2.04f, cy = topY + 0.008f, cz = 0.06f, bevelSegments = 1),
      material = topWellMat,
      renderPass = 2,
    )

    // 6. Right-Side Recessed USB-C Port (no keychain hole!)
    parts += CharmeraMeshPart(
      mesh = buildRoundedBox(0.04f, 0.18f, 0.48f, radius = 0.04f, cx = rightX - 0.005f, cy = -0.26f, cz = 0f, bevelSegments = 1),
      material = CharmeraMaterialSpec(r = 0.56f, g = 0.60f, b = 0.66f, roughness = 0.28f, metalness = 0.80f),
      renderPass = 2,
    )
    parts += CharmeraMeshPart(
      mesh = buildRoundedBox(0.05f, 0.11f, 0.36f, radius = 0.02f, cx = rightX + 0.004f, cy = -0.26f, cz = 0f, bevelSegments = 1),
      material = CharmeraMaterialSpec(r = 0.05f, g = 0.06f, b = 0.08f, roughness = 0.60f),
      renderPass = 2,
    )

    return parts
  }
}
