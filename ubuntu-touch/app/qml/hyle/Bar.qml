// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Rectangle {
    id: bar
    property real part: 0
    property color light: Hyle.radium
    width: parent ? parent.width : 0; height: Hyle.dp(6); radius: height / 2; color: Hyle.inset
    Rectangle { width: Math.max(bar.part > 0 ? parent.height : 0, parent.width * Math.min(1, bar.part)); height: parent.height; radius: parent.radius; color: bar.light
        Behavior on width { NumberAnimation { duration: 200 } } }
    Accessible.role: Accessible.ProgressBar
    Accessible.name: Math.round(part * 100) + "%"
}
