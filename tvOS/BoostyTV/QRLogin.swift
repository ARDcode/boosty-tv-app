import SwiftUI

/// QR sign-in: the Apple TV serves a pairing page on the home network, and the
/// browser on a phone or computer hands the Boosty session over. This is the
/// route for Google, YouTube and Twitch accounts, which cannot sign in on the
/// Apple TV itself because tvOS has no web browser engine.
struct QRLogin: View {
    @EnvironmentObject var service: Service
    @State private var server: PairingServer?
    @State private var phase: Phase = .starting
    @State private var lastRejection: String?

    enum Phase: Equatable {
        case starting
        case ready(PairingServer.Offer)
        case failed(String)
    }

    var body: some View {
        HStack(alignment: .center, spacing: 90) {
            code
                .frame(width: 460, height: 460)
                .accessibilityHidden(true)

            VStack(alignment: .leading, spacing: 28) {
                Text("Вход с телефона или компьютера").font(.largeTitle.bold())
                switch phase {
                case .starting:
                    Text("Готовим страницу входа…").foregroundStyle(.secondary)
                case .ready(let offer):
                    steps(offer)
                    if let lastRejection {
                        Text("Последняя попытка отклонена: \(lastRejection)")
                            .font(.callout)
                            .foregroundStyle(Theme.amber)
                    }
                case .failed(let message):
                    Text(message).foregroundStyle(Theme.amber)
                    Button("Повторить") { Task { await start() } }
                }
            }
            .frame(maxWidth: 900, alignment: .leading)
        }
        .padding(.horizontal, 70)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Theme.surface.ignoresSafeArea())
        .task { await start() }
        .onDisappear {
            // The page carries the pairing key; nothing may serve it once this
            // screen is gone.
            server?.stop()
            server = nil
        }
    }

    @ViewBuilder private var code: some View {
        switch phase {
        case .ready(let offer):
            if let image = QRCode.image(for: offer.url) {
                // White plate: scanners need a light quiet zone, and the
                // screen behind is near-black.
                Image(decorative: image, scale: 1)
                    .interpolation(.none)
                    .resizable()
                    .scaledToFit()
                    .padding(28)
                    .background(Color.white, in: RoundedRectangle(cornerRadius: 28))
            }
        case .starting:
            ProgressView()
        case .failed:
            Image(systemName: "wifi.exclamationmark")
                .font(.system(size: 120))
                .foregroundStyle(Theme.amber)
        }
    }

    private func steps(_ offer: PairingServer.Offer) -> some View {
        VStack(alignment: .leading, spacing: 22) {
            Text("1. Отсканируйте QR-код камерой телефона или откройте на компьютере адрес:")
            // Must stay readable in full: someone types it on a computer. tvOS
            // text styles are large, so shrink to fit rather than truncate
            // (a "…" here hid the port and path).
            Text(offer.url)
                .font(.title3.monospaced())
                .lineLimit(1)
                .minimumScaleFactor(0.5)
                .foregroundStyle(Theme.amber)
            Text("2. Нажмите «Войти через Google» (или YouTube, Twitch) и войдите в аккаунт.")
            Text("3. Скопируйте адрес страницы Boosty, которая откроется после входа, и вставьте его на странице подключения.")
            Text("Не закрывайте этот экран: после входа приложение откроется само.")
                .foregroundStyle(.secondary)
            Text("Телефон или компьютер должен быть в той же сети, что и Apple TV.")
                .font(.callout)
                .foregroundStyle(.secondary)
        }
    }

    private func start() async {
        server?.stop()
        phase = .starting
        lastRejection = nil
        let pairing = PairingServer(
            onPaired: { account in
                do { try service.adopt(account) }
                catch { phase = .failed(error.localizedDescription) }
            },
            onRejected: { reason in lastRejection = reason },
            exchange: { [service] code, device in try await service.exchange(code, device: device) })
        server = pairing
        do {
            phase = .ready(try await pairing.start())
        } catch {
            pairing.stop()
            if server === pairing { server = nil }
            phase = .failed(error.localizedDescription)
        }
    }
}
