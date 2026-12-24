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
import kotlin.math.exp

/**
 * Dedicated EGL 1.4 + OpenGL ES 3.0 renderer bound to a transparent [TextureView].
 *
 * Runs a VSync-paced render thread (60/120 FPS) with hardware MSAA, physically-inspired 3-point
 * studio shading, smooth exponential angle interpolation, and premultiplied alpha output so the
 * 3D camera floats seamlessly inside Compose layouts without blocking scrolling or Compose frames.
 */
internal class CharmeraGlController(
  initialEdition: BlindBoxEdition,
  initialYawDeg: Float,
  initialPitchDeg: Float,
) : TextureView.SurfaceTextureListener {

  @Volatile private var targetEdition: BlindBoxEdition = initialEdition
  @Volatile private var targetYawDeg: Float = initialYawDeg
  @Volatile private var targetPitchDeg: Float = initialPitchDeg
  @Volatile private var isResumed: Boolean = true

  private var renderThread: GlRenderThread? = null

  fun setEdition(edition: BlindBoxEdition) {
    targetEdition = edition
    renderThread?.requestWake()
  }

  fun setTargetTilt(yawDeg: Float, pitchDeg: Float) {
    targetYawDeg = yawDeg
    targetPitchDeg = pitchDeg
  }

  fun setResumed(resumed: Boolean) {
    isResumed = resumed
    renderThread?.requestWake()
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
    renderThread?.stopAndJoin()
    renderThread = null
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

    private var program = 0
    private var shadowTexId = 0

    // Active edition GPU buffers & textures
    private var loadedEdition: BlindBoxEdition? = null
    private val activeGpuParts = ArrayList<GpuPart>(24)
    private var frontTexId = 0
    private var rightTexId = 0
    private var leftTexId = 0
    private var topTexId = 0
    private var pcbTexId = 0

    // Shader uniform locations
    private var uMvpLoc = -1
    private var uModelLoc = -1
    private var uCameraPosLoc = -1
    private var uBaseColorLoc = -1
    private var uRoughnessLoc = -1
    private var uMetalnessLoc = -1
    private var uClearCoatLoc = -1
    private var uFresnelLoc = -1
    private var uReflectionLoc = -1
    private var uAlphaLoc = -1
    private var uUseTextureLoc = -1
    private var uUnlitLoc = -1
    private var uHolePunchLoc = -1
    private var uTexSamplerLoc = -1

    // Reusable transform matrices
    private val projMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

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
      try {
        initGlResources()
        var currentYaw = targetYawDeg
        var currentPitch = targetPitchDeg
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

          // Frame-rate independent smooth exponential interpolation (silky at 60Hz or 120Hz)
          val factor = 1f - exp(-dt * 11.5f)
          currentYaw += (targetYawDeg - currentYaw) * factor
          currentPitch += (targetPitchDeg - currentPitch) * factor

          val desiredEdition = targetEdition
          if (desiredEdition != loadedEdition) {
            uploadEdition(desiredEdition)
          }

          drawFrame(currentYaw, currentPitch)
          EGL14.eglSwapBuffers(eglDisplay, eglSurface)
        }
      } finally {
        releaseGlResources()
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

    private fun initGlResources() {
      program = buildShaderProgram(VERTEX_SHADER, FRAGMENT_SHADER)
      uMvpLoc = GLES30.glGetUniformLocation(program, "uMvp")
      uModelLoc = GLES30.glGetUniformLocation(program, "uModel")
      uCameraPosLoc = GLES30.glGetUniformLocation(program, "uCameraPos")
      uBaseColorLoc = GLES30.glGetUniformLocation(program, "uBaseColor")
      uRoughnessLoc = GLES30.glGetUniformLocation(program, "uRoughness")
      uMetalnessLoc = GLES30.glGetUniformLocation(program, "uMetalness")
      uClearCoatLoc = GLES30.glGetUniformLocation(program, "uClearCoat")
      uFresnelLoc = GLES30.glGetUniformLocation(program, "uFresnel")
      uReflectionLoc = GLES30.glGetUniformLocation(program, "uReflection")
      uAlphaLoc = GLES30.glGetUniformLocation(program, "uAlpha")
      uUseTextureLoc = GLES30.glGetUniformLocation(program, "uUseTexture")
      uUnlitLoc = GLES30.glGetUniformLocation(program, "uUnlit")
      uHolePunchLoc = GLES30.glGetUniformLocation(program, "uHolePunch")
      uTexSamplerLoc = GLES30.glGetUniformLocation(program, "uTex")

      GLES30.glEnable(GLES30.GL_DEPTH_TEST)
      GLES30.glDepthFunc(GLES30.GL_LEQUAL)
      GLES30.glEnable(GLES30.GL_BLEND)
      // Premultiplied alpha blending matches Android TextureView compositor with zero halo fringes
      GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)

      val shadowBmp = Charmera3dTextureFactory.createShadowBitmap()
      shadowTexId = uploadBitmapTexture(shadowBmp, generateMipmaps = false)
      shadowBmp.recycle()
    }

    private fun uploadEdition(edition: BlindBoxEdition) {
      clearEditionGpuResources()

      val style = Charmera3dTextureFactory.shellStyle(edition)
      val textures = Charmera3dTextureFactory.createEditionTextures(edition)
      frontTexId = uploadBitmapTexture(textures.front, generateMipmaps = true)
      rightTexId = textures.right?.let { uploadBitmapTexture(it, generateMipmaps = true) } ?: 0
      leftTexId = textures.left?.let { uploadBitmapTexture(it, generateMipmaps = true) } ?: 0
      topTexId = textures.top?.let { uploadBitmapTexture(it, generateMipmaps = true) } ?: 0
      pcbTexId = textures.pcb?.let { uploadBitmapTexture(it, generateMipmaps = true) } ?: 0
      textures.recycle()

      val parts = Charmera3dMeshBuilder.buildCameraParts(
        bodyRgb = style.bodyRgb,
        bodyRoughness = style.roughness,
        isSecretClear = style.isSecretClear,
        bodyReflection = style.reflection,
        hasSilverTrim = style.hasSilverTrim,
      ).sortedBy { it.renderPass }

      for (part in parts) {
        activeGpuParts += uploadMeshPart(part)
      }
      loadedEdition = edition
    }

    private fun uploadMeshPart(part: CharmeraMeshPart): GpuPart {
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

    private fun drawFrame(yawDeg: Float, pitchDeg: Float) {
      val w = viewportWidth
      val h = viewportHeight
      GLES30.glViewport(0, 0, w, h)
      GLES30.glClearColor(0f, 0f, 0f, 0f)
      GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

      val aspect = w.toFloat() / h.toFloat()
      // Telephoto studio camera lens (minimal distortion, authentic miniature toy look)
      Matrix.perspectiveM(projMatrix, 0, 22f, aspect, 1.0f, 40f)
      val camX = 0f
      val camY = 0.25f
      val camZ = 10.6f
      Matrix.setLookAtM(viewMatrix, 0, camX, camY, camZ, 0f, -0.04f, 0f, 0f, 1f, 0f)
      Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

      GLES30.glUseProgram(program)
      GLES30.glUniform3f(uCameraPosLoc, camX, camY, camZ)
      GLES30.glUniform1i(uTexSamplerLoc, 0)

      for (part in activeGpuParts) {
        Matrix.setIdentityM(modelMatrix, 0)
        if (part.renderPass == 0) {
          // Grounded contact shadow shifts subtly with camera tilt without flipping vertically
          Matrix.translateM(modelMatrix, 0, -yawDeg * 0.012f, 0f, 0f)
          Matrix.rotateM(modelMatrix, 0, pitchDeg * 0.45f, 1f, 0f, 0f)
          Matrix.rotateM(modelMatrix, 0, yawDeg * 0.55f, 0f, 1f, 0f)
        } else {
          // True 2-axis 3D tilt-card rotation: pitch around X (up/down) + yaw around Y (left/right)
          Matrix.rotateM(modelMatrix, 0, pitchDeg, 1f, 0f, 0f)
          Matrix.rotateM(modelMatrix, 0, yawDeg, 0f, 1f, 0f)
        }
        Matrix.multiplyMM(mvpMatrix, 0, viewProjMatrix, 0, modelMatrix, 0)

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

        val texId = when (mat.textureSlot) {
          CharmeraTextureSlot.NONE -> 0
          CharmeraTextureSlot.FRONT -> frontTexId
          CharmeraTextureSlot.RIGHT -> rightTexId
          CharmeraTextureSlot.LEFT -> leftTexId
          CharmeraTextureSlot.TOP -> topTexId
          CharmeraTextureSlot.PCB -> pcbTexId
          CharmeraTextureSlot.SHADOW -> shadowTexId
        }
        if (texId != 0) {
          GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
          GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
          GLES30.glUniform1i(uUseTextureLoc, 1)
        } else {
          GLES30.glUniform1i(uUseTextureLoc, 0)
        }

        GLES30.glUniformMatrix4fv(uMvpLoc, 1, false, mvpMatrix, 0)
        GLES30.glUniformMatrix4fv(uModelLoc, 1, false, modelMatrix, 0)
        GLES30.glUniform3f(uBaseColorLoc, mat.r, mat.g, mat.b)
        GLES30.glUniform1f(uRoughnessLoc, mat.roughness)
        GLES30.glUniform1f(uMetalnessLoc, mat.metalness)
        GLES30.glUniform1f(uClearCoatLoc, mat.clearCoat)
        GLES30.glUniform1f(uFresnelLoc, mat.fresnelStrength)
        GLES30.glUniform1f(uReflectionLoc, mat.reflection)
        GLES30.glUniform1f(uAlphaLoc, mat.alpha)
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

      GLES30.glDepthMask(true)
      GLES30.glDisable(GLES30.GL_CULL_FACE)
      GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
      GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun uploadBitmapTexture(bitmap: Bitmap, generateMipmaps: Boolean): Int {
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

    private fun clearEditionGpuResources() {
      if (activeGpuParts.isNotEmpty()) {
        val bufs = IntArray(activeGpuParts.size * 2)
        activeGpuParts.forEachIndexed { idx, part ->
          bufs[idx * 2] = part.vbo
          bufs[idx * 2 + 1] = part.ibo
        }
        GLES30.glDeleteBuffers(bufs.size, bufs, 0)
        activeGpuParts.clear()
      }
      val texIds = intArrayOf(frontTexId, rightTexId, leftTexId, topTexId, pcbTexId).filter { it != 0 }.toIntArray()
      if (texIds.isNotEmpty()) {
        GLES30.glDeleteTextures(texIds.size, texIds, 0)
      }
      frontTexId = 0
      rightTexId = 0
      leftTexId = 0
      topTexId = 0
      pcbTexId = 0
      loadedEdition = null
    }

    private fun releaseGlResources() {
      clearEditionGpuResources()
      if (shadowTexId != 0) {
        GLES30.glDeleteTextures(1, intArrayOf(shadowTexId), 0)
        shadowTexId = 0
      }
      if (program != 0) {
        GLES30.glDeleteProgram(program)
        program = 0
      }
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

  private data class GpuPart(
    val vbo: Int,
    val ibo: Int,
    val indexCount: Int,
    val material: CharmeraMaterialSpec,
    val renderPass: Int,
  )

  internal companion object {
    val VERTEX_SHADER = """
      #version 300 es
      layout(location = 0) in vec3 aPos;
      layout(location = 1) in vec3 aNormal;
      layout(location = 2) in vec2 aUv;

      uniform mat4 uMvp;
      uniform mat4 uModel;

      out vec3 vWorldPos;
      out vec3 vWorldNormal;
      out vec2 vUv;

      void main() {
        vec4 world = uModel * vec4(aPos, 1.0);
        vWorldPos = world.xyz;
        vWorldNormal = normalize(mat3(uModel) * aNormal);
        vUv = aUv;
        gl_Position = uMvp * vec4(aPos, 1.0);
      }
    """.trimIndent()

    val FRAGMENT_SHADER = """
      #version 300 es
      precision mediump float;

      in vec3 vWorldPos;
      in vec3 vWorldNormal;
      in vec2 vUv;

      uniform vec3 uCameraPos;
      uniform vec3 uBaseColor;
      uniform float uRoughness;
      uniform float uMetalness;
      uniform float uClearCoat;
      uniform float uFresnel;
      uniform float uReflection;
      uniform float uAlpha;
      uniform int uUseTexture;
      uniform int uUnlit;
      uniform int uHolePunch;
      uniform sampler2D uTex;

      out vec4 fragColor;

      // Photo-studio surroundings that metallic shells mirror: a bright ceiling, a dark floor and
      // one long softbox. Rougher shells see them blurred.
      vec3 studioReflection(vec3 dir, float rough) {
        float blur = mix(0.03, 0.55, rough);
        vec3 ceiling = mix(vec3(0.50, 0.53, 0.60), vec3(1.00, 1.01, 1.04), smoothstep(0.0, 0.75, dir.y));
        vec3 ground = mix(vec3(0.42, 0.43, 0.47), vec3(0.13, 0.14, 0.17), smoothstep(0.0, 0.65, -dir.y));
        vec3 room = mix(ground, ceiling, smoothstep(-blur, blur, dir.y));
        float softbox = smoothstep(0.20 - blur, 0.24 + blur, dir.y) * (1.0 - smoothstep(0.46 - blur, 0.50 + blur, dir.y));
        return room + vec3(0.55) * softbox;
      }

      void main() {
        if (uHolePunch == 1) {
          fragColor = vec4(0.0, 0.0, 0.0, 0.0);
          return;
        }
        vec4 texSample = (uUseTexture == 1) ? texture(uTex, vUv) : vec4(1.0);
        float outAlpha = uAlpha * texSample.a;
        if (outAlpha < 0.005) discard;

        vec3 srgbAlbedo = clamp(uBaseColor * texSample.rgb, 0.0, 1.0);
        if (uUnlit == 1) {
          fragColor = vec4(srgbAlbedo * outAlpha, outAlpha);
          return;
        }

        // Convert sRGB albedo to linear light space so colors stay rich and match SceneKit WebP previews
        vec3 albedo = pow(srgbAlbedo, vec3(2.2));

        vec3 N = normalize(vWorldNormal);
        vec3 V = normalize(uCameraPos - vWorldPos);
        float NdotV = max(dot(N, V), 0.0);

        // Balanced linear-space studio hemisphere ambient (no milky gray wash)
        float hemi = N.y * 0.5 + 0.5;
        vec3 skyColor = vec3(0.56, 0.57, 0.60);
        vec3 groundColor = vec3(0.24, 0.25, 0.28);
        vec3 ambient = mix(groundColor, skyColor, hemi);

        // 3-point studio directional lights in linear space
        vec3 L1 = normalize(vec3(-0.42, 0.70, 0.85)); // warm-white front-left key
        vec3 L2 = normalize(vec3(0.75, 0.25, 0.62));  // soft cool right fill
        vec3 L3 = normalize(vec3(0.18, 0.85, -0.50)); // overhead rim

        float diff1 = max(dot(N, L1), 0.0);
        float diff2 = max(dot(N, L2), 0.0);
        float diff3 = max(dot(N, L3), 0.0);

        vec3 diffuseLight = ambient
          + vec3(1.00, 0.99, 0.96) * diff1 * 0.58
          + vec3(0.92, 0.95, 1.00) * diff2 * 0.22
          + vec3(1.00, 1.00, 1.00) * diff3 * 0.14;

        // Subtle energy-conserving linear Blinn-Phong specular (no milky veil on matte surfaces)
        float rough = clamp(uRoughness, 0.06, 1.0);
        float shininess = mix(140.0, 10.0, rough);
        float specStrength = (1.0 - rough * 0.78) * mix(0.06, 0.55, uMetalness);

        vec3 H1 = normalize(L1 + V);
        vec3 H2 = normalize(L2 + V);
        vec3 H3 = normalize(L3 + V);

        float spec1 = pow(max(dot(N, H1), 0.0), shininess);
        float spec2 = pow(max(dot(N, H2), 0.0), shininess * 0.75) * 0.35;
        float spec3 = pow(max(dot(N, H3), 0.0), shininess * 1.1) * 0.40;

        vec3 specTint = mix(vec3(1.0), albedo, uMetalness);
        vec3 specular = specTint * (spec1 + spec2 + spec3) * specStrength;

        // Tight clearcoat highlight strictly on glossy bevels & glass (zero wash on matte faceplates)
        float coatSpec = pow(max(dot(N, H1), 0.0), 160.0) * 0.35
          + pow(max(dot(N, H3), 0.0), 120.0) * 0.22;
        vec3 clearCoatColor = vec3(1.0) * coatSpec * uClearCoat;

        // Gentle grazing Fresnel rim reflection
        float fresnel = pow(1.0 - NdotV, 4.0) * uFresnel;
        vec3 rimColor = mix(vec3(0.85, 0.90, 0.98), specTint, 0.35) * fresnel * 0.45;

        vec3 linearColor = albedo * diffuseLight * (1.0 - uMetalness * 0.55) + specular + clearCoatColor + rimColor;

        if (uReflection > 0.0) {
          // The faces are flat, so bend their normals a little: the reflection then rolls across
          // the shell as the camera tilts instead of changing everywhere at once.
          vec3 bentN = normalize(N + vec3(vWorldPos.x * 0.06, vWorldPos.y * 0.24, 0.0));
          vec3 mirrored = studioReflection(reflect(-V, bentN), rough);
          linearColor = mix(linearColor, albedo * mirrored + specular + clearCoatColor, uReflection);
        }

        // Hue- & saturation-preserving highlight soft-clip (never lifts blacks or washes out primaries).
        // Leaves the knee with matching value and slope, then rises towards 1.0, so a surface that
        // crosses the threshold as the camera tilts never jumps in brightness.
        const float KNEE = 0.82;
        const float HEADROOM = 1.0 - KNEE;
        float peak = max(linearColor.r, max(linearColor.g, linearColor.b));
        if (peak > KNEE) {
          float compressed = 1.0 - HEADROOM * HEADROOM / (peak - KNEE + HEADROOM);
          linearColor *= (compressed / peak);
        }

        // Encode back to sRGB for crisp, true-to-texture color parity with WebP previews
        vec3 color = pow(clamp(linearColor, 0.0, 1.0), vec3(1.0 / 2.2));

        // Premultiplied alpha output for seamless TextureView compositing
        float finalAlpha = clamp(outAlpha + fresnel * 0.28, 0.0, 1.0);
        fragColor = vec4(color * finalAlpha, finalAlpha);
      }
    """.trimIndent()
  }
}
