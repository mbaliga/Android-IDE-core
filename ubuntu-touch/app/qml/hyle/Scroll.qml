// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Flickable {
    id: scroll
    default property alias content: col.data
    property alias spacing: col.spacing
    property real edge: Hyle.dp(24)
    property real foot: Hyle.dp(48)
    anchors.fill: parent
    contentHeight: col.height + foot
    boundsBehavior: Flickable.DragOverBounds
    clip: true
    Column { id: col; x: scroll.edge; width: scroll.width - scroll.edge * 2; spacing: Hyle.dp(8) }
    Rectangle { parent: scroll; anchors.right: parent.right; anchors.rightMargin: Hyle.dp(3); width: Hyle.dp(3); radius: width / 2; color: Hyle.off
        visible: scroll.contentHeight > scroll.height; opacity: scroll.moving ? 0.9 : 0; Behavior on opacity { NumberAnimation { duration: 300 } }
        y: scroll.visibleArea.yPosition * scroll.height; height: Math.max(Hyle.dp(24), scroll.visibleArea.heightRatio * scroll.height) }
}
