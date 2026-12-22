// SPDX-License-Identifier: GPL-3.0-or-later
// The chat from above: every turn, and where it forks.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: room
    property var shell
    title: qsTr("Tree")
    line: t.title || ""
    back: true
    onWentBack: shell.go("chat")
    onOpenMap: shell.mapOpen = true
    Topic { id: tree; name: "tree"; active: room.visible }
    readonly property var t: tree.value || ({"rows": []})
    ListView {
        id: list
        anchors.fill: parent
        clip: true
        model: room.t.rows
        readonly property real step: Hyle.dp(22)
        delegate: Item {
            width: list.width; height: Hyle.dp(64)
            readonly property real at: room.edge + list.step * Math.min(modelData.deep, 7)
            // The lines that pass by here, one a branch; the row's own ends at its dot when nothing follows.
            Repeater { model: modelData.lanes || []; Rectangle { visible: modelData > 0; x: room.edge + list.step * index + Hyle.dp(8); width: Hyle.dp(2); y: modelData === 3 ? parent.height / 2 : 0; height: modelData === 1 ? parent.height : parent.height / 2; color: Hyle.outline } }
            Rectangle { x: parent.at; width: Hyle.dp(18); height: width; radius: width / 2; anchors.verticalCenter: parent.verticalCenter; color: modelData.here ? (modelData.who === "you" ? Hyle.high : Hyle.violet) : Hyle.inset; border { width: modelData.here ? 0 : Hyle.dp(2); color: Hyle.off } }
            Tap { anchors { fill: parent; leftMargin: Hyle.dp(12); rightMargin: Hyle.dp(12) } corner: Hyle.dp(16); says: (modelData.who === "you" ? qsTr("You: %1") : qsTr("Answer: %1")).arg(modelData.text); onClicked: { Core.call("tree.go", {"id": modelData.id}); room.shell.home() } }
            Column { anchors { left: parent.left; leftMargin: parent.at + Hyle.dp(32); right: parent.right; rightMargin: room.edge; verticalCenter: parent.verticalCenter }
                Say { width: parent.width; text: modelData.text; kind: "note"; color: modelData.here ? Hyle.high : Hyle.mid; maximumLineCount: 2; elide: Text.ElideRight }
                Say { visible: modelData.forks > 1; text: qsTr("%1 ways on from here").arg(modelData.forks); kind: "small"; color: Hyle.mid } }
        }
    }
    Empty { x: room.edge; width: parent.width - room.edge * 2; visible: tree.known && room.t.rows.length === 0; text: qsTr("A chat becomes a tree when you answer the same thing twice.") }
}
