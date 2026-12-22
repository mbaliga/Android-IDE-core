// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: room
    property var shell
    property string filter: "all"
    title: qsTr("Chats")
    onOpenMap: shell.mapOpen = true
    actions: [
        GlyphButton { glyph: "search"; says: qsTr("Search everything"); onClicked: room.shell.open("rooms/SearchView.qml") },
        GlyphButton { glyph: "add"; says: qsTr("New chat"); onClicked: { Core.call("chat.new", {}); room.shell.home() } }
    ]
    Topic { id: chats; name: "chats"; args: ({"show": room.filter}); active: room.visible }
    readonly property var c: chats.value || ({"groups": [], "tidy": []})

    readonly property var filters: ["all", "kept", "archived"]
    WordTabs { id: tabs; width: parent.width; edge: room.edge; words: [qsTr("All"), qsTr("Kept"), qsTr("Put away")]; at: room.filters.indexOf(room.filter); onPicked: room.filter = room.filters[index] }
    Scroll {
        anchors { fill: undefined; top: tabs.bottom; topMargin: Hyle.dp(8); left: parent.left; right: parent.right; bottom: parent.bottom }
        edge: room.edge
        Panel {
            visible: (room.c.tidy || []).length > 0
            Say { width: parent.width; text: qsTr("Tidied, if you agree"); kind: "title" }
            Repeater {
                model: room.c.tidy || []
                Item {
                    width: parent.width; height: Math.max(Hyle.dp(52), tw.height + Hyle.dp(12))
                    Column { id: tw; anchors { left: parent.left; right: no.left; verticalCenter: parent.verticalCenter }
                        Say { width: parent.width; text: modelData.title; kind: "subtitle"; elide: Text.ElideRight; maximumLineCount: 1 }
                        Say { width: parent.width; text: modelData.line; kind: "small"; color: Hyle.mid } }
                    GlyphButton { id: no; anchors { right: parent.right; rightMargin: -Hyle.dp(10); verticalCenter: parent.verticalCenter } glyph: "close"; glyphSize: Hyle.dp(16); tint: Hyle.mid; says: qsTr("Leave %1 as it is").arg(modelData.title); onClicked: Core.call("chats.tidyRefuse", {"id": modelData.id}) }
                }
            }
            Pill { text: qsTr("Do it"); onClicked: Core.call("chats.tidyKeep", {}, function () { room.shell.tell(qsTr("Tidied"), qsTr("Undo"), function () { Core.call("chats.tidyUndo", {}) }) }) }
        }
        Row {
            visible: (room.c.reading || 0) > 0; spacing: Hyle.dp(10); height: visible ? Hyle.dp(44) : 0
            Living { width: Hyle.dp(20); anchors.verticalCenter: parent.verticalCenter }
            Say { text: qsTr("Reading %1").arg(room.c.reading); kind: "note"; color: Hyle.mid; anchors.verticalCenter: parent.verticalCenter }
            Pill { text: qsTr("Stop"); tone: "text"; flush: true; onClicked: Core.call("chats.tidyStop", {}) }
        }
        Repeater {
            model: room.c.groups || []
            Column {
                width: parent.width
                Heading { text: modelData.name }
                Repeater {
                    model: modelData.rows
                    LinkRow { title: modelData.title; note: modelData.line; value: modelData.when; mark: modelData.here ? Hyle.violet : "transparent"; onClicked: { Core.call("chat.open", {"id": modelData.id}); room.shell.home() } onHeld: { one.of = modelData; one.show() } }
                }
            }
        }
        Empty { visible: chats.known && (room.c.groups || []).length === 0; text: room.filter === "all" ? qsTr("What you talk about is kept here, on this phone.") : room.filter === "kept" ? qsTr("Bookmark a chat and it stays at the top.") : qsTr("Nothing is put away.") }
        Pill { visible: room.filter === "all" && (room.c.groups || []).length > 0 && !(room.c.reading > 0) && (room.c.tidy || []).length === 0; text: qsTr("Tidy up"); tone: "secondary"; onClicked: Core.call("chats.tidy", {}) }
    }
    Sheet {
        id: one
        property var of: ({})
        parent: room; title: of.title || ""
        MenuRow { glyph: "edit"; text: qsTr("Rename"); onClicked: { one.hide(); name.what = "title"; name.of = one.of; word.text = one.of.title; name.show(); word.input.forceActiveFocus() } }
        MenuRow { glyph: "filter"; text: qsTr("Put in a group"); note: one.of.group || ""; onClicked: { one.hide(); name.what = "group"; name.of = one.of; word.text = one.of.group || ""; name.show(); word.input.forceActiveFocus() } }
        MenuRow { glyph: "bookmark"; text: one.of.kept ? qsTr("Take the bookmark off") : qsTr("Bookmark"); onClicked: { one.hide(); Core.call("chats.keep", {"id": one.of.id, "on": !one.of.kept}) } }
        MenuRow { glyph: "down"; text: room.filter === "archived" ? qsTr("Bring it back") : qsTr("Put away"); onClicked: { one.hide(); Core.call("chats.archive", {"id": one.of.id, "on": room.filter !== "archived"}) } }
        MenuRow { glyph: "delete"; text: qsTr("Delete"); grave: true; onClicked: { one.hide(); room.shell.ask(qsTr("Delete this chat?"), qsTr("Every message and branch of it goes from this phone."), qsTr("Delete"), function () { Core.call("chats.delete", {"id": one.of.id}) }, true) } }
    }
    Sheet {
        id: name
        property string what
        property var of: ({})
        parent: room; title: what === "title" ? qsTr("Rename") : qsTr("Group"); keyboard: 0
        Field { id: word; hint: name.what === "title" ? qsTr("A name") : qsTr("Leave empty for none"); onAccepted: ok.clicked() }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { id: ok; text: qsTr("Save"); onClicked: { name.hide(); Core.call(name.what === "title" ? "chats.rename" : "chats.group", {"id": name.of.id, "name": word.text}) } }
    }
}
