// SPDX-License-Identifier: GPL-3.0-or-later
import XCTest

/// Walks through every room as a person would and keeps a picture of each, with a model that repeats what it is told.
final class Tour: XCTestCase {
    private let app = XCUIApplication()
    private var n = 0
    override func setUp() { continueAfterFailure = true }

    private func start(_ more: [String] = []) { app.launchArguments = ["-tour", "-fresh"] + more; app.launch(); XCTAssert(app.buttons["map"].waitForExistence(timeout: 40)) }
    private func snap(_ name: String) {
        usleep(900_000); n += 1; let shot = XCUIScreen.main.screenshot(); let a = XCTAttachment(screenshot: shot); a.name = name; a.lifetime = .keepAlways; add(a)
        if let to = ProcessInfo.processInfo.environment["PICTURES"] { try? shot.pngRepresentation.write(to: URL(fileURLWithPath: to).appendingPathComponent(name + ".png")) }
    }
    private func tap(_ name: String, _ wait: TimeInterval = 10) {
        let b = app.buttons[name].firstMatch; if b.waitForExistence(timeout: wait) { b.tap(); return }
        let t = app.staticTexts[name].firstMatch; if t.waitForExistence(timeout: 2) { t.tap(); return }
        XCTFail("no \(name) here")
    }
    private func go(_ room: String) { tap("map"); tap(room) }

    func testChat() {
        start(); snap("01 New chat")
        tap("map"); snap("02 Map"); tap("Close the map")
        app.buttons.containing(NSPredicate(format: "label CONTAINS 'Pick a size'")).firstMatch.tap(); snap("03 Who answers")
        app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'On this phone'")).firstMatch.tap()
        let box = app.textViews["box"].exists ? app.textViews["box"] : app.textFields["box"]
        XCTAssert(box.waitForExistence(timeout: 10)); box.tap(); box.typeText("Plan a **quiet** Sunday:\n- a walk\n- soup"); snap("04 Writing"); tap("Send")
        XCTAssert(app.buttons["Read aloud"].waitForExistence(timeout: 30)); snap("05 Answer")
        tap("More"); snap("06 What you can do with an answer"); tap("Close")
        tap("Try again"); XCTAssert(app.staticTexts["2 of 2"].waitForExistence(timeout: 30)); snap("07 Two answers")
        go("Tree"); snap("08 Tree"); go("Chats"); snap("09 Conversations")
        go("Search"); let f = app.textFields["search"]; XCTAssert(f.waitForExistence(timeout: 5)); f.typeText("sunday"); sleep(2); snap("10 Search")
    }

    func testRooms() {
        start()
        go("Product"); let t = app.textFields["todo"]; t.tap(); t.typeText("Call the clockmaker\n"); t.tap(); t.typeText("Order marmalade\n"); snap("11 To-do")
        go("Loops"); snap("12 Loops"); app.swipeUp(); tap("From a ready one"); snap("13 Ready loops")
        app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'weigh'")).firstMatch.tap(); XCTAssert(app.buttons["Start"].waitForExistence(timeout: 15)); snap("14 Before a loop runs"); tap("Close")
        go("Develop"); snap("15 Projects"); tap("Try the agent on a small example, A tiny project with one thing to mend"); XCTAssert(app.buttons["No changes"].waitForExistence(timeout: 30)); snap("16 Files")
        tap("Agent"); snap("17 Agent"); tap("Audit"); snap("18 Audit"); tap("Builds"); snap("19 Builds")
        go("Settings"); snap("20 Models"); tap("Get a model"); snap("21 Models for this phone"); tap("Close")
        tap("Voice"); snap("22 Voice"); tap("Git"); snap("23 Git"); tap("Look"); snap("24 Look"); tap("Light"); snap("25 Light"); tap("Dark"); tap("Data"); snap("26 Data")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'What leaves this phone'")).firstMatch.tap(); snap("27 What leaves this phone"); tap("Close")
    }

    func testMore() {
        start()
        go("Loops"); app.swipeUp(); app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'From a document'")).firstMatch.tap(); snap("28 Documents")
        tap("Paste text or an address"); let f = app.textViews.firstMatch.exists ? app.textViews.firstMatch : app.textFields.firstMatch
        f.tap(); f.typeText("Making tea\n\nProcedure\n1. Boil the water.\n2. Warm the pot.\n3. Add the leaves and pour.\n4. Wait four minutes.\n"); tap("Add it")
        XCTAssert(app.staticTexts["Procedures it describes"].waitForExistence(timeout: 20)); snap("29 Loops from a document"); tap("Close")
        go("Chat"); tap("Add something"); snap("30 Add"); tap("Private chat"); XCTAssert(app.buttons["Close and forget"].waitForExistence(timeout: 10)); snap("31 Private chat"); tap("Close and forget")
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Me:'")).firstMatch.tap(); snap("32 Me"); tap("Close")
    }

    /// Pinching and swiping go where the map says they do.
    func testGestures() {
        start(); let w = app.windows.firstMatch
        w.swipeRight(velocity: .fast); XCTAssert(app.staticTexts["Conversations"].waitForExistence(timeout: 5), "swiping right shows the conversations")
        w.swipeLeft(velocity: .fast); XCTAssert(app.textViews["box"].waitForExistence(timeout: 5) || app.textFields["box"].exists, "and left goes back")
        w.swipeLeft(velocity: .fast); XCTAssert(app.staticTexts["Settings"].waitForExistence(timeout: 5), "left from the chat shows the settings")
    }
}
