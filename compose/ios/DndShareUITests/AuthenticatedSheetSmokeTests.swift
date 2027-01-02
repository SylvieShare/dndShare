import Foundation
import XCTest

final class AuthenticatedSheetSmokeTests: XCTestCase {
    private struct Fixture: Decodable {
        let sheet: String
    }

    private struct Sheet: Decodable {
        struct Document: Decodable {
            struct Values: Decodable {
                let origin: String?
                enum CodingKeys: String, CodingKey { case origin = "person_origin" }
            }
            let values: Values
        }

        let version: Int
        let data: Document
        var origin: String? { data.values.origin }
    }

    @MainActor
    func testOwnerSavesAndReadsMastersEditAfterRestart() async throws {
        continueAfterFailure = false
        let master = URLSession(configuration: .ephemeral)
        defer { master.invalidateAndCancel() }
        guard let data = try? await request(master, "/fixture/ready") else {
            throw XCTSkip("Requires the isolated iOS PostgreSQL fixture")
        }
        let fixture = try JSONDecoder().decode(Fixture.self, from: data)
        let sheetPath = "/api/char/" + fixture.sheet
        let sheetURL = try XCTUnwrap(URL(string: "dndshare-preview://open/char/\(fixture.sheet)?tab=personality"))

        let app = XCUIApplication()
        app.launch()
        app.open(try XCTUnwrap(URL(string: "dndshare-preview://open/chars")))
        expectText("Вход в аккаунт", in: app)
        let login = app.textViews["Логин"].firstMatch
        XCTAssertTrue(login.waitForExistence(timeout: 20))
        login.tap()
        app.typeText("release-owner")
        let secure = app.secureTextFields["Пароль"].firstMatch
        let password = secure.exists ? secure : app.textViews["Пароль"].firstMatch
        XCTAssertTrue(password.waitForExistence(timeout: 20))
        password.tap()
        app.typeText("local-owner-pass")
        let submit = app.buttons.matching(identifier: "Войти").allElementsBoundByIndex.last { $0.isHittable }
        try XCTUnwrap(submit).tap()
        expectText("Аделина", in: app)

        app.open(sheetURL)
        expectText("ПРОИСХОЖДЕНИЕ", in: app)
        let origin = element(containing: "Harbor", in: app)
        XCTAssertTrue(origin.waitForExistence(timeout: 20))
        origin.tap()
        let originField = app.textViews.matching(NSPredicate(format: "value == %@", "Harbor")).firstMatch
        XCTAssertTrue(originField.waitForExistence(timeout: 20))
        originField.tap()
        app.typeText(" II")
        let edited = app.textViews.matching(NSPredicate(format: "value == %@", "Harbor II")).firstMatch
        XCTAssertTrue(edited.waitForExistence(timeout: 10))
        app.buttons["Сохранить"].tap()
        expectText("Harbor II", in: app)

        _ = try await request(master, "/api/user/auth", body: [
            "login": "release-guest", "password": "local-guest-pass",
        ])
        let saved = try await awaitSheet(master, sheetPath, origin: "Harbor II")
        app.terminate()
        _ = try await request(master, sheetPath + "/data", method: "PATCH", body: [
            "baseVersion": saved.version,
            "mutationId": UUID().uuidString.lowercased(),
            "patches": [["op": "set", "path": ["values", "person_origin"], "value": "From the GM"]],
            "metadata": [[String: String]()],
        ])

        app.launch()
        app.open(sheetURL)
        expectText("Аделина", in: app)
        expectText("From the GM", in: app)
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = "sheet-after-restart"
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func request(
        _ client: URLSession, _ path: String, method: String = "POST", body: [String: Any]? = nil
    ) async throws -> Data {
        let url = try XCTUnwrap(URL(string: "https://127.0.0.1:18645" + path))
        var request = URLRequest(url: url, timeoutInterval: 5)
        request.httpMethod = body == nil ? "GET" : method
        if let body {
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        }
        let (data, response) = try await client.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else {
            throw URLError(.badServerResponse)
        }
        return data
    }

    private func awaitSheet(_ client: URLSession, _ path: String, origin: String) async throws -> Sheet {
        let deadline = ContinuousClock.now.advanced(by: .seconds(15))
        while ContinuousClock.now < deadline {
            let data = try await request(client, path)
            let sheet = try JSONDecoder().decode(Sheet.self, from: data)
            if sheet.origin == origin { return sheet }
            try await Task.sleep(for: .milliseconds(200))
        }
        throw URLError(.timedOut)
    }

    @MainActor
    private func element(containing text: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS[c] %@", text)).firstMatch
    }

    @MainActor
    private func expectText(
        _ text: String, in app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line
    ) {
        XCTAssertTrue(element(containing: text, in: app).waitForExistence(timeout: 25), text, file: file, line: line)
    }
}
