// SPDX-License-Identifier: GPL-3.0-or-later
// One turn: yours in a capsule on the right, the model's as plain words on the page.
import QtQuick 2.12
import "../hyle"

Item {
    id: turn
    property var row: ({})
    property var shell
    property bool last: false
    property bool busy: false
    readonly property bool mine: row.who === "you"
    signal menu(var row)
    height: mine ? bubble.height : answer.height

    Item {
        id: bubble
        visible: turn.mine
        width: parent.width; height: visible ? box.height + (pics.visible ? pics.height + Hyle.dp(8) : 0) + (forks.visible ? forks.height : 0) : 0
        Flow {
            id: pics
            visible: (turn.row.files || []).length > 0
            layoutDirection: Qt.RightToLeft; spacing: Hyle.dp(8)
            anchors { right: parent.right; rightMargin: Hyle.dp(24) } width: parent.width - Hyle.dp(96)
            Repeater { model: turn.row.files || []; Image { width: Hyle.dp(120); height: width; fillMode: Image.PreserveAspectCrop; source: "file://" + modelData; sourceSize.width: Hyle.dp(240); asynchronous: true } }
        }
        Rectangle {
            id: box
            y: pics.visible ? pics.height + Hyle.dp(8) : 0
            anchors { right: parent.right; rightMargin: Hyle.dp(24) }
            width: Math.min(measure.implicitWidth + Hyle.dp(36), parent.width - Hyle.dp(84)); height: said.height + Hyle.dp(24)
            radius: Hyle.dp(22); color: Hyle.inset
            Rectangle { anchors { right: parent.right; bottom: parent.bottom } width: Hyle.dp(22); height: width; radius: Hyle.dp(6); color: parent.color }
            Say { id: measure; visible: false; text: turn.row.text || ""; wrapMode: Text.NoWrap }
            TextEdit { id: said; anchors { left: parent.left; right: parent.right; margins: Hyle.dp(18); verticalCenter: parent.verticalCenter } text: turn.row.text || ""; readOnly: true; selectByMouse: !Phone.lomiri; wrapMode: TextEdit.Wrap; textFormat: TextEdit.PlainText; color: Hyle.high; selectionColor: Hyle.violet; font { family: Hyle.face; pixelSize: Hyle.dp(16) } Accessible.role: Accessible.StaticText; Accessible.name: qsTr("You: %1").arg(text) }
        }
        GlyphButton { glyph: "more"; tint: Hyle.mid; says: qsTr("More for this message"); anchors { right: box.left; rightMargin: Hyle.dp(2); verticalCenter: box.verticalCenter } onClicked: turn.menu(turn.row) }
        Forks { id: forks; row: turn.row; anchors { right: parent.right; rightMargin: Hyle.dp(16); top: box.bottom } }
    }

    Column {
        id: answer
        visible: !turn.mine
        x: Hyle.dp(24); width: parent.width - Hyle.dp(48)
        spacing: Hyle.dp(6)
        Say { visible: text !== ""; text: turn.row.by || ""; kind: "small"; color: Hyle.mid }
        Blocks { width: parent.width; blocks: turn.row.blocks || [] }
        Repeater { model: turn.row.read || []; Say { width: answer.width; text: modelData; kind: "small"; color: Hyle.mid } }
        Row {
            x: -Hyle.dp(12)
            GlyphButton { size: Hyle.dp(44); glyphSize: Hyle.dp(19); tint: Hyle.mid; glyph: "copy"; says: qsTr("Copy the answer"); onClicked: { Phone.copy(turn.row.text); turn.shell.tell(qsTr("Copied")) } }
            GlyphButton { size: Hyle.dp(44); glyphSize: Hyle.dp(19); tint: Hyle.mid; glyph: "speak"; says: qsTr("Read it out"); visible: turn.row.canSpeak === true; onClicked: Core.call("voice.read", {"text": turn.row.text}) }
            GlyphButton { size: Hyle.dp(44); glyphSize: Hyle.dp(19); tint: Hyle.mid; glyph: "retry"; says: qsTr("Answer it again"); visible: turn.last && !turn.busy; onClicked: Core.call("chat.again", {"id": turn.row.id}) }
            GlyphButton { size: Hyle.dp(44); glyphSize: Hyle.dp(19); tint: turn.row.kept ? Hyle.high : Hyle.mid; glyph: "bookmark"; solid: turn.row.kept === true; says: turn.row.kept ? qsTr("Take the bookmark off") : qsTr("Bookmark"); onClicked: Core.call("chat.keep", {"id": turn.row.id}) }
            GlyphButton { size: Hyle.dp(44); glyphSize: Hyle.dp(19); tint: Hyle.mid; glyph: "more"; says: qsTr("More for this answer"); onClicked: turn.menu(turn.row) }
            Forks { row: turn.row; anchors.verticalCenter: parent.verticalCenter }
        }
    }
}
