// SPDX-License-Identifier: GPL-3.0-or-later
// Where the chat forks: which of the versions this is, and the way to the others.
import QtQuick 2.12
import "../hyle"

Row {
    id: forks
    property var row: ({})
    visible: !!row.fork
    height: visible ? Hyle.dp(44) : 0
    GlyphButton { size: Hyle.dp(44); glyph: "back"; glyphSize: Hyle.dp(16); tint: Hyle.mid; says: qsTr("The version before"); onClicked: Core.call("chat.version", {"id": forks.row.fork.id, "step": -1}) }
    Say { text: forks.row.fork ? forks.row.fork.at + " / " + forks.row.fork.of : ""; kind: "small"; color: Hyle.mid; anchors.verticalCenter: parent.verticalCenter }
    GlyphButton { size: Hyle.dp(44); glyph: "forward"; glyphSize: Hyle.dp(16); tint: Hyle.mid; says: qsTr("The next version"); onClicked: Core.call("chat.version", {"id": forks.row.fork.id, "step": 1}) }
}
