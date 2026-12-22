// SPDX-License-Identifier: GPL-3.0-or-later
// The capsule button. tone: "primary" (one on a screen), "secondary", "text", "danger".
import QtQuick 2.12

Item {
    id: pill
    property string text
    property string glyph
    property string tone: "primary"
    property color accent: Hyle.violet
    property real tall: Hyle.dp(48)
    signal clicked()
    // A word on its own line lines up with the text above it, not with its own capsule.
    property bool flush: false
    readonly property bool filled: tone === "primary" || tone === "secondary"
    readonly property color ground: !filled ? "transparent" : !enabled || tone === "secondary" ? Hyle.raised : accent
    readonly property color label: !enabled ? Hyle.off : tone === "primary" ? Hyle.on(accent) : tone === "danger" ? Hyle.danger : Hyle.high
    implicitWidth: row.width + Hyle.dp(filled ? 44 : 32)
    implicitHeight: tall
    Rectangle { anchors.fill: parent; radius: height / 2; color: pill.ground }
    x: flush ? -Hyle.dp(16) : 0
    Row {
        id: row
        anchors.centerIn: parent
        spacing: Hyle.dp(8)
        Icon { visible: pill.glyph !== ""; glyph: pill.glyph; size: Hyle.dp(20); color: pill.label; anchors.verticalCenter: parent.verticalCenter }
        Say { text: pill.text; kind: "label"; color: pill.label; wrapMode: Text.NoWrap; anchors.verticalCenter: parent.verticalCenter }
    }
    Tap { anchors.fill: parent; says: pill.text; onClicked: pill.clicked() }
}
