// SPDX-License-Identifier: GPL-3.0-or-later
// The steps as a map to move about in. Drag a step to put it elsewhere, press it to change it.
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Item {
    id: map
    property var nodes: []
    property var edges: []
    signal tapped(string id)
    signal moved(string id, real x, real y)
    clip: true
    property var put: ({})
    function where(n) { return put[n.id] || Qt.point(n.x, n.y) }
    onNodesChanged: { put = ({}); lines.requestPaint(); if (!plane.placed && nodes.length) plane.fit() }
    Item {
        id: plane
        property bool placed: false
        property real zoom: 1
        transformOrigin: Item.TopLeft
        scale: zoom
        function fit() {
            var x0 = 1e9, x1 = -1e9, y0 = 1e9
            map.nodes.forEach(function (n) { x0 = Math.min(x0, n.x); x1 = Math.max(x1, n.x + n.w); y0 = Math.min(y0, n.y) })
            zoom = Math.max(0.45, Math.min(1.3, (map.width - Hyle.dp(48)) / Hyle.dp(Math.max(1, x1 - x0))))
            x = (map.width - Hyle.dp(x1 - x0) * zoom) / 2 - Hyle.dp(x0) * zoom; y = Hyle.dp(24) - Hyle.dp(y0) * zoom; placed = map.width > 0
        }
        Canvas {
            id: lines
            readonly property real reach: Hyle.dp(4000)
            x: -Hyle.dp(400); y: -Hyle.dp(400); width: Math.min(reach, 4000); height: width
            onPaint: {
                var c = getContext("2d"), o = Hyle.dp(400); c.reset(); c.strokeStyle = Hyle.mid; c.fillStyle = Hyle.mid; c.lineWidth = Hyle.dp(1.6); c.font = Hyle.dp(12) + "px sans-serif"
                var by = {}; map.nodes.forEach(function (n) { by[n.id] = n })
                map.edges.forEach(function (e) {
                    var a = by[e.from], b = by[e.to]; if (!a || !b) return
                    var p = map.where(a), q = map.where(b)
                    var ax = o + Hyle.dp(p.x + a.w / 2), ay = o + Hyle.dp(p.y + a.h), bx = o + Hyle.dp(q.x + b.w / 2), by_ = o + Hyle.dp(q.y)
                    var mx, my, down = 1
                    c.beginPath()
                    if (by_ >= ay) { c.moveTo(ax, ay); c.bezierCurveTo(ax, (ay + by_) / 2, bx, (ay + by_) / 2, bx, by_ - Hyle.dp(5)); mx = (ax + bx) / 2; my = (ay + by_) / 2 }
                    else { // back up: out of the right side and in at the right side
                        ax = o + Hyle.dp(p.x + a.w); ay = o + Hyle.dp(p.y + a.h / 2); bx = o + Hyle.dp(q.x + b.w); by_ = o + Hyle.dp(q.y + b.h / 2)
                        var out = Math.max(ax, bx) + Hyle.dp(44); c.moveTo(ax, ay); c.bezierCurveTo(out, ay, out, by_, bx + Hyle.dp(5), by_); mx = out - Hyle.dp(14); my = (ay + by_) / 2; down = 0 }
                    c.stroke(); c.beginPath(); var s = Hyle.dp(5)
                    if (down) { c.moveTo(bx, by_); c.lineTo(bx - s, by_ - s * 1.6); c.lineTo(bx + s, by_ - s * 1.6) } else { c.moveTo(bx, by_); c.lineTo(bx + s * 1.6, by_ - s); c.lineTo(bx + s * 1.6, by_ + s) }
                    c.closePath(); c.fill()
                    if (e.name) c.fillText(e.name, mx + Hyle.dp(6), my)
                })
            }
        }
        Repeater {
            model: map.nodes
            Item {
                id: nd
                property var n: modelData
                x: Hyle.dp(n.x); y: Hyle.dp(n.y); width: Hyle.dp(n.w); height: Hyle.dp(n.h)
                Rectangle { anchors.fill: parent; visible: nd.n.kind !== "check"; radius: nd.n.kind === "step" || nd.n.kind === "tool" || nd.n.kind === "person" ? Hyle.dp(20) : width / 2; color: nd.n.kind === "start" ? Hyle.high : nd.n.kind === "end" ? Hyle.off : Hyle.inset }
                Rectangle { anchors.centerIn: parent; visible: nd.n.kind === "check"; width: parent.width * 0.74; height: width; radius: Hyle.dp(8); rotation: 45; color: Hyle.violet }
                Say { visible: nd.width > Hyle.dp(80); anchors { fill: parent; margins: Hyle.dp(8) } text: nd.n.name; kind: "small"; horizontalAlignment: Text.AlignHCenter; verticalAlignment: Text.AlignVCenter; elide: Text.ElideRight; maximumLineCount: 3 }
                Say { visible: nd.width <= Hyle.dp(80) && nd.n.kind === "check"; width: Hyle.dp(92); anchors { right: parent.left; rightMargin: Hyle.dp(6); verticalCenter: parent.verticalCenter } text: nd.n.name; kind: "small"; horizontalAlignment: Text.AlignRight; maximumLineCount: 2; elide: Text.ElideRight }
                MouseArea {
                    anchors.fill: parent; anchors.margins: -Hyle.dp(6)
                    drag { target: nd; threshold: Hyle.dp(8) }
                    preventStealing: true
                    Accessible.role: Accessible.Button; Accessible.name: nd.n.name || nd.n.kind
                    onPositionChanged: if (drag.active) { var u = Hyle.dp(100) / 100; map.put[nd.n.id] = Qt.point(nd.x / u, nd.y / u); lines.requestPaint() }
                    onReleased: if (drag.active) { var u = Hyle.dp(100) / 100; map.moved(nd.n.id, nd.x / u, nd.y / u) }
                    onClicked: map.tapped(nd.n.id)
                }
            }
        }
    }
    MouseArea { anchors.fill: parent; z: -1; drag.target: plane; onWheel: { plane.zoom = Math.max(0.3, Math.min(2.5, plane.zoom * (wheel.angleDelta.y > 0 ? 1.1 : 0.9))) } onDoubleClicked: plane.fit() }
    PinchHandler { target: null; property real was: 1; onActiveChanged: if (active) was = plane.zoom; onActiveScaleChanged: if (active) plane.zoom = Math.max(0.3, Math.min(2.5, was * activeScale)) }
}
