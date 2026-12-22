// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import QtQuick.Window 2.12
import Fonebrew 1.0
import "hyle"

Window {
    id: win
    width: Hyle.dp(390); height: Hyle.dp(844)
    minimumWidth: Hyle.dp(300)
    visible: true
    title: "Fonebrew"
    color: Hyle.ink

    readonly property real keyboard: Qt.inputMethod.visible ? Math.min(Qt.inputMethod.keyboardRectangle.height / Screen.devicePixelRatio, height * 0.6) : 0

    Component.onCompleted: { Hyle.unit = Phone.unit; Hyle.mono = Phone.mono }

    Topic {
        id: look
        name: "look"
        onValueChanged: {
            if (!value) return
            Hyle.dark = value.dark !== false
            Hyle.accent = value.accent || "#8E7BFF"
            Hyle.ground = value.ground || {}
        }
    }

    // While something is being worked out the screen stays on: Ubuntu Touch pauses an app whose screen is off.
    Topic { id: work; name: "work" }
    Loader {
        active: Phone.lomiri && !!work.value && work.value.busy === true
        source: "lomiri/StayAwake.qml"
    }

    // On a tablet the rooms keep a width that reads well, in the middle.
    Shell { id: shell; width: Math.min(parent.width, Hyle.dp(760)); height: parent.height; anchors.horizontalCenter: parent.horizontalCenter; clip: width < parent.width; keyboard: win.keyboard; work: work.value || ({}) }

    onClosing: Core.call("session.leave", {})
}
