import Foundation

final class SessionCookies: @unchecked Sendable {
    static let shared = SessionCookies()

    private static let names = Set(["sylvieshare-session-id", "sylvieshare-session-uuid"])
    private let marker = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)
        .first?.appendingPathComponent("session-signed-out")
    private let lock = NSLock()
    private lazy var signedOut = marker.map { FileManager.default.fileExists(atPath: $0.path) } ?? false

    private init() {}

    func request(to url: URL, timeout: TimeInterval, usesTemporaryCookies: Bool = false) -> URLRequest {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        request.httpShouldHandleCookies = lock.withLock { !signedOut || usesTemporaryCookies }
        return request
    }

    func temporarySignInSession() -> URLSession? {
        lock.withLock { signedOut ? URLSession(configuration: .ephemeral) : nil }
    }

    func currentSession(at url: URL) -> [HTTPCookie] {
        HTTPCookieStorage.shared.cookies(for: url)?.filter { Self.names.contains($0.name) } ?? []
    }

    func endSession(_ cookies: [HTTPCookie]) throws {
        try lock.withLock {
            signedOut = true
            for cookie in cookies { HTTPCookieStorage.shared.deleteCookie(cookie) }
            // CFNetwork can send persisted cookies again after a rapid process restart.
            guard let marker else { throw CocoaError(.fileNoSuchFile) }
            try FileManager.default.createDirectory(at: marker.deletingLastPathComponent(), withIntermediateDirectories: true)
            try Data().write(to: marker, options: [.atomic, .completeFileProtection])
        }
    }

    func acceptSession(from session: URLSession, at url: URL) throws {
        try lock.withLock {
            let fresh = session.configuration.httpCookieStorage?.cookies(for: url)?
                .filter { Self.names.contains($0.name) } ?? []
            guard Set(fresh.map(\.name)) == Self.names else { throw URLError(.badServerResponse) }
            HTTPCookieStorage.shared.setCookies(fresh, for: url, mainDocumentURL: url)
            if let marker, FileManager.default.fileExists(atPath: marker.path) {
                try FileManager.default.removeItem(at: marker)
            }
            signedOut = false
        }
    }
}
