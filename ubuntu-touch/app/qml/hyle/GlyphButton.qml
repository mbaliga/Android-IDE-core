// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Item {
    id: b
    property alias glyph: icon.glyph
    property alias solid: icon.solid
    property alias says: tap.says
    property real size: Hyle.dp(48)
    property real glyphSize: Hyle.dp(22)
    property color tint: Hyle.high
    property color fill: "transparent"
    signal clicked()
    signal held()
    width: size; height: size
    Rectangle { anchors.fill: parent; radius: height / 2; color: b.fill }
    Icon { id: icon; anchors.centerIn: parent; size: b.glyphSize; color: b.enabled ? b.tint : Hyle.off }
    Tap { id: tap; anchors.fill: parent; onClicked: b.clicked(); onPressAndHold: b.held() }
}
