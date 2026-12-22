// SPDX-License-Identifier: GPL-3.0-or-later
// Hands a file to another app, chosen in Ubuntu Touch's own picker.
import QtQuick 2.12
import Lomiri.Components 1.3
import Lomiri.Content 1.3

Item {
    id: send
    property string path
    property string kind: "any"
    signal wentAway()
    anchors.fill: parent
    Component { id: item; ContentItem {} }
    ContentPeerPicker {
        anchors.fill: parent
        showTitle: true
        contentType: send.kind === "image" ? ContentType.Pictures : send.kind === "document" ? ContentType.Documents : ContentType.All
        handler: ContentHandler.Destination
        onPeerSelected: {
            var t = peer.request()
            if (t) { t.items = [item.createObject(send, {"url": "file://" + send.path})]; t.state = ContentTransfer.Charged }
            send.wentAway()
        }
        onCancelPressed: send.wentAway()
    }
}
