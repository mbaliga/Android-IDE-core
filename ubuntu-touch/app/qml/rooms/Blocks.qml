// SPDX-License-Identifier: GPL-3.0-or-later
// An answer's words. The core has already read the Markdown and hands over plain blocks, whose text is
// Qt's own small rich text, made there from escaped words.
import QtQuick 2.12
import "../hyle"

Column {
    id: col
    property var blocks: []
    spacing: Hyle.dp(8)
    Repeater {
        model: col.blocks
        Loader {
            width: col.width
            property var b: modelData
            sourceComponent: b.k === "code" ? code : b.k === "table" ? table : b.k === "rule" ? rule : words
        }
    }
    Component {
        id: words
        Item {
            height: t.height
            Say { id: mark; visible: text !== ""; text: b.mark || ""; x: Hyle.dp(16) * (b.deep || 0); color: Hyle.mid; y: Hyle.dp(2) }
            Rectangle { visible: b.k === "quote"; width: Hyle.dp(8); height: width; radius: width / 2; y: Hyle.dp(8); color: Hyle.off }
            Say {
                id: t
                x: b.k === "item" ? Hyle.dp(16) * (b.deep || 0) + Math.max(Hyle.dp(18), mark.implicitWidth + Hyle.dp(8)) : b.k === "quote" ? Hyle.dp(18) : 0
                width: parent.width - x
                text: b.h; textFormat: Text.RichText
                kind: b.k === "head" ? (b.deep <= 1 ? "headline" : b.deep === 2 ? "room" : "title") : "body"
                color: b.k === "quote" ? Hyle.mid : Hyle.high
                onLinkActivated: Qt.openUrlExternally(link)
            }
        }
    }
    Component {
        id: code
        Rectangle {
            height: ct.height + Hyle.dp(44); radius: Hyle.dp(16); color: Hyle.raised
            Say { x: Hyle.dp(16); y: Hyle.dp(10); text: b.lang || qsTr("Code"); kind: "small"; color: Hyle.mid }
            GlyphButton { size: Hyle.dp(40); glyphSize: Hyle.dp(16); glyph: "copy"; tint: Hyle.mid; says: qsTr("Copy this code"); anchors.right: parent.right; onClicked: Phone.copy(b.text) }
            Flickable {
                y: Hyle.dp(34); x: Hyle.dp(16); width: parent.width - Hyle.dp(32); height: ct.height; clip: true
                contentWidth: ct.width; flickableDirection: Flickable.HorizontalFlick; boundsBehavior: Flickable.StopAtBounds
                Text { id: ct; text: b.text; textFormat: Text.PlainText; color: Hyle.high; font { family: Hyle.mono; pixelSize: Hyle.dp(14) } }
            }
        }
    }
    Component {
        id: table
        Flickable {
            height: grid.height; contentWidth: grid.width; clip: true; flickableDirection: Flickable.HorizontalFlick; boundsBehavior: Flickable.StopAtBounds
            Column {
                id: grid
                Repeater {
                    model: b.rows
                    Row {
                        property var cells: modelData
                        property bool heads: index === 0
                        Repeater { model: cells; Say { width: Math.max(Hyle.dp(96), Math.min(Hyle.dp(200), col.width / Math.max(1, cells.length))); text: modelData; textFormat: Text.RichText; kind: heads ? "subtitle" : "note"; rightPadding: Hyle.dp(12); topPadding: Hyle.dp(4); bottomPadding: Hyle.dp(4) } }
                    }
                }
            }
        }
    }
    Component { id: rule; Item { height: Hyle.dp(16) } }
}
