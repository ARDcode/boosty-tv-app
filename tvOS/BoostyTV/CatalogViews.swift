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
    var exit: () -> Void

    init(owner: String, exit: @escaping () -> Void) {
        _history = StateObject(wrappedValue: History(owner: owner))
        self.exit = exit
    }
    var body: some View {
        NavigationStack(path: $path) {
            ScrollView {
                VStack(alignment: .leading, spacing: 38) {
                    Text("Boosty TV").font(.largeTitle.bold())
                    HStack(spacing: 30) {
                        if service.account != nil {
                            NavigationLink("Мои каналы", value: Route.subscriptions)
                        }
                        NavigationLink("Открыть канал", value: Route.openChannel)
                        Button(service.account == nil ? "Войти" : "Выйти") {
                            if service.account == nil { exit() } else { confirmExit = true }
                        }
                    }
                    if !history.entries.isEmpty {
                        Text("Продолжить просмотр").font(.title2.bold())
                        ScrollView(.horizontal) {
                            LazyHStack(spacing: 34) {
                                ForEach(history.entries) { entry in
                                    VideoCard(link: entry.video, detail: "С \(Int(entry.seconds / 60)) мин") { playing = entry.video }
                                        .frame(width: 360)
                                }
                            }.padding(24)
                        }.scrollClipDisabled()
                    }
                    if service.account != nil {
                        Text("Видео из подписок").font(.title2.bold())
                        PostList(channel: nil, tag: nil, search: "", playing: $playing)
                    } else {
                        Text("Открытые каналы").font(.title2.bold())
                        NavigationLink("Канал команды Boosty", value: Route.channel("boosty"))
                        Text("Откройте канал по имени из адреса boosty.to, чтобы посмотреть доступные видео.").foregroundStyle(.secondary)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading).padding(40)
            }
            .navigationDestination(for: Route.self) { route in
                switch route {
                case .openChannel: OpenChannel { path.append(.channel($0)) }
                case .subscriptions: ChannelList()
                case .channel(let slug): ChannelScreen(slug: slug, playing: $playing)
                }
            }
        }
        .fullScreenCover(item: $playing) { link in
            PlaybackScreen(link: link).environmentObject(history).environmentObject(service)
        }
        .alert("Выйти из аккаунта Boosty?", isPresented: $confirmExit) {
            Button("Отмена", role: .cancel) {}
            Button("Выйти", role: .destructive) { exit() }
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

private struct ChannelList: View {
    @EnvironmentObject var service: Service
    @State private var channels: [Channel] = []
    @State private var error = ""
    @State private var loading = true
    @State private var retry = 0
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 32) {
                Text("Мои каналы").font(.largeTitle.bold())
                if loading { ProgressView() }
                else if !error.isEmpty { Text(error); Button("Повторить") { retry += 1 } }
                else if channels.isEmpty { Text("В аккаунте пока нет подписок на каналы.") }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 380), spacing: 32)], alignment: .leading, spacing: 32) {
                    ForEach(channels) { channel in
                        NavigationLink(value: Route.channel(channel.id)) {
                            HStack {
                                Poster(url: channel.owner?.avatarUrl, icon: "person.crop.circle")
                                    .frame(width: 72, height: 72).clipShape(Circle())
                                Text(channel.name).lineLimit(2)
                                Spacer()
                            }
                        }
                    }
                }
            }.frame(maxWidth: .infinity, alignment: .leading).padding(40)
        }
        .task(id: retry) {
            loading = true
            error = ""
            defer { loading = false }
            do { channels = try await service.channels() }
            catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        }
    }
}

private struct ChannelScreen: View {
    let slug: String
    @Binding var playing: VideoLink?
    @EnvironmentObject var service: Service
    @State private var heading: String?
    @State private var tags: [Tag] = []
    @State private var tag: Tag?
    @State private var search = ""
    @State private var editSearch = false
    @State private var selectTag = false
    @State private var tagsError = ""
    @State private var tagAttempt = 0
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 36) {
                Text(heading ?? slug).font(.largeTitle.bold())
                HStack(spacing: 30) {
                    Button { editSearch = true } label: { Label(search.isEmpty ? "Поиск" : search, systemImage: "magnifyingglass").lineLimit(1) }
                    Button { selectTag = true } label: { Label(tag?.title ?? "Все теги", systemImage: "tag") }
                    if tag != nil || !search.isEmpty { Button("Сбросить") { tag = nil; search = "" } }
                }
                PostList(channel: slug, tag: tag, search: search, playing: $playing)
                    .id(FilterKey(slug: slug, tag: tag?.id, search: search))
            }.frame(maxWidth: .infinity, alignment: .leading).padding(40)
        }
        .task(id: slug) {
            let channel: Channel? = try? await service.get(["v1","blog",slug])
            heading = channel?.name
        }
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
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 350), spacing: 36)], alignment: .leading, spacing: 40) {
                ForEach(items) { post in
                    let link = VideoLink(post, channel: channel ?? post.blog?.id ?? "")
                    VideoCard(link: link, detail: post.hasAccess == true ? (post.blog?.name ?? "") : "Нужна подписка") {
                        if post.hasAccess != true { notice = "Для просмотра нужна подписка на этого автора." }
                        else if post.isWaitingVideo == true { notice = "Авторское видео ещё обрабатывается." }
                        else { playing = link }
                    }
                }
            }
            if loading { ProgressView() }
            else if !error.isEmpty { Text(error); Button("Повторить") { attempt += 1 } }
            else if items.isEmpty { Text("Видео не найдены").foregroundStyle(.secondary) }
            else if cursor != nil { Button("Показать ещё") { attempt += 1 } }
        }
        .task(id: attempt) {
            loading = true
            error = ""
            defer { loading = false }
            do {
                let (page, next) = try await service.posts(channel: channel, tag: tag, search: search, after: cursor)
                try Task.checkCancellation()
                var ids = Set(items.map(\.id))
                items += page.filter { (channel != nil || $0.blog?.id.isEmpty == false) && ids.insert($0.id).inserted }
                cursor = next
            } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        }
        .alert("Просмотр", isPresented: Binding(get: { notice != nil }, set: { if !$0 { notice = nil } })) {
            Button("Закрыть") { notice = nil }
        } message: { Text(notice ?? "") }
    }
}

struct Poster: View {
    let url: URL?
    let icon: String
    var body: some View {
        GeometryReader { frame in
            ZStack {
                Theme.surface
                AsyncImage(url: url) { image in image.resizable().scaledToFill() } placeholder: {
                    Image(systemName: icon).foregroundStyle(.secondary).font(.title)
                }
            }.frame(width: frame.size.width, height: frame.size.height).clipped()
        }.accessibilityHidden(true)
    }
}

private struct VideoCard: View {
    let link: VideoLink
    let detail: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 8) {
                Poster(url: link.image, icon: "play.rectangle").aspectRatio(16/9, contentMode: .fit)
                VStack(alignment: .leading, spacing: 4) {
                    Text(link.name).font(.headline).lineLimit(2)
                    if !detail.isEmpty { Text(detail).font(.caption).lineLimit(1) }
                }.padding(.horizontal, 14).padding(.bottom, 14)
            }
        }.buttonStyle(.card)
    }
}
