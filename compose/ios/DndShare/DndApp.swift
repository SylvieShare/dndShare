import SwiftUI
import DndKit

private struct DndView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        IosEntryKt.dndViewController()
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
