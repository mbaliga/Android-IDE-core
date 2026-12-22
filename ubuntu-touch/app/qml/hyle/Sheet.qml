// SPDX-License-Identifier: GPL-3.0-or-later
// A sheet from the bottom, for a choice that belongs to the page behind it.
import QtQuick 2.12

Item {
    id: sheet
    default property alias content: col.data
    property string title
    property bool open: false
    property real keyboard: 0
    signal closed()
    anchors.fill: parent
    visible: open || ground.opacity > 0
    z: 50
    function show() { open = true; forceActiveFocus() }
    function hide() { if (open) { open = false; closed() } }
    Keys.onEscapePressed: hide()
    Keys.onBackPressed: hide()
    Rectangle { id: ground; anchors.fill: parent; color: "#000000"; opacity: sheet.open ? 0.6 : 0; Behavior on opacity { NumberAnimation { duration: 180 } } }
    MouseArea { anchors.fill: parent; onClicked: sheet.hide(); onWheel: {} }
    Rectangle {
        id: body
        width: Math.min(parent.width, Hyle.dp(560)); anchors.horizontalCenter: parent.horizontalCenter
        height: Math.min(col.height + Hyle.dp(sheet.title === "" ? 40 : 88), sheet.height - Hyle.dp(48) - sheet.keyboard) + radius
        y: sheet.open ? sheet.height - height + radius - sheet.keyboard : sheet.height
        radius: Hyle.dp(28); color: Hyle.raised
        Behavior on y { NumberAnimation { duration: 240; easing.type: Easing.OutCubic } }
        MouseArea { anchors.fill: parent }
        Rectangle { width: Hyle.dp(36); height: Hyle.dp(4); radius: height / 2; color: Hyle.off; anchors.horizontalCenter: parent.horizontalCenter; y: Hyle.dp(10) }
        MouseArea { width: parent.width; height: Hyle.dp(32); property real from: 0; onPressed: from = mouse.y; onReleased: if (mouse.y - from > Hyle.dp(24)) sheet.hide() }
        Say { id: head; visible: text !== ""; text: sheet.title; kind: "room"; x: Hyle.dp(24); y: Hyle.dp(28); width: parent.width - Hyle.dp(48); elide: Text.ElideRight; maximumLineCount: 1; Accessible.role: Accessible.Heading }
        Flickable {
            id: flick
            clip: true
            x: Hyle.dp(24); width: parent.width - Hyle.dp(48)
            y: head.visible ? Hyle.dp(68) : Hyle.dp(24); height: parent.height - y - parent.radius
            contentHeight: col.height + Hyle.dp(20)
            boundsBehavior: Flickable.StopAtBounds
            Column { id: col; width: parent.width; spacing: Hyle.dp(4) }
        }
    }
}
