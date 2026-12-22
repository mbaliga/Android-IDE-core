// SPDX-License-Identifier: GPL-3.0-or-later
// A place to press: the finger's answer, keyboard focus and the spoken name in one.
import QtQuick 2.12

MouseArea {
    id: tap
    property string says
    property bool ring: true
    property real corner: height / 2
    property color wash: Hyle.high
    activeFocusOnTab: enabled
    Accessible.role: Accessible.Button
    Accessible.name: says
    Accessible.onPressAction: tap.clicked(null)
    Keys.onReturnPressed: tap.clicked(null)
    Keys.onSpacePressed: tap.clicked(null)
    Rectangle {
        anchors.fill: parent
        radius: tap.corner
        color: tap.wash
        opacity: tap.pressed ? 0.09 : 0
        Behavior on opacity { NumberAnimation { duration: 90 } }
    }
    Rectangle {
        anchors.fill: parent
        radius: tap.corner
        color: "transparent"
        border { width: Hyle.dp(2); color: Hyle.high }
        visible: tap.ring && tap.activeFocus && tap.focusReason === Qt.TabFocusReason
    }
    property int focusReason: Qt.OtherFocusReason
    onPressed: focusReason = Qt.MouseFocusReason
    Keys.onTabPressed: { event.accepted = false }
    onActiveFocusChanged: if (activeFocus && !pressed) focusReason = Qt.TabFocusReason
}
