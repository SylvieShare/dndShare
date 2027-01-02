import Foundation
import XCTest

final class NavigationSmokeTests: XCTestCase {
    @MainActor
    func testGuestOpensRulesAndSectionByURL() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launch()
        expectText("Справочник", in: app)
        record("guest", in: app)

        let rules = "dndshare-preview://open/rules/dnd5e/2014/checks"
        app.open(try XCTUnwrap(URL(string: rules)))
        expectText("Как работает бросок d20", in: app)
        record("rules", in: app)

        app.open(try XCTUnwrap(URL(string: rules + "#formula")))
        expectText("прибавь подходящий модификатор", in: app)
        record("rules-anchor", in: app)
    }

    @MainActor
    private func expectText(_ text: String, in app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        let matching = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS[c] %@", text))
        XCTAssertTrue(matching.firstMatch.waitForExistence(timeout: 20), text, file: file, line: line)
    }

    @MainActor
    private func record(_ name: String, in app: XCUIApplication) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
