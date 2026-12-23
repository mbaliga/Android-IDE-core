// SPDX-License-Identifier: GPL-3.0-or-later
import FonebrewCore
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

struct ChatView: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    @State private var picking = false
    private var c: ChatState { s.chat.now }
    var body: some View {
        VStack(spacing: 0) {
            Top(c.turns.isEmpty ? "New chat" : c.title, line: c.needsModel ? "No model yet" : "\(c.place.prefix(1).uppercased() + c.place.dropFirst()), \(c.model)", cloud: c.needsModel ? nil : c.cloud, tapLine: { picking = true }) {
                Button { way.sheet = .me } label: { Text("Me").font(.jakarta(13, .semibold)).foregroundStyle(Hyle.text).frame(width: 40, height: 40).background(Hyle.surface, in: Circle()).frame(width: 44, height: 44) }.plain().says("Me: what you did here, and what left this \(here)")
            }
            if c.needsModel && c.turns.isEmpty { FirstModel() } else { Thread() }
            Composer()
        }
        .modifier(Swipes(left: .chats, right: .settings))
        .sheet(isPresented: $picking) { PickModel() }
        .sheet(isPresented: Binding(get: { c.question != nil }, set: { if !$0 { s.app.chat.dropQuestion() } })) { CloudQuestion() }
    }
}

/// No model yet: pick a size, or use your own key.
struct FirstModel: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    @State private var picked: String?
    private var m: ModelsState { s.models.now }
    private var now: UiSize? { m.sizes.first { $0.id == picked } ?? m.sizes.first { $0.chosen } ?? m.sizes.first }
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Pick a size to start").font(.jakarta(30, .medium, .largeTitle)).foregroundStyle(Hyle.text).padding(.top, 36).accessibilityAddTraits(.isHeader)
                Text(m.shortage ?? "A model downloads once and answers on this \(here). Bigger ones answer better and slower.").body15(Hyle.mid).padding(.top, 10)
                if let d = m.live { Downloading(d: d).padding(.top, 40) } else {
                    HStack(alignment: .bottom, spacing: 10) {
                        ForEach(Array(m.sizes.enumerated()), id: \.element.id) { i, z in
                            let wide: CGFloat = [56, 72, 86, 98][min(i, 3)], on = z.id == now?.id
                            Button { Sounds.tap(); picked = z.id } label: {
                                Text(z.letter).font(.jakarta(i > 1 ? 22 : 18, .semibold)).frame(width: wide, height: wide)
                                    .background(on ? (z.fits ? Hyle.radium : Hyle.raised) : Hyle.surface, in: Circle()).foregroundStyle(on && z.fits ? Hyle.onRadium : z.fits ? Hyle.text : Hyle.mid)
                                    .overlay(Circle().strokeBorder(on && !z.fits ? Hyle.mid : .clear, lineWidth: 1.5))
                            }.plain().says(z.spoken, z.facts).accessibilityAddTraits(on ? .isSelected : [])
                        }
                    }.padding(.top, 40)
                    if let z = now {
                        Text(z.name).font(.jakarta(18, .medium, .title3)).foregroundStyle(Hyle.text).padding(.top, 28)
                        Text(z.facts).body15(Hyle.mid).padding(.top, 4)
                        if z.fits { Capsule1(title: "Download", kind: .radium) { s.app.models.get(id: z.id) }.padding(.top, 24) }
                    }
                }
                HStack { Spacer(); Words("Use my own key") { way.settingsTab = "Models"; way.go(.settings) }; Spacer() }.padding(.top, 8)
            }.padding(.horizontal, 24).padding(.bottom, 24).frame(maxWidth: 560, alignment: .leading).frame(maxWidth: .infinity)
        }
    }
}

struct Downloading: View {
    let d: UiDownload; @Environment(Shown.self) private var s
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(d.name).font(.jakarta(17, .medium)).foregroundStyle(Hyle.text)
            GeometryReader { g in ZStack(alignment: .leading) { Capsule().fill(Hyle.raised); Capsule().fill(Hyle.radium).frame(width: max(8, g.size.width * d.fraction)) } }.frame(height: 8).accessibilityElement().accessibilityLabel("Downloaded").accessibilityValue("\(Int(d.fraction * 100)) percent")
            Text(d.line).small(d.failed ? Hyle.taken : Hyle.mid)
            HStack(spacing: 24) {
                if d.running { Words("Pause") { s.app.models.pause(id: d.id) } } else { Words("Resume") { s.app.models.resume(id: d.id) } }
                Words("Stop and delete", color: Hyle.taken) { s.app.models.cancel(id: d.id) }
            }
        }
    }
}

struct Thread: View {
    @Environment(Shown.self) private var s
    @State private var menu: UiTurn?; @State private var atEnd = true
    private var c: ChatState { s.chat.now }
    var body: some View {
        ScrollViewReader { r in
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 22) {
                    if c.turns.isEmpty { Text("What are you working on?").font(.jakarta(30, .medium, .largeTitle)).foregroundStyle(Hyle.text).padding(.top, 36) }
                    ForEach(c.turns) { t in Turn(t: t) { menu = t }.id(t.id) }
                    ForEach(c.answers) { a in Voice1(a: a) }
                    if !c.answers.isEmpty && !c.busy && c.answers.count > 1 { Words("Bring them together") { s.app.chat.mergeAnswers() } }
                    if let status = c.status, c.turns.last?.live != true || c.turns.last?.text.isEmpty == true { HStack(spacing: 10) { ProgressView().controlSize(.small); Text(status).small() } }
                    if let e = c.error { VStack(alignment: .leading, spacing: 4) { Label(e, systemImage: "exclamationmark.triangle").font(.jakarta(15)).foregroundStyle(Hyle.taken); HStack(spacing: 24) { if c.canRetry { Words("Try again") { s.app.chat.retry() } }; Words("Dismiss", color: Hyle.mid) { s.app.chat.clearError() } } } }
                    if c.unanswered && !c.busy { Words("Get an answer to this") { s.app.chat.answerNow() } }
                    Color.clear.frame(height: 1).id("end").onAppear { atEnd = true }.onDisappear { atEnd = false }
                }.padding(.horizontal, 24).padding(.top, 12).padding(.bottom, 20).frame(maxWidth: 760, alignment: .leading).frame(maxWidth: .infinity)
            }
            .scrollDismissesKeyboard(.interactively).defaultScrollAnchor(.bottom)
            .onChange(of: c.turns.last?.text) { _, _ in if atEnd { r.scrollTo("end", anchor: .bottom) } }
            .onChange(of: c.turns.count) { _, _ in withAnimation { r.scrollTo("end", anchor: .bottom) } }
            .onChange(of: c.busy) { was, now in if was && !now && c.error == nil { Sounds.done(); UIAccessibility.post(notification: .announcement, argument: "The answer is here") } }
        }
        .sheet(item: $menu) { TurnMenu(t: $0) }
    }
}

struct Turn: View {
    let t: UiTurn; let more: () -> Void
    @Environment(Shown.self) private var s; @State private var reading = false; @State private var copied = false; @State private var place: UiPlace?
    var body: some View {
        if t.mine {
            VStack(alignment: .trailing, spacing: 8) {
                Each(t.pictures) { KeptPicture(path: $0, most: 220) }
                if !t.text.isEmpty {
                    Text(t.text).body15().padding(.horizontal, 18).padding(.vertical, 13).background(Hyle.raised, in: UnevenRoundedRectangle(topLeadingRadius: 24, bottomLeadingRadius: 24, bottomTrailingRadius: 6, topTrailingRadius: 24, style: .continuous)).frame(maxWidth: 300, alignment: .trailing)
                        .onLongPressGesture { Sounds.tap(); more() }.accessibilityAction(named: "More") { more() }
                }
                ways
            }.frame(maxWidth: .infinity, alignment: .trailing)
        } else {
            VStack(alignment: .leading, spacing: 10) {
                Each(t.pictures) { KeptPicture(path: $0) }
                Reply(blocks: t.blocks)
                if let line = s.app.chat.placesLine(turn: t) { Button { place = t.places.first } label: { Label(line, systemImage: "text.book.closed").font(.jakarta(13, .medium, .footnote)).foregroundStyle(Hyle.violetText).frame(minHeight: 36) }.plain() }
                if let n = [t.note, t.cost].compactMap({ $0 }).joined(separator: "  ·  ").nilIfEmpty { Text(n).small() }
                if !t.live {
                    HStack(spacing: 2) {
                        act(copied ? "checkmark" : "doc.on.doc", copied ? "Copied" : "Copy") { UIPasteboard.general.string = s.app.chat.plain(id: t.id); copied = true; Task { try? await Task.sleep(for: .seconds(1.6)); copied = false } }
                        act(reading ? "stop.fill" : "speaker.wave.2", reading ? "Stop reading" : "Read aloud") { if reading { s.mouth.hush(); reading = false } else { reading = true; s.mouth.read(text: s.app.chat.spoken(id: t.id)) { reading = false } } }
                        act("arrow.clockwise", "Try again") { s.app.chat.tryAgain(id: t.id) }
                        act("ellipsis", "More") { more() }
                        if t.starred { Image(systemName: "star.fill").font(.system(size: 13)).foregroundStyle(Hyle.violetText).accessibilityLabel("Starred") }
                        Spacer(); ways
                    }.padding(.leading, -12)
                }
            }.sheet(item: $place) { _ in PlacesPage(t: t) }
        }
    }
    private func act(_ icon: String, _ name: String, _ f: @escaping () -> Void) -> some View { Button { Sounds.tap(); f() } label: { Image(systemName: icon).font(.system(size: 16)).foregroundStyle(Hyle.mid).frame(width: 44, height: 44) }.plain().says(name) }
    @ViewBuilder private var ways: some View {
        if t.ways > 1 {
            HStack(spacing: 0) {
                Button { Sounds.tap(); s.app.chat.otherWay(id: t.id, forward: false) } label: { Image(systemName: "chevron.left").frame(width: 40, height: 44) }.plain().says("The version before")
                Text("\(t.way) of \(t.ways)").font(.jakarta(13)).monospacedDigit()
                Button { Sounds.tap(); s.app.chat.otherWay(id: t.id, forward: true) } label: { Image(systemName: "chevron.right").frame(width: 40, height: 44) }.plain().says("The next version")
            }.font(.system(size: 13, weight: .semibold)).foregroundStyle(Hyle.mid)
        }
    }
}

extension String { var nilIfEmpty: String? { isEmpty ? nil : self } }

struct Voice1: View {
    let a: UiVoiceAnswer; @Environment(Shown.self) private var s
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) { Text(a.name).font(.jakarta(14, .semibold)).foregroundStyle(Hyle.violetText); if !a.done { ProgressView().controlSize(.mini) } }
            Reply(blocks: a.blocks)
            if a.canContinue { Words("Carry on with this one") { s.app.chat.continueWith(answerId: a.id) } }
        }.padding(.bottom, 8)
    }
}

struct PlacesPage: View {
    let t: UiTurn; @Environment(Shown.self) private var s; @State private var texts: [String: String] = [:]
    var body: some View {
        Page("Where this came from") {
            ForEach(t.places) { p in
                Part("\(p.document), \(p.label)")
                Text(texts[p.id] ?? "").body15().textSelection(.enabled).onAppear { s.app.chat.openPlace(place: p) { texts[p.id] = $0 } }
            }
        }
    }
}

/// Everything that can be done with one message.
struct TurnMenu: View {
    let t: UiTurn; @Environment(Shown.self) private var s; @Environment(Way.self) private var way; @Environment(\.dismiss) private var dismiss
    @State private var naming: String?; @State private var name = ""
    var body: some View {
        Page(t.mine ? "Your message" : "This answer") {
            if let what = naming {
                Field(what == "chapter" ? "Name of the chapter" : "Name of this version", text: $name).padding(.top, 8)
                Capsule1(title: "Save") { if what == "chapter" { s.app.chat.markChapter(id: t.id, name: name) } else { s.app.chat.nameVersion(id: t.id, name: name) }; dismiss() }.disabled(name.isEmpty).padding(.top, 12)
            } else {
                line("Copy", "doc.on.doc") { UIPasteboard.general.string = s.app.chat.plain(id: t.id) }
                line(t.starred ? "Take the star off" : "Star", t.starred ? "star.slash" : "star") { s.app.chat.star(id: t.id) }
                if !t.mine {
                    line(t.liked > 0 ? "Not good after all" : "This was good", "hand.thumbsup") { s.app.chat.like(id: t.id, grade: 1) }
                    line(t.liked < 0 ? "Not bad after all" : "This was poor", "hand.thumbsdown") { s.app.chat.like(id: t.id, grade: -1) }
                }
                line("Go another way from here", "arrow.triangle.branch") { s.app.chat.branchFrom(id: t.id) }
                line("Copy the chat up to here", "square.on.square") { s.app.chat.forkFrom(id: t.id) }
                line("Start a new chat from this", "plus.bubble") { s.app.chat.startFrom(id: t.id) }
                line("Put on the to-do", "checklist") { s.app.chat.makeTask(id: t.id) }
                MenuLine("Mark a chapter", "bookmark") { naming = "chapter" }
                MenuLine("Name this version", "tag") { naming = "version" }
                line("Take back to here", "arrow.uturn.backward", stern: true) { s.app.chat.rewindTo(id: t.id) }
                let from = s.app.chat.sources(id: t.id)
                if !from.isEmpty { Part("From the web"); ForEach(Array(from.enumerated()), id: \.offset) { _, x in if let u = URL(string: x.address), u.scheme == "https" || u.scheme == "http" { Link(destination: u) { Line(x.title, u.host()) }.foregroundStyle(Hyle.text) } } }
            }
        }.presentationDetents([.medium, .large])
    }
    private func line(_ title: String, _ icon: String, stern: Bool = false, _ f: @escaping () -> Void) -> some View { MenuLine(title, icon, stern: stern) { f(); dismiss() } }
}

/// Which model answers.
struct PickModel: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way; @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page("Who answers") {
            ForEach(s.models.now.choices) { m in
                Line(m.name, m.detail, action: { s.app.models.choose(id: m.id); if m.runnable { dismiss() } }, left: { WhereDot(cloud: m.cloud) }, right: { if m.chosen { Image(systemName: "checkmark").foregroundStyle(Hyle.violetText).accessibilityLabel("Picked") } }).accessibilityIdentifier("model")
            }
            if s.models.now.choices.isEmpty { Empty1(title: "No model yet", detail: "Download one, or add a key of your own.") }
            Words("Get another model") { dismiss(); way.settingsTab = "Models"; way.go(.settings) }.padding(.top, 8)
            if s.chat.now.cloud { Words("The most this chat may take from the cloud") { dismiss(); DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { way.sheet = .limit } } }
        }.presentationDetents([.medium, .large])
    }
}

struct CloudQuestion: View {
    @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    var body: some View {
        if let q = s.chat.now.question {
            Page("Send this to \(q.to)?") {
                HStack(spacing: 8) { WhereDot(cloud: true); Text("In the cloud").small(Hyle.text) }
                Text(q.line).body15(Hyle.mid).padding(.vertical, 12)
                Capsule1(title: "Send it to the cloud") { s.app.chat.acceptCloud(); dismiss() }
                if let here = q.here { Capsule1(title: "Ask \(here) here", kind: .quiet) { s.app.chat.stayHere(); dismiss() }.padding(.top, 10) }
                HStack { Spacer(); Words("Take me back", color: Hyle.mid) { s.app.chat.dropQuestion(); dismiss() }; Spacer() }.padding(.top, 4)
            }.presentationDetents([.medium])
        } else { Color.clear }
    }
}

struct LimitPage: View {
    @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    @State private var money = ""; @State private var tokens = ""; @State private var all = false; @State private var wrong = false
    var body: some View {
        Page("The most this chat may take from the cloud") {
            Text(s.app.chat.usedLine()).body15(Hyle.mid).padding(.bottom, 16)
            Field("Money, in \(s.settings.now.currency)", text: $money, keyboard: .decimalPad, plain: true)
            Field("Tokens", text: $tokens, keyboard: .numberPad, plain: true).padding(.top, 10)
            if wrong { Text("That amount can't be read. Write it like 2 or 1.50.").small(Hyle.taken).padding(.top, 8) }
            Toggle1(title: "Use this for every chat", on: all) { all = $0 }.padding(.top, 8)
            Capsule1(title: "Set") { if s.app.chat.setLimit(money: money, tokens: tokens, everyChat: all) { dismiss() } else { wrong = true; Sounds.no() } }.padding(.top, 12)
            Text("Leave both empty for no limit.").small().padding(.top, 10)
        }.onAppear { money = s.app.chat.limitMoney(); tokens = s.app.chat.limitTokens() }.presentationDetents([.medium, .large])
    }
}

struct ModesPage: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way; @Environment(\.dismiss) private var dismiss
    private let all = [("one", "One model", "bubble.left", "The usual way."), ("voices", "Several voices", "person.2", "Each answers in its own way, one after another."), ("models", "Several models", "square.stack.3d.up", "The same question to every model you picked."), ("picture", "Make a picture", "photo", "Needs a picture provider with your own key.")]
    var body: some View {
        Page("How to answer") {
            ForEach(all, id: \.0) { id, name, icon, line in
                Line(name, line, action: { s.app.chat.setMode(mode: id); dismiss() }, left: { Image(systemName: icon).foregroundStyle(Hyle.text).frame(width: 28) }, right: { if s.chat.now.mode == id { Image(systemName: "checkmark").foregroundStyle(Hyle.violetText).accessibilityLabel("Picked") } })
            }
            Words("Who the voices are") { dismiss(); DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { way.sheet = .voices } }.padding(.top, 8)
        }.presentationDetents([.medium, .large])
    }
}

/// The box to write in. What is in it stays with its chat.
struct Composer: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    @State private var text = ""; @State private var adding = false; @State private var ears: Dictation?; @State private var before = ""; @State private var hearing = false
    @FocusState private var focus: Bool
    private var c: ChatState { s.chat.now }
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let line = c.limitLine { Button { way.sheet = .limit } label: { Label(line, systemImage: c.limitReached ? "exclamationmark.octagon" : "gauge.with.dots.needle.33percent").font(.jakarta(13, .medium, .footnote)).foregroundStyle(c.limitReached ? Hyle.taken : Hyle.mid) }.plain().padding(.horizontal, 8) }
            if let better = c.suggestion { VStack(alignment: .leading, spacing: 4) { Text(better).body15(); HStack(spacing: 24) { Words("Use this") { text = better; keep(); s.app.chat.dropRewrite() }; Words("Keep mine", color: Hyle.mid) { s.app.chat.dropRewrite() } } }.padding(.horizontal, 8) }
            if !c.attached.isEmpty || !c.documents.isEmpty || c.video != nil || c.mode != "one" || c.webSearch {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        if c.mode != "one" { tag(c.mode == "voices" ? "Several voices" : c.mode == "models" ? "Several models" : "Make a picture", "person.2") { s.app.chat.setMode(mode: "one") } }
                        if c.webSearch { tag("Looks on the web", "globe") { s.app.chat.setWebSearch(on: false) } }
                        ForEach(c.documents) { d in tag(d.title, "doc.text") { s.app.chat.dropDocument(id: d.id) } }
                        ForEach(c.attached) { p in ZStack(alignment: .topTrailing) { KeptPicture(path: p.title, most: 64); Button { s.app.chat.dropPicture(id: p.id) } label: { Image(systemName: "xmark.circle.fill").font(.system(size: 20)).foregroundStyle(.white, .black.opacity(0.7)).frame(width: 32, height: 32) }.plain().says("Take this picture off").offset(x: 6, y: -6) } }
                        if let v = c.video { Label(v, systemImage: "film").font(.jakarta(13)).foregroundStyle(Hyle.mid) }
                    }.padding(.horizontal, 4).padding(.top, 6)
                }
            }
            HStack(alignment: .bottom, spacing: 6) {
                Button { Sounds.tap(); adding = true } label: { Image(systemName: "plus").font(.system(size: 20, weight: .medium)).foregroundStyle(Hyle.text).frame(width: 48, height: 48) }.plain().says("Add something")
                TextField("", text: $text, prompt: Text(hearing ? "Listening" : c.canSend || c.busy ? "Message" : "Your first message").foregroundStyle(Hyle.mid), axis: .vertical)
                    .font(.jakarta(16)).foregroundStyle(Hyle.text).lineLimit(1...8).focused($focus).padding(.vertical, 14).accessibilityIdentifier("box")
                    .onChange(of: text) { _, _ in keep() }
                Button { dictate() } label: { Image(systemName: hearing ? "stop.fill" : "mic").font(.system(size: 18)).foregroundStyle(hearing ? Hyle.radiumText : Hyle.mid).frame(width: 40, height: 48) }.plain().says(hearing ? "Stop listening" : "Dictate")
                if c.busy { round("stop.fill", "Stop") { s.app.chat.stop() } }
                else if text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && c.attached.isEmpty { round("waveform", "Talk") { way.sheet = .talk } }
                else { round("arrow.up", "Send") { send() } }
            }.padding(6).background(Hyle.surface, in: RoundedRectangle(cornerRadius: 30, style: .continuous))
        }
        .padding(.horizontal, 12).padding(.bottom, 8).frame(maxWidth: 784)
        .gesture(DragGesture(minimumDistance: 24).onEnded { g in if g.translation.height < -50 && abs(g.translation.width) < -g.translation.height { way.go(.develop) } })
        .onAppear { text = s.app.chat.draft() }
        .onChange(of: s.app.chat.draftKey) { _, _ in text = s.app.chat.draft() }
        .onChange(of: c.chatId) { _, _ in text = s.app.chat.draft() }
        .onChange(of: c.givenBack) { _, back in if let back { text = back; s.app.chat.tookBack() } }
        .sheet(isPresented: $adding) { AddPage(text: $text) }
    }
    private func keep() { s.app.chat.keepDraft(chat: s.app.chat.draftKey, text: text) }
    private func send() { ears?.end(); hearing = false; let t = text; text = ""; keep(); s.app.chat.send(text: t) }
    private func round(_ icon: String, _ name: String, _ f: @escaping () -> Void) -> some View { Button { Sounds.tap(); f() } label: { Image(systemName: icon).font(.system(size: 18, weight: .semibold)).foregroundStyle(Hyle.ground).frame(width: 48, height: 48).background(Hyle.text, in: Circle()) }.plain().says(name) }
    private func tag(_ name: String, _ icon: String, _ off: @escaping () -> Void) -> some View { Button { Sounds.tap(); off() } label: { HStack(spacing: 6) { Image(systemName: icon); Text(name).lineLimit(1); Image(systemName: "xmark").font(.system(size: 10, weight: .bold)) }.font(.jakarta(13, .medium)).foregroundStyle(Hyle.text).padding(.horizontal, 12).frame(minHeight: 36).background(Hyle.raised, in: Capsule()) }.plain().says("\(name). Take off") }
    private func dictate() {
        if hearing { ears?.end(); hearing = false; return }
        let e = ears ?? s.app.dictation(ears: PhoneEars()); ears = e; before = text.isEmpty ? "" : text + " "; hearing = true
        e.begin(words: { text = before + $0 }, ended: { wrong in hearing = false; if let wrong { UIAccessibility.post(notification: .announcement, argument: wrong); s.app.chat.say(line: wrong) } })
    }
}

/// What can go along with a message.
struct AddPage: View {
    @Binding var text: String; @Environment(Shown.self) private var s; @Environment(Way.self) private var way; @Environment(\.dismiss) private var dismiss
    @State private var photos: [PhotosPickerItem] = []; @State private var files = false; @State private var camera = false; @State private var choosing = false
    var body: some View {
        Page(choosing ? "Your documents" : "Add") {
            if choosing {
                ForEach(s.documents.now.all) { d in Line(d.title, d.detail, action: { s.app.chat.addDocument(id: d.id); dismiss() }) }
                if s.documents.now.all.isEmpty { Empty1(title: "No documents yet", detail: "Pick a file and Fonebrew keeps its words on this \(here).") }
            } else {
                PhotosPicker(selection: $photos, maxSelectionCount: 6, matching: .any(of: [.images, .videos])) { row("Photo or video", "photo.on.rectangle") }.plain()
                if UIImagePickerController.isSourceTypeAvailable(.camera) { MenuLine("Take a picture", "camera") { camera = true } }
                MenuLine("File", "doc") { files = true }
                MenuLine("One of your documents", "text.book.closed") { choosing = true }
                if s.chat.now.canSearchWeb { MenuLine(s.chat.now.webSearch ? "Don't look on the web" : "Look on the web", "globe") { s.app.chat.setWebSearch(on: !s.chat.now.webSearch); dismiss() } }
                MenuLine("How to answer", "person.2") { next(.modes) }
                if !text.isEmpty { MenuLine("Say it better", "wand.and.stars") { s.app.chat.rewriteDraft(text: text); dismiss() } }
                MenuLine("Private chat", "eye.slash") { next(.incognito) }
                if s.chat.now.turns.count > 6 { MenuLine("Make room in a long chat", "arrow.down.right.and.arrow.up.left") { s.app.chat.compact(); dismiss() } }
                MenuLine("New chat", "plus.bubble") { s.app.chat.startNewChat(); dismiss() }
            }
        }
        .presentationDetents([.medium, .large])
        .onChange(of: photos) { _, now in guard !now.isEmpty else { return }; Task { for p in now { await take(p) }; dismiss() } }
        .fileImporter(isPresented: $files, allowedContentTypes: [.item], allowsMultipleSelection: false) { r in
            guard let u = try? r.get().first, let f = taken(u) else { return }
            if let t = UTType(filenameExtension: f.pathExtension), t.conforms(to: .image) { s.app.chat.attachPicture(path: f.path) }
            else if let t = UTType(filenameExtension: f.pathExtension), t.conforms(to: .movie) { s.app.chat.attachVideo(path: f.path) }
            else { s.app.documents.add(path: f.path, name: f.lastPathComponent) { s.app.chat.addDocument(id: $0) } }
            dismiss()
        }
        .fullScreenCover(isPresented: $camera) { Camera { picture in if let d = picture?.jpegData(compressionQuality: 0.9), let f = write(d, "photo.jpg") { s.app.chat.attachPicture(path: f.path) }; camera = false; dismiss() }.ignoresSafeArea() }
    }
    private func row(_ t: String, _ icon: String) -> some View { HStack(spacing: 16) { Image(systemName: icon).font(.system(size: 17)).frame(width: 24); Text(t).font(.jakarta(16)); Spacer() }.foregroundStyle(Hyle.text).frame(minHeight: 52).contentShape(Rectangle()) }
    private func next(_ over: Way.Over) { dismiss(); DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { way.sheet = over } }
    private func take(_ p: PhotosPickerItem) async {
        if p.supportedContentTypes.contains(where: { $0.conforms(to: .movie) }) { if let m = try? await p.loadTransferable(type: Film.self) { s.app.chat.attachVideo(path: m.url.path) } }
        else if let d = try? await p.loadTransferable(type: Data.self), let f = write(d, "photo") { s.app.chat.attachPicture(path: f.path) }
    }
}
func write(_ d: Data, _ name: String) -> URL? { let u = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "-" + name); do { try d.write(to: u); return u } catch { return nil } }

struct Film: Transferable {
    let url: URL
    static var transferRepresentation: some TransferRepresentation { FileRepresentation(contentType: .movie) { SentTransferredFile($0.url) } importing: { got in
        let to = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "." + got.file.pathExtension); try FileManager.default.copyItem(at: got.file, to: to); return Film(url: to)
    } }
}

struct Camera: UIViewControllerRepresentable {
    let done: (UIImage?) -> Void
    func makeCoordinator() -> C { C(done) }
    func makeUIViewController(context: Context) -> UIImagePickerController { let p = UIImagePickerController(); p.sourceType = .camera; p.delegate = context.coordinator; return p }
    func updateUIViewController(_ v: UIImagePickerController, context: Context) {}
    final class C: NSObject, UIImagePickerControllerDelegate, UINavigationControllerDelegate {
        let done: (UIImage?) -> Void; init(_ d: @escaping (UIImage?) -> Void) { done = d }
        func imagePickerController(_ p: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) { done(info[.originalImage] as? UIImage) }
        func imagePickerControllerDidCancel(_ p: UIImagePickerController) { done(nil) }
    }
}
