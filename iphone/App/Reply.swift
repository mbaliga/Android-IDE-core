// SPDX-License-Identifier: GPL-3.0-or-later
import FonebrewCore
import SwiftUI

/// A reply laid out: headings, lists, code, changes and tables.
struct Reply: View {
    let blocks: [UiBlock]
    var body: some View { VStack(alignment: .leading, spacing: 12) { ForEach(blocks) { BlockView(block: $0) } }.frame(maxWidth: .infinity, alignment: .leading).textSelection(.enabled) }
}

func inline(_ text: String) -> AttributedString {
    var a = (try? AttributedString(markdown: text, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace))) ?? AttributedString(text)
    for run in a.runs {
        if run.inlinePresentationIntent?.contains(.code) == true { a[run.range].font = .code(15); a[run.range].backgroundColor = Hyle.surface }
        if run.link != nil { a[run.range].foregroundColor = Hyle.violetText; a[run.range].underlineStyle = .single }
    }
    return a
}

struct BlockView: View {
    let block: UiBlock
    var body: some View {
        switch block.kind {
        case UiBlock.Kind.heading: Text(inline(block.text)).font(.jakarta(block.level <= 1 ? 22 : block.level == 2 ? 19 : 17, .semibold, .title3)).foregroundStyle(Hyle.text).padding(.top, 6).accessibilityAddTraits(.isHeader)
        case UiBlock.Kind.bullet:
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Text(block.marker.isEmpty || "-*+".contains(block.marker) ? "•" : block.marker).font(.jakarta(16)).foregroundStyle(Hyle.mid).frame(minWidth: 16, alignment: .trailing)
                Text(inline(block.text)).body15()
            }.padding(.leading, CGFloat(block.level) * 18)
        case UiBlock.Kind.quote: Text(inline(block.text)).body15(Hyle.mid).padding(.leading, 16).overlay(alignment: .leading) { Rectangle().fill(Hyle.line).frame(width: 2) }
        case UiBlock.Kind.code: CodeCard(name: block.language, text: block.text)
        case UiBlock.Kind.diff: DiffCard(name: block.language.isEmpty || block.language == "diff" ? "Change" : block.language, lines: block.lines)
        case UiBlock.Kind.table:
            ScrollView(.horizontal, showsIndicators: false) {
                Grid(alignment: .topLeading, horizontalSpacing: 20, verticalSpacing: 10) {
                    ForEach(Array(block.cells.enumerated()), id: \.offset) { i, row in
                        GridRow { ForEach(Array(row.enumerated()), id: \.offset) { _, cell in Text(inline(cell)).font(.jakarta(14, i == 0 ? .semibold : .regular)).foregroundStyle(Hyle.text).frame(maxWidth: 260, alignment: .leading) } }
                        if i == 0 { Divider().overlay(Hyle.line) }
                    }
                }.padding(.vertical, 4)
            }
        case UiBlock.Kind.rule: Rectangle().fill(Hyle.line).frame(height: 1).padding(.vertical, 6)
        default: Text(inline(block.text)).body15()
        }
    }
}

struct CodeCard: View {
    let name: String; let text: String; @State private var copied = false
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack { Text(name.isEmpty ? "Code" : name).font(.jakarta(12, .medium, .caption)).foregroundStyle(Hyle.mid); Spacer()
                Button { UIPasteboard.general.string = text; Sounds.done(); copied = true; Task { try? await Task.sleep(for: .seconds(1.6)); copied = false } } label: { Text(copied ? "Copied" : "Copy").font(.jakarta(13, .medium, .caption)).foregroundStyle(Hyle.violetText).frame(minWidth: 44, minHeight: 40) }.plain()
            }.padding(.leading, 16).padding(.trailing, 12)
            ScrollView(.horizontal, showsIndicators: false) { Text(text).font(.code()).foregroundStyle(Hyle.text).lineSpacing(4).padding(.horizontal, 16).padding(.bottom, 16) }
        }.background(Hyle.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

struct DiffCard: View {
    let name: String; let lines: [UiDiffLine]
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(name).font(.jakarta(12, .medium, .caption)).foregroundStyle(Hyle.mid).padding(.horizontal, 16)
            ScrollView(.horizontal, showsIndicators: false) {
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(Array(lines.enumerated()), id: \.offset) { _, l in
                        HStack(alignment: .top, spacing: 10) { Text(l.sign).frame(width: 10); Text(l.text.isEmpty ? " " : l.text) }.font(.code()).foregroundStyle(l.sign == "+" ? Hyle.added : l.sign == "-" ? Hyle.taken : Hyle.mid)
                            .accessibilityElement().accessibilityLabel((l.sign == "+" ? "Added: " : l.sign == "-" ? "Removed: " : "") + l.text)
                    }
                }.padding(.horizontal, 16)
            }
        }.padding(.vertical, 14).background(Hyle.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}

/// A picture kept in the app's own folder.
struct KeptPicture: View {
    let path: String; var most: CGFloat = 280
    var body: some View {
        if let p = UIImage(contentsOfFile: path) { Image(uiImage: p).resizable().scaledToFit().frame(maxWidth: most, maxHeight: most * 1.3).clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous)).accessibilityLabel("Picture") }
        else { Text("That picture is gone").small() }
    }
}
