// SPDX-License-Identifier: GPL-3.0-or-later
// A run as it happens. The app keeps the screen on: Ubuntu Touch would pause it otherwise.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Item {
    id: view
    property var shell
    property var r: ({"steps": []})
    property real edge
    Scroll {
        edge: view.edge; spacing: Hyle.dp(12)
        Row { spacing: Hyle.dp(14); topPadding: Hyle.dp(8)
            Living { width: Hyle.dp(56); busy: view.r.phase === "running"; light: view.r.phase === "running" ? view.r.cloud ? Hyle.alien : Hyle.radium : Hyle.off }
            Column { anchors.verticalCenter: parent.verticalCenter; width: view.width - view.edge * 2 - Hyle.dp(70); Say { width: parent.width; text: view.r.ended || view.r.name || ""; kind: "title" } Say { width: parent.width; text: view.r.line || ""; kind: "note"; color: Hyle.mid } } }
        Panel { visible: !!view.r.question
            Say { width: parent.width; text: view.r.question ? view.r.question.line : ""; kind: "title" }
            Say { width: parent.width; visible: text !== ""; text: view.r.question ? view.r.question.detail || "" : ""; kind: "note" }
            Field { id: said; visible: !!view.r.question && view.r.question.words === true; many: true }
            Row { spacing: Hyle.dp(8); Pill { text: view.r.question ? view.r.question.yes : ""; onClicked: { Core.call("run.answer", {"yes": true, "text": said.text}); said.text = "" } } Pill { text: view.r.question ? view.r.question.no : ""; tone: "text"; onClicked: Core.call("run.answer", {"yes": false}) } } }
        Repeater { model: view.r.steps; Column { width: parent.width; spacing: Hyle.dp(2)
            Row { spacing: Hyle.dp(10); Living { visible: modelData.state === "running"; width: Hyle.dp(18); walls: false } Icon { visible: modelData.state !== "running"; glyph: modelData.state === "failed" ? "close" : "check"; size: Hyle.dp(18); color: modelData.state === "failed" ? Hyle.danger : Hyle.mid } Say { text: modelData.name; kind: "subtitle" } Say { text: modelData.by || ""; kind: "small"; color: Hyle.mid; anchors.verticalCenter: parent.verticalCenter } }
            Say { x: Hyle.dp(28); width: parent.width - x; visible: text !== ""; text: modelData.text; kind: "note"; color: Hyle.mid; property bool all: false; maximumLineCount: all ? 1000 : 6; elide: Text.ElideRight; MouseArea { anchors.fill: parent; onClicked: parent.all = !parent.all } } } }
        Panel { visible: !!view.r.result; Say { text: qsTr("What came out"); kind: "small"; color: Hyle.mid } Say { width: parent.width; text: view.r.result || "" } Row { spacing: Hyle.dp(8); Pill { text: qsTr("Copy"); tone: "secondary"; onClicked: Phone.copy(view.r.result) } Pill { text: qsTr("Talk about it"); tone: "text"; onClicked: { Core.call("chat.new", {"text": view.r.result}); view.shell.home() } } } }
        Pill { visible: view.r.phase === "running"; text: qsTr("Stop"); tone: "secondary"; glyph: "stop"; onClicked: Core.call("run.stop", {}) }
    }
}
