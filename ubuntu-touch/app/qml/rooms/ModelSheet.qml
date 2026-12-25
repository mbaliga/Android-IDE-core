// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Sheet {
    id: sheet
    property var shell
    title: qsTr("Who answers")
    Topic { id: models; name: "models"; active: sheet.open }
    Topic { id: sizes; name: "sizes"; active: sheet.open }
    readonly property var m: models.value || ({"rows": []})
    MenuRow { visible: sheet.m.canChoose === true; glyph: "cell"; text: qsTr("This phone chooses"); note: qsTr("A model here picks who answers each message"); chosen: sheet.m.choosing === true; onClicked: { sheet.hide(); Core.call("models.use", {"id": "choose"}) } }
    MenuRow { visible: !!sheet.m.free; glyph: "globe"; text: qsTr("Free allowances"); note: sheet.m.free ? sheet.m.free.line : ""; chosen: !!sheet.m.free && sheet.m.free.on === true; onClicked: { sheet.hide(); Core.call("models.use", {"id": "free"}) } }
    Repeater {
        model: sheet.m.rows || []
        Item {
            width: parent.width; height: r.height
            MenuRow { id: r; text: modelData.name; note: modelData.note; enabled: modelData.runs; chosen: modelData.on
                onClicked: if (modelData.runs) { sheet.hide(); Core.call("models.use", {"id": modelData.id}) } else sheet.shell.tell(modelData.note) }
            Rectangle { width: Hyle.dp(7); height: width; radius: width / 2; color: modelData.cloud ? Hyle.alien : Hyle.radium; anchors { right: parent.right; rightMargin: Hyle.dp(34); verticalCenter: parent.verticalCenter } }
        }
    }
    Item { width: 1; height: Hyle.dp(12) }
    Heading { visible: (sheet.m.rows || []).length > 0; text: qsTr("Get another for this phone") }
    ModelSizes { shell: sheet.shell; titled: (sheet.m.rows || []).length === 0; offer: sizes.value || ({"choices": []}); onWentAway: sheet.hide() }
}
