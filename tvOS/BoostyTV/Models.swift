import Foundation

struct Channel: Codable, Identifiable, Hashable {
    let blogUrl: String
    let title: String?
    let owner: Owner?
    let coverUrl: URL?
    var id: String { blogUrl }
    var name: String { [title, owner?.name].compactMap { $0 }.first { !$0.isEmpty } ?? blogUrl }
    struct Owner: Codable, Hashable { let name: String?; let avatarUrl: URL? }
}

struct Tag: Decodable, Identifiable, Hashable { let id: Int; let title: String }
struct Subscription: Decodable { let blog: Channel? }

struct Page<T: Decodable>: Decodable {
    let data: [T]
    let extra: Extra?
    struct Extra: Decodable { let offset: String?; let isLast: Bool? }
    var next: String? { extra?.isLast == false ? extra?.offset.flatMap { $0.isEmpty ? nil : $0 } : nil }
}

struct Rendition: Decodable, Identifiable {
    let type: String
    let url: String?
    var id: String { type }
    static let qualities = ["tiny", "lowest", "low", "medium", "high", "full_hd", "quad_hd", "ultra_hd"]
    static let labels = ["144p", "240p", "360p", "480p", "720p", "1080p", "1440p", "2160p"]
    var rank: Int { Self.qualities.firstIndex(of: type) ?? -1 }
    var adaptive: Bool { ["hls", "hls_live", "live_playback_hls", "live_ondemand_hls"].contains(type) }
    var label: String { adaptive ? "Авто" : rank >= 0 ? Self.labels[rank] : type }
    var address: URL? {
        guard let url, let address = URL(string: url), address.scheme == "https", address.host != nil else { return nil }
        return address
    }
}

struct Block: Decodable {
    let type: String?
    let preview, defaultPreview, url: String?
    let playerUrls: [Rendition]?
    let uploadStatus, status: String?
    var isVideo: Bool { type == "ok_video" || type == "video" }
    var ready: Bool { (status == nil && uploadStatus == nil) || status?.lowercased() == "ok" || uploadStatus?.lowercased() == "ok" }
    var sources: [Rendition] {
        (playerUrls ?? []).filter { ($0.adaptive || $0.rank >= 0) && $0.address != nil }.sorted {
            ($0.adaptive ? Int.max : $0.rank) > ($1.adaptive ? Int.max : $1.rank)
        }
    }
}

struct Post: Decodable, Identifiable {
    let id: String
    let title: String?
    let isPublished, isDeleted, isBlocked, hasAccess, isWaitingVideo: Bool?
    let blog: Channel?
    let data, teaser: [Block]?
    var visible: Bool { isPublished != false && isDeleted != true && isBlocked != true }
    var videos: [Block] { (data ?? []).filter(\.isVideo) }
    var hasVideo: Bool { isWaitingVideo == true || ((data ?? []) + (teaser ?? [])).contains(where: \.isVideo) }
    var sources: [Rendition] {
        guard visible && hasAccess == true && isWaitingVideo != true else { return [] }
        return videos.first { $0.ready && !$0.sources.isEmpty }?.sources ?? []
    }
    var thumbnail: URL? {
        let blocks = (data ?? []) + (teaser ?? [])
        let value = blocks.filter(\.isVideo).compactMap { $0.preview ?? $0.defaultPreview }.first
            ?? blocks.first { $0.type == "image" }?.url
        return value.flatMap(URL.init(string:))
    }
    var name: String { title.flatMap { $0.isEmpty ? nil : $0 } ?? "Видео" }
}

struct VideoLink: Identifiable, Hashable, Codable {
    let channel: String
    let post: String
    let name: String
    let image: URL?
    var id: String { channel + "/" + post }
    init(_ item: Post, channel: String) {
        self.channel = channel
        post = item.id
        name = item.name
        image = item.thumbnail
    }
}

struct BoostyError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
    init(_ message: String) { self.message = message }
}
