import Foundation

/// Invite codes for shared profiles: "keycards" like H7K9-M2PU.
///
/// - 8 characters from an alphabet without look-alikes (no 0/O, 1/I/L), shown as XXXX-XXXX.
/// - The last character is a check character: the sum of each character's value times its
///   position (1 to 7), mod 31. Because 31 is prime, this catches every single mistyped
///   character and every swap of two neighbours before anything is sent.
///
/// Port of web/src/sync/inviteCodes.ts; shared test vectors: H7K9M2P → U, AAAAAAA → A, 9999999 → D.
enum InviteCodes {
    static let alphabet = Array("ABCDEFGHJKMNPQRSTUVWXYZ23456789")
    /// How long a new invite code stays valid.
    static let lifetimeMillis: Int64 = 24 * 60 * 60 * 1000

    static let lengthMessage = "Enter the 8-character code, like H7K9-M2PU."
    static let typoMessage = "That code doesn’t look right. Check it for typos, or ask for a new code."

    /// Check character for the first 7 characters: sum of value × position (1-based), mod 31.
    static func checkCharacter(_ body: [Character]) -> Character? {
        var sum = 0
        for (i, ch) in body.enumerated() {
            guard let value = alphabet.firstIndex(of: ch) else { return nil }
            sum += (i + 1) * value
        }
        return alphabet[sum % alphabet.count]
    }

    enum Parsed: Equatable {
        case valid(String)
        case wrongLength
        case typo
    }

    /// Cleans up what someone typed or pasted and checks it before any lookup.
    static func parse(_ raw: String) -> Parsed {
        let cleaned = Array(raw.uppercased().filter { ("A"..."Z").contains($0) || ("0"..."9").contains($0) })
        guard cleaned.count == 8 else { return .wrongLength }
        guard cleaned.allSatisfy({ alphabet.contains($0) }),
              checkCharacter(Array(cleaned.prefix(7))) == cleaned[7] else { return .typo }
        return .valid("\(String(cleaned.prefix(4)))-\(String(cleaned.suffix(4)))")
    }

    /// A stored code in the current format, or nil (none, or a pre-keycard code).
    static func normalize(_ raw: String?) -> String? {
        if case .valid(let code) = parse(raw ?? "") { return code }
        return nil
    }

    /// A new random code with its check character.
    static func generate() -> String {
        var generator = SystemRandomNumberGenerator()
        let body = (0..<7).map { _ in alphabet[Int.random(in: 0..<alphabet.count, using: &generator)] }
        let code = body + [checkCharacter(body)!]
        return "\(String(code.prefix(4)))-\(String(code.suffix(4)))"
    }

    /// "in 23 hours", "in 45 minutes", or "soon".
    static func formatExpiry(_ expiresAtMillis: Int64, now: Int64 = Int64(Date().timeIntervalSince1970 * 1000)) -> String {
        let minutes = Int((Double(expiresAtMillis - now) / 60_000).rounded())
        if minutes >= 90 { return "in \(Int((Double(minutes) / 60).rounded())) hours" }
        if minutes >= 2 { return "in \(minutes) minutes" }
        return "soon"
    }
}
