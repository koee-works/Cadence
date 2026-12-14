import Foundation

struct CalDavTodoItem: Sendable {
    var href: String?
    var syncUuid: String
    var summary: String
    var description: String
    var status: String
    var dueAtMillis: Int64?
    var completedAtMillis: Int64?
    var lastModifiedMillis: Int64
    var categories: [String]
    var profileName: String?
    var ruleType: ScheduleRuleType?
    var intervalMinutes: Int?
    var colorArgb: Int64?
    var iconKey: String?
    var alertQuality: AlertQuality?
    var isActive: Bool?
    var setTimes: SetTimesSchedule? = nil
}

enum ICalVTodoCodec {
    private static func makeUtcFormatter() -> DateFormatter {
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.timeZone = TimeZone(secondsFromGMT: 0)
        fmt.dateFormat = "yyyyMMdd'T'HHmmss'Z'"
        return fmt
    }

    static func formatUtcMillis(_ millis: Int64) -> String {
        let date = Date(timeIntervalSince1970: Double(millis) / 1000.0)
        return makeUtcFormatter().string(from: date)
    }

    static func parseUtcTimestamp(_ raw: String?) -> Int64? {
        guard let value = raw?.trimmingCharacters(in: .whitespacesAndNewlines), !value.isEmpty else {
            return nil
        }
        if value.hasSuffix("Z"), let date = makeUtcFormatter().date(from: value) {
            return Int64(date.timeIntervalSince1970 * 1000)
        }
        if value.count >= 15 && value.contains("T") {
            let fmt = DateFormatter()
            fmt.locale = Locale(identifier: "en_US_POSIX")
            fmt.dateFormat = "yyyyMMdd'T'HHmmss"
            if let date = fmt.date(from: String(value.prefix(15))) {
                return Int64(date.timeIntervalSince1970 * 1000)
            }
        }
        if value.count == 8 {
            let fmt = DateFormatter()
            fmt.locale = Locale(identifier: "en_US_POSIX")
            fmt.dateFormat = "yyyyMMdd"
            if let date = fmt.date(from: value) {
                return Int64(date.timeIntervalSince1970 * 1000)
            }
        }
        return nil
    }

    static func encodeVTodo(
        routine: RoutineModel,
        tags: [TagModel],
        profileName: String
    ) -> String {
        let status: String
        if !routine.isActive {
            status = "CANCELLED"
        } else if routine.nextDueAtMillis == nil && routine.lastLoggedAtMillis != nil {
            status = "COMPLETED"
        } else {
            status = "NEEDS-ACTION"
        }

        let effectiveDue = routine.effectiveDueMillis
        let dtStamp = formatUtcMillis(TimeFormatters.nowMillis)
        let lastModified = formatUtcMillis(max(routine.updatedAtMillis, routine.createdAtMillis))
        let categories = tags.map { escapeText($0.name) }.joined(separator: ",")

        var lines: [String] = [
            "BEGIN:VCALENDAR",
            "VERSION:2.0",
            "PRODID:-//Cadence//Routine Tracker//EN",
            "BEGIN:VTODO",
            "UID:\(routine.syncUuid)@cadence.app",
            "DTSTAMP:\(dtStamp)",
            "LAST-MODIFIED:\(lastModified)",
            "SUMMARY:\(escapeText(routine.name))"
        ]
        if !routine.notes.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            lines.append("DESCRIPTION:\(escapeText(routine.notes))")
        }
        if let due = effectiveDue {
            lines.append("DUE:\(formatUtcMillis(due))")
        }
        if let lastLogged = routine.lastLoggedAtMillis {
            lines.append("COMPLETED:\(formatUtcMillis(lastLogged))")
        }
        lines.append("STATUS:\(status)")
        if !categories.isEmpty {
            lines.append("CATEGORIES:\(categories)")
        }
        lines.append("X-CADENCE-SYNC-UUID:\(routine.syncUuid)")
        lines.append("X-CADENCE-PROFILE-NAME:\(escapeText(profileName))")
        lines.append("X-CADENCE-RULE:\(routine.ruleTypeRaw)")
        if routine.ruleType == .setTimes, let setTimes = routine.setTimesSchedule {
            lines.append("X-CADENCE-SET-TIMES:\(escapeText(setTimes.toJsonString()))")
        }
        lines.append("X-CADENCE-INTERVAL:\(routine.intervalMinutes)")
        lines.append("X-CADENCE-ICON:\(routine.iconKey)")
        lines.append("X-CADENCE-COLOR:\(routine.colorArgb)")
        lines.append("X-CADENCE-ALERT:\(routine.alertQualityRaw)")
        lines.append("X-CADENCE-ACTIVE:\(routine.isActive)")
        lines.append("END:VTODO")
        lines.append("END:VCALENDAR")
        return lines.joined(separator: "\r\n") + "\r\n"
    }

    static func parseVTodos(icsContent: String, href: String? = nil) -> [CalDavTodoItem] {
        let unfolded = unfoldLines(icsContent)
        var results: [CalDavTodoItem] = []
        var inTodo = false
        var props: [String: String] = [:]

        for line in unfolded {
            let trimmed = line.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.caseInsensitiveCompare("BEGIN:VTODO") == .orderedSame {
                inTodo = true
                props.removeAll()
                continue
            }
            if trimmed.caseInsensitiveCompare("END:VTODO") == .orderedSame {
                if inTodo, let item = buildItem(props: props, href: href) {
                    results.append(item)
                }
                inTodo = false
                props.removeAll()
                continue
            }
            guard inTodo, let colonIdx = line.firstIndex(of: ":") else { continue }
            let rawName = String(line[..<colonIdx])
            let key = String(rawName.split(separator: ";").first ?? Substring(rawName)).uppercased()
            let val = String(line[line.index(after: colonIdx)...])
            props[key] = val
        }
        return results
    }

    private static func buildItem(props: [String: String], href: String?) -> CalDavTodoItem? {
        let rawUid: String?
        if let custom = props["X-CADENCE-SYNC-UUID"], !custom.isEmpty {
            rawUid = custom
        } else if let uid = props["UID"] {
            rawUid = uid.replacingOccurrences(of: "@cadence.app", with: "")
        } else {
            rawUid = nil
        }
        guard let rawUid else { return nil }
        let sanitized = rawUid.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: "[^a-zA-Z0-9_\\-]", with: "_", options: .regularExpression)
        guard !sanitized.isEmpty else { return nil }

        guard let rawSummary = props["SUMMARY"] else { return nil }
        let summary = unescapeText(rawSummary).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !summary.isEmpty else { return nil }

        let description = unescapeText(props["DESCRIPTION"] ?? "")
        let status = (props["STATUS"] ?? "NEEDS-ACTION").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let dueMillis = parseUtcTimestamp(props["DUE"])
        let completedMillis = parseUtcTimestamp(props["COMPLETED"])
        let lastModifiedMillis = parseUtcTimestamp(props["LAST-MODIFIED"])
            ?? parseUtcTimestamp(props["DTSTAMP"])
            ?? 0
        let categories = (props["CATEGORIES"] ?? "")
            .split(separator: ",")
            .map { unescapeText(String($0)).trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        let profileName = props["X-CADENCE-PROFILE-NAME"].map(unescapeText)?.trimmingCharacters(in: .whitespacesAndNewlines)
        let setTimes = props["X-CADENCE-SET-TIMES"].flatMap { SetTimesSchedule.sanitize(unescapeText($0)) }
        var ruleType = props["X-CADENCE-RULE"].flatMap { ScheduleRuleType(rawValue: $0.trimmingCharacters(in: .whitespacesAndNewlines)) }
        // A rule we can't run without its schedule falls back to On-Demand.
        if ruleType == .setTimes && setTimes == nil { ruleType = .manualOnly }
        let interval = props["X-CADENCE-INTERVAL"].flatMap { Int($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
        let colorArgb = props["X-CADENCE-COLOR"].flatMap { Int64($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
        let iconKey = props["X-CADENCE-ICON"]?.trimmingCharacters(in: .whitespacesAndNewlines)
        let alertQuality = props["X-CADENCE-ALERT"].flatMap { AlertQuality(rawValue: $0.trimmingCharacters(in: .whitespacesAndNewlines)) }
        let isActive: Bool?
        if let rawActive = props["X-CADENCE-ACTIVE"]?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() {
            isActive = (rawActive == "true") ? true : (rawActive == "false" ? false : nil)
        } else {
            isActive = nil
        }

        return CalDavTodoItem(
            href: href,
            syncUuid: sanitized,
            summary: summary,
            description: description,
            status: status,
            dueAtMillis: dueMillis,
            completedAtMillis: completedMillis,
            lastModifiedMillis: lastModifiedMillis,
            categories: categories,
            profileName: (profileName?.isEmpty == false) ? profileName : nil,
            ruleType: ruleType,
            intervalMinutes: interval,
            colorArgb: colorArgb,
            iconKey: (iconKey?.isEmpty == false) ? iconKey : nil,
            alertQuality: alertQuality,
            isActive: isActive,
            setTimes: setTimes
        )
    }

    private static func unfoldLines(_ raw: String) -> [String] {
        let normalized = raw.replacingOccurrences(of: "\r\n", with: "\n").replacingOccurrences(of: "\r", with: "\n")
        var lines: [String] = []
        for line in normalized.components(separatedBy: "\n") {
            if (line.hasPrefix(" ") || line.hasPrefix("\t")) && !lines.isEmpty {
                lines[lines.count - 1] += String(line.dropFirst())
            } else if !line.isEmpty {
                lines.append(line)
            }
        }
        return lines
    }

    private static func escapeText(_ input: String) -> String {
        input
            .replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: "\n", with: "\\n")
            .replacingOccurrences(of: ",", with: "\\,")
            .replacingOccurrences(of: ";", with: "\\;")
    }

    private static func unescapeText(_ input: String) -> String {
        input
            .replacingOccurrences(of: "\\n", with: "\n")
            .replacingOccurrences(of: "\\N", with: "\n")
            .replacingOccurrences(of: "\\,", with: ",")
            .replacingOccurrences(of: "\\;", with: ";")
            .replacingOccurrences(of: "\\\\", with: "\\")
    }
}

final class CalDavSyncAdapter: Sendable {
    enum CalDavError: LocalizedError {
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
        let target = try resolveCollectionUrl(config)
        guard let url = URL(string: target) else {
            throw CalDavError.message("Invalid CalDAV URL.")
        }
        var request = URLRequest(url: url)
        request.httpMethod = "PROPFIND"
        request.setValue("0", forHTTPHeaderField: "Depth")
        request.setValue("application/xml; charset=utf-8", forHTTPHeaderField: "Content-Type")
        applyAuth(to: &request, config: config)
        request.httpBody = Data("""
            <?xml version="1.0" encoding="utf-8" ?>
            <d:propfind xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">
              <d:prop>
                <d:resourcetype/>
                <d:displayname/>
              </d:prop>
            </d:propfind>
            """.utf8)

        let (_, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw CalDavError.message("Unexpected CalDAV server response.")
        }
        switch http.statusCode {
        case 200, 207:
            return "Connected to CalDAV server (\(http.statusCode))"
        case 401, 403:
            throw CalDavError.message("CalDAV authentication failed (\(http.statusCode))")
        default:
            throw CalDavError.message("CalDAV server returned \(http.statusCode)")
        }
    }

    func pullVtodos(config: DavConnectionConfig) async throws -> [CalDavTodoItem] {
        let target = try resolveCollectionUrl(config)
        guard let url = URL(string: target) else {
            throw CalDavError.message("Invalid CalDAV URL.")
        }
        var request = URLRequest(url: url)
        request.httpMethod = "REPORT"
        request.setValue("1", forHTTPHeaderField: "Depth")
        request.setValue("application/xml; charset=utf-8", forHTTPHeaderField: "Content-Type")
        applyAuth(to: &request, config: config)
        request.httpBody = Data("""
            <?xml version="1.0" encoding="utf-8" ?>
            <c:calendar-query xmlns:d="DAV:" xmlns:c="urn:ietf:params:xml:ns:caldav">
              <d:prop>
                <d:getetag/>
                <c:calendar-data/>
              </d:prop>
              <c:filter>
                <c:comp-filter name="VCALENDAR">
                  <c:comp-filter name="VTODO"/>
                </c:comp-filter>
              </c:filter>
            </c:calendar-query>
            """.utf8)

        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw CalDavError.message("Unexpected CalDAV response.")
        }
        switch http.statusCode {
        case 200, 207:
            let xml = String(data: data, encoding: .utf8) ?? ""
            return extractCalendarDataBlocks(from: xml).flatMap { (href, ics) in
                ICalVTodoCodec.parseVTodos(icsContent: ics, href: href)
            }
        case 404:
            return []
        case 401, 403:
            throw CalDavError.message("CalDAV auth failed (\(http.statusCode))")
        default:
            throw CalDavError.message("CalDAV REPORT failed (\(http.statusCode))")
        }
    }

    func pushRoutines(
        config: DavConnectionConfig,
        routines: [RoutineModel],
        tagsByUuid: [String: TagModel],
        profileNamesByUuid: [String: String],
        tombstones: [SyncTombstoneModel]
    ) async throws -> Int {
        let collectionUrl = try resolveCollectionUrl(config)
        var pushed = 0

        for routine in routines {
            let profileName = profileNamesByUuid[routine.profileSyncUuid] ?? "Personal"
            let tags = routine.tagSyncUuids.compactMap { tagsByUuid[$0] }
            let ics = ICalVTodoCodec.encodeVTodo(routine: routine, tags: tags, profileName: profileName)
            guard let itemUrl = URL(string: "\(collectionUrl)/\(routine.syncUuid).ics") else { continue }
            var req = URLRequest(url: itemUrl)
            req.httpMethod = "PUT"
            req.setValue("text/calendar; charset=utf-8", forHTTPHeaderField: "Content-Type")
            applyAuth(to: &req, config: config)
            req.httpBody = Data(ics.utf8)

            let (_, resp) = try await session.data(for: req)
            if let http = resp as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
                throw CalDavError.message("Failed uploading \(routine.name) (\(http.statusCode))")
            }
            pushed += 1
        }

        for tomb in tombstones where tomb.entityType == .routine {
            guard let delUrl = URL(string: "\(collectionUrl)/\(tomb.syncUuid).ics") else { continue }
            var delReq = URLRequest(url: delUrl)
            delReq.httpMethod = "DELETE"
            applyAuth(to: &delReq, config: config)
            _ = try? await session.data(for: delReq)
        }

        return pushed
    }

    private func extractCalendarDataBlocks(from xml: String) -> [(String?, String)] {
        let responsePattern = "<(?:[a-zA-Z0-9_]+:)?response\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_]+:)?response>"
        let hrefPattern = "<(?:[a-zA-Z0-9_]+:)?href\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_]+:)?href>"
        let calDataPattern = "<(?:[a-zA-Z0-9_]+:)?calendar-data\\b[^>]*>(.*?)</(?:[a-zA-Z0-9_]+:)?calendar-data>"

        let responseRegex = try? NSRegularExpression(pattern: responsePattern, options: [.dotMatchesLineSeparators, .caseInsensitive])
        let hrefRegex = try? NSRegularExpression(pattern: hrefPattern, options: [.dotMatchesLineSeparators, .caseInsensitive])
        let calRegex = try? NSRegularExpression(pattern: calDataPattern, options: [.dotMatchesLineSeparators, .caseInsensitive])

        let nsXml = xml as NSString
        let fullRange = NSRange(location: 0, length: nsXml.length)
        let responseMatches = responseRegex?.matches(in: xml, range: fullRange) ?? []

        var out: [(String?, String)] = []
        if responseMatches.isEmpty {
            let matches = calRegex?.matches(in: xml, range: fullRange) ?? []
            for m in matches where m.numberOfRanges > 1 {
                out.append((nil, decodeXmlEntities(nsXml.substring(with: m.range(at: 1)))))
            }
            return out
        }

        for m in responseMatches where m.numberOfRanges > 1 {
            let block = nsXml.substring(with: m.range(at: 1))
            let nsBlock = block as NSString
            let blockRange = NSRange(location: 0, length: nsBlock.length)
            let href: String?
            if let hm = hrefRegex?.firstMatch(in: block, range: blockRange), hm.numberOfRanges > 1 {
                href = nsBlock.substring(with: hm.range(at: 1)).trimmingCharacters(in: .whitespacesAndNewlines)
            } else {
                href = nil
            }
            if let cm = calRegex?.firstMatch(in: block, range: blockRange), cm.numberOfRanges > 1 {
                let cal = decodeXmlEntities(nsBlock.substring(with: cm.range(at: 1)))
                if !cal.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    out.append((href, cal))
                }
            }
        }
        return out
    }

    private func decodeXmlEntities(_ raw: String) -> String {
        raw
            .replacingOccurrences(of: "&lt;", with: "<")
            .replacingOccurrences(of: "&gt;", with: ">")
            .replacingOccurrences(of: "&amp;", with: "&")
            .replacingOccurrences(of: "&quot;", with: "\"")
            .replacingOccurrences(of: "&apos;", with: "'")
            .replacingOccurrences(of: "&#13;", with: "\r")
            .replacingOccurrences(of: "&#10;", with: "\n")
    }

    private func resolveCollectionUrl(_ config: DavConnectionConfig) throws -> String {
        let preferred = config.calDavCollectionUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        let fallback = config.serverUrl.trimmingCharacters(in: .whitespacesAndNewlines)
        let target = (preferred.isEmpty ? fallback : preferred).trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard !target.isEmpty else {
            throw CalDavError.message("CalDAV collection URL is required.")
        }
        let lower = target.lowercased()
        if lower.hasPrefix("http://") {
            guard config.allowInsecureHttp else {
                throw CalDavError.message("HTTPS is required by default. Enable 'Allow local HTTP' for LAN testing.")
            }
        } else if !lower.hasPrefix("https://") {
            throw CalDavError.message("CalDAV URL must start with https://")
        }
        return target
    }

    private func applyAuth(to request: inout URLRequest, config: DavConnectionConfig) {
        guard !config.username.isEmpty || !config.password.isEmpty else { return }
        let raw = "\(config.username):\(config.password)"
        let encoded = Data(raw.utf8).base64EncodedString()
        request.setValue("Basic \(encoded)", forHTTPHeaderField: "Authorization")
    }
}
