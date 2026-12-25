// SPDX-License-Identifier: GPL-3.0-or-later
// Hyle's values as Fonebrew uses them (theme/Color.kt and Type.kt in the Compose app), at runtime so
// the ground and the accent can change. Radium is work on this phone, alien blue is the cloud.
pragma Singleton
import QtQuick 2.12

QtObject {
    id: hyle

    // Ubuntu Touch gives apps the size of its grid unit; one is 8 dp.
    property real unit: 1
    function dp(n) { return Math.round(n * unit) }

    property bool dark: true
    property color accent: "#8E7BFF"
    property var ground: ({})
    function of(name, dark_, light_) { return ground[name] ? ground[name] : (dark ? dark_ : light_) }

    readonly property color ink: of("ink", "#0E0F12", "#F9F9F9")
    readonly property color raised: of("raised", "#16181D", "#FFFFFF")
    readonly property color inset: of("inset", "#20242B", "#EEF0F4")
    readonly property color outline: of("outline", "#262A31", "#D5D7DB")
    readonly property color hairline: dark ? "#24ECEDEF" : "#1F2F3238"
    readonly property color high: of("textHigh", "#ECEDEF", "#1A1C1F")
    readonly property color mid: of("textMid", "#9CA3AF", "#5A5E66")
    readonly property color off: of("textDisabled", "#4A4E57", "#A9ADB5")
    readonly property color violet: dark || String(accent) !== "#8e7bff" ? accent : "#5B45D6"
    readonly property color violetPressed: Qt.darker(violet, 1.25)
    readonly property color violetDim: Qt.rgba(violet.r, violet.g, violet.b, 0.2)
    readonly property color radium: "#CCEC75"
    readonly property color alien: "#3ED4FF"
    readonly property color warning: "#F78819"
    readonly property color danger: dark ? "#FF6B66" : "#C4201B"
    readonly property color success: dark ? "#3AB700" : "#009828"

    // Black or white, whichever reads better on `c`.
    function on(c) {
        c = Qt.lighter(c, 1)
        function lin(v) { return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin(c.r) + 0.7152 * lin(c.g) + 0.0722 * lin(c.b) > 0.179 ? "#0E0F12" : "#FFFFFF"
    }

    readonly property string face: "Plus Jakarta Sans"
    property string mono: "Ubuntu Mono"

    // name: [size, line height, weight]
    readonly property var type: ({
        "display": [30, 36, Font.Medium],
        "headline": [24, 30, Font.DemiBold],
        "room": [22, 28, Font.Medium],
        "title": [16, 22, Font.DemiBold],
        "subtitle": [14, 20, Font.DemiBold],
        "body": [16, 24, Font.Normal],
        "note": [14, 20, Font.Normal],
        "small": [12, 16, Font.Normal],
        "label": [14, 20, Font.DemiBold]
    })

    readonly property var cells: ({
        "centre": [46, 54, 48, 52], "left": [52, 40, 44, 54], "right": [42, 54, 52, 44],
        "top": [54, 48, 40, 44], "bottom": [42, 44, 52, 50],
        "S": [46, 54, 48, 52], "M": [52, 48, 54, 46], "L": [47, 53, 46, 54], "XL": [53, 47, 52, 48]
    })

    readonly property var glyphs: ({
        "add": "M12 5v14M5 12h14",
        "close": "M6 6l12 12M18 6L6 18",
        "back": "M14.5 5.5L8 12l6.5 6.5",
        "down": "M7 10l5 5 5-5",
        "up": "M7 14l5-5 5 5",
        "forward": "M9.5 5.5L16 12l-6.5 6.5",
        "send": "M12 19V5M6 11l6-6 6 6",
        "stop": "M8 8h8v8H8z",
        "mic": "M12 4a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1-5 0v-5A2.5 2.5 0 0 1 12 4zM6 11.5a6 6 0 0 0 12 0M12 17.5V21",
        "micOff": "M12 4a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1-5 0v-5A2.5 2.5 0 0 1 12 4zM6 11.5a6 6 0 0 0 12 0M12 17.5V21M4.5 4.5l15 15",
        "talk": "M5 10v4M9 7v10M13 4.5v15M17 8v8M21 10.5v3",
        "speak": "M5 10v4h3l4 3.5v-11L8 10zM15.5 9.5a4 4 0 0 1 0 5M18 7a7.5 7.5 0 0 1 0 10",
        "search": "M10.5 5a5.5 5.5 0 1 1 0 11 5.5 5.5 0 0 1 0-11zM15 15l4.5 4.5",
        "more": "M6 11.9v.2M12 11.9v.2M18 11.9v.2",
        "copy": "M9 9h10v10H9zM5 15V5h10",
        "undo": "M9 6.5L4.5 11 9 15.5M4.5 11H14a4.5 4.5 0 0 1 0 9h-2.5",
        "redo": "M15 6.5l4.5 4.5-4.5 4.5M19.5 11H10a4.5 4.5 0 0 0 0 9h2.5",
        "retry": "M19 12a7 7 0 1 1-2.2-5.1M19 4v4h-4",
        "info": "M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16zM12 11v5M12 8v.1",
        "document": "M7 3.5h7l4 4V20.5H7zM14 3.5v4h4",
        "loop": "M8 7h7a4 4 0 0 1 4 4v1M16 17H9a4 4 0 0 1-4-4v-1M16.5 9.5L19 12l2.5-2.5M7.5 14.5L5 12l-2.5 2.5",
        "play": "M8 5l11 7-11 7z",
        "edit": "M5 19l1-4L16 5l3 3L9 18z",
        "delete": "M5 7h14M10 7V5h4v2M7 7l1 12h8l1-12",
        "image": "M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 5M15.5 9v.1",
        "bookmark": "M7 4h10v16l-5-4-5 4z",
        "pause": "M9 6v12M15 6v12",
        "check": "M5 12.5l4.5 4.5L19 7.5",
        "filter": "M4 7h16M7 12h10M10 17h4",
        "tree": "M7 4v16M7 9h6a4 4 0 0 0 4-4M7 15h6a4 4 0 0 1 4 4",
        "globe": "M12 4a8 8 0 1 1 0 16 8 8 0 0 1 0-16zM4 12h16M12 4c5 5 5 11 0 16M12 4c-5 5-5 11 0 16",
        "cell": "M12 3.5c5 0 8.5 3.5 8.5 8.5s-3.5 8.5-8.5 8.5S3.5 17 3.5 12 7 3.5 12 3.5zM12 3.5v5M12 15.5v5M3.5 12h5M15.5 12h5M12 8.5c2 0 3.5 1.5 3.5 3.5s-1.5 3.5-3.5 3.5S8.5 14 8.5 12 10 8.5 12 8.5z",
        "good": "M5 11l7-6 7 6M12 5v14",
        "bad": "M5 13l7 6 7-6M12 19V5"
    })
}
