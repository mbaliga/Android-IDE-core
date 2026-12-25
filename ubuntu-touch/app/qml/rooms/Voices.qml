// SPDX-License-Identifier: GPL-3.0-or-later
// The council's voices: names and what each is asked to do.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: page
    property var shell
    title: qsTr("The voices"); back: true; map: false
    onWentBack: shell.closeOver()
    Topic { id: topic; name: "voices" }
    readonly property var v: topic.value || ({"rows": []})
    Scroll {
        edge: page.edge
        Repeater {
            model: page.v.rows
            Item {
                width: parent.width; height: Math.max(Hyle.dp(60), vw.height + Hyle.dp(16))
                Tap { anchors { fill: parent; rightMargin: Hyle.dp(52) } corner: Hyle.dp(16); says: qsTr("Change %1").arg(modelData.name); onClicked: page.change(modelData) }
                Column { id: vw; anchors { left: parent.left; right: sw.left; rightMargin: Hyle.dp(8); verticalCenter: parent.verticalCenter }
                    Say { width: parent.width; text: modelData.name } Say { width: parent.width; text: modelData.instructions; kind: "small"; color: Hyle.mid; maximumLineCount: 2; elide: Text.ElideRight } }
                Toggle { id: sw; anchors { right: parent.right; verticalCenter: parent.verticalCenter } on: modelData.on; says: modelData.name; onTurned: Core.call("voices.put", {"id": modelData.id, "on": on}) }
            }
        }
        Pill { text: qsTr("Add a voice"); glyph: "add"; tone: "secondary"; onClicked: page.change({"id": "", "name": "", "instructions": ""}) }
    }
    function change(v) { one.of = v; name.text = v.name; does.text = v.instructions; one.show() }
    Sheet {
        id: one; property var of: ({}); parent: page; title: of.id ? qsTr("Change this voice") : qsTr("A new voice")
        Field { id: name; label: qsTr("Name"); must: true }
        Field { id: does; label: qsTr("What it looks for"); many: true; must: true }
        Item { width: 1; height: Hyle.dp(8) }
        Row { spacing: Hyle.dp(8)
            Pill { text: qsTr("Save"); enabled: name.text.trim() !== "" && does.text.trim() !== ""; onClicked: { one.hide(); Core.call("voices.put", {"id": one.of.id, "name": name.text, "instructions": does.text}) } }
            Pill { visible: !!one.of.id; text: qsTr("Delete"); tone: "danger"; onClicked: { one.hide(); Core.call("voices.remove", {"id": one.of.id}) } } }
    }
}
