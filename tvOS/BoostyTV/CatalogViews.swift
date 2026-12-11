import SwiftUI

private enum Route: Hashable {
    case channel(String)
    case openChannel
    case subscriptions
}

struct LibraryView: View {
    @EnvironmentObject var service: Service
    @StateObject private var history: History
    @State private var path: [Route] = []
    @State private var playing: VideoLink?
    @State private var confirmExit = false
    @State private var channels: [Channel] = []
    @State private var lives: [String: LiveStream] = [:]
    @State private var notice: String?
    var exit: () -> Void

    init(owner: String, exit: @escaping () -> Void) {
        _history = StateObject(wrappedValue: History(owner: owner))
        self.exit = exit
    }
    var body: some View {
        NavigationStack(path: $path) {
            ScrollView {
                VStack(alignment: .leading, spacing: 60) {
                    header
                    if !lives.isEmpty { liveShelf }
                    if service.account != nil && !channels.isEmpty { channelShelf }
                    if !history.entries.isEmpty { resumeShelf }
                    if service.account != nil {
                        VStack(alignment: .leading, spacing: 30) {
                            SectionTitle(title: "Новое в подписках", icon: "sparkles")
                            PostList(channel: nil, tag: nil, search: "", playing: $playing)
                        }
                    } else {
                        guestSection
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading).padding(40)
            }
            .background(AppBackground())
            .navigationDestination(for: Route.self) { route in
                switch route {
                case .openChannel: OpenChannel { path.append(.channel($0)) }.frame(maxWidth: .infinity, maxHeight: .infinity).background(AppBackground())
                case .subscriptions: ChannelList(preloaded: channels, lives: lives)
                case .channel(let slug): ChannelScreen(slug: slug, known: channels.first { $0.id == slug }, playing: $playing)
                }
            }
        }
        .task(id: service.account?.device) {
            guard service.account != nil else { channels = []; return }
            if let loaded = try? await service.channels() { channels = loaded }
        }
        // Live status of subscribed channels, refreshed every two minutes.
        .task(id: channels.map(\.id)) {
            guard !channels.isEmpty else { lives = [:]; return }
            while !Task.isCancelled {
                lives = await service.liveStreams(channels.map(\.id))
                try? await Task.sleep(for: .seconds(120))
            }
        }
        .alert("Прямой эфир", isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) {
            Button("Закрыть") { notice = nil }
        } message: { Text(notice ?? "") }
        .fullScreenCover(item: $playing) { link in
            PlaybackScreen(link: link).environmentObject(history).environmentObject(service)
        }
        .alert("Выйти из аккаунта Boosty?", isPresented: $confirmExit) {
            Button("Отмена", role: .cancel) {}
            Button("Выйти", role: .destructive) { exit() }
        }
    }

    // Buttons sit on the left, next to the wordmark, so "down" from them
    // lands on the first shelf without a sideways jump.
    private var header: some View {
        HStack(spacing: 30) {
            Wordmark().padding(.trailing, 40)
            if service.account != nil {
                NavigationLink(value: Route.subscriptions) { Label("Мои каналы", systemImage: "person.2.fill") }
            }
            NavigationLink(value: Route.openChannel) { Label("Открыть канал", systemImage: "magnifyingglass") }
            Button { if service.account == nil { exit() } else { confirmExit = true } } label: {
                Label(service.account == nil ? "Войти" : "Выйти",
                      systemImage: service.account == nil ? "person.crop.circle" : "rectangle.portrait.and.arrow.right")
            }
            Spacer()
        }
    }

    private var liveShelf: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Сейчас в эфире", icon: "dot.radiowaves.left.and.right")
            ScrollView(.horizontal) {
                LazyHStack(spacing: 40) {
                    ForEach(lives.keys.sorted { (lives[$0]?.viewers ?? 0) > (lives[$1]?.viewers ?? 0) }, id: \.self) { slug in
                        if let stream = lives[slug] {
                            LiveCard(stream: stream, channel: channels.first { $0.id == slug }, slug: slug) {
                                if stream.hasAccess { playing = VideoLink(stream: stream, channel: slug) }
                                else { notice = "Для просмотра эфира нужна подписка на этого автора." }
                            }.frame(width: 560)
                        }
                    }
                }.padding(.vertical, 24).padding(.horizontal, 8)
            }.scrollClipDisabled()
        }
    }

    private var channelShelf: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Мои каналы", icon: "person.2.fill", trailing: String(channels.count))
            ScrollView(.horizontal) {
                LazyHStack(alignment: .top, spacing: 44) {
                    ForEach(channels) { channel in
                        NavigationLink(value: Route.channel(channel.id)) {
                            VStack(spacing: 16) {
                                ChannelAvatar(channel, size: 150).modifier(FocusRing())
                                    .overlay(alignment: .bottom) { if lives[channel.id] != nil { LiveBadge(compact: true).offset(y: 10) } }
                                Text(channel.name).font(.callout.weight(.semibold)).lineLimit(1).frame(width: 190)
                            }
                        }
                        .buttonStyle(LiftStyle())
                        .accessibilityLabel(channel.name)
                    }
                    NavigationLink(value: Route.subscriptions) {
                        VStack(spacing: 16) {
                            Circle().fill(Theme.raised).frame(width: 150, height: 150)
                                .overlay(Image(systemName: "square.grid.2x2.fill").font(.system(size: 46)))
                                .modifier(FocusRing())
                            Text("Все каналы").font(.callout.weight(.semibold)).lineLimit(1).frame(width: 190)
                        }
                    }.buttonStyle(LiftStyle())
                }.padding(.vertical, 34).padding(.horizontal, 24)
            }.scrollClipDisabled()
        }
    }

    private var resumeShelf: some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionTitle(title: "Продолжить просмотр", icon: "play.circle.fill")
            ScrollView(.horizontal) {
                LazyHStack(spacing: 40) {
                    ForEach(history.entries) { entry in
                        let channel = channels.first { $0.id == entry.video.channel }
                        VideoCard(link: entry.video, subtitle: resumeText(entry, channel), channel: channel,
                                  progress: entry.progress ?? 0.05) { playing = entry.video }
                            .frame(width: 400)
                    }
                }.padding(.vertical, 24).padding(.horizontal, 8)
            }.scrollClipDisabled()
        }
    }

    private func resumeText(_ entry: ResumeEntry, _ channel: Channel?) -> String {
        let left = entry.duration.map { max(0, $0 - entry.seconds) }
        let time = left.map { "Осталось \(Format.count(max(1, Int($0 / 60)), "минута", "минуты", "минут"))" }
            ?? "С \(Int(entry.seconds / 60)) мин"
        return [channel?.name, time].compactMap { $0 }.joined(separator: " · ")
    }

    private var guestSection: some View {
        VStack(alignment: .leading, spacing: 30) {
            SectionTitle(title: "Открытые каналы", icon: "play.rectangle.fill")
            NavigationLink(value: Route.channel("boosty")) {
                ChannelTile(slug: "boosty", channel: nil, fallbackTitle: "Канал команды Boosty")
            }
            .buttonStyle(.card)
            .frame(width: 620)
            .accessibilityLabel("Канал команды Boosty")
            Text("Откройте канал по имени из адреса boosty.to, чтобы посмотреть доступные видео.").foregroundStyle(.secondary)
        }
    }
}

private struct OpenChannel: View {
    @State private var input = ""
    let open: (String) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 30) {
            Text("Открыть канал").font(.largeTitle.bold())
            Text("Введите имя автора из адреса boosty.to или ссылку на канал.").foregroundStyle(.secondary)
            TextField("Имя канала", text: $input)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .onSubmit { if let slug = channelSlug(input) { open(slug) } }
            Button("Открыть") { if let slug = channelSlug(input) { open(slug) } }.disabled(channelSlug(input) == nil)
        }.frame(maxWidth: 850, alignment: .leading)
    }
}

/// A channel card: cover (or the channel colour), avatar, name and audience.
private struct ChannelTile: View {
    let slug: String
    let channel: Channel?
    var fallbackTitle: String?
    var live = false
    @EnvironmentObject var service: Service
    @State private var loaded: Channel?
    var body: some View {
        let info = channel ?? loaded
        VStack(alignment: .leading, spacing: 0) {
            ZStack(alignment: .bottomLeading) {
                ChannelBackdrop(url: info?.coverUrl, seed: slug)
                LinearGradient(colors: [.clear, .black.opacity(0.55)], startPoint: .center, endPoint: .bottom)
                ChannelAvatar(name: info?.name ?? fallbackTitle ?? slug, url: info?.avatarUrl, seed: slug, size: 96)
                    .padding(22)
                if live { LiveBadge().padding(18).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing) }
            }
            .aspectRatio(2.6, contentMode: .fit)
            VStack(alignment: .leading, spacing: 6) {
                Text(fallbackTitle ?? info?.name ?? slug).font(.headline).lineLimit(1)
                Text(audience(info)).font(.caption).foregroundStyle(.secondary).lineLimit(1)
            }.padding(.horizontal, 22).padding(.vertical, 18)
        }
        .task(id: slug) {
            guard channel == nil, loaded == nil else { return }
            loaded = try? await service.get(["v1","blog",slug])
        }
    }
    private func audience(_ info: Channel?) -> String {
        if let subscribers = info?.count?.subscribers, subscribers > 0 {
            return Format.count(subscribers, "подписчик", "подписчика", "подписчиков")
        }
        return "boosty.to/" + slug
    }
}

private struct ChannelList: View {
    let preloaded: [Channel]
    let lives: [String: LiveStream]
    @EnvironmentObject var service: Service
    @State private var channels: [Channel] = []
    @State private var error = ""
    @State private var loading = true
    @State private var retry = 0
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 36) {
                HStack(alignment: .firstTextBaseline, spacing: 20) {
                    Text("Мои каналы").font(.largeTitle.bold())
                    if !channels.isEmpty { Text(String(channels.count)).font(.title3).foregroundStyle(.secondary) }
                }
                if loading && channels.isEmpty { ProgressView() }
                else if !error.isEmpty { Text(error); Button("Повторить") { retry += 1 } }
                else if channels.isEmpty { Text("В аккаунте пока нет подписок на каналы.").foregroundStyle(.secondary) }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 480), spacing: 44)], alignment: .leading, spacing: 50) {
                    ForEach(channels) { channel in
                        NavigationLink(value: Route.channel(channel.id)) {
                            ChannelTile(slug: channel.id, channel: channel, live: lives[channel.id] != nil)
                        }
                        .buttonStyle(.card)
                        .accessibilityLabel(channel.name)
                    }
                }
            }.frame(maxWidth: .infinity, alignment: .leading).padding(40)
        }
        .background(AppBackground())
        .task(id: retry) {
            if channels.isEmpty { channels = preloaded }
            loading = true
            error = ""
            defer { loading = false }
            do { channels = try await service.channels() }
            catch { if !Task.isCancelled && channels.isEmpty { self.error = error.localizedDescription } }
        }
    }
}

private struct ChannelScreen: View {
    let slug: String
    let known: Channel?
    @Binding var playing: VideoLink?
    @EnvironmentObject var service: Service
    @State private var info: Channel?
    @State private var tags: [Tag] = []
    @State private var tag: Tag?
    @State private var search = ""
    @State private var editSearch = false
    @State private var selectTag = false
    @State private var tagsError = ""
    @State private var tagAttempt = 0
    @State private var live: LiveStream?
    @State private var notice: String?
    var body: some View {
        let channel = info ?? known
        let tint = Theme.tint(for: slug)
        ZStack(alignment: .top) {
            AppBackground(tint: tint)
            // The cover stays put while the page scrolls over it, fading into the background.
            ChannelBackdrop(url: channel?.coverUrl, seed: slug)
                .overlay(Color.black.opacity(0.22))
                .overlay(LinearGradient(colors: [Theme.ink.opacity(0.85), Theme.ink.opacity(0.3), .clear], startPoint: .leading, endPoint: .trailing))
                .frame(height: 700)
                .mask(LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black.opacity(0.8), location: 0.4),
                                             .init(color: .black.opacity(0.3), location: 0.75), .init(color: .clear, location: 1)],
                                     startPoint: .top, endPoint: .bottom))
                .ignoresSafeArea()
            ScrollView {
                VStack(alignment: .leading, spacing: 40) {
                    hero(channel)
                    if let live {
                        VStack(alignment: .leading, spacing: 20) {
                            SectionTitle(title: "Сейчас в эфире", icon: "dot.radiowaves.left.and.right")
                            LiveCard(stream: live, channel: nil, slug: slug) {
                                if live.hasAccess { playing = VideoLink(stream: live, channel: slug) }
                                else { notice = "Для просмотра эфира нужна подписка на этого автора." }
                            }.frame(width: 720)
                        }.padding(.vertical, 10)
                    }
                    HStack(spacing: 30) {
                        Button { editSearch = true } label: { Label(search.isEmpty ? "Поиск" : search, systemImage: "magnifyingglass").lineLimit(1) }
                        Button { selectTag = true } label: { Label(tag?.title ?? "Все теги", systemImage: "tag") }
                        if tag != nil || !search.isEmpty { Button("Сбросить") { tag = nil; search = "" } }
                    }
                    PostList(channel: slug, tag: tag, search: search, playing: $playing)
                        .id(FilterKey(slug: slug, tag: tag?.id, search: search))
                }.frame(maxWidth: .infinity, alignment: .leading).padding(40)
            }
        }
        .task(id: slug) {
            if let loaded: Channel = try? await service.get(["v1","blog",slug]) { info = loaded }
        }
        .task(id: slug) {
            while !Task.isCancelled {
                let stream = try? await service.liveStream(slug)
                withAnimation { live = stream?.isOnline == true ? stream : nil }
                try? await Task.sleep(for: .seconds(60))
            }
        }
        .alert("Прямой эфир", isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) {
            Button("Закрыть") { notice = nil }
        } message: { Text(notice ?? "") }
        .sheet(isPresented: $editSearch) { SearchSheet(initial: search) { search = $0 } }
        .sheet(isPresented: $selectTag) {
            VStack(alignment: .leading) {
                Text("Теги канала").font(.title.bold())
                if !tagsError.isEmpty { Text(tagsError); Button("Повторить") { tagAttempt += 1 } }
                List {
                    Button { tag = nil; selectTag = false } label: { TagChoice(name: "Все теги", selected: tag == nil) }
                    ForEach(tags) { item in
                        Button { tag = item; selectTag = false } label: { TagChoice(name: item.title, selected: item.id == tag?.id) }
                    }
                }
            }.padding(60)
            .onExitCommand { selectTag = false }
            .task(id: tagAttempt) {
                do {
                    tagsError = ""
                    let page: Page<Tag> = try await service.get(["v1","blog",slug,"post","tag",""])
                    tags = page.data
                } catch { if !Task.isCancelled { tagsError = error.localizedDescription } }
            }
        }
    }

    private func hero(_ channel: Channel?) -> some View {
        HStack(alignment: .center, spacing: 44) {
            ChannelAvatar(name: channel?.name ?? slug, url: channel?.avatarUrl, seed: slug, size: 210)
                .shadow(color: .black.opacity(0.5), radius: 30, y: 16)
            VStack(alignment: .leading, spacing: 16) {
                Text(channel?.name ?? slug)
                    .font(.system(size: 66, weight: .heavy, design: .rounded))
                    .lineLimit(1).minimumScaleFactor(0.5)
                    .shadow(color: .black.opacity(0.6), radius: 12)
                HStack(spacing: 28) {
                    if let subscribers = channel?.count?.subscribers, subscribers > 0 {
                        Label(Format.count(subscribers, "подписчик", "подписчика", "подписчиков"), systemImage: "person.2.fill")
                    }
                    if let posts = channel?.count?.posts, posts > 0 {
                        Label(Format.count(posts, "публикация", "публикации", "публикаций"), systemImage: "square.stack.fill")
                    }
                    Label("boosty.to/" + slug, systemImage: "link")
                }
                .font(.callout).foregroundStyle(.white.opacity(0.75))
                if let about = channel?.about {
                    Text(about).font(.callout).foregroundStyle(.white.opacity(0.8)).lineLimit(3)
                        .frame(maxWidth: 1150, alignment: .leading)
                }
            }
        }
        .padding(.top, 150).padding(.bottom, 10)
        .accessibilityElement(children: .combine)
    }
    private struct FilterKey: Hashable { let slug: String; let tag: Int?; let search: String }
}

private struct TagChoice: View {
    let name: String
    let selected: Bool
    var body: some View {
        HStack { Text(name); Spacer(); if selected { Image(systemName: "checkmark") } }
            .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private struct SearchSheet: View {
    @Environment(\.dismiss) var dismiss
    @State var text: String
    let apply: (String) -> Void
    init(initial: String, apply: @escaping (String) -> Void) { _text = State(initialValue: initial); self.apply = apply }
    var body: some View {
        VStack(alignment: .leading, spacing: 28) {
            Text("Поиск по каналу").font(.title.bold())
            TextField("Название видео", text: $text).onSubmit { finish() }
            HStack { Button("Найти") { finish() }; Button("Отмена") { dismiss() } }
        }.frame(maxWidth: 840)
        .onExitCommand { dismiss() }
    }
    func finish() { apply(text.trimmingCharacters(in: .whitespacesAndNewlines)); dismiss() }
}

private struct PostList: View {
    let channel: String?
    let tag: Tag?
    let search: String
    @Binding var playing: VideoLink?
    @EnvironmentObject var service: Service
    @State private var items: [Post] = []
    @State private var cursor: String?
    @State private var loading = true
    @State private var error = ""
    @State private var attempt = 0
    @State private var notice: String?
    var body: some View {
        VStack(alignment: .leading, spacing: 32) {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 380), spacing: 44)], alignment: .leading, spacing: 52) {
                ForEach(items) { post in
                    let link = VideoLink(post, channel: channel ?? post.blog?.id ?? "")
                    VideoCard(link: link, subtitle: subtitle(post), channel: channel == nil ? post.blog : nil,
                              locked: post.hasAccess != true, duration: post.duration,
                              processing: post.isWaitingVideo == true) {
                        if post.hasAccess != true { notice = "Для просмотра нужна подписка на этого автора." }
                        else if post.isWaitingVideo == true { notice = "Авторское видео ещё обрабатывается." }
                        else { playing = link }
                    }
                    // Reaching the last rows asks for the next page; the grid is
                    // lazy, so this fires as focus scrolls down to them.
                    .onAppear { if nearEnd(post) { loadMore() } }
                }
            }
            if loading { ProgressView().frame(maxWidth: .infinity).padding(.vertical, 20) }
            else if !error.isEmpty {
                VStack(alignment: .leading, spacing: 20) {
                    Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(.secondary)
                    Button("Повторить") { attempt += 1 }
                }
            }
            else if items.isEmpty {
                Label("Видео не найдены", systemImage: "film.stack").font(.title3).foregroundStyle(.secondary)
            }
        }
        .task(id: attempt) {
            loading = true
            error = ""
            defer { loading = false }
            do {
                // A page can add nothing new (duplicates, posts without a channel).
                // Nothing new would appear to trigger the next load, so keep going here.
                var rounds = 0
                repeat {
                    let (page, next) = try await service.posts(channel: channel, tag: tag, search: search, after: cursor)
                    try Task.checkCancellation()
                    var ids = Set(items.map(\.id))
                    let fresh = page.filter { (channel != nil || $0.blog?.id.isEmpty == false) && ids.insert($0.id).inserted }
                    items += fresh
                    cursor = next
                    if !fresh.isEmpty { break }
                    rounds += 1
                } while cursor != nil && rounds < 5
            } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        }
        .alert("Просмотр", isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) {
            Button("Закрыть") { notice = nil }
        } message: { Text(notice ?? "") }
    }
    /// True for posts in roughly the last two rows of the grid.
    private func nearEnd(_ post: Post) -> Bool {
        items.suffix(8).contains { $0.id == post.id }
    }
    /// Starts the next page unless one is loading, the feed has ended, or the
    /// last attempt failed (then the "Повторить" button takes over).
    private func loadMore() {
        guard !loading, cursor != nil, error.isEmpty else { return }
        attempt += 1
    }
    private func subtitle(_ post: Post) -> String {
        let date = post.published.map(Format.ago)
        if channel == nil { return [post.blog?.name, date].compactMap { $0 }.joined(separator: " · ") }
        return date ?? ""
    }
}

private struct VideoCard: View {
    let link: VideoLink
    var subtitle = ""
    var channel: Channel?
    var locked = false
    var duration: Double?
    var processing = false
    var progress: Double?
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 0) {
                ZStack(alignment: .bottom) {
                    Poster(url: link.image, icon: "play.rectangle")
                    LinearGradient(colors: [.clear, .black.opacity(0.55)], startPoint: .center, endPoint: .bottom)
                    VStack {
                        HStack {
                            if locked { Badge(text: "Подписка", icon: "lock.fill") }
                            else if processing { Badge(text: "Обрабатывается", icon: "hourglass") }
                            Spacer()
                        }
                        Spacer()
                        HStack { Spacer(); if let duration { Badge(text: Format.duration(duration)) } }
                    }.padding(14)
                    if let progress {
                        GeometryReader { frame in
                            ZStack(alignment: .leading) {
                                Rectangle().fill(.white.opacity(0.25))
                                Rectangle().fill(Theme.amber).frame(width: frame.size.width * progress)
                            }
                        }.frame(height: 7)
                    }
                }
                .aspectRatio(16/9, contentMode: .fit)
                .saturation(locked ? 0.35 : 1)
                VStack(alignment: .leading, spacing: 12) {
                    Text(link.name).font(.headline).lineLimit(2, reservesSpace: true)
                    if channel != nil || !subtitle.isEmpty {
                        HStack(spacing: 12) {
                            if let channel { ChannelAvatar(channel, size: 36) }
                            Text(subtitle).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                        }
                    }
                }.padding(18)
            }
        }.buttonStyle(.card)
    }
}

/// A broadcast card: picture with the live mark and viewer count, title,
/// channel and how long it has been on.
private struct LiveCard: View {
    let stream: LiveStream
    let channel: Channel?
    let slug: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 0) {
                ZStack {
                    RemoteFill(url: stream.thumbnail, maxPixel: 1280) { ChannelBackdrop(url: nil, seed: slug) }
                    LinearGradient(colors: [.clear, .black.opacity(0.55)], startPoint: .center, endPoint: .bottom)
                    VStack {
                        HStack {
                            LiveBadge()
                            Spacer()
                            if !stream.hasAccess { Badge(text: "Подписка", icon: "lock.fill") }
                        }
                        Spacer()
                        HStack {
                            if let viewers = stream.viewers {
                                Badge(text: Format.count(viewers, "зритель", "зрителя", "зрителей"), icon: "eye.fill")
                            }
                            Spacer()
                            Image(systemName: "play.circle.fill").font(.system(size: 54)).foregroundStyle(.white.opacity(0.9))
                        }
                    }.padding(16)
                }
                .aspectRatio(16/9, contentMode: .fit)
                VStack(alignment: .leading, spacing: 12) {
                    Text(stream.name).font(.headline).lineLimit(2, reservesSpace: true)
                    HStack(spacing: 12) {
                        if let channel { ChannelAvatar(channel, size: 36) }
                        Text([channel?.name, stream.started.map { "в эфире " + Format.elapsed(since: $0) }]
                                .compactMap { $0 }.joined(separator: " · "))
                            .font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    }
                }.padding(18)
            }
        }
        .buttonStyle(.card)
        .accessibilityLabel("Прямой эфир: " + stream.name)
    }
}
