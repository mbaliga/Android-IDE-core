// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Page {
    id: room
    property var shell
    property string tab: "general"
    readonly property var tabs: ["general", "models", "dev", "about"]
    title: qsTr("Settings")
    onOpenMap: shell.mapOpen = true
    function show(more) { if (more.tab) tab = more.tab; if (more.where) models.where = more.where }
    WordTabs { id: words; width: parent.width; edge: room.edge; words: [qsTr("General"), qsTr("Models"), qsTr("Dev"), qsTr("About")]; at: room.tabs.indexOf(room.tab); onPicked: room.tab = room.tabs[index] }
    Item {
        anchors { top: words.bottom; topMargin: Hyle.dp(8); left: parent.left; right: parent.right; bottom: parent.bottom }
        SettingsGeneral { visible: room.tab === "general"; shell: room.shell; edge: room.edge }
        SettingsModels { id: models; visible: room.tab === "models"; shell: room.shell; edge: room.edge }
        SettingsDev { visible: room.tab === "dev"; shell: room.shell; edge: room.edge }
        SettingsAbout { visible: room.tab === "about"; shell: room.shell; edge: room.edge }
    }
}
