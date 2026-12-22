// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0

Glyph {
    property string glyph
    property real size: Hyle.dp(22)
    width: size; height: size
    path: Hyle.glyphs[glyph] || ""
    weight: glyph === "more" ? 2.6 : 1.6
    solid: glyph === "stop"
    color: Hyle.high
}
