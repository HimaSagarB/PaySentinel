import AppKit
import AVFoundation
import CoreVideo

let base = "/Users/himasagarb/Desktop/Projects/PaySentinel/output/demo"
let width = 1280
let height = 720

struct Scene {
    let eyebrow: String
    let title: String
    let body: String
    let image: String?
    let topCrop: Int?
    let seconds: Int
}

let scenes: [Scene] = [
    Scene(eyebrow: "PAYTMKARO  /  SYNTHETIC DEMO", title: "PaySentinel", body: "Reliable merchant payments with explainable recovery and balanced accounting.\n\nWorking local prototype • No real money movement", image: nil, topCrop: nil, seconds: 8),
    Scene(eyebrow: "01  /  MERCHANT EXPERIENCE", title: "A real checkout flow", body: "A merchant creates a scoped order and the customer completes a synthetic UPI checkout.\n\nThe independent provider records the debit; the gateway posts one capture journal.", image: "checkout-captured.png", topCrop: nil, seconds: 13),
    Scene(eyebrow: "02  /  PAYMENT HISTORY", title: "Every outcome is visible", body: "Two INR orders were created in this live local session: ₹1,200 and ₹850.\n\nBoth reached CAPTURED after provider confirmation.", image: "payment-list.png", topCrop: nil, seconds: 11),
    Scene(eyebrow: "03  /  FAILURE RECOVERY", title: "Lost confirmation ≠ failed payment", body: "For the ₹850 order, the provider saved a debit but its capture response was lost.\n\nPaySentinel recorded UNKNOWN, blocked a second debit, and rechecked the original provider operation. The recovery worker resolved it to CAPTURED.", image: "recovery-inspector.png", topCrop: 1330, seconds: 17),
    Scene(eyebrow: "04  /  DOUBLE-ENTRY LEDGER", title: "Money stays accounted for", body: "Two capture journals total ₹2,050 in debits and ₹2,050 in credits.\n\nThe ledger separates provider receivable, merchant payable and platform fee revenue.", image: "ledger.png", topCrop: 1250, seconds: 13),
    Scene(eyebrow: "05  /  FINANCIAL CHECKS", title: "Evidence, not just a success screen", body: "The local ledger view checks journal balance, capture/outbox linkage, balance projections and gross/net/fee allocation.\n\nProvider-side debit evidence is checked separately against the independent provider database.", image: "ledger.png", topCrop: nil, seconds: 13),
    Scene(eyebrow: "06  /  HACKATHON EXTENSION  —  PROPOSED", title: "AI-assisted recovery + AML triage", body: "Next: rank safe recovery actions from payment signals while deterministic guards prevent duplicate debits.\n\nA separate AML model would prioritise suspicious merchant patterns for human review. Both capabilities are proposed; neither is claimed as implemented.", image: nil, topCrop: nil, seconds: 17),
    Scene(eyebrow: "PAYTMKARO  /  NEXT STEP", title: "Pilot with Paytm", body: "Hima Sagar B  •  Shiva Krishna  •  Ram Jaideep\n\nWorking foundation: github.com/HimaSagarB/PaySentinel\n\nPrototype uses synthetic payments only.", image: nil, topCrop: nil, seconds: 9)
]

func color(_ hex: UInt32) -> NSColor {
    NSColor(calibratedRed: CGFloat((hex >> 16) & 255) / 255,
            green: CGFloat((hex >> 8) & 255) / 255,
            blue: CGFloat(hex & 255) / 255, alpha: 1)
}

func text(_ value: String, x: CGFloat, top: CGFloat, w: CGFloat, h: CGFloat,
          size: CGFloat, weight: NSFont.Weight, shade: NSColor, spacing: CGFloat = 0) {
    let paragraph = NSMutableParagraphStyle()
    paragraph.lineSpacing = spacing
    paragraph.lineBreakMode = .byWordWrapping
    let attributed = NSAttributedString(string: value, attributes: [
        .font: NSFont.systemFont(ofSize: size, weight: weight),
        .foregroundColor: shade,
        .paragraphStyle: paragraph
    ])
    attributed.draw(in: NSRect(x: x, y: CGFloat(height) - top - h, width: w, height: h))
}

func rounded(_ rect: NSRect, radius: CGFloat, fill: NSColor) {
    fill.setFill()
    NSBezierPath(roundedRect: rect, xRadius: radius, yRadius: radius).fill()
}

func render(_ scene: Scene, index: Int) -> CGImage {
    let bitmap = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: width, pixelsHigh: height,
        bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
        colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    let context = NSGraphicsContext(bitmapImageRep: bitmap)!
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = context
    color(0x0E1729).setFill()
    NSRect(x: 0, y: 0, width: width, height: height).fill()
    rounded(NSRect(x: 0, y: height - 12, width: width, height: 12), radius: 0, fill: color(0x2B86F6))
    rounded(NSRect(x: 64, y: height - 87, width: 14, height: 14), radius: 7, fill: color(0x42C9A7))
    text(scene.eyebrow, x: 90, top: 57, w: 1050, h: 27, size: 18, weight: .semibold, shade: color(0x70BEFF))

    let hasImage = scene.image != nil
    let copyWidth: CGFloat = hasImage ? 485 : 1050
    text(scene.title, x: 66, top: hasImage ? 137 : 160, w: copyWidth, h: hasImage ? 180 : 115,
         size: hasImage ? 48 : 62, weight: .bold, shade: .white)
    text(scene.body, x: 68, top: hasImage ? 350 : 317, w: copyWidth, h: hasImage ? 260 : 280,
         size: hasImage ? 25 : 30, weight: .regular, shade: color(0xD4E0EE), spacing: 8)

    if let imageName = scene.image,
       let image = NSImage(contentsOfFile: base + "/" + imageName),
       let original = image.cgImage(forProposedRect: nil, context: nil, hints: nil) {
        let cropHeight = scene.topCrop ?? original.height
        let crop = original.cropping(to: CGRect(x: 0, y: 0, width: original.width,
                                                height: min(cropHeight, original.height))) ?? original
        let box = NSRect(x: 585, y: 82, width: 630, height: 555)
        rounded(box, radius: 18, fill: color(0xEAF0F8))
        let scale = min((box.width - 24) / CGFloat(crop.width), (box.height - 24) / CGFloat(crop.height))
        let target = NSRect(x: box.midX - CGFloat(crop.width) * scale / 2,
                            y: box.midY - CGFloat(crop.height) * scale / 2,
                            width: CGFloat(crop.width) * scale,
                            height: CGFloat(crop.height) * scale)
        NSImage(cgImage: crop, size: NSSize(width: crop.width, height: crop.height))
            .draw(in: target)
    }
    text("PAY SENTINEL  /  WORKING PROTOTYPE + PROPOSED AI EXTENSION", x: 67, top: 667,
         w: 1050, h: 22, size: 13, weight: .medium, shade: color(0x8091A9))
    text(String(format: "%02d / %02d", index + 1, scenes.count), x: 1138, top: 665,
         w: 90, h: 23, size: 16, weight: .semibold, shade: color(0x8091A9))
    context.flushGraphics()
    NSGraphicsContext.restoreGraphicsState()
    return bitmap.cgImage!
}

let destination = URL(fileURLWithPath: base + "/PaytmKaro-PaySentinel-Demo.mp4")
try? FileManager.default.removeItem(at: destination)
let writer = try AVAssetWriter(outputURL: destination, fileType: .mp4)
let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
    AVVideoCodecKey: AVVideoCodecType.h264,
    AVVideoWidthKey: width,
    AVVideoHeightKey: height,
    AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: 2_000_000]
])
input.expectsMediaDataInRealTime = false
let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input,
    sourcePixelBufferAttributes: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32ARGB,
                                  kCVPixelBufferWidthKey as String: width,
                                  kCVPixelBufferHeightKey as String: height])
writer.add(input)
writer.startWriting()
writer.startSession(atSourceTime: .zero)

var second = 0
for (index, scene) in scenes.enumerated() {
    let image = render(scene, index: index)
    var buffer: CVPixelBuffer?
    CVPixelBufferCreate(kCFAllocatorDefault, width, height, kCVPixelFormatType_32ARGB,
                        nil, &buffer)
    let pixelBuffer = buffer!
    CVPixelBufferLockBaseAddress(pixelBuffer, [])
    let context = CGContext(data: CVPixelBufferGetBaseAddress(pixelBuffer), width: width,
        height: height, bitsPerComponent: 8,
        bytesPerRow: CVPixelBufferGetBytesPerRow(pixelBuffer),
        space: CGColorSpaceCreateDeviceRGB(),
        bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue)!
    context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
    CVPixelBufferUnlockBaseAddress(pixelBuffer, [])
    for _ in 0..<scene.seconds {
        while !input.isReadyForMoreMediaData { usleep(10_000) }
        guard adaptor.append(pixelBuffer, withPresentationTime: CMTime(value: CMTimeValue(second), timescale: 1)) else {
            fatalError("Could not append video frame: \(writer.error?.localizedDescription ?? "unknown")")
        }
        second += 1
    }
    print("Rendered scene \(index + 1)/\(scenes.count)")
}
input.markAsFinished()
let done = DispatchSemaphore(value: 0)
writer.finishWriting { done.signal() }
done.wait()
guard writer.status == .completed else {
    fatalError("Video export failed: \(writer.error?.localizedDescription ?? "unknown")")
}
print("Saved \(destination.path), \(second) seconds")
