// SPDX-License-Identifier: GPL-3.0-or-later
import FonebrewCore
import SwiftUI

@main
struct FonebrewPhone: App {
    @UIApplicationDelegateAdaptor(Starter.self) private var starter
    @Environment(\.scenePhase) private var phase
    var body: some Scene {
        WindowGroup {
            House().environment(starter.shown).environment(starter.way).preferredColorScheme(scheme(starter.shown.settings.now.look)).tint(Hyle.violet)
                .onOpenURL { starter.way.take($0, starter.shown) }
        }
        .onChange(of: phase) { _, now in
            fb_hold(now == .background)
            if now == .active { starter.shown.app.lookIn {} } else { starter.shown.app.develop.keepWords() }
        }
    }
    private func scheme(_ look: String) -> ColorScheme? { switch look.lowercased() { case "dark": .dark; case "light": .light; default: nil } }
}

final class Starter: NSObject, UIApplicationDelegate {
    let shown: Shown; let way = Way()

    override init() {
        let files = FileManager.default; let args = ProcessInfo.processInfo.arguments
        let tour = args.contains("-tour")
        var home = files.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("Fonebrew", isDirectory: true)
        var cache = files.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        if tour {
            // The pictures of the app are taken from an empty place of their own, with a model that repeats what it is told.
            home = files.temporaryDirectory.appendingPathComponent("tour", isDirectory: true); cache = home.appendingPathComponent("cache")
            if args.contains("-fresh") { try? files.removeItem(at: home) }
            FonebrewCore.Fonebrew.companion.withStandInModel(on: true)
        }
        try? files.createDirectory(at: home, withIntermediateDirectories: true); try? files.createDirectory(at: cache, withIntermediateDirectories: true)
        // Chats and models stay out of iCloud backup: Fonebrew makes copies only where you say.
        var no = URLResourceValues(); no.isExcludedFromBackup = true; try? home.setResourceValues(no)
        ThisPhone.shared.setUp(llama: Llama.shared, sign: Signer.shared)
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0"
        shown = Shown(FonebrewCore.Fonebrew(files: home.path, cache: cache.path, assets: Bundle.main.resourceURL!.appendingPathComponent("assets").path, version: version))
        super.init()
        way.tour = tour
    }
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        ThisPhone.shared.attach(f: shown.app)
        shown.app.start()
        // The walk through the app also brings a very small real model, from a file on the Mac that runs it.
        let args = ProcessInfo.processInfo.arguments
        if way.tour, let i = args.firstIndex(of: "-model"), i + 1 < args.count {
            let from = URL(fileURLWithPath: args[i + 1]), to = FileManager.default.temporaryDirectory.appendingPathComponent(from.lastPathComponent)
            try? FileManager.default.removeItem(at: to); try? FileManager.default.copyItem(at: from, to: to)
            shown.app.models.bringIn(path: to.path, name: to.lastPathComponent)
        }
        return true
    }
}

/// What one room shows, kept up to date for SwiftUI.
@Observable final class Live<S: AnyObject> {
    private(set) var now: S
    @ObservationIgnored private var watch: Watch?
    init(_ feed: Feed<S>) {
        now = feed.now
        watch = feed.watch { [weak self] in self?.now = $0 }
    }
    deinit { watch?.stop() }
}

@Observable final class Shown {
    @ObservationIgnored let app: FonebrewCore.Fonebrew
    let chat: Live<ChatState>, chats: Live<ChatsState>, tree: Live<TreeState>, models: Live<ModelsState>, settings: Live<SettingsState>, loops: Live<LoopsState>, edit: Live<EditState>
    let documents: Live<DocumentsState>, todo: Live<TodoState>, develop: Live<DevelopState>, agent: Live<AgentState>, builds: Live<CiState>, checks: Live<ChecksState>
    let runs: Live<RunsState>, search: Live<SearchState>, incognito: Live<IncognitoState>, voices: Live<VoicesState>, notice: Live<FonebrewCore.Fonebrew.Said>
    @ObservationIgnored let mouth = PhoneMouth()

    init(_ a: FonebrewCore.Fonebrew) {
        app = a
        chat = Live(a.chat.state); chats = Live(a.chats.state); tree = Live(a.tree.state); models = Live(a.models.state); settings = Live(a.settings.state); loops = Live(a.loops.state); edit = Live(a.loops.edit)
        documents = Live(a.documents.state); todo = Live(a.todo.state); develop = Live(a.develop.state); agent = Live(a.develop.agent); builds = Live(a.develop.builds); checks = Live(a.develop.checks)
        runs = Live(a.runs.state); search = Live(a.search.state); incognito = Live(a.incognito.state); voices = Live(a.voices.state); notice = Live(a.notice)
    }
}

extension UiTurn: @retroactive Identifiable {}
extension UiRow: @retroactive Identifiable {}
extension UiBlock: @retroactive Identifiable {}
extension UiSize: @retroactive Identifiable {}
extension UiPlace: @retroactive Identifiable {}
extension UiVoiceAnswer: @retroactive Identifiable {}
extension UiChat: @retroactive Identifiable {}
extension UiPicture: @retroactive Identifiable {}
extension UiTidy: @retroactive Identifiable {}
extension UiModel: @retroactive Identifiable {}
extension UiShelfModel: @retroactive Identifiable {}
extension UiProvider: @retroactive Identifiable {}
extension UiSeat: @retroactive Identifiable {}
extension UiFree: @retroactive Identifiable {}
extension UiLoop: @retroactive Identifiable {}
extension UiRunStep: @retroactive Identifiable {}
extension UiStep: @retroactive Identifiable {}
extension UiWayOut: @retroactive Identifiable {}
extension UiWay: @retroactive Identifiable {}
extension UiFamily: @retroactive Identifiable {}
extension UiTreeRow: @retroactive Identifiable {}
extension UiPrivateTurn: @retroactive Identifiable {}
extension UiTask: @retroactive Identifiable {}
extension UiHit: @retroactive Identifiable {}
extension UiVoice: @retroactive Identifiable {}
extension UiProposal: @retroactive Identifiable {}
extension UiHost: @retroactive Identifiable {}
extension UiUse: @retroactive Identifiable {}
extension UiCheck: @retroactive Identifiable {}
extension UiCiRun: @retroactive Identifiable {}
extension UiRecordLine: @retroactive Identifiable {}
extension UiRecord: @retroactive Identifiable {}
extension UiRunSheet: @retroactive Identifiable { public var id: String { loopId } }
extension UiFile: @retroactive Identifiable { public var id: String { path } }
extension UiChange: @retroactive Identifiable { public var id: String { path } }
extension UiClash: @retroactive Identifiable { public var id: String { path } }
extension UiFileDiff: @retroactive Identifiable { public var id: String { path } }

/// A file picked or shared, copied to where the app can read it.
func taken(_ url: URL) -> URL? {
    let open = url.startAccessingSecurityScopedResource(); defer { if open { url.stopAccessingSecurityScopedResource() } }
    let to = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
    try? FileManager.default.createDirectory(at: to, withIntermediateDirectories: true)
    let file = to.appendingPathComponent(url.lastPathComponent)
    do { try FileManager.default.copyItem(at: url, to: file); return file } catch { return nil }
}
