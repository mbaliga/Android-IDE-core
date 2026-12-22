// SPDX-License-Identifier: GPL-3.0-or-later
// A shell on this phone, or on a computer you named. Ubuntu Touch gives apps no terminal device, so it works line by line.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Item {
    id: view
    property var shell
    Topic { id: topic; name: "terminal"; active: view.visible; onSaid: view.put(piece.text) ; onValueChanged: if (value) { view.text = value.text; view.end() } }
    readonly property var t: topic.value || ({"places": []})
    property string text
    property var past: []
    property int back: 0
    function put(x) { text = (text + x).slice(-60000); end() }
    function end() { Qt.callLater(function () { flick.contentY = Math.max(0, flick.contentHeight - flick.height) }) }
    function run() { if (words.text === "" && !t.running) return; past = past.concat([words.text]).slice(-100); back = 0; Core.call("terminal.run", {"line": words.text}); words.text = "" }
    Row {
        id: places
        visible: (view.t.places || []).length > 1; x: Hyle.dp(12); height: visible ? Hyle.dp(48) : 0
        Repeater { model: view.t.places || []; ChoicePill { text: modelData.name; chosen: modelData.id === view.t.place; onClicked: Core.call("terminal.place", {"id": modelData.id}) } }
    }
    Flickable {
        id: flick
        anchors { top: places.bottom; left: parent.left; right: parent.right; bottom: keys.top; leftMargin: Hyle.dp(16); rightMargin: Hyle.dp(16) }
        clip: true; contentHeight: out.height; boundsBehavior: Flickable.StopAtBounds
        TextEdit { id: out; width: flick.width; text: view.text; readOnly: true; selectByMouse: true; wrapMode: TextEdit.WrapAnywhere; textFormat: TextEdit.PlainText; color: Hyle.high; selectionColor: Hyle.violet; font { family: Hyle.mono; pixelSize: Hyle.dp(14) } Accessible.role: Accessible.StaticText; Accessible.name: qsTr("What the terminal says") }
    }
    Flickable {
        id: keys
        anchors { left: parent.left; right: parent.right; bottom: foot.top }
        height: Hyle.dp(48); contentWidth: kr.width + Hyle.dp(24); flickableDirection: Flickable.HorizontalFlick; clip: true
        Row { id: kr; x: Hyle.dp(12)
            Repeater { model: ["Ctrl C", "↑", "↓", "/", "-", "|", "~", "*", ">", "$", "\"", "&&"]
                ChoicePill { text: modelData; onClicked: {
                    if (index === 0) Core.call("terminal.stop", {})
                    else if (index < 3) { view.back = Math.max(0, Math.min(view.past.length, view.back + (index === 1 ? 1 : -1))); words.text = view.back === 0 ? "" : view.past[view.past.length - view.back]; words.input.cursorPosition = words.text.length }
                    else words.input.insert(words.input.cursorPosition, modelData)
                } } }
            ChoicePill { text: qsTr("Clear"); onClicked: Core.call("terminal.clear", {}) } }
    }
    Item {
        id: foot
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: Hyle.dp(12) }
        height: Hyle.dp(56)
        Field { id: words; mono: true; width: parent.width - go.width - Hyle.dp(8); hint: view.t.running ? qsTr("Say something to it") : view.t.cwd || "$"; hints: Qt.ImhNoAutoUppercase | Qt.ImhNoPredictiveText; onAccepted: view.run() }
        GlyphButton { id: go; anchors.right: parent.right; glyph: view.t.running && words.text === "" ? "stop" : "send"; says: view.t.running && words.text === "" ? qsTr("Stop it") : qsTr("Run"); fill: Hyle.inset; onClicked: view.t.running && words.text === "" ? Core.call("terminal.stop", {}) : view.run() }
    }
}
