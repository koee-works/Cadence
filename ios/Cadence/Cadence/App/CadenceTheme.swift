import SwiftUI

extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }

    /// Decodes both Android Jetpack Compose `Color.value.toLong()` (64-bit sRGB high-word packed)
    /// and standard 32-bit ARGB integers (`0xAARRGGBB`).
    init(cadenceArgb rawValue: Int64) {
        let u = UInt64(bitPattern: rawValue)
        let argb32: UInt32
        if u == 0 {
            argb32 = 0xFF2B5B4E
        } else if (u & 0x0000_0000_FFFF_FFFF) == 0 && (u >> 32) != 0 {
            argb32 = UInt32(truncatingIfNeeded: u >> 32)
        } else {
            argb32 = UInt32(truncatingIfNeeded: u)
        }
        let a = Double((argb32 >> 24) & 0xFF) / 255.0
        let r = Double((argb32 >> 16) & 0xFF) / 255.0
        let g = Double((argb32 >> 8) & 0xFF) / 255.0
        let b = Double(argb32 & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: a > 0 ? a : 1.0)
    }
}

struct CadencePalette {
    let colorScheme: ColorScheme

    var primary: Color {
        colorScheme == .dark ? Color(hex: 0x8CD4C2) : Color(hex: 0x2B5B4E)
    }

    var onPrimary: Color {
        colorScheme == .dark ? Color(hex: 0x03372C) : .white
    }

    var primaryContainer: Color {
        colorScheme == .dark ? Color(hex: 0x164E41) : Color(hex: 0xBCECE0)
    }

    var onPrimaryContainer: Color {
        colorScheme == .dark ? Color(hex: 0xBCECE0) : Color(hex: 0x072B22)
    }

    var secondary: Color {
        colorScheme == .dark ? Color(hex: 0xF2A791) : Color(hex: 0xB85A3F)
    }

    var tertiary: Color {
        colorScheme == .dark ? Color(hex: 0xC4C6FF) : Color(hex: 0x5D5F8D)
    }

    var background: Color {
        colorScheme == .dark ? Color(hex: 0x111413) : Color(hex: 0xF2EDE3)
    }

    var cardSurface: Color {
        colorScheme == .dark ? Color(hex: 0x212624) : .white
    }

    var sectionSurface: Color {
        colorScheme == .dark ? Color(hex: 0x181C1A) : Color(hex: 0xFAF7F1)
    }

    var cardBorder: Color {
        colorScheme == .dark ? Color(hex: 0x2F3633) : Color(hex: 0xE3DDD0)
    }

    var onSurface: Color {
        colorScheme == .dark ? Color(hex: 0xE3E4E0) : Color(hex: 0x1A1C1B)
    }

    var onSurfaceVariant: Color {
        colorScheme == .dark ? Color(hex: 0xC4C8C3) : Color(hex: 0x474945)
    }

    var onTrackContainer: Color {
        colorScheme == .dark ? Color(hex: 0x144236) : Color(hex: 0xD5F0E6)
    }

    var onTrackContent: Color {
        colorScheme == .dark ? Color(hex: 0x9BE3CE) : Color(hex: 0x0E4537)
    }

    var dueSoonContainer: Color {
        colorScheme == .dark ? Color(hex: 0x4F3200) : Color(hex: 0xFFEAC4)
    }

    var dueSoonContent: Color {
        colorScheme == .dark ? Color(hex: 0xFFD68A) : Color(hex: 0x6B4200)
    }

    var overdueContainer: Color {
        colorScheme == .dark ? Color(hex: 0x5C1910) : Color(hex: 0xFFDAD4)
    }

    var overdueContent: Color {
        colorScheme == .dark ? Color(hex: 0xFFB4A8) : Color(hex: 0x8F2212)
    }

    var waitingContainer: Color {
        colorScheme == .dark ? Color(hex: 0x2D3059) : Color(hex: 0xE4E2FF)
    }

    var waitingContent: Color {
        colorScheme == .dark ? Color(hex: 0xC8CAFF) : Color(hex: 0x2D2F5E)
    }

    var heroCardGradient: LinearGradient {
        LinearGradient(
            colors: colorScheme == .dark
                ? [Color(hex: 0x17362E), Color(hex: 0x245245)]
                : [Color(hex: 0x234D42), Color(hex: 0x397062)],
            startPoint: .topLeading,
            endPoint: .bottomTrailing
        )
    }

    var heroRingAccent: Color {
        colorScheme == .dark ? Color(hex: 0x9BE3CE) : Color(hex: 0xBCECE0)
    }
}

enum CadenceTagPalette {
    struct Swatch: Identifiable {
        let index: Int
        let name: String
        let argb32: UInt32

        var id: Int { index }

        /// Encodes as Jetpack Compose `Color(argb32).value.toLong()` so synced records match Android 1:1.
        var composeColorArgb: Int64 {
            Int64(bitPattern: UInt64(argb32) << 32)
        }

        var color: Color {
            Color(cadenceArgb: composeColorArgb)
        }
    }

    static let swatches: [Swatch] = [
        Swatch(index: 0, name: "Botanical Sage", argb32: 0xFF2B5B4E),
        Swatch(index: 1, name: "Warm Terracotta", argb32: 0xFFB85A3F),
        Swatch(index: 2, name: "Dusk Lavender", argb32: 0xFF5D5F8D),
        Swatch(index: 3, name: "Honey Amber", argb32: 0xFFC48B28),
        Swatch(index: 4, name: "Coastal Teal", argb32: 0xFF357A8C),
        Swatch(index: 5, name: "Berry Rose", argb32: 0xFF9E4B6C),
        Swatch(index: 6, name: "Olive Leaf", argb32: 0xFF5A7D43),
        Swatch(index: 7, name: "Warm Walnut", argb32: 0xFF7A5C43),
    ]

    static func colorArgb(at index: Int) -> Int64 {
        let safeIndex = ((index % swatches.count) + swatches.count) % swatches.count
        return swatches[safeIndex].composeColorArgb
    }
}

enum RoutineIconCategory: String, CaseIterable {
    case care = "Care"
    case health = "Health"
    case fitness = "Fitness"
    case work = "Work"
    case home = "Home"
    case time = "Time"
}

struct RoutineIconChoice: Identifiable, Hashable {
    let key: String
    let label: String
    let sfSymbol: String
    let category: RoutineIconCategory

    var id: String { key }
}

enum RoutineIcons {
    static let allChoices: [RoutineIconChoice] = [
        // Care & Parenting
        RoutineIconChoice(key: "child_care", label: "Care", sfSymbol: "figure.and.child.holdinghands", category: .care),
        RoutineIconChoice(key: "baby_changing_station", label: "Diaper", sfSymbol: "heart.text.square.fill", category: .care),
        RoutineIconChoice(key: "crib", label: "Crib / Nap", sfSymbol: "bed.double.fill", category: .care),
        RoutineIconChoice(key: "stroller", label: "Stroller", sfSymbol: "stroller.fill", category: .care),
        RoutineIconChoice(key: "restaurant", label: "Feeding", sfSymbol: "fork.knife", category: .care),
        RoutineIconChoice(key: "local_cafe", label: "Bottle / Drink", sfSymbol: "cup.and.saucer.fill", category: .care),
        RoutineIconChoice(key: "bathtub", label: "Bath", sfSymbol: "bathtub.fill", category: .care),
        RoutineIconChoice(key: "water_drop", label: "Wipe / Water", sfSymbol: "drop.fill", category: .care),

        // Health & Wellness
        RoutineIconChoice(key: "medication", label: "Meds", sfSymbol: "pills.fill", category: .health),
        RoutineIconChoice(key: "vaccines", label: "Drops / Dose", sfSymbol: "syringe.fill", category: .health),
        RoutineIconChoice(key: "thermostat", label: "Temperature", sfSymbol: "thermometer.medium", category: .health),
        RoutineIconChoice(key: "monitor_heart", label: "Vitals", sfSymbol: "waveform.path.ecg", category: .health),
        RoutineIconChoice(key: "favorite", label: "Health", sfSymbol: "heart.fill", category: .health),
        RoutineIconChoice(key: "bedtime", label: "Sleep", sfSymbol: "moon.stars.fill", category: .health),
        RoutineIconChoice(key: "spa", label: "Calm", sfSymbol: "leaf.fill", category: .health),
        RoutineIconChoice(key: "mood", label: "Mood", sfSymbol: "face.smiling.fill", category: .health),

        // Fitness & Outdoors
        RoutineIconChoice(key: "directions_walk", label: "Walk", sfSymbol: "figure.walk", category: .fitness),
        RoutineIconChoice(key: "directions_run", label: "Run", sfSymbol: "figure.run", category: .fitness),
        RoutineIconChoice(key: "fitness_center", label: "Workout", sfSymbol: "dumbbell.fill", category: .fitness),
        RoutineIconChoice(key: "directions_bike", label: "Cycling", sfSymbol: "bicycle", category: .fitness),
        RoutineIconChoice(key: "pool", label: "Swim", sfSymbol: "figure.pool.swim", category: .fitness),
        RoutineIconChoice(key: "self_improvement", label: "Stretch / Focus", sfSymbol: "figure.mind.and.body", category: .fitness),
        RoutineIconChoice(key: "park", label: "Outdoors", sfSymbol: "tree.fill", category: .fitness),
        RoutineIconChoice(key: "wb_sunny", label: "Daytime", sfSymbol: "sun.max.fill", category: .fitness),

        // Work & Study
        RoutineIconChoice(key: "laptop_mac", label: "Work", sfSymbol: "laptopcomputer", category: .work),
        RoutineIconChoice(key: "menu_book", label: "Read / Study", sfSymbol: "book.fill", category: .work),
        RoutineIconChoice(key: "edit_note", label: "Journal", sfSymbol: "square.and.pencil", category: .work),
        RoutineIconChoice(key: "lightbulb", label: "Idea", sfSymbol: "lightbulb.fill", category: .work),
        RoutineIconChoice(key: "headphones", label: "Audio", sfSymbol: "headphones", category: .work),
        RoutineIconChoice(key: "coffee", label: "Coffee Break", sfSymbol: "mug.fill", category: .work),
        RoutineIconChoice(key: "email", label: "Inbox", sfSymbol: "envelope.fill", category: .work),
        RoutineIconChoice(key: "checklist", label: "Checklist", sfSymbol: "checklist", category: .work),

        // Home & Pets
        RoutineIconChoice(key: "home", label: "Home", sfSymbol: "house.fill", category: .home),
        RoutineIconChoice(key: "cleaning_services", label: "Tidy", sfSymbol: "sparkles", category: .home),
        RoutineIconChoice(key: "local_laundry_service", label: "Laundry", sfSymbol: "washer.fill", category: .home),
        RoutineIconChoice(key: "kitchen", label: "Kitchen", sfSymbol: "refrigerator.fill", category: .home),
        RoutineIconChoice(key: "pets", label: "Pets", sfSymbol: "pawprint.fill", category: .home),
        RoutineIconChoice(key: "yard", label: "Plants", sfSymbol: "camera.macro", category: .home),
        RoutineIconChoice(key: "shopping_cart", label: "Errands", sfSymbol: "cart.fill", category: .home),
        RoutineIconChoice(key: "music_note", label: "Music", sfSymbol: "music.note", category: .home),

        // Time & Badges
        RoutineIconChoice(key: "schedule", label: "Routine", sfSymbol: "clock.fill", category: .time),
        RoutineIconChoice(key: "timer", label: "Timer", sfSymbol: "timer", category: .time),
        RoutineIconChoice(key: "alarm", label: "Alarm", sfSymbol: "alarm.fill", category: .time),
        RoutineIconChoice(key: "notifications_active", label: "Alert", sfSymbol: "bell.badge.fill", category: .time),
        RoutineIconChoice(key: "star", label: "Milestone", sfSymbol: "star.fill", category: .time),
        RoutineIconChoice(key: "bolt", label: "Energy", sfSymbol: "bolt.fill", category: .time),
        RoutineIconChoice(key: "eco", label: "Nature", sfSymbol: "leaf.circle.fill", category: .time),
        RoutineIconChoice(key: "label", label: "Tag", sfSymbol: "tag.fill", category: .time),
    ]

    private static let symbolsByKey: [String: String] = Dictionary(
        uniqueKeysWithValues: allChoices.map { ($0.key, $0.sfSymbol) }
    )

    static func symbol(for key: String) -> String {
        symbolsByKey[key] ?? "clock.fill"
    }
}
