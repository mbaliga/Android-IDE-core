// SPDX-License-Identifier: GPL-3.0-or-later
// One loop: what it is for, its steps in words, and the same steps as a map.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Item {
    id: view
    property var shell
    property string loop
    property real edge
    property string tab: "steps"
    signal started()
    signal gone()
    Topic { id: topic; name: "loop"; args: ({"id": view.loop}); active: view.visible && view.loop !== "" }
    readonly property var l: topic.value || ({"nodes": [], "edges": [], "problems": [], "params": [], "kinds": []})
    function node(id) { for (var i = 0; i < l.nodes.length; i++) if (l.nodes[i].id === id) return l.nodes[i]; return null }
    function after(id) { return l.edges.filter(function (e) { return e.from === id }) }
    function edit(o) { o.id = loop; Core.call("loop.edit", o) }
    readonly property var kinds_: ({"start": qsTr("Start"), "step": qsTr("Step"), "check": qsTr("Check"), "tool": qsTr("Uses a tool"), "end": qsTr("End")})
    WordTabs { id: words; width: parent.width; edge: view.edge; words: [qsTr("Purpose"), qsTr("Steps"), qsTr("Map")]; at: ["purpose", "steps", "map"].indexOf(view.tab); onPicked: view.tab = ["purpose", "steps", "map"][index] }
    Scroll {
        visible: view.tab === "purpose"
        anchors { fill: undefined; top: words.bottom; left: parent.left; right: parent.right; bottom: foot.top }
        edge: view.edge
        Field { id: nm; label: qsTr("Name"); must: true; text: view.l.name || ""; onAccepted: save.clicked() }
        Field { id: gl; label: qsTr("What it should get done"); many: true; must: true; text: view.l.goal || "" }
        Pill { id: save; visible: nm.text !== (view.l.name || "") || gl.text !== (view.l.goal || ""); text: qsTr("Save"); onClicked: view.edit({"act": "about", "name": nm.text, "goal": gl.text}) }
        Heading { text: qsTr("By itself"); tip: qsTr("Ubuntu Touch pauses apps you leave, so a loop runs by itself only while Fonebrew is open on screen. One that was missed runs when you come back, if it isn't too late.") }
        ToggleRow { title: view.l.timing && view.l.timing.line ? view.l.timing.line : qsTr("Not set"); note: view.l.timing ? view.l.timing.state || "" : ""; on: !!view.l.timing && view.l.timing.on === true; onTurned: view.l.timing && view.l.timing.time ? Core.call("loop.timing", {"id": view.loop, "on": on}) : when.show() }
        Pill { text: qsTr("Change when"); tone: "text"; flush: true; onClicked: when.show() }
    }
    Scroll {
        visible: view.tab === "steps"
        anchors { fill: undefined; top: words.bottom; left: parent.left; right: parent.right; bottom: foot.top }
        edge: view.edge
        Repeater {
            model: view.l.nodes.filter(function (n) { return n.kind !== "start" })
            Item {
                width: parent.width; height: Math.max(Hyle.dp(64), sw.height + Hyle.dp(20))
                Tap { anchors { fill: parent; leftMargin: -Hyle.dp(12); rightMargin: -Hyle.dp(12) } corner: Hyle.dp(16); says: modelData.name; onClicked: step.put(modelData) }
                Cell { id: mark; width: Hyle.dp(30); height: width; y: Hyle.dp(12); corners: Hyle.cells[["S", "M", "L", "XL"][index % 4]]; color: modelData.kind === "check" ? Hyle.violet : modelData.kind === "end" ? Hyle.off : Hyle.inset
                    Say { anchors.centerIn: parent; text: modelData.kind === "end" ? "" : index + 1; kind: "small"; color: Hyle.on(parent.color) } }
                Column { id: sw; anchors { left: mark.right; leftMargin: Hyle.dp(14); right: parent.right; verticalCenter: parent.verticalCenter }
                    Say { width: parent.width; text: modelData.name || view.kinds_[modelData.kind] }
                    Say { width: parent.width; visible: text !== ""; text: modelData.kind === "check" ? view.after(modelData.id).map(function (e) { var n = view.node(e.to); return (e.name || qsTr("otherwise")) + ": " + (n ? n.name || view.kinds_[n.kind] : "") }).join(", ") : modelData.text; kind: "small"; color: Hyle.mid; maximumLineCount: 3; elide: Text.ElideRight } }
            }
        }
        Pill { text: qsTr("Add a step"); glyph: "add"; tone: "text"; flush: true; onClicked: { kinds.after = ""; kinds.show() } }
    }
    LoopMap { visible: view.tab === "map"; anchors { top: words.bottom; left: parent.left; right: parent.right; bottom: foot.top } nodes: view.l.nodes; edges: view.l.edges; onTapped: step.put(view.node(id)); onMoved: view.edit({"act": "move", "node": id, "x": x, "y": y}) }
    Column {
        id: foot
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: view.edge; rightMargin: view.edge; bottomMargin: Hyle.dp(12) }
        spacing: Hyle.dp(8)
        Say { width: parent.width; visible: text !== ""; text: view.l.problems.length ? view.l.problems[0] : view.l.trial || ""; kind: "small"; color: view.l.problems.length ? Hyle.danger : Hyle.mid }
        Row { spacing: Hyle.dp(8)
            Pill { text: qsTr("Run it"); glyph: "play"; enabled: view.l.ready === true; onClicked: view.l.params.length || (view.l.cloud || []).length ? ask.show() : Core.call("loop.run", {"id": view.loop}, function () { view.started() }) }
            GlyphButton { glyph: "undo"; says: qsTr("Undo"); enabled: view.l.canUndo === true; onClicked: Core.call("loop.undo", {"id": view.loop}) }
            GlyphButton { glyph: "redo"; says: qsTr("Redo"); enabled: view.l.canRedo === true; onClicked: Core.call("loop.redo", {"id": view.loop}) } }
    }
    Sheet { id: ask; parent: view.shell || view; title: qsTr("Before it starts"); property var said: ({})
        Repeater { model: view.l.params; Field { label: modelData.charAt(0).toUpperCase() + modelData.slice(1).replace(/_/g, " "); must: true; onEdited: ask.said[modelData] = text } }
        Field { id: most; visible: (view.l.cloud || []).length > 0; label: qsTr("Most it may spend, in %1").arg(view.l.currency || ""); hints: Qt.ImhFormattedNumbersOnly; text: view.l.spend || "" }
        ToggleRow { id: free; visible: (view.l.cloud || []).length > 0; title: qsTr("No spending limit"); note: (view.l.cloud || []).join(", "); onTurned: free.on = on }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { text: qsTr("Run it"); onClicked: Core.call("loop.run", {"id": view.loop, "params": ask.said, "spend": free.on ? "" : most.text, "noLimit": free.on}, function () { ask.hide(); view.started() }) } }
    Sheet { id: kinds; property string after; parent: view.shell || view; title: qsTr("Add a step")
        Repeater { model: view.l.kinds; MenuRow { text: modelData.name; note: modelData.line || ""; onClicked: { kinds.hide(); view.edit({"act": "add", "kind": modelData.kind, "after": kinds.after}) } } } }
    Sheet {
        id: step
        property var of: ({})
        parent: view.shell || view; title: view.kinds_[of.kind] || ""
        // The phone may close an app that was left, so an open step is saved first.
        readonly property bool here: Qt.application.state === Qt.ApplicationActive
        onHereChanged: if (!here && open && (sn.text !== of.name || st.text !== of.text)) view.edit({"act": "words", "node": of.id, "name": sn.text, "text": st.text})
        function put(n) { if (!n) return; of = n; sn.text = n.name; st.text = n.text; show() }
        Field { id: sn; label: qsTr("Name") }
        Field { id: st; visible: step.of.kind === "step" || step.of.kind === "tool"; label: qsTr("What to do"); many: true }
        Flow { visible: step.of.kind === "step"; width: parent.width; spacing: Hyle.dp(4)
            ChoicePill { text: qsTr("Any model"); chosen: !step.of.model; onClicked: { step.hide(); view.edit({"act": "model", "node": step.of.id, "model": ""}) } }
            Repeater { model: view.l.models || []; ChoicePill { text: modelData.name; chosen: step.of.model === modelData.id; onClicked: { step.hide(); view.edit({"act": "model", "node": step.of.id, "model": modelData.id}) } } } }
        Repeater { model: view.after(step.of.id || ""); LinkRow { title: modelData.name ? qsTr("When %1, go to").arg(modelData.name) : qsTr("Then"); value: { var n = view.node(modelData.to); return n ? n.name || view.kinds_[n.kind] : "" } onClicked: { step.hide(); to.edge = modelData.id; to.show() } } }
        Item { width: 1; height: Hyle.dp(8) }
        Flow { width: parent.width; spacing: Hyle.dp(8)
            Pill { text: qsTr("Save"); onClicked: { step.hide(); view.edit({"act": "words", "node": step.of.id, "name": sn.text, "text": st.text}) } }
            Pill { visible: step.of.kind !== "end"; text: qsTr("Add one after"); tone: "secondary"; onClicked: { step.hide(); kinds.after = step.of.id; kinds.show() } }
            Pill { visible: step.of.kind !== "start"; text: qsTr("Remove"); tone: "danger"; onClicked: { step.hide(); view.edit({"act": "remove", "node": step.of.id}) } } }
    }
    Sheet { id: to; property string edge; parent: view.shell || view; title: qsTr("Go to")
        Repeater { model: view.l.nodes.filter(function (n) { return n.kind !== "start" }); MenuRow { text: modelData.name || view.kinds_[modelData.kind]; onClicked: { to.hide(); view.edit({"act": "lead", "edge": to.edge, "to": modelData.id}) } } } }
    Sheet { id: when; property string every: "day"; parent: view.shell || view; title: qsTr("When it runs")
        Flow { width: parent.width; spacing: Hyle.dp(8); Repeater { model: [["once", qsTr("Once")], ["day", qsTr("Every day")], ["workday", qsTr("Weekdays")], ["week", qsTr("Every week")]]; ChoicePill { text: modelData[1]; chosen: when.every === modelData[0]; onClicked: when.every = modelData[0] } } }
        Field { id: time; label: qsTr("Time"); hint: "07:30"; must: true; text: view.l.timing ? view.l.timing.time || "" : ""; hints: Qt.ImhTime }
        Field { id: cap; visible: (view.l.cloud || []).length > 0; label: qsTr("Most it may spend, in %1").arg(view.l.currency || ""); hints: Qt.ImhFormattedNumbersOnly; text: view.l.spend || "" }
        Item { width: 1; height: Hyle.dp(8) }
        Pill { text: qsTr("Save"); onClicked: Core.call("loop.timing", {"id": view.loop, "every": when.every, "time": time.text, "spend": cap.text, "on": true}, function () { when.hide() }, function (s) { time.wrong = s }) }
        onOpenChanged: { time.wrong = ""; if (open && view.l.timing && view.l.timing.every) every = view.l.timing.every } }
}
