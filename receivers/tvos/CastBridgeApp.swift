import SwiftUI
import AVKit

@main
struct CastBridgeApp: App {
    var body: some Scene {
        WindowGroup { Receiver() }
    }
}

struct Receiver: View {
    @State private var address = "http://"
    @State private var player: AVPlayer?
    @State private var photo: UIImage?
    @State private var frames: Task<Void, Never>?
    @State private var error = ""

    var body: some View {
        Group {
            if let player {
                VideoPlayer(player: player).onAppear { player.play() }
            } else if let photo {
                Image(uiImage: photo).resizable().scaledToFit()
            } else {
                VStack {
                    Text("CastBridge").font(.title)
                    TextField("URL completa del teléfono", text: $address)
                    HStack {
                        Button("Video") { open(video: true) }
                        Button("Foto") { open() }
                        Button("Pantalla") { open(live: true) }
                    }
                    Text(error)
                }.padding(100)
            }
        }
        .onExitCommand { stop() }
        .onDisappear { stop() }
    }

    private func stop() {
        frames?.cancel()
        frames = nil
        player?.pause()
        player = nil
        photo = nil
    }

    private func open(video: Bool = false, live: Bool = false) {
        stop()
        error = ""
        guard let url = URL(string: address + "/media"),
              url.scheme == "http", url.host != nil, url.port == 8090 else {
            error = "Revisa la dirección de CastBridge"
            return
        }
        if video {
            player = AVPlayer(url: url)
            return
        }
        frames = Task { @MainActor in
            do {
                repeat {
                    let request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData,
                                             timeoutInterval: 8)
                    let (data, _) = try await URLSession.shared.data(for: request)
                    try Task.checkCancellation()
                    guard let image = UIImage(data: data) else { throw URLError(.cannotDecodeContentData) }
                    photo = image
                    if live { try await Task.sleep(nanoseconds: 160_000_000) }
                } while live
            } catch {
                if !Task.isCancelled {
                    photo = nil
                    self.error = "Revisa la red, la sesión y el formato."
                }
            }
        }
    }
}
