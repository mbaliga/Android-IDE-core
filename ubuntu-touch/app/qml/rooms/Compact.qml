// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: page
    property var shell
    title: qsTr("Make it shorter"); back: true; map: false
    onWentBack: shell.closeOver()
    Topic { id: topic; name: "compact" }
    readonly property var c: topic.value || ({})
    Scroll {
        edge: page.edge; spacing: Hyle.dp(16)
        Say { width: parent.width; text: c_(page.c.line); kind: "note"; color: Hyle.mid; function c_(x) { return x || "" } }
        Bar { part: (page.c.percent || 0) / 100; light: Hyle.violet }
        Say { width: parent.width; text: qsTr("The older part of this chat is boiled down to what matters. The full chat stays in its own branch, and messages you marked to keep are kept word for word.") }
        Say { visible: !!page.c.result; width: parent.width; text: page.c.result || ""; kind: "note" }
        Row { visible: page.c.busy === true; spacing: Hyle.dp(10); Living { width: Hyle.dp(24) } Say { text: qsTr("Boiling it down"); kind: "note"; color: Hyle.mid } }
        Pill { visible: !page.c.busy; text: page.c.result ? qsTr("Back to the chat") : qsTr("Shorten it"); onClicked: if (page.c.result) { page.shell.closeOver(); page.shell.home() } else Core.call("chat.compact", {}) }
    }
}
