// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Item {
    id: pill
    property string text
    property bool chosen: false
    signal clicked()
    implicitWidth: word.implicitWidth + Hyle.dp(32)
    implicitHeight: Hyle.dp(44)
    Rectangle { anchors { fill: parent; topMargin: Hyle.dp(2); bottomMargin: Hyle.dp(2) } radius: height / 2; color: pill.chosen ? Hyle.inset : "transparent" }
    Say { id: word; anchors.centerIn: parent; text: pill.text; kind: "label"; wrapMode: Text.NoWrap; color: !pill.enabled ? Hyle.off : pill.chosen ? Hyle.high : Hyle.mid }
    Tap { anchors.fill: parent; says: pill.text; Accessible.role: Accessible.RadioButton; Accessible.checked: pill.chosen; onClicked: pill.clicked() }
}
