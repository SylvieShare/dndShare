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
        let rosterURL = try XCTUnwrap(URL(string: "dndshare-preview://open/chars"))
        let accountURL = try XCTUnwrap(URL(string: "dndshare-preview://open/account"))

        let app = XCUIApplication()
        app.open(rosterURL)
        try signInAsOwner(app)
        try expectText("Аделина", in: app)
        // Deliver the URL through iOS without asking XCTest to launch the app again.
        XCUIDevice.shared.system.open(sheetURL)
        try expectText("ПРОИСХОЖДЕНИЕ", in: app)
        try expectText("Harbor", in: app)
        XCUIDevice.shared.system.open(rosterURL)
        try present(element(containing: "Аделина", in: app), "Персонаж после входа").tap()

        try present(app.buttons["Личность"], "Вкладка личности").tap()
        try expectText("ПРОИСХОЖДЕНИЕ", in: app)
        try present(element(containing: "Harbor", in: app), "Происхождение").tap()
        let originField = app.textViews.matching(NSPredicate(format: "value == %@", "Harbor")).firstMatch
        try present(originField, "Редактор происхождения").tap()
        app.typeText(" II")
        let edited = app.textViews.matching(NSPredicate(format: "value == %@", "Harbor II")).firstMatch
        _ = try present(edited, "Введённый текст")
        app.buttons["Сохранить"].tap()
        try expectText("Harbor II", in: app)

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

        app.open(sheetURL)
        try expectText("Аделина", in: app)
        try expectText("From the GM", in: app)
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = "sheet-after-restart"
        attachment.lifetime = .keepAlways
        add(attachment)

        XCUIDevice.shared.system.open(accountURL)
        try expectText("release-owner", in: app)
        try present(element(containing: "Действия аккаунта", in: app), "Меню аккаунта").tap()
        try present(element(containing: "Выйти из аккаунта", in: app), "Действие выхода").tap()
        try expectText("Выйти из аккаунта?", in: app)
        try present(app.buttons["Выйти"], "Подтверждение выхода").tap()
        try expectText("Справочник", in: app)
        XCTAssertFalse(element(containing: "release-owner", in: app).exists)
        app.terminate()
        app.open(sheetURL)
        try expectText("Доступ к листу закрыт", in: app)
        XCTAssertFalse(element(containing: "From the GM", in: app).exists)

        XCUIDevice.shared.system.open(rosterURL)
        try signInAsOwner(app)
        try expectText("Аделина", in: app)
        XCUIDevice.shared.system.open(sheetURL)
        try expectText("From the GM", in: app)
    }

    @MainActor
    private func signInAsOwner(_ app: XCUIApplication) throws {
        try expectText("Вход в аккаунт", in: app)
        try present(app.textViews["Логин"].firstMatch, "Логин").tap()
        app.typeText("release-owner")
        let secure = app.secureTextFields["Пароль"].firstMatch
        let password = secure.exists ? secure : app.textViews["Пароль"].firstMatch
        try present(password, "Пароль").tap()
        app.typeText("local-owner-pass")
        let submit = app.buttons.matching(identifier: "Войти").allElementsBoundByIndex.last { $0.isHittable }
        try XCTUnwrap(submit).tap()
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
    ) throws {
        _ = try present(element(containing: text, in: app), text, file: file, line: line)
    }

    @MainActor
    private func present(
        _ element: XCUIElement, _ label: String, file: StaticString = #filePath, line: UInt = #line
    ) throws -> XCUIElement {
        try XCTUnwrap(element.waitForExistence(timeout: 25) ? element : nil, label, file: file, line: line)
    }
}
