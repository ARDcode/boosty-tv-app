import CoreImage
import CoreImage.CIFilterBuiltins
import CryptoKit
import Foundation
import Network
import OSLog
import Security

/// LAN sign-in for accounts that use Google, YouTube or Twitch.
///
/// tvOS has no WebKit, so Boosty's social sign-in cannot run on the Apple TV
/// itself. Instead the TV serves the same pairing page as the Android TV app.
/// The main route: the phone signs in with the provider, the user pastes the
/// address Boosty's redirect page was left on, and the TV exchanges its code
/// (see `SocialOAuth`). The fallback: the saved "Boosty TV" bookmark reads the
/// browser's Boosty session, seals it with the pairing key and returns it
/// here. Protocol, page and bookmark are shared with Android TV byte for byte,
/// so a bookmark saved for one TV works for the other.
final class PairingServer: @unchecked Sendable {
    struct Offer: Equatable {
        let host: String
        let port: UInt16
        /// What the QR encodes. Plain http so any phone camera can open it.
        var url: String { "http://\(host):\(port)/link" }
        var address: String { "\(host):\(port)" }
    }

    /// Same default as Android TV (`pairingPort` = 8765), so the address stays
    /// the same between attempts and is easy to type on a computer.
    static let preferredPort: UInt16 = 8765

    private let queue = DispatchQueue(label: "ru.ardcode.boostytv.pairing")
    private let key: Data
    private let encodedKey: String
    private let onPaired: @MainActor (Account) -> Void
    /// Why the last submission was refused, for the TV screen. Key names and
    /// sizes only -- never token values.
    private let onRejected: @MainActor (String) -> Void
    /// Turns a code from the pairing page into a session; nil hides that route.
    private let exchange: (@MainActor (SocialCode, String) async throws -> Account)?
    /// This Apple TV's Boosty device id for a session obtained by exchange.
    private let device = UUID().uuidString.lowercased()
    private static let log = Logger(subsystem: "ru.ardcode.boostytv", category: "pairing")
    // Everything below is touched only on `queue`.
    private var listener: NWListener?
    private var claimed = false
    private var stopped = false
    private var exchanging = false

    init(onPaired: @escaping @MainActor (Account) -> Void,
         onRejected: @escaping @MainActor (String) -> Void = { _ in },
         exchange: (@MainActor (SocialCode, String) async throws -> Account)? = nil) {
        // Built in a local first: a class initializer may not read its own
        // stored properties until all of them are set.
        let key = PairingCrypto.newKey()
        self.key = key
        encodedKey = PairingCrypto.encode(key)
        self.onPaired = onPaired
        self.onRejected = onRejected
        self.exchange = exchange
    }

    func start() async throws -> Offer {
        guard let host = LANAddress.find() else {
            throw BoostyError("Apple TV не подключена к домашней сети. Подключите её к Wi-Fi или Ethernet и повторите.")
        }
        let port: UInt16
        do {
            port = try await listen(on: NWEndpoint.Port(rawValue: Self.preferredPort) ?? .any)
        } catch {
            // The usual port is taken; any free one works, it is shown on screen.
            port = try await listen(on: .any)
        }
        return Offer(host: host, port: port)
    }

    func stop() {
        queue.async { [self] in
            stopped = true
            claimed = true
            listener?.cancel()
            listener = nil
        }
    }

    // MARK: - Listening

    private func listen(on port: NWEndpoint.Port) async throws -> UInt16 {
        // No allowLocalEndpointReuse: with SO_REUSEPORT a second listener --
        // a stale one from an earlier visit, or another app on the same Mac --
        // can share the port, and requests get split between servers holding
        // different keys. An exclusive port falls back to a free one instead.
        let parameters = NWParameters.tcp
        let candidate = try NWListener(using: parameters, on: port)
        candidate.newConnectionHandler = { [weak self] connection in self?.handle(connection) }
        return try await withCheckedThrowingContinuation { continuation in
            var resumed = false // Only ever touched on `queue`.
            candidate.stateUpdateHandler = { [weak self] state in
                switch state {
                case .ready:
                    guard !resumed else { return }
                    resumed = true
                    guard let self, !self.stopped else {
                        candidate.cancel()
                        continuation.resume(throwing: CancellationError())
                        return
                    }
                    self.listener = candidate
                    continuation.resume(returning: candidate.port?.rawValue ?? port.rawValue)
                case .failed(let error), .waiting(let error):
                    candidate.cancel()
                    guard !resumed else { return }
                    resumed = true
                    continuation.resume(throwing: error)
                default:
                    break
                }
            }
            candidate.start(queue: queue)
        }
    }

    private func handle(_ connection: NWConnection) {
        connection.start(queue: queue)
        receive(connection, buffer: Data())
        // A half-open connection must not hold a worker forever.
        queue.asyncAfter(deadline: .now() + Self.timeout) { connection.cancel() }
    }

    private func receive(_ connection: NWConnection, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { [weak self] data, _, isComplete, error in
            guard let self else { connection.cancel(); return }
            var buffer = buffer
            if let data { buffer.append(data) }
            switch HTTPRequest.parse(buffer) {
            case .complete(let request):
                if request.method == "POST",
                   Self.constantTimeEquals(request.path.trimmingTrailingSlashes, "/p/" + self.encodedKey + "/code") {
                    self.exchangeCode(request, connection)
                } else {
                    self.respond(connection, self.route(request))
                }
            case .malformed:
                self.respond(connection, .badRequest)
            case .tooLarge:
                self.respond(connection, .tooLarge)
            case .incomplete:
                if isComplete || error != nil { connection.cancel() }
                else { self.receive(connection, buffer: buffer) }
            }
        }
    }

    private func respond(_ connection: NWConnection, _ response: HTTPResponse) {
        connection.send(content: response.serialized, completion: .contentProcessed { _ in connection.cancel() })
    }

    // MARK: - Routes (same as Android TV's PairingServer)

    private func route(_ request: HTTPRequest) -> HTTPResponse {
        let path = request.path.trimmingTrailingSlashes
        let pagePath = "/p/" + encodedKey
        let shown = path.hasPrefix("/p/") ? "/p/<key>" : path // Never log the key.
        Self.log.info("\(request.method, privacy: .public) \(shown, privacy: .public) body=\(request.body.count, privacy: .public)B")
        switch request.method {
        case "GET" where path == "/link" || Self.constantTimeEquals(path, pagePath):
            guard let html = try? PairingPage.html(key: encodedKey, device: exchange == nil ? nil : device) else {
                return .serverError
            }
            return .html(html)

        case "POST" where Self.constantTimeEquals(path, pagePath):
            // The bookmark's clipboard fallback pastes one combined blob;
            // someone reading DevTools by hand pastes the two values separately.
            let payload = request.formField("payload")
            let account = payload.flatMap(SessionImport.account(combined:))
                ?? SessionImport.account(auth: request.formField("auth"), clientId: request.formField("clientId"))
            guard let account else {
                return reject("форма: сессия не распознана (\(payload.map { SessionImport.describe(Data($0.utf8)) } ?? "поля auth/clientId"))")
            }
            guard claim() else { return reject("сессия уже была принята") }
            accept(account)
            return .html(Self.donePage)

        case "POST" where request.path == "/pair":
            // Deliberately vague on failure: a specific message would tell
            // someone on the LAN whether they had the right key.
            let plain: Data
            do {
                plain = try PairingCrypto.open(request.body, key: key)
            } catch {
                return reject("не удалось расшифровать: \(PairingCrypto.describe(error)), \(request.body.count) байт")
            }
            guard let account = SessionImport.account(combined: String(decoding: plain, as: UTF8.self)) else {
                return reject("расшифровано, но не распознано: \(SessionImport.describe(plain))")
            }
            guard claim() else { return reject("сессия уже была принята") }
            accept(account)
            return .ok

        default:
            return .notFound
        }
    }

    /// Runs on `queue`. Answers only once the exchange is over, so the phone
    /// shows the real outcome. Messages are for the user: only someone holding
    /// the key reaches this route.
    private func exchangeCode(_ request: HTTPRequest, _ connection: NWConnection) {
        guard let exchange else { return respond(connection, .notFound) }
        guard !claimed else { return respond(connection, .rejected("Вход уже передан на ТВ.")) }
        let code: SocialCode
        switch SocialOAuth.parse(request.formField("url") ?? "") {
        case .code(let value):
            code = value
        case .providerError(let error):
            return respond(connection, .rejected(error == "access_denied"
                ? "Вход отменён. Нажмите кнопку входа ещё раз."
                : "Сервис входа вернул ошибку «\(error.prefix(60))». Нажмите кнопку входа ещё раз."))
        case .notRecognised:
            return respond(connection, .rejected(
                "В адресе нет кода входа. Скопируйте адрес страницы Boosty, открывшейся после входа, целиком."))
        }
        guard !exchanging else { return respond(connection, .rejected("ТВ уже проверяет вход. Подождите несколько секунд.")) }
        exchanging = true
        let device = device
        Task { @MainActor in
            let result: Result<Account, Error>
            do { result = .success(try await exchange(code, device)) } catch { result = .failure(error) }
            self.queue.async {
                self.exchanging = false
                switch result {
                case .success(let account):
                    guard self.claim() else { return self.respond(connection, .rejected("Вход уже передан на ТВ.")) }
                    Self.log.info("pairing: \(code.provider.rawValue, privacy: .public) code exchanged")
                    self.accept(account)
                    self.respond(connection, .ok)
                case .failure(let error):
                    Self.log.error("pairing: code exchange failed: \(error.localizedDescription, privacy: .public)")
                    let message = error.localizedDescription
                    let report = self.onRejected
                    Task { @MainActor in report(message) }
                    self.respond(connection, .rejected(message))
                }
            }
        }
    }

    private func reject(_ reason: String) -> HTTPResponse {
        Self.log.error("pairing rejected: \(reason, privacy: .public)")
        let report = onRejected
        Task { @MainActor in report(reason) }
        return .badRequest
    }

    private func claim() -> Bool {
        guard !claimed else { return false }
        claimed = true
        return true
    }

    private func accept(_ account: Account) {
        let deliver = onPaired
        Task { @MainActor in deliver(account) }
        // Let the response flush before tearing the socket down, or the
        // browser reports a failure for a pairing that succeeded.
        queue.asyncAfter(deadline: .now() + 0.75) { [weak self] in
            self?.listener?.cancel()
            self?.listener = nil
        }
    }

    private static func constantTimeEquals(_ a: String, _ b: String) -> Bool {
        let left = Array(a.utf8), right = Array(b.utf8)
        guard left.count == right.count else { return false }
        var difference: UInt8 = 0
        for index in left.indices { difference |= left[index] ^ right[index] }
        return difference == 0
    }

    static let timeout: TimeInterval = 15

    private static let donePage = #"""
<!DOCTYPE html><html lang="ru"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="color-scheme" content="dark">
<title>Boosty TV — подключено</title></head>
<body style="margin:0;padding:48px 24px;background:#0E0F12;color:#F2F3F5;
             font:16px/1.6 -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;
             text-align:center">
  <main style="max-width:480px;margin:8vh auto;background:#191C22;border:1px solid #414752;
               border-radius:24px;padding:36px 24px">
    <div style="color:#F5A623;font-size:14px;font-weight:700;letter-spacing:2px">BOOSTY TV</div>
    <svg width="56" height="56" viewBox="0 0 24 24" aria-hidden="true" style="margin-top:28px">
      <circle cx="12" cy="12" r="11" fill="#F5A623"/>
      <path d="M6 12L10 16L18 8" fill="none" stroke="#1A1206" stroke-width="2" stroke-linecap="round"/>
    </svg>
    <h1 style="font-size:28px;line-height:1.2">Можно смотреть</h1>
    <p style="color:#B8BDC7">Аккаунт передан на ваш телевизор.<br>Эту вкладку можно закрыть.</p>
  </main>
</body></html>
"""#
}

// MARK: - Session import (mirrors Android's SessionParser)

enum SessionImport {
    /// `{"auth": "...", "clientId": "..."}` as produced by the bookmark.
    static func account(combined raw: String) -> Account? {
        guard let object = jsonObject(raw.trimmingCharacters(in: .whitespacesAndNewlines)) else { return nil }
        return account(auth: string(object, "auth"), clientId: string(object, "clientId", "_clientId"))
    }

    static func account(auth rawAuth: String?, clientId rawClient: String?) -> Account? {
        let auth = (rawAuth ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let device = (rawClient ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "\""))
        guard !auth.isEmpty, !device.isEmpty else { return nil }
        // localStorage holds plain JSON; the cookie holds it URL-encoded.
        let object = jsonObject(auth) ?? (auth.hasPrefix("{") ? nil : auth.removingPercentEncoding.flatMap(jsonObject))
        guard let object,
              let access = string(object, "accessToken", "access_token"),
              let refresh = string(object, "refreshToken", "refresh_token") else { return nil }
        let raw = number(object, "expiresAt", "expires_at", "expiresIn", "expires_in") ?? 0
        return Account(device: device, access: access, refresh: refresh, expires: expiry(raw, now: Date()))
    }

    /// Shape of a payload for diagnostics: key names, never values.
    static func describe(_ data: Data) -> String {
        guard let object = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            return "не JSON-объект, \(data.count) байт"
        }
        var parts = ["ключи: " + object.keys.sorted().joined(separator: ",")]
        if let auth = object["auth"] as? String {
            let inner = jsonObject(auth) ?? auth.removingPercentEncoding.flatMap(jsonObject)
            parts.append(inner.map { "auth: " + $0.keys.sorted().joined(separator: ",") } ?? "auth не JSON")
        } else if object["auth"] != nil {
            parts.append("auth не строка")
        }
        return parts.joined(separator: "; ")
    }

    /// Boosty's web client stores `expiresAt` in milliseconds
    /// (`Date.now() + expires_in * 1000`); token responses carry a relative
    /// `expires_in` in seconds. Both appear depending on where the value came
    /// from, so the magnitude decides which one it is.
    static func expiry(_ raw: Double, now: Date) -> Date {
        switch raw {
        case ...0: return Date(timeIntervalSince1970: 0) // Unknown: refresh on first use.
        case ..<315_360_000: return now.addingTimeInterval(raw) // Under ten years: a duration.
        case 100_000_000_000...: return Date(timeIntervalSince1970: raw / 1000) // Milliseconds.
        default: return Date(timeIntervalSince1970: raw) // Seconds.
        }
    }

    private static func jsonObject(_ text: String) -> [String: Any]? {
        guard let data = text.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
    }

    private static func string(_ object: [String: Any], _ names: String...) -> String? {
        for name in names {
            if let value = object[name] as? String, !value.isEmpty, value != "null" { return value }
        }
        return nil
    }

    private static func number(_ object: [String: Any], _ names: String...) -> Double? {
        for name in names {
            if let value = object[name] as? Double { return value }
            if let text = object[name] as? String, let value = Double(text) { return value }
        }
        return nil
    }
}

// MARK: - Crypto (same envelope as Android's PairingCrypto and the bookmark)

enum PairingCrypto {
    /// 256-bit key. It reaches the browser only through the page served on
    /// the LAN and never travels with the session.
    static func newKey() -> Data {
        var bytes = [UInt8](repeating: 0, count: 32)
        let status = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
        precondition(status == errSecSuccess, "Secure random generator unavailable")
        return Data(bytes)
    }

    /// Base64url without padding: 43 characters, which the bookmark checks.
    static func encode(_ key: Data) -> String {
        key.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    /// As forgiving as Android's decoder: Foundation's is strict about padding
    /// and the standard alphabet, so a payload Android TV accepts (unpadded,
    /// URL-safe, or still percent-encoded) would otherwise be refused here.
    static func decodeBase64(_ raw: String) -> Data? {
        var text = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.contains("%"), let decoded = text.removingPercentEncoding { text = decoded }
        text = String(text.filter { !$0.isWhitespace })
            .replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/")
        let remainder = text.count % 4
        if remainder != 0 { text += String(repeating: "=", count: 4 - remainder) }
        return Data(base64Encoded: text)
    }

    static func describe(_ error: Error) -> String {
        if let crypto = error as? CryptoKitError, case .authenticationFailure = crypto {
            return "ключ не совпадает"
        }
        if let boosty = error as? BoostyError { return boosty.message }
        return String(describing: error)
    }

    /// Opens base64 of `iv(12) || ciphertext || tag(16)` -- the layout Web
    /// Crypto produces and CryptoKit's combined representation expects.
    static func open(_ body: Data, key: Data) throws -> Data {
        guard let combined = decodeBase64(String(decoding: body, as: UTF8.self)) else {
            throw BoostyError("не base64")
        }
        guard combined.count > 12 + 16 else { throw BoostyError("слишком коротко (\(combined.count) байт)") }
        let box = try AES.GCM.SealedBox(combined: combined)
        return try AES.GCM.open(box, using: SymmetricKey(data: key))
    }
}

// MARK: - Page

enum PairingPage {
    /// `device` is the TV's id for Google, YouTube and Twitch sign-in; nil
    /// keeps only the bookmark route, as on Android TV.
    static func html(key: String, device: String? = nil) throws -> String {
        let page = try resource("page", "html")
        let script = try resource("pairing-page", "js")
        let handoff = try resource("browser-handoff", "js")
        func social(_ provider: SocialProvider) -> String {
            guard let device else { return "#" }
            // HTML-escaped for an attribute: the URL is full of '&'.
            return SocialOAuth.authorizeURL(provider, device: device).replacingOccurrences(of: "&", with: "&amp;")
        }
        return page
            .replacingOccurrences(of: "%%SOCIAL_HIDDEN%%", with: device == nil ? "hidden" : "")
            .replacingOccurrences(of: "%%GOOGLE_URL%%", with: social(.google))
            .replacingOccurrences(of: "%%YOUTUBE_URL%%", with: social(.youtube))
            .replacingOccurrences(of: "%%TWITCH_URL%%", with: social(.twitch))
            .replacingOccurrences(of: "%%SUBMIT%%", with: "/p/" + key)
            .replacingOccurrences(of: "%%BOOKMARKLET%%", with: clipboardBookmarklet)
            .replacingOccurrences(of: "%%BROWSER_BOOKMARKLET%%", with: "javascript:" + formEncode(handoff))
            .replacingOccurrences(of: "%%PAGE_SCRIPT%%", with: script)
    }

    /// Percent-encodes exactly like Android's `URLEncoder.encode(...)
    /// .replace("+", "%20")`, so both TVs hand out an identical bookmark.
    static func formEncode(_ text: String) -> String {
        let unreserved = CharacterSet(charactersIn:
            "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.-*_")
        return text.addingPercentEncoding(withAllowedCharacters: unreserved) ?? ""
    }

    private static func resource(_ name: String, _ ext: String) throws -> String {
        let url = Bundle.main.url(forResource: name, withExtension: ext)
            ?? Bundle.main.url(forResource: name, withExtension: ext, subdirectory: "Pairing")
        guard let url else { throw BoostyError("В сборке нет файла страницы входа: \(name).\(ext)") }
        return try String(contentsOf: url, encoding: .utf8)
    }

    /// Older copy-and-paste bookmark, kept for browsers without Web Crypto.
    /// Identical to Android TV's `PairingPage.BOOKMARKLET`.
    private static let clipboardBookmarklet = "javascript:%28function%28%29%7Bvar%20a%3DlocalStorage.getItem%28%27auth%27%29%2Cc%3DlocalStorage.getItem%28%27_clientId%27%29%3Bif%28%21a%29%7Bvar%20m%3Ddocument.cookie.match%28%2F%28%3F%3A%5E%7C%3B%5Cs%2A%29auth%3D%28%5B%5E%3B%5D%2A%29%2F%29%3Bif%28m%29a%3DdecodeURIComponent%28m%5B1%5D%29%3B%7Dif%28%21c%29%7Bvar%20cc%3Ddocument.cookie.match%28%2F%28%3F%3A%5E%7C%3B%5Cs%2A%29_clientId%3D%28%5B%5E%3B%5D%2A%29%2F%29%3Bif%28cc%29c%3DdecodeURIComponent%28cc%5B1%5D%29%3B%7Dif%28%21a%7C%7C%21c%29%7Balert%28%27Sign%20in%20to%20Boosty%20first%2C%20then%20run%20this%20again.%27%29%3Breturn%7Dvar%20t%3DJSON.stringify%28%7Bauth%3Aa%2CclientId%3Ac%7D%29%3Bif%28navigator.clipboard%26%26navigator.clipboard.writeText%29%7Bnavigator.clipboard.writeText%28t%29.then%28function%28%29%7Balert%28%27Copied.%20Now%20paste%20it%20on%20the%20TV%20pairing%20page.%27%29%7D%2Cfunction%28%29%7Bprompt%28%27Copy%20this%2C%20then%20paste%20it%20on%20the%20TV%20pairing%20page%3A%27%2Ct%29%7D%29%7Delse%7Bprompt%28%27Copy%20this%2C%20then%20paste%20it%20on%20the%20TV%20pairing%20page%3A%27%2Ct%29%7D%7D%29%28%29"
}

// MARK: - HTTP (mirrors Android's MiniHttpServer limits and headers)

struct HTTPRequest {
    let method: String
    let path: String
    let body: Data

    enum Parse {
        case incomplete, malformed, tooLarge
        case complete(HTTPRequest)
    }

    static let maxHead = 16 * 1024
    static let maxBody = 256 * 1024

    static func parse(_ data: Data) -> Parse {
        guard let headEnd = data.range(of: Data("\r\n\r\n".utf8)) else {
            return data.count > maxHead ? .tooLarge : .incomplete
        }
        guard headEnd.lowerBound - data.startIndex <= maxHead,
              let head = String(data: data.subdata(in: data.startIndex..<headEnd.lowerBound), encoding: .utf8)
        else { return .malformed }

        let lines = head.components(separatedBy: "\r\n")
        let parts = lines.first?.split(separator: " ") ?? []
        guard parts.count >= 2 else { return .malformed }

        var length = 0
        for line in lines.dropFirst() {
            let pair = line.split(separator: ":", maxSplits: 1)
            guard pair.count == 2, pair[0].trimmingCharacters(in: .whitespaces).lowercased() == "content-length" else { continue }
            guard let value = Int(pair[1].trimmingCharacters(in: .whitespaces)), value >= 0 else { return .malformed }
            length = value
        }
        guard length <= maxBody else { return .tooLarge }

        let bodyStart = headEnd.upperBound
        guard data.endIndex - bodyStart >= length else { return .incomplete }
        let path = String(parts[1].split(separator: "?", maxSplits: 1, omittingEmptySubsequences: false).first ?? "")
        return .complete(HTTPRequest(
            method: parts[0].uppercased(),
            path: path,
            body: data.subdata(in: bodyStart..<(bodyStart + length))))
    }

    /// One field of an `application/x-www-form-urlencoded` body.
    func formField(_ name: String) -> String? {
        let text = String(decoding: body, as: UTF8.self)
        for pair in text.split(separator: "&") {
            let parts = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
            guard parts.count == 2, Self.decode(parts[0]) == name else { continue }
            let value = Self.decode(parts[1])
            return value.isEmpty ? nil : value
        }
        return nil
    }

    private static func decode(_ value: Substring) -> String {
        let spaced = value.replacingOccurrences(of: "+", with: " ")
        return spaced.removingPercentEncoding ?? spaced
    }
}

struct HTTPResponse {
    let status: Int
    let reason: String
    let contentType: String
    let body: Data

    static func html(_ page: String) -> HTTPResponse {
        HTTPResponse(status: 200, reason: "OK", contentType: "text/html; charset=utf-8", body: Data(page.utf8))
    }
    static let ok = text(200, "OK", "ok")
    static let badRequest = text(400, "Bad Request", "rejected")
    static let notFound = text(404, "Not Found", "Not found")
    static let tooLarge = text(413, "Payload Too Large", "too large")
    static let serverError = text(500, "Internal Server Error", "error")
    /// A refusal the pairing page shows to the user as is.
    static func rejected(_ message: String) -> HTTPResponse { text(400, "Bad Request", message) }

    private static func text(_ status: Int, _ reason: String, _ body: String) -> HTTPResponse {
        HTTPResponse(status: status, reason: reason, contentType: "text/plain; charset=utf-8", body: Data(body.utf8))
    }

    var serialized: Data {
        var head = "HTTP/1.1 \(status) \(reason)\r\n"
        head += "Content-Type: \(contentType)\r\n"
        head += "Content-Length: \(body.count)\r\n"
        head += "Connection: close\r\n"
        head += "Cache-Control: no-store\r\n\r\n"
        return Data(head.utf8) + body
    }
}

extension String {
    var trimmingTrailingSlashes: String {
        var result = self
        while result.hasSuffix("/") { result.removeLast() }
        return result
    }
}

// MARK: - Network address

enum LANAddress {
    /// The Apple TV's address on the home network. Only private IPv4 ranges
    /// qualify: the bookmark refuses to send a session anywhere else.
    static func find() -> String? {
        var head: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&head) == 0, let first = head else { return nil }
        defer { freeifaddrs(head) }

        var found: [(name: String, ip: String)] = []
        for pointer in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let entry = pointer.pointee
            let flags = entry.ifa_flags
            guard flags & UInt32(IFF_UP) != 0, flags & UInt32(IFF_LOOPBACK) == 0,
                  let address = entry.ifa_addr, address.pointee.sa_family == sa_family_t(AF_INET) else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            guard getnameinfo(address, socklen_t(address.pointee.sa_len), &host, socklen_t(host.count),
                              nil, 0, NI_NUMERICHOST) == 0 else { continue }
            let ip = host.withUnsafeBufferPointer { String(cString: $0.baseAddress!) }
            found.append((String(cString: entry.ifa_name), ip))
        }
        let usable = found.filter { isPrivate($0.ip) }
        // Wi-Fi and Ethernet are en*; prefer them over VPN or other tunnels.
        return (usable.first { $0.name.hasPrefix("en") } ?? usable.first)?.ip
    }

    static func isPrivate(_ ip: String) -> Bool {
        let parts = ip.split(separator: ".").compactMap { Int($0) }
        guard parts.count == 4, parts.allSatisfy({ (0...255).contains($0) }) else { return false }
        return parts[0] == 10
            || (parts[0] == 192 && parts[1] == 168)
            || (parts[0] == 172 && (16...31).contains(parts[1]))
    }
}

// MARK: - QR

enum QRCode {
    static func image(for text: String) -> CGImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(text.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage?.transformed(by: CGAffineTransform(scaleX: 16, y: 16)) else { return nil }
        return CIContext().createCGImage(output, from: output.extent)
    }
}
