// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12

Rectangle {
    id: panel
    default property alias content: inner.data
    property alias spacing: inner.spacing
    property real pad: Hyle.dp(18)
    width: parent ? parent.width : 0
    implicitHeight: inner.height + pad * 2
    height: implicitHeight
    radius: Hyle.dp(24)
    color: Hyle.raised
    Column { id: inner; x: panel.pad; y: panel.pad; width: panel.width - panel.pad * 2; spacing: Hyle.dp(8) }
}
