import Foundation

struct ResumeEntry: Codable, Identifiable {
    let video: VideoLink
    let seconds: Double
    /// Absent in entries saved by earlier builds.
    var duration: Double?
    var progress: Double? { duration.flatMap { $0 > 0 ? min(max(seconds / $0, 0), 1) : nil } }
    var id: String { video.id }
}

@MainActor final class History: ObservableObject {
    @Published private(set) var entries: [ResumeEntry] = []
    private let key: String
    init(owner: String) {
        key = "resume." + owner
        if let data = UserDefaults.standard.data(forKey: key),
           let saved = try? JSONDecoder().decode([ResumeEntry].self, from: data) { entries = saved }
    }
    func record(_ video: VideoLink, _ seconds: Double, duration: Double, finished: Bool = false) {
        guard !video.isLive, seconds.isFinite, finished || seconds >= 3 else { return }
        entries.removeAll { $0.id == video.id }
        if !finished && (!duration.isFinite || duration - seconds > 10) {
            entries.insert(ResumeEntry(video: video, seconds: seconds, duration: duration.isFinite && duration > 0 ? duration : nil), at: 0)
        }
        entries = Array(entries.prefix(50))
        if let data = try? JSONEncoder().encode(entries) { UserDefaults.standard.set(data, forKey: key) }
    }
}

@MainActor extension Service {
    func channels() async throws -> [Channel] {
        var result: [Channel] = []
        var seen = Set<String>()
        var cursors = Set<String>()
        var cursor: String?
        repeat {
            var query = [URLQueryItem(name: "with_follow", value: "true"), URLQueryItem(name: "limit", value: "50")]
            if let cursor { query.append(URLQueryItem(name: "offset", value: cursor)) }
            let page: Page<Subscription> = try await get(["v1","user","subscriptions"], query: query)
            result.append(contentsOf: page.data.compactMap(\.blog).filter { !$0.id.isEmpty && seen.insert($0.id).inserted })
            cursor = page.next
            if let cursor, !cursors.insert(cursor).inserted { throw BoostyError("Boosty повторил страницу подписок.") }
        } while cursor != nil
        return result
    }

    func posts(channel: String?, tag: Tag?, search: String, after: String?) async throws -> ([Post], String?) {
        var cursor = after
        var cursors = Set([after].compactMap { $0 })
        repeat {
            try Task.checkCancellation()
            var query = [URLQueryItem(name: "limit", value: search.isEmpty ? "20" : "100"),
                         URLQueryItem(name: "comments_limit", value: "0"), URLQueryItem(name: "reply_limit", value: "0")]
            if channel == nil { query.append(URLQueryItem(name: "only_allowed", value: "true")) }
            if let tag { query.append(URLQueryItem(name: "tags_ids", value: String(tag.id))) }
            if let cursor { query.append(URLQueryItem(name: "offset", value: cursor)) }
            let path = channel.map { ["v1","blog",$0,"post",""] } ?? ["v1","feed","post",""]
            let page: Page<Post> = try await get(path, query: query)
            cursor = page.next
            if let cursor, !cursors.insert(cursor).inserted { throw BoostyError("Boosty повторил страницу публикаций.") }
            let posts = page.data.map { post -> Post in var post = post; post.attach(page.blogs); return post }
            let results = posts.filter { $0.visible && $0.hasVideo && (search.isEmpty || $0.name.localizedCaseInsensitiveContains(search)) }
            if !results.isEmpty || cursor == nil { return (results, cursor) }
        } while cursor != nil
        return ([], nil)
    }
}

func channelSlug(_ input: String) -> String? {
    let value = input.trimmingCharacters(in: .whitespacesAndNewlines)
    let slug: String
    if value.contains("/") {
        guard let url = URL(string: value.contains("://") ? value : "https://" + value),
              ["boosty.to","www.boosty.to"].contains(url.host?.lowercased() ?? ""),
              let first = url.pathComponents.dropFirst().first else { return nil }
        slug = first
    } else { slug = value }
    guard !slug.isEmpty && slug.count <= 100, slug.utf8.allSatisfy({
        (48...57).contains($0) || (65...90).contains($0) || (97...122).contains($0) || [45,46,95].contains($0)
    }), slug != ".", slug != ".." else { return nil }
    return slug
}
