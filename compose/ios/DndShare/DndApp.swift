import SwiftUI
import Security
import CryptoKit
import AVFoundation
import PhotosUI
import ImageIO
import UniformTypeIdentifiers
import DndKit

private final class Stream: NSObject, IosStream {
    var task: Task<Void, Never>?
    func stop() { task?.cancel() }
}

private final class AppHost: NSObject, IosHost, PHPickerViewControllerDelegate, UIDocumentPickerDelegate {
    private struct Authentication: Decodable {
        let auth: Bool
    }

    private let sessionCookies = SessionCookies.shared
    weak var root: UIViewController?
    private var photoReply: IosReply?
    private var photoLimit = 0
    private var multiplePhotos = false
    private var galleryProviders: [NSItemProvider] = []
    #if DND_IOS_FIXTURE && targetEnvironment(simulator)
    private let origin = "https://127.0.0.1:18645"
    #else
    private let origin = "https://dndshare.ru"
    #endif
    private let database = DispatchQueue(label: "ru.dndshare.preview.storage")
    private enum FileKind: String {
        case audio, image, video, svg
        var type: UTType {
            switch self {
            case .audio: return .audio
            case .image: return .image
            case .video: return .movie
            case .svg: return .svg
            }
        }
        var endpoint: String? {
            switch self {
            case .audio: return "/api/music/tracks"
            case .image: return "/api/storage/images"
            case .video: return "/api/storage/videos"
            case .svg: return nil
            }
        }
        var limit: Int {
            switch self {
            case .audio: return 50 * 1024 * 1024
            case .image: return 15 * 1024 * 1024
            case .video: return 100 * 1024 * 1024
            case .svg: return 512 * 1024
            }
        }
    }
    private var picking: (kind: FileKind, reply: IosReply)?

    func calculateBook(input: String) -> String {
        let bytes = Data(input.utf8)
        guard let count = Int32(exactly: bytes.count) else { return "{}" }
        return bytes.withUnsafeBytes { (buffer: UnsafeRawBufferPointer) -> String in
            guard let value = DndSheetRules(buffer.baseAddress, count) else { return #"{"error":"unavailable"}"# }
            defer { free(value) }
            return String(cString: value)
        }
    }

    func subscribe(path: String, listener: IosReply) -> IosStream {
        let handle = Stream()
        handle.task = Task {
            defer { listener.finish(status: 0, body: "") }
            guard path.hasPrefix("/api/sessions/") || path.hasPrefix("/api/public/sessions/"),
                  let url = URL(string: origin + path) else { return }
            do {
                var request = sessionCookies.request(to: url, timeout: 65)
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
        #if DND_IOS_FIXTURE && targetEnvironment(simulator)
        guard url.host == "127.0.0.1", url.port == 18645 else {
            result.finish(status: 0, body: "")
            return
        }
        #endif
        let loggingOut = method == "POST" && path == "/api/user/logout"
        let loggingIn = method == "POST" && path == "/api/user/auth"
        let registering = method == "POST" && path == "/api/user/registration"
        let logoutCookies = loggingOut ? sessionCookies.currentSession(at: url) : []
        let temporarySession = loggingIn || registering ? sessionCookies.temporarySignInSession() : nil
        let session = temporarySession ?? URLSession.shared
        var request = sessionCookies.request(to: url, timeout: 30, usesTemporaryCookies: temporarySession != nil)
        request.httpMethod = image ? "GET" : method
        if let body {
            request.httpBody = Data(body.utf8)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        session.dataTask(with: request) { [sessionCookies] data, reply, _ in
            defer { temporarySession?.finishTasksAndInvalidate() }
            let response = reply as? HTTPURLResponse
            let code = response?.statusCode ?? 0
            let bytes = data ?? Data()
            if code == 200, response?.url == url {
                do {
                    if loggingOut {
                        try sessionCookies.endSession(logoutCookies)
                    } else if let temporarySession {
                        let authenticated = (try? JSONDecoder().decode(Authentication.self, from: bytes))?.auth == true
                        if registering || authenticated {
                            try sessionCookies.acceptSession(from: temporarySession, at: url)
                        }
                    }
                } catch {
                    result.finish(status: 500, body: "")
                    return
                }
            }
            if image && bytes.count > 8 * 1024 * 1024 {
                result.finish(status: 413, body: "")
                return
            }
            result.finish(status: Int32(code), body: image ? bytes.base64EncodedString() : String(decoding: bytes, as: UTF8.self))
        }.resume()
    }

    private func draftKey(create: Bool) throws -> SymmetricKey {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "ru.dndshare.preview.drafts",
            kSecAttrAccount as String: "v1"
        ]
        var read = query
        read[kSecReturnData as String] = true
        var item: CFTypeRef?
        let status = SecItemCopyMatching(read as CFDictionary, &item)
        if status == errSecSuccess, let bytes = item as? Data { return SymmetricKey(data: bytes) }
        guard create && status == errSecItemNotFound else { throw CocoaError(.fileReadNoPermission) }
        let key = SymmetricKey(size: .bits256)
        var record = query
        record[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
        record[kSecValueData as String] = key.withUnsafeBytes { Data($0) }
        guard SecItemAdd(record as CFDictionary, nil) == errSecSuccess else { throw CocoaError(.fileWriteNoPermission) }
        return key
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
                if operation == "protect" || operation == "recover" {
                    let secret = try self.draftKey(create: operation == "protect")
                    guard let value else { throw CocoaError(.fileReadCorruptFile) }
                    let label = Data(key.utf8)
                    if operation == "protect" {
                        let box = try AES.GCM.seal(Data(value.utf8), using: secret, authenticating: label)
                        guard let bytes = box.combined else { throw CocoaError(.fileWriteUnknown) }
                        result.finish(status: 200, body: bytes.base64EncodedString())
                    } else {
                        guard let bytes = Data(base64Encoded: value) else { throw CocoaError(.fileReadCorruptFile) }
                        let box = try AES.GCM.SealedBox(combined: bytes)
                        let plain = try AES.GCM.open(box, using: secret, authenticating: label)
                        result.finish(status: 200, body: String(decoding: plain, as: UTF8.self))
                    }
                    return
                }
                if operation == "clear" || operation == "keys" {
                    var keys: [String] = []
                    for url in try fm.contentsOfDirectory(at: base, includingPropertiesForKeys: nil) {
                        let encoded = url.lastPathComponent.replacingOccurrences(of: "_", with: "/")
                        guard let raw = Data(base64Encoded: encoded) else { continue }
                        let name = String(decoding: raw, as: UTF8.self)
                        if !name.hasPrefix(key) { continue }
                        if operation == "keys" { keys.append(name) }
                        else { try fm.removeItem(at: url) }
                    }
                    result.finish(status: 200, body: String(decoding: try JSONEncoder().encode(keys), as: UTF8.self))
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

    func pickPhoto(limit: Int32, multiple: Bool, result: IosReply) {
        DispatchQueue.main.async {
            guard self.photoReply == nil, var presenter = self.root else {
                result.finish(status: 0, body: "")
                return
            }
            while let next = presenter.presentedViewController { presenter = next }
            var configuration = PHPickerConfiguration()
            configuration.filter = .images
            configuration.selectionLimit = multiple ? 0 : 1
            if #available(iOS 15, *), multiple { configuration.selection = .ordered }
            self.multiplePhotos = multiple
            let picker = PHPickerViewController(configuration: configuration)
            self.photoReply = result
            self.photoLimit = Int(limit)
            picker.delegate = self
            presenter.present(picker, animated: true)
        }
    }

    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let reply = photoReply else { return }
        let limit = photoLimit
        photoReply = nil
        guard let provider = results.first?.itemProvider else {
            reply.finish(status: 204, body: "")
            return
        }
        if multiplePhotos {
            galleryProviders = results.map { $0.itemProvider }
            let names = galleryProviders.map { $0.suggestedName ?? "Фото" }
            guard let data = try? JSONEncoder().encode(names) else {
                galleryProviders = []
                reply.finish(status: 0, body: "")
                return
            }
            reply.finish(status: 200, body: String(decoding: data, as: UTF8.self))
        } else {
            readPhoto(provider, limit: limit, edge: 2048, reply: reply)
        }
    }

    func galleryPhoto(index: Int32, result: IosReply) {
        DispatchQueue.main.async {
            guard self.galleryProviders.indices.contains(Int(index)) else {
                result.finish(status: 404, body: "")
                return
            }
            self.readPhoto(self.galleryProviders[Int(index)], limit: 32 * 1024 * 1024, edge: 4096, reply: result)
        }
    }

    func releaseGallery() {
        DispatchQueue.main.async { self.galleryProviders = [] }
    }

    func saveImage(name: String, encoded: String, result: IosReply) {
        DispatchQueue.main.async {
            guard var presenter = self.root, !name.contains("/"), name != ".", name != "..",
                  let data = Data(base64Encoded: encoded) else {
                result.finish(status: 400, body: "")
                return
            }
            let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
            do {
                try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: false)
                let file = directory.appendingPathComponent(name)
                try data.write(to: file)
                while let next = presenter.presentedViewController { presenter = next }
                let panel = UIActivityViewController(activityItems: [file], applicationActivities: nil)
                panel.popoverPresentationController?.sourceView = presenter.view
                panel.popoverPresentationController?.sourceRect = CGRect(x: presenter.view.bounds.midX,
                    y: presenter.view.bounds.midY, width: 1, height: 1)
                panel.completionWithItemsHandler = { _,_,_,error in
                    try? FileManager.default.removeItem(at: directory)
                    result.finish(status: error == nil ? 204 : 400, body: "")
                }
                presenter.present(panel, animated: true)
            } catch {
                try? FileManager.default.removeItem(at: directory)
                result.finish(status: 400, body: "")
            }
        }
    }

    private func readPhoto(_ provider: NSItemProvider, limit: Int, edge: Int, reply: IosReply) {
        provider.loadFileRepresentation(forTypeIdentifier: UTType.image.identifier) { url, _ in
            guard let url, let info = try? url.resourceValues(forKeys: [.fileSizeKey]), let bytes = info.fileSize else {
                reply.finish(status: 0, body: "")
                return
            }
            guard bytes <= limit else { reply.finish(status: 413, body: ""); return }
            let options: [CFString: Any] = [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceCreateThumbnailWithTransform: true,
                kCGImageSourceThumbnailMaxPixelSize: edge
            ]
            guard let src = CGImageSourceCreateWithURL(url as CFURL, nil),
                  let image = CGImageSourceCreateThumbnailAtIndex(src, 0, options as CFDictionary),
                  let data = UIImage(cgImage: image).pngData() else {
                reply.finish(status: 0, body: "")
                return
            }
            reply.finish(status: 200, body: data.base64EncodedString())
        }
    }

    func decodeBasis(encoded: String, level: Int32, width: Int32, height: Int32) -> String? {
        guard width >= 1, height >= 1, width <= 1024, height <= 1024, level >= 0, level < 14,
              let data = Data(base64Encoded: encoded), data.count <= 4 * 1024 * 1024 else { return nil }
        let count = Int(width * height * 4)
        var buffer = Data(count: count)
        let status = data.withUnsafeBytes { input in
            buffer.withUnsafeMutableBytes { output in
                dnd_decode_basis(input.bindMemory(to: UInt8.self).baseAddress, UInt32(data.count), UInt32(level),
                    UInt32(width), UInt32(height), output.bindMemory(to: UInt8.self).baseAddress, UInt32(count))
            }
        }
        return status == 1 ? buffer.base64EncodedString() : nil
    }

    func postPhoto(encoded: String, path: String, icon: Bool, decalName: String?, result: IosReply) {
        guard let data = Data(base64Encoded: encoded), path.hasPrefix("/api/"), let url = URL(string: origin + path) else {
            result.finish(status: 0, body: "")
            return
        }
        let boundary = "dndshare-" + UUID().uuidString
        var body = Data()
        if let name = decalName {
            body.append(Data("--\(boundary)\r\nContent-Disposition: form-data; name=\"category\"\r\n\r\ncustom\r\n".utf8))
            body.append(Data("--\(boundary)\r\nContent-Disposition: form-data; name=\"name\"\r\n\r\n\(name)\r\n".utf8))
        }
        if icon {
            body.append(Data("--\(boundary)\r\nContent-Disposition: form-data; name=\"purpose\"\r\n\r\ncharacter_icon\r\n".utf8))
        }
        let svg = path.hasSuffix("/svg")
        let name = svg ? "icon.svg" : "portrait.png"
        let mime = svg ? "image/svg+xml" : "image/png"
        body.append(Data("--\(boundary)\r\nContent-Disposition: form-data; name=\"file\"; filename=\"\(name)\"\r\nContent-Type: \(mime)\r\n\r\n".utf8))
        body.append(data)
        body.append(Data("\r\n--\(boundary)--\r\n".utf8))
        var request = sessionCookies.request(to: url, timeout: 60)
        request.httpMethod = "POST"
        if path.contains("/preview?signature=") {
            body = data
            request.setValue("image/webp", forHTTPHeaderField: "Content-Type")
        } else {
            request.setValue("multipart/form-data; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
        }
        let session = URLSession(configuration: .default, delegate: PhotoDelegate(), delegateQueue: nil)
        session.uploadTask(with: request, from: body) { responseBody, response, _ in
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            result.finish(status: Int32(status), body: String(decoding: responseBody ?? Data(), as: UTF8.self))
        }.resume()
        session.finishTasksAndInvalidate()
    }

    func printPage(title: String, document: String) {
        DispatchQueue.main.async {
            guard let view = self.root?.view, UIPrintInteractionController.isPrintingAvailable else { return }
            let printer = UIPrintInteractionController.shared
            let info = UIPrintInfo(dictionary: nil)
            info.jobName = title
            info.outputType = .general
            printer.printInfo = info
            printer.printFormatter = UIMarkupTextPrintFormatter(markupText: document)
            if UIDevice.current.userInterfaceIdiom == .pad {
                printer.present(from: CGRect(x: view.bounds.midX, y: 0, width: 1, height: 1),
                                in: view, animated: true, completionHandler: nil)
            } else {
                printer.present(animated: true, completionHandler: nil)
            }
        }
    }

    func audioChannel() -> IosAudio { SoundChannel() }

    func localTimestamp(seconds: Double) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "ru_RU")
        formatter.timeZone = .autoupdatingCurrent
        formatter.dateFormat = "dd.MM.yyyy, HH:mm:ss"
        return formatter.string(from: Date(timeIntervalSince1970: seconds))
    }

    func localDate() -> String {
        let calendar = Calendar(identifier: .gregorian)
        let date = calendar.dateComponents([.year, .month, .day], from: Date())
        return String(format: "%04d-%02d-%02d", date.year ?? 1970, date.month ?? 1, date.day ?? 1)
    }

    func uploadFile(family: String, result: IosReply) {
        DispatchQueue.main.async {
            guard let kind = FileKind(rawValue: family) else {
                result.finish(status: 400, body: "")
                return
            }
            guard self.picking == nil, let root = self.root, root.presentedViewController == nil else {
                result.finish(status: 409, body: "")
                return
            }
            self.picking = (kind, result)
            let picker = UIDocumentPickerViewController(forOpeningContentTypes: [kind.type], asCopy: false)
            picker.delegate = self
            picker.allowsMultipleSelection = false
            root.present(picker, animated: true)
        }
    }

    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
        let reply = picking?.reply
        picking = nil
        reply?.finish(status: 204, body: "")
    }

    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        guard let (kind, result) = picking else { return }
        picking = nil
        guard let source = urls.first else {
            result.finish(status: 400, body: "")
            return
        }
        DispatchQueue.global(qos: .userInitiated).async {
            let security = source.startAccessingSecurityScopedResource()
            defer { if security { source.stopAccessingSecurityScopedResource() } }
            let manager = FileManager.default
            let body = manager.temporaryDirectory.appendingPathComponent("upload-" + UUID().uuidString)
            var submitted = false
            defer { if !submitted { try? manager.removeItem(at: body) } }
            do {
                let info = try source.resourceValues(forKeys: [.fileSizeKey, .contentTypeKey, .isRegularFileKey])
                if kind == .svg {
                    guard info.isRegularFile == true, info.contentType?.conforms(to: .svg) == true else {
                        result.finish(status: 400, body: "")
                        return
                    }
                    let handle = try FileHandle(forReadingFrom: source)
                    defer { try? handle.close() }
                    let data = try handle.read(upToCount: kind.limit + 1) ?? Data()
                    guard data.count <= kind.limit else { result.finish(status: 413, body: ""); return }
                    guard let text = String(data: data, encoding: .utf8) else { result.finish(status: 400, body: ""); return }
                    result.finish(status: 200, body: text)
                    return
                }
                guard let endpoint = kind.endpoint, let url = URL(string: self.origin + endpoint),
                      info.isRegularFile == true, let mime = info.contentType?.preferredMIMEType,
                      mime.hasPrefix(kind.rawValue + "/"), !mime.contains("\r"), !mime.contains("\n") else {
                    result.finish(status: 400, body: "")
                    return
                }
                guard let length = info.fileSize, length > 0, length <= kind.limit else {
                    result.finish(status: 413, body: "")
                    return
                }
                let boundary = "dndshare-" + UUID().uuidString
                let name = source.lastPathComponent.components(separatedBy:
                    CharacterSet.controlCharacters.union(CharacterSet(charactersIn: "\"\\/;"))).joined(separator: "_")
                let header = "--\(boundary)\r\nContent-Disposition: form-data; name=\"file\"; filename=\"\(name)\"\r\nContent-Type: \(mime)\r\n\r\n"
                guard manager.createFile(atPath: body.path, contents: Data(header.utf8)) else {
                    result.finish(status: 0, body: "")
                    return
                }
                do {
                    let stream = try FileHandle(forReadingFrom: source)
                    defer { try? stream.close() }
                    let out = try FileHandle(forWritingTo: body)
                    defer { try? out.close() }
                    try out.seekToEnd()
                    var total = 0
                    while let chunk = try stream.read(upToCount: 65536), !chunk.isEmpty {
                        total += chunk.count
                        if total > kind.limit { result.finish(status: 413, body: ""); return }
                        try out.write(contentsOf: chunk)
                    }
                    guard total == length else { result.finish(status: 400, body: ""); return }
                    try out.write(contentsOf: Data("\r\n--\(boundary)--\r\n".utf8))
                }
                var request = self.sessionCookies.request(to: url, timeout: 180)
                request.httpMethod = "POST"
                request.setValue("multipart/form-data; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
                let session = URLSession(configuration: .default, delegate: PhotoDelegate(), delegateQueue: nil)
                submitted = true
                session.uploadTask(with: request, fromFile: body) { data, response, _ in
                    try? manager.removeItem(at: body)
                    let code = (response as? HTTPURLResponse)?.statusCode ?? 0
                    let text = data.flatMap { String(data: $0, encoding: .utf8) } ?? ""
                    result.finish(status: Int32(code), body: kind == .audio ? "" : text)
                }.resume()
                session.finishTasksAndInvalidate()
            } catch { result.finish(status: 0, body: "") }
        }
    }
}

private final class SoundChannel: NSObject, IosAudio {
    private var player: AVPlayer?
    private var paused = false
    private var invalid = false
    private var interruption: NSObjectProtocol?
    private var route: NSObjectProtocol?

    private func observeAudio() {
        let center = NotificationCenter.default
        interruption = center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
            if (note.userInfo?[AVAudioSessionInterruptionTypeKey] as? NSNumber)?.uintValue == AVAudioSession.InterruptionType.began.rawValue {
                self?.pause()
            }
        }
        route = center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] note in
            if (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? NSNumber)?.uintValue == AVAudioSession.RouteChangeReason.oldDeviceUnavailable.rawValue {
                self?.pause()
            }
        }
    }

    func state() -> String {
        if invalid { return "Failed" }
        guard let p = player else { return "Idle" }
        if p.status == .failed || p.currentItem?.status == .failed { return "Failed" }
        if paused { return "Paused" }
        if length() > 0 && seconds() >= length() - 0.02 && p.rate == 0 { return "Ended" }
        return p.timeControlStatus == .playing ? "Playing" : "Loading"
    }

    func seconds() -> Double {
        let value = player?.currentTime().seconds ?? 0
        return value.isFinite ? max(0, value) : 0
    }

    func length() -> Double {
        let value = player?.currentItem?.duration.seconds ?? 0
        return value.isFinite ? max(0, value) : 0
    }

    func open(url: String, start: Double, volume: Float) {
        releaseAudio()
        guard let address = URL(string: url), address.scheme == "https" else { invalid = true; return }
        observeAudio()
        player = AVPlayer(url: address)
        player?.volume = volume
        if start > 0 { seek(seconds: start) }
        player?.play()
    }

    func volume(level: Float) { player?.volume = level }
    func pause() { paused = true; player?.pause() }
    func resumeAudio() { paused = false; player?.play() }
    func seek(seconds: Double) { player?.seek(to: CMTime(seconds: seconds, preferredTimescale: 1000)) }
    func releaseAudio() {
        if let token = interruption { NotificationCenter.default.removeObserver(token); interruption = nil }
        if let token = route { NotificationCenter.default.removeObserver(token); route = nil }
        player?.pause()
        player = nil
        paused = false
        invalid = false
    }
}

private final class PhotoDelegate: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

private struct DndView: UIViewControllerRepresentable {
    let navigation: DndKit.Navigation
    func makeUIViewController(context: Context) -> UIViewController {
        let host = AppHost()
        let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? ""
        let controller = IosEntryKt.dndViewController(host: host, navigation: navigation, versionName: version)
        host.root = controller
        return controller
    }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

private struct PreviewWindow: View {
    @State private var navigation = IosEntryKt.previewNavigation()
    var body: some View {
        DndView(navigation: navigation).ignoresSafeArea().preferredColorScheme(.dark)
            .onOpenURL { url in
                _ = navigation.openLink(address: url.absoluteString)
            }
            .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { activity in
                if let url = activity.webpageURL { _ = navigation.openLink(address: url.absoluteString) }
            }
    }
}

@main
struct DndApp: App {
    var body: some Scene {
        WindowGroup {
            PreviewWindow()
        }
    }
}
