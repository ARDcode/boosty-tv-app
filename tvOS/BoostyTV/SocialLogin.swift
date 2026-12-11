import Foundation

/// Sign-in with Google, YouTube or Twitch through Boosty's own OAuth clients,
/// finished by the Apple TV instead of the browser. Same protocol as Android
/// TV's `BoostySocialOAuth` (core/domain).
///
/// The provider returns to `https://boosty.to/app/oauth_redirect` with `code`
/// and `state`. Boosty's page decodes `state`, looks up its `providerCode`
/// and exchanges the code. The TV writes a `providerCode` Boosty does not
/// know, so the page stops and the one-time code stays in the address bar.
/// The user pastes that address on the pairing page, and the TV calls
/// `GET api.boosty.to/oauth/<provider>/token` with its own device id.
enum SocialProvider: String, CaseIterable, Sendable {
    case google, youtube, twitch

    /// Path segment of Boosty's token endpoint.
    var tokenPath: String { self == .twitch ? "twitch" : "google" }

    fileprivate var authorizeURL: String {
        self == .twitch ? "https://id.twitch.tv/oauth2/authorize" : "https://accounts.google.com/o/oauth2/v2/auth"
    }
    fileprivate var clientID: String { self == .twitch ? "0ygho4mm643mcotz0al01wdvzs69n9" : SocialOAuth.googleClientID }
    fileprivate var scope: String {
        switch self {
        case .google: return "email profile"
        case .youtube: return "email profile https://www.googleapis.com/auth/youtube.readonly"
        case .twitch: return "user:read:email"
        }
    }
    fileprivate var extra: [(String, String)] {
        self == .twitch ? [] : [("access_type", "offline"), ("prompt", "select_account")]
    }
}

struct SocialCode: Equatable, Sendable {
    let provider: SocialProvider
    let code: String
}

enum SocialOAuth {
    static let redirectURI = "https://boosty.to/app/oauth_redirect"
    static let googleClientID = "353651211265-fujjmvvpmj7odovb2lj5mp1f3bi7juoq.apps.googleusercontent.com"
    private static let providerPrefix = "boostytv-"

    static func authorizeURL(_ provider: SocialProvider, device: String) -> String {
        let params = [("client_id", provider.clientID), ("redirect_uri", redirectURI), ("response_type", "code"),
                      ("scope", provider.scope), ("state", state(provider, device: device))] + provider.extra
        return provider.authorizeURL + "?" + params.map { "\(encode($0.0))=\(encode($0.1))" }.joined(separator: "&")
    }

    /// Base64 of a JSON object, like Boosty's own state, naming a provider
    /// Boosty does not have.
    static func state(_ provider: SocialProvider, device: String) -> String {
        let safe = device.filter { $0.isLetter || $0.isNumber || $0 == "-" }
        let json = #"{"unregId":"web:\#(safe)","providerCode":"\#(providerPrefix)\#(provider.rawValue)"}"#
        return Data(json.utf8).base64EncodedString()
    }

    enum Parsed: Equatable {
        case code(SocialCode)
        case providerError(String)
        case notRecognised
    }

    /// The whole address of Boosty's redirect page (query or fragment form),
    /// or just the code.
    static func parse(_ input: String, fallback: SocialProvider = .google) -> Parsed {
        let text = input.trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "\"'<>"))
        guard !text.isEmpty else { return .notRecognised }

        guard let params = parameters(text) else {
            guard !text.contains(where: \.isWhitespace), (16...512).contains(text.count) else { return .notRecognised }
            let code = decode(text)
            return .code(SocialCode(provider: guess(code) ?? fallback, code: code))
        }
        guard let code = params["code"], !code.isEmpty else {
            if let error = params["error"], !error.isEmpty { return .providerError(error) }
            return .notRecognised
        }
        guard code.count <= 512, !code.contains(where: \.isWhitespace) else { return .notRecognised }
        let provider = params["state"].flatMap(provider(fromState:)) ?? guess(code) ?? fallback
        return .code(SocialCode(provider: provider, code: code))
    }

    static func provider(fromState state: String) -> SocialProvider? {
        guard let data = PairingCrypto.decodeBase64(state.replacingOccurrences(of: " ", with: "+")),
              let object = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
              let code = object["providerCode"] as? String, code.hasPrefix(providerPrefix) else { return nil }
        return SocialProvider(rawValue: String(code.dropFirst(providerPrefix.count)))
    }

    private static func guess(_ code: String) -> SocialProvider? {
        if code.hasPrefix("4/") { return .google }
        if code.count == 30, code.allSatisfy({ $0.isASCII && ($0.isLowercase || $0.isNumber) }) { return .twitch }
        return nil
    }

    private static func parameters(_ text: String) -> [String: String]? {
        let address = text.contains("://") || text.hasPrefix("boosty.to/") || text.contains("oauth_redirect")
            || text.hasPrefix("?") || text.contains("code=")
        guard address else { return nil }
        let tail = text.firstIndex(where: { $0 == "?" || $0 == "#" }).map { String(text[text.index(after: $0)...]) } ?? text
        var result: [String: String] = [:]
        for pair in tail.split(whereSeparator: { $0 == "&" || $0 == "#" || $0 == "?" }) {
            let parts = pair.split(separator: "=", maxSplits: 1, omittingEmptySubsequences: false)
            guard parts.count == 2, !parts[0].isEmpty else { continue }
            let key = decode(String(parts[0]))
            if result[key] == nil { result[key] = decode(String(parts[1])) }
        }
        return result
    }

    /// Percent-decoding only: a '+' in a base64 state or code stays a '+'.
    private static func decode(_ value: String) -> String { value.removingPercentEncoding ?? value }

    /// Same as Android's `URLEncoder.encode(...).replace("+", "%20")`.
    private static func encode(_ value: String) -> String { PairingPage.formEncode(value) }
}
