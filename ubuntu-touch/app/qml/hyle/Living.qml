// SPDX-License-Identifier: GPL-3.0-or-later
// A cell at work: three bodies, one inside the other, turning past each other at their own pace. It
// swells with `level`. Radium when the work is on this phone, alien blue when it isn't.
import QtQuick 2.12
import Fonebrew 1.0

Item {
    id: cell
    property bool busy: true
    property real level: 0
    property color light: Hyle.radium
    property bool walls: true
    width: Hyle.dp(24); height: width
    Repeater {
        model: 3
        Cell {
            anchors.centerIn: parent
            width: cell.width * [1, 0.62, 0.32][index] * (1 + cell.level * [0.06, 0.14, 0.26][index]); height: width * [0.98, 0.96, 1][index]
            visible: index > 0 || cell.walls
            corners: [[46, 62, 40, 58], [58, 42, 60, 44], [44, 58, 46, 60]][index]
            color: index === 0 ? Hyle.inset : cell.light
            opacity: index === 1 ? 0.35 : 1
            RotationAnimation on rotation { running: cell.busy && cell.visible && Qt.application.state === Qt.ApplicationActive; loops: Animation.Infinite; from: index % 2 ? 360 : 0; to: index % 2 ? 0 : 360; duration: [19000, 13000, 9000][index] }
        }
    }
}
