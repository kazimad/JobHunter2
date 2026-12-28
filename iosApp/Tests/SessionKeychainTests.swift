import Foundation
@testable import JobHunter2
import Security
import Testing

/// The real Keychain (spec 004, section 9). The tests have a place of their own there.
struct SessionKeychainTests {
    private let name = "test-\(UUID().uuidString)"

    @Test func theSessionOutlivesTheApp() {
        let keychain = SessionKeychain(service: name)
        #expect(keychain.read() == nil)
        keychain.write(value: "session\nanna")
        #expect(SessionKeychain(service: name).read() == "session\nanna")
        keychain.write(value: "another\nboris")
        #expect(SessionKeychain(service: name).read() == "another\nboris")
        keychain.write(value: nil)
        #expect(SessionKeychain(service: name).read() == nil)
    }

    @Test func theSessionStaysOnThisPhoneAndIsThereOnALockedOne() throws {
        let keychain = SessionKeychain(service: name)
        keychain.write(value: "session\nanna")
        defer { keychain.write(value: nil) }
        var found: CFTypeRef?
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword, kSecAttrService: name, kSecReturnAttributes: true,
            kSecAttrSynchronizable: kSecAttrSynchronizableAny, kSecUseDataProtectionKeychain: true,
        ]
        #expect(SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess)
        let item = try #require(found as? [CFString: Any])
        #expect(item[kSecAttrAccessible] as? String == kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly as String)
        #expect(item[kSecAttrSynchronizable] as? Bool != true)
        #expect((item[kSecAttrAccessGroup] as? String)?.hasSuffix("com.jobhunter2.shared") == true)
    }
}
