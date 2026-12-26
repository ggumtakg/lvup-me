import Foundation
import Security

public enum KeychainError: LocalizedError {
    case saveFailed(OSStatus)

    public var errorDescription: String? {
        switch self {
        case .saveFailed(let status):
            return "iOS Keychain 보안 저장소에 API 키를 저장하지 못했습니다 (코드: \(status))."
        }
    }
}

/// Hardware-backed iOS Keychain helper for storing the user's Gemini API key securely.
/// The API key is never included in JSON backups or UserDefaults.
public enum KeychainHelper {
    private static let service = "com.lvupme.ios.apikey"
    private static let account = "gemini_api_key"

    public static func loadApiKey() -> String {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        let status = SecItemCopyMatching(query as CFDictionary, &result)
        guard status == errSecSuccess,
              let data = result as? Data,
              let str = String(data: data, encoding: .utf8) else {
            return ""
        }
        return str.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    public static func saveApiKey(_ rawKey: String) throws {
        let trimmed = rawKey.trimmingCharacters(in: .whitespacesAndNewlines)
        let baseQuery: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        SecItemDelete(baseQuery as CFDictionary)

        if trimmed.isEmpty {
            return
        }
        guard let data = trimmed.data(using: .utf8) else { return }

        var addQuery = baseQuery
        addQuery[kSecValueData as String] = data
        addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly

        let status = SecItemAdd(addQuery as CFDictionary, nil)
        if status != errSecSuccess {
            throw KeychainError.saveFailed(status)
        }
    }
}
