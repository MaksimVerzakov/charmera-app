package com.charmera.app.ui.components.gl

import android.opengl.Matrix
import com.charmera.app.ui.theme.BlindBoxEdition
import kotlin.math.exp

/** The live 3D camera of the edition picker: physically inspired studio shading and smooth 2-axis tilt. */
internal class CharmeraGlController(
  initialEdition: BlindBoxEdition,
  initialYawDeg: Float,
  initialPitchDeg: Float,
) : GlStageController() {

  @Volatile private var targetEdition: BlindBoxEdition = initialEdition
  @Volatile private var targetYawDeg: Float = initialYawDeg
  @Volatile private var targetPitchDeg: Float = initialPitchDeg

  // Render thread only
  private var currentYaw = initialYawDeg
  private var currentPitch = initialPitchDeg
  private var loadedEdition: BlindBoxEdition? = null
  private var camera: GpuCamera? = null
  private var shadowTexId = 0
  private val model = FloatArray(16)

  fun setEdition(edition: BlindBoxEdition) {
    targetEdition = edition
    requestWake()
  }

  fun setTargetTilt(yawDeg: Float, pitchDeg: Float) {
    targetYawDeg = yawDeg
    targetPitchDeg = pitchDeg
  }

  override fun onStart(gl: GlToolkit) {
    // A new surface comes with a new, empty GPU context
    camera = null
    loadedEdition = null
    currentYaw = targetYawDeg
    currentPitch = targetPitchDeg
    val shadowBmp = Charmera3dTextureFactory.createShadowBitmap()
    shadowTexId = gl.uploadTexture(shadowBmp, generateMipmaps = false)
    shadowBmp.recycle()
  }

  override fun onDraw(gl: GlToolkit, width: Int, height: Int, deltaSeconds: Float) {
    // Frame-rate independent smooth exponential interpolation (silky at 60Hz or 120Hz)
    val factor = 1f - exp(-deltaSeconds * 11.5f)
    currentYaw += (targetYawDeg - currentYaw) * factor
    currentPitch += (targetPitchDeg - currentPitch) * factor

    val desiredEdition = targetEdition
    if (desiredEdition != loadedEdition) {
      camera?.delete(gl)
      camera = GpuCamera(gl, desiredEdition)
      loadedEdition = desiredEdition
    }

    // Telephoto studio camera lens (minimal distortion, authentic miniature toy look)
    val lens = GlCamera.lookAt(fovDeg = 22f, aspect = width.toFloat() / height, eyeY = 0.25f, eyeZ = 10.6f, targetY = -0.04f)
    gl.beginFrame(width, height, lens)
    val loaded = camera ?: return
    for (part in loaded.parts) {
      Matrix.setIdentityM(model, 0)
      if (part.renderPass == 0) {
        // Grounded contact shadow shifts subtly with camera tilt without flipping vertically
        Matrix.translateM(model, 0, -currentYaw * 0.012f, 0f, 0f)
        Matrix.rotateM(model, 0, currentPitch * 0.45f, 1f, 0f, 0f)
        Matrix.rotateM(model, 0, currentYaw * 0.55f, 0f, 1f, 0f)
        gl.drawPart(part, model, shadowTexId)
      } else {
        // True 2-axis 3D tilt-card rotation: pitch around X (up/down) + yaw around Y (left/right)
        Matrix.rotateM(model, 0, currentPitch, 1f, 0f, 0f)
        Matrix.rotateM(model, 0, currentYaw, 0f, 1f, 0f)
        gl.drawPart(part, model, loaded.textureFor(part))
      }
    }
  }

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
