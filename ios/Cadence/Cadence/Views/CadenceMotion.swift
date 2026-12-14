import SwiftUI

/// How much the app moves. Matches the Android and web apps:
/// - none: changes happen instantly.
/// - snappy: quick, about 0.2 s.
/// - graceful: softer, about 0.45 s.
/// - auto: none when Reduce Motion is on, otherwise snappy.
enum AnimationStyle: String, CaseIterable, Identifiable {
    case auto = "AUTO"
    case none = "NONE"
    case snappy = "SNAPPY"
    case graceful = "GRACEFUL"

    var id: String { rawValue }

    var label: String {
        switch self {
        case .auto: return "Auto"
        case .none: return "None"
        case .snappy: return "Snappy"
        case .graceful: return "Graceful"
        }
    }

    var detail: String {
        switch self {
        case .auto: return "Snappy, or none when Reduce Motion is on"
        case .none: return "Changes happen instantly"
        case .snappy: return "Quick and crisp"
        case .graceful: return "Slower and softer"
        }
    }

    /// The animation to use, or nil for none.
    func animation(reduceMotion: Bool) -> Animation? {
        switch self {
        case .none: return nil
        case .snappy: return .snappy(duration: 0.2)
        case .graceful: return .smooth(duration: 0.45)
        case .auto: return reduceMotion ? nil : .snappy(duration: 0.2)
        }
    }
}

private struct CadenceMotionKey: EnvironmentKey {
    static let defaultValue: Animation? = .snappy(duration: 0.2)
}

extension EnvironmentValues {
    /// The app-wide animation from Settings > Appearance & Theme; nil means no motion.
    var cadenceMotion: Animation? {
        get { self[CadenceMotionKey.self] }
        set { self[CadenceMotionKey.self] = newValue }
    }
}

/// Puts the chosen animation into the environment, following Reduce Motion for Auto.
struct CadenceMotionProvider: ViewModifier {
    let style: AnimationStyle
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        content.environment(\.cadenceMotion, style.animation(reduceMotion: reduceMotion))
    }
}
