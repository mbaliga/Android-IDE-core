// SPDX-License-Identifier: GPL-3.0-or-later
// Give the agent a job in a project, watch it, and keep what you want of the result.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Item {
    id: view
    property var shell
    property var p: ({})
    property string project
    property real edge
    Topic { id: topic; name: "agent"; active: view.visible; args: ({"project": view.project}) }
    readonly property var a: topic.value || ({"steps": []})
    readonly property var out: a.outcome || null
    property var left_: ({})
    Scroll {
        edge: view.edge; spacing: Hyle.dp(12)
        Column {
            visible: !view.a.busy && !view.out
            width: parent.width; spacing: Hyle.dp(12)
            Field { id: job; label: qsTr("The job"); many: true; must: true; hint: qsTr("Fix the average of an empty list"); text: view.a.job || "" }
            Field { id: test; label: qsTr("How to test it"); mono: true; hint: qsTr("No tests to run"); hints: Qt.ImhNoAutoUppercase | Qt.ImhNoPredictiveText; text: view.a.test || "" }
            ToggleRow { title: qsTr("On a branch of its own"); on: view.a.ownBranch !== false; onTurned: Core.call("agent.choose", {"ownBranch": on}) }
            ToggleRow { title: qsTr("Work without asking each time"); note: qsTr("It then edits, runs that test and commits by itself. Pushing and any other command still ask."); on: view.a.free === true; onTurned: Core.call("agent.choose", {"free": on}) }
            LinkRow { title: qsTr("Who does it"); value: view.a.model || qsTr("Nobody yet"); onClicked: models.show() }
            Say { visible: text !== ""; width: parent.width; text: view.a.hint || ""; kind: "note"; color: Hyle.mid }
            Field { visible: view.a.cloud === true && view.a.noLimit !== true; label: qsTr("Most it may spend, in %1").arg(view.a.currency || ""); must: true; hints: Qt.ImhFormattedNumbersOnly; text: view.a.spend || ""; onEdited: if (input.activeFocus) Core.call("agent.choose", {"spend": text}) }
            ToggleRow { visible: view.a.cloud === true; title: qsTr("No spending limit"); on: view.a.noLimit === true; onTurned: Core.call("agent.choose", {"noLimit": on}) }
            Say { visible: view.a.canStart === false; width: parent.width; text: view.a.why || qsTr("Get a model first."); kind: "note"; color: Hyle.mid }
            Pill { text: qsTr("Start"); enabled: job.text.trim() !== "" && view.a.canStart === true; onClicked: Core.call("agent.start", {"project": view.project, "objective": job.text.trim(), "test": test.text}) }
        }
        Row { visible: view.a.busy === true; spacing: Hyle.dp(12); Living { width: Hyle.dp(32); light: view.a.cloud ? Hyle.alien : Hyle.radium } Say { text: view.a.status || qsTr("Starting"); kind: "title"; anchors.verticalCenter: parent.verticalCenter } }
        Panel {
            visible: !!view.a.question
            Say { width: parent.width; text: view.a.question ? view.a.question.line : ""; kind: "title" }
            Text { width: parent.width; visible: text !== ""; text: view.a.question ? view.a.question.detail || "" : ""; wrapMode: Text.WrapAnywhere; color: Hyle.high; font { family: Hyle.mono; pixelSize: Hyle.dp(13) } textFormat: Text.PlainText }
            Row { spacing: Hyle.dp(8); Pill { text: view.a.question ? view.a.question.yes : ""; onClicked: Core.call("agent.answer", {"yes": true}) } Pill { text: view.a.question ? view.a.question.no : ""; tone: "text"; onClicked: Core.call("agent.answer", {"yes": false}) } }
        }
        Column {
            visible: !!view.out; width: parent.width; spacing: Hyle.dp(8)
            Say { width: parent.width; text: view.out ? view.out.words : ""; kind: "headline" }
            Say { width: parent.width; visible: text !== ""; text: view.out ? view.out.summary || "" : "" }
            Say { width: parent.width; visible: text !== ""; text: view.out ? [view.out.tests, view.out.branch].filter(function (x) { return !!x }).join(". ") : ""; kind: "note"; color: Hyle.mid }
            Repeater {
                model: view.out ? view.out.changes || [] : []
                Column {
                    width: parent.width
                    Item { width: parent.width; height: Hyle.dp(52)
                        Say { anchors { left: parent.left; right: keep.left; verticalCenter: parent.verticalCenter } text: modelData.path; kind: "subtitle"; elide: Text.ElideLeft; wrapMode: Text.NoWrap }
                        Toggle { id: keep; anchors { right: parent.right; verticalCenter: parent.verticalCenter } says: qsTr("Keep the changes to %1").arg(modelData.path); on: view.left_[modelData.path] !== true; onTurned: { var l = Object.assign({}, view.left_); l[modelData.path] = !on; view.left_ = l } } }
                    Lines { lines: modelData.lines }
                }
            }
            Item { width: 1; height: Hyle.dp(8) }
            Flow { width: parent.width; spacing: Hyle.dp(8)
                Pill { visible: !!view.out && (view.out.changes || []).length > 0; text: qsTr("Keep these changes"); onClicked: Core.call("agent.keep", {"paths": view.out.changes.map(function (c) { return c.path }).filter(function (x) { return !view.left_[x] })}, function (r) { view.left_ = ({}); view.shell.tell(r.line) }) }
                Pill { text: view.out && (view.out.changes || []).length > 0 ? qsTr("Leave them") : qsTr("Another job"); tone: "text"; flush: true; onClicked: { view.left_ = ({}); Core.call("agent.clear", {}) } } }
        }
        Heading { visible: view.a.steps.length > 0; text: qsTr("What it did") }
        Repeater { model: view.a.steps; Column { width: parent.width; bottomPadding: Hyle.dp(8)
            Row { width: parent.width; spacing: Hyle.dp(10); Icon { glyph: modelData.ok ? "check" : "close"; size: Hyle.dp(16); color: modelData.ok ? Hyle.mid : Hyle.danger; anchors.verticalCenter: parent.verticalCenter } Say { width: parent.width - Hyle.dp(26); text: modelData.line; kind: "note" } }
            Say { x: Hyle.dp(26); width: parent.width - x; visible: text !== ""; text: modelData.detail; kind: "small"; color: Hyle.mid; maximumLineCount: 4; elide: Text.ElideRight } } }
        Pill { visible: view.a.busy === true; text: qsTr("Stop"); tone: "secondary"; glyph: "stop"; onClicked: Core.call("agent.stop", {}) }
    }
    ModelSheet { id: models; shell: view.shell; parent: view.shell || view }
}
