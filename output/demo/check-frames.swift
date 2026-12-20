import AppKit
import AVFoundation

let base = "/Users/himasagarb/Desktop/Projects/PaySentinel/output/demo"
let asset = AVURLAsset(url: URL(fileURLWithPath: base + "/PaytmKaro-PaySentinel-Demo.mp4"))
let generator = AVAssetImageGenerator(asset: asset)
generator.appliesPreferredTrackTransform = true
generator.requestedTimeToleranceBefore = .zero
generator.requestedTimeToleranceAfter = .zero
for second in [1, 12, 35, 60, 78, 95] {
    let image = try generator.copyCGImage(at: CMTime(seconds: Double(second), preferredTimescale: 600), actualTime: nil)
    let bitmap = NSBitmapImageRep(cgImage: image)
    try bitmap.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: base + "/frame-\(second).png"))
}
