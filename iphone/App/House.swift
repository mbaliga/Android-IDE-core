// SPDX-License-Identifier: GPL-3.0-or-later
import FonebrewCore
import SwiftUI

/// The rooms, laid out around the chat: conversations to the left, settings to the right, the to-do above,
/// projects below. Pinching in from the chat shows its tree, and pinching out the loops.
enum Room: String, CaseIterable { case chat, chats, settings, todo, develop, tree, loops, search
    var name: String { switch self { case .chat: "Chat"; case .chats: "Conversations"; case .settings: "Settings"; case .todo: "Product"; case .develop: "Develop"; case .tree: "Tree"; case .loops: "Loops"; case .search: "Search" } }
    var from: Edge { switch self { case .chats: .leading; case .settings: .trailing; case .todo: .top; case .develop: .bottom; default: .bottom } }
}

@MainActor @Observable final class Way {
    var room: Room = .chat
    var map = false
    var sheet: Over?
    var tour = false
    var settingsTab = "Models"
    var developTab = "Files"
    enum Over: String, Identifiable { case documents, voices, talk, incognito, me, runs, limit, modes; var id: String { rawValue } }

    func go(_ to: Room) {
        guard to != room else { map = false; return }
        Sounds.room(); UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        withAnimation(UIAccessibility.isReduceMotionEnabled ? .easeInOut(duration: 0.15) : .spring(duration: 0.38, bounce: 0.12)) { map = false; room = to }
    }
    /// A file opened with Fonebrew from elsewhere.
    func take(_ url: URL, _ s: Shown) {
        guard url.isFileURL, let file = taken(url) else { return }
        if file.lastPathComponent.hasSuffix(".floop.json") || file.pathExtension == "floop" { incoming = file; go(.loops) }
        else { sheet = .documents; s.app.documents.add(path: file.path, name: file.lastPathComponent) { s.app.documents.open(id: $0) } }
    }
    var incoming: URL?
}

struct House: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    @State private var said: String?
    var body: some View {
        @Bindable var way = way
        ZStack {
            Hyle.ground.ignoresSafeArea()
            room(way.room).id(way.room).transition(shift(way.room)).accessibilityHidden(way.map)
            if way.map { MapView().transition(.opacity.combined(with: .scale(scale: 1.04))).zIndex(2) }
            if let said { VStack { Spacer(); Text(said).font(.jakarta(14)).foregroundStyle(Hyle.text).padding(.horizontal, 20).padding(.vertical, 14).background(Hyle.raised, in: Capsule()).padding(.horizontal, 24).padding(.bottom, 96) }.transition(.opacity).zIndex(3).allowsHitTesting(false) }
        }
        .simultaneousGesture(MagnifyGesture().onEnded { g in
            if way.map { return }
            if g.magnification < 0.8 { way.go(way.room == .loops ? .chat : .tree) } else if g.magnification > 1.25 { way.go(way.room == .tree ? .chat : .loops) }
        })
        .sheet(item: $way.sheet) { which in
            switch which {
            case .documents: DocumentsPage()
            case .voices: VoicesPage()
            case .talk: TalkPage()
            case .incognito: IncognitoPage()
            case .me: MePage()
            case .runs: RunsPage()
            case .limit: LimitPage()
            case .modes: ModesPage()
            }
        }
        .onChange(of: s.notice.now.turn) { _, _ in
            guard let line = s.notice.now.line else { return }
            withAnimation { said = line }; UIAccessibility.post(notification: .announcement, argument: line)
            Task { try? await Task.sleep(for: .seconds(4)); if said == line { withAnimation { said = nil } } }
        }
        .onChange(of: s.settings.now.sounds, initial: true) { _, on in Sounds.on = on && !way.tour }
    }
    @ViewBuilder private func room(_ r: Room) -> some View {
        switch r {
        case .chat: ChatView()
        case .chats: ChatsView()
        case .settings: SettingsView()
        case .todo: TodoView()
        case .develop: DevelopView()
        case .tree: TreeView()
        case .loops: LoopsView()
        case .search: SearchView()
        }
    }
    private func shift(_ r: Room) -> AnyTransition {
        if UIAccessibility.isReduceMotionEnabled { return .opacity }
        switch r {
        case .chat: return .opacity
        case .tree: return .scale(scale: 1.15).combined(with: .opacity)
        case .loops: return .scale(scale: 0.85).combined(with: .opacity)
        default: return .move(edge: r.from).combined(with: .opacity)
        }
    }
}

/// The top of every room: its name, where its model works, and the way to the map.
struct Top<Left: View>: View {
    let title: String; let line: String?; var cloud: Bool? = nil; var tapLine: (() -> Void)? = nil; let left: Left
    @Environment(Way.self) private var way
    init(_ title: String, line: String? = nil, cloud: Bool? = nil, tapLine: (() -> Void)? = nil, @ViewBuilder left: () -> Left = { EmptyView() }) {
        self.title = title; self.line = line; self.cloud = cloud; self.tapLine = tapLine; self.left = left()
    }
    var body: some View {
        HStack(spacing: 12) {
            left
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.jakarta(18, .medium, .headline)).foregroundStyle(Hyle.text).lineLimit(1).accessibilityAddTraits(.isHeader)
                if let line {
                    Button { tapLine?() } label: {
                        HStack(spacing: 7) {
                            if let cloud { WhereDot(cloud: cloud) }
                            Text(line).font(.jakarta(13, .regular, .footnote)).foregroundStyle(Hyle.mid).lineLimit(1)
                            if tapLine != nil { Image(systemName: "chevron.down").font(.system(size: 9, weight: .bold)).foregroundStyle(Hyle.mid) }
                        }.frame(minHeight: tapLine == nil ? 0 : 28)
                    }.plain().disabled(tapLine == nil).accessibilityIdentifier("who")
                }
            }
            Spacer(minLength: 8)
            Button { Sounds.room(); withAnimation(.easeOut(duration: 0.22)) { way.map = true } } label: { CellGlyph().frame(width: 26, height: 26).frame(width: 48, height: 48).background(Hyle.surface, in: Circle()) }.plain()
                .says("Open the map").accessibilityIdentifier("map")
        }
        .padding(.leading, 24).padding(.trailing, 12).padding(.top, 8).padding(.bottom, 8)
        .contentShape(Rectangle())
        .gesture(DragGesture(minimumDistance: 30).onEnded { g in
            if g.translation.height > 60 && abs(g.translation.width) < g.translation.height { way.go(way.room == .develop ? .chat : .todo) }
        })
    }
}

/// Six cells around one.
struct CellGlyph: View {
    var body: some View {
        Canvas { c, size in
            let r = size.width * 0.17, mid = CGPoint(x: size.width / 2, y: size.height / 2)
            func cell(_ p: CGPoint, _ color: Color) { c.fill(Path(roundedRect: CGRect(x: p.x - r, y: p.y - r, width: 2 * r, height: 2 * r), cornerRadius: r * 0.72), with: .color(color)) }
            cell(mid, Hyle.violet)
            for i in 0..<6 { let a = Double(i) * .pi / 3 - .pi / 2; cell(CGPoint(x: mid.x + cos(a) * size.width * 0.37, y: mid.y + sin(a) * size.width * 0.37), Hyle.text) }
        }.accessibilityHidden(true)
    }
}

/// Goes to the neighbouring room when somebody swipes across from the side it is on.
struct Swipes: ViewModifier {
    let left: Room?, right: Room?; @Environment(Way.self) private var way
    func body(content: Content) -> some View {
        content.simultaneousGesture(DragGesture(minimumDistance: 24, coordinateSpace: .global).onEnded { g in
            let x = g.translation.width, y = g.translation.height
            guard abs(x) > 90, abs(x) > abs(y) * 2.2 else { return }
            if x > 0, let left { way.go(left) } else if x < 0, let right { way.go(right) }
        })
    }
}

/// Every room at once, each where a swipe would find it.
struct MapView: View {
    @Environment(Way.self) private var way; @Environment(Shown.self) private var s
    var body: some View {
        GeometryReader { g in
            let side = min(g.size.width - 32, 380, g.size.height * 0.56)
            ZStack {
                Hyle.ground.ignoresSafeArea().onTapGesture { close() }
                VStack(spacing: 0) {
                    Spacer()
                    beyond("Tree", "Zoom out", .tree, "arrow.down.right.and.arrow.up.left")
                    Spacer().frame(height: 20)
                    ZStack {
                        cell(.todo, "checklist", side, 0, -1); cell(.chats, "bubble.left.and.bubble.right", side, -1, 0); cell(.settings, "slider.horizontal.3", side, 1, 0); cell(.develop, "chevron.left.forwardslash.chevron.right", side, 0, 1)
                        cell(.chat, "bubble.left", side, 0, 0)
                    }.frame(width: side, height: side)
                    Spacer().frame(height: 20)
                    beyond("Loops", "Zoom in", .loops, "arrow.up.left.and.arrow.down.right")
                    Spacer()
                    HStack {
                        Button { way.go(.search) } label: { Label("Search", systemImage: "magnifyingglass").font(.jakarta(16, .medium)).foregroundStyle(Hyle.text).padding(.horizontal, 22).frame(height: 56).background(Hyle.surface, in: Capsule()) }.plain().accessibilityIdentifier("to search")
                        Spacer()
                        Button { close() } label: { Image(systemName: "xmark").font(.system(size: 17, weight: .semibold)).foregroundStyle(Hyle.text).frame(width: 56, height: 56).background(Hyle.surface, in: Circle()) }.plain().says("Close the map")
                    }.padding(.horizontal, 24).padding(.bottom, 12)
                }.frame(maxWidth: .infinity)
            }
        }.accessibilityAddTraits(.isModal)
    }
    private func close() { withAnimation(.easeOut(duration: 0.18)) { way.map = false } }
    private func beyond(_ name: String, _ how: String, _ to: Room, _ icon: String) -> some View {
        Button { way.go(to) } label: {
            HStack(spacing: 10) { Image(systemName: icon).font(.system(size: 14, weight: .medium)); Text(name).font(.jakarta(16, .medium)); Text(how).font(.jakarta(13)).foregroundStyle(Hyle.mid) }
                .foregroundStyle(way.room == to ? Hyle.violetText : Hyle.text).padding(.horizontal, 20).frame(minHeight: 48)
        }.plain().accessibilityLabel(name).accessibilityHint(how).accessibilityIdentifier("to \(to.rawValue)").accessibilityAddTraits(way.room == to ? .isSelected : [])
    }
    private func cell(_ r: Room, _ icon: String, _ side: CGFloat, _ x: CGFloat, _ y: CGFloat) -> some View {
        let here = way.room == r, w = side * (x == 0 && y == 0 ? 0.30 : 0.32)
        return Button { way.go(r) } label: {
            VStack(spacing: 6) { Image(systemName: icon).font(.system(size: 19, weight: .medium)); Text(r == .chats ? "Chats" : r.name).font(.jakarta(14, .medium)) }
                .foregroundStyle(r == .chat ? Hyle.onViolet : Hyle.text).frame(width: w, height: w)
                .background(r == .chat ? Hyle.violet : Hyle.surface, in: Cell()).overlay(Cell().stroke(here ? Hyle.violetText : .clear, lineWidth: 2))
        }.plain().accessibilityIdentifier("to \(r.rawValue)").offset(x: x * side * 0.34, y: y * side * 0.34).accessibilityAddTraits(here ? .isSelected : [])
    }
}

/// The outline of one cell, from the shape drawn for the map.
struct Cell: Shape {
    func path(in r: CGRect) -> Path {
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: r.minX + (x - 112) / 106 * r.width, y: r.minY + (y - 120) / 90 * r.height) }
        var c = Path(); c.move(to: p(165, 120))
        for (a, b, x, y) in [(196.0, 120.0, 206.0, 142.0), (218, 165, 206, 188), (196, 210, 165, 210), (134, 210, 124, 188), (112, 165, 124, 142), (134, 120, 165, 120)] as [(CGFloat, CGFloat, CGFloat, CGFloat)] { c.addQuadCurve(to: p(x, y), control: p(a, b)) }
        c.closeSubpath(); return c
    }
}
