// SPDX-License-Identifier: GPL-3.0-or-later
// Four sizes as four cells, one named model behind each, and one button.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Column {
    id: card
    property var shell
    property var offer: ({"choices": []})
    property string picked: ""
    property bool titled: true
    signal wentAway()
    readonly property var choices: offer.choices || []
    readonly property var get: offer.download || null
    readonly property var choice: {
        var want = get ? get.size : picked || offer.pick
        for (var i = 0; i < choices.length; i++) if (choices[i].size === want) return choices[i]
        return choices.length ? choices[0] : null
    }
    width: parent ? parent.width : 0
    spacing: Hyle.dp(24)
    Say { visible: card.titled; width: parent.width; text: card.get ? qsTr("Getting your model") : card.offer.short ? qsTr("This phone is short of memory") : qsTr("Pick a size to start"); kind: "display" }
    Say { visible: card.offer.short === true; width: parent.width; text: card.offer.shortNote || ""; kind: "note"; color: Hyle.mid }
    Row {
        id: cells
        visible: !card.offer.short
        readonly property var dps: ({"S": 56, "M": 76, "L": 92, "XL": 104})
        readonly property real k: Math.min(1, (width - Hyle.dp(18)) / Hyle.dp(328))
        width: parent.width; height: Hyle.dp(104) * k
        spacing: (width - Hyle.dp(328) * k) / 3
        Repeater {
            model: card.choices
            Item {
                readonly property bool on: card.choice && card.choice.size === modelData.size
                width: Hyle.dp(cells.dps[modelData.size]) * cells.k; height: width
                anchors.bottom: parent.bottom
                Cell { anchors.fill: parent; corners: Hyle.cells[modelData.size]; color: parent.on ? Hyle.radium : Hyle.inset }
                Say { anchors.centerIn: parent; text: modelData.size; kind: "title"; font.weight: parent.on ? Font.Bold : Font.Medium; color: parent.on ? "#0E0F12" : modelData.ok && !card.get ? Hyle.high : Hyle.off }
                Tap { anchors.fill: parent; enabled: !card.get; says: modelData.says; Accessible.role: Accessible.RadioButton; Accessible.checked: parent.on; onClicked: card.picked = modelData.size }
            }
        }
    }
    Column {
        visible: !!card.choice && !card.offer.short
        width: parent.width; spacing: Hyle.dp(4)
        Say { width: parent.width; text: card.choice ? card.choice.name : ""; kind: "title"; font.weight: Font.Medium }
        Say { width: parent.width; visible: !card.get; text: card.choice ? card.choice.facts : ""; kind: "note"; color: Hyle.mid }
        Item { width: 1; height: Hyle.dp(8); visible: !!card.get }
        Bar { visible: !!card.get; part: card.get ? card.get.part : 0 }
        Say { visible: !!card.get; topPadding: Hyle.dp(4); width: parent.width; text: card.get ? card.get.line : ""; kind: "note"; color: card.get && card.get.state === "failed" ? Hyle.high : Hyle.mid }
    }
    Flow {
        width: parent.width; spacing: Hyle.dp(4)
        Pill { visible: !card.get && !card.offer.short; text: qsTr("Download"); accent: Hyle.radium; tall: Hyle.dp(52); enabled: !!card.choice && card.choice.ok; onClicked: Core.call("models.download", {"id": card.choice.id}) }
        Pill { visible: !!card.get && card.get.state === "running"; text: qsTr("Pause"); tone: "secondary"; onClicked: Core.call("models.pause", {"id": card.get.id}) }
        Pill { visible: !!card.get && card.get.state !== "running"; text: card.get && card.get.state === "failed" ? qsTr("Try again") : qsTr("Resume"); accent: Hyle.radium; onClicked: Core.call("models.resume", {"id": card.get.id}) }
        Pill { visible: !!card.get; text: qsTr("Cancel"); tone: "text"; flush: true; onClicked: Core.call("models.cancel", {"id": card.get.id}) }
        Pill { visible: !card.get; text: qsTr("Use my own key"); tone: "text"; flush: true; tall: Hyle.dp(52); onClicked: { card.wentAway(); card.shell.go("settings", {"tab": "models", "where": "cloud"}) } }
    }
}
