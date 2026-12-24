package com.charmera.app.ui.components.gl

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.TextureView
import com.charmera.app.ui.theme.BlindBoxEdition
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Dedicated EGL 1.4 + OpenGL ES 3.0 render thread bound to a transparent [TextureView].
 *
 * Draws one frame per VSync (60/120 FPS) with hardware MSAA and premultiplied alpha, so a 3D scene
 * floats inside Compose layouts without blocking scrolling or Compose frames. Subclasses hold the
 * scene; [onStart] and [onDraw] run on the render thread.
 */
internal abstract class GlStageController : TextureView.SurfaceTextureListener {

  @Volatile private var isResumed: Boolean = true

  private var renderThread: GlRenderThread? = null

  /** Uploads what the scene needs. Runs again whenever Android hands out a new surface. */
  protected abstract fun onStart(gl: GlToolkit)

  protected abstract fun onDraw(gl: GlToolkit, width: Int, height: Int, deltaSeconds: Float)

  protected fun requestWake() {
    renderThread?.requestWake()
  }

  fun setResumed(resumed: Boolean) {
    isResumed = resumed
    requestWake()
  }

  fun release() {
    renderThread?.stopAndJoin()
    renderThread = null
  }

  override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
    renderThread?.stopAndJoin()
    val thread = GlRenderThread(surface, width, height)
    renderThread = thread
    thread.start()
  }

  override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
    renderThread?.updateViewport(width, height)
  }

  override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
    release()
    return true
  }

  override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

  private inner class GlRenderThread(
    private val surfaceTexture: SurfaceTexture,
    initialWidth: Int,
    initialHeight: Int,
  ) : Thread("CharmeraGlRender") {

    private val lock = Object()
    @Volatile private var running = true
    @Volatile private var viewportWidth = initialWidth.coerceAtLeast(1)
    @Volatile private var viewportHeight = initialHeight.coerceAtLeast(1)

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    fun updateViewport(w: Int, h: Int) {
      viewportWidth = w.coerceAtLeast(1)
      viewportHeight = h.coerceAtLeast(1)
      requestWake()
    }

    fun requestWake() {
      synchronized(lock) {
        lock.notifyAll()
      }
    }

    fun stopAndJoin() {
      running = false
      requestWake()
      runCatching { join(800) }
    }

    override fun run() {
      if (!initEgl()) return
      val gl = GlToolkit()
      try {
        onStart(gl)
        var lastNs = System.nanoTime()

        while (running) {
          if (!isResumed) {
            synchronized(lock) {
              if (running && !isResumed) {
                runCatching { lock.wait(250) }
              }
            }
            lastNs = System.nanoTime()
            continue
          }

          val nowNs = System.nanoTime()
          val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
          lastNs = nowNs

          onDraw(gl, viewportWidth, viewportHeight, dt)
          EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }
      } finally {
        gl.release()
        releaseEgl()
      }
    }

    private fun initEgl(): Boolean {
      eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
      if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
      val version = IntArray(2)
      if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

      val config = chooseEglConfig(msaaSamples = 4) ?: chooseEglConfig(msaaSamples = 0) ?: return false

      val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
      eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
      if (eglContext == EGL14.EGL_NO_CONTEXT) return false

      val surfAttribs = intArrayOf(EGL14.EGL_NONE)
      eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, surfaceTexture, surfAttribs, 0)
      if (eglSurface == EGL14.EGL_NO_SURFACE) return false

      if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return false
      EGL14.eglSwapInterval(eglDisplay, 1)
      return true
    }

    private fun chooseEglConfig(msaaSamples: Int): EGLConfig? {
      val attribs = if (msaaSamples > 0) {
        intArrayOf(
          EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT_KHR
          EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
          EGL14.EGL_RED_SIZE, 8,
          EGL14.EGL_GREEN_SIZE, 8,
          EGL14.EGL_BLUE_SIZE, 8,
          EGL14.EGL_ALPHA_SIZE, 8,
          EGL14.EGL_DEPTH_SIZE, 24,
          EGL14.EGL_SAMPLE_BUFFERS, 1,
          EGL14.EGL_SAMPLES, msaaSamples,
          EGL14.EGL_NONE,
        )
      } else {
        intArrayOf(
          EGL14.EGL_RENDERABLE_TYPE, 0x0040,
          EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
          EGL14.EGL_RED_SIZE, 8,
          EGL14.EGL_GREEN_SIZE, 8,
          EGL14.EGL_BLUE_SIZE, 8,
          EGL14.EGL_ALPHA_SIZE, 8,
          EGL14.EGL_DEPTH_SIZE, 16,
          EGL14.EGL_NONE,
        )
      }
      val configs = arrayOfNulls<EGLConfig>(1)
      val numConfigs = IntArray(1)
      if (!EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, numConfigs, 0)) {
        return null
      }
      return if (numConfigs[0] > 0) configs[0] else null
    }

    private fun releaseEgl() {
      if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
        EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        if (eglSurface != EGL14.EGL_NO_SURFACE) {
          EGL14.eglDestroySurface(eglDisplay, eglSurface)
        }
        if (eglContext != EGL14.EGL_NO_CONTEXT) {
          EGL14.eglDestroyContext(eglDisplay, eglContext)
        }
        EGL14.eglTerminate(eglDisplay)
      }
      eglSurface = EGL14.EGL_NO_SURFACE
      eglContext = EGL14.EGL_NO_CONTEXT
      eglDisplay = EGL14.EGL_NO_DISPLAY
    }
  }
}

/** A mesh part whose vertex and index buffers live on the GPU. */
internal data class GpuPart(
  val vbo: Int,
  val ibo: Int,
  val indexCount: Int,
  val material: CharmeraMaterialSpec,
  val renderPass: Int,
)

/** A camera on the vertical axis through the middle of the scene. */
internal class GlCamera(val viewProj: FloatArray, val eyeY: Float, val eyeZ: Float) {
  companion object {
    /**
     * Looks from ([eyeY], [eyeZ]) at [targetY]. [shiftY] moves the picture up by that share of half
     * the surface height.
     */
    fun lookAt(fovDeg: Float, aspect: Float, eyeY: Float, eyeZ: Float, targetY: Float, shiftY: Float = 0f): GlCamera {
      val proj = FloatArray(16)
      val view = FloatArray(16)
      val viewProj = FloatArray(16)
      Matrix.perspectiveM(proj, 0, fovDeg, aspect, 1.0f, 40f)
      proj[9] = -shiftY
      Matrix.setLookAtM(view, 0, 0f, eyeY, eyeZ, 0f, targetY, 0f, 0f, 1f, 0f)
      Matrix.multiplyMM(viewProj, 0, proj, 0, view, 0)
      return GlCamera(viewProj, eyeY, eyeZ)
    }
  }
}

/** The studio shader with its uniforms, plus uploads and drawing. Use it only on the render thread. */
internal class GlToolkit {
  private val program = buildShaderProgram(CharmeraGlController.VERTEX_SHADER, CharmeraGlController.FRAGMENT_SHADER)

  private val uMvpLoc = GLES30.glGetUniformLocation(program, "uMvp")
  private val uModelLoc = GLES30.glGetUniformLocation(program, "uModel")
  private val uCameraPosLoc = GLES30.glGetUniformLocation(program, "uCameraPos")
  private val uBaseColorLoc = GLES30.glGetUniformLocation(program, "uBaseColor")
  private val uRoughnessLoc = GLES30.glGetUniformLocation(program, "uRoughness")
  private val uMetalnessLoc = GLES30.glGetUniformLocation(program, "uMetalness")
  private val uClearCoatLoc = GLES30.glGetUniformLocation(program, "uClearCoat")
  private val uFresnelLoc = GLES30.glGetUniformLocation(program, "uFresnel")
  private val uReflectionLoc = GLES30.glGetUniformLocation(program, "uReflection")
  private val uAlphaLoc = GLES30.glGetUniformLocation(program, "uAlpha")
  private val uUseTextureLoc = GLES30.glGetUniformLocation(program, "uUseTexture")
  private val uUnlitLoc = GLES30.glGetUniformLocation(program, "uUnlit")
  private val uHolePunchLoc = GLES30.glGetUniformLocation(program, "uHolePunch")
  private val uTexSamplerLoc = GLES30.glGetUniformLocation(program, "uTex")

  private var viewProj = FloatArray(16)
  private val mvp = FloatArray(16)

  init {
    GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    GLES30.glDepthFunc(GLES30.GL_LEQUAL)
    GLES30.glEnable(GLES30.GL_BLEND)
    // Premultiplied alpha blending matches Android TextureView compositor with zero halo fringes
    GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
  }

  /** Clears the surface and looks at the scene through [camera]. */
  fun beginFrame(width: Int, height: Int, camera: GlCamera) {
    GLES30.glViewport(0, 0, width, height)
    GLES30.glClearColor(0f, 0f, 0f, 0f)
    GLES30.glDepthMask(true)
    GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

    viewProj = camera.viewProj
    GLES30.glUseProgram(program)
    GLES30.glUniform3f(uCameraPosLoc, 0f, camera.eyeY, camera.eyeZ)
    GLES30.glUniform1i(uTexSamplerLoc, 0)
  }

  /** Draws [part] placed by [model]. [texId] 0 means untextured, [alpha] fades the whole part, [tint] replaces its color. */
  fun drawPart(part: GpuPart, model: FloatArray, texId: Int, alpha: Float = 1f, tint: FloatArray? = null) {
    Matrix.multiplyMM(mvp, 0, viewProj, 0, model, 0)

    val mat = part.material
    if (mat.isHolePunch) {
      // Punch a true transparent see-through viewfinder opening and reset its depth to far plane
      GLES30.glDisable(GLES30.GL_BLEND)
      GLES30.glDepthFunc(GLES30.GL_ALWAYS)
      GLES30.glDepthRangef(1f, 1f)
      GLES30.glDepthMask(true)
    } else {
      GLES30.glDepthMask(mat.depthWrite)
    }
    if (mat.cullFrontFaces) {
      GLES30.glEnable(GLES30.GL_CULL_FACE)
      GLES30.glCullFace(GLES30.GL_FRONT)
    } else {
      GLES30.glDisable(GLES30.GL_CULL_FACE)
    }

    if (texId != 0) {
      GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
      GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
      GLES30.glUniform1i(uUseTextureLoc, 1)
    } else {
      GLES30.glUniform1i(uUseTextureLoc, 0)
    }

    GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvp, 0)
    GLES30.glUniformMatrix4fv(uModelLoc, 1, false, model, 0)
    GLES30.glUniform3f(uBaseColorLoc, tint?.get(0) ?: mat.r, tint?.get(1) ?: mat.g, tint?.get(2) ?: mat.b)
    GLES30.glUniform1f(uRoughnessLoc, mat.roughness)
    GLES30.glUniform1f(uMetalnessLoc, mat.metalness)
    GLES30.glUniform1f(uClearCoatLoc, mat.clearCoat)
    GLES30.glUniform1f(uFresnelLoc, mat.fresnelStrength)
    GLES30.glUniform1f(uReflectionLoc, mat.reflection)
    GLES30.glUniform1f(uAlphaLoc, mat.alpha * alpha)
    GLES30.glUniform1i(uUnlitLoc, if (mat.unlit) 1 else 0)
    GLES30.glUniform1i(uHolePunchLoc, if (mat.isHolePunch) 1 else 0)

    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, part.vbo)
    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, part.ibo)

    GLES30.glEnableVertexAttribArray(0)
    GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, GlMeshData.STRIDE_BYTES, 0)
    GLES30.glEnableVertexAttribArray(1)
    GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, GlMeshData.STRIDE_BYTES, 12)
    GLES30.glEnableVertexAttribArray(2)
    GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, GlMeshData.STRIDE_BYTES, 24)

    GLES30.glDrawElements(GLES30.GL_TRIANGLES, part.indexCount, GLES30.GL_UNSIGNED_SHORT, 0)

    if (mat.isHolePunch) {
      GLES30.glDepthRangef(0f, 1f)
      GLES30.glDepthFunc(GLES30.GL_LEQUAL)
      GLES30.glEnable(GLES30.GL_BLEND)
    }
  }

  fun uploadPart(part: CharmeraMeshPart): GpuPart {
    val buffers = IntArray(2)
    GLES30.glGenBuffers(2, buffers, 0)
    val vbo = buffers[0]
    val ibo = buffers[1]

    val vBuf = ByteBuffer.allocateDirect(part.mesh.vertices.size * 4)
      .order(ByteOrder.nativeOrder())
      .asFloatBuffer()
      .apply {
        put(part.mesh.vertices)
        position(0)
      }
    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
    GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, part.mesh.vertices.size * 4, vBuf, GLES30.GL_STATIC_DRAW)

    val iBuf = ByteBuffer.allocateDirect(part.mesh.indices.size * 2)
      .order(ByteOrder.nativeOrder())
      .asShortBuffer()
      .apply {
        put(part.mesh.indices)
        position(0)
      }
    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
    GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, part.mesh.indices.size * 2, iBuf, GLES30.GL_STATIC_DRAW)

    GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)

    return GpuPart(
      vbo = vbo,
      ibo = ibo,
      indexCount = part.mesh.indexCount,
      material = part.material,
      renderPass = part.renderPass,
    )
  }

  fun uploadTexture(bitmap: Bitmap, generateMipmaps: Boolean = true): Int {
    val ids = IntArray(1)
    GLES30.glGenTextures(1, ids, 0)
    val id = ids[0]
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
    GLES30.glTexParameteri(
      GLES30.GL_TEXTURE_2D,
      GLES30.GL_TEXTURE_MIN_FILTER,
      if (generateMipmaps) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_LINEAR,
    )
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
    if (generateMipmaps) {
      GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
    }
    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
    return id
  }

  fun deleteParts(parts: List<GpuPart>) {
    if (parts.isEmpty()) return
    val buffers = parts.flatMap { listOf(it.vbo, it.ibo) }.toIntArray()
    GLES30.glDeleteBuffers(buffers.size, buffers, 0)
  }

  fun deleteTextures(textures: Collection<Int>) {
    val ids = textures.filter { it != 0 }.toIntArray()
    if (ids.isNotEmpty()) GLES30.glDeleteTextures(ids.size, ids, 0)
  }

  /** Buffers and textures go with the EGL context. */
  fun release() {
    GLES30.glDeleteProgram(program)
  }

  private fun buildShaderProgram(vsSource: String, fsSource: String): Int {
    val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsSource)
    val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsSource)
    val prog = GLES30.glCreateProgram()
    GLES30.glAttachShader(prog, vs)
    GLES30.glAttachShader(prog, fs)
    GLES30.glLinkProgram(prog)
    GLES30.glDeleteShader(vs)
    GLES30.glDeleteShader(fs)
    return prog
  }

  private fun compileShader(type: Int, src: String): Int {
    val shader = GLES30.glCreateShader(type)
    GLES30.glShaderSource(shader, src)
    GLES30.glCompileShader(shader)
    return shader
  }
}

/** One camera design on the GPU: its mesh parts and textures. */
internal class GpuCamera(gl: GlToolkit, edition: BlindBoxEdition) {
  val parts: List<GpuPart>
  private val textures: Map<CharmeraTextureSlot, Int>

  init {
    val style = Charmera3dTextureFactory.shellStyle(edition)
    val bitmaps = Charmera3dTextureFactory.createEditionTextures(edition)
    textures = buildMap {
      put(CharmeraTextureSlot.FRONT, gl.uploadTexture(bitmaps.front))
      bitmaps.right?.let { put(CharmeraTextureSlot.RIGHT, gl.uploadTexture(it)) }
      bitmaps.left?.let { put(CharmeraTextureSlot.LEFT, gl.uploadTexture(it)) }
      bitmaps.top?.let { put(CharmeraTextureSlot.TOP, gl.uploadTexture(it)) }
      bitmaps.pcb?.let { put(CharmeraTextureSlot.PCB, gl.uploadTexture(it)) }
    }
    bitmaps.recycle()

    parts = Charmera3dMeshBuilder.buildCameraParts(
      bodyRgb = style.bodyRgb,
      bodyRoughness = style.roughness,
      isSecretClear = style.isSecretClear,
      bodyReflection = style.reflection,
      hasSilverTrim = style.hasSilverTrim,
    ).sortedBy { it.renderPass }.map(gl::uploadPart)
  }

  fun textureFor(part: GpuPart): Int = textures[part.material.textureSlot] ?: 0

  fun delete(gl: GlToolkit) {
    gl.deleteParts(parts)
    gl.deleteTextures(textures.values)
  }
}
