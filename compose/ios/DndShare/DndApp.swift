import SwiftUI
import AVFoundation
import DndKit

private final class Stream: NSObject, IosStream {
    var task: Task<Void, Never>?
    func stop() { task?.cancel() }
}

private final class AppHost: NSObject, IosHost {
    private let origin = "https://dndshare.ru"
    private let database = DispatchQueue(label: "ru.dndshare.preview.storage")
    private var music: AVPlayer?

    func subscribe(path: String, listener: IosReply) -> IosStream {
        let handle = Stream()
        handle.task = Task {
            defer { listener.finish(status: 0, body: "") }
            guard path.hasPrefix("/api/sessions/"), let url = URL(string: origin + path) else { return }
            do {
                var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 65)
                request.setValue("text/event-stream", forHTTPHeaderField: "Accept")
                let (stream, response) = try await URLSession.shared.bytes(for: request)
                guard (response as? HTTPURLResponse)?.statusCode == 200 else { return }
                for try await line in stream.lines {
                    try Task.checkCancellation()
                    if line.hasPrefix("data:") { listener.finish(status: 200, body: String(line.dropFirst(5))) }
                }
            } catch { return }
        }
        return handle
    }

    func request(path: String, method: String, body: String?, result: IosReply) {
        let image = method == "IMAGE"
        let address = path.hasPrefix("/") ? origin + path : path
        guard let url = URL(string: address), url.scheme == "https", image || path.hasPrefix("/api/") else {
            result.finish(status: 0, body: "")
            return
        }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 30)
        request.httpMethod = image ? "GET" : method
        if let body {
            request.httpBody = Data(body.utf8)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        URLSession.shared.dataTask(with: request) { data, response, _ in
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            let bytes = data ?? Data()
            if image && bytes.count > 8 * 1024 * 1024 {
                result.finish(status: 413, body: "")
                return
            }
            result.finish(status: Int32(code), body: image ? bytes.base64EncodedString() : String(decoding: bytes, as: UTF8.self))
        }.resume()
    }

    func storage(operation: String, key: String, expected: String?, value: String?, result: IosReply) {
        database.async {
            do {
                let fm = FileManager.default
                let base = try fm.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true)
                    .appendingPathComponent("workspace", isDirectory: true)
                try fm.createDirectory(at: base, withIntermediateDirectories: true)
                let name = Data(key.utf8).base64EncodedString().replacingOccurrences(of: "/", with: "_")
                let file = base.appendingPathComponent(name)
                if operation == "clear" {
                    for url in try fm.contentsOfDirectory(at: base, includingPropertiesForKeys: nil) {
                        let encoded = url.lastPathComponent.replacingOccurrences(of: "_", with: "/")
                        if let raw = Data(base64Encoded: encoded), String(decoding: raw, as: UTF8.self).hasPrefix(key) {
                            try fm.removeItem(at: url)
                        }
                    }
                    result.finish(status: 200, body: "")
                    return
                }
                let previous = fm.fileExists(atPath: file.path) ? try String(contentsOf: file, encoding: .utf8) : nil
                if operation == "get" {
                    result.finish(status: previous == nil ? 404 : 200, body: previous ?? "")
                } else if previous != expected {
                    result.finish(status: 409, body: "")
                } else {
                    if let value {
                        try Data(value.utf8).write(to: file, options: [.atomic, .completeFileProtection])
                    } else if previous != nil {
                        try fm.removeItem(at: file)
                    }
                    result.finish(status: 200, body: "")
                }
            } catch {
                result.finish(status: 0, body: "")
            }
        }
    }

    func play(url: String?) {
        music?.pause()
        music = nil
        if let address = url, let link = URL(string: address), link.scheme == "https" {
            music = AVPlayer(url: link)
            music?.play()
        }
    }
}

private struct DndView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosEntryKt.dndViewController(host: AppHost())
    }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

@main
struct DndApp: App {
    var body: some Scene {
        WindowGroup {
            DndView().ignoresSafeArea().preferredColorScheme(.dark)
        }
    }
}
