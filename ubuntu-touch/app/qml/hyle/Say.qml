// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Text {
    property string kind: "body"
    readonly property var scale_: Hyle.type[kind]
    font.family: Hyle.face
    font.pixelSize: Hyle.dp(scale_[0])
    font.weight: scale_[2]
    lineHeightMode: Text.FixedHeight
    lineHeight: Hyle.dp(scale_[1])
    color: Hyle.high
    linkColor: Hyle.violet
    wrapMode: Text.Wrap
    textFormat: Text.PlainText
    Accessible.role: Accessible.StaticText
    Accessible.name: text
}
