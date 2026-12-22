// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Item {
    id: tab
    property var shell
    property real edge
    property string where: "here"
    anchors.fill: parent
    Topic { id: here; name: "here"; active: tab.visible }
    Topic { id: cloud; name: "cloud"; active: tab.visible && tab.where === "cloud" }
    Topic { id: sizes; name: "sizes"; active: tab.visible && tab.where === "here" }
    readonly property var h: here.value || ({"rows": [], "choose": {"seats": []}})
    Row { id: pick; x: tab.edge - Hyle.dp(12); height: Hyle.dp(48)
        ChoicePill { text: qsTr("This phone"); chosen: tab.where === "here"; onClicked: tab.where = "here" }
        ChoicePill { text: qsTr("Cloud"); chosen: tab.where === "cloud"; onClicked: tab.where = "cloud" }
        ChoicePill { text: qsTr("Choosing"); chosen: tab.where === "choose"; onClicked: tab.where = "choose" } }
    Scroll {
        visible: tab.where === "here"
        anchors { fill: undefined; top: pick.bottom; left: parent.left; right: parent.right; bottom: parent.bottom }
        edge: tab.edge
        Repeater { model: tab.h.rows; LinkRow { title: modelData.name; note: modelData.line; value: modelData.on ? qsTr("In use") : ""; onClicked: { one.of = modelData; one.show() } } }
        Item { width: 1; height: Hyle.dp(16) }
        ModelSizes { shell: tab.shell; titled: false; offer: sizes.value || ({"choices": []}); onWentAway: tab.where = "cloud" }
        Pill { text: qsTr("Use a model file I have"); tone: "text"; flush: true; onClicked: tab.shell.pickFile("document", function (p) { Core.call("models.import", {"path": p}, function (r) { tab.shell.tell(r.line) }) }) }
        ToggleRow { visible: !!tab.h.meaning; title: qsTr("Search by meaning"); note: tab.h.meaning ? tab.h.meaning.line : ""; on: tab.h.meaning !== undefined && tab.h.meaning.on; onTurned: Core.call("search.meaning", {"on": on}) }
        Say { width: parent.width; text: tab.h.free || ""; kind: "small"; color: Hyle.mid }
    }
    Scroll {
        visible: tab.where === "cloud"
        anchors { fill: undefined; top: pick.bottom; left: parent.left; right: parent.right; bottom: parent.bottom }
        edge: tab.edge
        Say { width: parent.width; text: qsTr("Your own key goes straight from this phone to the provider, and to nobody else."); kind: "note"; color: Hyle.mid; bottomPadding: Hyle.dp(8) }
        Repeater { model: cloud.value ? cloud.value.rows : []; LinkRow { title: modelData.name; note: modelData.used || modelData.line; value: modelData.has ? modelData.line : ""; mark: modelData.has ? Hyle.alien : "transparent"; onClicked: { prov.of = modelData.id === "other" ? Object.assign({}, modelData, {"own": true}) : modelData; key.text = ""; address.text = modelData.address || ""; most.text = modelData.limit ? String(modelData.limit) : ""; prov.show() } } }
    }
    Scroll {
        visible: tab.where === "choose"
        anchors { fill: undefined; top: pick.bottom; left: parent.left; right: parent.right; bottom: parent.bottom }
        edge: tab.edge
        ToggleRow { title: qsTr("Let this phone choose"); note: qsTr("A model on this phone reads each message and picks who answers it"); on: tab.h.choose.on === true; onTurned: Core.call("choose.set", {"on": on}) }
        ToggleRow { title: qsTr("Ask before the cloud"); note: qsTr("You see who it picked before anything is sent"); on: tab.h.choose.askFirst !== false; onTurned: Core.call("choose.set", {"askFirst": on}) }
        Heading { text: qsTr("Who may be picked"); tip: qsTr("Say in a few words what each is good at, and the choosing gets better.") }
        Repeater { model: tab.h.choose.seats || []
            Item { width: parent.width; height: Hyle.dp(64)
                Tap { anchors { fill: parent; rightMargin: Hyle.dp(52) } corner: Hyle.dp(16); says: modelData.name; onClicked: { good.of = modelData; does.text = modelData.goodAt; good.show() } }
                Column { anchors { left: parent.left; right: sw.left; rightMargin: Hyle.dp(8); verticalCenter: parent.verticalCenter } Say { width: parent.width; text: modelData.name; elide: Text.ElideRight; maximumLineCount: 1 } Say { width: parent.width; text: modelData.goodAt || (modelData.cloud ? qsTr("In the cloud") : qsTr("On this phone")); kind: "small"; color: Hyle.mid; elide: Text.ElideRight; maximumLineCount: 1 } }
                Toggle { id: sw; anchors { right: parent.right; verticalCenter: parent.verticalCenter } on: modelData.on; says: modelData.name; onTurned: Core.call("choose.let", {"id": modelData.id, "on": on}) } } }
    }
    Sheet { id: one; property var of: ({}); parent: tab.shell || tab; title: of.name || ""
        MenuRow { glyph: "check"; text: qsTr("Use it in this chat"); onClicked: { one.hide(); Core.call("models.use", {"id": one.of.id}); tab.shell.home() } }
        MenuRow { glyph: "delete"; grave: true; text: qsTr("Delete it"); note: one.of.line || ""; onClicked: { one.hide(); tab.shell.ask(qsTr("Delete %1?").arg(one.of.name), qsTr("You can download it again."), qsTr("Delete"), function () { Core.call("models.delete", {"id": one.of.id}) }, true) } } }
    Sheet { id: good; property var of: ({}); parent: tab.shell || tab; title: of.name || ""
        Field { id: does; label: qsTr("Good at"); hint: qsTr("Code, long reading, quick facts"); onAccepted: gs.clicked() }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { id: gs; text: qsTr("Save"); onClicked: { good.hide(); Core.call("choose.describe", {"id": good.of.id, "goodAt": does.text}) } } }
    Sheet {
        id: prov; property var of: ({}); parent: tab.shell || tab; title: of.name || qsTr("Another address")
        Field { id: address; visible: prov.of.own === true || prov.of.address !== undefined && prov.of.address !== ""; label: qsTr("Address"); mono: true; hint: "http://192.168.1.20:11434/v1"; hints: Qt.ImhUrlCharactersOnly | Qt.ImhNoAutoUppercase }
        Field { id: named; visible: prov.of.own === true; label: qsTr("Model's name"); mono: true; hints: Qt.ImhNoAutoUppercase }
        Field { id: key; label: prov.of.has ? qsTr("A new key in place of the old") : qsTr("Key"); secret: true }
        Field { id: most; visible: prov.of.has === true; label: qsTr("Most tokens a month"); hint: qsTr("No limit"); hints: Qt.ImhDigitsOnly }
        Item { width: 1; height: Hyle.dp(8) }
        Flow { width: parent.width; spacing: Hyle.dp(8)
            Pill { text: qsTr("Save"); accent: Hyle.alien; enabled: key.text !== "" || prov.of.has === true || address.text !== ""; onClicked: Core.call("cloud.save", {"id": prov.of.id, "key": key.text, "address": address.text, "model": named.text, "limit": parseInt(most.text) || 0}, function (r) { prov.hide(); tab.shell.tell(r.line); if (r.rows) { list.of = prov.of; list.rows = r.rows; list.show() } }, function (s) { key.wrong = s }) }
            Pill { visible: prov.of.has === true; text: qsTr("Models"); tone: "secondary"; onClicked: { prov.hide(); list.of = prov.of; list.rows = []; list.show(); Core.call("cloud.models", {"id": prov.of.id}, function (r) { list.rows = r.rows }, function (s) { list.hide(); tab.shell.tell(s) }) } }
            Pill { visible: prov.of.has === true; text: qsTr("Forget the key"); tone: "danger"; onClicked: { prov.hide(); Core.call("cloud.forget", {"id": prov.of.id}) } } }
        onOpenChanged: key.wrong = ""
    }
    Sheet { id: list; property var of: ({}); property var rows: []; parent: tab.shell || tab; title: of.name || ""
        Living { visible: list.rows.length === 0; width: Hyle.dp(32); light: Hyle.alien }
        Repeater { model: list.rows; ToggleRow { title: modelData.name; note: modelData.line; on: modelData.on; onTurned: Core.call("cloud.pick", {"id": list.of.id, "model": modelData.id, "on": on}, function (r) { list.rows = r.rows }) } } }
}
