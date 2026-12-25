// SPDX-License-Identifier: GPL-3.0-or-later
import QtQuick 2.12
import Fonebrew 1.0
import "../hyle"

Scroll {
    id: page
    property var shell
    Topic { id: git; name: "git"; active: page.visible }
    readonly property var g: git.value || ({"logins": [], "keys": [], "hosts": []})
    Heading { text: qsTr("Your name in commits") }
    LinkRow { title: page.g.name || qsTr("Not set"); note: page.g.email || ""; onClicked: { nm.text = page.g.name; em.text = page.g.email; who.show() } }
    Heading { text: qsTr("Git sign-ins"); tip: qsTr("A name and an access token for a place your code lives, like GitHub or Codeberg. Kept in this app's folder and sent only there.") }
    Repeater { model: page.g.logins; LinkRow { title: modelData.host; note: modelData.name; onClicked: page.shell.ask(qsTr("Forget this sign-in?"), modelData.host, qsTr("Forget it"), function () { Core.call("git.forget", {"host": modelData.host}) }) } }
    Pill { text: qsTr("Add one"); glyph: "add"; tone: "text"; flush: true; onClicked: login.show() }
    Heading { text: qsTr("Computers"); tip: qsTr("A computer of yours that you can reach over SSH shows up as a place in the terminal, and the agent can run tests there when you say so. Fonebrew works without one.") }
    Repeater { model: page.g.hosts || []; LinkRow { title: modelData.name; note: modelData.line; onClicked: page.shell.ask(qsTr("Forget %1?").arg(modelData.name), "", qsTr("Forget it"), function () { Core.call("hosts.forget", {"id": modelData.id}) }) } }
    Pill { text: qsTr("Add one"); glyph: "add"; tone: "text"; flush: true; onClicked: host.show() }
    Sheet { id: who; parent: page.shell || page; title: qsTr("Your name in commits")
        Field { id: nm; label: qsTr("Name"); must: true } Field { id: em; label: qsTr("E-mail"); must: true; hints: Qt.ImhEmailCharactersOnly | Qt.ImhNoAutoUppercase }
        Item { width: 1; height: Hyle.dp(8) } Pill { text: qsTr("Save"); enabled: nm.text !== "" && em.text !== ""; onClicked: { who.hide(); Core.call("git.who", {"name": nm.text, "email": em.text}) } } }
    Sheet { id: login; parent: page.shell || page; title: qsTr("A Git sign-in")
        Field { id: lh; label: qsTr("Place"); must: true; hint: "github.com"; hints: Qt.ImhUrlCharactersOnly | Qt.ImhNoAutoUppercase } Field { id: ln; label: qsTr("Name"); must: true; hints: Qt.ImhNoAutoUppercase } Field { id: lt; label: qsTr("Access token"); must: true; secret: true }
        Item { width: 1; height: Hyle.dp(8) } Pill { text: qsTr("Save"); enabled: lh.text !== "" && lt.text !== ""; onClicked: { login.hide(); Core.call("git.login", {"host": lh.text, "name": ln.text, "token": lt.text}); lt.text = "" } } }
    Sheet { id: host; parent: page.shell || page; title: qsTr("A computer over SSH")
        Field { id: hh; label: qsTr("Address"); must: true; hint: "192.168.1.20"; hints: Qt.ImhUrlCharactersOnly | Qt.ImhNoAutoUppercase } Field { id: hu; label: qsTr("User"); must: true; hints: Qt.ImhNoAutoUppercase } Field { id: hp; label: qsTr("Port"); text: "22"; hints: Qt.ImhDigitsOnly } Field { id: hs; label: qsTr("Password"); secret: true } 
        Item { width: 1; height: Hyle.dp(8) } Pill { text: qsTr("Look at it"); enabled: hh.text !== "" && hu.text !== ""; onClicked: Core.call("hosts.add", {"address": hh.text, "user": hu.text, "port": parseInt(hp.text) || 22, "password": hs.text}, function (r) { host.hide(); hs.text = ""; page.shell.ask(qsTr("Is this your computer?"), qsTr("It shows this fingerprint: %1").arg(r.fingerprint), qsTr("Trust it"), function () { Core.call("hosts.trust", {"id": r.id}) }) }, function (s) { hh.wrong = s }) } }
}
