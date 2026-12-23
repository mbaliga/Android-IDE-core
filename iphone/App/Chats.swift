// SPDX-License-Identifier: GPL-3.0-or-later
import FonebrewCore
import SwiftUI

struct ChatsView: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way
    @State private var naming: UiChat?; @State private var name = ""; @State private var project = false; @State private var share: Sent?
    var body: some View {
        let c = s.chats.now
        VStack(spacing: 0) {
            Top("Conversations")
            HStack(spacing: 0) {
                Tabs(names: ["All", "Starred", "Projects", "Images"] + (c.hasArchived ? ["Archived"] : []), now: c.tab) { s.app.chats.show(tab: $0) }
                Menu { ForEach(s.app.chats.sorts) { o in Button { s.app.chats.sortBy(id: o.id) } label: { if c.sort == o.id { Label(o.title, systemImage: "checkmark") } else { Text(o.title) } } } } label: { Image(systemName: "arrow.up.arrow.down").font(.system(size: 15, weight: .medium)).foregroundStyle(Hyle.mid).frame(width: 48, height: 44) }.says("Order")
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if !c.tags.isEmpty && c.tab == "All" { Chips(all: c.tags.map { ($0, $0) }, now: c.tag ?? "") { s.app.chats.onlyTag(tag: $0) }.padding(.top, 14) }
                    if !c.tidy.isEmpty {
                        Part("Suggested here on this \(here)")
                        ForEach(c.tidy) { t in VStack(alignment: .leading, spacing: 0) { Text(t.title).body15(); Text(t.suggestion).small(); HStack(spacing: 24) { Words("Take it") { s.app.chats.takeSuggestion(id: t.id) }; Words("No", color: Hyle.mid) { s.app.chats.dropSuggestion(id: t.id) } } }.padding(.top, 6) }
                        if c.tidy.count > 1 { Words("Take them all") { s.app.chats.takeAll() } }
                    }
                    if let e = c.empty { Empty1(title: e) }
                    ForEach(c.groups, id: \.name) { g in if !g.name.isEmpty { Part(g.name) }; ForEach(g.chats) { row($0) } }
                    if c.tab == "Images" { LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 12)], spacing: 12) { ForEach(c.pictures) { p in KeptPicture(path: p.path, most: 220) } }.padding(.top, 16) }
                }.padding(.horizontal, 24).padding(.bottom, 24).frame(maxWidth: 760, alignment: .leading).frame(maxWidth: .infinity, alignment: .leading)
            }
            HStack(spacing: 12) {
                Button { way.go(.search) } label: { HStack(spacing: 10) { Image(systemName: "magnifyingglass"); Text("Search"); Spacer() }.font(.jakarta(16)).foregroundStyle(Hyle.mid).padding(.horizontal, 22).frame(height: 56).background(Hyle.surface, in: Capsule()) }.plain()
                Button { s.app.chat.startNewChat(); way.go(.chat) } label: { Image(systemName: "plus").font(.system(size: 20, weight: .semibold)).foregroundStyle(Hyle.onViolet).frame(width: 56, height: 56).background(Hyle.violet, in: Circle()) }.plain().says("New chat")
            }.padding(.horizontal, 16).padding(.bottom, 8).frame(maxWidth: 784)
        }
        .modifier(Swipes(left: nil, right: .chat))
        .alert(project ? "Project" : "Name", isPresented: Binding(get: { naming != nil }, set: { if !$0 { naming = nil } })) {
            TextField(project ? "Name of the project, or empty for none" : "Name", text: $name)
            Button("Save") { if let n = naming { if project { s.app.chats.putInProject(id: n.id, project: name) } else { s.app.chats.rename(id: n.id, name: name) } } }; Button("Cancel", role: .cancel) {}
        }
        .sheet(item: $share) { ShareSheet(items: [URL(fileURLWithPath: $0.path)]).presentationDetents([.medium, .large]) }
    }
    private func row(_ x: UiChat) -> some View {
        Button { Sounds.tap(); s.app.chat.open(rootId: x.id); way.go(.chat) } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 3) { Text(x.title).font(.jakarta(16, x.open ? .semibold : .regular)).foregroundStyle(Hyle.text).lineLimit(1); Text(x.detail).small().lineLimit(1) }
                Spacer(); if x.starred { Image(systemName: "star.fill").font(.system(size: 13)).foregroundStyle(Hyle.violetText).accessibilityLabel("Starred") }
            }.frame(minHeight: 64)
        }.plain().contextMenu {
            Button(x.starred ? "Take the star off" : "Star", systemImage: "star") { s.app.chats.star(id: x.id) }
            Button("Rename", systemImage: "pencil") { project = false; name = x.title; naming = x }
            Button("Put in a project", systemImage: "folder") { project = true; name = x.project ?? ""; naming = x }
            Button("Make a document of it", systemImage: "doc.text") { s.app.chats.asDocument(id: x.id) { s.app.documents.open(id: $0); way.sheet = .documents } }
            Button("What ran in it", systemImage: "list.bullet.rectangle") { s.app.chats.record(id: x.id) { _ in way.sheet = .runs } }
            Button(x.archived ? "Take out of the archive" : "Archive", systemImage: "archivebox") { s.app.chats.archive(id: x.id) }
        }
    }
}

struct TreeView: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way; @State private var share = false
    var body: some View {
        let t = s.tree.now
        VStack(spacing: 0) {
            Top("Tree", line: s.chat.now.turns.isEmpty ? nil : s.chat.now.title)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if t.rows.isEmpty { Empty1(title: "Nothing to show yet", detail: "Each time you try an answer again or go another way, the chat branches, and every branch stays here.") }
                    ForEach(t.rows) { r in
                        Button { Sounds.tap(); s.app.tree.open(id: r.id); way.go(.chat) } label: {
                            HStack(alignment: .top, spacing: 12) {
                                VStack(spacing: 0) { Circle().fill(r.here ? Hyle.violet : .clear).overlay(Circle().strokeBorder(r.here ? Hyle.violet : Hyle.mid, lineWidth: 2)).frame(width: 12, height: 12).padding(.top, 6); if !r.last { Rectangle().fill(r.here ? Hyle.violet.opacity(0.5) : Hyle.line).frame(width: 2).frame(maxHeight: .infinity) } }
                                VStack(alignment: .leading, spacing: 2) { HStack(spacing: 6) { Text(r.who).font(.jakarta(13, .semibold)).foregroundStyle(r.here ? Hyle.violetText : Hyle.mid); if r.branches > 1 { Text("goes \(r.branches) ways").small() } }; Text(r.text).font(.jakarta(15)).foregroundStyle(r.here ? Hyle.text : Hyle.mid).lineLimit(2).multilineTextAlignment(.leading) }.padding(.bottom, 16)
                                Spacer(minLength: 0)
                            }.padding(.leading, CGFloat(min(r.forks, 8)) * 18)
                        }.plain().accessibilityElement(children: .combine).accessibilityValue(r.here ? "On the way you see" : "On another branch")
                            .contextMenu { if r.branches > 1 { Button("Compare the ways from here", systemImage: "rectangle.split.2x1") { s.app.tree.compare(id: r.id) } } }
                    }
                    if t.family.count > 1 { Part("Chats that grew from each other"); ForEach(t.family) { f in Line(f.title, f.detail, action: { s.app.tree.openChat(rootId: f.id); way.go(.chat) }).padding(.leading, CGFloat(f.depth) * 18) } }
                    if !t.rows.isEmpty {
                        HStack(spacing: 24) { ShareLink(item: s.app.tree.handOff()) { Text("Hand this chat over").font(.jakarta(15, .medium)).foregroundStyle(Hyle.violetText).frame(minHeight: 44) }; if t.canBackUp { Words("Save to Git") { s.app.tree.backUp() } } }.padding(.top, 12)
                        if let n = t.note { Text(n).small() }
                    }
                }.padding(.horizontal, 24).padding(.vertical, 16).frame(maxWidth: 760, alignment: .leading).frame(maxWidth: .infinity, alignment: .leading)
            }
        }.sheet(isPresented: Binding(get: { !t.compare.isEmpty }, set: { if !$0 { s.app.tree.endCompare() } })) {
            Page("The ways it went") { ForEach(s.tree.now.compare) { w in VStack(alignment: .leading, spacing: 4) { HStack { Text(w.detail).small(); if w.active { Text("The one you see").small(Hyle.violetText) } }; Text(w.preview).body15().lineLimit(10); HStack(spacing: 24) { Words("Go there") { s.app.tree.open(id: w.id); s.app.tree.endCompare(); way.go(.chat) }; Words("Sum it up") { s.app.tree.sumUp(leafId: w.id) } } }.padding(.vertical, 12) } }.presentationDetents([.medium, .large])
        }
    }
}

struct SearchView: View {
    @Environment(Shown.self) private var s; @Environment(Way.self) private var way; @State private var text = ""; @FocusState private var focus: Bool
    var body: some View {
        let x = s.search.now
        VStack(spacing: 0) {
            Top("Search")
            HStack(spacing: 10) {
                Image(systemName: "magnifyingglass").foregroundStyle(Hyle.mid)
                TextField("", text: $text, prompt: Text("Chats, loops and to-dos").foregroundStyle(Hyle.mid)).font(.jakarta(16)).foregroundStyle(Hyle.text).focused($focus).autocorrectionDisabled().submitLabel(.search).onChange(of: text) { _, t in s.app.search.type(text: t) }.accessibilityIdentifier("search")
                if !text.isEmpty { Button { text = "" } label: { Image(systemName: "xmark.circle.fill").foregroundStyle(Hyle.mid).frame(width: 44, height: 44) }.plain().says("Clear") }
            }.padding(.leading, 20).padding(.trailing, 6).frame(height: 56).background(Hyle.surface, in: Capsule()).padding(.horizontal, 16)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    if x.canAsk && x.answer == nil { Button { s.app.search.ask() } label: { HStack(spacing: 10) { WhereDot(cloud: x.askCloud); Text("Ask \(x.askWith ?? "the model") about this").font(.jakarta(16, .medium)).foregroundStyle(Hyle.violetText); Spacer() }.frame(minHeight: 56) }.plain() }
                    if let a = x.answer {
                        Reply(blocks: a.blocks).padding(.top, 12); if a.busy { ProgressView().padding(.vertical, 12) }; if let p = a.problem { Text(p).body15(Hyle.mid).padding(.vertical, 12) }
                        if !a.sources.isEmpty { Part("From") ; ForEach(Array(a.sources.enumerated()), id: \.offset) { _, h in Line(h.title, h.snippet, action: { open(h) }, left: { Text(h.detail).font(.jakarta(13, .semibold)).foregroundStyle(Hyle.mid).frame(width: 24) }) } }
                        Words("Back to the list") { s.app.search.leaveAnswer() }
                    } else {
                        ForEach(Array(x.hits.enumerated()), id: \.offset) { _, h in Button { Sounds.tap(); open(h) } label: { VStack(alignment: .leading, spacing: 4) { Text(h.title).body15().lineLimit(1); if !h.snippet.isEmpty { Text(h.snippet).font(.jakarta(14)).foregroundStyle(Hyle.mid).lineLimit(2).multilineTextAlignment(.leading) }; Text(h.detail).small() }.frame(maxWidth: .infinity, alignment: .leading).padding(.vertical, 12) }.plain() }
                        if x.none { Empty1(title: "Nothing here has those words") }
                    }
                }.padding(.horizontal, 24).padding(.vertical, 12).frame(maxWidth: 760, alignment: .leading).frame(maxWidth: .infinity, alignment: .leading)
            }.scrollDismissesKeyboard(.interactively)
        }.onAppear { text = x.words; if text.isEmpty { focus = true } }
    }
    private func open(_ h: UiHit) {
        switch h.kind { case "loop": way.go(.loops); case "task": way.go(.todo); case "document": s.app.documents.open(id: h.id); way.sheet = .documents; default: s.app.chat.open(rootId: h.id); way.go(.chat) }
    }
}

struct TodoView: View {
    @Environment(Shown.self) private var s; @State private var new = ""; @State private var naming: UiTask?; @State private var name = ""
    var body: some View {
        let t = s.todo.now
        VStack(spacing: 0) {
            Top("Product", line: t.open.isEmpty ? nil : "\(t.open.count) to do")
            List {
                ForEach(t.open) { row($0) }.onMove { from, to in if let i = from.first { s.app.todo.move(id: t.open[i].id, toIndex: Int32(to > i ? to - 1 : to)) } }.listRowBackground(Color.clear).listRowSeparator(.hidden)
                if t.open.isEmpty { Empty1(title: "Nothing to do", detail: "Write something below, or send a message here from a chat.").listRowBackground(Color.clear).listRowSeparator(.hidden) }
                if !t.done.isEmpty { Section { ForEach(t.done) { row($0) }.listRowBackground(Color.clear).listRowSeparator(.hidden) } header: { Text("Done").font(.jakarta(13, .semibold)).foregroundStyle(Hyle.mid) } }
            }.listStyle(.plain).scrollContentBackground(.hidden).scrollDismissesKeyboard(.interactively)
            HStack(spacing: 6) {
                TextField("", text: $new, prompt: Text("Something to do").foregroundStyle(Hyle.mid)).font(.jakarta(16)).foregroundStyle(Hyle.text).padding(.leading, 20).onSubmit(add).submitLabel(.done).accessibilityIdentifier("todo")
                Button(action: add) { Image(systemName: "plus").font(.system(size: 18, weight: .semibold)).foregroundStyle(Hyle.ground).frame(width: 44, height: 44).background(Hyle.text, in: Circle()) }.plain().says("Add")
            }.padding(6).background(Hyle.surface, in: Capsule()).padding(.horizontal, 12).padding(.bottom, 8).frame(maxWidth: 784)
        }.alert("What is it?", isPresented: Binding(get: { naming != nil }, set: { if !$0 { naming = nil } })) { TextField("Something to do", text: $name); Button("Save") { if let n = naming { s.app.todo.rename(id: n.id, title: name) } }; Button("Cancel", role: .cancel) {} }
    }
    private func add() { guard !new.isEmpty else { return }; Sounds.tap(); s.app.todo.add(title: new); new = "" }
    private func row(_ x: UiTask) -> some View {
        HStack(spacing: 14) {
            Button { Sounds.toggle(!x.done); s.app.todo.toggle(id: x.id) } label: { ZStack { Circle().strokeBorder(x.done ? .clear : Hyle.mid, lineWidth: 2); if x.done { Circle().fill(Hyle.good); Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(.white) } }.frame(width: 26, height: 26).frame(width: 44, height: 44) }.plain().says(x.done ? "Not done after all" : "Done: \(x.title)")
            VStack(alignment: .leading, spacing: 2) { Text(x.title).body15(x.done ? Hyle.mid : Hyle.text).strikethrough(x.done); if let d = x.due { Text(x.late ? "\(d), late" : d).small(x.late ? Hyle.taken : Hyle.mid) }; if x.fromChat { Text("From a chat").small() } }
            Spacer(minLength: 0)
        }.contextMenu { Button("Rename", systemImage: "pencil") { name = x.title; naming = x }; Button("Due today") { s.app.todo.due(id: x.id, days: 0) }; Button("Due tomorrow") { s.app.todo.due(id: x.id, days: 1) }; Button("Due in a week") { s.app.todo.due(id: x.id, days: 7) }; if x.due != nil { Button("No date") { s.app.todo.due(id: x.id, days: -1) } }; Button("Delete", systemImage: "trash", role: .destructive) { s.app.todo.delete(id: x.id) } }
        .swipeActions { Button("Delete", role: .destructive) { s.app.todo.delete(id: x.id) } }
    }
}
