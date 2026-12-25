// SPDX-License-Identifier: GPL-3.0-or-later
// The rooms. Chat is in the middle; Chats, Settings, To-do and Develop lie around it and show its edge
// while you are in them; Tree is a step back and Loops a step in. Ubuntu Touch owns the screen's outer
// edges, so the rooms follow a swipe that starts anywhere inside the page.
import QtQuick 2.12
import Fonebrew 1.0
import "hyle"
import "rooms"

FocusScope {
    id: shell
    property real keyboard: 0
    property var work: ({})
    focus: true

    // Where the view stands, in rooms: x -1 Chats, 1 Settings; y -1 To-do, 1 Develop.
    property real camX: 0
    property real camY: 0
    property string room: "chat"
    property string deep: ""
    property bool mapOpen: false
    readonly property real peekX: Hyle.dp(28)
    readonly property real peekY: Hyle.dp(56)
    readonly property real usable: height - keyboard

    onCamXChanged: { if (camX < 0) chats.active = true; else if (camX > 0) settings.active = true }
    onCamYChanged: { if (camY < 0) todo.active = true; else if (camY > 0) develop.active = true }

    function at(name) { return ({"chat": [0, 0], "chats": [-1, 0], "settings": [1, 0], "todo": [0, -1], "develop": [0, 1]})[name] }
    function go(name, more) {
        mapOpen = false; closeOver()
        if (name === "tree" || name === "loops") { deep = name; deepView.more = more || null; return }
        deep = ""
        room = name
        var to = at(name)
        moveX.to = to[0]; moveY.to = to[1]
        move.restart()
        if (name !== "chat") Qt.inputMethod.hide()
        var loader = ({"chats": chats, "settings": settings, "todo": todo, "develop": develop})[name]
        if (loader && more && loader.item && loader.item.show) loader.item.show(more)
        else if (loader && more) loader.more = more
        shell.forceActiveFocus()
    }
    function home() { go("chat") }
    function open(view, args) { over.setSource(view, args || {}); over.shown = true }
    function closeOver() { over.shown = false }
    function tell(sentence, act, then) { snack.put(sentence, act || "", then || null) }
    function ask(q, n, a, f, g) { confirm.put(q, n, a, f, g) }
    function pickFile(kind, then) {
        picker.then = then
        if (Phone.lomiri) picker.setSource("lomiri/PickFile.qml", {"kind": kind})
        else picker.setSource("rooms/TypePath.qml", {"kind": kind})
    }
    function sendFile(path, kind) {
        if (Phone.lomiri) picker.setSource("lomiri/SendFile.qml", {"path": path, "kind": kind || "any"})
        else tell(qsTr("Saved as %1").arg(path))
    }

    Keys.onPressed: {
        if (event.key === Qt.Key_Escape || event.key === Qt.Key_Back) {
            event.accepted = true
            if (picker.item) picker.setSource("")
            else if (over.shown) closeOver()
            else if (mapOpen) mapOpen = false
            else if (deep !== "") deep = ""
            else if (room !== "chat") home()
            else event.accepted = false
        } else if (event.modifiers & Qt.ControlModifier) {
            var k = ({})
            k[Qt.Key_K] = function () { shell.open("rooms/SearchView.qml") }
            k[Qt.Key_M] = function () { shell.mapOpen = !shell.mapOpen }
            k[Qt.Key_N] = function () { Core.call("chat.new", {}); shell.home() }
            k[Qt.Key_1] = function () { shell.home() }
            k[Qt.Key_2] = function () { shell.go("chats") }
            k[Qt.Key_3] = function () { shell.go("todo") }
            k[Qt.Key_4] = function () { shell.go("develop") }
            k[Qt.Key_5] = function () { shell.go("settings") }
            k[Qt.Key_6] = function () { shell.go("tree") }
            k[Qt.Key_7] = function () { shell.go("loops") }
            if (k[event.key]) { event.accepted = true; k[event.key]() }
        }
    }

    ParallelAnimation {
        id: move
        NumberAnimation { id: moveX; target: shell; property: "camX"; duration: 260; easing.type: Easing.OutCubic }
        NumberAnimation { id: moveY; target: shell; property: "camY"; duration: 260; easing.type: Easing.OutCubic }
    }

    Item {
        id: plane
        width: parent.width; height: shell.usable
        visible: opacity > 0
        opacity: shell.deep !== "" ? 0 : 1
        scale: shell.deep === "tree" ? 0.86 : shell.deep === "loops" ? 1.14 : 1
        Behavior on opacity { NumberAnimation { duration: 200 } }
        Behavior on scale { NumberAnimation { duration: 240; easing.type: Easing.OutCubic } }

        // Rooms are made when they first come near and then kept.
        Loader {
            id: chats
            property var more: null
            width: plane.width - shell.peekX; height: plane.height
            x: (-1 - shell.camX) * width
            visible: x > -width
            active: false
            source: "rooms/ChatsRoom.qml"
            onLoaded: { item.shell = shell; if (more && item.show) item.show(more) }
        }
        Loader {
            id: settings
            property var more: null
            width: plane.width - shell.peekX; height: plane.height
            x: (1 - shell.camX) * width + shell.peekX
            visible: x < plane.width
            active: false
            source: "rooms/SettingsRoom.qml"
            onLoaded: { item.shell = shell; if (more && item.show) item.show(more) }
        }
        Loader {
            id: todo
            property var more: null
            width: plane.width; height: plane.height - shell.peekY
            y: (-1 - shell.camY) * height
            visible: y > -height
            active: false
            source: "rooms/TodoRoom.qml"
            onLoaded: item.shell = shell
        }
        Loader {
            id: develop
            property var more: null
            width: plane.width; height: plane.height - shell.peekY
            y: (1 - shell.camY) * height + shell.peekY
            visible: y < plane.height
            active: false
            source: "rooms/DevelopRoom.qml"
            onLoaded: { item.shell = shell; if (more && item.show) item.show(more) }
        }

        Item {
            id: centre
            readonly property real away: Math.min(1, Math.max(Math.abs(shell.camX), Math.abs(shell.camY)))
            width: plane.width; height: plane.height
            x: -shell.camX * (plane.width - shell.peekX)
            y: -shell.camY * (plane.height - shell.peekY)
            scale: 1 - 0.1 * away
            transformOrigin: shell.camX < 0 ? Item.Left : shell.camX > 0 ? Item.Right : shell.camY < 0 ? Item.Top : Item.Bottom
            Rectangle { anchors.fill: parent; radius: Hyle.dp(32) * centre.away; color: Hyle.ink; border { width: centre.away > 0 ? 1 : 0; color: Hyle.outline } }
            ChatRoom {
                id: chat
                anchors.fill: parent
                shell: shell
                opacity: 1 - 0.65 * centre.away
                enabled: centre.away < 0.5
            }
            MouseArea { anchors.fill: parent; enabled: centre.away > 0.5; onClicked: shell.home(); Accessible.role: Accessible.Button; Accessible.name: qsTr("Back to the chat") }
            PinchHandler {
                target: null
                enabled: shell.room === "chat"
                onActiveChanged: if (!active) { if (activeScale < 0.8) shell.go("tree"); else if (activeScale > 1.25) shell.go("loops") }
            }
        }

        // The rooms' edges, where a hand finds them.
        Repeater {
            model: [[0, 0.5], [1, 0.5], [0.5, 0], [0.5, 1]]
            Rectangle {
                readonly property bool side: index < 2
                visible: shell.room === "chat" && centre.away === 0
                width: side ? Hyle.dp(2) : Hyle.dp(34); height: side ? Hyle.dp(34) : Hyle.dp(2); radius: Hyle.dp(1)
                color: Hyle.off
                x: modelData[0] * (plane.width - width); y: modelData[1] * (plane.height - height)
            }
        }

        DragHandler {
            id: sideways
            target: null
            yAxis.enabled: false
            enabled: shell.camY === 0 && !shell.mapOpen && !over.shown
            property real from: 0
            onActiveChanged: {
                if (active) { move.stop(); from = shell.camX; return }
                var moved = shell.camX - from
                var next = Math.abs(moved) > 0.18 ? from + (moved > 0 ? 1 : -1) : from
                shell.go(next < 0 ? "chats" : next > 0 ? "settings" : "chat")
            }
            onTranslationChanged: if (active) shell.camX = Math.max(-1, Math.min(1, Math.max(from - 1, Math.min(from + 1, from - translation.x / (plane.width - shell.peekX)))))
        }
        // Up and down belong to what scrolls, so these two start on the chat's own top and foot.
        Repeater {
            model: ["todo", "develop"]
            Item {
                width: plane.width; height: index ? Hyle.dp(26) : Hyle.dp(64)
                y: index ? plane.height - height : 0
                visible: shell.camX === 0 && shell.room === "chat"
                DragHandler {
                    target: null
                    xAxis.enabled: false
                    onActiveChanged: {
                        if (active) { move.stop(); return }
                        shell.go(Math.abs(shell.camY) > 0.15 ? modelData : "chat")
                    }
                    onTranslationChanged: if (active) shell.camY = index ? Math.max(0, Math.min(1, -translation.y / plane.height)) : Math.min(0, Math.max(-1, -translation.y / plane.height))
                }
            }
        }
    }

    Loader {
        id: deepView
        property var more: null
        width: parent.width; height: shell.usable
        opacity: shell.deep !== "" ? 1 : 0
        visible: opacity > 0
        active: shell.deep !== "" || opacity > 0
        source: shell.deep === "tree" ? "rooms/TreeRoom.qml" : shell.deep === "loops" ? "rooms/LoopsRoom.qml" : source
        onLoaded: { item.shell = shell; if (more && item.show) item.show(more); more = null }
        onMoreChanged: if (more && item && item.show && status === Loader.Ready) { item.show(more); more = null }
        Behavior on opacity { NumberAnimation { duration: 200 } }
    }

    // One page over everything: search, voice, a project's file, a chat that isn't kept.
    Rectangle { anchors.fill: over; z: 19; color: Hyle.ink; opacity: over.opacity; visible: over.visible; MouseArea { anchors.fill: parent } }
    Loader {
        id: over
        property bool shown: false
        width: parent.width; height: shell.usable
        z: 20
        y: shown ? 0 : Hyle.dp(40)
        opacity: shown ? 1 : 0
        visible: opacity > 0
        Behavior on opacity { NumberAnimation { duration: 160; onRunningChanged: if (!running && !over.shown) over.setSource("") } }
        Behavior on y { NumberAnimation { duration: 200; easing.type: Easing.OutCubic } }
        onLoaded: { item.shell = shell; item.forceActiveFocus() }
    }

    MapView {
        id: map
        anchors.fill: parent
        z: 30
        open: shell.mapOpen
        current: shell.deep !== "" ? shell.deep : shell.room
        onPicked: shell.go(room)
        onSearch: { shell.mapOpen = false; shell.open("rooms/SearchView.qml") }
        onWentAway: shell.mapOpen = false
    }

    Confirm { id: confirm; z: 80 }

    Loader {
        id: picker
        property var then: null
        anchors.fill: parent
        z: 90
        Connections {
            target: picker.item
            ignoreUnknownSignals: true
            onPicked: { var f = picker.then; picker.then = null; if (f) f(path) }
            onWentAway: picker.setSource("")
        }
    }

    // One line about what just happened, with the way back when there is one.
    Rectangle {
        id: snack
        property string act
        property var then: null
        function put(s, a, f) { words.text = s; act = a; then = f; opacity = 1; gone.interval = a ? 8000 : 4500; gone.restart() }
        z: 70
        anchors { horizontalCenter: parent.horizontalCenter; bottom: parent.bottom; bottomMargin: Hyle.dp(92) + shell.keyboard }
        width: Math.min(parent.width - Hyle.dp(32), Hyle.dp(420)); height: Math.max(Hyle.dp(52), words.height + Hyle.dp(24)); radius: Hyle.dp(26)
        color: Hyle.high
        opacity: 0; visible: opacity > 0
        Behavior on opacity { NumberAnimation { duration: 160 } }
        Say { id: words; anchors { left: parent.left; leftMargin: Hyle.dp(20); right: undo.visible ? undo.left : parent.right; rightMargin: Hyle.dp(16); verticalCenter: parent.verticalCenter } kind: "note"; color: Hyle.ink; Accessible.role: Accessible.AlertMessage }
        Say { id: undo; visible: snack.act !== ""; text: snack.act; kind: "label"; color: Hyle.dark ? "#5B45D6" : "#A593FF"; anchors { right: parent.right; rightMargin: Hyle.dp(20); verticalCenter: parent.verticalCenter } wrapMode: Text.NoWrap }
        MouseArea { anchors.fill: parent; onClicked: { if (snack.act !== "" && snack.then) snack.then(); snack.opacity = 0 } }
        Timer { id: gone; onTriggered: snack.opacity = 0 }
    }
    Connections { target: Core; onTrouble: shell.tell(sentence) }

    // Nothing works without the core, so its trouble takes the whole screen.
    Rectangle {
        anchors.fill: parent; z: 100; color: Hyle.ink
        visible: Core.failure !== ""
        MouseArea { anchors.fill: parent }
        Column {
            anchors { left: parent.left; right: parent.right; margins: Hyle.dp(32); verticalCenter: parent.verticalCenter }
            spacing: Hyle.dp(20)
            Living { width: Hyle.dp(72); busy: false; light: Hyle.off }
            Say { width: parent.width; text: Core.failure; kind: "headline" }
            Pill { text: qsTr("Start it again"); onClicked: Core.restart() }
        }
    }
    Item {
        anchors.fill: parent; z: 99
        visible: !Core.ready && Core.failure === "" && slow.done
        Timer { id: slow; property bool done: false; running: !Core.ready; interval: 700; onTriggered: done = true; onRunningChanged: if (running) done = false }
        Rectangle { anchors.fill: parent; color: Hyle.ink }
        Living { anchors.centerIn: parent; width: Hyle.dp(96) }
    }
}
