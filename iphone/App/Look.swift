// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// What the app calls the thing it runs on, in "this phone".
@MainActor let here = UIDevice.current.userInterfaceIdiom == .pad ? "iPad" : "phone"

/// Hyle's colours. Radium is always this phone and alien blue always the cloud, each with a shape and a word.
enum Hyle {
    static func two(_ light: UInt32, _ dark: UInt32) -> Color {
        Color(UIColor { $0.userInterfaceStyle == .dark ? UIColor(hex: dark) : UIColor(hex: light) })
    }
    /// The last one is for what lies above a room in the dark, such as a sheet, where a shadow shows nothing.
    static func two(_ light: UInt32, _ dark: UInt32, above: UInt32) -> Color {
        Color(UIColor { $0.userInterfaceStyle != .dark ? UIColor(hex: light) : UIColor(hex: $0.userInterfaceLevel == .elevated ? above : dark) })
    }
    static let ground = two(0xF7F5F1, 0x07070A, above: 0x111116)
    static let surface = two(0xECE8E1, 0x15151A, above: 0x1E1E25)
    static let raised = two(0xE1DCD3, 0x1D1D23, above: 0x282830)
    static let line = two(0xD5CFC5, 0x26262E)
    static let text = two(0x1A181D, 0xECE8E4)
    static let mid = two(0x5F5A62, 0xA09C99)
    static let violet = two(0x5B45E0, 0x8E7BFF)
    static let violetText = two(0x4B36CC, 0xA799FF)
    static let onViolet = two(0xFFFFFF, 0x0B0912)
    static let radium = Color(UIColor(hex: 0xCCEC75))
    static let radiumText = two(0x3F6200, 0xCCEC75)
    static let onRadium = Color(UIColor(hex: 0x10140A))
    static let alien = two(0x0077A8, 0x3ED4FF)
    static let good = two(0x1D7A3C, 0x2FB457)
    static let off = two(0xA8A29A, 0x4A4A52)
    static let taken = two(0xA3341F, 0xF0A79F)
    static let added = two(0x1B6B33, 0xA7E3B8)
}

extension UIColor {
    convenience init(hex: UInt32) {
        self.init(red: CGFloat((hex >> 16) & 255) / 255, green: CGFloat((hex >> 8) & 255) / 255, blue: CGFloat(hex & 255) / 255, alpha: 1)
    }
}

extension Font {
    /// Plus Jakarta Sans, the app's own face on every phone. It grows with the size set in iOS.
    static func jakarta(_ size: CGFloat, _ weight: Font.Weight = .regular, _ like: Font.TextStyle = .body) -> Font {
        .custom("Plus Jakarta Sans", size: size, relativeTo: like).weight(weight)
    }
    static func code(_ size: CGFloat = 13) -> Font { .system(size: size, design: .monospaced) }
}

extension View {
    func body15(_ color: Color = Hyle.text) -> some View { font(.jakarta(16)).foregroundStyle(color).lineSpacing(4) }
    func small(_ color: Color = Hyle.mid) -> some View { font(.jakarta(13, .regular, .footnote)).foregroundStyle(color).lineSpacing(2) }
    /// A bare button: the look is the label's own.
    func plain() -> some View { buttonStyle(Press()) }
    /// Runs an action from a voice or switch user as well as from a gesture.
    func says(_ label: String, _ hint: String? = nil) -> some View { accessibilityLabel(label).accessibilityHint(hint ?? "") }
}

struct Press: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.contentShape(Rectangle()).opacity(configuration.isPressed ? 0.6 : 1).scaleEffect(configuration.isPressed ? 0.98 : 1)
            .animation(.easeOut(duration: 0.12), value: configuration.isPressed)
    }
}

/// Where a model works: a filled glowing dot for this phone, a hollow ring for the cloud.
struct WhereDot: View {
    let cloud: Bool
    var body: some View {
        Group {
            if cloud { Circle().strokeBorder(Hyle.alien, lineWidth: 2) }
            else { Circle().fill(Hyle.radium).overlay(Circle().strokeBorder(Hyle.radiumText.opacity(0.5), lineWidth: 0.5)).shadow(color: Hyle.radium.opacity(0.7), radius: 4) }
        }
        .frame(width: 9, height: 9).accessibilityHidden(true)
    }
}

/// The main thing to do on a screen.
struct Capsule1: View {
    enum Kind { case violet, radium, quiet }
    let title: String; var kind: Kind = .violet; var busy = false; let action: () -> Void
    var body: some View {
        Button(action: { Sounds.tap(); action() }) {
            HStack(spacing: 8) { if busy { ProgressView().controlSize(.small) }; Text(title).font(.jakarta(16, .semibold)) }
                .frame(maxWidth: .infinity, minHeight: 52).padding(.horizontal, 20)
                .background(kind == .violet ? Hyle.violet : kind == .radium ? Hyle.radium : Hyle.surface, in: Capsule())
                .foregroundStyle(kind == .violet ? Hyle.onViolet : kind == .radium ? Hyle.onRadium : Hyle.text)
        }.plain()
    }
}

/// Words alone, for the quieter choice.
struct Words: View {
    let title: String; var color: Color = Hyle.violetText; let action: () -> Void
    init(_ title: String, color: Color = Hyle.violetText, action: @escaping () -> Void) { self.title = title; self.color = color; self.action = action }
    var body: some View {
        Button(action: { Sounds.tap(); action() }) { Text(title).font(.jakarta(15, .medium)).foregroundStyle(color).frame(minHeight: 44) }.plain()
    }
}

/// On is a green disc with an upright bar; off is grey with the bar lying down.
struct Disc: View {
    let on: Bool
    var body: some View {
        Circle().fill(on ? Hyle.good : Hyle.off).frame(width: 34, height: 34)
            .overlay(Capsule().fill(.white).frame(width: 3.5, height: 15).rotationEffect(.degrees(on ? 0 : 90)))
            .animation(.spring(duration: 0.25), value: on)
    }
}

struct Toggle1: View {
    let title: String; var detail: String? = nil; var info: String? = nil; let on: Bool; let set: (Bool) -> Void
    var body: some View {
        HStack(alignment: .center, spacing: 16) {
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) { Text(title).body15(); if let info { Info(info) } }
                if let detail { Text(detail).small() }
            }
            Spacer(minLength: 8)
            Button { Sounds.toggle(!on); set(!on) } label: { Disc(on: on).frame(width: 48, height: 48) }.plain()
                .says(title).accessibilityValue(on ? "On" : "Off").accessibilityAddTraits(.isToggle)
        }.padding(.vertical, 6)
    }
}

/// Keeps an explanation off the screen until somebody wants it.
struct Info: View {
    let text: String; @State private var open = false
    init(_ text: String) { self.text = text }
    var body: some View {
        Button { open.toggle() } label: { Image(systemName: "info.circle").font(.system(size: 15)).foregroundStyle(Hyle.mid).frame(width: 32, height: 32) }.plain()
            .says("What this means")
            .popover(isPresented: $open) {
                Text(text).body15().fixedSize(horizontal: false, vertical: true).padding(20).frame(maxWidth: 320).background(Hyle.raised).presentationCompactAdaptation(.popover)
            }
    }
}

struct Field: View {
    let hint: String; @Binding var text: String; var lines = 1; var secret = false; var keyboard: UIKeyboardType = .default; var plain = false
    init(_ hint: String, text: Binding<String>, lines: Int = 1, secret: Bool = false, keyboard: UIKeyboardType = .default, plain: Bool = false) {
        self.hint = hint; _text = text; self.lines = lines; self.secret = secret; self.keyboard = keyboard; self.plain = plain
    }
    var body: some View {
        Group {
            if secret { SecureField("", text: $text, prompt: prompt).textContentType(.password) }
            else { TextField("", text: $text, prompt: prompt, axis: lines > 1 ? .vertical : .horizontal).lineLimit(lines > 1 ? 1...lines : 1...1) }
        }
        .font(.jakarta(16)).foregroundStyle(Hyle.text).keyboardType(keyboard)
        .autocorrectionDisabled(plain || secret).textInputAutocapitalization(plain || secret ? .never : .sentences)
        .padding(.horizontal, 20).padding(.vertical, 14).frame(minHeight: 52)
        .background(Hyle.surface, in: RoundedRectangle(cornerRadius: 26, style: .continuous))
        .accessibilityLabel(hint)
    }
    private var prompt: Text { Text(hint).foregroundStyle(Hyle.mid) }
}

/// A line in a list, 64 points or taller, with no box around it.
struct Line<Left: View, Right: View>: View {
    let title: String; var detail: String?; var action: (() -> Void)?; let left: Left; let right: Right
    init(_ title: String, _ detail: String? = nil, action: (() -> Void)? = nil, @ViewBuilder left: () -> Left = { EmptyView() }, @ViewBuilder right: () -> Right = { EmptyView() }) {
        self.title = title; self.detail = detail; self.action = action; self.left = left(); self.right = right()
    }
    private var label: some View {
        HStack(spacing: 14) {
            left
            VStack(alignment: .leading, spacing: 3) {
                Text(title).body15().lineLimit(2).multilineTextAlignment(.leading)
                if let detail, !detail.isEmpty { Text(detail).small().lineLimit(3).multilineTextAlignment(.leading) }
            }
            Spacer(minLength: 8)
            right
        }.padding(.vertical, 8).frame(minHeight: 60)
    }
    var body: some View { if let action { Button(action: { Sounds.tap(); action() }) { label }.plain() } else { label } }
}

struct Chevron: View { var body: some View { Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Hyle.mid).accessibilityHidden(true) } }

struct Part: View {
    let title: String; var info: String? = nil
    init(_ title: String, info: String? = nil) { self.title = title; self.info = info }
    var body: some View {
        HStack(spacing: 4) { Text(title).font(.jakarta(13, .semibold, .footnote)).foregroundStyle(Hyle.mid).accessibilityAddTraits(.isHeader); if let info { Info(info) }; Spacer() }
            .padding(.top, 28).padding(.bottom, 4)
    }
}

/// Words across the top; the one you are on has a line under it.
struct Tabs: View {
    let names: [String]; let now: String; let pick: (String) -> Void
    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 24) {
                ForEach(names, id: \.self) { n in
                    Button { Sounds.tap(); pick(n) } label: {
                        Text(n).font(.jakarta(15, n == now ? .semibold : .regular)).foregroundStyle(n == now ? Hyle.violetText : Hyle.mid).padding(.vertical, 12)
                            .overlay(alignment: .bottom) { if n == now { Rectangle().fill(Hyle.violet).frame(height: 2) } }
                    }.plain().accessibilityAddTraits(n == now ? .isSelected : [])
                }
            }.padding(.horizontal, 24)
        }
    }
}

/// Small choices side by side; the picked one is filled and carries a tick.
struct Chips: View {
    let all: [(String, String)]; let now: String; let pick: (String) -> Void
    var body: some View {
        Flow(spacing: 8) {
            ForEach(all, id: \.0) { id, name in
                Button { Sounds.tap(); pick(id) } label: {
                    HStack(spacing: 6) { if id == now { Image(systemName: "checkmark").font(.system(size: 11, weight: .bold)) }; Text(name).font(.jakarta(14, .medium)) }
                        .padding(.horizontal, 16).frame(minHeight: 44).background(id == now ? Hyle.violet : Hyle.surface, in: Capsule()).foregroundStyle(id == now ? Hyle.onViolet : Hyle.text)
                }.plain().accessibilityAddTraits(id == now ? .isSelected : [])
            }
        }
    }
}

/// Puts things next to each other and starts a new row when one is full.
struct Flow: Layout {
    var spacing: CGFloat = 8
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let places = place(proposal.width ?? .infinity, subviews); return CGSize(width: proposal.width ?? places.width, height: places.height)
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (i, p) in place(bounds.width, subviews).at.enumerated() { subviews[i].place(at: CGPoint(x: bounds.minX + p.x, y: bounds.minY + p.y), proposal: .init(width: bounds.width, height: nil)) }
    }
    private func place(_ width: CGFloat, _ subviews: Subviews) -> (at: [CGPoint], width: CGFloat, height: CGFloat) {
        var x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0, widest: CGFloat = 0; var at: [CGPoint] = []
        for s in subviews {
            let size = s.sizeThatFits(.init(width: width, height: nil))
            if x > 0 && x + size.width > width { x = 0; y += row + spacing; row = 0 }
            at.append(CGPoint(x: x, y: y)); x += size.width + spacing; row = max(row, size.height); widest = max(widest, x - spacing)
        }
        return (at, widest, y + row)
    }
}

struct Empty1: View {
    let title: String; var detail: String? = nil
    var body: some View {
        VStack(alignment: .leading, spacing: 8) { Text(title).font(.jakarta(22, .medium, .title2)).foregroundStyle(Hyle.text); if let detail { Text(detail).body15(Hyle.mid) } }
            .frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 24)
    }
}

/// A page that slides over a room.
struct Page<Content: View>: View {
    let title: String; let content: Content; @Environment(\.dismiss) private var dismiss
    init(_ title: String, @ViewBuilder content: () -> Content) { self.title = title; self.content = content() }
    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text(title).font(.jakarta(20, .semibold, .title3)).foregroundStyle(Hyle.text).accessibilityAddTraits(.isHeader)
                Spacer()
                Button { dismiss() } label: { Image(systemName: "xmark").font(.system(size: 15, weight: .semibold)).foregroundStyle(Hyle.text).frame(width: 44, height: 44).background(Hyle.surface, in: Circle()) }.plain().says("Close")
            }.padding(.leading, 24).padding(.trailing, 20).padding(.top, 20).padding(.bottom, 8)
            ScrollView { VStack(alignment: .leading, spacing: 0) { content }.padding(.horizontal, 24).padding(.bottom, 40).frame(maxWidth: 700, alignment: .leading).frame(maxWidth: .infinity) }
                .scrollDismissesKeyboard(.interactively)
        }.background(Hyle.ground).presentationBackground(Hyle.ground).presentationDragIndicator(.visible)
    }
}

/// One line of names for a menu under a thing.
struct MenuLine: View {
    let title: String; let icon: String; var stern = false; let action: () -> Void
    init(_ title: String, _ icon: String, stern: Bool = false, action: @escaping () -> Void) { self.title = title; self.icon = icon; self.stern = stern; self.action = action }
    var body: some View {
        Button(action: { Sounds.tap(); action() }) {
            HStack(spacing: 16) { Image(systemName: icon).font(.system(size: 17)).frame(width: 24); Text(title).font(.jakarta(16)); Spacer() }
                .foregroundStyle(stern ? Hyle.taken : Hyle.text).frame(minHeight: 52)
        }.plain()
    }
}

/// Lines of text one under another. Two may be the same, which ForEach on its own can't tell apart.
struct Each<Row: View>: View {
    let lines: [String]; let row: (String) -> Row
    init(_ lines: [String], @ViewBuilder row: @escaping (String) -> Row) { self.lines = lines; self.row = row }
    var body: some View { ForEach(Array(lines.enumerated()), id: \.offset) { _, x in row(x) } }
}

/// Asks whose name goes on what is committed, once, where it is first needed.
struct NamePage: View {
    @Environment(Shown.self) private var s; let then: () -> Void
    @State private var name = ""; @State private var mail = ""
    var body: some View {
        Page("Your name on the work") {
            Text("Every commit carries a name and an email. They stay on this \(here) until you push.").body15(Hyle.mid).padding(.bottom, 16)
            Field("Name", text: $name); Field("Email", text: $mail, keyboard: .emailAddress, plain: true).padding(.top, 10)
            Capsule1(title: "Go on") { s.app.settings.setIdentity(name: name, email: mail); then() }.disabled(name.trimmingCharacters(in: .whitespaces).isEmpty || !mail.contains("@")).padding(.top, 16)
        }.presentationDetents([.medium, .large]).onAppear { name = s.settings.now.identityName; mail = s.settings.now.identityEmail }
    }
}
