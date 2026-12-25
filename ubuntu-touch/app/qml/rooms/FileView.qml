// SPDX-License-Identifier: GPL-3.0-or-later
// A file in a project, to read and change.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: page
    property var shell
    property string project
    property string path
    property string revision
    property string saved
    property bool readOnly: false
    property string note
    readonly property bool changed: body_.text !== saved
    title: path.slice(path.lastIndexOf("/") + 1); line: note !== "" ? note : changed ? qsTr("Not saved") : path; back: true; map: false
    onWentBack: changed ? shell.ask(qsTr("Leave without saving?"), "", qsTr("Leave"), function () { body_.text = page.saved; page.keep(); page.shell.closeOver() }, true) : shell.closeOver()
    function read() { Core.call("project.open", {"id": project, "path": path}, function (r) { page.saved = r.text; page.revision = r.revision; page.readOnly = r.readOnly; page.note = r.note || ""; body_.text = r.text
        if (r.kept) { body_.selectAll(); body_.insert(0, r.kept.text); body_.remove(body_.selectionStart, body_.selectionEnd); body_.cursorPosition = 0; page.revision = r.kept.revision; page.shell.tell(qsTr("What you hadn't saved is here again")) } }, function (s) { page.note = s; page.readOnly = true }) }
    function save(over) { Core.call("project.save", {"id": project, "path": path, "text": body_.text, "revision": page.revision, "over": over === true}, function (r) { if (r.conflict) page.shell.ask(qsTr("This file changed since you opened it"), qsTr("Saving puts your words in place of what is there now."), qsTr("Save mine"), function () { page.save(true) }, true); else { page.saved = body_.text; page.revision = r.revision } }) }
    // The phone may close an app that was left, so what isn't saved yet is kept as it is typed.
    function keep() { later.stop(); if (!readOnly) Core.call("project.keep", {"id": project, "path": path, "revision": revision, "unsaved": changed, "text": changed ? body_.text : ""}) }
    readonly property bool here: Qt.application.state === Qt.ApplicationActive
    onHereChanged: if (!here && later.running) keep()
    Timer { id: later; interval: 800; onTriggered: page.keep() }
    Component.onCompleted: read()
    actions: [
        GlyphButton { visible: !page.readOnly; enabled: body_.canUndo; glyph: "undo"; says: qsTr("Undo"); onClicked: body_.undo() },
        GlyphButton { visible: !page.readOnly; enabled: body_.canRedo; glyph: "redo"; says: qsTr("Redo"); onClicked: body_.redo() },
        GlyphButton { visible: !page.readOnly; enabled: page.changed; glyph: "check"; tint: Hyle.violet; says: qsTr("Save"); onClicked: page.save() }
    ]
    Flickable {
        id: flick
        anchors.fill: parent; clip: true
        contentWidth: Math.max(width, body_.x + body_.implicitWidth + Hyle.dp(24)); contentHeight: body_.implicitHeight + Hyle.dp(80)
        boundsBehavior: Flickable.StopAtBounds
        function follow(r) { if (r.y < contentY) contentY = r.y; else if (r.y + r.height > contentY + height) contentY = r.y + r.height - height
            if (r.x + body_.x < contentX + Hyle.dp(40)) contentX = Math.max(0, r.x + body_.x - Hyle.dp(60)); else if (r.x + body_.x > contentX + width - Hyle.dp(16)) contentX = r.x + body_.x - width + Hyle.dp(16) }
        Text { id: numbers; x: Hyle.dp(8); width: Hyle.dp(34); horizontalAlignment: Text.AlignRight; color: Hyle.off; font: body_.font; textFormat: Text.PlainText
            text: { var n = body_.lineCount, s = []; for (var i = 1; i <= Math.min(n, 5000); i++) s.push(i); return s.join("\n") } }
        TextEdit {
            id: body_
            x: Hyle.dp(52)
            readOnly: page.readOnly; selectByMouse: true; textFormat: TextEdit.PlainText; wrapMode: TextEdit.NoWrap
            color: Hyle.high; selectionColor: Hyle.violet; selectedTextColor: Hyle.on(Hyle.violet)
            font { family: Hyle.mono; pixelSize: Hyle.dp(14) }
            inputMethodHints: Qt.ImhNoPredictiveText | Qt.ImhNoAutoUppercase
            tabStopDistance: Hyle.dp(28)
            onTextChanged: if (page.changed || later.running) later.restart()
            onCursorRectangleChanged: if (activeFocus) flick.follow(cursorRectangle)
            Keys.onPressed: if (event.key === Qt.Key_S && event.modifiers & Qt.ControlModifier) { event.accepted = true; page.save() } else if (event.key === Qt.Key_Tab) { event.accepted = true; insert(cursorPosition, "    ") }
            cursorDelegate: Rectangle { width: Hyle.dp(2); color: Hyle.violet; visible: body_.cursorVisible }
            Accessible.role: Accessible.EditableText; Accessible.name: page.path
        }
    }
}
