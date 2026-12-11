import AVKit
import SwiftUI

struct PlaybackScreen: View {
    let link: VideoLink
    @EnvironmentObject var service: Service
    @EnvironmentObject var history: History
    @Environment(\.dismiss) var dismiss
    @State private var sources: [Rendition] = []
    @State private var error = ""
    @State private var attempt = 0
    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            if !error.isEmpty {
                VStack(spacing: 30) {
                    Text(link.name).font(.title)
                    Text(error).multilineTextAlignment(.center)
                    HStack { Button("Повторить") { attempt += 1 }; Button("Назад") { dismiss() } }
                }.frame(maxWidth: 1000)
            } else if !sources.isEmpty {
                NativePlayer(link: link, sources: sources, history: history) { message in error = message }
                    .ignoresSafeArea()
            } else { ProgressView(link.isLive ? "Подключаемся к эфиру…" : "Открываем видео…") }
        }
        .onExitCommand { dismiss() }
        .task(id: attempt) {
            error = ""
            sources = []
            do {
                if link.isLive {
                    guard let stream = try await service.liveStream(link.channel), stream.isOnline else {
                        throw BoostyError("Эфир уже закончился.")
                    }
                    guard stream.hasAccess else { throw BoostyError("Для просмотра эфира нужна подписка на этого автора.") }
                    guard !stream.sources.isEmpty else {
                        throw BoostyError("Boosty не прислал ссылку на эфир в формате для Apple TV (\(stream.formats)).")
                    }
                    sources = stream.sources
                    return
                }
                let post: Post = try await service.get(["v1","blog",link.channel,"post",link.post],
                    query: [URLQueryItem(name: "comments_limit", value: "0"),URLQueryItem(name: "reply_limit", value: "0")])
                guard post.hasAccess == true && post.visible else { throw BoostyError("У вашего аккаунта нет доступа к этому видео.") }
                guard !post.sources.isEmpty else { throw BoostyError("У публикации пока нет готового видео в формате для Apple TV.") }
                sources = post.sources
            } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        }
    }
}

private struct NativePlayer: UIViewControllerRepresentable {
    let link: VideoLink
    let sources: [Rendition]
    let history: History
    let report: (String) -> Void
    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let controller = AVPlayerViewController()
        context.coordinator.attach(controller)
        return controller
    }
    func updateUIViewController(_ controller: AVPlayerViewController, context: Context) {}
    static func dismantleUIViewController(_ controller: AVPlayerViewController, coordinator: Coordinator) {
        coordinator.stop()
    }

    @MainActor final class Coordinator {
        let owner: NativePlayer
        let player = AVPlayer()
        weak var controller: AVPlayerViewController?
        var status: NSKeyValueObservation?
        var transportStatus: NSKeyValueObservation?
        var notifications: [NSObjectProtocol] = []
        var timer: Any?
        var resume: Double
        var selected = 0
        var failed = Set<Int>()
        var ended = false
        var ready = false
        init(_ owner: NativePlayer) {
            self.owner = owner
            resume = owner.link.isLive ? 0 : owner.history.entries.first { $0.id == owner.link.id }?.seconds ?? 0
        }
        func attach(_ view: AVPlayerViewController) {
            controller = view
            view.player = player
            view.view.accessibilityIdentifier = "BoostyPlayer"
            transportStatus = player.observe(\.timeControlStatus, options: [.initial, .new]) { [weak view] player, _ in
                let state = player.timeControlStatus
                Task { @MainActor in
                    view?.view.accessibilityValue = state == .playing ? "Воспроизводится" : state == .paused ? "На паузе" : "Загрузка"
                }
            }
            player.preventsDisplaySleepDuringVideoPlayback = true
            view.speeds = AVPlaybackSpeed.systemDefaultSpeeds
            timer = player.addPeriodicTimeObserver(forInterval: CMTime(seconds: 5, preferredTimescale: 600), queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.savePosition() }
            }
            let center = NotificationCenter.default
            notifications.append(center.addObserver(forName: UIApplication.willResignActiveNotification, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.savePosition() }
            })
            notifications.append(center.addObserver(forName: AVPlayerItem.didPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] note in
                MainActor.assumeIsolated {
                    guard let self, let item = note.object as? AVPlayerItem, item === self.player.currentItem else { return }
                    self.ended = true
                    self.owner.history.record(self.owner.link, 0, duration: item.duration.seconds, finished: true)
                }
            })
            notifications.append(center.addObserver(forName: AVPlayerItem.failedToPlayToEndTimeNotification, object: nil, queue: .main) { [weak self] note in
                MainActor.assumeIsolated {
                    guard let self, let item = note.object as? AVPlayerItem, item === self.player.currentItem else { return }
                    self.fallback()
                }
            })
            start(0, play: true)
        }
        func start(_ index: Int, play: Bool) {
            guard let url = owner.sources[index].address else { return }
            savePosition()
            ready = false
            ended = false
            selected = index
            status = nil
            let item = AVPlayerItem(url: url)
            let title = AVMutableMetadataItem()
            title.identifier = .commonIdentifierTitle
            title.value = owner.link.name as NSString
            title.extendedLanguageTag = "und"
            item.externalMetadata = [title]
            player.replaceCurrentItem(with: item)
            updateMenu()
            status = item.observe(\.status, options: [.initial,.new]) { [weak self] item, _ in
                Task { @MainActor in
                    guard let self, item === self.player.currentItem else { return }
                    switch item.status {
                    case .readyToPlay:
                        guard !self.ready else { return }
                        let time = self.resume
                        if time > 0 && (!item.duration.seconds.isFinite || time < item.duration.seconds - 3) {
                            await self.player.seek(to: CMTime(seconds: time, preferredTimescale: 600))
                        }
                        guard item === self.player.currentItem else { return }
                        self.ready = true
                        if play { self.player.play() }
                    case .failed: self.fallback()
                    default: break
                    }
                }
            }
        }
        func fallback() {
            failed.insert(selected)
            if let index = owner.sources.indices.first(where: { !failed.contains($0) }) { start(index, play: true) }
            else { owner.report(owner.link.isLive
                ? "Не удалось подключиться к эфиру. Возможно, он только что закончился — повторите."
                : "Не удалось воспроизвести доступные варианты видео. Проверьте подключение и повторите.") }
        }
        func updateMenu() {
            let actions = owner.sources.indices.map { index in
                UIAction(title: owner.sources[index].label, state: index == selected ? .on : .off) { [weak self] _ in
                    guard let self, index != selected else { return }
                    failed.removeAll()
                    start(index, play: player.timeControlStatus != .paused)
                }
            }
            controller?.transportBarCustomMenuItems = actions.count > 1
                ? [UIMenu(title: "Качество", image: UIImage(systemName: "slider.horizontal.3"), children: actions)] : []
        }
        func savePosition() {
            guard !owner.link.isLive, ready, !ended, let item = player.currentItem, item.currentTime().seconds.isFinite else { return }
            resume = item.currentTime().seconds
            owner.history.record(owner.link, resume, duration: item.duration.seconds)
        }
        func stop() {
            savePosition()
            status = nil
            transportStatus = nil
            notifications.forEach(NotificationCenter.default.removeObserver)
            notifications = []
            if let timer { player.removeTimeObserver(timer); self.timer = nil }
            player.pause()
            player.replaceCurrentItem(with: nil)
        }
    }
}
