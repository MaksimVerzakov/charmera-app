#!/usr/bin/env swift
//
// Reproducible studio PBR 3D turntable renderer for the 7 Charmera Blind-Box editions.
// Uses macOS SceneKit + Metal + CoreGraphics (zero third-party dependencies) and encodes
// transparent WebP frames via `cwebp` for Android (`apps/android/app/src/main/assets/charmera_3d/`).
//
// Proportions & hardware layout match the real Charmera (58 x 24.5 x 20 mm, no keychain):
// - Crisp chamfered rectangular body with wraparound front/side graphics
// - Compact matte-black multi-stepped lens centered slightly low
// - Recessed dark optical viewfinder at top-right near the edge
// - Small recessed horizontal LED flash capsule at top-left
// - Two low-profile dark charcoal buttons on the left-center of the top face
// - Translucent ribbed polycarbonate shell + internal green PCB for `secretClear`
//
// Usage:
//   swift scripts/render-charmera-turntable.swift [--out <dir>] [--only <editionKey>]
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

  // Strict straight-on front elevation for the top-right header icon (0° yaw, 0° pitch)
  static let frontRenderWidth = 440
  static let frontRenderHeight = 240
  static let frontOutWidth = 220
  static let frontOutHeight = 120
}

func parseArgs() -> RenderConfig {
  var outPath = "apps/android/app/src/main/assets/charmera_3d"
  var only: String? = nil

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
    default:
      break
    }
    i += 1
  }

  let cwd = URL(fileURLWithPath: FileManager.default.currentDirectoryPath)
  let outUrl = outPath.hasPrefix("/")
    ? URL(fileURLWithPath: outPath)
    : cwd.appendingPathComponent(outPath)

  return RenderConfig(outputDir: outUrl, onlyEdition: only)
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
    case .blackRainbow: return "#1E2025"
    case .retroBlue: return "#2558B8"
    case .classicGray: return "#C6CAD1"
    case .creamGeometric: return "#EAE8E0"
    case .secretClear: return "#B6C6D8"
    }
  }

  var bodyRoughness: CGFloat {
    switch self {
    case .secretClear: return 0.08
    case .blackRainbow: return 0.30
    case .classicGray: return 0.34
    case .creamGeometric: return 0.32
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

// MARK: - Drawing Helpers

func makeFlippedContext(width: Int, height: Int) -> CGContext {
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
  ctx.translateBy(x: 0, y: CGFloat(height))
  ctx.scaleBy(x: 1, y: -1)
  return ctx
}

func drawText(
  in ctx: CGContext,
  _ text: String,
  at point: CGPoint,
  size: CGFloat,
  weight: NSFont.Weight = .bold,
  hex: String,
  alpha: CGFloat = 1.0,
  kern: CGFloat = 0.8,
  italic: Bool = false,
  monospaced: Bool = false
) {
  NSGraphicsContext.saveGraphicsState()
  let nsCtx = NSGraphicsContext(cgContext: ctx, flipped: true)
  NSGraphicsContext.current = nsCtx
  let baseFont: NSFont = monospaced
    ? NSFont.monospacedSystemFont(ofSize: size, weight: weight)
    : NSFont.systemFont(ofSize: size, weight: weight)
  let font: NSFont = italic
    ? NSFontManager.shared.convert(baseFont, toHaveTrait: .italicFontMask)
    : baseFont
  let attrs: [NSAttributedString.Key: Any] = [
    .font: font,
    .foregroundColor: nsColor(hex, alpha: alpha),
    .kern: kern,
  ]
  NSAttributedString(string: text, attributes: attrs).draw(at: point)
  NSGraphicsContext.restoreGraphicsState()
}

func drawHeaderWordmark(in ctx: CGContext, x: CGFloat, y: CGFloat, primaryHex: String, secondaryHex: String, size: CGFloat = 34) {
  let primaryFont = NSFont.systemFont(ofSize: size, weight: .black)
  let primaryAttrs: [NSAttributedString.Key: Any] = [
    .font: primaryFont,
    .foregroundColor: nsColor(primaryHex),
    .kern: CGFloat(0.2),
  ]
  let primaryStr = NSAttributedString(string: "Keychain", attributes: primaryAttrs)
  let primaryWidth = primaryStr.size().width

  NSGraphicsContext.saveGraphicsState()
  NSGraphicsContext.current = NSGraphicsContext(cgContext: ctx, flipped: true)
  primaryStr.draw(at: CGPoint(x: x, y: y))
  NSGraphicsContext.restoreGraphicsState()

  drawText(
    in: ctx,
    "Camera",
    at: CGPoint(x: x + primaryWidth + size * 0.28, y: y + 1),
    size: size,
    weight: .semibold,
    hex: secondaryHex,
    kern: 0.3,
    italic: true
  )
}

// MARK: - Studio Environment Map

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

  let gradColors = [
    cgColor("#DEE4ED"),
    cgColor("#B8C0CC"),
    cgColor("#86909E"),
    cgColor("#58616E"),
  ] as CFArray
  let locs: [CGFloat] = [0.0, 0.42, 0.70, 1.0]
  let grad = CGGradient(colorsSpace: cs, colors: gradColors, locations: locs)!
  ctx.drawLinearGradient(
    grad,
    start: CGPoint(x: 0, y: CGFloat(h)),
    end: CGPoint(x: 0, y: 0),
    options: []
  )

  func drawSoftbox(cx: CGFloat, cy: CGFloat, rx: CGFloat, ry: CGFloat, hex: String, peakAlpha: CGFloat) {
    ctx.saveGState()
    let glowColors = [
      cgColor(hex, alpha: peakAlpha),
      cgColor(hex, alpha: peakAlpha * 0.42),
      cgColor(hex, alpha: 0.0),
    ] as CFArray
    let glowLocs: [CGFloat] = [0.0, 0.55, 1.0]
    let g = CGGradient(colorsSpace: cs, colors: glowColors, locations: glowLocs)!
    ctx.translateBy(x: cx, y: cy)
    ctx.scaleBy(x: rx, y: ry)
    ctx.drawRadialGradient(g, startCenter: .zero, startRadius: 0.0, endCenter: .zero, endRadius: 1.0, options: [])
    ctx.restoreGState()
  }

  drawSoftbox(cx: 256, cy: 215, rx: 190, ry: 45, hex: "#FFFFFF", peakAlpha: 0.95)
  drawSoftbox(cx: 120, cy: 165, rx: 85, ry: 55, hex: "#FFFDF6", peakAlpha: 0.85)
  drawSoftbox(cx: 410, cy: 155, rx: 70, ry: 50, hex: "#F4F8FF", peakAlpha: 0.78)
  drawSoftbox(cx: 256, cy: 118, rx: 220, ry: 20, hex: "#FFF5E0", peakAlpha: 0.28)

  return ctx.makeImage()!
}

// MARK: - Edition Front, Side & Top Textures (Trademark-Safe, Faithful to Real Charmera)

/// Front face texture (1160 x 490 matching exact 58 x 24.5 mm ratio)
func makeFrontTexture(for style: EditionStyle) -> CGImage {
  let w = 1160
  let h = 490
  let ctx = makeFlippedContext(width: w, height: h)
  let cs = CGColorSpace(name: CGColorSpace.sRGB)!

  if style == .secretClear {
    ctx.clear(CGRect(x: 0, y: 0, width: w, height: h))
  } else {
    ctx.setFillColor(cgColor(style.bodyBaseHex))
    ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))
  }

  switch style {
  case .fling1987:
    // Top-center subtle red + ink header matching reference placement
    drawHeaderWordmark(in: ctx, x: 278, y: 36, primaryHex: "#D91C22", secondaryHex: "#1A1A1A", size: 34)
    drawText(in: ctx, "MINI DIGITAL CAMERA", at: CGPoint(x: 280, y: 80), size: 17, weight: .bold, hex: "#3A3320", alpha: 0.82, kern: 1.6)

    // Iconic lower 1987 dark-to-sunset framed graphic panel
    let panelRect = CGRect(x: 56, y: 150, width: 1048, height: 294)
    ctx.saveGState()
    let panelPath = CGPath(roundedRect: panelRect, cornerWidth: 16, cornerHeight: 16, transform: nil)
    ctx.addPath(panelPath)
    ctx.clip()

    // Base dark charcoal top of panel
    ctx.setFillColor(cgColor("#1E2028"))
    ctx.fill(panelRect)

    // Retro 1987 horizontal sunset bands across the lower two-thirds of the panel
    let bands: [(CGFloat, CGFloat, String)] = [
      (254, 42, "#2A3E98"),
      (296, 40, "#6E2E8C"),
      (336, 38, "#C9243F"),
      (374, 36, "#E85A24"),
      (410, 36, "#F79E1B"),
    ]
    for (by, bh, hex) in bands {
      ctx.setFillColor(cgColor(hex))
      ctx.fill(CGRect(x: panelRect.minX, y: by, width: panelRect.width, height: bh))
    }

    // Signature left yellow geometric chevron arrow (Fling 1987 homage, trademark-safe)
    ctx.setFillColor(cgColor("#FFB700"))
    ctx.beginPath()
    ctx.move(to: CGPoint(x: 56, y: 150))
    ctx.addLine(to: CGPoint(x: 240, y: 150))
    ctx.addLine(to: CGPoint(x: 112, y: 274))
    ctx.addLine(to: CGPoint(x: 256, y: 444))
    ctx.addLine(to: CGPoint(x: 56, y: 444))
    ctx.closePath()
    ctx.fillPath()

    // Inner dark cutout triangle on left edge for sharp double-chevron look
    ctx.setFillColor(cgColor("#1E2028"))
    ctx.beginPath()
    ctx.move(to: CGPoint(x: 56, y: 166))
    ctx.addLine(to: CGPoint(x: 174, y: 166))
    ctx.addLine(to: CGPoint(x: 76, y: 274))
    ctx.addLine(to: CGPoint(x: 192, y: 428))
    ctx.addLine(to: CGPoint(x: 56, y: 428))
    ctx.closePath()
    ctx.fillPath()

    // Inner sunset stripes inside left dark triangle
    ctx.saveGState()
    ctx.beginPath()
    ctx.move(to: CGPoint(x: 56, y: 166))
    ctx.addLine(to: CGPoint(x: 174, y: 166))
    ctx.addLine(to: CGPoint(x: 76, y: 274))
    ctx.addLine(to: CGPoint(x: 192, y: 428))
    ctx.addLine(to: CGPoint(x: 56, y: 428))
    ctx.closePath()
    ctx.clip()
    for (by, bh, hex) in bands {
      ctx.setFillColor(cgColor(hex))
      ctx.fill(CGRect(x: 56, y: by, width: 145, height: bh))
    }
    ctx.restoreGState()

    // Bold crisp white 1987 on the right of the dark band (below viewfinder)
    drawText(in: ctx, "1987", at: CGPoint(x: 770, y: 168), size: 96, weight: .bold, hex: "#FFFFFF", kern: -2.0)

    ctx.restoreGState()

    // Crisp black outline around the panel
    ctx.setStrokeColor(cgColor("#1A1A1A"))
    ctx.setLineWidth(5)
    ctx.addPath(panelPath)
    ctx.strokePath()

  case .retroBlue:
    // Rich cobalt top half -> crisp white horizontal divider -> cyan lower band -> crisp white bottom bar
    ctx.setFillColor(cgColor("#FFFFFF"))
    ctx.fill(CGRect(x: 0, y: 184, width: w, height: 18))

    ctx.setFillColor(cgColor("#2BA3CE"))
    ctx.fill(CGRect(x: 0, y: 202, width: w, height: 222))

    ctx.setFillColor(cgColor("#FFFFFF"))
    ctx.fill(CGRect(x: 0, y: 424, width: w, height: 24))

    // Bold yellow Camera label on upper-left of teal band
    drawText(in: ctx, "Camera", at: CGPoint(x: 52, y: 214), size: 48, weight: .black, hex: "#FFE033", kern: 0.4)

    // Subtle tonal embossed retro graphic text on left cyan area
    drawText(in: ctx, "Keychain", at: CGPoint(x: 52, y: 294), size: 70, weight: .black, hex: "#50BFE2", alpha: 0.92, kern: -1.5)
    ctx.setStrokeColor(cgColor("#1B7FA6", alpha: 0.65))
    ctx.setLineWidth(3)
    ctx.stroke(CGRect(x: 50, y: 382, width: 320, height: 4))

    // Crisp yellow 1987 on lower-right
    drawText(in: ctx, "1987", at: CGPoint(x: 840, y: 304), size: 78, weight: .black, hex: "#FFE033", kern: -1.5)
    drawText(in: ctx, "MINI DIGITAL CAMERA", at: CGPoint(x: 780, y: 392), size: 17, weight: .bold, hex: "#FFFFFF", alpha: 0.92, kern: 0.9)

  case .classicGray:
    // Clean metallic light gray upper half with centered red + ink Keychain Camera wordmark
    drawHeaderWordmark(in: ctx, x: 304, y: 66, primaryHex: "#D91C22", secondaryHex: "#2B2E36", size: 38)

    // Iconic lower full-width retro 4-color stripe ribbon framed by dark charcoal borders
    ctx.setFillColor(cgColor("#2A2D34"))
    ctx.fill(CGRect(x: 0, y: 220, width: w, height: 20))

    let ribbon: [(CGFloat, CGFloat, String)] = [
      (240, 38, "#8A2B8F"), // deep violet-magenta
      (278, 38, "#E3226A"), // vibrant magenta-pink
      (316, 38, "#F26522"), // retro orange
      (354, 38, "#FFB700"), // warm Kodak amber yellow
    ]
    for (ry, rh, hex) in ribbon {
      ctx.setFillColor(cgColor(hex))
      ctx.fill(CGRect(x: 0, y: ry, width: CGFloat(w), height: rh))
    }

    ctx.setFillColor(cgColor("#2A2D34"))
    ctx.fill(CGRect(x: 0, y: 392, width: w, height: 22))

  case .creamGeometric:
    // Clean alabaster cream with iconic Mondrian/Bauhaus color blocks matching reference photo!
    drawHeaderWordmark(in: ctx, x: 286, y: 50, primaryHex: "#D91C22", secondaryHex: "#24262C", size: 34)

    // Left framed collage box (x: 42..410, y: 120..448)
    let boxX: CGFloat = 44
    let boxY: CGFloat = 114
    let boxW: CGFloat = 352
    let boxH: CGFloat = 328

    // Top-left red starburst square
    let sunRect = CGRect(x: boxX, y: boxY, width: 172, height: 196)
    ctx.setFillColor(cgColor("#E3242B"))
    ctx.fill(sunRect)

    // Crisp white 12-point retro starburst inside red square
    let scx = sunRect.midX
    let scy = sunRect.midY + 12
    ctx.setFillColor(cgColor("#FFFFFF"))
    ctx.beginPath()
    for i in 0..<24 {
      let angle = CGFloat(i) * .pi / 12.0
      let r: CGFloat = (i % 2 == 0) ? 62 : 24
      let px = scx + cos(angle) * r
      let py = scy + sin(angle) * r
      if i == 0 { ctx.move(to: CGPoint(x: px, y: py)) } else { ctx.addLine(to: CGPoint(x: px, y: py)) }
    }
    ctx.closePath()
    ctx.fillPath()
    ctx.setFillColor(cgColor("#E3242B"))
    ctx.fillEllipse(in: CGRect(x: scx - 16, y: scy - 16, width: 32, height: 32))

    // Top-right cobalt blue block
    ctx.setFillColor(cgColor("#1E52A8"))
    ctx.fill(CGRect(x: boxX + 172, y: boxY, width: boxW - 172, height: 196))

    // Bottom golden yellow bar
    ctx.setFillColor(cgColor("#F7C61E"))
    ctx.fill(CGRect(x: boxX, y: boxY + 196, width: boxW, height: boxH - 196))

    // Crisp black ink grid lines framing left collage
    ctx.setStrokeColor(cgColor("#1E2025"))
    ctx.setLineWidth(4)
    ctx.stroke(CGRect(x: boxX, y: boxY, width: boxW, height: boxH))
    ctx.beginPath()
    ctx.move(to: CGPoint(x: boxX + 172, y: boxY))
    ctx.addLine(to: CGPoint(x: boxX + 172, y: boxY + 196))
    ctx.move(to: CGPoint(x: boxX, y: boxY + 196))
    ctx.addLine(to: CGPoint(x: boxX + boxW, y: boxY + 196))
    ctx.strokePath()

    // Small yellow outlined triangle upper-left of lens
    ctx.setFillColor(cgColor("#F7C61E"))
    ctx.setStrokeColor(cgColor("#1E2025"))
    ctx.setLineWidth(4)
    ctx.beginPath()
    ctx.move(to: CGPoint(x: 428, y: 204))
    ctx.addLine(to: CGPoint(x: 492, y: 214))
    ctx.addLine(to: CGPoint(x: 468, y: 152))
    ctx.closePath()
    ctx.drawPath(using: .fillStroke)

    // Upper-right angled golden yellow trapezoid surrounding viewfinder zone
    ctx.setFillColor(cgColor("#F7C61E"))
    ctx.beginPath()
    ctx.move(to: CGPoint(x: 785, y: 42))
    ctx.addLine(to: CGPoint(x: 1112, y: 42))
    ctx.addLine(to: CGPoint(x: 1112, y: 224))
    ctx.addLine(to: CGPoint(x: 760, y: 190))
    ctx.closePath()
    ctx.drawPath(using: .fillStroke)

    // Lower-center-right cobalt blue circle (tucked beside lens)
    ctx.setFillColor(cgColor("#1E52A8"))
    ctx.fillEllipse(in: CGRect(x: 690, y: 288, width: 156, height: 156))
    ctx.strokeEllipse(in: CGRect(x: 690, y: 288, width: 156, height: 156))

    // Small yellow outlined circle between lens and red badge
    ctx.setFillColor(cgColor("#F7C61E"))
    ctx.fillEllipse(in: CGRect(x: 788, y: 214, width: 64, height: 64))
    ctx.strokeEllipse(in: CGRect(x: 788, y: 214, width: 64, height: 64))

    // Bold crimson red circular badge on bottom-right with minimalist white geometric aperture square
    let redBadge = CGRect(x: 866, y: 238, width: 216, height: 216)
    ctx.setFillColor(cgColor("#E3242B"))
    ctx.fillEllipse(in: redBadge)
    ctx.strokeEllipse(in: redBadge)

    // Minimal geometric white camera emblem inside red circle (trademark-safe)
    ctx.setFillColor(cgColor("#FFFFFF"))
    let emblem = CGPath(roundedRect: CGRect(x: 932, y: 304, width: 84, height: 84), cornerWidth: 16, cornerHeight: 16, transform: nil)
    ctx.addPath(emblem)
    ctx.fillPath()
    ctx.setFillColor(cgColor("#E3242B"))
    ctx.fillEllipse(in: CGRect(x: 952, y: 324, width: 44, height: 44))

  case .redWordmark:
    // Crisp white header near top
    drawHeaderWordmark(in: ctx, x: 300, y: 54, primaryHex: "#FFFFFF", secondaryHex: "#FFFFFF", size: 36)

    // Signature left retro white horizontal stripe stack (matching photo 2)
    ctx.setFillColor(cgColor("#FFFFFF"))
    for i in 0..<8 {
      ctx.fill(CGRect(x: 56, y: 176 + CGFloat(i) * 32, width: 118, height: 16))
    }

    // Bold oversized crisp white "Keychain" display lettering spanning across the lower band behind the black lens
    drawText(in: ctx, "Keychain", at: CGPoint(x: 194, y: 196), size: 192, weight: .black, hex: "#FFFFFF", kern: -9.0)

  case .blackRainbow:
    // Subtle dark starry space background on left half
    ctx.setFillColor(cgColor("#181A20"))
    ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))

    // Luminous diagonal rainbow prism flare sweeping behind/right of lens into cobalt-blue corner!
    ctx.saveGState()
    let prismColors = [
      cgColor("#181A20", alpha: 0.0),
      cgColor("#D92652", alpha: 0.88),
      cgColor("#F26C22", alpha: 0.92),
      cgColor("#FFD11A", alpha: 0.96),
      cgColor("#2BC46C", alpha: 0.92),
      cgColor("#23A9E8", alpha: 0.94),
      cgColor("#2358C8", alpha: 0.95),
      cgColor("#1A357A", alpha: 0.92),
    ] as CFArray
    let prismLocs: [CGFloat] = [0.0, 0.24, 0.36, 0.48, 0.60, 0.72, 0.86, 1.0]
    let prismGrad = CGGradient(colorsSpace: cs, colors: prismColors, locations: prismLocs)!
    ctx.drawLinearGradient(
      prismGrad,
      start: CGPoint(x: 340, y: 160),
      end: CGPoint(x: 1080, y: 470),
      options: [.drawsAfterEndLocation]
    )
    ctx.restoreGState()

    // Glowing frosted-silver/pink celestial orb just behind-left of the lens
    ctx.saveGState()
    let orbRect = CGRect(x: 318, y: 168, width: 256, height: 256)
    ctx.addEllipse(in: orbRect)
    ctx.clip()
    let orbGrad = CGGradient(
      colorsSpace: cs,
      colors: [cgColor("#F5EBF0"), cgColor("#D69BB2"), cgColor("#7B5D72"), cgColor("#2C2434")] as CFArray,
      locations: [0.0, 0.38, 0.74, 1.0]
    )!
    ctx.drawRadialGradient(
      orbGrad,
      startCenter: CGPoint(x: orbRect.minX + 74, y: orbRect.minY + 74),
      startRadius: 0,
      endCenter: CGPoint(x: orbRect.midX, y: orbRect.midY),
      endRadius: 150,
      options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
    )
    ctx.restoreGState()

    // Crisp 4-point retro star flare on orb edge & subtle starfield specks on left
    func drawSparkle(cx: CGFloat, cy: CGFloat, r: CGFloat) {
      ctx.setFillColor(cgColor("#FFFFFF", alpha: 0.92))
      ctx.beginPath()
      ctx.move(to: CGPoint(x: cx, y: cy - r))
      ctx.addLine(to: CGPoint(x: cx + r * 0.16, y: cy - r * 0.16))
      ctx.addLine(to: CGPoint(x: cx + r, y: cy))
      ctx.addLine(to: CGPoint(x: cx + r * 0.16, y: cy + r * 0.16))
      ctx.addLine(to: CGPoint(x: cx, y: cy + r))
      ctx.addLine(to: CGPoint(x: cx - r * 0.16, y: cy + r * 0.16))
      ctx.addLine(to: CGPoint(x: cx - r, y: cy))
      ctx.addLine(to: CGPoint(x: cx - r * 0.16, y: cy - r * 0.16))
      ctx.closePath()
      ctx.fillPath()
    }
    drawSparkle(cx: 454, cy: 320, r: 42)
    drawSparkle(cx: 604, cy: 168, r: 28)

    let stars: [(CGFloat, CGFloat, CGFloat)] = [
      (92, 198, 4), (144, 274, 3), (218, 224, 5), (254, 344, 4), (132, 392, 3),
      (84, 316, 3), (288, 174, 4), (202, 418, 4), (312, 434, 3), (176, 162, 3),
    ]
    ctx.setFillColor(cgColor("#FFFFFF", alpha: 0.72))
    for (sx, sy, sr) in stars {
      ctx.fillEllipse(in: CGRect(x: sx, y: sy, width: sr, height: sr))
    }

    // Crisp header in red + white
    drawHeaderWordmark(in: ctx, x: 288, y: 54, primaryHex: "#E3242B", secondaryHex: "#FFFFFF", size: 34)

  case .secretClear:
    // Horizontal molded polycarbonate grip ribs along the lower front (iconic detail in photo 2!)
    for i in 0..<6 {
      let ry = CGFloat(358 + i * 18)
      ctx.setFillColor(cgColor("#FFFFFF", alpha: 0.28))
      ctx.fill(CGRect(x: 24, y: ry, width: CGFloat(w - 48), height: 4))
      ctx.setFillColor(cgColor("#6B7D92", alpha: 0.22))
      ctx.fill(CGRect(x: 24, y: ry + 4, width: CGFloat(w - 48), height: 3))
    }

    // Subtle molded inner bezel outline
    ctx.setStrokeColor(cgColor("#7D8FA6", alpha: 0.35))
    ctx.setLineWidth(5)
    let border = CGPath(roundedRect: CGRect(x: 16, y: 16, width: CGFloat(w - 32), height: CGFloat(h - 32)), cornerWidth: 18, cornerHeight: 18, transform: nil)
    ctx.addPath(border)
    ctx.strokePath()

    // Crisp red + charcoal wordmark printed on the clear acrylic front
    drawHeaderWordmark(in: ctx, x: 294, y: 58, primaryHex: "#D91C22", secondaryHex: "#2F3946", size: 36)
  }

  return ctx.makeImage()!
}

/// Side wraparound texture (400 x 490 matching 20 x 24.5 mm ratio) so angled views look authentic!
func makeSideTexture(for style: EditionStyle, isRightSide: Bool) -> CGImage {
  let w = 400
  let h = 490
  let ctx = makeFlippedContext(width: w, height: h)

  if style == .secretClear {
    ctx.clear(CGRect(x: 0, y: 0, width: w, height: h))
    ctx.setStrokeColor(cgColor("#7D8FA6", alpha: 0.32))
    ctx.setLineWidth(5)
    ctx.stroke(CGRect(x: 12, y: 12, width: CGFloat(w - 24), height: CGFloat(h - 24)))
    return ctx.makeImage()!
  }

  ctx.setFillColor(cgColor(style.bodyBaseHex))
  ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))

  switch style {
  case .fling1987:
    let rect = CGRect(x: 34, y: 150, width: w - 68, height: 294)
    ctx.setFillColor(cgColor("#1E2028"))
    ctx.fill(rect)
    let bands: [(CGFloat, CGFloat, String)] = [
      (254, 42, "#2A3E98"),
      (296, 40, "#6E2E8C"),
      (336, 38, "#C9243F"),
      (374, 36, "#E85A24"),
      (410, 36, "#F79E1B"),
    ]
    for (by, bh, hex) in bands {
      ctx.setFillColor(cgColor(hex))
      ctx.fill(CGRect(x: rect.minX, y: by, width: rect.width, height: bh))
    }
    ctx.setStrokeColor(cgColor("#1A1A1A"))
    ctx.setLineWidth(5)
    ctx.stroke(rect)

  case .retroBlue:
    ctx.setFillColor(cgColor("#FFFFFF"))
    ctx.fill(CGRect(x: 0, y: 184, width: w, height: 18))
    ctx.setFillColor(cgColor("#2BA3CE"))
    ctx.fill(CGRect(x: 0, y: 202, width: w, height: 222))
    ctx.setFillColor(cgColor("#FFFFFF"))
    ctx.fill(CGRect(x: 0, y: 424, width: w, height: 24))

  case .classicGray:
    ctx.setFillColor(cgColor("#2A2D34"))
    ctx.fill(CGRect(x: 0, y: 220, width: w, height: 20))
    let ribbon: [(CGFloat, CGFloat, String)] = [
      (240, 38, "#8A2B8F"),
      (278, 38, "#E3226A"),
      (316, 38, "#F26522"),
      (354, 38, "#FFB700"),
    ]
    for (ry, rh, hex) in ribbon {
      ctx.setFillColor(cgColor(hex))
      ctx.fill(CGRect(x: 0, y: ry, width: CGFloat(w), height: rh))
    }
    ctx.setFillColor(cgColor("#2A2D34"))
    ctx.fill(CGRect(x: 0, y: 392, width: w, height: 22))

  case .creamGeometric:
    // Iconic vertical Bauhaus yellow/red framed badge on the side (clear of the USB-C port)
    let badge = CGRect(x: 56, y: 78, width: w - 112, height: 240)
    ctx.setFillColor(cgColor("#F7C61E"))
    ctx.fill(badge)
    ctx.setFillColor(cgColor("#E3242B"))
    ctx.fill(CGRect(x: badge.minX, y: badge.minY, width: badge.width * 0.45, height: badge.height))
    ctx.setFillColor(cgColor("#FFFFFF"))
    let mark = CGPath(roundedRect: CGRect(x: badge.midX - 58, y: badge.midY - 64, width: 116, height: 128), cornerWidth: 18, cornerHeight: 18, transform: nil)
    ctx.addPath(mark)
    ctx.fillPath()
    ctx.setFillColor(cgColor("#1E52A8"))
    ctx.fillEllipse(in: CGRect(x: badge.midX - 30, y: badge.midY - 30, width: 60, height: 60))
    ctx.setStrokeColor(cgColor("#1E2025"))
    ctx.setLineWidth(5)
    ctx.stroke(badge)

  case .redWordmark:
    if isRightSide {
      // Crisp white retro striped badge on right side (matching photo 1!)
      ctx.setFillColor(cgColor("#FFFFFF"))
      for i in 0..<7 {
        ctx.fill(CGRect(x: 84, y: 118 + CGFloat(i) * 28, width: 232, height: 14))
      }
      drawText(in: ctx, "1987", at: CGPoint(x: 112, y: 332), size: 64, weight: .black, hex: "#FFFFFF", kern: 1.0)
    } else {
      ctx.setFillColor(cgColor("#FFFFFF", alpha: 0.90))
      ctx.fill(CGRect(x: 0, y: 386, width: w, height: 12))
    }

  case .blackRainbow:
    ctx.setFillColor(cgColor("#1A1C21"))
    ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))

  case .secretClear:
    break
  }

  return ctx.makeImage()!
}

/// Top face subtle texture with clean molded seam and tiny icons matching reference photo 1
func makeTopTexture(for style: EditionStyle) -> CGImage {
  let w = 1160
  let h = 400
  let ctx = makeFlippedContext(width: w, height: h)

  if style == .secretClear {
    ctx.clear(CGRect(x: 0, y: 0, width: w, height: h))
    return ctx.makeImage()!
  }

  ctx.setFillColor(cgColor(style.bodyBaseHex))
  ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))

  // Subtle molded casing seam line along the back third of top surface
  let seamHex = (style == .blackRainbow || style == .retroBlue || style == .redWordmark) ? "#FFFFFF" : "#1A1A1A"
  ctx.setFillColor(cgColor(seamHex, alpha: 0.10))
  ctx.fill(CGRect(x: 0, y: 112, width: w, height: 5))

  // Subtle tiny printed camera spec mark near right-back edge (matching photo 1)
  let inkHex = (style == .blackRainbow || style == .retroBlue || style == .redWordmark) ? "#FFFFFF" : "#1A1A1A"
  drawText(in: ctx, "35MM · f/2.4", at: CGPoint(x: 780, y: 168), size: 22, weight: .bold, hex: inkHex, alpha: 0.52, kern: 1.8, monospaced: true)

  return ctx.makeImage()!
}

/// Detailed green PCB texture for the Secret Clear edition's internal electronics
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

  // Bright authentic mint-emerald PCB solder mask (matches center camera in photo 2!)
  ctx.setFillColor(cgColor("#1F7A4C"))
  ctx.fill(CGRect(x: 0, y: 0, width: w, height: h))

  // Subtle lighter copper trace bus pattern
  ctx.setStrokeColor(cgColor("#42A872", alpha: 0.85))
  ctx.setLineWidth(3)
  for y in stride(from: 24, to: h - 20, by: 16) {
    ctx.beginPath()
    ctx.move(to: CGPoint(x: 18, y: CGFloat(y)))
    ctx.addLine(to: CGPoint(x: CGFloat(130 + (y % 56)), y: CGFloat(y)))
    ctx.addLine(to: CGPoint(x: CGFloat(158 + (y % 56)), y: CGFloat(y + 12)))
    ctx.addLine(to: CGPoint(x: CGFloat(w - 22), y: CGFloat(y + 12)))
    ctx.strokePath()
  }

  // Gold & silver solder pads + SMD resistors
  ctx.setFillColor(cgColor("#E8C458"))
  let pads: [(CGFloat, CGFloat, CGFloat)] = [
    (44, 52, 12), (44, 84, 12), (44, 116, 12), (44, 194, 14),
    (118, 60, 10), (144, 60, 10), (170, 60, 10),
    (346, 52, 12), (376, 52, 12), (406, 52, 12), (436, 52, 12),
    (360, 198, 14), (398, 198, 14), (436, 198, 14),
  ]
  for (x, y, d) in pads {
    ctx.fillEllipse(in: CGRect(x: x, y: y, width: d, height: d))
    ctx.setFillColor(cgColor("#155936"))
    ctx.fillEllipse(in: CGRect(x: x + d * 0.3, y: y + d * 0.3, width: d * 0.4, height: d * 0.4))
    ctx.setFillColor(cgColor("#E8C458"))
  }

  // White silkscreen outline
  ctx.setStrokeColor(cgColor("#FFFFFF", alpha: 0.55))
  ctx.setLineWidth(2)
  ctx.stroke(CGRect(x: 10, y: 10, width: CGFloat(w - 20), height: CGFloat(h - 20)))

  return ctx.makeImage()!
}

// MARK: - 3D Charmera Scene Construction (58 x 24.5 x 20 mm, NO keychain)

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
    m.transparencyMode = .aOne
    m.writesToDepthBuffer = false
  }
  return m
}

func texturedPbrMaterial(image: CGImage, roughness: CGFloat, isClear: Bool = false) -> SCNMaterial {
  let m = SCNMaterial()
  m.lightingModel = .physicallyBased
  m.diffuse.contents = image
  m.roughness.contents = roughness
  m.metalness.contents = 0.02
  if isClear {
    m.transparencyMode = .aOne
    m.writesToDepthBuffer = false
    m.clearCoat.contents = 1.0
    m.clearCoatRoughness.contents = 0.05
  } else {
    m.clearCoat.contents = 0.24
    m.clearCoatRoughness.contents = 0.22
  }
  return m
}

func buildCharmeraNode(style: EditionStyle) -> SCNNode {
  let root = SCNNode()

  // Exact real-world Charmera dimensions (1 scene unit = 10 mm) with crisp retro bevels
  let bodyW: CGFloat = 5.80
  let bodyH: CGFloat = 2.45
  let bodyD: CGFloat = 2.00
  let chamfer: CGFloat = 0.13 // crisp 1987 Kodak Fling rectangular chamfer (not overly blobby)

  let isClear = (style == .secretClear)
  let frontZ = Float(bodyD / 2.0)
  let topY = Float(bodyH / 2.0)

  // 1. Main Camera Body Shell with seamless 6-face UV mapping [front, right, back, left, top, bottom]
  let bodyGeo = SCNBox(width: bodyW, height: bodyH, length: bodyD, chamferRadius: chamfer)
  bodyGeo.chamferSegmentCount = 8

  if isClear {
    let clearShellMat = SCNMaterial()
    clearShellMat.lightingModel = .physicallyBased
    clearShellMat.diffuse.contents = nsColor("#A5B6CA", alpha: 0.22)
    clearShellMat.roughness.contents = 0.06
    clearShellMat.metalness.contents = 0.10
    clearShellMat.clearCoat.contents = 1.0
    clearShellMat.clearCoatRoughness.contents = 0.04
    clearShellMat.transparency = 0.30
    clearShellMat.transparencyMode = .aOne
    clearShellMat.writesToDepthBuffer = false
    bodyGeo.materials = [clearShellMat]
  } else {
    let frontMat = texturedPbrMaterial(image: makeFrontTexture(for: style), roughness: style.bodyRoughness)
    let rightMat = texturedPbrMaterial(image: makeSideTexture(for: style, isRightSide: true), roughness: style.bodyRoughness)
    let leftMat = texturedPbrMaterial(image: makeSideTexture(for: style, isRightSide: false), roughness: style.bodyRoughness)
    let topMat = texturedPbrMaterial(image: makeTopTexture(for: style), roughness: style.bodyRoughness)
    let solidMat = pbrMaterial(color: nsColor(style.bodyBaseHex), roughness: style.bodyRoughness, metalness: 0.02)
    solidMat.clearCoat.contents = 0.20
    solidMat.clearCoatRoughness.contents = 0.24
    // SCNBox material order: front (+Z), right (+X), back (-Z), left (-X), top (+Y), bottom (-Y)
    bodyGeo.materials = [frontMat, rightMat, solidMat, leftMat, topMat, solidMat]
  }

  let bodyNode = SCNNode(geometry: bodyGeo)
  if isClear {
    bodyNode.renderingOrder = 22
  }
  root.addChildNode(bodyNode)

  // Clear edition: translucent ribbed front print + inner acrylic wall depth + internal 3D PCB electronics
  if isClear {
    // Inner acrylic back-wall refraction hint
    let innerWallGeo = SCNBox(width: bodyW - 0.12, height: bodyH - 0.12, length: bodyD - 0.12, chamferRadius: 0.09)
    let innerWallMat = pbrMaterial(color: nsColor("#7A8FA6", alpha: 0.16), roughness: 0.16, metalness: 0.08, transparency: 0.22)
    innerWallMat.cullMode = .front
    innerWallGeo.materials = [innerWallMat]
    let innerWallNode = SCNNode(geometry: innerWallGeo)
    innerWallNode.renderingOrder = 1
    root.addChildNode(innerWallNode)

    // Front clear ribbed faceplate silkscreen
    let plateGeo = SCNPlane(width: bodyW - 0.20, height: bodyH - 0.20)
    plateGeo.cornerRadius = 0.08
    plateGeo.materials = [texturedPbrMaterial(image: makeFrontTexture(for: .secretClear), roughness: 0.10, isClear: true)]
    let plateNode = SCNNode(geometry: plateGeo)
    plateNode.position = SCNVector3(0, 0, frontZ + 0.006)
    plateNode.renderingOrder = 26
    root.addChildNode(plateNode)

    // Internal electronics stack
    let innerRoot = SCNNode()

    // Upper-middle green PCB (matches photo 2 where upper 70% is green PCB and lower strip is clear/white chassis)
    let pcbGeo = SCNBox(width: 5.20, height: 1.56, length: 0.16, chamferRadius: 0.03)
    let pcbMat = SCNMaterial()
    pcbMat.lightingModel = .physicallyBased
    pcbMat.diffuse.contents = makePcbTexture()
    pcbMat.roughness.contents = 0.36
    pcbMat.metalness.contents = 0.18
    pcbGeo.materials = [pcbMat]
    let pcbNode = SCNNode(geometry: pcbGeo)
    pcbNode.position = SCNVector3(0.0, 0.20, 0.24)
    pcbNode.renderingOrder = 6
    innerRoot.addChildNode(pcbNode)

    // Lower pale frosted internal battery/chassis cradle (matching white/clear lower strip in photo 2)
    let cradleGeo = SCNBox(width: 5.20, height: 0.56, length: 1.25, chamferRadius: 0.05)
    cradleGeo.materials = [pbrMaterial(color: nsColor("#D8DEE6"), roughness: 0.38, metalness: 0.08)]
    let cradleNode = SCNNode(geometry: cradleGeo)
    cradleNode.position = SCNVector3(0.0, -0.78, -0.04)
    cradleNode.renderingOrder = 5
    innerRoot.addChildNode(cradleNode)

    // Main black CMOS / SoC IC package on left
    let chipGeo = SCNBox(width: 1.02, height: 0.84, length: 0.20, chamferRadius: 0.03)
    chipGeo.materials = [pbrMaterial(color: nsColor("#1A1D24"), roughness: 0.34, metalness: 0.15)]
    let chipNode = SCNNode(geometry: chipGeo)
    chipNode.position = SCNVector3(-1.52, -0.02, 0.40)
    chipNode.renderingOrder = 7
    innerRoot.addChildNode(chipNode)

    // Silver brushed microSD cage on right
    let sdGeo = SCNBox(width: 1.04, height: 0.82, length: 0.22, chamferRadius: 0.03)
    sdGeo.materials = [pbrMaterial(color: nsColor("#CFD6E0"), roughness: 0.26, metalness: 0.85)]
    let sdNode = SCNNode(geometry: sdGeo)
    sdNode.position = SCNVector3(1.74, -0.14, 0.40)
    sdNode.renderingOrder = 7
    innerRoot.addChildNode(sdNode)

    // Two iconic molded circular screw/alignment rings flanking the lens (visible in photo 2!)
    let bossMat = pbrMaterial(color: nsColor("#8A96A6"), roughness: 0.25, metalness: 0.55)
    for bx: Float in [-0.74, 0.90] {
      let boss = SCNTorus(ringRadius: 0.15, pipeRadius: 0.04)
      boss.materials = [bossMat]
      let bossNode = SCNNode(geometry: boss)
      bossNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
      bossNode.position = SCNVector3(bx, -0.22, 0.54)
      bossNode.renderingOrder = 8
      innerRoot.addChildNode(bossNode)
    }

    // Gold/copper capacitor & silver battery behind PCB
    let capGeo = SCNCylinder(radius: 0.18, height: 0.38)
    capGeo.materials = [pbrMaterial(color: nsColor("#DF9E34"), roughness: 0.22, metalness: 0.88)]
    let capNode = SCNNode(geometry: capGeo)
    capNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
    capNode.position = SCNVector3(-0.62, 0.62, 0.44)
    capNode.renderingOrder = 7
    innerRoot.addChildNode(capNode)

    let batGeo = SCNBox(width: 3.10, height: 1.38, length: 0.52, chamferRadius: 0.06)
    batGeo.materials = [pbrMaterial(color: nsColor("#AEB8C6"), roughness: 0.28, metalness: 0.72)]
    let batNode = SCNNode(geometry: batGeo)
    batNode.position = SCNVector3(-0.20, 0.10, -0.32)
    batNode.renderingOrder = 4
    innerRoot.addChildNode(batNode)

    root.addChildNode(innerRoot)
  }

  // 2. Compact Matte-Black Multi-Stepped Lens (smaller, centered low — exact match to photos!)
  let lensGroup = SCNNode()
  lensGroup.position = SCNVector3(0.08, -0.22, frontZ)
  lensGroup.renderingOrder = 30

  // Outer compact stepped matte charcoal bezel (r = 0.56 vs old oversized 0.82!)
  let outerCollar = SCNCylinder(radius: 0.56, height: 0.16)
  outerCollar.radialSegmentCount = 64
  outerCollar.materials = [pbrMaterial(color: nsColor("#23262C"), roughness: 0.34, metalness: 0.14)]
  let outerCollarNode = SCNNode(geometry: outerCollar)
  outerCollarNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  outerCollarNode.position = SCNVector3(0, 0, 0.06)
  lensGroup.addChildNode(outerCollarNode)

  // Conical tapered matte-black inner ring (authentic Charmera chamfered cone barrel!)
  let coneBarrel = SCNCone(topRadius: 0.40, bottomRadius: 0.52, height: 0.16)
  coneBarrel.radialSegmentCount = 64
  coneBarrel.materials = [pbrMaterial(color: nsColor("#1A1C21"), roughness: 0.28, metalness: 0.18)]
  let coneBarrelNode = SCNNode(geometry: coneBarrel)
  coneBarrelNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  coneBarrelNode.position = SCNVector3(0, 0, 0.14)
  lensGroup.addChildNode(coneBarrelNode)

  // Subtle recessed dark-gunmetal inner aperture bezel ring
  let apertureRing = SCNTorus(ringRadius: 0.31, pipeRadius: 0.032)
  apertureRing.ringSegmentCount = 48
  apertureRing.materials = [pbrMaterial(color: nsColor("#32363F"), roughness: 0.26, metalness: 0.45)]
  let apertureRingNode = SCNNode(geometry: apertureRing)
  apertureRingNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  apertureRingNode.position = SCNVector3(0, 0, 0.21)
  lensGroup.addChildNode(apertureRingNode)

  // Deep obsidian pinhole optic well
  let opticWell = SCNCylinder(radius: 0.26, height: 0.04)
  opticWell.radialSegmentCount = 48
  opticWell.materials = [pbrMaterial(color: nsColor("#06080C"), roughness: 0.08, metalness: 0.30)]
  let opticWellNode = SCNNode(geometry: opticWell)
  opticWellNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  opticWellNode.position = SCNVector3(0, 0, 0.205)
  lensGroup.addChildNode(opticWellNode)

  // Tiny glossy dark-blue coated micro glass element in center
  let microLens = SCNSphere(radius: 0.18)
  microLens.segmentCount = 36
  let glassMat = pbrMaterial(color: nsColor("#122440"), roughness: 0.03, metalness: 0.22, transparency: 0.78)
  glassMat.clearCoat.contents = 1.0
  glassMat.clearCoatRoughness.contents = 0.02
  microLens.materials = [glassMat]
  let microLensNode = SCNNode(geometry: microLens)
  microLensNode.scale = SCNVector3(1.0, 1.0, 0.30)
  microLensNode.position = SCNVector3(0, 0, 0.20)
  lensGroup.addChildNode(microLensNode)

  root.addChildNode(lensGroup)

  // 3. Optical Viewfinder — TOP-RIGHT, CLOSE TO RIGHT EDGE (dark smoky recessed tunnel matching photo 1!)
  let vfX: Float = 2.20
  let vfY: Float = 0.66
  let vfW: CGFloat = 0.82
  let vfH: CGFloat = 0.56

  // Outer thin flush dark frame
  let vfBezel = SCNBox(width: vfW, height: vfH, length: 0.05, chamferRadius: 0.02)
  vfBezel.materials = [pbrMaterial(color: nsColor("#181A1F"), roughness: 0.36, metalness: 0.14)]
  let vfBezelNode = SCNNode(geometry: vfBezel)
  vfBezelNode.position = SCNVector3(vfX, vfY, frontZ - 0.012)
  vfBezelNode.renderingOrder = 30
  root.addChildNode(vfBezelNode)

  // Deep matte-black optical aperture interior
  let vfInterior = SCNBox(width: vfW - 0.12, height: vfH - 0.12, length: 0.04, chamferRadius: 0.015)
  vfInterior.materials = [pbrMaterial(color: nsColor("#0B0D11"), roughness: 0.42, metalness: 0.10)]
  let vfInteriorNode = SCNNode(geometry: vfInterior)
  vfInteriorNode.position = SCNVector3(vfX, vfY, frontZ - 0.002)
  vfInteriorNode.renderingOrder = 31
  root.addChildNode(vfInteriorNode)

  // Dark smoky optical glass pane inside viewfinder (subtle realistic sheen without looking pale white)
  let vfGlass = SCNPlane(width: vfW - 0.18, height: vfH - 0.18)
  vfGlass.cornerRadius = 0.015
  let vfGlassMat = pbrMaterial(color: nsColor("#1E2530"), roughness: 0.04, metalness: 0.20, transparency: 0.78)
  vfGlassMat.clearCoat.contents = 1.0
  vfGlassMat.clearCoatRoughness.contents = 0.03
  vfGlass.materials = [vfGlassMat]
  let vfGlassNode = SCNNode(geometry: vfGlass)
  vfGlassNode.position = SCNVector3(vfX, vfY, frontZ + 0.020)
  vfGlassNode.renderingOrder = 32
  root.addChildNode(vfGlassNode)

  // 4. Small Horizontal LED Flash Capsule — TOP-LEFT (compact, matching exact scale in photos!)
  let flX: Float = -2.02
  let flY: Float = 0.78
  let flW: CGFloat = 0.62
  let flH: CGFloat = 0.22

  let flashBezel = SCNBox(width: flW, height: flH, length: 0.04, chamferRadius: 0.06)
  flashBezel.materials = [pbrMaterial(color: nsColor("#1A1C21"), roughness: 0.35, metalness: 0.15)]
  let flashBezelNode = SCNNode(geometry: flashBezel)
  flashBezelNode.position = SCNVector3(flX, flY, frontZ - 0.008)
  flashBezelNode.renderingOrder = 30
  root.addChildNode(flashBezelNode)

  // Tiny warm-yellow LED emitter on left side of flash capsule (exact detail visible in photo 2!)
  let flashLed = SCNBox(width: 0.22, height: 0.12, length: 0.03, chamferRadius: 0.03)
  let flashLedMat = pbrMaterial(color: nsColor("#E7DF74"), roughness: 0.14, metalness: 0.10)
  flashLedMat.clearCoat.contents = 0.9
  flashLedMat.clearCoatRoughness.contents = 0.05
  flashLed.materials = [flashLedMat]
  let flashLedNode = SCNNode(geometry: flashLed)
  flashLedNode.position = SCNVector3(flX - 0.08, flY, frontZ + 0.004)
  flashLedNode.renderingOrder = 31
  root.addChildNode(flashLedNode)

  // Tiny dark sensor diode dot next to LED inside flash capsule
  let flashDot = SCNCylinder(radius: 0.048, height: 0.03)
  flashDot.materials = [pbrMaterial(color: nsColor("#0E1014"), roughness: 0.25)]
  let flashDotNode = SCNNode(geometry: flashDot)
  flashDotNode.eulerAngles = SCNVector3(Float.pi / 2, 0, 0)
  flashDotNode.position = SCNVector3(flX + 0.14, flY, frontZ + 0.005)
  flashDotNode.renderingOrder = 31
  root.addChildNode(flashDotNode)

  // 5. Top Controls — LOW-PROFILE MATTE CHARCOAL BUTTONS ON LEFT-CENTER OF TOP FACE (exact match to photo 1!)
  let darkBtnMat = pbrMaterial(color: nsColor("#252830"), roughness: 0.34, metalness: 0.12)
  let darkCollarMat = pbrMaterial(color: nsColor("#16181D"), roughness: 0.42, metalness: 0.15)

  // Primary shutter button (left-of-center, slightly wider oval/round low-profile dark charcoal)
  let shutterWell = SCNCylinder(radius: 0.36, height: 0.04)
  shutterWell.radialSegmentCount = 48
  shutterWell.materials = [darkCollarMat]
  let shutterWellNode = SCNNode(geometry: shutterWell)
  shutterWellNode.position = SCNVector3(-1.18, topY + 0.005, 0.06)
  shutterWellNode.renderingOrder = 30
  root.addChildNode(shutterWellNode)

  let shutterCap = SCNCylinder(radius: 0.31, height: 0.09)
  shutterCap.radialSegmentCount = 48
  shutterCap.materials = [darkBtnMat]
  let shutterCapNode = SCNNode(geometry: shutterCap)
  shutterCapNode.position = SCNVector3(-1.18, topY + 0.042, 0.06)
  shutterCapNode.renderingOrder = 31
  root.addChildNode(shutterCapNode)

  // Secondary mode/power button (just right of shutter, slightly smaller low-profile dark charcoal)
  let powerWell = SCNCylinder(radius: 0.26, height: 0.04)
  powerWell.radialSegmentCount = 40
  powerWell.materials = [darkCollarMat]
  let powerWellNode = SCNNode(geometry: powerWell)
  powerWellNode.position = SCNVector3(-0.16, topY + 0.005, 0.06)
  powerWellNode.renderingOrder = 30
  root.addChildNode(powerWellNode)

  let powerCap = SCNCylinder(radius: 0.22, height: 0.075)
  powerCap.radialSegmentCount = 40
  powerCap.materials = [darkBtnMat]
  let powerCapNode = SCNNode(geometry: powerCap)
  powerCapNode.position = SCNVector3(-0.16, topY + 0.036, 0.06)
  powerCapNode.renderingOrder = 31
  root.addChildNode(powerCapNode)

  // Subtle recessed micro-latch/indicator detail on top-right edge (matching photo 1!)
  let topRightDot = SCNBox(width: 0.28, height: 0.03, length: 0.14, chamferRadius: 0.03)
  topRightDot.materials = [darkCollarMat]
  let topRightDotNode = SCNNode(geometry: topRightDot)
  topRightDotNode.position = SCNVector3(2.04, topY + 0.005, 0.06)
  topRightDotNode.renderingOrder = 30
  root.addChildNode(topRightDotNode)

  // 6. Clean Side Hardware Ports (USB-C + microSD on left/right flanks — NO keychain hole!)
  let rightX = Float(bodyW / 2.0)
  let usbcRim = SCNBox(width: 0.05, height: 0.18, length: 0.48, chamferRadius: 0.06)
  usbcRim.materials = [pbrMaterial(color: nsColor("#8A92A0"), roughness: 0.28, metalness: 0.82)]
  let usbcRimNode = SCNNode(geometry: usbcRim)
  usbcRimNode.position = SCNVector3(rightX - 0.01, -0.26, 0.0)
  usbcRimNode.renderingOrder = 30
  root.addChildNode(usbcRimNode)

  let usbcHole = SCNBox(width: 0.06, height: 0.11, length: 0.36, chamferRadius: 0.04)
  usbcHole.materials = [pbrMaterial(color: nsColor("#0E1014"), roughness: 0.60)]
  let usbcHoleNode = SCNNode(geometry: usbcHole)
  usbcHoleNode.position = SCNVector3(rightX + 0.003, -0.26, 0.0)
  usbcHoleNode.renderingOrder = 31
  root.addChildNode(usbcHoleNode)

  // Perfectly centered symmetrically around origin (no keychain offset needed!)
  root.position = SCNVector3(0.0, 0.04, 0.0)

  return root
}

/// Subtle grounded studio contact shadow plane directly beneath the camera.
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
  ctx.scaleBy(x: CGFloat(w) * 0.46, y: CGFloat(h) * 0.38)
  ctx.drawRadialGradient(grad, startCenter: .zero, startRadius: 0.0, endCenter: .zero, endRadius: 1.0, options: [])
  ctx.restoreGState()

  let shadowPlane = SCNPlane(width: 6.8, height: 2.8)
  let mat = SCNMaterial()
  mat.lightingModel = .constant
  mat.diffuse.contents = ctx.makeImage()!
  mat.writesToDepthBuffer = false
  mat.isDoubleSided = true
  shadowPlane.materials = [mat]

  let node = SCNNode(geometry: shadowPlane)
  node.eulerAngles = SCNVector3(-Float.pi / 2, 0, 0)
  node.position = SCNVector3(0.0, -1.32, -0.04)
  node.renderingOrder = 0
  return node
}

func makeStudioScene(style: EditionStyle, strictFront: Bool = false) -> (SCNScene, SCNNode) {
  let scene = SCNScene()
  scene.background.contents = NSColor.clear
  scene.lightingEnvironment.contents = makeStudioEnvironmentImage()
  scene.lightingEnvironment.intensity = 0.85

  let pivot = SCNNode()
  let cameraModel = buildCharmeraNode(style: style)
  pivot.addChildNode(cameraModel)
  scene.rootNode.addChildNode(pivot)

  if !strictFront {
    scene.rootNode.addChildNode(makeContactShadowNode())
  }

  // Balanced studio 3-point lighting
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

  let cam = SCNCamera()
  cam.zNear = 0.5
  cam.zFar = 100.0
  cam.wantsHDR = true
  cam.wantsExposureAdaptation = false
  cam.exposureOffset = -0.22

  let camNode = SCNNode()
  camNode.camera = cam
  if strictFront {
    // True dead-flat orthographic front elevation (zero tilt, crisp rectangular silhouette)
    cam.usesOrthographicProjection = true
    cam.orthographicScale = 1.78
    camNode.position = SCNVector3(0.0, 0.06, 12.0)
    camNode.look(at: SCNVector3(0.0, 0.06, 0.0))
  } else {
    // Telephoto product-photography camera slightly elevated so top buttons & crisp edges read clearly
    cam.fieldOfView = 23.0
    camNode.position = SCNVector3(0.0, 2.35, 12.2)
    camNode.look(at: SCNVector3(0.0, -0.06, 0.0))
  }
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

  let step = (RenderConfig.maxYawDeg - RenderConfig.minYawDeg) / Double(RenderConfig.frameCount - 1)
  for idx in 0..<RenderConfig.frameCount {
    let yaw = RenderConfig.minYawDeg + Double(idx) * step
    let subtlePitch = 1.5 + abs(yaw / RenderConfig.maxYawDeg) * 1.5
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

    let attrs = try fm.attributesOfItem(atPath: webpUrl.path)
    totalBytes += (attrs[.size] as? Int64) ?? 0
  }

  // Render dedicated 3/4 thumbnail preview (+14° yaw)
  let thumbImg = renderAngle(
    renderer: renderer,
    pivot: pivot,
    yawDeg: RenderConfig.thumbYawDeg,
    pitchDeg: 2.5,
    renderSize: CGSize(width: RenderConfig.thumbRenderWidth, height: RenderConfig.thumbRenderHeight),
    outWidth: RenderConfig.thumbOutWidth,
    outHeight: RenderConfig.thumbOutHeight
  )
  let thumbPng = tmpDir.appendingPathComponent("\(style.rawValue)_thumb.png")
  let thumbWebp = editionDir.appendingPathComponent("thumb.webp")
  try savePng(thumbImg, to: thumbPng)
  try encodeWebp(pngUrl: thumbPng, webpUrl: thumbWebp, quality: 86)
  let thumbAttrs = try fm.attributesOfItem(atPath: thumbWebp.path)
  totalBytes += (thumbAttrs[.size] as? Int64) ?? 0

  // Render strict dead-flat orthographic front elevation (0° yaw, 0° pitch) for the top header bar
  let (frontScene, frontPivot) = makeStudioScene(style: style, strictFront: true)
  let frontRenderer = SCNRenderer(device: metalDevice, options: nil)
  frontRenderer.scene = frontScene
  frontRenderer.autoenablesDefaultLighting = false
  let frontImg = renderAngle(
    renderer: frontRenderer,
    pivot: frontPivot,
    yawDeg: 0.0,
    pitchDeg: 0.0,
    renderSize: CGSize(width: RenderConfig.frontRenderWidth, height: RenderConfig.frontRenderHeight),
    outWidth: RenderConfig.frontOutWidth,
    outHeight: RenderConfig.frontOutHeight
  )
  let frontPng = tmpDir.appendingPathComponent("\(style.rawValue)_front.png")
  let frontWebp = editionDir.appendingPathComponent("front.webp")
  try savePng(frontImg, to: frontPng)
  try encodeWebp(pngUrl: frontPng, webpUrl: frontWebp, quality: 88)
  let frontAttrs = try fm.attributesOfItem(atPath: frontWebp.path)
  totalBytes += (frontAttrs[.size] as? Int64) ?? 0

  print("✓ Rendered \(style.rawValue) (\(RenderConfig.frameCount) turntable frames + thumb + front)")
}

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
