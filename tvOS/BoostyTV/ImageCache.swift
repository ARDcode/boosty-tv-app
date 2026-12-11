import Foundation
import ImageIO
import UIKit

/// Two-level image cache for posters, avatars and covers.
///
/// - Memory: decoded, downsampled `UIImage`s in an `NSCache`, so scrolling back
///   to a card shows its picture at once, without a placeholder flash.
/// - Disk: the original HTTP responses in a dedicated `URLCache`, so images
///   survive app restarts and are not downloaded again.
///
/// Images are decoded at the size they are shown at (`maxPixel`), not at the
/// size Boosty serves them, which keeps memory low on long feeds.
final class ImageCache: @unchecked Sendable {
    static let shared = ImageCache()

    private let memory = NSCache<NSString, UIImage>()
    private let session: URLSession
    private let lock = NSLock()
    private var inflight: [String: Task<UIImage?, Never>] = [:]

    private init() {
        memory.totalCostLimit = 150 * 1024 * 1024
        memory.countLimit = 600
        let directory = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask).first?
            .appendingPathComponent("images", isDirectory: true)
        let config = URLSessionConfiguration.default
        config.urlCache = URLCache(memoryCapacity: 8 * 1024 * 1024, diskCapacity: 300 * 1024 * 1024, directory: directory)
        // Image URLs on Boosty's CDN are content-addressed: a cached copy is never stale.
        config.requestCachePolicy = .returnCacheDataElseLoad
        config.httpMaximumConnectionsPerHost = 6
        config.timeoutIntervalForRequest = 30
        session = URLSession(configuration: config)
    }

    private static func key(_ url: URL, _ maxPixel: CGFloat) -> String {
        url.absoluteString + "@" + String(Int(maxPixel))
    }

    /// The decoded image if it is already in memory. Cheap; safe to call from `body`.
    func cached(_ url: URL, maxPixel: CGFloat) -> UIImage? {
        memory.object(forKey: Self.key(url, maxPixel) as NSString)
    }

    /// Loads, downsamples and caches an image. Concurrent requests for the same
    /// image share one download.
    func image(_ url: URL, maxPixel: CGFloat) async -> UIImage? {
        let key = Self.key(url, maxPixel)
        if let hit = memory.object(forKey: key as NSString) { return hit }
        let task = withLock { () -> Task<UIImage?, Never> in
            if let running = inflight[key] { return running }
            let session = session
            let task = Task.detached(priority: .userInitiated) { () -> UIImage? in
                guard let (data, response) = try? await session.data(from: url) else { return nil }
                if let http = response as? HTTPURLResponse, !(200..<300).contains(http.statusCode) { return nil }
                return Self.decode(data, maxPixel: maxPixel)
            }
            inflight[key] = task
            return task
        }
        let image = await task.value
        withLock { inflight[key] = nil }
        if let image {
            let pixels = image.size.width * image.size.height * image.scale * image.scale
            memory.setObject(image, forKey: key as NSString, cost: Int(pixels * 4))
        }
        return image
    }

    private func withLock<T>(_ body: () -> T) -> T {
        lock.lock(); defer { lock.unlock() }
        return body()
    }

    /// Decodes straight to a thumbnail no larger than `maxPixel` on its long
    /// side, and forces decoding now (off the main thread) rather than on first draw.
    static func decode(_ data: Data, maxPixel: CGFloat) -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary) else { return nil }
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: max(64, maxPixel),
        ]
        if let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) { return UIImage(cgImage: image) }
        return UIImage(data: data)
    }
}
