import XCTest

final class RemoteNavigationTests: XCTestCase {
    let remote = XCUIRemote.shared
    let app = XCUIApplication()

    func testLoginAndChannelFiltersWithRemote() throws {
        continueAfterFailure = false
        app.launch()
        // QR sign-in is the first, focused option.
        let qr = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "С телефона или компьютера")).firstMatch
        XCTAssertTrue(qr.waitForExistence(timeout: 15))
        remote.press(.select)
        XCTAssertTrue(app.staticTexts["Вход с телефона или компьютера"].waitForExistence(timeout: 10))
        capture("qr-login")
        remote.press(.menu)
        let phone = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "По номеру телефона")).firstMatch
        XCTAssertTrue(phone.waitForExistence(timeout: 5))
        if !phone.hasFocus { remote.press(.down) }
        XCTAssertTrue(phone.hasFocus, app.debugDescription)
        remote.press(.select)
        XCTAssertTrue(app.staticTexts["Вход по телефону"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Получить код"].isEnabled)
        remote.press(.menu)
        XCTAssertTrue(phone.waitForExistence(timeout: 5))
        remote.press(.down)
        remote.press(.select)
        XCTAssertTrue(app.buttons["Канал команды Boosty"].waitForExistence(timeout: 8))
        remote.press(.down)
        remote.press(.select)
        XCTAssertTrue(app.buttons["Все теги"].waitForExistence(timeout: 8))
        remote.press(.right)
        remote.press(.select)
        XCTAssertTrue(app.staticTexts["Теги канала"].waitForExistence(timeout: 8))
        capture("tags")
        remote.press(.menu)
        XCTAssertTrue(app.staticTexts["Теги канала"].waitForNonExistence(timeout: 5))
        let searchButton = app.buttons["Поиск"]
        XCTAssertTrue(searchButton.waitForExistence(timeout: 5))
        if !searchButton.hasFocus { remote.press(.left) }
        XCTAssertTrue(searchButton.hasFocus, app.debugDescription)
        remote.press(.select)
        XCTAssertTrue(app.staticTexts["Поиск по каналу"].waitForExistence(timeout: 8))
        remote.press(.menu)
        XCTAssertTrue(app.staticTexts["Поиск по каналу"].waitForNonExistence(timeout: 5))
        let video = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] %@", "Boosty для")).firstMatch
        XCTAssertTrue(video.waitForExistence(timeout: 40), app.debugDescription)
        capture("channel")
        remote.press(.down)
        remote.press(.select)
        // AVKit publishes its native transport and current position to accessibility.
        let player = app.descendants(matching: .any).matching(NSPredicate(format: "identifier == 'BoostyPlayer'")).firstMatch
        XCTAssertTrue(player.waitForExistence(timeout: 15), app.debugDescription)
        let playing = NSPredicate(format: "value BEGINSWITH %@", "Воспроизводится")
        expectation(for: playing, evaluatedWith: player)
        waitForExpectations(timeout: 45)
        remote.press(.playPause)
        let paused = NSPredicate(format: "value BEGINSWITH %@", "На паузе")
        expectation(for: paused, evaluatedWith: player)
        waitForExpectations(timeout: 10)
        capture("player")
        remote.press(.menu)
    }

    private func capture(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
