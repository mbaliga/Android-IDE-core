// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Item {
    id: cell
    property var map
    property string room
    property string name
    property alias corners: body.corners
    readonly property bool here: map.current === room
    Cell { id: body; anchors.fill: parent; color: cell.here ? Hyle.high : Hyle.raised }
    Say { anchors.centerIn: parent; text: cell.name; kind: "subtitle"; font.weight: cell.here ? Font.DemiBold : Font.Medium; color: cell.here ? Hyle.ink : Hyle.high; wrapMode: Text.NoWrap }
    Tap { anchors.fill: parent; says: cell.here ? qsTr("%1, you are here").arg(cell.name) : cell.name; onClicked: cell.map.picked(cell.room) }
}
