// SPDX-License-Identifier: GPL-3.0-or-later
// Changed lines: a mark as well as a colour for what came and what went.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Column {
    id: col
    property var lines: []
    width: parent ? parent.width : 0
    Repeater {
        model: col.lines
        Rectangle {
            width: col.width; height: t.height
            color: modelData.k === "+" ? Qt.rgba(Hyle.success.r, Hyle.success.g, Hyle.success.b, 0.16) : modelData.k === "-" ? Qt.rgba(Hyle.danger.r, Hyle.danger.g, Hyle.danger.b, 0.16) : "transparent"
            Text { text: modelData.k; x: Hyle.dp(4); color: Hyle.mid; font { family: Hyle.mono; pixelSize: Hyle.dp(13) } textFormat: Text.PlainText }
            Text { id: t; x: Hyle.dp(18); width: parent.width - x; text: modelData.text; wrapMode: Text.WrapAnywhere; textFormat: Text.PlainText; color: modelData.k === "@" ? Hyle.mid : Hyle.high; font { family: Hyle.mono; pixelSize: Hyle.dp(13) } }
        }
    }
}
