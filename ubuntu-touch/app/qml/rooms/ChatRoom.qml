// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

FocusScope {
    id: room
    property var shell
    readonly property var chat: topic.value || ({"steps": [], "docs": [], "attachments": [], "voices": []})
    readonly property bool writing: chat.writing === true
    property string stream: ""

    Topic {
        id: topic
        name: "chat"
        onValueChanged: {
            if (!room.writing) room.stream = ""
            if (value && value.givenBack) { write.text = value.givenBack; Core.call("chat.tookBack", {}) }
            if (value && value.chat !== room.shownChat) { room.shownChat = value.chat; write.text = value.draft || ""; list.toEnd() }
        }
        onSaid: { if (piece.start) room.stream = ""; room.stream += piece.text || ""; if (list.follow) list.toEnd() }
    }
    property string shownChat: "\u0000"
    Topic { id: sizes; name: "sizes"; active: room.chat.needsModel === true }

    function send() {
        var t = write.text.trim()
        if (t === "" && room.chat.attachments.length === 0) return
        if (room.chat.waits) { models.show(); return }
        list.follow = true
        Core.call("chat.send", {"text": t})
        write.text = ""
    }

    // ---- who you are, what this is, where to go
    Item {
        id: head
        width: parent.width; height: Hyle.dp(64)
        Item {
            id: me
            x: Hyle.dp(18); width: Hyle.dp(44); height: width; anchors.verticalCenter: parent.verticalCenter
            Rectangle { anchors.fill: parent; radius: width / 2; color: Hyle.inset }
            Say { anchors.centerIn: parent; text: qsTr("Me"); kind: "label"; font.pixelSize: Hyle.dp(12) }
            Tap { anchors.fill: parent; says: qsTr("Me: accounts and use"); onClicked: room.shell.go("settings", {"tab": "general", "page": "me"}) }
        }
        Column {
            anchors { left: me.right; leftMargin: Hyle.dp(12); right: tools.left; verticalCenter: parent.verticalCenter }
            Say { width: parent.width; text: room.chat.title || qsTr("New chat"); kind: "title"; font.weight: Font.Medium; wrapMode: Text.NoWrap; elide: Text.ElideRight }
            Row {
                spacing: Hyle.dp(6)
                Rectangle { visible: room.chat.place === "here" || room.chat.place === "cloud"; width: Hyle.dp(7); height: width; radius: width / 2; anchors.verticalCenter: parent.verticalCenter; color: room.chat.place === "cloud" ? Hyle.alien : Hyle.radium }
                Say { text: room.chat.modelLine || qsTr("No model yet"); kind: "small"; color: Hyle.mid; wrapMode: Text.NoWrap; elide: Text.ElideRight; width: Math.min(implicitWidth, head.width - Hyle.dp(230)) }
                Icon { glyph: "down"; size: Hyle.dp(14); color: Hyle.mid; anchors.verticalCenter: parent.verticalCenter }
            }
        }
        Tap { anchors { left: me.right; right: tools.left; top: parent.top; bottom: parent.bottom; leftMargin: Hyle.dp(4) } corner: Hyle.dp(16); says: qsTr("Choose who answers. Now: %1").arg(room.chat.modelLine || qsTr("nobody")); onClicked: models.show() }
        Row {
            id: tools
            anchors { right: parent.right; rightMargin: Hyle.dp(10); verticalCenter: parent.verticalCenter }
            GlyphButton { glyph: "more"; says: qsTr("More for this chat"); onClicked: more.show() }
            GlyphButton { glyph: "cell"; glyphSize: Hyle.dp(24); says: qsTr("Map of rooms"); onClicked: room.shell.mapOpen = true }
        }
    }

    // ---- the conversation
    ListView {
        id: list
        anchors { top: head.bottom; left: parent.left; right: parent.right; bottom: foot.top }
        clip: true
        spacing: Hyle.dp(18)
        topMargin: Hyle.dp(8); bottomMargin: Hyle.dp(16)
        cacheBuffer: Hyle.dp(1200)
        property bool follow: true
        function toEnd() { follow = true; settle.restart() }
        Timer { id: settle; interval: 16; onTriggered: list.positionViewAtEnd() }
        onMovementEnded: follow = atYEnd || contentY + height > contentHeight - Hyle.dp(80)
        onContentHeightChanged: if (follow && !moving) settle.restart()
        onHeightChanged: if (follow) settle.restart()
        model: KeyedModel { source: room.chat.steps; onSourceChanged: if (list.follow) list.toEnd() }
        delegate: Message { width: list.width; shell: room.shell; row: model.row; last: index === list.count - 1; busy: room.writing; onMenu: { message.of = row; message.show() } }
        footer: Item {
            width: list.width
            height: live.visible || voices.visible || trouble.visible ? foots.height + Hyle.dp(18) : 0
            Column {
                id: foots
                y: list.count > 0 ? Hyle.dp(18) : 0
                x: Hyle.dp(24); width: parent.width - Hyle.dp(48); spacing: Hyle.dp(12)
                Column {
                    id: voices
                    visible: (room.chat.voices || []).length > 0
                    width: parent.width; spacing: Hyle.dp(14)
                    Repeater {
                        model: room.chat.voices || []
                        Column {
                            width: voices.width; spacing: Hyle.dp(4)
                            Row { spacing: Hyle.dp(8); Living { width: Hyle.dp(16); busy: !modelData.done; walls: false; light: room.chat.place === "cloud" ? Hyle.alien : Hyle.radium }
                                Say { text: modelData.name; kind: "subtitle" } }
                            Say { width: parent.width; text: modelData.text; kind: "note" }
                        }
                    }
                    Pill { visible: !room.writing; text: qsTr("Bring them together"); tone: "secondary"; onClicked: Core.call("council.merge", {}) }
                }
                Column {
                    id: live
                    visible: room.writing && !voices.visible
                    width: parent.width; spacing: Hyle.dp(8)
                    Row {
                        spacing: Hyle.dp(10)
                        Living { width: Hyle.dp(24); light: room.chat.place === "cloud" ? Hyle.alien : Hyle.radium }
                        Say { visible: room.stream === ""; text: room.chat.phase === "loading" ? qsTr("Waking the model") : room.chat.phase === "deciding" ? qsTr("Choosing who answers") : qsTr("Reading"); kind: "note"; color: Hyle.mid; anchors.verticalCenter: parent.verticalCenter }
                    }
                    Say { width: parent.width; visible: text !== ""; text: room.stream }
                }
                Row {
                    id: trouble
                    visible: !room.writing && (!!room.chat.error || room.chat.canRetry === true)
                    width: parent.width; spacing: Hyle.dp(12)
                    Say { text: room.chat.error || qsTr("This has no answer yet."); kind: "note"; color: room.chat.error ? Hyle.danger : Hyle.mid; width: parent.width - again.width - parent.spacing; anchors.verticalCenter: parent.verticalCenter }
                    Pill { id: again; text: room.chat.canRetry ? qsTr("Answer it") : qsTr("Fine"); tone: "secondary"; onClicked: Core.call(room.chat.canRetry ? "chat.answer" : "chat.clearError", {}) }
                }
            }
        }
    }

    // A small line that shows where in a long chat you are.
    Rectangle {
        anchors { right: parent.right; rightMargin: Hyle.dp(8); top: list.top; bottom: list.bottom }
        visible: list.contentHeight > list.height && list.moving
        width: 1; color: Hyle.outline
        Rectangle { width: Hyle.dp(3); height: width * 3; radius: width / 2; x: -Hyle.dp(1); color: Hyle.high; y: list.visibleArea.yPosition * (parent.height - height) / Math.max(0.001, 1 - list.visibleArea.heightRatio) }
    }

    // ---- nothing said yet
    Loader {
        anchors { left: parent.left; right: parent.right; margins: Hyle.dp(24); verticalCenter: list.verticalCenter }
        active: list.count === 0 && !room.writing && topic.known
        sourceComponent: room.chat.needsModel ? first : blank
    }
    Component { id: first; ModelSizes { shell: room.shell; offer: sizes.value || ({"choices": []}) } }
    Component {
        id: blank
        Column {
            spacing: Hyle.dp(12)
            Say { width: parent.width; text: qsTr("What shall we make?"); kind: "display" }
            Repeater {
                model: room.chat.pickUp || []
                LinkRow { title: modelData.title; note: modelData.line; onClicked: Core.call("chat.open", {"id": modelData.id}) }
            }
        }
    }

    // ---- what you write with
    Column {
        id: foot
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; bottomMargin: Hyle.dp(14) }
        spacing: Hyle.dp(4)
        Item {
            visible: !!room.chat.suggestion
            width: parent.width; height: visible ? sug.height + Hyle.dp(16) : 0
            Panel {
                id: sug
                x: Hyle.dp(12); width: parent.width - Hyle.dp(24)
                Say { width: parent.width; text: room.chat.suggestion ? room.chat.suggestion.line : ""; kind: "note" }
                Flow {
                    width: parent.width; spacing: Hyle.dp(4)
                    Pill { text: room.chat.suggestion ? qsTr("Send to %1").arg(room.chat.suggestion.to) : ""; accent: Hyle.alien; onClicked: Core.call("chat.toCloud", {}) }
                    Pill { visible: !!room.chat.suggestion && !!room.chat.suggestion.here; text: qsTr("Answer here"); tone: "secondary"; onClicked: Core.call("chat.stayHere", {}) }
                    Pill { text: qsTr("Not now"); tone: "text"; flush: true; onClicked: Core.call("chat.dropSuggestion", {}) }
                }
            }
        }
        Repeater {
            model: room.chat.docs || []
            Item {
                width: foot.width; height: Hyle.dp(44)
                Icon { id: di; x: Hyle.dp(24); glyph: "document"; size: Hyle.dp(18); color: Hyle.mid; anchors.verticalCenter: parent.verticalCenter }
                Say { text: modelData.title; kind: "note"; anchors { left: di.right; leftMargin: Hyle.dp(10); right: dx.left; verticalCenter: parent.verticalCenter } elide: Text.ElideRight; wrapMode: Text.NoWrap }
                GlyphButton { id: dx; glyph: "close"; glyphSize: Hyle.dp(16); tint: Hyle.mid; says: qsTr("Take %1 off this chat").arg(modelData.title); anchors { right: parent.right; rightMargin: Hyle.dp(12); verticalCenter: parent.verticalCenter } onClicked: Core.call("chat.removeDocument", {"id": modelData.id}) }
            }
        }
        Flow {
            visible: (room.chat.attachments || []).length > 0
            x: Hyle.dp(24); width: parent.width - Hyle.dp(48); spacing: Hyle.dp(8)
            Repeater {
                model: room.chat.attachments || []
                Item {
                    width: Hyle.dp(64); height: width
                    Image { anchors.fill: parent; source: "file://" + modelData.path; fillMode: Image.PreserveAspectCrop; sourceSize.width: Hyle.dp(128); asynchronous: true }
                    GlyphButton { size: Hyle.dp(32); glyphSize: Hyle.dp(14); fill: Hyle.ink; glyph: "close"; says: qsTr("Remove this picture"); anchors { right: parent.right; top: parent.top; margins: -Hyle.dp(6) } onClicked: Core.call("chat.removePicture", {"id": modelData.id}) }
                }
            }
        }
        Item {
            visible: !!room.chat.note
            width: parent.width; height: visible ? Hyle.dp(44) : 0
            Say { text: room.chat.note || ""; kind: "note"; anchors { left: parent.left; leftMargin: Hyle.dp(24); right: get.left; verticalCenter: parent.verticalCenter } wrapMode: Text.NoWrap; elide: Text.ElideRight }
            Pill { id: get; text: qsTr("Get one"); tone: "text"; flush: true; visible: room.chat.waits === true; anchors { right: parent.right; rightMargin: Hyle.dp(8); verticalCenter: parent.verticalCenter } onClicked: models.show() }
        }
        Rectangle {
            id: capsule
            x: Hyle.dp(12); width: parent.width - Hyle.dp(24)
            height: Math.max(Hyle.dp(60), Math.min(write.contentHeight, Hyle.dp(150)) + Hyle.dp(36)); radius: Hyle.dp(30)
            color: Hyle.raised
            GlyphButton { id: plus; glyph: "add"; says: qsTr("Add to this message"); anchors { left: parent.left; bottom: parent.bottom; margins: Hyle.dp(6) } onClicked: add.show() }
            Flickable {
                id: wf
                anchors { left: plus.right; right: mic.left; top: parent.top; bottom: parent.bottom; leftMargin: Hyle.dp(6); rightMargin: Hyle.dp(4); topMargin: Hyle.dp(18); bottomMargin: Hyle.dp(16) }
                clip: true; contentHeight: write.contentHeight; boundsBehavior: Flickable.StopAtBounds
                TextEdit {
                    id: write
                    width: wf.width
                    font { family: Hyle.face; pixelSize: Hyle.dp(16) }
                    color: Hyle.high; selectionColor: Hyle.violet; selectedTextColor: Hyle.on(Hyle.violet)
                    wrapMode: TextEdit.Wrap; selectByMouse: true; textFormat: TextEdit.PlainText
                    Accessible.role: Accessible.EditableText; Accessible.name: qsTr("Message")
                    cursorDelegate: Rectangle { width: Hyle.dp(2); color: Hyle.violet; visible: write.cursorVisible }
                    onCursorRectangleChanged: { if (cursorRectangle.y + cursorRectangle.height > wf.contentY + wf.height) wf.contentY = cursorRectangle.y + cursorRectangle.height - wf.height; else if (cursorRectangle.y < wf.contentY) wf.contentY = cursorRectangle.y }
                    onTextChanged: keep.restart()
                    // On a keyboard Return sends, and Shift with Return starts a new line.
                    Keys.onReturnPressed: { if (event.modifiers & Qt.ShiftModifier || Qt.inputMethod.visible) event.accepted = false; else room.send() }
                    Timer { id: keep; interval: 600; onTriggered: Core.call("chat.keepDraft", {"chat": room.chat.chat || "", "text": write.text}) }
                    Say { visible: write.text === "" && write.preeditText === ""; text: room.chat.waits ? qsTr("Write now, send later") : room.chat.mode === "council" ? qsTr("Ask the council") : qsTr("Message"); color: Hyle.mid; wrapMode: Text.NoWrap; width: write.width; elide: Text.ElideRight; lineHeightMode: Text.ProportionalHeight; lineHeight: 1 }
                }
                MouseArea { anchors.fill: parent; enabled: !write.activeFocus; onClicked: { write.forceActiveFocus(); Qt.inputMethod.show() } }
            }
            GlyphButton { id: mic; glyph: write.text === "" ? "talk" : "mic"; says: qsTr("Talk"); visible: room.chat.canTalk === true; width: visible ? size : 0; anchors { right: go.left; bottom: parent.bottom; bottomMargin: Hyle.dp(6) } onClicked: room.shell.open("rooms/VoiceView.qml") }
            GlyphButton {
                id: go
                readonly property bool ready: write.text.trim() !== "" || room.chat.attachments.length > 0
                glyph: room.writing ? "stop" : "send"
                says: room.writing ? qsTr("Stop writing") : qsTr("Send")
                fill: room.writing ? Hyle.high : ready && !room.chat.waits ? Hyle.violet : Hyle.inset
                tint: room.writing ? Hyle.ink : ready && !room.chat.waits ? Hyle.on(Hyle.violet) : Hyle.off
                anchors { right: parent.right; bottom: parent.bottom; margins: Hyle.dp(6) }
                onClicked: room.writing ? Core.call("chat.stop", {}) : room.send()
            }
        }
    }

    // ---- sheets
    ModelSheet { id: models; shell: room.shell; keyboard: 0; parent: room }
    Sheet {
        id: add
        parent: room
        MenuRow { glyph: "document"; text: qsTr("A document"); note: qsTr("The chat answers from it"); onClicked: { add.hide(); room.shell.open("rooms/Documents.qml", {"toChat": true}) } }
        MenuRow { glyph: "image"; text: qsTr("A picture"); enabled: room.chat.seesPictures === true; note: enabled ? "" : qsTr("The model in this chat can't look at pictures"); onClicked: { add.hide(); room.shell.pickFile("image", function (p) { Core.call("chat.addPicture", {"path": p}) }) } }
        MenuRow { glyph: "globe"; text: qsTr("Look on the web"); chosen: room.chat.searching === true; enabled: room.chat.canSearch === true; note: enabled ? qsTr("Its provider searches for it") : qsTr("Only some cloud models can"); onClicked: Core.call("chat.toggleSearch", {}) }
        MenuRow { glyph: "talk"; text: qsTr("Who answers"); note: room.chat.mode === "council" ? qsTr("A council, one model with several voices") : room.chat.mode === "models" ? qsTr("A council of different models") : qsTr("One voice"); onClicked: { add.hide(); council.show() } }
        MenuRow { glyph: "edit"; text: qsTr("Say it better"); note: qsTr("A model rewrites what you typed, for you to accept"); enabled: write.text !== ""; onClicked: { add.hide(); Core.call("chat.refine", {"text": write.text}, function (r) { if (r && r.text) { var was = write.text; write.text = r.text; room.shell.tell(qsTr("Rewritten"), qsTr("Undo"), function () { write.text = was }) } }) } }
    }
    Sheet {
        id: council
        parent: room
        title: qsTr("Who answers")
        property var costs: ({})
        MenuRow { text: qsTr("One voice"); chosen: room.chat.mode === "single"; onClicked: { council.hide(); Core.call("chat.mode", {"mode": "single"}) } }
        MenuRow { text: qsTr("A council of voices"); note: council.costs.voices || qsTr("One model, several points of view"); chosen: room.chat.mode === "council"; onClicked: { council.hide(); Core.call("chat.mode", {"mode": "council"}) } }
        MenuRow { text: qsTr("A council of models"); note: council.costs.models || qsTr("Every model you have answers"); chosen: room.chat.mode === "models"; onClicked: { council.hide(); Core.call("chat.mode", {"mode": "models"}) } }
        LinkRow { title: qsTr("The voices"); value: qsTr("Names and instructions"); onClicked: { council.hide(); room.shell.open("rooms/Voices.qml") } }
        onOpenChanged: if (open) Core.call("chat.costs", {}, function (r) { council.costs = r }); else if (room.chat.branchFor) room.shell.ask(qsTr("Start a new branch?"), qsTr("Who answers is settled once a chat has begun. This carries on in a branch, with a summary of what was said."), qsTr("Branch"), function () { Core.call("chat.confirmMode", {}) })
    }
    Connections {
        target: topic
        onValueChanged: if (topic.value && topic.value.branchFor && !council.open && !room.asked) { room.asked = true; room.shell.ask(qsTr("Start a new branch?"), qsTr("Who answers is settled once a chat has begun. This carries on in a branch, with a summary of what was said."), qsTr("Branch"), function () { room.asked = false; Core.call("chat.confirmMode", {}) }) } else if (topic.value && !topic.value.branchFor) room.asked = false
    }
    property bool asked: false
    Sheet {
        id: more
        parent: room
        title: room.chat.title || qsTr("New chat")
        MenuRow { glyph: "add"; text: qsTr("New chat"); onClicked: { more.hide(); Core.call("chat.new", {}) } }
        MenuRow { glyph: "bookmark"; text: room.chat.kept ? qsTr("Take the bookmark off") : qsTr("Bookmark this chat"); visible: list.count > 0; onClicked: { more.hide(); Core.call("chats.keep", {"id": room.chat.chat, "on": !room.chat.kept}) } }
        MenuRow { glyph: "tree"; text: qsTr("See it as a tree"); visible: list.count > 0; onClicked: { more.hide(); room.shell.go("tree") } }
        MenuRow { glyph: "loop"; text: qsTr("Make a loop from this chat"); visible: list.count > 1; onClicked: { more.hide(); room.shell.go("loops", {"fromChat": room.chat.chat}) } }
        MenuRow { glyph: "filter"; text: qsTr("Make it shorter for the model"); note: room.chat.room || ""; visible: list.count > 2; onClicked: { more.hide(); room.shell.open("rooms/Compact.qml") } }
        MenuRow { glyph: "info"; text: qsTr("Cloud limit for this chat"); note: room.chat.spend || ""; onClicked: { more.hide(); limit.show() } }
        MenuRow { glyph: "document"; text: qsTr("Write it down as a record"); note: qsTr("An open file with every turn and who answered"); visible: list.count > 0; onClicked: { more.hide(); Core.call("chat.record", {}, function (r) { room.shell.sendFile(r.path, "document") }) } }
        MenuRow { glyph: "micOff"; text: qsTr("Incognito chat"); note: qsTr("Nothing of it is kept"); onClicked: { more.hide(); room.shell.open("rooms/IncognitoView.qml") } }
    }
    Sheet {
        id: limit
        parent: room
        title: qsTr("Cloud limit")
        Say { width: parent.width; text: qsTr("This chat stops asking the cloud when it gets here. Models on this phone are never limited."); kind: "note"; color: Hyle.mid }
        Item { width: 1; height: Hyle.dp(8) }
        Field { id: most; label: qsTr("Most tokens"); hints: Qt.ImhDigitsOnly; hint: qsTr("No limit"); text: room.chat.limit ? String(room.chat.limit) : "" }
        ToggleRow { id: every; title: qsTr("For every chat"); onTurned: every.on = on }
        Pill { text: qsTr("Set it"); onClicked: { limit.hide(); Core.call("chat.limit", {"tokens": parseInt(most.text) || 0, "every": every.on}) } }
    }
    Sheet {
        id: message
        property var of: ({})
        parent: room
        MenuRow { glyph: "copy"; text: qsTr("Copy"); onClicked: { message.hide(); Phone.copy(message.of.text); room.shell.tell(qsTr("Copied")) } }
        MenuRow { glyph: "retry"; visible: message.of.who === "model"; text: qsTr("Answer it again"); note: qsTr("The first answer stays, beside the new one"); onClicked: { message.hide(); Core.call("chat.again", {"id": message.of.id}) } }
        MenuRow { glyph: "tree"; text: qsTr("Branch from here"); onClicked: { message.hide(); Core.call("chat.branch", {"id": message.of.id}); room.shell.tell(qsTr("What you write next starts a branch")) } }
        MenuRow { glyph: "undo"; text: qsTr("Go back to here"); onClicked: { message.hide(); Core.call("chat.rewind", {"id": message.of.id}) } }
        MenuRow { glyph: "good"; visible: message.of.who === "model"; text: qsTr("Good answer"); chosen: message.of.verdict > 0; onClicked: { message.hide(); Core.call("chat.verdict", {"id": message.of.id, "grade": message.of.verdict > 0 ? 0 : 1}) } }
        MenuRow { glyph: "bad"; visible: message.of.who === "model"; text: qsTr("Poor answer"); chosen: message.of.verdict < 0; onClicked: { message.hide(); Core.call("chat.verdict", {"id": message.of.id, "grade": message.of.verdict < 0 ? 0 : -1}) } }
        MenuRow { glyph: "check"; text: qsTr("Always keep this when shortening"); chosen: message.of.must === true; onClicked: { message.hide(); Core.call("chat.must", {"id": message.of.id}) } }
        MenuRow { glyph: "add"; text: qsTr("Make it a to-do"); onClicked: { message.hide(); Core.call("chat.toTask", {"id": message.of.id}, function () { room.shell.tell(qsTr("Added to your to-dos"), qsTr("See it"), function () { room.shell.go("todo") }) }) } }
    }
}
