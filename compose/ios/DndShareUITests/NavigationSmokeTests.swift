import CoreGraphics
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
    func testGuestRestoresDraftAndCalculatesSheetAfterRestart() throws {
        continueAfterFailure = false
        let app = XCUIApplication()
        let wizard = try XCTUnwrap(URL(string: "dndshare-preview://open/chars/new/dnd5e"))
        let original = "Native Scout"
        let changed = original + " II"

        app.launch()
        expectText("Справочник", in: app)
        app.open(wizard)
        let field = draftName(original, in: app)
        XCTAssertTrue(field.waitForExistence(timeout: 45), "Expected the guest fixture in the identity field")
        field.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)).tap()
        field.typeText(" II")
        let edited = draftName(changed, in: app)
        XCTAssertTrue(edited.waitForExistence(timeout: 10))
        let close = app.buttons["Закрыть"].firstMatch
        XCTAssertTrue(close.exists)
        close.tap()
        expectText("Справочник", in: app)

        app.terminate()
        app.launch()
        app.open(wizard)
        XCTAssertTrue(edited.waitForExistence(timeout: 45), "The last draft edit must survive a new process")
        let preview = app.buttons["Предпросмотр"].firstMatch
        XCTAssertTrue(preview.waitForExistence(timeout: 60), "The public catalogue must be ready")
        preview.tap()
        expectText("Предпросмотр черновика · только чтение", in: app)
        expectText(changed, in: app)
        expectText("(18)", in: app)
        expectText("+4", in: app)
        record("guest-draft-sheet", in: app)

        let back = app.buttons["К созданию"].firstMatch
        XCTAssertTrue(back.exists)
        back.tap()
        XCTAssertTrue(edited.waitForExistence(timeout: 20), "Preview must keep the original draft")
        record("guest-draft-restored", in: app)
    }

    @MainActor
    private func draftName(_ value: String, in app: XCUIApplication) -> XCUIElement {
        app.textViews.matching(NSPredicate(format: "label == %@ AND value == %@", "Имя персонажа", value)).firstMatch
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
