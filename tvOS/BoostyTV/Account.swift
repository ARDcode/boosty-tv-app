import Foundation
import Security

struct Account: Codable, Equatable {
    let device: String
    let access: String
    let refresh: String
    let expires: Date
}

enum Vault {
    static let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "ru.ardcode.boostytv.account",
        kSecAttrAccount as String: "boosty"
    ]
    static func read() throws -> Account? {
        var item: CFTypeRef?
        let options = query.merging([kSecReturnData as String: true]) { _, new in new }
        let status = SecItemCopyMatching(options as CFDictionary, &item)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let data = item as? Data else { throw failure }
        return try JSONDecoder().decode(Account.self, from: data)
    }
    static let failure = BoostyError("Apple TV не удалось открыть защищённое хранилище аккаунта.")
    static func save(_ account: Account?) throws {
        guard let account else {
            let status = SecItemDelete(query as CFDictionary)
            guard status == errSecSuccess || status == errSecItemNotFound else { throw failure }
            return
        }
        let data = try JSONEncoder().encode(account)
        let value = [kSecValueData as String: data]
        let status = SecItemUpdate(query as CFDictionary, value as CFDictionary)
        if status == errSecSuccess { return }
        guard status == errSecItemNotFound else { throw failure }
        var item = query
        item[kSecValueData as String] = data
        item[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        guard SecItemAdd(item as CFDictionary, nil) == errSecSuccess else { throw failure }
    }
}

struct Challenge: Decodable {
    let code: String
    let sentTransport: String?
    struct Response: Decodable {
        struct Payload: Decodable { let phoneCode: Challenge }
        let data: Payload
    }
}

private struct Grant: Decodable {
    let access_token, refresh_token: String
    let expires_in: Double
    func account(device: String) throws -> Account {
        guard !access_token.isEmpty && !refresh_token.isEmpty && expires_in > 0 else {
            throw BoostyError("Boosty вернул неполные данные входа. Запросите код ещё раз.")
        }
        return Account(device: device, access: access_token, refresh: refresh_token, expires: Date().addingTimeInterval(expires_in))
    }
}

private struct HTTPFailure: LocalizedError {
    let status: Int
    let reason: String?
    var errorDescription: String? {
        switch (status, reason) {
        case (429, _), (_, "sms_gate_ratelimit"): return "Слишком много запросов. Повторите позже."
        case (_, "invalid_check"): return "Boosty требует проверку CAPTCHA. Попробуйте войти позже."
        case (_, "denied_phone_registration"): return "Boosty не нашёл аккаунт с этим номером."
        case (_, "denied_phone_prefix"): return "Вход с этим кодом страны недоступен."
        case (400, _): return "Boosty отклонил запрос. Проверьте введённые данные."
        case (401, _): return "Boosty отклонил данные входа."
        case (403, _): return "Boosty ограничил доступ к этой публикации."
        case (404, _): return "Канал или публикация не найдены."
        default: return "Boosty временно недоступен (HTTP \(status)). Попробуйте ещё раз."
        }
    }
}

private final class APIRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        let url = request.url
        completionHandler(url?.scheme == "https" && url?.host == "api.boosty.to" ? request : nil)
    }
}

@MainActor final class Service: ObservableObject {
    @Published private(set) var account: Account?
    @Published var accountError: String?
    private let client: URLSession
    private var refreshTask: Task<Account, Error>?
    init() {
        let config = URLSessionConfiguration.ephemeral
        config.httpShouldSetCookies = false
        config.timeoutIntervalForRequest = 25
        client = URLSession(configuration: config, delegate: APIRedirects(), delegateQueue: nil)
        do { account = try Vault.read() } catch { accountError = error.localizedDescription }
    }

    private func tokenForm<T: Decodable>(_ path: String, _ fields: [String: String], device: String, method: String) async throws -> T {
        let address = URL(string: "https://api.boosty.to/")!.appendingPathComponent(path)
        var request = URLRequest(url: address)
        request.httpMethod = method
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.setValue(device, forHTTPHeaderField: "X-From-Id")
        let values = fields.merging(["device_id":device, "device_os":"web"]) { current, _ in current }
        var form = URLComponents()
        form.queryItems = values.sorted { $0.key < $1.key }.map { URLQueryItem(name: $0.key, value: $0.value) }
        request.httpBody = form.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B").data(using: .utf8)
        return try await execute(request)
    }

    func requestCode(phone: String, device: String) async throws -> Challenge {
        let result: Challenge.Response = try await tokenForm("auth/phone/verification_code/send", ["phone":phone], device: device, method: "POST")
        guard !result.data.phoneCode.code.isEmpty else { throw BoostyError("Boosty не подтвердил отправку кода.") }
        return result.data.phoneCode
    }

    func login(phone: String, sms: String, challenge: String, device: String) async throws {
        let grant: Grant = try await tokenForm("auth/phone/verification_code/confirm", ["phone":phone, "code":challenge, "sms_code":sms], device: device, method: "PUT")
        try Task.checkCancellation()
        let new = try grant.account(device: device)
        try Vault.save(new)
        account = new
    }

    /// Exchanges a Google, YouTube or Twitch code captured on the pairing page
    /// for a session bound to this Apple TV's own device id. Matches the call
    /// boosty.to's redirect page makes. Does not store the result.
    func exchange(_ code: SocialCode, device: String) async throws -> Account {
        var parts = URLComponents(string: "https://api.boosty.to/oauth/\(code.provider.tokenPath)/token")!
        parts.queryItems = [URLQueryItem(name: "code", value: code.code),
                            URLQueryItem(name: "redirect_uri", value: SocialOAuth.redirectURI),
                            URLQueryItem(name: "state", value: "web:" + device)]
        // URLComponents leaves '+' and '/' alone; the code may contain both.
        parts.percentEncodedQuery = parts.percentEncodedQuery?
            .replacingOccurrences(of: "+", with: "%2B").replacingOccurrences(of: "/", with: "%2F")
        guard let url = parts.url else { throw URLError(.badURL) }
        var request = URLRequest(url: url)
        // Shorter than the pairing page's connection timeout, so the phone
        // always hears the outcome.
        request.timeoutInterval = 12
        request.setValue(device, forHTTPHeaderField: "X-From-Id")
        do {
            let grant: Grant = try await execute(request)
            guard !grant.access_token.isEmpty, !grant.refresh_token.isEmpty else {
                throw BoostyError("Boosty вернул неполную сессию. Начните вход заново.")
            }
            let expires = grant.expires_in > 0 ? Date().addingTimeInterval(grant.expires_in) : Date(timeIntervalSince1970: 0)
            return Account(device: device, access: grant.access_token, refresh: grant.refresh_token, expires: expires)
        } catch let failure as HTTPFailure {
            switch (failure.status, failure.reason) {
            case (_, "oauth_invalid_grant"):
                throw BoostyError("Код входа уже использован или устарел. Нажмите кнопку входа ещё раз и сразу вставьте новый адрес.")
            case (429, _): throw BoostyError("Слишком много попыток. Подождите несколько минут.")
            case (400..<500, _): throw BoostyError("Boosty не принял вход. Нажмите кнопку входа ещё раз.")
            default: throw BoostyError("Сервис входа Boosty временно недоступен. Попробуйте позже.")
            }
        } catch is URLError {
            throw BoostyError("Apple TV не смогла связаться с Boosty. Проверьте интернет и повторите.")
        }
    }

    /// Stores a session handed over by another device (QR sign-in).
    func adopt(_ new: Account) throws {
        try Vault.save(new)
        refreshTask?.cancel()
        refreshTask = nil
        accountError = nil
        account = new
    }

    func logout() throws {
        try Vault.save(nil)
        refreshTask?.cancel()
        refreshTask = nil
        account = nil
    }

    private func renew(_ old: Account) async throws -> Account {
        guard account == old else {
            guard let current = account else { throw CancellationError() }
            return current
        }
        if let refreshTask { return try await refreshTask.value }
        let task = Task<Account, Error> {
            defer { if !Task.isCancelled { self.refreshTask = nil } }
            do {
                let grant: Grant = try await tokenForm("oauth/token/", ["grant_type":"refresh_token", "refresh_token":old.refresh], device: old.device, method: "POST")
                try Task.checkCancellation()
                guard account == old else { throw CancellationError() }
                let new = try grant.account(device: old.device)
                try Vault.save(new)
                account = new
                return new
            } catch let failure as HTTPFailure where [400,401].contains(failure.status) && account == old {
                try Vault.save(nil)
                account = nil
                accountError = "Срок входа истёк. Войдите снова."
                throw failure
            }
        }
        refreshTask = task
        return try await task.value
    }

    func get<T: Decodable>(_ path: [String], query: [URLQueryItem] = []) async throws -> T {
        var parts = URLComponents()
        parts.scheme = "https"
        parts.host = "api.boosty.to"
        let allowed = CharacterSet.alphanumerics.union(CharacterSet(charactersIn: "-_.~"))
        parts.percentEncodedPath = "/" + path.map { $0.addingPercentEncoding(withAllowedCharacters: allowed) ?? "" }.joined(separator: "/")
        if !query.isEmpty { parts.queryItems = query }
        guard let url = parts.url else { throw URLError(.badURL) }
        var request = URLRequest(url: url)
        guard var current = account else { return try await execute(request) }
        if current.expires.timeIntervalSinceNow < 30 { current = try await renew(current) }
        request.setValue("Bearer " + current.access, forHTTPHeaderField: "Authorization")
        request.setValue(current.device, forHTTPHeaderField: "X-From-Id")
        do { return try await execute(request) }
        catch let failure as HTTPFailure where failure.status == 401 {
            current = try await renew(current)
            request.setValue("Bearer " + current.access, forHTTPHeaderField: "Authorization")
            return try await execute(request)
        }
    }

    private func execute<T: Decodable>(_ input: URLRequest) async throws -> T {
        var request = input
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("web", forHTTPHeaderField: "X-App")
        request.setValue("https://boosty.to", forHTTPHeaderField: "Origin")
        request.setValue("https://boosty.to/", forHTTPHeaderField: "Referer")
        let (data, response) = try await client.data(for: request)
        guard let http = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        guard (200..<300).contains(http.statusCode) else {
            let reason = (try? JSONSerialization.jsonObject(with: data) as? [String:Any])?["error"] as? String
            throw HTTPFailure(status: http.statusCode, reason: reason)
        }
        do { return try JSONDecoder().decode(T.self, from: data) }
        catch let error as DecodingError {
            throw BoostyError("Boosty прислал данные в неожиданном формате (\(input.url?.path ?? "?"): \(Self.describe(error))).")
        }
    }

    /// Names the failing field path and the kind of mismatch; never includes values.
    nonisolated static func describe(_ error: DecodingError) -> String {
        func path(_ keys: [CodingKey]) -> String {
            keys.map { $0.intValue.map { "[\($0)]" } ?? $0.stringValue }.joined(separator: ".")
        }
        switch error {
        case .typeMismatch(let type, let c): return "\(path(c.codingPath)): ожидался \(type)"
        case .valueNotFound(let type, let c): return "\(path(c.codingPath)): нет значения \(type)"
        case .keyNotFound(let key, let c): return "\(path(c.codingPath + [key])): нет ключа"
        case .dataCorrupted(let c): return "\(path(c.codingPath)): \(c.debugDescription)"
        @unknown default: return "\(error)"
        }
    }
}

@MainActor extension Service {
    /// The channel's current broadcast, or nil when it has none (Boosty answers 404).
    func liveStream(_ channel: String) async throws -> LiveStream? {
        do { return try await get(["v1","blog",channel,"video_stream"]) }
        catch let failure as HTTPFailure where failure.status == 404 { return nil }
    }

    /// Online broadcasts among the given channels, checked in parallel.
    /// Failures count as "not live": this only decorates the UI.
    func liveStreams(_ channels: [String]) async -> [String: LiveStream] {
        await withTaskGroup(of: (String, LiveStream?).self) { group in
            for channel in channels.prefix(60) {
                group.addTask { (channel, try? await self.liveStream(channel)) }
            }
            var result: [String: LiveStream] = [:]
            for await (channel, stream) in group where stream?.isOnline == true { result[channel] = stream }
            return result
        }
    }
}
