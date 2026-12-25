// SPDX-License-Identifier: GPL-3.0-or-later
// Off a phone there is no Content Hub, so the file's path is typed. Used on a desktop and in tests.
import QtQuick 2.12
import "../hyle"

Sheet {
    id: ask
    property string kind: "any"
    signal picked(string path)
    signal wentAway()
    title: qsTr("Which file?")
    Component.onCompleted: { show(); path.input.forceActiveFocus() }
    onClosed: wentAway()
    Field { id: path; hint: "/home/you/notes.pdf"; mono: true; onAccepted: go.clicked() }
    Item { width: 1; height: Hyle.dp(8) }
    Pill { id: go; text: qsTr("Open"); enabled: path.text !== ""; onClicked: { ask.picked(path.text); ask.wentAway() } }
}
