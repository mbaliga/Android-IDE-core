// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: room
    property var shell
    title: qsTr("To-do")
    onOpenMap: shell.mapOpen = true
    Topic { id: todo; name: "todo"; active: room.visible }
    readonly property var t: todo.value || ({"days": []})
    line: t.open > 0 ? qsTr("%n left", "", t.open) : ""
    Item {
        id: add
        x: room.edge; width: parent.width - room.edge * 2; height: Hyle.dp(60)
        Field { id: words; width: parent.width - go.width - Hyle.dp(8); hint: qsTr("Something to do"); onAccepted: go.clicked() }
        GlyphButton { id: go; anchors.right: parent.right; glyph: "add"; says: qsTr("Add it"); fill: words.text !== "" ? Hyle.violet : Hyle.inset; tint: words.text !== "" ? Hyle.on(Hyle.violet) : Hyle.off; onClicked: if (words.text.trim() !== "") { Core.call("todo.add", {"title": words.text.trim()}); words.text = "" } }
    }
    Scroll {
        anchors { fill: undefined; top: add.bottom; left: parent.left; right: parent.right; bottom: parent.bottom }
        edge: room.edge
        Repeater {
            model: room.t.days
            Column {
                width: parent.width
                Heading { text: modelData.name }
                Repeater {
                    model: modelData.rows
                    Item {
                        width: parent.width; height: Math.max(Hyle.dp(52), tw.height + Hyle.dp(16))
                        Tap { anchors.fill: parent; corner: Hyle.dp(16); says: modelData.title; onClicked: { one.of = modelData; title.text = modelData.title; one.show() } }
                        Rectangle { id: disc; width: Hyle.dp(24); height: width; radius: width / 2; anchors.verticalCenter: parent.verticalCenter; color: modelData.done ? Hyle.success : "transparent"; border { width: modelData.done ? 0 : Hyle.dp(2); color: Hyle.mid }
                            Icon { visible: modelData.done; anchors.centerIn: parent; glyph: "check"; size: Hyle.dp(16); weight: 2.6; color: Hyle.on(Hyle.success) }
                            Tap { anchors.centerIn: parent; width: Hyle.dp(48); height: width; says: modelData.done ? qsTr("%1 is done. Take the tick off").arg(modelData.title) : qsTr("Tick off %1").arg(modelData.title); onClicked: Core.call("todo.done", {"id": modelData.id}) } }
                        Column { id: tw; anchors { left: disc.right; leftMargin: Hyle.dp(14); right: when.left; rightMargin: Hyle.dp(8); verticalCenter: parent.verticalCenter }
                            Say { width: parent.width; text: modelData.title; color: modelData.done ? Hyle.mid : Hyle.high; font.strikeout: modelData.done }
                            Say { width: parent.width; visible: text !== ""; text: modelData.from ? qsTr("From %1").arg(modelData.from) : ""; kind: "small"; color: Hyle.mid } }
                        Say { id: when; anchors { right: parent.right; verticalCenter: parent.verticalCenter } text: modelData.when; kind: "note"; color: modelData.late ? Hyle.danger : Hyle.mid }
                    }
                }
            }
        }
        Empty { visible: todo.known && room.t.days.length === 0; text: qsTr("Write one down, or turn any message in a chat into one.") }
    }
    Sheet {
        id: one
        property var of: ({})
        parent: room; title: qsTr("To-do")
        Field { id: title; many: true; onAccepted: save.clicked() }
        Heading { text: qsTr("When") }
        Flow {
            width: parent.width; spacing: Hyle.dp(4)
            Repeater { model: [{"d": "", "n": qsTr("Any time")}, {"d": "0", "n": qsTr("Today")}, {"d": "1", "n": qsTr("Tomorrow")}, {"d": "7", "n": qsTr("Next week")}]
                ChoicePill { text: modelData.n; chosen: modelData.d === "" ? !one.of.due : modelData.n === one.of.when; onClicked: { Core.call("todo.due", {"id": one.of.id, "days": modelData.d}); one.hide() } } }
        }
        Item { width: 1; height: Hyle.dp(8) }
        Row { spacing: Hyle.dp(8)
            Pill { id: save; text: qsTr("Save"); onClicked: { one.hide(); if (title.text !== one.of.title) Core.call("todo.rename", {"id": one.of.id, "title": title.text}) } }
            Pill { text: qsTr("Delete"); tone: "danger"; onClicked: { one.hide(); Core.call("todo.delete", {"id": one.of.id}) } } }
    }
}
