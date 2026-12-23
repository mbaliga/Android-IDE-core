// SPDX-License-Identifier: GPL-3.0-or-later
import FonebrewCore
import SwiftUI

struct DevelopView: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    var body: some View {
        let d = s.develop.now
        VStack(spacing: 0) {
            Top("Develop", line: d.openId == nil ? nil : [d.name, d.branch, d.sync].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: "  ·  "))
            Tabs(names: ["Files", "Agent", "Builds", "Audit"], now: way.developTab) { way.developTab = $0 }
            if let b = d.busy { HStack(spacing: 10) { ProgressView().controlSize(.small); Text(b).small(); Spacer(); Words("Stop", color: Hyle.mid) { s.app.develop.cancel() } }.padding(.horizontal, 24) }
            if let m = d.message { HStack(alignment: .top) { Text(m).small(Hyle.text); Spacer(); Button { s.app.develop.clearMessage() } label: { Image(systemName: "xmark").font(.system(size: 12, weight: .bold)).foregroundStyle(Hyle.mid).frame(width: 44, height: 32) }.plain().says("Dismiss") }.padding(.horizontal, 24).padding(.top, 8) }
            switch way.developTab {
            case "Agent": AgentPane()
            case "Builds": BuildsPane()
            case "Audit": AuditPane()
            default: if d.openId == nil { ProjectsPane() } else { FilesPane() }
            }
        }
    }
}

private struct Pane<C: View>: View {
    let content: C; init(@ViewBuilder _ c: () -> C) { content = c() }
    var body: some View { ScrollView { VStack(alignment: .leading, spacing: 0) { content }.padding(.horizontal, 24).padding(.bottom, 40).frame(maxWidth: 760, alignment: .leading).frame(maxWidth: .infinity, alignment: .leading) }.scrollDismissesKeyboard(.interactively) }
}

struct ProjectsPane: View {
    @Environment(Shown.self) private var s; @State private var new = false; @State private var clone = false; @State private var name = ""; @State private var kind = ""; @State private var address = ""; @State private var naming: (() -> Void)?
    private func inYourName(_ go: @escaping () -> Void) { if s.settings.now.identityEmail.isEmpty { naming = go } else { go() } }
    var body: some View {
        Pane {
            if s.develop.now.projects.isEmpty { Empty1(title: "No projects yet", detail: "Get one from Git, or start one here. Fonebrew edits, commits and pushes on this \(here). Your Git host builds it and runs its tests.") }
            ForEach(s.develop.now.projects) { p in
                Line(p.title, p.detail, action: { s.app.develop.open(id: p.id) }, left: { Image(systemName: "folder").foregroundStyle(Hyle.text).frame(width: 28) }, right: { Menu { Button("Delete from this \(here)", role: .destructive) { s.app.develop.delete(id: p.id) } } label: { Image(systemName: "ellipsis").foregroundStyle(Hyle.mid).frame(width: 44, height: 44) }.says("More for \(p.title)") })
            }
            Part("Get or start one")
            Line("Get a project from Git", nil, action: { clone = true }, left: { Image(systemName: "arrow.down.circle").frame(width: 28) })
            Line("Start a new one", nil, action: { new = true }, left: { Image(systemName: "plus.circle").frame(width: 28) })
            Line("Try the agent on a small example", "A tiny project with one thing to mend", action: { inYourName { s.app.develop.practise() } }, left: { Image(systemName: "graduationcap").frame(width: 28) })
        }
        .sheet(isPresented: Binding(get: { naming != nil }, set: { if !$0 { naming = nil } })) { NamePage { let go = naming; naming = nil; go?() } }
        .sheet(isPresented: $clone) { Page("Get a project from Git") { Field("https:// address", text: $address, keyboard: .URL, plain: true); Text("A private one needs a sign-in, under Settings, Git.").small().padding(.top, 8); Capsule1(title: "Get it") { s.app.develop.clone(address: address); address = ""; clone = false }.disabled(address.isEmpty).padding(.top, 14) }.presentationDetents([.medium]) }
        .sheet(isPresented: $new) { Page("Start a new project") { Field("Name", text: $name, plain: true); Part("Begin with"); ForEach(s.app.develop.starters) { k in Line(k.title, k.detail, action: { kind = k.id }, right: { if (kind.isEmpty ? s.app.develop.starters.first?.id : kind) == k.id { Image(systemName: "checkmark").foregroundStyle(Hyle.violetText).accessibilityLabel("Picked") } }) }; Capsule1(title: "Start") {
                let first = kind.isEmpty ? s.app.develop.starters.first?.id ?? "" : kind; new = false
                Task { if s.settings.now.identityEmail.isEmpty { try? await Task.sleep(for: .seconds(0.6)) }; inYourName { s.app.develop.start(name: name, starter: first); name = "" } }
            }.disabled(name.isEmpty).padding(.top, 14) } }
    }
}

struct FilesPane: View {
    @Environment(Shown.self) private var s
    @State private var changes = false; @State private var branches = false; @State private var find = ""; @State private var hits: [UiRow] = []; @State private var naming: Naming?; @State private var name = ""
    struct Naming: Identifiable { let what: String; var path = ""; var id: String { what + path } }
    var body: some View {
        let d = s.develop.now
        Pane {
            HStack(spacing: 10) {
                pill(d.changes.isEmpty ? "No changes" : "\(d.changes.count) changed", "plusminus") { changes = true }
                pill(d.branch.isEmpty ? "Branch" : d.branch, "arrow.triangle.branch") { branches = true }
            }.padding(.top, 14)
            if d.merging { Part("A merge is going on"); ForEach(d.clashes) { c in Line(c.path, c.regions > 0 ? "\(c.regions) places clash" : "Both sides changed it"); HStack(spacing: 24) { Words("Keep mine") { s.app.develop.settle(path: c.path, mine: true) }; Words("Take theirs") { s.app.develop.settle(path: c.path, mine: false) }; Words("Open") { s.app.develop.openFile(path: c.path, line: 0) } } }; HStack(spacing: 24) { if d.clashes.isEmpty { Words("Finish the merge") { s.app.develop.finishMerge() } }; Words("Leave it", color: Hyle.taken) { s.app.develop.leaveMerge() } } }
            Field("Find a file or words in one", text: $find, plain: true).padding(.top, 14).onChange(of: find) { _, w in s.app.develop.find(words: w) { hits = $0 } }
            if !find.isEmpty {
                ForEach(Array(hits.enumerated()), id: \.offset) { _, h in Line(h.title, h.detail, action: { let at = h.id.lastIndex(of: ":") ?? h.id.endIndex; s.app.develop.openFile(path: String(h.id[..<at]), line: Int32(h.id[at...].dropFirst()) ?? 0) }) }
            } else {
                HStack(spacing: 8) {
                    if !d.folder.isEmpty { Button { Sounds.tap(); s.app.develop.up() } label: { HStack(spacing: 6) { Image(systemName: "chevron.left"); Text(d.folder).lineLimit(1) }.font(.jakarta(14, .medium)).foregroundStyle(Hyle.violetText).frame(minHeight: 44) }.plain().says("Up from \(d.folder)") } else { Button { s.app.develop.close() } label: { HStack(spacing: 6) { Image(systemName: "chevron.left"); Text("All projects") }.font(.jakarta(14, .medium)).foregroundStyle(Hyle.violetText).frame(minHeight: 44) }.plain() }
                    Spacer()
                    Menu { Button("New file", systemImage: "doc.badge.plus") { name = ""; naming = .init(what: "file") }; Button("New folder", systemImage: "folder.badge.plus") { name = ""; naming = .init(what: "folder") } } label: { Image(systemName: "plus").font(.system(size: 17, weight: .medium)).foregroundStyle(Hyle.text).frame(width: 44, height: 44) }.says("New")
                }.padding(.top, 8)
                ForEach(d.files) { f in
                    Button { Sounds.tap(); if f.folder { s.app.develop.goTo(folder: f.path) } else { s.app.develop.openFile(path: f.path, line: 0) } } label: { HStack(spacing: 14) { Image(systemName: f.folder ? "folder" : "doc").foregroundStyle(f.folder ? Hyle.violetText : Hyle.mid).frame(width: 24); Text(f.name).body15().lineLimit(1); Spacer(); Text(f.size).small() }.frame(minHeight: 50) }.plain()
                        .contextMenu { Button("Rename", systemImage: "pencil") { name = f.name; naming = .init(what: "rename", path: f.path) }; Button("Delete", systemImage: "trash", role: .destructive) { s.app.develop.trash(path: f.path) } }
                }
                if let u = d.undoDelete { HStack { Text("\(u) is deleted").small(); Words("Put it back") { s.app.develop.undoTrash() } } }
            }
        }
        .sheet(isPresented: $changes) { ChangesPage() }.sheet(isPresented: $branches) { BranchesPage() }
        .fullScreenCover(isPresented: Binding(get: { d.file != nil }, set: { if !$0 { s.app.develop.closeFile() } })) { EditorPage() }
        .alert(naming?.what == "rename" ? "New name" : naming?.what == "folder" ? "New folder" : "New file", isPresented: Binding(get: { naming != nil }, set: { if !$0 { naming = nil } })) {
            TextField("Name", text: $name).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("Save") { if let n = naming, !name.isEmpty { switch n.what { case "file": s.app.develop.addFile(name: name); case "folder": s.app.develop.addFolder(name: name); default: s.app.develop.rename(path: n.path, name: name) } } }; Button("Cancel", role: .cancel) {}
        }
    }
    private func pill(_ t: String, _ icon: String, _ f: @escaping () -> Void) -> some View { Button { Sounds.tap(); f() } label: { HStack(spacing: 8) { Image(systemName: icon); Text(t).lineLimit(1) }.font(.jakarta(14, .medium)).foregroundStyle(Hyle.text).padding(.horizontal, 18).frame(minHeight: 44).background(Hyle.surface, in: Capsule()) }.plain() }
}

struct ChangesPage: View {
    @Environment(Shown.self) private var s; @State private var said = ""; @State private var diff: UiFileDiff?; @State private var address = ""
    var body: some View {
        let d = s.develop.now
        Page("Changes") {
            if d.changes.isEmpty { Empty1(title: "Everything is committed") }
            ForEach(d.changes) { c in
                HStack(spacing: 14) {
                    Button { Sounds.tap(); s.app.develop.diff(path: c.path) { diff = $0 } } label: { VStack(alignment: .leading, spacing: 3) { Text((c.path as NSString).lastPathComponent).body15(); Text("\(c.word), \(c.path)").small().lineLimit(1) }.frame(maxWidth: .infinity, alignment: .leading) }.plain()
                    Button { Sounds.toggle(!c.staged); s.app.develop.stage(path: c.path, on: !c.staged) } label: { Disc(on: c.staged).frame(width: 48, height: 48) }.plain().says("Put \(c.path) in the commit").accessibilityValue(c.staged ? "On" : "Off")
                }.frame(minHeight: 60).contextMenu { Button("Throw this change away", systemImage: "trash", role: .destructive) { s.app.develop.discard(path: c.path) } }
            }
            if d.changes.contains(where: { !$0.staged }) { Words("Put them all in") { s.app.develop.stageAll() } }
            if d.changes.contains(where: { $0.staged }) {
                Field("What this commit does", text: $said, lines: 4).padding(.top, 8)
                if !d.named { Text("Say who you are first, under Settings, Git.").small(Hyle.taken).padding(.top, 6) }
                Capsule1(title: "Commit", busy: d.busy != nil) { s.app.develop.commit(message: said); said = "" }.disabled(said.isEmpty || d.busy != nil).padding(.top, 12)
            }
            Part("The Git host")
            if let y = d.sync { Text(y).body15() }
            if d.hasRemote { HStack(spacing: 24) { Words("Push") { s.app.develop.push() }; Words("Pull") { s.app.develop.pull() }; Words("Look for new work") { s.app.develop.fetch() } } }
            else { Field("https:// address to send it to", text: $address, keyboard: .URL, plain: true); Words("Send it there") { s.app.develop.pushTo(address: address) } }
        }.sheet(item: $diff) { x in Page((x.path as NSString).lastPathComponent) { Text("\(x.word), \(x.added) added, \(x.removed) removed").small().padding(.bottom, 10); DiffCard(name: x.path, lines: x.lines) } }
    }
}

struct BranchesPage: View {
    @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss; @State private var name = ""
    var body: some View {
        Page("Branches") {
            ForEach(s.develop.now.branches) { b in Line(b.title, b.detail, action: { s.app.develop.switchTo(branch: b.id); dismiss() }, right: { if b.on { Image(systemName: "checkmark").foregroundStyle(Hyle.violetText).accessibilityLabel("The one you are on") } }) }
            Part("New branch"); Field("Name", text: $name, plain: true); Words("Make it and go there") { s.app.develop.addBranch(name: name); dismiss() }
        }.presentationDetents([.medium, .large])
    }
}

struct EditorPage: View {
    @Environment(Shown.self) private var s; @State private var file: UiOpenFile?; @State private var text = ""; @State private var line: String?; @State private var unsaved = false; @State private var loaded = false; @State private var asking = false
    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 4) {
                Button { if unsaved { asking = true } else { s.app.develop.closeFile() } } label: { Image(systemName: "chevron.left").font(.system(size: 17, weight: .medium)).frame(width: 44, height: 44) }.plain().says("Back")
                VStack(alignment: .leading, spacing: 1) { Text(((file?.path ?? "") as NSString).lastPathComponent).font(.jakarta(16, .medium)).lineLimit(1); Text(unsaved ? "Not saved" : file?.readOnly == true ? "Only to read" : "Saved").small() }
                Spacer()
                Button { if let t = s.app.develop.undo() { text = t } } label: { Image(systemName: "arrow.uturn.backward").frame(width: 44, height: 44) }.plain().says("Undo")
                Button { if let t = s.app.develop.redo() { text = t } } label: { Image(systemName: "arrow.uturn.forward").frame(width: 44, height: 44) }.plain().says("Redo")
                Button { save(false) } label: { Text("Save").font(.jakarta(15, .semibold)).foregroundStyle(unsaved ? Hyle.violetText : Hyle.mid).frame(width: 56, height: 44) }.plain().disabled(!unsaved)
            }.foregroundStyle(Hyle.text).padding(.horizontal, 8)
            if file?.recovered == true { HStack(spacing: 20) { Text("There are words here from before that weren't saved.").small(Hyle.text); Words("Use them") { s.app.develop.takeRecovered(); reload() }; Words("No", color: Hyle.mid) { s.app.develop.dropRecovered(); reload() } }.padding(.horizontal, 16) }
            if let l = line { HStack(spacing: 20) { Text(l).small(Hyle.taken); Words("Save mine over it") { save(true) } }.padding(.horizontal, 16) }
            if let n = file?.note { Text(n).small().padding(.horizontal, 16) }
            if let r = file?.refused { Empty1(title: r).padding(24); Spacer() } else if loaded { CodeText(text: $text, path: file?.path ?? "", readOnly: file?.readOnly ?? true, paint: { s.app.develop.paint(path: file?.path ?? "", text: $0) }).onChange(of: text) { _, t in s.app.develop.type(text: t); unsaved = s.app.develop.unsaved } }
        }.background(Hyle.ground).onAppear(perform: reload).onDisappear { s.app.develop.keepWords() }
        .confirmationDialog("Save before you leave?", isPresented: $asking, titleVisibility: .visible) { Button("Save") { save(false); if line == nil { s.app.develop.closeFile() } }; Button("Leave it for later") { s.app.develop.keepWords(); s.app.develop.closeFile() }; Button("Cancel", role: .cancel) {} }
    }
    private func reload() { file = s.app.develop.file(); text = file?.text ?? ""; unsaved = s.app.develop.unsaved; loaded = file != nil }
    private func save(_ over: Bool) { line = s.app.develop.saveFile(over: over); unsaved = s.app.develop.unsaved; if line == nil { Sounds.done() } else { Sounds.no() } }
}

/// A plain text view with the code's words coloured, and none of the keyboard's cleverness.
struct CodeText: UIViewRepresentable {
    @Binding var text: String; let path: String; let readOnly: Bool; let paint: (String) -> [UiPainted]
    func makeCoordinator() -> C { C(self) }
    func makeUIView(context: Context) -> UITextView {
        let v = UITextView(); v.delegate = context.coordinator; v.backgroundColor = .clear; v.isEditable = !readOnly; v.alwaysBounceVertical = true
        v.font = .monospacedSystemFont(ofSize: 14, weight: .regular); v.textColor = UIColor(Hyle.text); v.textContainerInset = .init(top: 12, left: 12, bottom: 80, right: 12); v.keyboardDismissMode = .interactive
        v.autocorrectionType = .no; v.autocapitalizationType = .none; v.smartQuotesType = .no; v.smartDashesType = .no; v.smartInsertDeleteType = .no; v.spellCheckingType = .no; v.accessibilityLabel = "Text of the file"
        v.text = text; context.coordinator.colour(v); return v
    }
    func updateUIView(_ v: UITextView, context: Context) { context.coordinator.of = self; if v.text != text { v.text = text; context.coordinator.colour(v) } }
    final class C: NSObject, UITextViewDelegate {
        var of: CodeText; private var next: DispatchWorkItem?
        init(_ o: CodeText) { of = o }
        func textViewDidChange(_ v: UITextView) { of.text = v.text; next?.cancel(); let w = DispatchWorkItem { [weak self, weak v] in if let v { self?.colour(v) } }; next = w; DispatchQueue.main.asyncAfter(deadline: .now() + 0.35, execute: w) }
        func colour(_ v: UITextView) {
            guard v.markedTextRange == nil, v.text.utf16.count < 200_000 else { return }
            let s = v.textStorage, all = NSRange(location: 0, length: s.length); s.beginEditing()
            s.setAttributes([.font: UIFont.monospacedSystemFont(ofSize: 14, weight: .regular), .foregroundColor: UIColor(Hyle.text)], range: all)
            for p in of.paint(v.text) where Int(p.end) <= s.length && p.start < p.end { s.addAttribute(.foregroundColor, value: colour(p.kind), range: NSRange(location: Int(p.start), length: Int(p.end - p.start))) }
            s.endEditing()
        }
        private func colour(_ kind: String) -> UIColor {
            switch kind.uppercased() {
            case let k where k.contains("COMMENT"): UIColor(Hyle.mid)
            case let k where k.contains("STRING") || k.contains("CHAR"): UIColor(Hyle.radiumText)
            case let k where k.contains("KEYWORD"): UIColor(Hyle.violetText)
            case let k where k.contains("NUMBER") || k.contains("CONST"): UIColor(Hyle.alien)
            default: UIColor(Hyle.text)
            }
        }
    }
}

struct AgentPane: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    @State private var goal = ""; @State private var model = ""; @State private var wrong: String?; @State private var ways = false; @State private var limit = ""; @State private var diff: UiFileDiff?; @State private var naming = false
    private func begin() { wrong = s.app.develop.work(goal: goal, modelId: model, steps: 40); if wrong != nil { Sounds.no() } }
    var body: some View {
        let a = s.agent.now
        Pane {
            if s.develop.now.openId == nil { Empty1(title: "Open a project first", detail: "The agent reads and changes one project at a time."); Words("To the projects") { way.developTab = "Files" } }
            else if a.mine && (a.busy || a.done) { atWork(a) }
            else {
                if let e = a.elsewhere { Text("It is at work on \(e).").small().padding(.top, 14) }
                Part("What it should do", info: "It reads the project and writes changes on this \(here). Building and testing happen on your Git host after you push.")
                Field("Mend the total in the basket when it is empty…", text: $goal, lines: 8)
                if s.app.develop.isPractice && goal.isEmpty { Words("Use the example's task") { goal = s.app.develop.practiceGoal } }
                Part("Who does it")
                Chips(all: a.models.map { ($0.id, $0.cloud ? "\($0.name), cloud" : $0.name) }, now: model) { model = $0 }
                if a.models.isEmpty { Text("It needs a model first.").small(Hyle.taken) }
                Words(ways ? "Fewer settings" : "How it works", color: Hyle.mid) { ways.toggle() }.padding(.top, 8)
                if ways {
                    Toggle1(title: "Ask before each change", on: !a.withoutAsking) { set(without: !$0) }
                    Toggle1(title: "Work on a branch of its own", on: a.ownBranch) { set(own: $0) }
                    Toggle1(title: "Watch that it keeps to the point", info: "A model on this \(here) looks at each step and asks you when the work seems to be going round or off.", on: a.judge) { set(judge: $0) }
                    Field("The most it may spend, in \(s.settings.now.currency)", text: $limit, keyboard: .decimalPad, plain: true).onChange(of: limit) { _, _ in set() }
                    Toggle1(title: "No limit", on: a.noLimit) { set(none: $0) }
                }
                if let wrong { Text(wrong).small(Hyle.taken).padding(.top, 8) }
                Capsule1(title: "Start") { if s.settings.now.identityEmail.isEmpty { naming = true } else { begin() } }.disabled(goal.isEmpty || model.isEmpty).padding(.top, 14)
            }
        }.onAppear { if model.isEmpty { model = s.app.develop.defaultModel ?? a.models.first?.id ?? "" }; limit = a.limit }
        .sheet(isPresented: $naming) { NamePage { naming = false; begin() } }
        .sheet(item: $diff) { x in Page((x.path as NSString).lastPathComponent) { DiffCard(name: x.path, lines: x.lines) } }
    }
    @ViewBuilder private func atWork(_ a: AgentState) -> some View {
        Text(a.goal).font(.jakarta(18, .medium, .title3)).foregroundStyle(Hyle.text).padding(.top, 20)
        if let t = a.status { HStack(spacing: 10) { if a.busy { ProgressView().controlSize(.small) }; Text(t).small() }.padding(.top, 8) }
        if let q = a.question { QuestionCard(q: q) { s.app.develop.answerAgent(yes: $0) }.padding(.top, 14) }
        if a.done {
            if let w = a.words { Reply(blocks: Blocks.shared.of(markdown: w)).padding(.top, 14) }
            Each(a.facts) { Text($0).small().padding(.top, 4) }
            if !a.diffs.isEmpty {
                Part("What changed")
                ForEach(a.diffs) { d in HStack(spacing: 14) { Button { diff = d } label: { VStack(alignment: .leading, spacing: 3) { Text(d.path).body15().lineLimit(1); Text("\(d.word), \(d.added) added, \(d.removed) removed").small() }.frame(maxWidth: .infinity, alignment: .leading) }.plain(); Button { Sounds.toggle(!d.kept); s.app.develop.keepFile(path: d.path, on: !d.kept) } label: { Disc(on: d.kept).frame(width: 48, height: 48) }.plain().says("Keep \(d.path)").accessibilityValue(d.kept ? "On" : "Off") }.frame(minHeight: 60) }
                Capsule1(title: "Keep these") { s.app.develop.keepChanges(); Sounds.done() }.padding(.top, 12)
            }
            HStack { Spacer(); Words("Start something else", color: Hyle.mid) { s.app.develop.clearAgent() }; Spacer() }
        }
        Part("Step by step")
        ForEach(a.steps.reversed()) { x in VStack(alignment: .leading, spacing: 3) { Text(x.name).body15().lineLimit(3); if !x.text.isEmpty { Text(x.text).font(.jakarta(14)).foregroundStyle(Hyle.mid).lineLimit(5) } }.padding(.vertical, 7) }
        if a.busy { Capsule1(title: "Stop", kind: .quiet) { s.app.develop.stopAgent() }.padding(.top, 12) }
    }
    private func set(without: Bool? = nil, own: Bool? = nil, judge: Bool? = nil, none: Bool? = nil) { let a = s.agent.now; s.app.develop.setAgent(withoutAsking: without ?? a.withoutAsking, ownBranch: own ?? a.ownBranch, judge: judge ?? a.judge, limit: limit, noLimit: none ?? a.noLimit) }
}

struct BuildsPane: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    var body: some View {
        let hosts = s.settings.now.hosts.filter { $0.hasBuilds }, b = s.builds.now
        Pane {
            if hosts.isEmpty { Empty1(title: "Your Git host builds and tests", detail: "Connect one, and its runs show up here. Nothing is built on this \(here)."); Words("Connect a Git host") { way.settingsTab = "Git"; way.go(.settings) } } else {
                Chips(all: hosts.map { ($0.id, $0.name) }, now: b.hostId ?? "") { s.app.develop.look(hostId: $0) }.padding(.top, 14)
                if b.busy { ProgressView().padding(.vertical, 16) }; if let n = b.note { Text(n).small(Hyle.text).padding(.top, 10) }
                if !b.workflows.isEmpty { Part("Start one"); ForEach(b.workflows) { w in Line(w.title, w.detail, right: { Words("Run") { s.app.develop.run(workflow: w.id) } }) } }
                if !b.runs.isEmpty { Part("Runs"); ForEach(b.runs) { r in if let u = URL(string: r.address), u.scheme == "https" { Link(destination: u) { row(r) } } else { row(r) } } }
                if let id = b.hostId { Words("Look again") { s.app.develop.look(hostId: id) } }
            }
        }.onAppear { if b.hostId == nil, let h = hosts.first { s.app.develop.look(hostId: h.id) } }
    }
    private func row(_ r: UiCiRun) -> some View { Line(r.title, r.detail, left: { Image(systemName: r.state == "Passed" ? "checkmark.circle" : r.state == "Failed" ? "xmark.octagon" : "clock").foregroundStyle(r.state == "Passed" ? Hyle.added : r.state == "Failed" ? Hyle.taken : Hyle.mid).frame(width: 28) }, right: { Text(r.state).small(Hyle.text) }) }
}

struct AuditPane: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way; @State private var open: String?
    var body: some View {
        let c = s.checks.now
        Pane {
            Text([c.project, c.line].compactMap { $0 }.joined(separator: ", ")).small().padding(.top, 16)
            ForEach(c.checks) { x in
                VStack(alignment: .leading, spacing: 4) {
                    Line(x.title, open == x.id ? nil : [x.status, x.marked].compactMap { $0 }.joined(separator: ", "), action: { withAnimation(.easeOut(duration: 0.18)) { open = open == x.id ? nil : x.id } }, left: { Image(systemName: x.status == "Passed" ? "checkmark.circle" : x.status == "Failed" ? "xmark.octagon" : x.status == "Skipped" ? "minus.circle" : "circle").foregroundStyle(x.status == "Passed" ? Hyle.added : x.status == "Failed" ? Hyle.taken : Hyle.mid).frame(width: 28) })
                    if open == x.id {
                        Text(x.detail).body15(Hyle.mid)
                        Chips(all: [("PASSED", "Passed"), ("FAILED", "Failed"), ("SKIPPED", "Skip")], now: x.status == "Passed" ? "PASSED" : x.status == "Failed" ? "FAILED" : x.status == "Skipped" ? "SKIPPED" : "") { s.app.develop.mark(id: x.id, status: $0) }
                        Words("Ask the model") { s.app.develop.askCheck(id: x.id); way.go(.chat) }
                    }
                }
            }
        }
    }
}
