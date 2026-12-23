// SPDX-License-Identifier: GPL-3.0-or-later
import FonebrewCore
import SwiftUI
import UniformTypeIdentifiers

struct SettingsView: View {
    @Environment(Way.self) private var way
    var body: some View {
        @Bindable var way = way
        VStack(spacing: 0) {
            Top("Settings")
            Tabs(names: ["Models", "Voice", "Git", "Look", "Data"], now: way.settingsTab) { way.settingsTab = $0 }
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    switch way.settingsTab { case "Voice": VoiceSettings(); case "Git": GitSettings(); case "Look": LookSettings(); case "Data": DataSettings(); default: ModelSettings() }
                }.padding(.horizontal, 24).padding(.bottom, 48).frame(maxWidth: 760, alignment: .leading).frame(maxWidth: .infinity, alignment: .leading)
            }.id(way.settingsTab).scrollDismissesKeyboard(.interactively)
        }.modifier(Swipes(left: .chat, right: nil))
    }
}

struct ModelSettings: View {
    @Environment(Shown.self) private var s
    @State private var provider: Editing?; @State private var shelf = false; @State private var file = false; @State private var address = false; @State private var url = ""; @State private var free = false; @State private var seat: UiSeat?; @State private var good = ""
    struct Editing: Identifiable { let id: String }
    private var m: ModelsState { s.models.now }
    var body: some View {
        Part("On this \(here)")
        if let d = m.live { Downloading(d: d).padding(.vertical, 12) }
        ForEach(m.here, id: \.name) { f in
            Line(f.title, f.size, left: { WhereDot(cloud: false) }, right: { Menu { Button("Delete \(f.title)", role: .destructive) { s.app.models.delete(name: f.name) } } label: { Image(systemName: "ellipsis").frame(width: 44, height: 44).foregroundStyle(Hyle.mid) }.says("More for \(f.title)") })
        }
        if m.here.isEmpty && m.live == nil { Text("None yet. \(m.memory).").body15(Hyle.mid).padding(.vertical, 8) }
        HStack(spacing: 24) { Words("Get a model") { shelf = true }; Words("Use a file") { file = true }; Words("From an address") { address = true } }
        if address {
            Field("https:// address of a .gguf file", text: $url, keyboard: .URL, plain: true)
            HStack(spacing: 24) { Words("Download it") { if s.app.models.getFrom(address: url) { url = ""; address = false } else { Sounds.no(); s.app.chat.say(line: "Use an https address that ends in .gguf.") } }; Words("Not now", color: Hyle.mid) { address = false } }
        }
        Part("In the cloud, with your own keys", info: "A key is kept in the iOS Keychain, on this device only, and goes to nobody but its own provider.")
        ForEach(m.providers) { p in Line(p.name, p.hasKey ? "\(p.known), \(p.model)" : "Needs a key", action: { provider = .init(id: p.id) }, left: { WhereDot(cloud: true) }, right: { Chevron() }) }
        Words("Add a provider") { provider = .init(id: "") }
        Part("Who answers")
        Toggle1(title: "Let this \(here) choose", detail: m.whoChooses.map { "\($0) picks, on this \(here)" } ?? "A model on this \(here) picks who answers each message", info: "The pick is made here, so a message only leaves this \(here) when a cloud model is chosen.", on: m.chooses) { s.app.models.letPhoneChoose(on: $0) }
        if m.chooses {
            Toggle1(title: "Ask before it goes to the cloud", on: m.asksFirst) { s.app.models.askFirst(on: $0) }
            ForEach(m.seats) { x in
                HStack(spacing: 14) {
                    WhereDot(cloud: x.cloud)
                    Button { seat = x; good = x.goodAt } label: { VStack(alignment: .leading, spacing: 3) { Text(x.name).body15(); Text(x.goodAt.isEmpty ? "Say what it is good at" : x.goodAt).small() }.frame(maxWidth: .infinity, alignment: .leading) }.plain()
                    Button { Sounds.toggle(!x.takesPart); s.app.models.takePart(id: x.id, on: !x.takesPart) } label: { Disc(on: x.takesPart).frame(width: 48, height: 48) }.plain().says("\(x.name) may answer").accessibilityValue(x.takesPart ? "On" : "Off")
                }.frame(minHeight: 60)
            }
        }
        Line("Free allowances", m.freeOn ? m.freeLine : "Providers that answer some messages for nothing", action: { free = true }, right: { Chevron() })
            .sheet(item: $provider) { ProviderPage(id: $0.id) }.sheet(isPresented: $shelf) { ShelfPage() }.sheet(isPresented: $free) { FreePage() }
            .sheet(item: $seat) { x in Page(x.name) { Field("What it is good at", text: $good, lines: 4); Capsule1(title: "Save") { s.app.models.describe(id: x.id, goodAt: good); seat = nil }.padding(.top, 12) }.presentationDetents([.medium]) }
            .fileImporter(isPresented: $file, allowedContentTypes: [UTType(filenameExtension: "gguf") ?? .data, .data]) { r in if let u = try? r.get(), let f = taken(u) { s.app.models.bringIn(path: f.path, name: f.lastPathComponent) } }
    }
}

struct ShelfPage: View {
    @Environment(Shown.self) private var s
    var body: some View {
        let m = s.models.now
        Page("Models for this \(here)") {
            Text(m.memory + ".").small()
            ForEach(m.shelf) { x in
                VStack(alignment: .leading, spacing: 0) {
                    Line(x.name, x.facts + ". " + x.fit + (x.fit.hasSuffix(".") ? "" : "."), right: {
                        if x.here { Text("Here").font(.jakarta(14, .medium)).foregroundStyle(Hyle.mid) } else if x.download == nil && x.fits { Words("Download") { s.app.models.get(id: x.id) } }
                    }).opacity(x.fits || x.here ? 1 : 0.6)
                    if let d = x.download { Downloading(d: d).padding(.bottom, 12) }
                }
            }
            Words("Look for a newer list") { s.app.models.newestList() }.padding(.top, 12)
            if let l = m.said ?? m.listDated { Text(l).small() }
            Text("That asks \(URL(string: s.app.models.listAddress)?.host() ?? s.app.models.listAddress) for the list, and sends nothing about you.").small().padding(.top, 4)
        }
    }
}

struct ProviderPage: View {
    let id: String; @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    @State private var which = ""; @State private var name = ""; @State private var kind = ""; @State private var address = ""; @State private var model = ""; @State private var window = "128000"; @State private var sees = false; @State private var key = ""; @State private var monthly = ""
    @State private var has: [UiRow] = []; @State private var line: String?; @State private var asking = false; @State private var gone = false
    var body: some View {
        Page(id.isEmpty ? "Add a provider" : name) {
            if id.isEmpty { Chips(all: s.app.models.known.map { ($0.id, $0.title) }, now: which) { pick($0) }.padding(.vertical, 8) }
            Field(id.isEmpty ? "Your key" : "A new key, or leave it as it is", text: $key, secret: true).padding(.top, 8)
            Field("Address", text: $address, keyboard: .URL, plain: true).padding(.top, 10)
            Field("Model", text: $model, plain: true).padding(.top, 10)
            if !key.isEmpty {
                HStack(spacing: 10) { Words("See which models it has") { ask() }; if asking { ProgressView().controlSize(.small) } }
                ForEach(has.prefix(40)) { r in Line(r.title, r.detail.map { "Holds \($0) tokens" }, action: { model = r.id; if let d = r.detail { window = d }; has = [] }) }
            }
            Field("What you call it", text: $name).padding(.top, 10)
            Field("The most tokens it holds", text: $window, keyboard: .numberPad, plain: true).padding(.top, 10)
            Toggle1(title: "It can look at pictures", on: sees) { sees = $0 }.padding(.top, 6)
            if !id.isEmpty { Field("The most tokens in a month, empty for no limit", text: $monthly, keyboard: .numberPad, plain: true).padding(.top, 6) }
            if let line { Text(line).small(Hyle.taken).padding(.top, 10) }
            Capsule1(title: "Save") {
                if let wrong = s.app.models.save(id: id, name: name, kind: kind, address: address, model: model, window: Int32(window) ?? 8192, sees: sees, key: key) { line = wrong; Sounds.no() } else { if !id.isEmpty { s.app.models.setMonthly(id: id, tokens: monthly) }; dismiss() }
            }.padding(.top, 16)
            if !id.isEmpty { HStack { Spacer(); Words(gone ? "Tap again to remove it and its key" : "Remove", color: Hyle.taken) { if gone { s.app.models.remove(id: id); dismiss() } else { gone = true } }; Spacer() } }
        }.onAppear {
            if let p = s.models.now.providers.first(where: { $0.id == id }) { name = p.name; kind = p.kind; address = p.address; model = p.model; window = "\(p.window)"; sees = p.sees; monthly = p.monthly } else if let f = s.app.models.known.first { pick(f.id) }
        }
    }
    private func pick(_ k: String) { which = k; has = []; if let r = s.app.models.known.first(where: { $0.id == k }) { kind = r.mark; address = r.detail ?? "" } }
    private func ask() { asking = true; line = nil; s.app.models.ask(kind: kind, address: address, key: key) { list, wrong in asking = false; has = list; line = wrong } }
}

struct FreePage: View {
    @Environment(Shown.self) private var s
    var body: some View {
        let m = s.models.now
        Page("Free allowances") {
            Toggle1(title: "Offer whoever has some left", detail: m.freeOn ? m.freeLine : nil, info: "It shows up beside your models. A question then goes to the first one in your order that has allowance left, always in the cloud.", on: m.freeOn) { s.app.models.offerFree(on: $0) }
            if m.free.contains(where: { $0.mine }) { Part("Yours") }
            ForEach(m.free.filter { $0.mine }) { x in
                HStack(spacing: 14) {
                    VStack(alignment: .leading, spacing: 3) { Text(x.name).body15(); Text(x.line).small() }.frame(maxWidth: .infinity, alignment: .leading)
                    if x.place > 0 { Button { s.app.models.freeSooner(id: x.id) } label: { Image(systemName: "arrow.up").frame(width: 44, height: 44).foregroundStyle(Hyle.mid) }.plain().says("Use \(x.name) sooner") }
                    Button { Sounds.toggle(x.place < 0); s.app.models.toggleFree(id: x.id) } label: { Disc(on: x.place >= 0).frame(width: 48, height: 48) }.plain().says(x.name).accessibilityValue(x.place >= 0 ? "On" : "Off")
                }.frame(minHeight: 60)
            }
            Part("Free without an end"); list(m.free.filter { !$0.mine })
            Part("Free to start with"); list(m.freeStart)
            Words("Look for a newer list") { s.app.models.newestFree() }.padding(.top, 12)
        }
    }
    @ViewBuilder private func list(_ l: [UiFree]) -> some View { ForEach(l) { x in if let u = URL(string: x.address), u.scheme == "https" { Link(destination: u) { Line(x.name, x.line, right: { Image(systemName: "arrow.up.right").foregroundStyle(Hyle.mid) }) } } else { Line(x.name, x.line) } } }
}

struct VoiceSettings: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    var body: some View {
        Part("Talking", info: "iOS turns speech into text and text into speech on this device. Where a language can't be done here, Fonebrew does without it.")
        Line("Talk with this chat", "Listens, answers aloud and listens again", action: { way.sheet = .talk }, left: { Image(systemName: "waveform").foregroundStyle(Hyle.text).frame(width: 28) }, right: { Chevron() })
        Part("Several voices")
        Line("Who the voices are", "Names, ways of answering and what each one knows", action: { way.sheet = .voices }, left: { Image(systemName: "person.2").foregroundStyle(Hyle.text).frame(width: 28) }, right: { Chevron() })
        Part("iOS")
        Line("Pick another voice", "Settings, Accessibility, Spoken Content", action: { if let u = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(u) } }, left: { Image(systemName: "speaker.wave.2").foregroundStyle(Hyle.text).frame(width: 28) }, right: { Image(systemName: "arrow.up.right").foregroundStyle(Hyle.mid) })
    }
}

struct LookSettings: View {
    @Environment(Shown.self) private var s
    var body: some View {
        let x = s.settings.now
        Part("Light")
        Chips(all: [("system", "As iOS does"), ("dark", "Dark"), ("light", "Light")], now: x.look.lowercased()) { s.app.settings.setLook(mode: $0) }.padding(.vertical, 8)
        Part("What tells you things")
        Toggle1(title: "Sounds", detail: "Short notes when you tap. The silent switch stops them.", on: x.sounds) { s.app.settings.setSounds(on: $0) }
        Toggle1(title: "Say when something finishes", detail: "Only while Fonebrew isn't on screen", on: x.notices) { on in if on { ThisPhone.shared.askToTell { ok in s.app.settings.notices(on: ok.boolValue); if !ok.boolValue { s.app.chat.say(line: "iOS doesn't let Fonebrew show notices. You can change that in Settings.") } } } else { s.app.settings.notices(on: false) } }
        Toggle1(title: "Show what each answer cost", on: x.costs) { s.app.settings.showCosts(on: $0) }
        Part("Tidying")
        Toggle1(title: "Suggest names, tags and projects for chats", info: "A model on this \(here) does it while the chat is quiet. Nothing changes until you take a suggestion.", on: x.tidies) { s.app.settings.tidy(on: $0) }
    }
}

struct GitSettings: View {
    @Environment(Shown.self) private var s; @State private var adding = false; @State private var name = ""; @State private var mail = ""; @State private var login = false; @State private var h = ""; @State private var u = ""; @State private var k = ""
    var body: some View {
        let x = s.settings.now
        Part("Your Git hosts", info: "Where your chats and loops can be kept as files you can read, and where your projects are built and tested.")
        ForEach(x.hosts) { h in
            VStack(alignment: .leading, spacing: 2) {
                Line(h.name, h.detail, right: { Menu { Button("Check the connection") { s.app.settings.check(id: h.id) }; Button("Remove", role: .destructive) { s.app.settings.removeHost(id: h.id) } } label: { Image(systemName: "ellipsis").frame(width: 44, height: 44).foregroundStyle(Hyle.mid) }.says("More for \(h.name)") })
                HStack(spacing: 24) { Words("Save chats there") { s.app.settings.saveThere(id: h.id) }; Words("Bring them here") { s.app.settings.bringFrom(id: h.id) } }
                Chips(all: [("", "Only when I say"), ("DAY", "Every day"), ("WEEK", "Every week")], now: h.every) { s.app.settings.saveByItself(id: h.id, every: $0) }.padding(.vertical, 6)
                if let b = h.byItself { Text(b).small() }
                if let l = h.status { Text(l).small(Hyle.text).padding(.top, 2) }
            }.padding(.bottom, 16)
        }
        Words("Connect a Git host") { adding = true }
        Part("Your name on what you commit")
        Field("Name", text: $name); Field("Email", text: $mail, keyboard: .emailAddress, plain: true).padding(.top, 10)
        if name != x.identityName || mail != x.identityEmail { Words("Save") { s.app.settings.setIdentity(name: name, email: mail) } }
        Part("Sign-ins for other addresses", info: "For cloning a private project from an https address that isn't one of your hosts.")
        ForEach(x.logins) { l in Line(l.title, l.detail, right: { Words("Remove", color: Hyle.taken) { s.app.settings.removeLogin(host: l.id) } }) }
        if login {
            Field("Site, like git.example.org", text: $h, plain: true); Field("User name", text: $u, plain: true).padding(.top, 10); Field("Password or token", text: $k, secret: true).padding(.top, 10)
            HStack(spacing: 24) { Words("Keep it") { s.app.settings.saveLogin(host: h, user: u, secret: k); h = ""; u = ""; k = ""; login = false }; Words("Not now", color: Hyle.mid) { login = false } }
        } else { Words("Add a sign-in") { login = true } }
        Color.clear.frame(height: 1).onAppear { name = x.identityName; mail = x.identityEmail }.sheet(isPresented: $adding) { HostPage() }
    }
}

struct HostPage: View {
    @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    @State private var kind = "GITHUB"; @State private var address = ""; @State private var token = ""; @State private var user = ""; @State private var repos: [UiRow] = []; @State private var find = ""; @State private var line: String?; @State private var busy = false
    private var k: UiRow? { s.app.settings.hostKinds.first { $0.id == kind } }
    var body: some View {
        Page("Connect a Git host") {
            Chips(all: s.app.settings.hostKinds.map { ($0.id, $0.title) }, now: kind) { kind = $0; repos = []; line = nil }.padding(.vertical, 8)
            if k?.on == true || k?.detail != nil { Field(k?.on == true ? "Address of the repository" : "Address of the host", text: $address, keyboard: .URL, plain: true).padding(.top, 8) }
            if k?.on == true { Field("User name", text: $user, plain: true).padding(.top, 10) }
            Field("Access token", text: $token, secret: true).padding(.top, 10)
            Text("It needs to read and write the one repository you pick. It is kept in the iOS Keychain and goes only to this host.").small().padding(.top, 8)
            if let line { Text(line).small(Hyle.taken).padding(.top, 8) }
            if repos.isEmpty {
                Capsule1(title: k?.on == true ? "Connect" : "Find my repositories", busy: busy) {
                    busy = true; line = nil
                    if k?.on == true { s.app.settings.connectAddress(kind: kind, address: address, user: user, token: token) { wrong in busy = false; if let wrong { line = wrong; Sounds.no() } else { dismiss() } } }
                    else { s.app.settings.repositories(kind: kind, address: address, token: token) { list, wrong in busy = false; repos = list; line = wrong ?? (list.isEmpty ? "That token reaches no repository." : nil) } }
                }.disabled(busy || token.isEmpty).padding(.top, 16)
            } else {
                Field("Find", text: $find, plain: true).padding(.top, 16)
                ForEach(repos.filter { find.isEmpty || $0.title.localizedCaseInsensitiveContains(find) }.prefix(80)) { r in Line(r.title, r.detail, action: { s.app.settings.connect(kind: kind, address: address, token: token, repo: r.id, branch: r.mark); dismiss() }, right: { Chevron() }) }
            }
        }
    }
}

struct DataSettings: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    @State private var leaves = false; @State private var share: Sent?; @State private var back = false; @State private var money = false; @State private var code = ""
    var body: some View {
        let x = s.settings.now
        Part("Where things go")
        Line("What leaves this \(here)", s.app.settings.promise, action: { leaves = true }, right: { Chevron() })
        Line("Me", x.me.stayedLine, action: { way.sheet = .me }, right: { Chevron() })
        Line("What ran, and where", "Every run of a loop or the agent, in an open file", action: { way.sheet = .runs }, right: { Chevron() })
        Part("Copies")
        Line("Save a copy of everything", "One file with your chats, loops, documents, to-do and projects. Your keys stay behind.", action: { s.app.settings.saveCopy { share = Sent(path: $0) } })
        Line("Bring a copy back", "What is here already stays", action: { back = true })
        Line("Save the chats as files", "Folders and Markdown, readable anywhere", action: { s.app.settings.saveChats { share = Sent(path: $0) } })
        if x.busy { HStack(spacing: 10) { ProgressView().controlSize(.small); Text(x.copying ?? "Working").small() } } else if let c = x.copying { Text(c).small(Hyle.text) }
        Text("Fonebrew keeps itself out of iCloud backup, so a copy is where you put it.").small().padding(.top, 8)
        Part("Money")
        Line("Currency", x.currency, action: { code = x.currency; money = true })
            .sheet(isPresented: $leaves) { LeavesPage() }.sheet(item: $share) { ShareSheet(items: [URL(fileURLWithPath: $0.path)]).presentationDetents([.medium, .large]) }
            .fileImporter(isPresented: $back, allowedContentTypes: [.zip]) { r in if let u = try? r.get(), let f = taken(u) { s.app.settings.bringBack(path: f.path) } }
            .alert("Currency", isPresented: $money) { TextField("USD", text: $code).textInputAutocapitalization(.characters); Button("Save") { s.app.settings.setCurrency(code: code) }; Button("Cancel", role: .cancel) {} } message: { Text("Three letters, such as USD, INR or EUR.") }
    }
}
struct Sent: Identifiable { let path: String; var id: String { path } }
struct ShareSheet: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: items, applicationActivities: nil) }
    func updateUIViewController(_ v: UIActivityViewController, context: Context) {}
}

struct LeavesPage: View {
    @Environment(Shown.self) private var s; @State private var open: String?
    var body: some View {
        Page("What leaves this \(here)") {
            Text(s.app.settings.promise).body15(Hyle.mid).padding(.bottom, 8)
            let all = s.app.settings.uses, names = all.reduce(into: [String]()) { if !$0.contains($1.heading) { $0.append($1.heading) } }
            ForEach(names, id: \.self) { n in
                Part(n)
                ForEach(all.filter { $0.heading == n }) { u in
                    VStack(alignment: .leading, spacing: 8) {
                        Line(u.title, open == u.id ? nil : u.whenText, action: { withAnimation(.easeOut(duration: 0.18)) { open = open == u.id ? nil : u.id } }, right: { Image(systemName: open == u.id ? "chevron.up" : "chevron.down").font(.system(size: 12, weight: .semibold)).foregroundStyle(Hyle.mid) })
                        if open == u.id { fact("When", u.whenText); fact("Where to", u.to); fact("What goes", u.carries) }
                    }.padding(.bottom, open == u.id ? 14 : 0)
                }
            }
        }
    }
    private func fact(_ a: String, _ b: String) -> some View { VStack(alignment: .leading, spacing: 2) { Text(a).small(); Text(b).body15() } }
}

struct MePage: View {
    @Environment(Shown.self) private var s
    var body: some View {
        let m = s.settings.now.me
        Page("Me") {
            Text(m.stayedLine).font(.jakarta(22, .medium, .title2)).foregroundStyle(Hyle.text).padding(.vertical, 12)
            if !m.none {
                GeometryReader { g in HStack(spacing: 3) { Capsule().fill(Hyle.radium).frame(width: max(4, (g.size.width - 3) * m.stayed)); Capsule().strokeBorder(Hyle.alien, lineWidth: 2) } }.frame(height: 14).accessibilityHidden(true)
                HStack(spacing: 18) { HStack(spacing: 7) { WhereDot(cloud: false); Text("On this \(here)").small() }; HStack(spacing: 7) { WhereDot(cloud: true); Text("In the cloud").small() } }.padding(.top, 10)
                Part("In all"); ForEach(m.facts) { f in HStack { Text(f.title).body15(Hyle.mid); Spacer(); Text(f.detail ?? "").body15() }.frame(minHeight: 44) }
                Part("By model"); ForEach(m.models) { x in Line(x.title, x.detail, left: { WhereDot(cloud: x.mark == "cloud") }) }
            }
            if !m.connected.isEmpty { Part("Connected"); ForEach(m.connected) { x in Line(x.title, x.detail) } }
            Text("All of this is counted here and sent to nobody.").small().padding(.top, 20)
        }
    }
}

struct RunsPage: View {
    @Environment(Shown.self) private var s; @State private var one: UiRecord?; @State private var pick = false; @State private var share: Sent?; @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page("What ran, and where") {
            ForEach(s.runs.now.runs) { r in Line(r.title, r.detail, action: { s.app.runs.open(id: r.id) { one = $0 } }, left: { Image(systemName: r.mark == "loop" ? "arrow.triangle.2.circlepath" : r.mark == "agent" ? "hammer" : r.mark == "in" ? "tray.and.arrow.down" : "bubble.left").foregroundStyle(Hyle.mid).frame(width: 28) }, right: { Chevron() }) }
            if s.runs.now.runs.isEmpty && s.runs.now.loaded { Empty1(title: "Nothing has run yet", detail: "Each run of a loop or the agent is written down here: what was asked, which model answered, where, and what it cost.") }
            Words("Bring in a session") { pick = true }
            Text("From Claude Code, Codex or another Fonebrew.").small()
        }.onAppear { s.app.runs.refresh() }
        .sheet(item: $one) { r in
            Page(r.title) {
                ForEach(r.facts) { f in HStack(alignment: .top) { Text(f.title).body15(Hyle.mid).frame(width: 110, alignment: .leading); Text(f.detail ?? "").body15() }.padding(.vertical, 5) }
                if let p = r.problem { Text(p).small(Hyle.taken).padding(.vertical, 8) }
                Part("Step by step")
                ForEach(r.lines) { l in VStack(alignment: .leading, spacing: 4) { HStack(spacing: 8) { if !l.place.isEmpty { WhereDot(cloud: l.place == "cloud") }; Text(l.title).body15() }; if let d = l.detail { Text(d).small() }; if let m = l.more { Text(m).font(.jakarta(14)).foregroundStyle(Hyle.text).lineLimit(12).textSelection(.enabled) } }.padding(.vertical, 8) }
                HStack(spacing: 24) { Words("Share the file") { s.app.runs.save(id: r.id, withWords: true) { share = Sent(path: $0) } }; if r.hasWords { Words("Carry on in a chat") { s.app.runs.carryOn(id: r.id) { one = nil; dismiss() } } } }
                Words("Share it without the words") { s.app.runs.save(id: r.id, withWords: false) { share = Sent(path: $0) } }
                Words("Delete", color: Hyle.taken) { s.app.runs.delete(id: r.id); one = nil }
            }.sheet(item: $share) { ShareSheet(items: [URL(fileURLWithPath: $0.path)]).presentationDetents([.medium, .large]) }
        }
        .fileImporter(isPresented: $pick, allowedContentTypes: [.item]) { r in if let u = try? r.get(), let f = taken(u) { s.app.runs.bringIn(path: f.path) { id in s.app.runs.open(id: id) { one = $0 } } } }
    }
}

struct VoicesPage: View {
    @Environment(Shown.self) private var s; @State private var one: ModelSettings.Editing?
    var body: some View {
        Page("Who the voices are") {
            ForEach(s.voices.now.voices) { v in
                HStack(spacing: 14) {
                    Button { Sounds.tap(); one = .init(id: v.id) } label: { VStack(alignment: .leading, spacing: 3) { Text(v.name).body15(); Text(v.how.isEmpty ? v.model : v.how).small().lineLimit(2).multilineTextAlignment(.leading) }.frame(maxWidth: .infinity, alignment: .leading) }.plain()
                    Button { Sounds.toggle(!v.on); s.app.voices.turn(id: v.id, on: !v.on) } label: { Disc(on: v.on).frame(width: 48, height: 48) }.plain().says("\(v.name) answers").accessibilityValue(v.on ? "On" : "Off")
                }.frame(minHeight: 64)
            }
            Words("Add a voice") { one = .init(id: "") }
            Text("They answer one after another. Turn on \"Several voices\" with the plus in a chat.").small().padding(.top, 8)
        }.sheet(item: $one) { VoicePage(id: $0.id) }
    }
}

struct VoicePage: View {
    let id: String; @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    @State private var name = ""; @State private var how = ""; @State private var knows = ""; @State private var model = ""; @State private var docs: Set<String> = []
    var body: some View {
        Page(id.isEmpty ? "A new voice" : name) {
            Field("Name", text: $name); Field("How it answers", text: $how, lines: 6).padding(.top, 10); Field("What it should remember", text: $knows, lines: 6).padding(.top, 10)
            Part("Its model"); Chips(all: [("", "The chat's model")] + s.voices.now.models.map { ($0.id, $0.cloud ? "\($0.name), cloud" : $0.name) }, now: model) { model = $0 }
            if !s.documents.now.all.isEmpty { Part("Documents it can look in"); ForEach(s.documents.now.all) { d in Toggle1(title: d.title, on: docs.contains(d.id)) { if $0 { docs.insert(d.id) } else { docs.remove(d.id) } } } }
            Capsule1(title: "Save") { s.app.voices.save(id: id, name: name, how: how, remembers: knows, modelId: model, documentIds: Array(docs)); dismiss() }.disabled(name.isEmpty).padding(.top, 16)
            if !id.isEmpty { HStack { Spacer(); Words("Remove", color: Hyle.taken) { s.app.voices.remove(id: id); dismiss() }; Spacer() } }
        }.onAppear { if let v = s.voices.now.voices.first(where: { $0.id == id }) { name = v.name; how = v.how; knows = v.remembers; model = v.modelId ?? ""; docs = Set(v.documents.map { $0.id }) } }
    }
}

/// A chat that is kept nowhere.
struct IncognitoPage: View {
    @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss; @State private var text = ""; @State private var pick = false
    var body: some View {
        let x = s.incognito.now
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Private chat").font(.jakarta(18, .medium, .headline)).foregroundStyle(Hyle.text).accessibilityAddTraits(.isHeader)
                    Button { pick = true } label: { HStack(spacing: 7) { if !x.model.isEmpty { WhereDot(cloud: x.cloud) }; Text(x.model.isEmpty ? "Pick a model" : x.model).small(); Image(systemName: "chevron.down").font(.system(size: 9, weight: .bold)).foregroundStyle(Hyle.mid) }.frame(minHeight: 28) }.plain()
                }
                Spacer(); Button { s.app.incognito.close(); dismiss() } label: { Text("Close and forget").font(.jakarta(15, .medium)).foregroundStyle(Hyle.violetText).frame(minHeight: 44) }.plain()
            }.padding(.horizontal, 24).padding(.vertical, 20)
            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    if x.turns.isEmpty { Empty1(title: "Nothing here is kept", detail: x.cloud ? "Not on this \(here). The model is in the cloud, so its provider still sees what you write." : "Not in your chats, not in search, not in copies." + (x.model.isEmpty ? "" : " The model is on this \(here), so nothing leaves it either.")) }
                    ForEach(x.turns) { t in if t.mine { Text(t.text).body15().padding(.horizontal, 18).padding(.vertical, 13).background(Hyle.raised, in: RoundedRectangle(cornerRadius: 24, style: .continuous)).frame(maxWidth: .infinity, alignment: .trailing) } else { Reply(blocks: t.blocks) } }
                    if x.writing && x.turns.last?.mine != false { ProgressView() }
                    if let p = x.problem { Text(p).small(Hyle.taken); Words("Try again") { s.app.incognito.again() } }
                }.padding(.horizontal, 24).padding(.bottom, 20).frame(maxWidth: 760, alignment: .leading).frame(maxWidth: .infinity, alignment: .leading)
            }.defaultScrollAnchor(.bottom)
            HStack(alignment: .bottom, spacing: 6) {
                TextField("", text: $text, prompt: Text("Message").foregroundStyle(Hyle.mid), axis: .vertical).font(.jakarta(16)).foregroundStyle(Hyle.text).lineLimit(1...8).padding(.vertical, 14).padding(.leading, 18).onChange(of: text) { _, t in s.app.incognito.draft(text: t) }
                Button { Sounds.tap(); if x.writing { s.app.incognito.stop() } else { s.app.incognito.draft(text: text); s.app.incognito.send(); text = "" } } label: { Image(systemName: x.writing ? "stop.fill" : "arrow.up").font(.system(size: 18, weight: .semibold)).foregroundStyle(Hyle.ground).frame(width: 48, height: 48).background(Hyle.text, in: Circle()) }.plain().says(x.writing ? "Stop" : "Send")
            }.padding(6).background(Hyle.surface, in: RoundedRectangle(cornerRadius: 30, style: .continuous)).padding(12)
        }.background(Hyle.ground).presentationBackground(Hyle.ground).interactiveDismissDisabled(!x.turns.isEmpty)
        .onAppear { s.app.incognito.open() }
        .sheet(isPresented: $pick) { Page("Who answers") { ForEach(s.models.now.choices.filter { $0.runnable }) { m in Line(m.name, m.detail, action: { s.app.incognito.use(modelId: m.id); pick = false }, left: { WhereDot(cloud: m.cloud) }, right: { if m.id == x.modelId { Image(systemName: "checkmark").foregroundStyle(Hyle.violetText) } }) } }.presentationDetents([.medium]) }
    }
}

/// Talking with the open chat.
struct TalkPage: View {
    @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    @State private var room: TalkRoom?; @State private var live: Live<TalkState>?; @State private var beat = false
    var body: some View {
        let x = live?.now
        VStack(spacing: 0) {
            HStack(spacing: 8) { WhereDot(cloud: x?.cloud ?? false); Text(x?.model ?? "").small(Hyle.text) }.padding(.top, 28)
            Spacer()
            Button { room?.tap() } label: {
                ZStack {
                    let on = x?.phase == "listening" || x?.phase == "speaking"
                    Circle().fill(Hyle.raised).frame(width: 260, height: 260).scaleEffect(on && beat ? 1.05 : 1)
                    Circle().fill(Hyle.two(0xD9E8B4, 0x33401B)).frame(width: 190, height: 190).scaleEffect(on && beat ? 1.08 : 0.98)
                    Circle().fill(x?.phase == "muted" || x?.phase == "paused" ? Hyle.off : Hyle.radium).frame(width: 118, height: 118)
                    Image(systemName: x?.phase == "speaking" ? "speaker.wave.2.fill" : x?.phase == "thinking" ? "ellipsis" : x?.phase == "muted" || x?.phase == "paused" ? "mic.slash.fill" : "mic.fill").font(.system(size: 34, weight: .medium)).foregroundStyle(Hyle.onRadium)
                }
            }.plain().says(x?.line ?? "Talk")
            Text(x?.line ?? "").font(.jakarta(16, .medium)).foregroundStyle(Hyle.mid).padding(.top, 28).multilineTextAlignment(.center)
            if let p = x?.problem { Text(p).small(Hyle.taken).multilineTextAlignment(.center).padding(.top, 8) }
            ScrollView { Text(x?.words ?? "").font(.jakarta(22, .regular, .title2)).foregroundStyle(Hyle.text).multilineTextAlignment(.center).frame(maxWidth: .infinity) }.frame(maxHeight: 200).padding(.top, 20)
            Spacer()
            HStack(spacing: 48) {
                button(x?.muted == true ? "mic.slash.fill" : "mic.fill", x?.muted == true ? "Unmute" : "Mute") { room?.mute(on: !(x?.muted ?? false)) }
                button("xmark", "End") { dismiss() }
            }.padding(.bottom, 36)
        }.padding(.horizontal, 28).frame(maxWidth: .infinity).background(Hyle.ground).presentationBackground(Hyle.ground)
        .onAppear {
            let r = s.app.talk(ears: PhoneEars(), mouth: s.mouth); room = r; live = Live(r.state); r.begin()
            if !UIAccessibility.isReduceMotionEnabled { withAnimation(.easeInOut(duration: 1.1).repeatForever(autoreverses: true)) { beat = true } }
        }
        .onDisappear { room?.end(); s.mouth.hush() }
    }
    private func button(_ icon: String, _ name: String, _ f: @escaping () -> Void) -> some View {
        Button { Sounds.tap(); f() } label: { VStack(spacing: 8) { Image(systemName: icon).font(.system(size: 22, weight: .medium)).frame(width: 64, height: 64).background(Hyle.surface, in: Circle()); Text(name).font(.jakarta(13)) }.foregroundStyle(Hyle.text) }.plain()
    }
}
