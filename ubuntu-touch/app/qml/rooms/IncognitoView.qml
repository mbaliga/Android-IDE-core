// SPDX-License-Identifier: GPL-3.0-or-later
// A chat that is written nowhere.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: page
    property var shell
    title: qsTr("Incognito"); back: true; map: false
    line: i.model ? qsTr("%1. Nothing of this is kept").arg(i.model) : qsTr("Nothing of this is kept")
    onWentBack: shell.closeOver()
    Component.onCompleted: { Core.call("incognito.open", {}); words.input.forceActiveFocus() }
    Component.onDestruction: Core.call("incognito.close", {})
    Topic { id: topic; name: "incognito" }
    readonly property var i: topic.value || ({"turns": []})
    actions: [ GlyphButton { glyph: "more"; says: qsTr("Choose who answers"); onClicked: who.show() } ]
    ListView {
        id: list
        anchors { top: parent.top; left: parent.left; right: parent.right; bottom: foot.top }
        clip: true; spacing: Hyle.dp(16)
        model: page.i.turns
        onContentHeightChanged: positionViewAtEnd()
        delegate: Item {
            width: list.width; height: said.height + (modelData.mine ? Hyle.dp(24) : 0)
            Rectangle { visible: modelData.mine; anchors.fill: said; anchors.margins: -Hyle.dp(12); anchors.leftMargin: -Hyle.dp(18); anchors.rightMargin: -Hyle.dp(18); radius: Hyle.dp(22); color: Hyle.inset }
            Say { id: said; y: modelData.mine ? Hyle.dp(12) : 0; text: modelData.text; width: Math.min(implicitWidth, list.width - (modelData.mine ? Hyle.dp(110) : page.edge * 2)); x: modelData.mine ? list.width - width - Hyle.dp(42) : page.edge }
        }
        footer: Item { width: list.width; height: live.visible ? live.height + Hyle.dp(16) : 0
            Say { id: live; visible: page.i.writing !== null && page.i.writing !== undefined || !!page.i.problem; x: page.edge; y: Hyle.dp(16); width: parent.width - page.edge * 2; text: page.i.problem || page.i.writing || qsTr("Reading"); color: page.i.problem ? Hyle.danger : Hyle.high } }
    }
    Item {
        id: foot
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: Hyle.dp(16) }
        height: Hyle.dp(56)
        Field { id: words; width: parent.width - go.width - Hyle.dp(8); hint: qsTr("Message"); onAccepted: go.clicked() }
        GlyphButton { id: go; anchors.right: parent.right; readonly property bool busy: page.i.writing !== null && page.i.writing !== undefined; glyph: busy ? "stop" : "send"; says: busy ? qsTr("Stop") : qsTr("Send"); fill: busy ? Hyle.high : words.text ? Hyle.violet : Hyle.inset; tint: busy ? Hyle.ink : words.text ? Hyle.on(Hyle.violet) : Hyle.off
            onClicked: if (busy) Core.call("incognito.stop", {}); else if (words.text.trim()) { Core.call("incognito.send", {"text": words.text}); words.text = "" } }
    }
    Sheet {
        id: who; parent: page; title: qsTr("Who answers")
        Topic { id: models; name: "models"; active: who.open }
        Repeater { model: models.value ? models.value.rows : []; MenuRow { text: modelData.name; note: modelData.cloud ? qsTr("%1 sees it as it answers").arg(modelData.note) : modelData.note; enabled: modelData.runs; chosen: page.i.modelId === modelData.id; onClicked: { who.hide(); Core.call("incognito.use", {"id": modelData.id}) } } }
    }
}
