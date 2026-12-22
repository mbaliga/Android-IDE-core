// SPDX-License-Identifier: GPL-3.0-or-later
// A file from another app, through Ubuntu Touch's own picker. A confined app sees no other files.
import QtQuick 2.12
import Lomiri.Components 1.3
import Lomiri.Content 1.3

Item {
    id: pick
    property string kind: "any"
    property var transfer: null
    signal picked(string path)
    signal wentAway()
    anchors.fill: parent
    ContentPeerPicker {
        anchors.fill: parent
        showTitle: true
        contentType: pick.kind === "image" ? ContentType.Pictures : pick.kind === "document" ? ContentType.Documents : ContentType.All
        handler: ContentHandler.Source
        onPeerSelected: { peer.selectionType = ContentTransfer.Single; pick.transfer = peer.request() }
        onCancelPressed: pick.wentAway()
    }
    Connections {
        target: pick.transfer
        ignoreUnknownSignals: true
        onStateChanged: {
            if (pick.transfer.state === ContentTransfer.Charged) {
                var items = pick.transfer.items
                if (items.length > 0) pick.picked(Phone.localPath(items[0].url))
                pick.transfer.state = ContentTransfer.Collected
                pick.wentAway()
            } else if (pick.transfer.state === ContentTransfer.Aborted) pick.wentAway()
        }
    }
}
