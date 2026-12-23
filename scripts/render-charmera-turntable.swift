#!/usr/bin/env swift
//
// Reproducible studio PBR 3D turntable renderer for the 7 Charmera Blind-Box editions.
// Uses macOS SceneKit + Metal + CoreGraphics (zero third-party dependencies) and encodes
// transparent WebP frames via `cwebp` for Android (`apps/android/app/src/main/assets/charmera_3d/`).
//
// Usage:
//   swift scripts/render-charmera-turntable.swift [--out <dir>] [--only <editionKey>] [--preview-png]
//

import AppKit
import CoreGraphics
import Foundation
import Metal
import SceneKit

// MARK: - CLI & Constants

struct RenderConfig {
  let outputDir: URL
  let onlyEdition: String?
  let keepPreviewPng: Bool

  static let frameCount = 17
  static let defaultFrameIndex = 8
  static let minYawDeg: Double = -32.0
  static let maxYawDeg: Double = 32.0
  static let thumbYawDeg: Double = 14.0

  // Render at 2x supersampling then downsample with high-quality CG interpolation
  static let heroRenderWidth = 1120
  static let heroRenderHeight = 700
  static let heroOutWidth = 560
  static let heroOutHeight = 350

  static let thumbRenderWidth = 440
  static let thumbRenderHeight = 280
  static let thumbOutWidth = 220
  static let thumbOutHeight = 140
}

func parseArgs() -> RenderConfig {
  var outPath = "apps/android/app/src/main/assets/charmera_3d"
  var only: String? = nil
  var keepPng = false

  var i = 1
  let args = CommandLine.arguments
  while i < args.count {
    switch args[i] {
    case "--out":
      if i + 1 < args.count {
        outPath = args[i + 1]
        i += 1
      }
    case "--only":
      if i + 1 < args.count {
        only = args[i + 1]
        i += 1
      }
    case "--preview-png":
      keepPng = true
    default:
      break
    }
    i += 1
  }

  let cwd = URL(fileURLWithPath: FileManager.default.currentDirectoryPath)
  let outUrl = outPath.hasPrefix("/")
    ? URL(fileURLWithPath: outPath)
    : cwd.appendingPathComponent(outPath)

  return RenderConfig(outputDir: outUrl, onlyEdition: only, keepPreviewPng: keepPng)
}

// MARK: - Edition Specs (synchronized with packages/design-tokens/tokens.json)

enum EditionStyle: String, CaseIterable {
  case fling1987
  case redWordmark
  case blackRainbow
  case retroBlue
  case classicGray
  case creamGeometric
  case secretClear

  var bodyBaseHex: String {
    switch self {
    case .fling1987: return "#FFB700"
    case .redWordmark: return "#E30613"
    case .blackRainbow: return "#1E2024"
    case .retroBlue: return "#1E64C8"
    case .classicGray: return "#C2C6CE"
    case .creamGeometric: return "#E8DEC6"
    case .secretClear: return "#9CB0C8"
    }
  }

  var shutterHex: String {
    switch self {
    case .fling1987: return "#E30613"
    case .redWordmark: return "#1A1A1A"
    case .blackRainbow: return "#FFB700"
    case .retroBlue: return "#1A1D24"
    case .classicGray: return "#E30613"
    case .creamGeometric: return "#FFB700"
    case .secretClear: return "#526072"
    }
  }

  var lensRingHex: String {
    switch self {
    case .fling1987: return "#1A1A1A"
    case .redWordmark: return "#F4F4F4"
    case .blackRainbow: return "#FFB700"
    case .retroBlue: return "#F4F4F4"
    case .classicGray: return "#2B2D33"
    case .creamGeometric: return "#E30613"
    case .secretClear: return "#C9D3DE"
    }
  }

  var bodyRoughness: CGFloat {
    switch self {
    case .secretClear: return 0.08
    case .blackRainbow: return 0.34
    case .classicGray: return 0.36
    default: return 0.26
    }
  }
}

func nsColor(_ hex: String, alpha: CGFloat = 1.0) -> NSColor {
  let clean = hex.replacingOccurrences(of: "#", with: "")
  var val: UInt64 = 0
  Scanner(string: clean).scanHexInt64(&val)
  let r = CGFloat((val >> 16) & 0xFF) / 255.0
  let g = CGFloat((val >> 8) & 0xFF) / 255.0
  let b = CGFloat(val & 0xFF) / 255.0
  return NSColor(srgbRed: r, green: g, blue: b, alpha: alpha)
}

func cgColor(_ hex: String, alpha: CGFloat = 1.0) -> CGColor {
  nsColor(hex, alpha: alpha).cgColor
}

// MARK: - Studio Environment Map & Procedural Textures

/// Generates a soft studio product-photography environment map with overhead softbox,
/// subtle cool left fill, warm right rim, and neutral bright sweep.
func makeStudioEnvironmentImage() -> CGImage {
  let w = 512
  let h = 256
  let cs = CGColorSpace(name: CGColorSpace.sRGB)!
  let ctx = CGContext(
    data: nil,
    width: w,
    height: h,
    bitsPerComponent: 8,
    bytesPerRow: w * 4,
    space: cs,
    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
  )!

  // Base vertical studio gradient (balanced studio tone so light shells retain rich 3D shading)
  let gradColors = [
    cgColor("#DCE2EB"),
    cgColor("#B8C0CC"),
    cgColor("#86909E"),
    cgColor("#596270"),
  ] as CFArray
  let locs: [CGFloat] = [0.0, 0.42, 0.68, 1.0]
  let grad = CGGradient(colorsSpace: cs, colors: gradColors, locations: locs)!
  ctx.drawLinearGradient(
    grad,
    start: CGPoint(x: 0, y: CGFloat(h)),
    end: CGPoint(x: 0, y: 0),
    options: []
  )

  // Overhead primary softbox (crisp specular highlight on top chamfer and lens)
  func drawSoftbox(cx: CGFloat, cy: CGFloat, rx: CGFloat, ry: CGFloat, hex: String, peakAlpha: CGFloat) {
    ctx.saveGState()
    let glowColors = [
      cgColor(hex, alpha: peakAlpha),
      cgColor(hex, alpha: peakAlpha * 0.45),
      cgColor(hex, alpha: 0.0),
    ] as CFArray
    let glowLocs: [CGFloat] = [0.0, 0.55, 1.0]
    let g = CGGradient(colorsSpace: cs, colors: glowColors, locations: glowLocs)!
    ctx.translateBy(x: cx, y: cy)
    ctx.scaleBy(x: rx, y: ry)
    ctx.drawRadialGradient(
      g,
      startCenter: .zero,
      startRadius: 0.0,
      endCenter: .zero,
      endRadius: 1.0,
      options: []
    )
    ctx.restoreGState()
  }

  // Main overhead studio bank
  drawSoftbox(cx: 256, cy: 215, rx: 190, ry: 48, hex: "#FFFFFF", peakAlpha: 1.0)
  // Front-left key light strip
  drawSoftbox(cx: 120, cy: 165, rx: 85, ry: 60, hex: "#FFFDF6", peakAlpha: 0.95)
  // Right rim highlight strip
  drawSoftbox(cx: 410, cy: 155, rx: 70, ry: 55, hex: "#F5F9FF", peakAlpha: 0.85)
  // Subtle warm fill near horizon
  drawSoftbox(cx: 256, cy: 118, rx: 220, ry: 22, hex: "#FFF5E0", peakAlpha: 0.35)

  return ctx.makeImage()!
}

/// Draws a crisp trademark-safe front graphic plate texture (1024 x 432 matching 58 x 24.5 mm ratio)
func makeFrontFaceTexture(for style: EditionStyle) -> CGImage {
  let w = 1024
  let h = 432
  let cs = CGColorSpace(name: CGColorSpace.sRGB)!
  let ctx = CGContext(
    data: nil,
    width: w,
    height: h,
    bitsPerComponent: 8,
    bytesPerRow: w * 4,
    space: cs,
    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
  )!

  // CoreGraphics origin is bottom-left; flip to top-left for intuitive layout
  ctx.translateBy(x: 0, y: CGFloat(h))
  ctx.scaleBy(x: 1, y: -1)

  // Clear or solid fill
  if style == .secretClear {
    ctx.clear(CGRect(x: 0, y: 0, width: w, height: h))
  } else {
    ctx.setFillColor(cgColor(style.bodyBaseHex))
    ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
  }

  func drawText(
    _ text: String,
    at point: CGPoint,
    size: CGFloat,
    weight: NSFont.Weight = .bold,
    hex: String,
    alpha: CGFloat = 1.0,
    kern: CGFloat = 1.2,
    monospaced: Bool = false
  ) {
    NSGraphicsContext.saveGraphicsState()
    let nsCtx = NSGraphicsContext(cgContext: ctx, flipped: true)
    NSGraphicsContext.current = nsCtx
    let font: NSFont = monospaced
      ? NSFont.monospacedSystemFont(ofSize: size, weight: weight)
      : NSFont.systemFont(ofSize: size, weight: weight)
    let attrs: [NSAttributedString.Key: Any] = [
      .font: font,
      .foregroundColor: nsColor(hex, alpha: alpha),
      .kern: kern,
    ]
    NSAttributedString(string: text, attributes: attrs).draw(at: point)
    NSGraphicsContext.restoreGraphicsState()
  }

  switch style {
  case .fling1987:
    // Classic 1987 Yellow Fling heritage racing stripes across lower band
    ctx.setFillColor(cgColor("#E30613"))
    ctx.fill(CGRect(x: 0, y: 292, width: w, height: 34))
    ctx.setFillColor(cgColor("#1A1A1A"))
    ctx.fill(CGRect(x: 0, y: 332, width: w, height: 22))
    ctx.setFillColor(cgColor("#F0C417"))
    ctx.fill(CGRect(x: 0, y: 354, width: w, height: 8))

    // Left corner retro badge & right micro-spec (trademark-safe, no Kodak K-logo)
    drawText("1987", at: CGPoint(x: 54, y: 244), size: 30, weight: .heavy, hex: "#1A1A1A", kern: 2.5, monospaced: true)
    drawText("CHARMERA", at: CGPoint(x: 54, y: 368), size: 32, weight: .black, hex: "#1A1A1A", kern: 3.0)
    drawText("35mm · f/2.4", at: CGPoint(x: 752, y: 374), size: 22, weight: .bold, hex: "#1A1A1A", alpha: 0.85, kern: 1.5, monospaced: true)

    // Subtle matte black grip strip on far right edge
    ctx.setFillColor(cgColor("#1A1A1A", alpha: 0.10))
    for i in 0..<4 {
      ctx.fill(CGRect(x: 944 + CGFloat(i) * 14, y: 150, width: 6, height: 120))
    }

  case .redWordmark:
    // Bold Red shell with clean white retro graphic wordmark motif & crisp top/bottom pinstripes
    ctx.setFillColor(cgColor("#FFFFFF", alpha: 0.16))
    ctx.fill(CGRect(x: 0, y: 342, width: w, height: 4))

    // Oversized architectural white typography graphic on left and lower band
    drawText("CHARM", at: CGPoint(x: 42, y: 205), size: 84, weight: .black, hex: "#FFFFFF", alpha: 0.96, kern: -1.5)
    drawText("ERA 87", at: CGPoint(x: 690, y: 292), size: 68, weight: .black, hex: "#FFFFFF", alpha: 0.96, kern: -1.0)
    drawText("MINI DIGITAL · 35MM", at: CGPoint(x: 52, y: 362), size: 22, weight: .bold, hex: "#FFFFFF", alpha: 0.88, kern: 2.4, monospaced: true)

    // Crisp yellow micro-accent pill near top-center-right
    ctx.setFillColor(cgColor("#FFB700"))
    let pill = CGPath(roundedRect: CGRect(x: 696, y: 256, width: 88, height: 16), cornerWidth: 8, cornerHeight: 8, transform: nil)
    ctx.addPath(pill)
    ctx.fillPath()

  case .blackRainbow:
    // Matte charcoal shell with clean diagonal retro rainbow spectrum rays flaring from bottom-left
    let spectrum = ["#E30613", "#FF6B00", "#FFB700", "#00A341", "#1E64C8"]
    ctx.saveGState()
    ctx.translateBy(x: 190, y: 455)
    ctx.rotate(by: -0.44)
    for (idx, hex) in spectrum.enumerated() {
      ctx.setFillColor(cgColor(hex))
      let yOff = CGFloat(idx) * 26.0 - 160.0
      ctx.fill(CGRect(x: -280, y: yOff, width: 640, height: 21))
    }
    ctx.restoreGState()

    // Subtle right-side rainbow ticks & crisp white micro-text
    for (idx, hex) in spectrum.enumerated() {
      ctx.setFillColor(cgColor(hex))
      ctx.fill(CGRect(x: 730 + CGFloat(idx) * 46, y: 344, width: 36, height: 12))
    }
    drawText("CHARMERA", at: CGPoint(x: 728, y: 368), size: 28, weight: .heavy, hex: "#FFFFFF", alpha: 0.92, kern: 2.6)
    drawText("1987", at: CGPoint(x: 54, y: 368), size: 24, weight: .bold, hex: "#FFFFFF", alpha: 0.92, kern: 2.0, monospaced: true)

  case .retroBlue:
    // Cobalt Retro Blue shell with bright sky-blue & crisp white retro dual stripes
    ctx.setFillColor(cgColor("#5EA8FF"))
    ctx.fill(CGRect(x: 0, y: 266, width: w, height: 42))
    ctx.setFillColor(cgColor("#FFFFFF"))
    ctx.fill(CGRect(x: 0, y: 314, width: w, height: 26))
    ctx.setFillColor(cgColor("#8CC4FF"))
    ctx.fill(CGRect(x: 0, y: 348, width: w, height: 10))

    // Retro stepped geometric dashes on left flank
    ctx.setFillColor(cgColor("#FFFFFF", alpha: 0.92))
    for i in 0..<3 {
      let rw = CGFloat(130 - i * 28)
      ctx.fill(CGRect(x: 50, y: 192 + CGFloat(i) * 18, width: rw, height: 9))
    }

    drawText("CHARMERA", at: CGPoint(x: 52, y: 368), size: 30, weight: .black, hex: "#FFFFFF", kern: 3.0)
    drawText("RETRO 87", at: CGPoint(x: 778, y: 372), size: 22, weight: .bold, hex: "#FFFFFF", alpha: 0.90, kern: 2.0, monospaced: true)

  case .classicGray:
    // Classic warm light gray shell with subtle darker top band & iconic red-orange-yellow bottom tri-stripe
    ctx.setFillColor(cgColor("#AEB3BC"))
    ctx.fill(CGRect(x: 0, y: 0, width: w, height: 162))
    ctx.setFillColor(cgColor("#8E94A0"))
    ctx.fill(CGRect(x: 0, y: 162, width: w, height: 5))

    // Textured dark grip pill on right side
    ctx.setFillColor(cgColor("#2B2D33"))
    let grip = CGPath(roundedRect: CGRect(x: 840, y: 184, width: 120, height: 108), cornerWidth: 18, cornerHeight: 18, transform: nil)
    ctx.addPath(grip)
    ctx.fillPath()
    ctx.setFillColor(cgColor("#4A4E58"))
    for i in 0..<5 {
      ctx.fill(CGRect(x: 858 + CGFloat(i) * 18, y: 202, width: 6, height: 72))
    }

    // Bottom classic tri-stripe
    ctx.setFillColor(cgColor("#E30613"))
    ctx.fill(CGRect(x: 0, y: 316, width: w, height: 18))
    ctx.setFillColor(cgColor("#FF7A00"))
    ctx.fill(CGRect(x: 0, y: 334, width: w, height: 14))
    ctx.setFillColor(cgColor("#FFB700"))
    ctx.fill(CGRect(x: 0, y: 348, width: w, height: 14))

    drawText("CHARMERA", at: CGPoint(x: 52, y: 372), size: 28, weight: .heavy, hex: "#1A1A1A", kern: 2.8)
    drawText("CLASSIC · 35MM", at: CGPoint(x: 730, y: 376), size: 20, weight: .bold, hex: "#3B3E47", kern: 1.6, monospaced: true)

  case .creamGeometric:
    // Warm cream shell with playful 80s Bauhaus / Memphis geometric accents
    // Subtle warm grid dots on left
    ctx.setFillColor(cgColor("#1A1A1A", alpha: 0.14))
    for row in 0..<4 {
      for col in 0..<5 {
        ctx.fillEllipse(in: CGRect(x: 54 + CGFloat(col) * 28, y: 206 + CGFloat(row) * 28, width: 7, height: 7))
      }
    }

    // Cobalt blue triangle bottom-left
    ctx.setFillColor(cgColor("#1E64C8"))
    ctx.beginPath()
    ctx.move(to: CGPoint(x: 205, y: 356))
    ctx.addLine(to: CGPoint(x: 295, y: 356))
    ctx.addLine(to: CGPoint(x: 250, y: 266))
    ctx.closePath()
    ctx.fillPath()

    // Red circle mid-right
    ctx.setFillColor(cgColor("#E30613"))
    ctx.fillEllipse(in: CGRect(x: 728, y: 214, width: 76, height: 76))

    // Amber yellow diagonal pill bar
    ctx.saveGState()
    ctx.translateBy(x: 860, y: 280)
    ctx.rotate(by: -0.35)
    ctx.setFillColor(cgColor("#FFB700"))
    let bar = CGPath(roundedRect: CGRect(x: -56, y: -18, width: 132, height: 34), cornerWidth: 17, cornerHeight: 17, transform: nil)
    ctx.addPath(bar)
    ctx.fillPath()
    ctx.restoreGState()

    // Crisp emerald green square & ink accent rule
    ctx.setFillColor(cgColor("#00A341"))
    ctx.fill(CGRect(x: 716, y: 312, width: 42, height: 42))

    ctx.setFillColor(cgColor("#1A1A1A"))
    ctx.fill(CGRect(x: 54, y: 356, width: 120, height: 6))

    drawText("CHARMERA", at: CGPoint(x: 54, y: 372), size: 28, weight: .heavy, hex: "#1A1A1A", kern: 2.8)
    drawText("87 GEO", at: CGPoint(x: 826, y: 376), size: 22, weight: .bold, hex: "#1A1A1A", alpha: 0.85, kern: 2.0, monospaced: true)

  case .secretClear:
    // Crisp frosted acrylic border & minimal silkscreen markings over transparent shell
    ctx.setStrokeColor(cgColor("#5D7088", alpha: 0.42))
    ctx.setLineWidth(5)
    let frame = CGPath(roundedRect: CGRect(x: 18, y: 18, width: CGFloat(w - 36), height: CGFloat(h - 36)), cornerWidth: 24, cornerHeight: 24, transform: nil)
    ctx.addPath(frame)
    ctx.strokePath()

    drawText("CHARMERA", at: CGPoint(x: 54, y: 358), size: 30, weight: .black, hex: "#FFFFFF", alpha: 0.92, kern: 3.0)
    drawText("CLEAR · 1987", at: CGPoint(x: 736, y: 364), size: 22, weight: .bold, hex: "#FFFFFF", alpha: 0.90, kern: 2.0, monospaced: true)
  }

  return ctx.makeImage()!
}

/// Draws a detailed green PCB texture for the Secret Clear edition's internal electronics
func makePcbTexture() -> CGImage {
  let w = 512
  let h = 256
  let cs = CGColorSpace(name: CGColorSpace.sRGB)!
  let ctx = CGContext(
    data: nil,
    width: w,
    height: h,
    bitsPerComponent: 8,
    bytesPerRow: w * 4,
    space: cs,
    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
  )!

  // Classic emerald PCB solder mask
  ctx.setFillColor(cgColor("#0E5A36"))
  ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))

  // Copper trace buses
  ctx.setStrokeColor(cgColor("#2A8C58", alpha: 0.85))
  ctx.setLineWidth(3)
  for y in stride(from: 24, to: h - 20, by: 16) {
    ctx.beginPath()
    ctx.move(to: CGPoint(x: 18, y: CGFloat(y)))
    ctx.addLine(to: CGPoint(x: CGFloat(140 + (y % 48)), y: CGFloat(y)))
    ctx.addLine(to: CGPoint(x: CGFloat(165 + (y % 48)), y: CGFloat(y + 12)))
    ctx.addLine(to: CGPoint(x: CGFloat(w - 24), y: CGFloat(y + 12)))
    ctx.strokePath()
  }

  // Gold plated vias & test pads
  ctx.setFillColor(cgColor("#E7BE54"))
  let pads: [(CGFloat, CGFloat, CGFloat)] = [
    (44, 48, 12), (44, 80, 12), (44, 112, 12), (44, 200, 14),
    (112, 54, 9), (138, 54, 9), (164, 54, 9),
    (360, 44, 11), (390, 44, 11), (420, 44, 11), (450, 44, 11),
    (380, 204, 14), (416, 204, 14), (452, 204, 14),
  ]
  for (x, y, d) in pads {
    ctx.fillEllipse(in: CGRect(x: x, y: y, width: d, height: d))
    ctx.setFillColor(cgColor("#0A3D24"))
    ctx.fillEllipse(in: CGRect(x: x + d * 0.3, y: y + d * 0.3, width: d * 0.4, height: d * 0.4))
    ctx.setFillColor(cgColor("#E7BE54"))
  }

  // White silkscreen outline markings
  ctx.setStrokeColor(cgColor("#FFFFFF", alpha: 0.55))
  ctx.setLineWidth(2)
  ctx.stroke(CGRect(x: 10, y: 10, width: CGFloat(w - 20), height: CGFloat(h - 20)))
  ctx.stroke(CGRect(x: 206, y: 78, width: 100, height: 100))

  return ctx.makeImage()!
}

/// Draws a subtle ribbed flash diffuser texture
func makeFlashDiffuserTexture() -> CGImage {
  let w = 128
  let h = 64
  let cs = CGColorSpace(name: CGColorSpace.sRGB)!
  let ctx = CGContext(
    data: nil,
    width: w,
    height: h,
    bitsPerComponent: 8,
    bytesPerRow: w * 4,
    space: cs,
    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
  )!

  ctx.setFillColor(cgColor("#ECEFF4"))
  ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))

  for x in stride(from: 4, to: w, by: 8) {
    ctx.setFillColor(cgColor("#C6CDD8"))
    ctx.fill(CGRect(x: CGFloat(x), y: 0, width: 3, height: CGFloat(h)))
    ctx.setFillColor(cgColor("#FFFFFF"))
    ctx.fill(CGRect(x: CGFloat(x + 3), y: 0, width: 2, height: CGFloat(h)))
  }

  // Inner warm reflector glow center
  let grad = CGGradient(
    colorsSpace: cs,
    colors: [cgColor("#FFF9E6", alpha: 0.85), cgColor("#D6DCE6", alpha: 0.15)] as CFArray,
    locations: [0.0, 1.0]
  )!
  ctx.drawRadialGradient(
    grad,
    startCenter: CGPoint(x: 64, y: 32),
    startRadius: 2,
    endCenter: CGPoint(x: 64, y: 32),
    endRadius: 52,
    options: []
  )

  return ctx.makeImage()!
}

// MARK: - 3D Charmera Scene Construction (58 x 24.5 x 20 mm)

func pbrMaterial(
  color: NSColor,
  roughness: CGFloat,
  metalness: CGFloat = 0.0,
  transparency: CGFloat = 1.0
) -> SCNMaterial {
  let m = SCNMaterial()
  m.lightingModel = .physicallyBased
  m.diffuse.contents = color
  m.roughness.contents = roughness
  m.metalness.contents = metalness
  if transparency < 1.0 {
    m.transparency = transparency
    m.transparencyMode = .dualLayer
    m.fresnelExponent = 2.0
    m.isDoubleSided = false
  }
  return m
}

func buildCharmeraNode(style: EditionStyle) -> SCNNode {
  let root = SCNNode()

  // Exact real-world dimensions scaled 1 unit = 10 mm
  let bodyW: CGFloat = 5.80
  let bodyH: CGFloat = 2.45
  let bodyD: CGFloat = 2.00
  let chamfer: CGFloat = 0.24

  let isClear = (style == .secretClear)

  // 1. Main Camera Shell
  let bodyGeo = SCNBox(width: bodyW, height: bodyH, length: bodyD, chamferRadius: chamfer)
  bodyGeo.chamferSegmentCount = 10

  let baseShellMat: SCNMaterial
  if isClear {
    // True crystal-clear polycarbonate shell: low alpha fill + crisp glossy specular reflections,
    // does not write to depth buffer so internal 3D electronics shine through cleanly!
    let clearMat = SCNMaterial()
    clearMat.lightingModel = .physicallyBased
    clearMat.diffuse.contents = nsColor("#9AB0C9", alpha: 0.28)
    clearMat.roughness.contents = 0.06
    clearMat.metalness.contents = 0.12
    clearMat.clearCoat.contents = 1.0
    clearMat.clearCoatRoughness.contents = 0.04
    clearMat.transparency = 0.34
    clearMat.transparencyMode = .aOne
    clearMat.writesToDepthBuffer = false
    clearMat.isDoubleSided = false
    baseShellMat = clearMat
  } else {
    let solidMat = pbrMaterial(
      color: nsColor(style.bodyBaseHex),
      roughness: style.bodyRoughness,
      metalness: 0.02,
      transparency: 1.0
    )
    solidMat.clearCoat.contents = 0.24
    solidMat.clearCoatRoughness.contents = 0.24
    baseShellMat = solidMat
  }
  bodyGeo.materials = [baseShellMat]

  let bodyNode = SCNNode(geometry: bodyGeo)
  if isClear {
    bodyNode.renderingOrder = 22 // render clear outer shell over internal electronics
  }
  root.addChildNode(bodyNode)

  // Subtle tinted inner acrylic edge shell for Secret Clear so the outer contour stays sharp on light UI
  if isClear {
    let innerWallGeo = SCNBox(width: bodyW - 0.12, height: bodyH - 0.12, length: bodyD - 0.12, chamferRadius: chamfer - 0.04)
    innerWallGeo.chamferSegmentCount = 8
    let innerWallMat = SCNMaterial()
    innerWallMat.lightingModel = .physicallyBased
    innerWallMat.diffuse.contents = nsColor("#6F839B", alpha: 0.16)
    innerWallMat.roughness.contents = 0.18
    innerWallMat.metalness.contents = 0.08
    innerWallMat.transparency = 0.22
    innerWallMat.transparencyMode = .aOne
    innerWallMat.writesToDepthBuffer = false
    innerWallMat.cullMode = .front // render back inner walls for realistic thick acrylic depth!
    innerWallGeo.materials = [innerWallMat]
    let innerWallNode = SCNNode(geometry: innerWallGeo)
    innerWallNode.renderingOrder = 1
    root.addChildNode(innerWallNode)
  }

  // 2. Front Graphic Faceplate (flush planar inset just proud of the flat front face)
  let plateW = bodyW - chamfer * 1.45
  let plateH = bodyH - chamfer * 1.45
  let plateGeo = SCNPlane(width: plateW, height: plateH)
  plateGeo.cornerRadius = 0.14
  let plateMat = SCNMaterial()
  plateMat.lightingModel = .physicallyBased
  plateMat.diffuse.contents = makeFrontFaceTexture(for: style)
  plateMat.roughness.contents = isClear ? 0.12 : style.bodyRoughness
  plateMat.metalness.contents = 0.02
  if isClear {
    plateMat.transparencyMode = .aOne
    plateMat.writesToDepthBuffer = false
    plateMat.isDoubleSided = false
  }
  plateGeo.materials = [plateMat]
  let plateNode = SCNNode(geometry: plateGeo)
  plateNode.position = SCNVector3(0, 0, Float(bodyD / 2.0 + 0.008))
  plateNode.renderingOrder = isClear ? 26 : 2
  root.addChildNode(plateNode)

  // 3. Internal Electronics Stack (visible inside Secret Clear edition!)
  if isClear {
    let innerRoot = SCNNode()
    innerRoot.renderingOrder = 5

    // Main emerald green PCB board
    let pcbGeo = SCNBox(width: 5.15, height: 1.92, length: 0.16, chamferRadius: 0.04)
    let pcbMat = SCNMaterial()
    pcbMat.lightingModel = .physicallyBased
    pcbMat.diffuse.contents = makePcbTexture()
    pcbMat.roughness.contents = 0.36
    pcbMat.metalness.contents = 0.20
    pcbGeo.materials = [pcbMat]
    let pcbNode = SCNNode(geometry: pcbGeo)
    pcbNode.position = SCNVector3(0.0, -0.02, 0.28)
    pcbNode.renderingOrder = 6
    innerRoot.addChildNode(pcbNode)

    // Main black CMOS / SoC IC package with silver leads
    let chipGeo = SCNBox(width: 1.15, height: 0.96, length: 0.22, chamferRadius: 0.04)
    chipGeo.materials = [pbrMaterial(color: nsColor("#14171C"), roughness: 0.32, metalness: 0.16)]
    let chipNode = SCNNode(geometry: chipGeo)
    chipNode.position = SCNVector3(-1.42, -0.14, 0.44)
    chipNode.renderingOrder = 7
    innerRoot.addChildNode(chipNode)

    // Gold/copper cylindrical micro-capacitor
    let capGeo = SCNCylinder(radius: 0.24, height: 0.46)
    capGeo.materials = [pbrMaterial(color: nsColor("#E0A034"), roughness: 0.20, metalness: 0.90)]
    let capNode = SCNNode(geometry: capGeo)
    capNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
    capNode.position = SCNVector3(-0.62, 0.54, 0.48)
    capNode.renderingOrder = 7
    innerRoot.addChildNode(capNode)

    // Brushed aluminum microSD card cage on right
    let sdGeo = SCNBox(width: 1.18, height: 1.00, length: 0.24, chamferRadius: 0.04)
    sdGeo.materials = [pbrMaterial(color: nsColor("#D0D7E2"), roughness: 0.24, metalness: 0.88)]
    let sdNode = SCNNode(geometry: sdGeo)
    sdNode.position = SCNVector3(1.70, -0.18, 0.44)
    sdNode.renderingOrder = 7
    innerRoot.addChildNode(sdNode)

    // Silver-foil 200mAh LiPo battery pack tucked behind PCB
    let batGeo = SCNBox(width: 3.30, height: 1.56, length: 0.56, chamferRadius: 0.08)
    batGeo.materials = [pbrMaterial(color: nsColor("#A9B3C2"), roughness: 0.26, metalness: 0.72)]
    let batNode = SCNNode(geometry: batGeo)
    batNode.position = SCNVector3(-0.30, -0.04, -0.26)
    batNode.renderingOrder = 5
    innerRoot.addChildNode(batNode)

    // Small red & black battery micro-wires
    let redWire = SCNCylinder(radius: 0.055, height: 0.95)
    redWire.materials = [pbrMaterial(color: nsColor("#E30613"), roughness: 0.42)]
    let redWireNode = SCNNode(geometry: redWire)
    redWireNode.eulerAngles = SCNVector3(0, 0, Float.pi / 2.6)
    redWireNode.position = SCNVector3(1.18, 0.46, 0.48)
    redWireNode.renderingOrder = 8
    innerRoot.addChildNode(redWireNode)

    let blkWire = SCNCylinder(radius: 0.055, height: 0.95)
    blkWire.materials = [pbrMaterial(color: nsColor("#1A1A1A"), roughness: 0.48)]
    let blkWireNode = SCNNode(geometry: blkWire)
    blkWireNode.eulerAngles = SCNVector3(0, 0, Float.pi / 2.4)
    blkWireNode.position = SCNVector3(1.24, 0.34, 0.48)
    blkWireNode.renderingOrder = 8
    innerRoot.addChildNode(blkWireNode)

    // Tiny golden flash LED emitter block behind flash diffuser
    let ledGeo = SCNBox(width: 0.36, height: 0.24, length: 0.18, chamferRadius: 0.03)
    ledGeo.materials = [pbrMaterial(color: nsColor("#FFB700"), roughness: 0.22, metalness: 0.45)]
    let ledNode = SCNNode(geometry: ledGeo)
    ledNode.position = SCNVector3(1.86, 0.62, 0.50)
    ledNode.renderingOrder = 8
    innerRoot.addChildNode(ledNode)

    root.addChildNode(innerRoot)
  }

  // 4. Front Circular Lens Assembly (center slightly right, authentic Charmera layout)
  let lensX: Float = 0.14
  let lensY: Float = -0.04
  let frontZ: Float = Float(bodyD / 2.0)

  let lensGroup = SCNNode()
  lensGroup.position = SCNVector3(lensX, lensY, frontZ)
  lensGroup.renderingOrder = 30

  // Outer stepped bezel collar
  let outerCollar = SCNCylinder(radius: 0.82, height: 0.24)
  outerCollar.radialSegmentCount = 64
  outerCollar.materials = [pbrMaterial(color: nsColor("#1E2026"), roughness: 0.30, metalness: 0.18)]
  let outerCollarNode = SCNNode(geometry: outerCollar)
  outerCollarNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  outerCollarNode.position = SCNVector3(0, 0, 0.10)
  lensGroup.addChildNode(outerCollarNode)

  // Edition-accented metallic/glossy lens trim ring
  let trimRing = SCNTorus(ringRadius: 0.72, pipeRadius: 0.065)
  trimRing.ringSegmentCount = 64
  trimRing.pipeSegmentCount = 24
  trimRing.materials = [
    pbrMaterial(
      color: nsColor(style.lensRingHex),
      roughness: 0.18,
      metalness: style == .blackRainbow || style == .secretClear ? 0.82 : 0.45
    )
  ]
  let trimRingNode = SCNNode(geometry: trimRing)
  trimRingNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  trimRingNode.position = SCNVector3(0, 0, 0.22)
  lensGroup.addChildNode(trimRingNode)

  // Inner stepped dark matte barrel
  let innerBarrel = SCNCylinder(radius: 0.60, height: 0.28)
  innerBarrel.radialSegmentCount = 64
  innerBarrel.materials = [pbrMaterial(color: nsColor("#111317"), roughness: 0.26, metalness: 0.22)]
  let innerBarrelNode = SCNNode(geometry: innerBarrel)
  innerBarrelNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  innerBarrelNode.position = SCNVector3(0, 0, 0.16)
  lensGroup.addChildNode(innerBarrelNode)

  // Chrome micro-aperture ring inside barrel
  let microRing = SCNTorus(ringRadius: 0.42, pipeRadius: 0.025)
  microRing.ringSegmentCount = 48
  microRing.materials = [pbrMaterial(color: nsColor("#C8CFD9"), roughness: 0.16, metalness: 0.92)]
  let microRingNode = SCNNode(geometry: microRing)
  microRingNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  microRingNode.position = SCNVector3(0, 0, 0.295)
  lensGroup.addChildNode(microRingNode)

  // Deep obsidian optic cavity
  let cavity = SCNCylinder(radius: 0.39, height: 0.04)
  cavity.radialSegmentCount = 48
  cavity.materials = [pbrMaterial(color: nsColor("#06080D"), roughness: 0.06, metalness: 0.35)]
  let cavityNode = SCNNode(geometry: cavity)
  cavityNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  cavityNode.position = SCNVector3(0, 0, 0.295)
  lensGroup.addChildNode(cavityNode)

  // Convex anti-reflective glass lens dome (catches blue-violet & crisp white studio reflections)
  let glassLens = SCNSphere(radius: 0.36)
  glassLens.segmentCount = 48
  let glassMat = pbrMaterial(color: nsColor("#12223C"), roughness: 0.03, metalness: 0.25, transparency: 0.72)
  glassMat.clearCoat.contents = 1.0
  glassMat.clearCoatRoughness.contents = 0.02
  glassLens.materials = [glassMat]
  let glassLensNode = SCNNode(geometry: glassLens)
  glassLensNode.scale = SCNVector3(1.0, 1.0, 0.28)
  glassLensNode.position = SCNVector3(0, 0, 0.29)
  lensGroup.addChildNode(glassLensNode)

  root.addChildNode(lensGroup)

  // 5. Optical Viewfinder Window (upper-left front)
  let vfFrame = SCNBox(width: 0.86, height: 0.56, length: 0.10, chamferRadius: 0.05)
  vfFrame.materials = [pbrMaterial(color: nsColor("#1B1D22"), roughness: 0.32, metalness: 0.20)]
  let vfFrameNode = SCNNode(geometry: vfFrame)
  vfFrameNode.position = SCNVector3(-1.86, 0.62, frontZ - 0.01)
  vfFrameNode.renderingOrder = 30
  root.addChildNode(vfFrameNode)

  let vfGlass = SCNBox(width: 0.68, height: 0.40, length: 0.06, chamferRadius: 0.03)
  let vfGlassMat = pbrMaterial(color: nsColor("#232B3A"), roughness: 0.05, metalness: 0.30, transparency: 0.86)
  vfGlassMat.clearCoat.contents = 1.0
  vfGlassMat.clearCoatRoughness.contents = 0.03
  vfGlass.materials = [vfGlassMat]
  let vfGlassNode = SCNNode(geometry: vfGlass)
  vfGlassNode.position = SCNVector3(-1.86, 0.62, frontZ + 0.03)
  vfGlassNode.renderingOrder = 31
  root.addChildNode(vfGlassNode)

  // 6. Built-in LED Flash Window (upper-right front)
  let flashBezel = SCNBox(width: 0.80, height: 0.44, length: 0.10, chamferRadius: 0.05)
  flashBezel.materials = [pbrMaterial(color: nsColor("#252830"), roughness: 0.30, metalness: 0.25)]
  let flashBezelNode = SCNNode(geometry: flashBezel)
  flashBezelNode.position = SCNVector3(1.86, 0.62, frontZ - 0.01)
  flashBezelNode.renderingOrder = 30
  root.addChildNode(flashBezelNode)

  let flashLens = SCNBox(width: 0.66, height: 0.32, length: 0.06, chamferRadius: 0.03)
  let flashMat = SCNMaterial()
  flashMat.lightingModel = .physicallyBased
  flashMat.diffuse.contents = makeFlashDiffuserTexture()
  flashMat.roughness.contents = 0.12
  flashMat.metalness.contents = 0.15
  flashMat.clearCoat.contents = 0.9
  flashMat.clearCoatRoughness.contents = 0.06
  flashLens.materials = [flashMat]
  let flashLensNode = SCNNode(geometry: flashLens)
  flashLensNode.position = SCNVector3(1.86, 0.62, frontZ + 0.03)
  flashLensNode.renderingOrder = 31
  root.addChildNode(flashLensNode)

  // Tiny status LED / microphone dot
  let micDot = SCNCylinder(radius: 0.065, height: 0.05)
  micDot.materials = [pbrMaterial(color: nsColor("#14161A"), roughness: 0.40)]
  let micDotNode = SCNNode(geometry: micDot)
  micDotNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  micDotNode.position = SCNVector3(-0.96, 0.62, frontZ + 0.01)
  micDotNode.renderingOrder = 30
  root.addChildNode(micDotNode)

  // 7. Top Controls (Shutter Button + Collar + Mode Button)
  let topY = Float(bodyH / 2.0)

  let shutterCollar = SCNCylinder(radius: 0.44, height: 0.08)
  shutterCollar.radialSegmentCount = 48
  shutterCollar.materials = [pbrMaterial(color: nsColor("#24272E"), roughness: 0.32, metalness: 0.30)]
  let shutterCollarNode = SCNNode(geometry: shutterCollar)
  shutterCollarNode.position = SCNVector3(1.66, topY + 0.02, 0.06)
  shutterCollarNode.renderingOrder = 30
  root.addChildNode(shutterCollarNode)

  let shutterBtn = SCNCylinder(radius: 0.34, height: 0.22)
  shutterBtn.radialSegmentCount = 48
  shutterBtn.materials = [
    pbrMaterial(
      color: nsColor(style.shutterHex),
      roughness: isClear ? 0.12 : 0.24,
      metalness: 0.05,
      transparency: isClear ? 0.65 : 1.0
    )
  ]
  let shutterBtnNode = SCNNode(geometry: shutterBtn)
  shutterBtnNode.position = SCNVector3(1.66, topY + 0.10, 0.06)
  shutterBtnNode.renderingOrder = 31
  root.addChildNode(shutterBtnNode)

  // Secondary power/mode micro-button on top-left
  let powerBtn = SCNCylinder(radius: 0.18, height: 0.10)
  powerBtn.radialSegmentCount = 32
  powerBtn.materials = [pbrMaterial(color: nsColor("#2B2E36"), roughness: 0.32, metalness: 0.25)]
  let powerBtnNode = SCNNode(geometry: powerBtn)
  powerBtnNode.position = SCNVector3(-0.92, topY + 0.03, 0.08)
  powerBtnNode.renderingOrder = 30
  root.addChildNode(powerBtnNode)

  // 8. Left-Side Keychain Eyelet + Brushed Steel Split Ring (signature Charmera silhouette!)
  let leftX = Float(-bodyW / 2.0)
  let steelMat = pbrMaterial(color: nsColor("#D8DEE6"), roughness: 0.18, metalness: 0.94)

  // Molded body lug
  let lug = SCNTorus(ringRadius: 0.24, pipeRadius: 0.075)
  lug.ringSegmentCount = 36
  lug.materials = [steelMat]
  let lugNode = SCNNode(geometry: lug)
  lugNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  lugNode.position = SCNVector3(leftX - 0.10, 0.56, 0.0)
  lugNode.renderingOrder = 30
  root.addChildNode(lugNode)

  // Connector jump ring
  let jumpRing = SCNTorus(ringRadius: 0.22, pipeRadius: 0.055)
  jumpRing.ringSegmentCount = 36
  jumpRing.materials = [steelMat]
  let jumpRingNode = SCNNode(geometry: jumpRing)
  jumpRingNode.eulerAngles = SCNVector3(0.25, 0.15, Float.pi / 2)
  jumpRingNode.position = SCNVector3(leftX - 0.42, 0.56, 0.0)
  jumpRingNode.renderingOrder = 30
  root.addChildNode(jumpRingNode)

  // Iconic miniature keychain ring hanging cleanly to the left
  let keyRing = SCNTorus(ringRadius: 0.62, pipeRadius: 0.07)
  keyRing.ringSegmentCount = 64
  keyRing.pipeSegmentCount = 24
  keyRing.materials = [steelMat]
  let keyRingNode = SCNNode(geometry: keyRing)
  keyRingNode.eulerAngles = SCNVector3(Float.pi / 2 - 0.22, 0.12, 0.18)
  keyRingNode.position = SCNVector3(leftX - 1.04, 0.46, 0.0)
  keyRingNode.renderingOrder = 30
  root.addChildNode(keyRingNode)

  // 9. Right-Side Hardware Ports (USB-C + microSD slot visible when tilted!)
  let rightX = Float(bodyW / 2.0)
  let usbcRim = SCNBox(width: 0.08, height: 0.20, length: 0.52, chamferRadius: 0.08)
  usbcRim.materials = [pbrMaterial(color: nsColor("#8A92A0"), roughness: 0.25, metalness: 0.85)]
  let usbcRimNode = SCNNode(geometry: usbcRim)
  usbcRimNode.position = SCNVector3(rightX - 0.01, -0.22, 0.0)
  usbcRimNode.renderingOrder = 30
  root.addChildNode(usbcRimNode)

  let usbcHole = SCNBox(width: 0.09, height: 0.12, length: 0.40, chamferRadius: 0.05)
  usbcHole.materials = [pbrMaterial(color: nsColor("#0E1014"), roughness: 0.60)]
  let usbcHoleNode = SCNNode(geometry: usbcHole)
  usbcHoleNode.position = SCNVector3(rightX + 0.005, -0.22, 0.0)
  usbcHoleNode.renderingOrder = 31
  root.addChildNode(usbcHoleNode)

  // MicroSD slot groove above USB-C
  let sdSlot = SCNBox(width: 0.07, height: 0.08, length: 0.68, chamferRadius: 0.02)
  sdSlot.materials = [pbrMaterial(color: nsColor("#1A1C22"), roughness: 0.55)]
  let sdSlotNode = SCNNode(geometry: sdSlot)
  sdSlotNode.position = SCNVector3(rightX - 0.005, 0.32, 0.0)
  sdSlotNode.renderingOrder = 30
  root.addChildNode(sdSlotNode)

  // Center the visual bounding box slightly right to balance the left keychain ring
  root.position = SCNVector3(0.42, 0.06, 0.0)

  return root
}

/// Builds a subtle studio grounding contact shadow plane directly beneath the camera.
func makeContactShadowNode() -> SCNNode {
  let w = 512
  let h = 256
  let cs = CGColorSpace(name: CGColorSpace.sRGB)!
  let ctx = CGContext(
    data: nil,
    width: w,
    height: h,
    bitsPerComponent: 8,
    bytesPerRow: w * 4,
    space: cs,
    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
  )!

  ctx.clear(CGRect(x: 0, y: 0, width: w, height: h))
  let grad = CGGradient(
    colorsSpace: cs,
    colors: [
      cgColor("#1A1A1A", alpha: 0.24),
      cgColor("#1A1A1A", alpha: 0.10),
      cgColor("#1A1A1A", alpha: 0.0),
    ] as CFArray,
    locations: [0.0, 0.52, 1.0]
  )!
  ctx.saveGState()
  ctx.translateBy(x: CGFloat(w) / 2.0, y: CGFloat(h) / 2.0)
  ctx.scaleBy(x: CGFloat(w) * 0.46, y: CGFloat(h) * 0.40)
  ctx.drawRadialGradient(
    grad,
    startCenter: .zero,
    startRadius: 0.0,
    endCenter: .zero,
    endRadius: 1.0,
    options: []
  )
  ctx.restoreGState()

  let shadowPlane = SCNPlane(width: 7.4, height: 3.1)
  let mat = SCNMaterial()
  mat.lightingModel = .constant
  mat.diffuse.contents = ctx.makeImage()!
  mat.writesToDepthBuffer = false
  mat.isDoubleSided = true
  shadowPlane.materials = [mat]

  let node = SCNNode(geometry: shadowPlane)
  node.eulerAngles = SCNVector3(-Float.pi / 2, 0, 0)
  node.position = SCNVector3(0.20, -1.36, -0.05)
  node.renderingOrder = 0
  return node
}

func makeStudioScene(style: EditionStyle) -> (SCNScene, SCNNode) {
  let scene = SCNScene()
  scene.background.contents = NSColor.clear
  scene.lightingEnvironment.contents = makeStudioEnvironmentImage()
  scene.lightingEnvironment.intensity = 0.85

  // Turntable pivot
  let pivot = SCNNode()
  let cameraModel = buildCharmeraNode(style: style)
  pivot.addChildNode(cameraModel)
  scene.rootNode.addChildNode(pivot)

  // Subtle grounded contact shadow beneath camera
  scene.rootNode.addChildNode(makeContactShadowNode())

  // Studio 3-point lighting (balanced exposure so cream/gray/clear shells preserve bevel contrast)
  let keyLight = SCNLight()
  keyLight.type = .directional
  keyLight.intensity = 560
  keyLight.color = nsColor("#FFFDF8")
  let keyNode = SCNNode()
  keyNode.light = keyLight
  keyNode.eulerAngles = SCNVector3(-0.62, 0.48, 0)
  scene.rootNode.addChildNode(keyNode)

  let fillLight = SCNLight()
  fillLight.type = .directional
  fillLight.intensity = 240
  fillLight.color = nsColor("#E8F0FF")
  let fillNode = SCNNode()
  fillNode.light = fillLight
  fillNode.eulerAngles = SCNVector3(-0.22, -0.88, 0)
  scene.rootNode.addChildNode(fillNode)

  let rimLight = SCNLight()
  rimLight.type = .directional
  rimLight.intensity = 380
  rimLight.color = nsColor("#FFFFFF")
  let rimNode = SCNNode()
  rimNode.light = rimLight
  rimNode.eulerAngles = SCNVector3(-0.42, Float.pi - 0.42, 0)
  scene.rootNode.addChildNode(rimNode)

  // Telephoto product-photography camera (65mm equivalent -> clean geometry, minimal distortion)
  let cam = SCNCamera()
  cam.fieldOfView = 24.0
  cam.zNear = 0.5
  cam.zFar = 100.0
  cam.wantsHDR = true
  cam.wantsExposureAdaptation = false
  cam.exposureOffset = -0.25

  let camNode = SCNNode()
  camNode.camera = cam
  camNode.position = SCNVector3(0.0, 1.35, 13.8)
  camNode.look(at: SCNVector3(0.0, -0.04, 0.0))
  scene.rootNode.addChildNode(camNode)

  return (scene, pivot)
}

// MARK: - Offscreen Metal Rendering & WebP Encoding

func downsampleImage(_ src: CGImage, width: Int, height: Int) -> CGImage {
  let cs = CGColorSpace(name: CGColorSpace.sRGB)!
  let ctx = CGContext(
    data: nil,
    width: width,
    height: height,
    bitsPerComponent: 8,
    bytesPerRow: width * 4,
    space: cs,
    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
  )!
  ctx.interpolationQuality = .high
  ctx.clear(CGRect(x: 0, y: 0, width: width, height: height))
  ctx.draw(src, in: CGRect(x: 0, y: 0, width: width, height: height))
  return ctx.makeImage()!
}

func savePng(_ image: CGImage, to url: URL) throws {
  let rep = NSBitmapImageRep(cgImage: image)
  guard let data = rep.representation(using: .png, properties: [:]) else {
    throw NSError(domain: "RenderCharmera", code: 1, userInfo: [NSLocalizedDescriptionKey: "Failed to encode PNG"])
  }
  try data.write(to: url)
}

func encodeWebp(pngUrl: URL, webpUrl: URL, quality: Int) throws {
  let proc = Process()
  proc.executableURL = URL(fileURLWithPath: "/usr/bin/env")
  proc.arguments = [
    "cwebp",
    "-quiet",
    "-q", String(quality),
    "-alpha_q", "96",
    "-m", "6",
    pngUrl.path,
    "-o", webpUrl.path,
  ]
  try proc.run()
  proc.waitUntilExit()
  if proc.terminationStatus != 0 {
    throw NSError(domain: "RenderCharmera", code: Int(proc.terminationStatus), userInfo: [
      NSLocalizedDescriptionKey: "cwebp failed for \(pngUrl.lastPathComponent)"
    ])
  }
}

func renderAngle(
  renderer: SCNRenderer,
  pivot: SCNNode,
  yawDeg: Double,
  pitchDeg: Double,
  renderSize: CGSize,
  outWidth: Int,
  outHeight: Int
) -> CGImage {
  pivot.eulerAngles = SCNVector3(
    Float(pitchDeg * Double.pi / 180.0),
    Float(yawDeg * Double.pi / 180.0),
    0.0
  )
  let nsImg = renderer.snapshot(atTime: 0.0, with: renderSize, antialiasingMode: .multisampling4X)
  guard let cgImg = nsImg.cgImage(forProposedRect: nil, context: nil, hints: nil) else {
    fatalError("Failed to extract CGImage from SceneKit snapshot")
  }
  return downsampleImage(cgImg, width: outWidth, height: outHeight)
}

// MARK: - Main Execution

let config = parseArgs()

guard let metalDevice = MTLCreateSystemDefaultDevice() else {
  fputs("ERROR: No Metal device available for offscreen SceneKit rendering.\n", stderr)
  exit(1)
}

let fm = FileManager.default
try fm.createDirectory(at: config.outputDir, withIntermediateDirectories: true)

let editionsToRender: [EditionStyle] = {
  if let only = config.onlyEdition {
    guard let match = EditionStyle(rawValue: only) else {
      fputs("ERROR: Unknown edition '\(only)'. Valid: \(EditionStyle.allCases.map(\.rawValue).joined(separator: ", "))\n", stderr)
      exit(1)
    }
    return [match]
  }
  return EditionStyle.allCases
}()

let tmpDir = fm.temporaryDirectory.appendingPathComponent("charmera-3d-render-\(UUID().uuidString)")
try fm.createDirectory(at: tmpDir, withIntermediateDirectories: true)
defer { try? fm.removeItem(at: tmpDir) }

var totalBytes: Int64 = 0

for style in editionsToRender {
  let editionDir = config.outputDir.appendingPathComponent(style.rawValue)
  try fm.createDirectory(at: editionDir, withIntermediateDirectories: true)

  let (scene, pivot) = makeStudioScene(style: style)
  let renderer = SCNRenderer(device: metalDevice, options: nil)
  renderer.scene = scene
  renderer.autoenablesDefaultLighting = false

  // Render 17 turntable frames (-32° .. +32° in 4° steps)
  let step = (RenderConfig.maxYawDeg - RenderConfig.minYawDeg) / Double(RenderConfig.frameCount - 1)
  for idx in 0..<RenderConfig.frameCount {
    let yaw = RenderConfig.minYawDeg + Double(idx) * step
    // Slight subtle pitch roll-off at extreme yaw for extra 3D depth
    let subtlePitch = 2.0 + abs(yaw / RenderConfig.maxYawDeg) * 1.5
    let img = renderAngle(
      renderer: renderer,
      pivot: pivot,
      yawDeg: yaw,
      pitchDeg: subtlePitch,
      renderSize: CGSize(width: RenderConfig.heroRenderWidth, height: RenderConfig.heroRenderHeight),
      outWidth: RenderConfig.heroOutWidth,
      outHeight: RenderConfig.heroOutHeight
    )

    let name = String(format: "frame_%02d", idx)
    let pngUrl = tmpDir.appendingPathComponent("\(style.rawValue)_\(name).png")
    let webpUrl = editionDir.appendingPathComponent("\(name).webp")
    try savePng(img, to: pngUrl)
    try encodeWebp(pngUrl: pngUrl, webpUrl: webpUrl, quality: 82)

    if config.keepPreviewPng && idx == RenderConfig.defaultFrameIndex {
      let previewPng = editionDir.appendingPathComponent("preview_center.png")
      try? fm.removeItem(at: previewPng)
      try fm.copyItem(at: pngUrl, to: previewPng)
    }

    let attrs = try fm.attributesOfItem(atPath: webpUrl.path)
    totalBytes += (attrs[.size] as? Int64) ?? 0
  }

  // Render dedicated 3/4 thumbnail preview (+14° yaw)
  let thumbImg = renderAngle(
    renderer: renderer,
    pivot: pivot,
    yawDeg: RenderConfig.thumbYawDeg,
    pitchDeg: 3.0,
    renderSize: CGSize(width: RenderConfig.thumbRenderWidth, height: RenderConfig.thumbRenderHeight),
    outWidth: RenderConfig.thumbOutWidth,
    outHeight: RenderConfig.thumbOutHeight
  )
  let thumbPng = tmpDir.appendingPathComponent("\(style.rawValue)_thumb.png")
  let thumbWebp = editionDir.appendingPathComponent("thumb.webp")
  try savePng(thumbImg, to: thumbPng)
  try encodeWebp(pngUrl: thumbPng, webpUrl: thumbWebp, quality: 88)
  let thumbAttrs = try fm.attributesOfItem(atPath: thumbWebp.path)
  totalBytes += (thumbAttrs[.size] as? Int64) ?? 0

  print("✓ Rendered \(style.rawValue) (\(RenderConfig.frameCount) turntable frames + thumb)")
}

// Write manifest.json when rendering the full set
if config.onlyEdition == nil {
  let manifest: [String: Any] = [
    "version": 1,
    "frameCount": RenderConfig.frameCount,
    "defaultFrameIndex": RenderConfig.defaultFrameIndex,
    "minYawDeg": RenderConfig.minYawDeg,
    "maxYawDeg": RenderConfig.maxYawDeg,
    "thumbYawDeg": RenderConfig.thumbYawDeg,
    "heroWidthPx": RenderConfig.heroOutWidth,
    "heroHeightPx": RenderConfig.heroOutHeight,
    "thumbWidthPx": RenderConfig.thumbOutWidth,
    "thumbHeightPx": RenderConfig.thumbOutHeight,
    "editions": EditionStyle.allCases.map(\.rawValue),
  ]
  let jsonData = try JSONSerialization.data(withJSONObject: manifest, options: [.prettyPrinted, .sortedKeys])
  let manifestUrl = config.outputDir.appendingPathComponent("manifest.json")
  try jsonData.write(to: manifestUrl)
  print("✓ Wrote manifest.json")
}

let totalKb = Double(totalBytes) / 1024.0
print(String(format: "Done! Total WebP asset size: %.1f KB (%.2f MB)", totalKb, totalKb / 1024.0))
