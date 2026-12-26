import Foundation
#if canImport(UIKit)
import UIKit
#endif

public struct ReleaseUpdateInfo: Equatable, Sendable {
    public var latestVersion: String
    public var tagName: String
    public var title: String
    public var releaseNotes: String
    public var ipaDownloadUrl: String
    public var ipaAssetName: String
    public var ipaSizeBytes: Int64
    public var htmlUrl: String
}

public enum UpdateUiState: Equatable, Sendable {
    case idle
    case checking
    case upToDate(currentVersion: String)
    case available(ReleaseUpdateInfo)
    case error(message: String, fallbackInfo: ReleaseUpdateInfo? = nil)
}

private final class TrustedGithubRedirectDelegate: NSObject, URLSessionTaskDelegate {
    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest,
        completionHandler: @escaping (URLRequest?) -> Void
    ) {
        guard let url = request.url,
              url.scheme?.lowercased() == "https",
              let host = url.host,
              AppUpdateManager.isTrustedHost(host) else {
            completionHandler(nil)
            return
        }
        completionHandler(request)
    }
}

/// Checks GitHub Releases API over HTTPS for newer official LvUp Me releases and opens
/// official `.ipa` / GitHub Release pages in Safari for sideload update installation.
@MainActor
public final class AppUpdateManager: ObservableObject {
    nonisolated public static let latestReleaseApiUrl = "https://api.github.com/repos/ggumtakg/lvup-me/releases/latest"
    nonisolated public static let releasesWebFallbackUrl = "https://github.com/ggumtakg/lvup-me/releases/latest"
    nonisolated public static let iosActionsBuildsUrl = "https://github.com/ggumtakg/lvup-me/actions/workflows/ios-build.yml"

    @Published public private(set) var uiState: UpdateUiState = .idle
    @Published public var showStartupDialog: Bool = false

    private let database: LocalDatabase
    private let session: URLSession
    private let redirectDelegate = TrustedGithubRedirectDelegate()
    private var startupChecked = false
    private var checkInFlight = false
    private var checkPromotedToManual = false
    private var dismissedTagThisSession: String?

    public init(database: LocalDatabase) {
        self.database = database
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 25
        self.session = URLSession(configuration: config, delegate: redirectDelegate, delegateQueue: nil)
    }

    public var currentVersionName: String {
        (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "1.7.3"
    }

    public var currentBuildNumber: String {
        (Bundle.main.infoDictionary?["CFBundleVersion"] as? String) ?? "11"
    }

    private struct GitHubReleaseDto: Decodable {
        var tag_name: String?
        var name: String?
        var body: String?
        var html_url: String?
        var draft: Bool?
        var prerelease: Bool?
        var assets: [GitHubAssetDto]?
    }

    private struct GitHubAssetDto: Decodable {
        var name: String?
        var browser_download_url: String?
        var size: Int64?
    }

    public func checkForUpdatesOnStartupIfEnabled() {
        guard !startupChecked else { return }
        startupChecked = true
        Task {
            let enabled = await database.snapshot().settings.autoCheckUpdatesOnLaunch
            guard enabled, !checkInFlight else { return }
            checkInFlight = true
            checkPromotedToManual = false
            await performCheck(initialSilent: true)
        }
    }

    public func checkForUpdatesManual() {
        if checkInFlight {
            checkPromotedToManual = true
            uiState = .checking
            return
        }
        checkInFlight = true
        checkPromotedToManual = false
        uiState = .checking
        Task {
            await performCheck(initialSilent: false)
        }
    }

    public func dismissStartupDialog() {
        switch uiState {
        case .available(let info):
            dismissedTagThisSession = info.tagName
        case .error(_, let fallback):
            if let fallback { dismissedTagThisSession = fallback.tagName }
        default:
            break
        }
        showStartupDialog = false
    }

    public func openUpdateDialogIfAvailable() {
        switch uiState {
        case .available, .error(_, .some):
            showStartupDialog = true
        default:
            break
        }
    }

    public var canOpenSideStore: Bool {
        #if canImport(UIKit)
        guard let u = URL(string: "sidestore://") else { return false }
        return UIApplication.shared.canOpenURL(u)
        #else
        return false
        #endif
    }

    public var canOpenAltStore: Bool {
        #if canImport(UIKit)
        guard let u = URL(string: "altstore://") else { return false }
        return UIApplication.shared.canOpenURL(u)
        #else
        return false
        #endif
    }

    public func openInSideStore(_ info: ReleaseUpdateInfo) {
        guard !info.ipaDownloadUrl.isEmpty,
              Self.isTrustedGithubDownloadUrl(info.ipaDownloadUrl),
              let encoded = info.ipaDownloadUrl.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let url = URL(string: "sidestore://install?url=\(encoded)") else {
            openDownloadInBrowser(info)
            return
        }
        #if canImport(UIKit)
        UIApplication.shared.open(url)
        #endif
    }

    public func openInAltStore(_ info: ReleaseUpdateInfo) {
        guard !info.ipaDownloadUrl.isEmpty,
              Self.isTrustedGithubDownloadUrl(info.ipaDownloadUrl),
              let encoded = info.ipaDownloadUrl.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let url = URL(string: "altstore://install?url=\(encoded)") else {
            openDownloadInBrowser(info)
            return
        }
        #if canImport(UIKit)
        UIApplication.shared.open(url)
        #endif
    }

    public func openDownloadInBrowser(_ info: ReleaseUpdateInfo) {
        let targetStr = Self.resolveSafeBrowserDownloadUrl(info)
        guard let url = URL(string: targetStr) else { return }
        #if canImport(UIKit)
        UIApplication.shared.open(url)
        #endif
    }

    public func openActionsBuildsInBrowser() {
        guard let url = URL(string: Self.iosActionsBuildsUrl) else { return }
        #if canImport(UIKit)
        UIApplication.shared.open(url)
        #endif
    }

    public func openReleasePageInBrowser(_ urlStr: String = AppUpdateManager.releasesWebFallbackUrl) {
        let safeStr = Self.isTrustedGithubWebUrl(urlStr) ? urlStr : Self.releasesWebFallbackUrl
        guard let url = URL(string: safeStr) else { return }
        #if canImport(UIKit)
        UIApplication.shared.open(url)
        #endif
    }

    private func performCheck(initialSilent: Bool) async {
        defer {
            checkInFlight = false
            checkPromotedToManual = false
        }

        do {
            guard let url = URL(string: Self.latestReleaseApiUrl),
                  url.scheme == "https",
                  let host = url.host,
                  Self.isTrustedHost(host) else {
                throw URLError(.badURL)
            }
            var req = URLRequest(url: url)
            req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
            req.setValue("LvUpMe-iOS/\(currentVersionName)", forHTTPHeaderField: "User-Agent")

            let (data, resp) = try await session.data(for: req)
            let silent = initialSilent && !checkPromotedToManual

            if let http = resp as? HTTPURLResponse, !(200..<300).contains(http.statusCode) {
                if !silent {
                    let msg = (http.statusCode == 403 || http.statusCode == 429)
                        ? "GitHub API 요청 한도를 초과했습니다. 잠시 후 다시 시도해 주세요."
                        : "버전 서버 응답 오류 (HTTP \(http.statusCode))"
                    uiState = .error(message: msg)
                }
                return
            }

            let release = try JSONDecoder().decode(GitHubReleaseDto.self, from: data)
            let tagName = (release.tag_name ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let latestVer = Self.normalizeVersion(tagName)
            let currentVer = Self.normalizeVersion(currentVersionName)

            if latestVer.isEmpty || (release.draft ?? false) || (release.prerelease ?? false) ||
                Self.compareSemanticVersions(latestVer, currentVer) <= 0 {
                uiState = .upToDate(currentVersion: currentVersionName)
                return
            }

            let assets = release.assets ?? []
            let validIpas = assets.filter { a in
                let n = (a.name ?? "").lowercased()
                let u = a.browser_download_url ?? ""
                return n.hasSuffix(".ipa") && Self.isTrustedGithubDownloadUrl(u)
            }
            // Prefer the 1-slot FreeSideload IPA for Free Apple ID users
            let ipaAsset = validIpas.first(where: { ($0.name ?? "").lowercased().contains("freesideload") })
                ?? validIpas.first(where: { ($0.name ?? "").lowercased().contains("1slot") })
                ?? validIpas.first
            let rawHtml = (release.html_url ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let safeHtml = Self.isTrustedGithubWebUrl(rawHtml) ? rawHtml : Self.releasesWebFallbackUrl

            let title = (release.name ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let info = ReleaseUpdateInfo(
                latestVersion: latestVer,
                tagName: tagName,
                title: title.isEmpty ? "LvUp Me \(tagName)" : title,
                releaseNotes: (release.body ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
                ipaDownloadUrl: (ipaAsset?.browser_download_url ?? "").trimmingCharacters(in: .whitespacesAndNewlines),
                ipaAssetName: (ipaAsset?.name ?? "GitHub Release 페이지에서 IPA 확인").trimmingCharacters(in: .whitespacesAndNewlines),
                ipaSizeBytes: max(0, ipaAsset?.size ?? 0),
                htmlUrl: safeHtml
            )

            uiState = .available(info)
            if !silent || dismissedTagThisSession != info.tagName {
                showStartupDialog = true
            }
        } catch {
            let silent = initialSilent && !checkPromotedToManual
            if !silent {
                uiState = .error(message: "최신 버전 확인에 실패했습니다. 네트워크 연결을 확인해 주세요.")
            } else if uiState == .checking {
                uiState = .idle
            }
        }
    }

    nonisolated public static func normalizeVersion(_ raw: String) -> String {
        var trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("v") || trimmed.hasPrefix("V") {
            trimmed.removeFirst()
        }
        let core = trimmed
            .components(separatedBy: "-").first?
            .components(separatedBy: "+").first?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        guard core.range(of: #"^\d+(\.\d+)*$"#, options: .regularExpression) != nil else {
            return ""
        }
        return core
    }

    nonisolated public static func compareSemanticVersions(_ a: String, _ b: String) -> Int {
        let na = normalizeVersion(a)
        let nb = normalizeVersion(b)
        if na.isEmpty && nb.isEmpty { return 0 }
        if na.isEmpty { return -1 }
        if nb.isEmpty { return 1 }

        let partsA = na.split(separator: ".").map { Int($0) ?? 0 }
        let partsB = nb.split(separator: ".").map { Int($0) ?? 0 }
        let maxLen = max(partsA.count, partsB.count)
        for i in 0..<maxLen {
            let va = i < partsA.count ? partsA[i] : 0
            let vb = i < partsB.count ? partsB[i] : 0
            if va != vb { return va < vb ? -1 : 1 }
        }
        return 0
    }

    nonisolated public static func isTrustedHost(_ host: String) -> Bool {
        let h = host.lowercased()
        return h == "github.com"
            || h.hasSuffix(".github.com")
            || h == "githubusercontent.com"
            || h.hasSuffix(".githubusercontent.com")
    }

    nonisolated public static func isTrustedGithubDownloadUrl(_ urlStr: String) -> Bool {
        guard let url = URL(string: urlStr.trimmingCharacters(in: .whitespacesAndNewlines)),
              url.scheme?.lowercased() == "https",
              let host = url.host else { return false }
        return isTrustedHost(host)
    }

    nonisolated public static func isTrustedGithubWebUrl(_ urlStr: String) -> Bool {
        guard let url = URL(string: urlStr.trimmingCharacters(in: .whitespacesAndNewlines)),
              url.scheme?.lowercased() == "https",
              let host = url.host?.lowercased() else { return false }
        return host == "github.com" || host.hasSuffix(".github.com")
    }

    nonisolated public static func resolveSafeBrowserDownloadUrl(_ info: ReleaseUpdateInfo) -> String {
        if !info.ipaDownloadUrl.isEmpty && isTrustedGithubDownloadUrl(info.ipaDownloadUrl) {
            return info.ipaDownloadUrl
        }
        if isTrustedGithubWebUrl(info.htmlUrl) {
            return info.htmlUrl
        }
        return releasesWebFallbackUrl
    }

    nonisolated public static func formatMegabytes(_ bytes: Int64) -> String {
        guard bytes > 0 else { return "" }
        return String(format: "%.1f MB", Double(bytes) / (1024.0 * 1024.0))
    }
}
