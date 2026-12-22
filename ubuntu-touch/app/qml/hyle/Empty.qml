// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Column {
    property string text
    property string act
    signal clicked()
    width: parent ? parent.width : 0
    spacing: Hyle.dp(12)
    topPadding: Hyle.dp(12)
    Say { width: parent.width; text: parent.text; kind: "note"; color: Hyle.mid }
    Pill { visible: parent.act !== ""; text: parent.act; tone: "secondary"; onClicked: parent.clicked() }
}
