import SwiftUI

// MARK: - Palette

extension Theme {
    static let ink = Color(red: 0.035, green: 0.04, blue: 0.05)
    static let raised = Color.white.opacity(0.07)
    static let live = Color(red: 0.92, green: 0.16, blue: 0.22)

    /// Channel colours. Each channel gets a stable one from its address, so a
    /// channel without a cover still looks like itself everywhere.
    static let channelPalette: [Color] = [
        Color(red: 0.95, green: 0.45, blue: 0.20), Color(red: 0.86, green: 0.27, blue: 0.42),
        Color(red: 0.55, green: 0.36, blue: 0.92), Color(red: 0.25, green: 0.50, blue: 0.95),
        Color(red: 0.13, green: 0.68, blue: 0.75), Color(red: 0.22, green: 0.70, blue: 0.45),
        Color(red: 0.85, green: 0.62, blue: 0.16), Color(red: 0.70, green: 0.40, blue: 0.30),
    ]
    static func tint(for seed: String) -> Color {
        var hash: UInt64 = 5381
        for byte in seed.lowercased().utf8 { hash = (hash &* 33) &+ UInt64(byte) }
        return channelPalette[Int(hash % UInt64(channelPalette.count))]
    }
}

struct AppBackground: View {
    var tint: Color = Theme.amber
    var body: some View {
        ZStack {
            LinearGradient(colors: [Theme.surface, Theme.ink], startPoint: .top, endPoint: .bottom)
            RadialGradient(colors: [tint.opacity(0.16), .clear], center: .topLeading, startRadius: 0, endRadius: 1100)
        }.ignoresSafeArea()
    }
}

// MARK: - Images

/// Fills its frame with a remote image, cropped; shows `fallback` until it loads.
/// Images come from `ImageCache`, so a picture seen before appears instantly.
struct RemoteFill<Fallback: View>: View {
    let url: URL?
    let maxPixel: CGFloat
    let fallback: Fallback
    @State private var loaded: Loaded?
    private struct Loaded { let url: URL; let image: UIImage }

    init(url: URL?, maxPixel: CGFloat = 960, @ViewBuilder fallback: () -> Fallback) {
        self.url = url
        self.maxPixel = maxPixel
        self.fallback = fallback()
    }

    private var image: UIImage? {
        guard let url else { return nil }
        if let loaded, loaded.url == url { return loaded.image }
        return ImageCache.shared.cached(url, maxPixel: maxPixel)
    }

    var body: some View {
        Color.clear.overlay {
            ZStack {
                fallback
                if let image { Image(uiImage: image).resizable().scaledToFill().transition(.opacity) }
            }
        }
        .clipped()
        .task(id: url) {
            guard let url, image == nil else { return }
            guard let result = await ImageCache.shared.image(url, maxPixel: maxPixel), !Task.isCancelled else { return }
            withAnimation(.easeOut(duration: 0.2)) { loaded = Loaded(url: url, image: result) }
        }
    }
}

struct Poster: View {
    let url: URL?
    let icon: String
    var body: some View {
        RemoteFill(url: url, maxPixel: 960) {
            ZStack {
                LinearGradient(colors: [Theme.raised, Theme.surface], startPoint: .top, endPoint: .bottom)
                Image(systemName: icon).foregroundStyle(.secondary).font(.title)
            }
        }.accessibilityHidden(true)
    }
}

struct ChannelAvatar: View {
    let name: String
    let url: URL?
    let seed: String
    let size: CGFloat
    init(_ channel: Channel, size: CGFloat) { name = channel.name; url = channel.avatarUrl; seed = channel.id; self.size = size }
    init(name: String, url: URL?, seed: String, size: CGFloat) { self.name = name; self.url = url; self.seed = seed; self.size = size }
    var body: some View {
        let tint = Theme.tint(for: seed)
        RemoteFill(url: url, maxPixel: max(96, size * 2)) {
            ZStack {
                LinearGradient(colors: [tint, tint.opacity(0.55)], startPoint: .topLeading, endPoint: .bottomTrailing)
                Text(name.first.map { String($0).uppercased() } ?? "B")
                    .font(.system(size: size * 0.42, weight: .bold, design: .rounded)).foregroundStyle(.white)
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .overlay(Circle().strokeBorder(.white.opacity(0.18), lineWidth: max(1, size / 60)))
        .accessibilityHidden(true)
    }
}

/// A channel's cover, or its colour when there is none.
struct ChannelBackdrop: View {
    let url: URL?
    let seed: String
    var body: some View {
        let tint = Theme.tint(for: seed)
        RemoteFill(url: url, maxPixel: 1920) {
            ZStack {
                LinearGradient(colors: [tint.opacity(0.95), tint.opacity(0.35), Theme.ink], startPoint: .topLeading, endPoint: .bottomTrailing)
                Image(systemName: "play.fill").font(.system(size: 220, weight: .black))
                    .foregroundStyle(.white.opacity(0.06)).rotationEffect(.degrees(-12)).offset(x: 260, y: 30)
            }
        }.accessibilityHidden(true)
    }
}

// MARK: - Pieces

struct Wordmark: View {
    var body: some View {
        HStack(spacing: 18) {
            RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Theme.amber)
                .frame(width: 64, height: 64)
                .overlay(Image(systemName: "play.fill").font(.system(size: 28, weight: .black)).foregroundStyle(Theme.ink))
            (Text("Boosty ").foregroundColor(.white) + Text("TV").foregroundColor(Theme.amber))
                .font(.system(size: 50, weight: .heavy, design: .rounded))
        }
        .accessibilityElement(children: .ignore).accessibilityLabel("Boosty TV")
    }
}

struct SectionTitle: View {
    let title: String
    var icon: String?
    var trailing: String?
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 14) {
            if let icon { Image(systemName: icon).foregroundStyle(Theme.amber).font(.title3) }
            Text(title).font(.title2.bold())
            if let trailing { Text(trailing).font(.callout).foregroundStyle(.secondary) }
        }
    }
}

struct Badge: View {
    let text: String
    var icon: String?
    var body: some View {
        HStack(spacing: 6) {
            if let icon { Image(systemName: icon) }
            Text(text).monospacedDigit()
        }
        .font(.caption2.bold()).foregroundStyle(.white)
        .padding(.horizontal, 12).padding(.vertical, 6)
        .background(.black.opacity(0.6), in: Capsule())
    }
}

/// Scales focused content up with a soft shadow, for round or free-form items
/// where the system card style does not fit.
struct LiftStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View { LiftBody(configuration: configuration) }
    private struct LiftBody: View {
        let configuration: ButtonStyleConfiguration
        @Environment(\.isFocused) private var focused
        var body: some View {
            configuration.label
                .foregroundStyle(focused ? AnyShapeStyle(.white) : AnyShapeStyle(.secondary))
                .scaleEffect(configuration.isPressed ? 0.95 : focused ? 1.12 : 1)
                .shadow(color: .black.opacity(focused ? 0.55 : 0), radius: 24, y: 14)
                .animation(.easeOut(duration: 0.18), value: focused)
                .animation(.easeOut(duration: 0.12), value: configuration.isPressed)
        }
    }
}

/// Amber ring around a round item while its button has focus.
struct FocusRing: ViewModifier {
    @Environment(\.isFocused) private var focused
    func body(content: Content) -> some View {
        content
            .overlay(Circle().strokeBorder(Theme.amber, lineWidth: 6).padding(-11).opacity(focused ? 1 : 0))
            .animation(.easeOut(duration: 0.18), value: focused)
    }
}

/// Red "live" mark. `compact` is the short form for avatars.
struct LiveBadge: View {
    var compact = false
    var body: some View {
        HStack(spacing: 7) {
            Circle().fill(.white).frame(width: compact ? 8 : 10, height: compact ? 8 : 10)
            Text(compact ? "LIVE" : "В ЭФИРЕ")
        }
        .font((compact ? Font.caption2 : Font.caption).weight(.heavy))
        .foregroundStyle(.white)
        .padding(.horizontal, compact ? 10 : 14).padding(.vertical, compact ? 4 : 7)
        .background(Theme.live, in: Capsule())
        .shadow(color: Theme.live.opacity(0.5), radius: 10)
        .accessibilityLabel("Прямой эфир")
    }
}

// MARK: - Formatting

enum Format {
    static func duration(_ seconds: Double) -> String {
        let total = Int(seconds.rounded())
        let h = total / 3600, m = total % 3600 / 60, s = total % 60
        return h > 0 ? String(format: "%d:%02d:%02d", h, m, s) : String(format: "%d:%02d", m, s)
    }
    /// "1 ч 20 мин" since the date.
    static func elapsed(since date: Date) -> String {
        let minutes = max(0, Int(Date().timeIntervalSince(date) / 60))
        return minutes >= 60 ? "\(minutes / 60) ч \(minutes % 60) мин" : "\(minutes) мин"
    }
    static func ago(_ date: Date) -> String {
        let formatter = RelativeDateTimeFormatter()
        formatter.locale = Locale(identifier: "ru_RU")
        formatter.unitsStyle = .full
        return formatter.localizedString(for: date, relativeTo: Date())
    }
    static func count(_ value: Int, _ one: String, _ few: String, _ many: String) -> String {
        let number: String
        switch value {
        case 1_000_000...: number = compact(Double(value) / 1_000_000) + " млн"
        case 10_000...: number = compact(Double(value) / 1_000) + " тыс."
        default: number = String(value)
        }
        if value >= 10_000 { return number + " " + many }
        let tens = value % 100, units = value % 10
        let word = (11...14).contains(tens) ? many : units == 1 ? one : (2...4).contains(units) ? few : many
        return number + " " + word
    }
    private static func compact(_ value: Double) -> String {
        let text = value >= 100 ? String(Int(value)) : String(format: "%.1f", value)
        return text.replacingOccurrences(of: ".0", with: "").replacingOccurrences(of: ".", with: ",")
    }
}
