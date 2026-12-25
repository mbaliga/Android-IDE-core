// SPDX-License-Identifier: GPL-3.0-or-later
// What the agent and the loops did, each kept as an open file.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Item {
    id: view
    property var shell
    property real edge
    Topic { id: topic; name: "records"; active: view.visible }
    readonly property var r: topic.value || ({"rows": []})
    Scroll {
        edge: view.edge
        Repeater { model: view.r.rows; LinkRow { title: modelData.title; note: modelData.line; value: modelData.when; onClicked: view.shell.open("rooms/RecordView.qml", {"record": modelData.id}) } }
        Empty { visible: topic.known && view.r.rows.length === 0; text: qsTr("Every job an agent or a loop does is written down here, step by step.") }
        Pill { text: qsTr("Open a record from a file"); tone: "text"; flush: true; onClicked: view.shell.pickFile("document", function (p) { Core.call("records.import", {"path": p}, function (x) { view.shell.open("rooms/RecordView.qml", {"record": x.id}) }) }) }
    }
}
