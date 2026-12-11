import Foundation

struct WebDavPullResult: Sendable {
    let snapshot: CadenceSyncSnapshot?
    let etag: String?
}

final class WebDavSyncAdapter: Sendable {
    enum WebDavError: LocalizedError {
        case message(String)

        var errorDescription: String? {
            switch self {
            case .message(let text): return text
            }
        }
    }

    private let session: URLSession

    init() {
        let config = URLSessionConfiguration.default
        config.timeoutIntervalForRequest = 20
        config.timeoutIntervalForResource = 35
        self.session = URLSession(configuration: config)
    }

    func testConnection(config: DavConnectionConfig) async throws -> String {
        let baseUrl = try validateAndNormalizeBaseUrl(config)
        guard let url = URL(string: baseUrl) else {
            throw WebDavError.message("Invalid WebDAV server URL.")
        }
        var request = URLRequest(url: url)
        request.httpMethod = "PROPFIND"
        request.setValue("0", forHTTPHeaderField: "Depth")
        request.setValue("application/xml; charset=utf-8", forHTTPHeaderField: "Content-Type")
        request.setValue("application/xml, text/xml", forHTTPHeaderField: "Accept")
        applyBasicAuth(to: &request, config: config)
        request.httpBody = Data("""
            <?xml version="1.0" encoding="utf-8" ?>
            <d:propfind xmlns:d="DAV:">
              <d:prop><d:resourcetype/></d:prop>
            </d:propfind>
            """.utf8)

        let (_, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw WebDavError.message("Unexpected response from server.")
        }
        switch http.statusCode {
        case 200, 204, 207:
            return "Connected to WebDAV server (\(http.statusCode))"
        case 401, 403:
            throw WebDavError.message("Authentication failed (\(http.statusCode)). Check username & app password.")
        case 405:
            var optReq = URLRequest(url: url)
            optReq.httpMethod = "OPTIONS"
            applyBasicAuth(to: &optReq, config: config)
            let (_, optResp) = try await session.data(for: optReq)
            if let optHttp = optResp as? HTTPURLResponse, (200...299).contains(optHttp.statusCode) {
                return "Connected to WebDAV server"
            }
            throw WebDavError.message("Server rejected WebDAV check (405)")
        default:
            throw WebDavError.message("Unexpected WebDAV status \(http.statusCode)")
        }
    }

    func pullSnapshot(config: DavConnectionConfig) async throws -> WebDavPullResult {
        let base = try validateAndNormalizeBaseUrl(config)
        let rel = normalizeRemotePath(config.webDavRemotePath)
        guard let url = URL(string: "\(base)\(rel)") else {
            throw WebDavError.message("Invalid WebDAV remote path URL.")
        }
        var request = URLRequest(url: url)
        request.httpMethod = "GET"
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        applyBasicAuth(to: &request, config: config)

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw WebDavError.message("Unexpected server response.")
        }
        let etag = http.value(forHTTPHeaderField: "ETag")
        switch http.statusCode {
        case 200:
            if data.isEmpty || (String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true) {
                return WebDavPullResult(snapshot: nil, etag: etag)
            }
            let decoded = try BackupJsonCodec.decode(data)
            return WebDavPullResult(snapshot: decoded, etag: etag)
        case 404:
            return WebDavPullResult(snapshot: nil, etag: nil)
        case 401, 403:
            throw WebDavError.message("WebDAV auth error (\(http.statusCode))")
        default:
            throw WebDavError.message("WebDAV pull failed (\(http.statusCode))")
        }
    }

    func pushSnapshot(config: DavConnectionConfig, snapshot: CadenceSyncSnapshot) async throws -> String? {
        let base = try validateAndNormalizeBaseUrl(config)
        let rel = normalizeRemotePath(config.webDavRemotePath)
        await ensureParentDirectories(baseUrl: base, remoteFilePath: rel, config: config)

        guard let url = URL(string: "\(base)\(rel)") else {
            throw WebDavError.message("Invalid WebDAV destination URL.")
        }
        var request = URLRequest(url: url)
        request.httpMethod = "PUT"
        request.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        applyBasicAuth(to: &request, config: config)
        request.httpBody = try BackupJsonCodec.encode(snapshot, pretty: false)

        let (_, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw WebDavError.message("Unexpected WebDAV response.")
        }
        if (200...299).contains(http.statusCode) {
            return http.value(forHTTPHeaderField: "ETag")
        } else if http.statusCode == 401 || http.statusCode == 403 {
            throw WebDavError.message("WebDAV write unauthorized (\(http.statusCode))")
        } else {
            throw WebDavError.message("WebDAV upload failed (\(http.statusCode))")
        }
    }

    private func ensureParentDirectories(
        baseUrl: String,
        remoteFilePath: String,
        config: DavConnectionConfig
    ) async {
        let segments = remoteFilePath
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            .split(separator: "/")
            .map(String.init)
            .filter { !$0.isEmpty }
        guard segments.count > 1 else { return }
        var cumulative = baseUrl
        for idx in 0..<(segments.count - 1) {
            cumulative += "/\(segments[idx])"
            guard let url = URL(string: "\(cumulative)/") else { continue }
            var req = URLRequest(url: url)
            req.httpMethod = "MKCOL"
            applyBasicAuth(to: &req, config: config)
            _ = try? await session.data(for: req)
        }
    }

    private func validateAndNormalizeBaseUrl(_ config: DavConnectionConfig) throws -> String {
        let raw = config.serverUrl.trimmingCharacters(in: .whitespacesAndNewlines)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard !raw.isEmpty else {
            throw WebDavError.message("WebDAV server URL is required.")
        }
        let lower = raw.lowercased()
        if lower.hasPrefix("http://") {
            guard config.allowInsecureHttp else {
                throw WebDavError.message("HTTPS is required by default. Enable 'Allow local HTTP' for LAN testing.")
            }
        } else if !lower.hasPrefix("https://") {
            throw WebDavError.message("Server URL must start with https://")
        }
        return raw
    }

    private func normalizeRemotePath(_ remotePath: String) -> String {
        let cleaned = remotePath.trimmingCharacters(in: .whitespacesAndNewlines)
        let target = cleaned.isEmpty ? "/cadence/cadence-sync.json" : cleaned
        return target.hasPrefix("/") ? target : "/\(target)"
    }

    private func applyBasicAuth(to request: inout URLRequest, config: DavConnectionConfig) {
        guard !config.username.isEmpty || !config.password.isEmpty else { return }
        let raw = "\(config.username):\(config.password)"
        let encoded = Data(raw.utf8).base64EncodedString()
        request.setValue("Basic \(encoded)", forHTTPHeaderField: "Authorization")
    }
}
