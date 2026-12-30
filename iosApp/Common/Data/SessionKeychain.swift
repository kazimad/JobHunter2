import Foundation
import KotlinRuntime
import Phone
import Security

/// The session is only on this phone: not in iCloud and not in a copy. The sending in the background reads it on a locked phone.
final class SessionKeychain: KotlinBase, Ios.data.SessionVault {
    private let service: String

    init(service: String = "session") {
        self.service = service
        super.init()
    }

    func read() -> String? {
        var query = item
        query[kSecReturnData] = true
        var found: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess, let data = found as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func write(value: String?) {
        guard let value else {
            SecItemDelete(item as CFDictionary)
            return
        }
        let content: [CFString: Any] = [
            kSecValueData: Data(value.utf8),
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ]
        // Not a deletion first: the other process must never see an empty place.
        if SecItemUpdate(item as CFDictionary, content as CFDictionary) == errSecItemNotFound {
            SecItemAdd(item.merging(content) { $1 } as CFDictionary, nil)
        }
    }

    private var item: [CFString: Any] {
        [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: service,
            kSecAttrAccount: "jobhunter",
            kSecAttrAccessGroup: Settings.keychainGroup,
            kSecUseDataProtectionKeychain: true,
        ]
    }
}
