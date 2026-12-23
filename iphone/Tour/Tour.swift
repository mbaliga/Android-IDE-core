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
        snap("Stopped, no \(name)"); XCTFail("no \(name) here")
    }
    /// The first button whose name begins, or holds, these words.
    private func press(_ words: String, id: Bool = false) {
        let b = app.buttons.matching(id ? NSPredicate(format: "identifier == %@", words) : NSPredicate(format: "label CONTAINS[c] %@", words)).firstMatch
        guard b.waitForExistence(timeout: 10) else { snap("Stopped, no \(words)"); return XCTFail("no \(words) here") }
        b.tap()
    }
    /// Through the map. The room behind it may have a button of the same name, so these go by where they lead.
    private func go(_ room: String) {
        tap("map"); let b = app.buttons["to \(room)"].firstMatch
        guard b.waitForExistence(timeout: 10) else { snap("Stopped, no way to \(room)"); return XCTFail("no way to \(room)") }
        usleep(400_000); b.tap()
    }
    /// A field that grows is a text view to the test, and one that doesn't is a text field.
    private func write(_ text: String, in id: String) {
        let f = app.descendants(matching: .any).matching(NSPredicate(format: "(identifier == %@ OR label == %@) AND (elementType == %d OR elementType == %d)", id, id, XCUIElement.ElementType.textField.rawValue, XCUIElement.ElementType.textView.rawValue)).firstMatch
        guard f.waitForExistence(timeout: 10) else { snap("Stopped, no field \(id)"); return XCTFail("no field \(id)") }
        for _ in 0..<4 { f.tap(); usleep(800_000); if (f.value(forKey: "hasKeyboardFocus") as? Bool) == true { break } }
        f.typeText(text)
    }

    func testChat() {
        start(); snap("01 New chat")
        tap("map"); snap("02 Map"); tap("Close the map")
        tap("who"); snap("03 Who answers")
        press("model", id: true)
        write("Plan a quiet Sunday\n\n- a walk by the **river**\n- soup", in: "box"); snap("04 Writing"); tap("Send")
        XCTAssert(app.buttons["Read aloud"].waitForExistence(timeout: 30)); snap("05 Answer")
        tap("More"); snap("06 What you can do with an answer"); tap("Close")
        tap("Try again"); XCTAssert(app.staticTexts["2 of 2"].waitForExistence(timeout: 30)); snap("07 Two answers")
        go("tree"); snap("08 Tree"); go("chats"); snap("09 Conversations")
        go("search"); write("sunday", in: "search"); sleep(2); snap("10 Search")
        XCTAssert(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Plan a quiet Sunday'")).firstMatch.waitForExistence(timeout: 5), "search finds the chat")
    }

    func testRooms() {
        start()
        go("todo"); write("Call the clockmaker\n", in: "todo"); write("Order marmalade\n", in: "todo"); sleep(1); snap("11 To-do")
        go("loops"); snap("12 Loops"); app.swipeUp(); tap("From a ready one"); snap("13 Ready loops")
        press("weigh"); XCTAssert(app.buttons["Start"].waitForExistence(timeout: 15)); snap("14 Before a loop runs"); tap("Close")
        go("develop"); snap("15 Projects"); tap("Try the agent on a small example, A tiny project with one thing to mend"); write("Ada Lovelace", in: "Name"); write("ada@example.org", in: "Email"); snap("15 Your name on the work"); tap("Go on"); XCTAssert(app.buttons["No changes"].waitForExistence(timeout: 30)); snap("16 Files")
        tap("Agent"); snap("17 Agent"); tap("Audit"); snap("18 Audit"); tap("Builds"); snap("19 Builds")
        go("settings"); snap("20 Models"); tap("Get a model"); snap("21 Models for this phone"); tap("Close")
        tap("Voice"); snap("22 Voice"); tap("Git"); snap("23 Git"); tap("Look"); snap("24 Look"); tap("Light"); snap("25 Light"); tap("Dark"); tap("Data"); snap("26 Data")
        press("What leaves this "); snap("27 What leaves this phone"); tap("Close")
    }

    func testMore() {
        start()
        go("loops"); sleep(1); app.swipeUp(); sleep(1); press("From a document"); snap("28 Documents")
        tap("Paste text or an address"); write("Making tea\n\nProcedure\n1. Boil the water.\n2. Warm the pot.\n3. Add the leaves and pour.\n4. Wait four minutes.\n", in: "Text, or a web address"); tap("Add it")
        XCTAssert(app.staticTexts["Procedures it describes"].waitForExistence(timeout: 20)); snap("29 Loops from a document"); tap("Close")
        go("chat"); tap("Add something"); snap("30 Add"); tap("Private chat"); XCTAssert(app.buttons["Close and forget"].waitForExistence(timeout: 10)); snap("31 Private chat"); tap("Close and forget")
        press("Me:"); snap("32 Me"); tap("Close")
    }

    /// A real model, far too small to make sense, answers through llama.cpp inside the app.
    func testRealModel() throws {
        guard let file = ProcessInfo.processInfo.environment["MODEL"] else { throw XCTSkip("no model file given") }
        start(["-model", file]); sleep(3); tap("who")
        press("stories"); snap("33 A real model picked")
        write("Once upon a time there was a little", in: "box"); tap("Send")
        XCTAssert(app.buttons["Stop"].waitForExistence(timeout: 30), "it starts"); sleep(4); tap("Stop")   // it never ends by itself
        XCTAssert(app.buttons["Read aloud"].waitForExistence(timeout: 30), "and stops when told"); snap("34 A real model answers")
    }

    /// Pinching and swiping go where the map says they do.
    func testGestures() {
        start(); let w = app.windows.firstMatch
        w.swipeRight(velocity: .fast); XCTAssert(app.staticTexts["Conversations"].waitForExistence(timeout: 5), "swiping right shows the conversations")
        w.swipeLeft(velocity: .fast); XCTAssert(app.textViews["box"].waitForExistence(timeout: 5) || app.textFields["box"].exists, "and left goes back")
        w.swipeLeft(velocity: .fast); XCTAssert(app.staticTexts["Settings"].waitForExistence(timeout: 5), "left from the chat shows the settings")
    }
}
