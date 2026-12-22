// SPDX-License-Identifier: GPL-3.0-or-later
// The capsule field: a full pill with its state in the round badge on the left. The colour seeps into
// the ground from the badge when the state changes, and the badge says it in shape as well.
import QtQuick 2.12

Column {
    id: field
    property string label
    property alias text: input.text
    property string hint
    property bool must: false
    property string wrong
    property bool secret: false
    property bool many: false
    property bool mono: false
    property alias hints: input.inputMethodHints
    property alias input: input
    readonly property bool bad: wrong !== ""
    readonly property bool good: !bad && !input.activeFocus && input.text !== "" && must
    readonly property color light: bad ? Hyle.danger : input.activeFocus ? Hyle.violet : good ? Hyle.success : must ? Hyle.violet : Hyle.off
    signal accepted()
    signal edited()
    width: parent ? parent.width : 0
    spacing: Hyle.dp(6)

    Say { visible: field.label !== ""; text: field.label; kind: "note"; x: Hyle.dp(4) }
    Rectangle {
        id: capsule
        width: field.width
        height: Math.max(Hyle.dp(48), field.many ? input.contentHeight + Hyle.dp(26) : 0)
        radius: Math.min(height / 2, Hyle.dp(24))
        color: Hyle.inset
        clip: true
        Rectangle {
            id: wash
            anchors.fill: parent; radius: parent.radius; color: field.light
            opacity: field.bad ? 0.22 : input.activeFocus ? 0.12 : 0
            Behavior on opacity { NumberAnimation { duration: 260; easing.type: Easing.OutCubic } }
            Behavior on color { ColorAnimation { duration: 260 } }
        }
        Item {
            id: badge
            width: Hyle.dp(24); height: width; x: Hyle.dp(12); y: Hyle.dp(12)
            Rectangle { anchors.centerIn: parent; width: field.bad || field.good ? parent.width : Hyle.dp(10); height: width; radius: width / 2; color: field.light
                visible: field.bad || field.good || !field.must || input.activeFocus
                Behavior on width { NumberAnimation { duration: 180; easing.type: Easing.OutBack } } }
            Say { visible: field.bad; anchors.centerIn: parent; text: "!"; kind: "label"; color: Hyle.on(Hyle.danger) }
            Icon { visible: field.good; anchors.centerIn: parent; glyph: "check"; size: Hyle.dp(16); color: Hyle.on(Hyle.success); weight: 2.6 }
            Say { visible: field.must && !field.bad && !field.good && !input.activeFocus; anchors.centerIn: parent; anchors.verticalCenterOffset: Hyle.dp(4); text: "*"; kind: "headline"; color: Hyle.violet }
        }
        TextEdit {
            id: input
            property bool sending: false
            anchors { left: badge.right; right: eye.visible ? eye.left : parent.right; leftMargin: Hyle.dp(10); rightMargin: Hyle.dp(16) }
            y: Hyle.dp(13)
            font { family: field.mono ? Hyle.mono : Hyle.face; pixelSize: Hyle.dp(16) }
            color: field.secret && !eye.open ? "transparent" : Hyle.high
            selectionColor: Hyle.violet; selectedTextColor: Hyle.on(Hyle.violet)
            selectByMouse: true
            clip: !field.many
            wrapMode: field.many ? TextEdit.Wrap : TextEdit.NoWrap
            inputMethodHints: field.secret ? Qt.ImhSensitiveData | Qt.ImhNoPredictiveText | Qt.ImhNoAutoUppercase : Qt.ImhNone
            activeFocusOnTab: true
            textFormat: TextEdit.PlainText
            Accessible.role: Accessible.EditableText
            Accessible.name: field.label || field.hint
            Accessible.passwordEdit: field.secret
            Keys.onPressed: {
                if (field.many) return
                if (event.key === Qt.Key_Return || event.key === Qt.Key_Enter) { event.accepted = true; field.accepted() }
                else if (event.key === Qt.Key_Tab || event.key === Qt.Key_Backtab) { event.accepted = true; nextItemInFocusChain(event.key === Qt.Key_Tab).forceActiveFocus(Qt.TabFocusReason) }
            }
            onTextChanged: field.edited()
            cursorDelegate: Rectangle { width: Hyle.dp(2); color: Hyle.violet; visible: input.cursorVisible }
            Say { visible: input.text === "" && field.hint !== ""; text: field.hint; color: Hyle.mid; width: input.width; elide: Text.ElideRight; wrapMode: Text.NoWrap; lineHeightMode: Text.ProportionalHeight; lineHeight: 1 }
            Say { visible: field.secret && !eye.open && input.text !== ""; text: Array(Math.min(24, input.text.length) + 1).join("•"); width: input.width; clip: true; wrapMode: Text.NoWrap }
        }
        MouseArea { anchors.fill: parent; enabled: !input.activeFocus; onClicked: { input.forceActiveFocus(); input.cursorPosition = input.length } }
        Pill {
            id: eye
            property bool open: false
            visible: field.secret && input.text !== ""
            anchors.right: parent.right
            tone: "text"; text: open ? qsTr("Hide") : qsTr("Show")
            onClicked: open = !open
        }
    }
    Say { visible: field.bad; text: field.wrong; kind: "small"; color: Hyle.danger; x: Hyle.dp(16); width: field.width - Hyle.dp(32) }
}
