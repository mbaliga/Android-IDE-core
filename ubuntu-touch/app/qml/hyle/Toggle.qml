// SPDX-License-Identifier: GPL-3.0-or-later
// The disc with the white pill: grey lying down is off, green standing up is on. The light changes at
// once; only the pill turns, clockwise to switch on.
import QtQuick 2.12

Item {
    id: toggle
    property bool on: false
    property string says
    // Off is bad news here, not rest.
    property bool grave: false
    signal turned(bool on)
    width: Hyle.dp(48); height: width
    opacity: enabled ? 1 : 0.45
    Rectangle {
        id: disc
        anchors.centerIn: parent
        width: parent.width * 47 / 64; height: width; radius: width / 2
        color: toggle.on ? "#A5BE00" : toggle.grave ? "#FF0404" : "#989898"
        Rectangle { anchors.fill: parent; radius: width / 2; gradient: Gradient { GradientStop { position: 0; color: "#40000000" } GradientStop { position: 0.35; color: "#00000000" } } }
        Rectangle { anchors.centerIn: parent; width: disc.width * 0.167; height: disc.width * 0.917; radius: width / 2; color: "white"
            rotation: toggle.on ? 180 : 90
            Behavior on rotation { NumberAnimation { duration: 180; easing.type: Easing.OutCubic } } }
    }
    Tap { anchors.fill: parent; says: toggle.says; Accessible.role: Accessible.CheckBox; Accessible.checkable: true; Accessible.checked: toggle.on; onClicked: toggle.turned(!toggle.on) }
}
