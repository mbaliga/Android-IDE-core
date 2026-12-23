// SPDX-License-Identifier: GPL-3.0-or-later
import FonebrewCore
import SwiftUI
import UniformTypeIdentifiers

struct LoopsView: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    @State private var sheet: Chosen?; @State private var editing = false; @State private var file = false; @State private var look: Found?; @State private var share: Sent?; @State private var sign = false; @State private var templates = false; @State private var describe = false
    struct Chosen: Identifiable { let id: String; var timing = false }
    struct Found: Identifiable { let path: String; let it: UiImport; var id: String { path } }
    var body: some View {
        let l = s.loops.now
        VStack(spacing: 0) {
            Top("Loops")
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if let r = l.run { RunCard(r: r).padding(.vertical, 12) }
                    if l.loops.isEmpty { Empty1(title: "Steps a model goes through by itself", detail: "Start from one below, make one from a document, or describe what you do again and again.") }
                    ForEach(l.loops) { x in
                        HStack(spacing: 6) {
                            Button { Sounds.tap(); if x.running { return }; sheet = .init(id: x.id) } label: { VStack(alignment: .leading, spacing: 3) { Text(x.name).body15().lineLimit(1); Text(x.detail).small().lineLimit(2).multilineTextAlignment(.leading) }.frame(maxWidth: .infinity, minHeight: 64, alignment: .leading) }.plain()
                            Menu {
                                Button("Run", systemImage: "play") { sheet = .init(id: x.id) }
                                Button("Change the steps", systemImage: "pencil") { s.app.loops.edit(id: x.id); editing = true }
                                Button("Run by itself", systemImage: "clock") { sheet = .init(id: x.id, timing: true) }
                                Button("Copy", systemImage: "plus.square.on.square") { s.app.loops.duplicate(id: x.id) }
                                Button("Share", systemImage: "square.and.arrow.up") { s.app.loops.export(id: x.id, signed: false) { share = Sent(path: $0) } }
                                Button("Share, signed by you", systemImage: "signature") { s.app.loops.export(id: x.id, signed: true) { share = Sent(path: $0) } }
                                Button("Delete", systemImage: "trash", role: .destructive) { s.app.loops.delete(id: x.id) }
                            } label: { Image(systemName: "ellipsis").foregroundStyle(Hyle.mid).frame(width: 44, height: 44) }.says("More for \(x.name)")
                        }
                    }
                    Part("Make one")
                    Line("From a document", "Its procedures become loops", action: { way.sheet = .documents }, left: { icon("text.book.closed") }, right: { Chevron() })
                    Line("From your own words", "Say what you do, and a model draws the steps", action: { describe = true }, left: { icon("text.bubble") }, right: { Chevron() })
                    Line("From a ready one", nil, action: { templates = true }, left: { icon("square.grid.2x2") }, right: { Chevron() })
                    Line("Step by step", nil, action: { s.app.loops.drawNew(); editing = true }, left: { icon("list.number") }, right: { Chevron() })
                    Line("From a file", nil, action: { file = true }, left: { icon("tray.and.arrow.down") }, right: { Chevron() })
                    if l.hosts { HStack(spacing: 24) { Words("Send to Git") { s.app.loops.push() }; Words("Get from Git") { s.app.loops.pull() } }; if let y = l.syncing { Text(y).small() } }
                }.padding(.horizontal, 20).padding(.bottom, 40).frame(maxWidth: 760, alignment: .leading).frame(maxWidth: .infinity)
            }
        }
        .onAppear { if let u = way.incoming { way.incoming = nil; look = Found(path: u.path, it: s.app.loops.look(path: u.path)) } }
        .sheet(item: $sheet) { c in if c.timing { TimingPage(id: c.id) } else { RunPage(id: c.id) } }
        .sheet(isPresented: $editing, onDismiss: { s.app.loops.leaveEdit() }) { EditPage() }
        .sheet(isPresented: $templates) { Page("Ready ones") { ForEach(s.app.loops.templates) { t in Line(t.title, t.detail, action: { s.app.loops.fromTemplate(asset: t.id) { id in templates = false; DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { sheet = .init(id: id) } } }) } } }
        .sheet(isPresented: $describe) { DescribePage { id in describe = false; s.app.loops.edit(id: id); DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { editing = true } } }
        .sheet(item: $look) { ImportPage(path: $0.path, it: $0.it) }
        .sheet(item: $share) { ShareSheet(items: [URL(fileURLWithPath: $0.path)]).presentationDetents([.medium, .large]) }
        .fileImporter(isPresented: $file, allowedContentTypes: [.item]) { r in if let u = try? r.get(), let f = taken(u) { look = Found(path: f.path, it: s.app.loops.look(path: f.path)) } }
    }
    private func icon(_ n: String) -> some View { Image(systemName: n).foregroundStyle(Hyle.text).frame(width: 28) }
}

/// The loop at work, or the last one that was.
struct RunCard: View {
    let r: UiRun; @Environment(Shown.self) private var s; @State private var open: String?
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack { VStack(alignment: .leading, spacing: 3) { Text(r.name).font(.jakarta(20, .semibold, .title3)).foregroundStyle(Hyle.text); Text(r.running ? r.header : r.ended ?? r.header).small() }; Spacer(); if r.running { Words("Stop", color: Hyle.taken) { s.app.loops.stop() } } else { Words("Put away", color: Hyle.mid) { s.app.loops.clearRun() } } }
            if r.running, let u = r.used { GeometryReader { g in ZStack(alignment: .leading) { Capsule().fill(Hyle.raised); Capsule().fill(Hyle.violet).frame(width: max(6, g.size.width * u.doubleValue)) } }.frame(height: 6).accessibilityLabel("Used of its limit").accessibilityValue("\(Int(u.doubleValue * 100)) percent") }
            if let q = r.question { QuestionCard(q: q) { s.app.loops.answer(yes: $0) } }
            ForEach(r.steps) { x in
                Button { open = open == x.id ? nil : x.id } label: {
                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 8) { Text(x.name).body15(); Text(x.state).small(x.state == "Failed" ? Hyle.taken : Hyle.mid); Spacer() }
                        if !x.facts.isEmpty { Text(x.facts).small() }
                        if !x.text.isEmpty { Text(x.text).font(.jakarta(14)).foregroundStyle(Hyle.mid).lineLimit(open == x.id ? nil : 2).multilineTextAlignment(.leading) }
                    }.padding(.leading, CGFloat(x.depth) * 16)
                }.plain()
            }
            if let e = r.error { Text(e).small(Hyle.taken) }
            if !r.answer.isEmpty { Part("What came out"); Reply(blocks: r.answer) }
            ForEach(r.summary, id: \.self) { Text($0).small() }
        }
    }
}

struct QuestionCard: View {
    let q: UiRunQuestion; let answer: (Bool) -> Void
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(q.title).font(.jakarta(17, .semibold)).foregroundStyle(Hyle.text); Text(q.detail).body15(Hyle.mid)
            if let w = q.whole { ScrollView { Text(w).font(.code()).foregroundStyle(Hyle.text).textSelection(.enabled).frame(maxWidth: .infinity, alignment: .leading) }.frame(maxHeight: 180) }
            HStack(spacing: 10) { Capsule1(title: q.yes) { answer(true) }; Capsule1(title: q.no, kind: .quiet) { answer(false) } }
        }.padding(18).background(Hyle.surface, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
    }
}

/// What a loop needs and what it may do, before it starts.
struct RunPage: View {
    let id: String; @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    @State private var values: [String: String] = [:]; @State private var agreed = false; @State private var steps = ""; @State private var minutes = ""; @State private var limit = ""; @State private var none = false; @State private var judge = false; @State private var wrong: String?; @State private var trial: UiTrial?; @State private var limits = false
    var body: some View {
        if let x = s.app.loops.sheet(id: id, values: values) {
            Page(x.name) {
                ForEach(x.blanks) { b in Field(b.title.prefix(1).uppercased() + b.title.dropFirst(), text: Binding(get: { values[b.id] ?? "" }, set: { values[b.id] = $0 }), lines: 5).padding(.bottom, 10) }
                Text(x.headline).body15(Hyle.mid)
                ForEach(x.tools, id: \.self) { Text($0).body15().padding(.top, 6) }
                ForEach(x.hosts, id: \.self) { h in HStack(spacing: 8) { Image(systemName: "globe").foregroundStyle(Hyle.mid); Text(h).body15() }.padding(.top, 6) }
                ForEach(x.warnings, id: \.self) { w in Label(w, systemImage: "exclamationmark.triangle").font(.jakarta(14)).foregroundStyle(Hyle.taken).padding(.top, 8) }
                if let c = x.cloud {
                    HStack(spacing: 8) { WhereDot(cloud: true); Text("\(c) answers in the cloud").body15() }.padding(.top, 14)
                    Field("The most it may spend, in \(x.currency)", text: $limit, keyboard: .decimalPad, plain: true).padding(.top, 8)
                    Toggle1(title: "No limit", detail: x.priced ? nil : "A price isn't set for every model here, so the sum can't be watched", on: none) { none = $0 }
                }
                Words(limits ? "Fewer settings" : "Limits and checks", color: Hyle.mid) { limits.toggle() }.padding(.top, 6)
                if limits {
                    HStack(spacing: 10) { Field("Most steps", text: $steps, keyboard: .numberPad, plain: true); Field("Most minutes", text: $minutes, keyboard: .numberPad, plain: true) }
                    Toggle1(title: "Watch that it keeps to the point", info: "A model on this \(here) looks at each step and asks you when the loop seems to be going round or off.", on: judge) { judge = $0 }
                }
                if x.needsYes { Toggle1(title: "Yes, it may do that", on: agreed) { agreed = $0 }.padding(.top, 6) }
                if let wrong { Text(wrong).small(Hyle.taken).padding(.top, 8) }
                Capsule1(title: "Start") {
                    if let no = s.app.loops.start(id: id, values: values, agreed: agreed, steps: steps, minutes: minutes, limit: limit, noLimit: none, judge: judge) { wrong = no; Sounds.no() } else { dismiss() }
                }.disabled(x.blocked).opacity(x.blocked ? 0.5 : 1).padding(.top, 16)
                HStack { Spacer(); Words("Walk through it first") { s.app.loops.tryOut(id: id, values: values) { trial = $0 } }; Spacer() }
                if let t = trial { Part("What it would do"); Text(t.worst).body15(); if let e = t.ended { Text(e).small(Hyle.taken) }; ForEach(t.steps) { q in Line(q.title, q.detail, left: { Text("\((Int(q.id) ?? 0) + 1)").font(.jakarta(13, .semibold)).foregroundStyle(Hyle.mid).frame(width: 24) }) } }
            }.onAppear { limit = x.limit; none = x.noLimit; judge = x.judge }
        } else { Page("Loop") { Empty1(title: "This loop has no steps yet", detail: "Open it and add one.") } }
    }
}

struct TimingPage: View {
    let id: String; @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    @State private var every = ""; @State private var at = Calendar.current.date(bySettingHour: 8, minute: 0, second: 0, of: .now) ?? .now; @State private var values: [String: String] = [:]; @State private var limit = ""; @State private var wrong: String?
    var body: some View {
        Page("Run by itself") {
            Chips(all: s.app.loops.everyChoices.map { ($0.id, $0.title) }, now: every) { every = $0 }.padding(.vertical, 8)
            DatePicker("From", selection: $at, in: Date.now..., displayedComponents: every == "ONCE" || every == "WEEK" ? [.date, .hourAndMinute] : [.hourAndMinute]).font(.jakarta(16)).foregroundStyle(Hyle.text).padding(.vertical, 8)
            if let x = s.app.loops.sheet(id: id, values: values) {
                ForEach(x.blanks) { b in Field(b.title, text: Binding(get: { values[b.id] ?? "" }, set: { values[b.id] = $0 }), lines: 4).padding(.bottom, 10) }
                if x.cloud != nil { Field("The most a run may spend, in \(x.currency)", text: $limit, keyboard: .decimalPad, plain: true) }
            }
            Text("iOS decides when an app in the background may work, often at night while charging. Fonebrew also catches up as soon as you open it. A step that reaches anything else waits for your yes.").small().padding(.vertical, 12)
            if let t = s.app.loops.timing(id: id) { Text(t.line + ". " + t.state).small(Hyle.text) }
            if let wrong { Text(wrong).small(Hyle.taken) }
            Capsule1(title: "Keep this") {
                let p = Calendar.current.dateComponents([.hour, .minute], from: at), days = Calendar.current.dateComponents([.day], from: Calendar.current.startOfDay(for: .now), to: Calendar.current.startOfDay(for: at)).day ?? 0
                if let no = s.app.loops.setTiming(id: id, every: every, day: Int32(days), hour: Int32(p.hour ?? 8), minute: Int32(p.minute ?? 0), values: values, limit: limit) { wrong = no; Sounds.no() } else { dismiss() }
            }.disabled(every.isEmpty).padding(.top, 8)
            if s.app.loops.timing(id: id) != nil { HStack { Spacer(); Words("Don't run by itself", color: Hyle.taken) { s.app.loops.noTiming(id: id); dismiss() }; Spacer() } }
        }.onAppear { let t = s.app.loops.timing(id: id); every = t?.every ?? s.app.loops.everyChoices.first?.id ?? ""; limit = t?.limit ?? "" }
    }
}

struct EditPage: View {
    @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    @State private var name = ""; @State private var goal = ""; @State private var step: UiStep?
    var body: some View {
        let e = s.edit.now
        Page("Change the steps") {
            Field("Name", text: $name).onChange(of: name) { _, n in s.app.loops.rename(name: n) }
            Field("What it is for", text: $goal, lines: 5).padding(.top, 10).onChange(of: goal) { _, g in s.app.loops.setObjective(text: g) }
            Part("Steps")
            ForEach(e.steps) { x in
                VStack(alignment: .leading, spacing: 0) {
                    HStack(alignment: .top, spacing: 14) {
                        VStack(spacing: 0) { mark(x.kind); if x.kind != "end" { Rectangle().fill(Hyle.line).frame(width: 2).frame(maxHeight: .infinity) } }.frame(width: 24)
                        VStack(alignment: .leading, spacing: 3) {
                            Text(x.name).body15()
                            if x.kind == "step" { Text(x.told.isEmpty ? "No instructions yet" : x.told).small().lineLimit(2); Text(x.model).small() }
                            ForEach(x.ways.filter { x.ways.count > 1 || $0.back }) { w in HStack(spacing: 6) { Image(systemName: w.back ? "arrow.uturn.up" : "arrow.turn.down.right").font(.system(size: 11)); Text("\(w.label.isEmpty ? "Then" : w.label): \(w.toName)") }.font(.jakarta(13)).foregroundStyle(Hyle.mid) }
                            if x.kind != "end" { Words("Add a step here", color: Hyle.mid) { let id = s.app.loops.addAfter(id: x.id); step = s.edit.now.steps.first { $0.id == id } } }
                        }.padding(.bottom, 8)
                        Spacer(minLength: 0)
                        if x.kind == "step" { Button { Sounds.tap(); step = x } label: { Image(systemName: "pencil").foregroundStyle(Hyle.mid).frame(width: 44, height: 44) }.plain().says("Change \(x.name)") }
                    }
                }
            }
            if !e.loose.isEmpty { Part("Not joined to the rest"); ForEach(e.loose) { x in Line(x.name, x.told, action: { step = x }) } }
            HStack(spacing: 24) { if e.canUndo { Words("Undo", color: Hyle.mid) { s.app.loops.undo() } } }
            Capsule1(title: "Save") { _ = s.app.loops.save(); Sounds.done(); dismiss() }.padding(.top, 12)
        }.onAppear { name = e.name; goal = e.objective }
        .sheet(item: $step) { StepPage(x: $0) }
    }
    private func mark(_ kind: String) -> some View { Image(systemName: kind == "start" ? "play.circle" : kind == "end" ? "stop.circle" : kind == "choice" ? "arrow.triangle.branch" : kind == "tool" ? "wrench.adjustable" : "circle").font(.system(size: 16)).foregroundStyle(Hyle.violetText).frame(height: 24).accessibilityLabel(kind == "choice" ? "A choice" : kind == "tool" ? "A tool" : kind.capitalized) }
}

struct StepPage: View {
    let x: UiStep; @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    @State private var name = ""; @State private var told = ""; @State private var model = ""
    var body: some View {
        Page("A step") {
            Field("Name", text: $name); Field("What the model is told", text: $told, lines: 10).padding(.top, 10)
            Part("Its model"); Chips(all: [("", "Any model")] + s.voices.now.models.map { ($0.id, $0.cloud ? "\($0.name), cloud" : $0.name) }, now: model) { model = $0 }
            Capsule1(title: "Keep") { s.app.loops.setStep(id: x.id, name: name, told: told, modelId: model); dismiss() }.padding(.top, 16)
            HStack(spacing: 24) { Spacer(); Words("Move it up") { s.app.loops.moveUp(id: x.id); dismiss() }; Words("Take it out", color: Hyle.taken) { s.app.loops.removeStep(id: x.id); dismiss() }; Spacer() }
        }.onAppear { name = x.name; told = x.told; model = x.modelId ?? "" }
    }
}

struct ImportPage: View {
    let path: String; let it: UiImport; @Environment(Shown.self) private var s; @Environment(\.dismiss) private var dismiss
    var body: some View {
        Page(it.name.isEmpty ? "A loop" : it.name) {
            if let p = it.problem { Empty1(title: "This can't be brought in", detail: p) } else {
                Text(it.signedBy).body15(Hyle.mid)
                Part("What it can reach"); if it.reaches.isEmpty { Text("Nothing outside this \(here)").body15() }; ForEach(it.reaches, id: \.self) { Text($0).body15().padding(.vertical, 4) }
                Part("Its steps"); ForEach(Array(it.steps.enumerated()), id: \.offset) { i, t in Text("\(i + 1). \(t)").body15().padding(.vertical, 4) }
                Capsule1(title: "Bring it in") { s.app.loops.bringIn(path: path) { _ in dismiss() } }.padding(.top, 20)
            }
        }
    }
}

struct DescribePage: View {
    let done: (String) -> Void; @Environment(Shown.self) private var s; @State private var text = ""
    var body: some View {
        let d = s.documents.now
        Page("Say what you do") {
            if let m = d.model { HStack(spacing: 8) { WhereDot(cloud: m.cloud); Text("\(m.name) draws the steps").small() } } else { Text("This needs a model first.").small(Hyle.taken) }
            Field("Each morning I read the news about bridges, pick three stories and write two lines on each…", text: $text, lines: 12).padding(.top, 10)
            if let y = d.saying { Text(y).small().padding(.top, 8).lineLimit(4) }
            if let p = d.planProblem { Text(p).small(Hyle.taken).padding(.top, 8) }
            Capsule1(title: "Draw it", busy: d.saying != nil) { s.app.documents.describe(text: text) { done($0) } }.disabled(text.isEmpty || d.model == nil || d.saying != nil).padding(.top, 14)
        }
    }
}

/// Documents kept on this phone, and the loops made from them.
struct DocumentsPage: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way; @Environment(\.dismiss) private var dismiss
    @State private var file = false; @State private var paste = false; @State private var text = ""; @State private var wish = ""; @State private var made: Int32?
    var body: some View {
        let d = s.documents.now
        Page(d.openId == nil ? "Your documents" : d.title) {
            if d.openId == nil {
                Text("PDF, Word, web pages, text and photos of pages. The words are read and kept on this \(here).").body15(Hyle.mid)
                HStack(spacing: 24) { Words("Pick a file") { file = true }; Words("Paste text or an address") { paste.toggle() } }
                if paste { Field("Text, or a web address", text: $text, lines: 8); Words("Add it") { s.app.documents.addText(text: text) { s.app.documents.open(id: $0) }; text = ""; paste = false } }
                if let a = d.adding { HStack(spacing: 10) { ProgressView().controlSize(.small); Text(a).small() }.padding(.vertical, 8) }
                if let p = d.problem { Text(p).small(Hyle.taken).padding(.vertical, 8) }
                ForEach(d.all) { x in Line(x.title, x.detail, action: { s.app.documents.open(id: x.id) }, right: { Menu { Button("Delete", role: .destructive) { s.app.documents.remove(id: x.id) } } label: { Image(systemName: "ellipsis").foregroundStyle(Hyle.mid).frame(width: 44, height: 44) }.says("More for \(x.title)") }) }
            } else {
                Text(d.size).small()
                if let n = made { Empty1(title: n == 1 ? "One loop is made" : "\(n) loops are made"); Capsule1(title: "Go to the loops") { dismiss(); way.go(.loops) } } else {
                    if d.planned {
                        Part("Suggested loops"); ForEach(d.proposals) { p in pick(p) { s.app.documents.keep(id: p.id) } }
                        if let r = d.read { Text(r).small() }
                        Words("Start over", color: Hyle.mid) { s.app.documents.startOver() }
                    } else {
                        if !d.procedures.isEmpty { Part("Procedures it describes"); ForEach(d.procedures) { p in pick(p) { s.app.documents.pick(id: p.id) } } } else { Text("It has no numbered procedure, so a model has to suggest the steps.").body15(Hyle.mid).padding(.top, 12) }
                        Part("Or have a model suggest some")
                        Field("What you want done, or leave this empty", text: $wish, lines: 4)
                        if let m = d.model { HStack(spacing: 8) { WhereDot(cloud: m.cloud); Text(m.name).small(); Spacer(); if let y = d.saying { ProgressView().controlSize(.small); Text(y.suffix(24)).small().lineLimit(1); Words("Stop", color: Hyle.taken) { s.app.documents.stop() } } else { Words("Suggest") { s.app.documents.suggest(wish: wish) } } } } else { Text("This needs a model first.").small(Hyle.taken) }
                        if let p = d.planProblem { Text(p).small(Hyle.taken) }
                    }
                    let n = (d.planned ? d.proposals : d.procedures).filter { $0.picked }.count
                    if n > 0 { Capsule1(title: n == 1 ? "Make 1 loop" : "Make \(n) loops") { s.app.documents.make { made = $0.int32Value; Sounds.done() } }.padding(.top, 16) }
                    HStack { Spacer(); Words("Ask it something instead") { if let id = d.openId { s.app.chat.askAbout(documentId: id) }; dismiss(); way.go(.chat) }; Spacer() }
                }
                Words("All documents", color: Hyle.mid) { made = nil; s.app.documents.close() }
            }
        }
        .fileImporter(isPresented: $file, allowedContentTypes: [.item]) { r in if let u = try? r.get(), let f = taken(u) { s.app.documents.add(path: f.path, name: f.lastPathComponent) { s.app.documents.open(id: $0) } } }
        .onDisappear { s.app.documents.close() }
    }
    private func pick(_ p: UiProposal, _ f: @escaping () -> Void) -> some View {
        Line(p.name, [p.goal, p.detail].compactMap { $0 }.joined(separator: "\n"), action: f, left: { ZStack { Circle().strokeBorder(p.picked ? .clear : Hyle.mid, lineWidth: 2); if p.picked { Circle().fill(Hyle.violet); Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(Hyle.onViolet) } }.frame(width: 26, height: 26) }).accessibilityAddTraits(p.picked ? .isSelected : [])
    }
}
