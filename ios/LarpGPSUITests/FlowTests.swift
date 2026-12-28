import XCTest

/// Walks through the app as a user would and keeps a screenshot of every stage.
final class FlowTests: XCTestCase {
    override func setUp() { continueAfterFailure = false }

    @MainActor
    private func shot(_ app: XCUIApplication, _ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }

    @MainActor
    private func enter(_ app: XCUIApplication, _ coordinates: String) {
        app.buttons["Coordinates"].tap()
        let field = app.textFields["search-field"]
        XCTAssertTrue(field.waitForExistence(timeout: 60))
        field.tap()
        field.typeText(coordinates)
        let use = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Use these coordinates'")).firstMatch
        XCTAssertTrue(use.waitForExistence(timeout: 60))
        use.tap()
    }

    @MainActor
    func testFromFirstLaunchToARunningRoute() {
        let app = XCUIApplication()
        app.launchArguments = ["-uiTesting"]
        app.launch()

        XCTAssertTrue(app.buttons["Continue"].waitForExistence(timeout: 60))
        shot(app, "01-welcome")
        app.buttons["Continue"].tap()
        XCTAssertTrue(app.staticTexts["What it does on iPhone"].waitForExistence(timeout: 60))
        shot(app, "02-limits")
        app.buttons["Continue"].tap()
        XCTAssertTrue(app.buttons["Show me how it works"].waitForExistence(timeout: 60))
        XCTAssertTrue(app.buttons["Skip the tutorial"].exists)
        app.buttons["Show me how it works"].tap()

        // The tutorial moves on only when each thing is really done.
        XCTAssertTrue(app.staticTexts["Choose a place"].waitForExistence(timeout: 60))
        sleep(1)
        shot(app, "03-tutorial-choose")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0.4)).tap()
        XCTAssertTrue(app.staticTexts["2 of 4"].waitForExistence(timeout: 60), "Choosing a place did not move the tutorial on")
        shot(app, "03b-tutorial-start")
        app.buttons["Start simulation"].tap()
        XCTAssertTrue(app.staticTexts["3 of 4"].waitForExistence(timeout: 60), "Starting did not move the tutorial on")
        shot(app, "03c-tutorial-stop")
        app.buttons["Stop simulation"].tap()
        XCTAssertTrue(app.staticTexts["Now try a route"].waitForExistence(timeout: 60), "Stopping did not move the tutorial on")
        shot(app, "03d-tutorial-route")
        app.buttons["Plan a route"].tap()
        let begin = app.buttons["Choose starting location"]
        XCTAssertTrue(begin.waitForExistence(timeout: 60))
        shot(app, "04-routes-empty")
        begin.tap()

        XCTAssertTrue(app.buttons["Coordinates"].waitForExistence(timeout: 60))
        XCTAssertFalse(app.buttons["Confirm starting location"].exists)
        enter(app, "48.8584, 2.2945")
        XCTAssertTrue(app.buttons["Confirm starting location"].waitForExistence(timeout: 60))
        shot(app, "05-start")
        app.buttons["Confirm starting location"].tap()
        sleep(1) // One page slides out while the next slides in.
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Where do you want to go?'")).firstMatch.waitForExistence(timeout: 60))
        enter(app, "48.8606, 2.3376")
        XCTAssertTrue(app.buttons["Confirm destination"].waitForExistence(timeout: 60))
        shot(app, "06-destination")
        app.buttons["Confirm destination"].tap()

        let start = app.buttons["Start route"]
        XCTAssertTrue(start.waitForExistence(timeout: 60))
        // The road service is a free one and may be unreachable from the build machine.
        let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "isEnabled == true"), object: start)
        if XCTWaiter().wait(for: [ready], timeout: 60) != .completed { app.buttons["Use a straight line instead"].tap() }
        sleep(2)
        shot(app, "07-preview")
        assertRouteVisible(app)
        // The last travel mode button once slipped underneath the speed slider.
        let more = app.buttons["More travel modes"], walking = app.buttons["Walking"]
        if more.exists, more.frame.minY > walking.frame.maxY { XCTAssertLessThanOrEqual(more.frame.maxY, app.sliders.firstMatch.frame.minY) }
        start.tap()
        XCTAssertTrue(app.buttons["Stop here"].waitForExistence(timeout: 60))
        sleep(2)
        shot(app, "08-running")
        app.buttons["Stop here"].tap()
        XCTAssertTrue(app.buttons["Stop simulation"].waitForExistence(timeout: 60))
        XCTAssertTrue(app.buttons["Clear route"].exists)
        shot(app, "08b-stopped")
        app.buttons["Stop simulation"].tap()
        XCTAssertTrue(app.buttons["Start simulation"].waitForExistence(timeout: 60))

        app.buttons["tab-Routes"].tap()
        shot(app, "09-route")
        app.buttons["Clear route"].tap()
        XCTAssertTrue(app.buttons["Undo clear route"].waitForExistence(timeout: 60))
        app.buttons["Undo clear route"].tap()
        XCTAssertTrue(app.buttons["Start route"].waitForExistence(timeout: 60))
        app.buttons["tab-Library"].tap()
        shot(app, "10-library")
        app.buttons["tab-Settings"].tap()
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Appearance'")).firstMatch.tap()
        XCTAssertTrue(app.buttons["Pearl"].waitForExistence(timeout: 60))
        shot(app, "11-appearance")
        app.buttons["Pearl"].tap()
        sleep(1)
        shot(app, "12-pearl")
    }

    /// Opens with example data and visits what the first walk does not.
    @MainActor
    func testUpdateNoticeLibraryAndDiagnostics() {
        let app = XCUIApplication()
        app.launchArguments = ["-uiTesting", "-uiSample"]
        app.launch()
        XCTAssertTrue(app.buttons["View update"].waitForExistence(timeout: 60))
        shot(app, "13-update")
        app.buttons["Later"].tap()
        XCTAssertTrue(app.buttons["View update"].waitForNonExistence(timeout: 60))
        app.buttons["Start simulation"].tap()
        XCTAssertTrue(app.buttons["Hide joystick"].waitForExistence(timeout: 60))
        sleep(2)
        shot(app, "14-joystick")

        app.buttons["tab-Routes"].tap()
        XCTAssertTrue(app.staticTexts["Schedules"].waitForExistence(timeout: 60))
        shot(app, "15-schedules")
        app.buttons["tab-Library"].tap()
        XCTAssertTrue(app.buttons["Edit Louvre"].waitForExistence(timeout: 60))
        shot(app, "16-folders")
        app.buttons["Edit Louvre"].tap()
        XCTAssertTrue(app.buttons["Icon home"].waitForExistence(timeout: 60))
        shot(app, "17-edit")
        app.buttons["Save"].tap()
        sleep(1)

        for (page, name, sign) in [("Updates", "18-updates", "Check for updates"), ("Diagnostics", "19-diagnostics", "Save report to a file"), ("Whole iPhone", "20-bridge", "Pair"), ("About", "20b-about", "Software licences")] {
            app.buttons["tab-Settings"].tap()
            let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", page)).firstMatch
            XCTAssertTrue(row.waitForExistence(timeout: 60))
            // The floating tab bar covers the end of the list until it is scrolled, as it does for a person.
            let bar = app.buttons["tab-Settings"].frame.minY - 10
            for _ in 0..<4 where row.frame.maxY > bar { app.swipeUp(velocity: .slow) }
            XCTAssertLessThanOrEqual(row.frame.maxY, bar, "\(page) stays behind the tab bar")
            row.tap()
            XCTAssertTrue(app.buttons[sign].waitForExistence(timeout: 60))
            sleep(1)
            shot(app, name)
            // The open tab leads back, like the arrow at the top.
            if page == "Updates" { app.buttons["tab-Settings"].tap() } else { app.navigationBars.buttons.firstMatch.tap() }
        }

        // The tutorial can be shown again, and skipping it leads back to the map.
        app.buttons["tab-Settings"].tap()
        let help = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Help'")).firstMatch
        XCTAssertTrue(help.waitForExistence(timeout: 60))
        for _ in 0..<4 where help.frame.maxY > app.buttons["tab-Settings"].frame.minY - 10 { app.swipeUp(velocity: .slow) }
        help.tap()
        let again = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Show the tutorial'")).firstMatch
        XCTAssertTrue(again.waitForExistence(timeout: 60))
        again.tap()
        XCTAssertTrue(app.buttons["Skip tutorial"].waitForExistence(timeout: 60))
        app.buttons["Skip tutorial"].tap()
        XCTAssertTrue(app.buttons["Skip tutorial"].waitForNonExistence(timeout: 60))
        XCTAssertTrue(app.buttons["Stop simulation"].waitForExistence(timeout: 60), "The app closed when the tutorial was skipped")
    }

    /// Start and destination lie on the open part of the map, not underneath the bar or the panel.
    @MainActor
    private func assertRouteVisible(_ app: XCUIApplication) {
        let bar = app.buttons["Close preview"].frame, start = app.buttons["Start route"].frame, screen = app.windows.firstMatch.frame
        let sideways = screen.width > screen.height
        for name in ["Point A", "Point B"] {
            let pin = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", name)).firstMatch
            XCTAssertTrue(pin.waitForExistence(timeout: 60), "\(name) is not on the map")
            let at = pin.frame
            XCTAssertTrue(screen.contains(at), "\(name) at \(at) is off the screen \(screen)")
            if sideways { XCTAssertGreaterThan(at.minX, start.maxX, "\(name) at \(at) is behind the panel") }
            else { XCTAssertGreaterThan(at.minY, bar.maxY, "\(name) at \(at) is behind the bar"); XCTAssertLessThan(at.maxY, app.buttons["Add stop"].frame.minY, "\(name) at \(at) is behind the panel") }
        }
    }

    /// Every named control must be whole on the screen and reachable by a finger.
    @MainActor
    private func assertReachable(_ app: XCUIApplication, _ names: [String], _ where_: String) {
        let screen = app.windows.firstMatch.frame.insetBy(dx: -1, dy: -1)
        for name in names {
            let button = app.buttons[name]
            XCTAssertTrue(button.waitForExistence(timeout: 60), "\(name) is missing \(where_)")
            XCTAssertTrue(screen.contains(button.frame), "\(name) at \(button.frame) is off the screen \(screen) \(where_)")
            XCTAssertTrue(button.isHittable, "\(name) is covered \(where_)")
        }
    }

    /// The phone on its side, very large text, and the joystick pushed by a finger.
    @MainActor
    func testSidewaysLargeTextAndJoystick() {
        defer { XCUIDevice.shared.orientation = .portrait }
        let controls = ["Map style", "Recentre", "Zoom in", "Zoom out", "Hide joystick", "Location details", "Stop simulation", "Pause"]
        let app = XCUIApplication()
        app.launchArguments = ["-uiTesting", "-uiSample"]
        app.launch()
        XCTAssertTrue(app.buttons["Later"].waitForExistence(timeout: 60))
        app.buttons["Later"].tap()
        app.buttons["Start simulation"].tap()
        assertReachable(app, controls, "upright")

        XCUIDevice.shared.orientation = .landscapeLeft
        sleep(3)
        shot(app, "21-sideways-map")
        assertReachable(app, controls, "sideways")
        let stick = app.descendants(matching: .any).matching(NSPredicate(format: "label == 'Joystick'")).firstMatch
        XCTAssertTrue(stick.waitForExistence(timeout: 60))
        stick.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.2, thenDragTo: stick.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)), withVelocity: .slow, thenHoldForDuration: 1)
        app.buttons["Location details"].tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Joystick ·'")).firstMatch.waitForExistence(timeout: 60), "Pushing the joystick did not move the position")
        app.terminate()

        // A planned route on its side: the panel stands next to the map.
        app.launch()
        app.buttons["tab-Library"].tap()
        // The filter in the Library, not the tab of the same name.
        app.buttons.matching(NSPredicate(format: "label == 'Routes' AND identifier != 'tab-Routes'")).firstMatch.tap()
        XCTAssertTrue(app.buttons["Open"].waitForExistence(timeout: 60), "The saved route is not listed")
        app.buttons["Open"].tap()
        assertReachable(app, ["Start route", "Close preview"], "in the sideways preview")
        sleep(2)
        shot(app, "22-sideways-route")
        assertRouteVisible(app)
        app.terminate()

        XCUIDevice.shared.orientation = .portrait
        app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXL"]
        app.launch()
        XCTAssertTrue(app.buttons["Later"].waitForExistence(timeout: 60))
        app.buttons["Later"].tap()
        app.buttons["Start simulation"].tap()
        sleep(2)
        shot(app, "23-large-map")
        assertReachable(app, controls, "with large text")
        for (tab, name) in [("Routes", "24-large-routes"), ("Library", "25-large-library"), ("Settings", "26-large-settings")] {
            app.buttons["tab-\(tab)"].tap()
            sleep(1)
            shot(app, name)
        }
    }
}
