// SPDX-License-Identifier: GPL-3.0-or-later
// A section's name. What it is for waits behind the info mark.
import QtQuick 2.12

Column {
    id: heading
    property string text
    property string tip
    width: parent ? parent.width : 0
    topPadding: Hyle.dp(16)
    spacing: Hyle.dp(2)
    Item {
        width: parent.width; height: Hyle.dp(40)
        Say { text: heading.text; kind: "title"; anchors.verticalCenter: parent.verticalCenter; Accessible.role: Accessible.Heading }
        GlyphButton { visible: heading.tip !== ""; glyph: "info"; says: qsTr("About %1").arg(heading.text); anchors { right: parent.right; rightMargin: -Hyle.dp(8); verticalCenter: parent.verticalCenter } tint: Hyle.mid; glyphSize: Hyle.dp(18); onClicked: tip.visible = !tip.visible }
    }
    Say { id: tip; visible: false; width: parent.width; text: heading.tip; kind: "note"; color: Hyle.mid; bottomPadding: Hyle.dp(8) }
}
