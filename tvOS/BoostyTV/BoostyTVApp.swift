import SwiftUI

@main struct BoostyTVApp: App {
    @StateObject private var service = Service()
    var body: some Scene {
        WindowGroup {
            Root().environmentObject(service)
                .preferredColorScheme(.dark)
                .tint(Theme.amber)
        }
    }
}

enum Theme {
    static let amber = Color(red: 0.96, green: 0.65, blue: 0.14)
    static let surface = Color(red: 0.09, green: 0.10, blue: 0.12)
}

private struct Root: View {
    @EnvironmentObject var service: Service
    @State private var guest = false

    var body: some View {
        Group {
            if service.account != nil || guest {
                LibraryView(owner: service.account?.device ?? "guest", exit: {
                    do { try service.logout(); guest = false }
                    catch { service.accountError = error.localizedDescription }
                })
                .id(service.account?.device ?? "guest")
            } else {
                NavigationStack {
                    HStack(spacing: 100) {
                        VStack(alignment: .leading, spacing: 28) {
                            Image(systemName: "play.fill").font(.system(size: 96)).foregroundStyle(Theme.amber).accessibilityHidden(true)
                            Text("Boosty TV").font(.system(size: 90, weight: .bold))
                            Text("Видео ваших авторов на Apple TV").font(.title3).foregroundStyle(.secondary)
                        }
                        Spacer()
                        VStack(alignment: .leading, spacing: 32) {
                            Text("Вход").font(.title.bold())
                            // QR first: it works for every account, including
                            // Google, YouTube and Twitch ones. Phone sign-in only
                            // works when a number is linked, which new Boosty
                            // accounts cannot do.
                            NavigationLink { QRLogin() } label: {
                                Label("С телефона или компьютера", systemImage: "qrcode")
                            }
                            NavigationLink { PhoneLogin() } label: {
                                Label("По номеру телефона", systemImage: "phone")
                            }
                            Button { guest = true } label: {
                                Label("Открытые каналы", systemImage: "play.rectangle")
                            }
                            Text("Google, YouTube или Twitch — вход по QR-коду. Открытые видео можно смотреть без аккаунта.")
                                .foregroundStyle(.secondary).font(.caption)
                        }
                        .frame(width: 570, alignment: .leading)
                    }
                    .padding(.horizontal, 70)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(AppBackground())
                }
            }
        }
        .alert("Аккаунт", isPresented: Binding(get: { service.accountError != nil }, set: { if !$0 { service.accountError = nil } })) {
            Button("Закрыть") { service.accountError = nil }
        } message: { Text(service.accountError ?? "") }
    }
}

private struct PhoneLogin: View {
    @EnvironmentObject var service: Service
    @State private var phone = ""
    @State private var sms = ""
    @State private var challenge: Challenge?
    @State private var device = UUID().uuidString.lowercased()
    @State private var busy = false
    @State private var error = ""
    @State private var task: Task<Void, Never>?
    var number: String? {
        var digits = phone.filter { $0.isASCII && $0.isNumber }
        guard (8...15).contains(digits.count) else { return nil }
        if !phone.hasPrefix("+"), digits.count == 11, digits.hasPrefix("8") { digits = "7" + digits.dropFirst() }
        return "+" + digits
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 30) {
            Text(challenge == nil ? "Вход по телефону" : "Код подтверждения").font(.largeTitle.bold())
            if let challenge {
                Text(challenge.sentTransport?.lowercased() == "sms" ? "Введите код из SMS для \(number ?? phone)." : "Введите код, отправленный Boosty для \(number ?? phone).")
                TextField("Шестизначный код", text: $sms).keyboardType(.numberPad).textContentType(.oneTimeCode)
            } else {
                Text("Введите номер, привязанный к вашему аккаунту Boosty.").foregroundStyle(.secondary)
                TextField("+7", text: $phone).keyboardType(.phonePad).textContentType(.telephoneNumber).accessibilityLabel("Номер телефона")
            }
            if !error.isEmpty { Text(error).foregroundStyle(Theme.amber).font(.callout) }
            HStack(spacing: 25) {
                Button(challenge == nil ? "Получить код" : "Войти") { submit() }
                    .disabled(busy || number == nil || (challenge != nil && (sms.count != 6 || !sms.allSatisfy { $0.isASCII && $0.isNumber })))
                if challenge != nil {
                    Button("Изменить номер") { challenge = nil; sms = ""; error = "" }.disabled(busy)
                }
                if busy { ProgressView() }
            }
        }
        .frame(maxWidth: 850, alignment: .leading)
        .onDisappear { task?.cancel() }
    }
    private func submit() {
        guard let number, !busy else { return }
        busy = true
        error = ""
        task = Task { @MainActor in
            defer { busy = false }
            do {
                if let challenge { try await service.login(phone: number, sms: sms, challenge: challenge.code, device: device) }
                else { let response = try await service.requestCode(phone: number, device: device); try Task.checkCancellation(); challenge = response }
            } catch { if !Task.isCancelled { self.error = error.localizedDescription } }
        }
    }
}
