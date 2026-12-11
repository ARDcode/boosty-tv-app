import Foundation

struct Channel: Codable, Identifiable, Hashable {
    let blogUrl: String
    let title: String?
    let owner: Owner?
    let coverUrl: URL?
    let count: Count?
    /// Plain text of the channel description (Boosty sends rich-text blocks).
    let about: String?
    var id: String { blogUrl }
    var name: String { [title, owner?.name].compactMap { $0 }.first { !$0.isEmpty } ?? blogUrl }
    var avatarUrl: URL? { owner?.avatarUrl }
    struct Owner: Codable, Hashable {
        let id: String?
        let name: String?
        let avatarUrl: URL?
        init(id: String?, name: String?, avatarUrl: URL?) { self.id = id; self.name = name; self.avatarUrl = avatarUrl }
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            id = c.lenientString(.id)
            name = c.lenientString(.name)
            avatarUrl = c.lenientURL(.avatarUrl)
        }
    }
    struct Count: Codable, Hashable {
        let subscribers: Int?
        let posts: Int?
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            subscribers = c.lenientString(.subscribers).flatMap { Int($0) }
            posts = c.lenientString(.posts).flatMap { Int($0) }
        }
    }
    init(blogUrl: String, title: String?, owner: Owner? = nil, coverUrl: URL? = nil) {
        self.blogUrl = blogUrl; self.title = title; self.owner = owner; self.coverUrl = coverUrl
        count = nil; about = nil
    }
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        blogUrl = c.lenientString(.blogUrl) ?? ""
        title = c.lenientString(.title)
        owner = try? c.decodeIfPresent(Owner.self, forKey: .owner)
        coverUrl = c.lenientURL(.coverUrl)
        count = try? c.decodeIfPresent(Count.self, forKey: .count)
        about = Self.plainText(c)
    }
    enum CodingKeys: String, CodingKey { case blogUrl, title, owner, coverUrl, count, about = "description" }

    private struct TextBlock: Decodable {
        let type, content, modificator: String?
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            type = c.lenientString(.type); content = c.lenientString(.content); modificator = c.lenientString(.modificator)
        }
        private enum CodingKeys: String, CodingKey { case type, content, modificator }
    }
    /// Text blocks carry `content` as a JSON array whose first item is the text.
    private static func plainText(_ c: KeyedDecodingContainer<CodingKeys>) -> String? {
        var text = ""
        if let plain = c.lenientString(.about) { text = plain }
        else if let blocks = try? c.decodeIfPresent(Page<TextBlock>.Lossy.self, forKey: .about)?.items {
            for block in blocks {
                if block.modificator == "BLOCK_END" { text += "\n"; continue }
                guard block.type == "text" || block.type == "link", let raw = block.content, !raw.isEmpty else { continue }
                if raw.hasPrefix("["), let data = raw.data(using: .utf8),
                   let parts = try? JSONSerialization.jsonObject(with: data) as? [Any], let first = parts.first as? String {
                    text += first
                } else { text += raw }
            }
        }
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : trimmed
    }
}

struct AnyKey: CodingKey, Hashable {
    let stringValue: String
    let intValue: Int?
    init(_ string: String) { stringValue = string; intValue = nil }
    init?(stringValue: String) { self.init(stringValue) }
    init?(intValue: Int) { stringValue = String(intValue); self.intValue = intValue }
}

/// Boosty's private API is loose about types: empty strings where URLs are
/// expected, numbers where strings are expected. One odd field must not fail
/// a whole page, so these helpers swallow shape mismatches.
extension KeyedDecodingContainer {
    func lenientString(_ key: Key) -> String? {
        if let value = try? decodeIfPresent(String.self, forKey: key) { return value }
        if let value = try? decodeIfPresent(Int64.self, forKey: key) { return String(value) }
        if let value = try? decodeIfPresent(Double.self, forKey: key) { return String(value) }
        return nil
    }
    func lenientURL(_ key: Key) -> URL? {
        guard let text = lenientString(key)?.trimmingCharacters(in: .whitespaces), !text.isEmpty else { return nil }
        return URL(string: text)
    }
    func lenientBool(_ key: Key) -> Bool? {
        if let value = try? decodeIfPresent(Bool.self, forKey: key) { return value }
        if let value = try? decodeIfPresent(Int.self, forKey: key) { return value != 0 }
        return nil
    }
}

struct Tag: Decodable, Identifiable, Hashable { let id: Int; let title: String }
struct Subscription: Decodable {
    let blog: Channel?
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        blog = try? c.decodeIfPresent(Channel.self, forKey: .blog)
    }
    private enum CodingKeys: String, CodingKey { case blog }
}

struct Page<T: Decodable>: Decodable {
    let data: [T]
    let extra: Extra?
    /// Channels the subscriptions feed lists beside its posts (`data.blogs`).
    var blogs: [Channel] = []

    /// Boosty list endpoints answer either `{data: [...], extra}` or, for the
    /// subscriptions feed, `{data: {posts: [...], ...}, extra}`. Both shapes
    /// are accepted. Items that fail to decode are skipped, so one odd post
    /// does not blank the whole page; if every item fails, the first error surfaces.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: AnyKey.self)
        let dataKey = AnyKey("data"), extraKey = AnyKey("extra")
        var found = try? c.decodeIfPresent(Extra.self, forKey: extraKey)
        guard c.contains(dataKey), try !c.decodeNil(forKey: dataKey) else { data = []; extra = found; return }
        var items: UnkeyedDecodingContainer
        if let list = try? c.nestedUnkeyedContainer(forKey: dataKey) {
            items = list
        } else {
            let inner = try c.nestedContainer(keyedBy: AnyKey.self, forKey: dataKey)
            let blogsKey = AnyKey("blogs")
            if let list = try? inner.decodeIfPresent(Page<Channel>.Lossy.self, forKey: blogsKey) { blogs = list.items }
            else if let map = try? inner.decodeIfPresent([String: Page<Channel>.Lossy.Item].self, forKey: blogsKey) { blogs = map.values.compactMap(\.value) }
            if found == nil { found = (try? inner.decodeIfPresent(Extra.self, forKey: extraKey)) ?? (try? c.decode(Extra.self, forKey: dataKey)) }
            let preferred = ["posts", "items", "data", "list"].map(AnyKey.init).filter(inner.contains)
            let others = inner.allKeys.filter { !preferred.map(\.stringValue).contains($0.stringValue) }
            guard let list = (preferred + others).lazy.compactMap({ try? inner.nestedUnkeyedContainer(forKey: $0) }).first else {
                let keys = inner.allKeys.map(\.stringValue).sorted().joined(separator: ", ")
                throw DecodingError.dataCorrupted(.init(codingPath: [dataKey], debugDescription: "нет списка среди ключей [\(keys)]"))
            }
            items = list
        }
        extra = found
        var decoded: [T] = []
        var firstError: Error?
        while !items.isAtEnd {
            do { decoded.append(try items.decode(T.self)) }
            catch {
                firstError = firstError ?? error
                _ = try? items.decode(Skip.self)
            }
        }
        if decoded.isEmpty, let firstError { throw firstError }
        data = decoded
    }
    /// Consumes any JSON value without reading it, so the cursor advances.
    private struct Skip: Decodable { init(from decoder: Decoder) {} }
    /// An array whose undecodable elements are dropped.
    struct Lossy: Decodable {
        let items: [T]
        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            var items: [T] = []
            while !c.isAtEnd { if let v = try c.decode(Item.self).value { items.append(v) } }
            self.items = items
        }
        struct Item: Decodable {
            let value: T?
            init(from decoder: Decoder) throws { value = try? T(from: decoder) }
        }
    }
    struct Extra: Decodable {
        let offset: String?
        let isLast: Bool?
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            offset = c.lenientString(.offset)
            isLast = c.lenientBool(.isLast)
        }
        private enum CodingKeys: String, CodingKey { case offset, isLast }
    }
    var next: String? { extra?.isLast == false ? extra?.offset.flatMap { $0.isEmpty ? nil : $0 } : nil }
}

struct Rendition: Decodable, Identifiable {
    let type: String
    let url: String?
    var id: String { type }
    static let qualities = ["tiny", "lowest", "low", "medium", "high", "full_hd", "quad_hd", "ultra_hd"]
    static let labels = ["144p", "240p", "360p", "480p", "720p", "1080p", "1440p", "2160p"]
    var rank: Int { Self.qualities.firstIndex(of: type) ?? -1 }
    /// HLS of any flavour (VOD or live). AVPlayer plays only HLS among adaptive formats.
    var adaptive: Bool { type.lowercased().contains("hls") }
    /// For live streams: the live edge first, then catch-up variants.
    static let liveOrder = ["hls_live", "live_hls", "hls", "live_playback_hls", "live_ondemand_hls"]
    var liveRank: Int { Self.liveOrder.firstIndex(of: type.lowercased()) ?? Self.liveOrder.count }
    var label: String {
        switch type.lowercased() {
        case "live_hls", "hls_live": return "Прямой эфир"
        case "live_playback_hls": return "С перемоткой"
        default: return adaptive ? "Авто" : rank >= 0 ? Self.labels[rank] : type
        }
    }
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
    /// Seconds, on video blocks.
    let duration: Double?
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        type = c.lenientString(.type)
        preview = c.lenientString(.preview); defaultPreview = c.lenientString(.defaultPreview); url = c.lenientString(.url)
        playerUrls = try? c.decodeIfPresent([Rendition].self, forKey: .playerUrls)
        uploadStatus = c.lenientString(.uploadStatus); status = c.lenientString(.status)
        duration = c.lenientString(.duration).flatMap { Double($0) }
    }
    private enum CodingKeys: String, CodingKey { case type, preview, defaultPreview, url, playerUrls, uploadStatus, status, duration }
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
    var blog: Channel?
    let user: Author?
    /// Unix seconds.
    let publishTime: Double?
    var published: Date? { publishTime.flatMap { $0 > 0 ? Date(timeIntervalSince1970: $0) : nil } }
    var duration: Double? { videos.compactMap(\.duration).first { $0 > 0 } }
    let data, teaser: [Block]?
    /// The post's author as the feed describes it; links the post to its channel.
    struct Author: Decodable {
        let id, blogUrl, name: String?
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            id = c.lenientString(.id); blogUrl = c.lenientString(.blogUrl); name = c.lenientString(.name)
        }
        private enum CodingKeys: String, CodingKey { case id, blogUrl, name }
    }
    /// Fills `blog` from the feed's separate channel list when the post lacks it.
    mutating func attach(_ blogs: [Channel]) {
        if let blog, !blog.blogUrl.isEmpty { return }
        let slug = user?.blogUrl.flatMap { $0.isEmpty ? nil : $0 }
        let owner = user?.id.flatMap { $0.isEmpty ? nil : $0 }
        if let match = blogs.first(where: { (slug != nil && $0.blogUrl == slug) || (owner != nil && $0.owner?.id == owner) }) {
            blog = match
        } else if let slug {
            blog = Channel(blogUrl: slug, title: user?.name, owner: nil, coverUrl: nil)
        }
    }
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
    /// A channel's live broadcast rather than a post. Absent in older saved entries.
    var live: Bool?
    var id: String { channel + "/" + post }
    var isLive: Bool { live == true }
    init(_ item: Post, channel: String) {
        self.channel = channel
        post = item.id
        name = item.name
        image = item.thumbnail
    }
    init(stream: LiveStream, channel: String) {
        self.channel = channel
        post = "live"
        name = stream.name
        image = stream.thumbnail
        live = true
    }
}

/// A channel's broadcast, from `GET /v1/blog/<channel>/video_stream`.
///
/// Without access Boosty still returns the metadata (online flag, title,
/// viewers, teaser picture) but leaves `data` empty; with access `data`
/// carries the video block whose `playerUrls` hold the HLS links.
struct LiveStream: Decodable {
    let id: String
    let title: String?
    let isOnline: Bool
    let hasAccess: Bool
    let startTime: Double?
    let viewers: Int?
    let blocks: [Block]
    let teaser: [Block]
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: AnyKey.self)
        id = c.lenientString(AnyKey("id")) ?? ""
        title = c.lenientString(AnyKey("title"))?.trimmingCharacters(in: .whitespacesAndNewlines)
        isOnline = c.lenientBool(AnyKey("isOnline")) ?? false
        hasAccess = c.lenientBool(AnyKey("hasAccess")) ?? false
        startTime = c.lenientString(AnyKey("startTime")).flatMap { Double($0) }
        viewers = (try? c.nestedContainer(keyedBy: AnyKey.self, forKey: AnyKey("count")))?
            .lenientString(AnyKey("viewers")).flatMap { Int($0) }
        blocks = (try? c.decodeIfPresent(Page<Block>.Lossy.self, forKey: AnyKey("data")))?.items ?? []
        teaser = (try? c.decodeIfPresent(Page<Block>.Lossy.self, forKey: AnyKey("teaser")))?.items ?? []
    }
    var name: String { title.flatMap { $0.isEmpty ? nil : $0 } ?? "Прямой эфир" }
    var started: Date? { startTime.flatMap { $0 > 0 ? Date(timeIntervalSince1970: $0) : nil } }
    /// HLS links from any block, live edge first. The block type is not relied on.
    var sources: [Rendition] {
        guard isOnline && hasAccess else { return [] }
        return blocks.flatMap { $0.playerUrls ?? [] }
            .filter { $0.adaptive && $0.address != nil }
            .sorted { $0.liveRank < $1.liveRank }
    }
    var thumbnail: URL? {
        let images = (teaser + blocks).compactMap { $0.type == "image" ? $0.url : nil }
        let previews = (blocks + teaser).compactMap { $0.preview ?? $0.defaultPreview }
        return (images + previews).first { !$0.isEmpty }.flatMap(URL.init(string:))
    }
    /// Block and link types, without URLs, for an error message when no source fits.
    var formats: String {
        let parts = blocks.map { block in
            let links = (block.playerUrls ?? []).filter { $0.address != nil }.map(\.type)
            return (block.type ?? "?") + (links.isEmpty ? "" : ": " + links.joined(separator: ","))
        }
        return parts.isEmpty ? "нет блоков" : parts.joined(separator: "; ")
    }
}

struct BoostyError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
    init(_ message: String) { self.message = message }
}
