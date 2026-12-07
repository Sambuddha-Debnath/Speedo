import SwiftUI

extension Color {
    init(hex: UInt32) {
        self.init(.sRGB,
                  red: Double((hex >> 16) & 0xFF) / 255,
                  green: Double((hex >> 8) & 0xFF) / 255,
                  blue: Double(hex & 0xFF) / 255,
                  opacity: 1)
    }
}

/// One set of colour tokens, the same values as the Android app's Styles (night and day).
struct Palette {
    let bg: Color
    let panel: Color
    let panel2: Color
    let line: Color
    let text: Color
    let muted: Color
    let accent: Color
    let onAccent: Color
    let good: Color
    let warn: Color
    let bad: Color
    let route: Color
    let dark: Bool

    static let accents: [(key: String, name: String)] = [
        ("blue", "Blue"), ("teal", "Teal"), ("orange", "Orange"), ("purple", "Purple"), ("green", "Green"),
    ]

    private static let nightAccent: [String: UInt32] = [
        "blue": 0x4DA3FF, "teal": 0x2EC4B6, "orange": 0xFF8A3D, "purple": 0xA78BFA, "green": 0x3DDC84,
    ]
    private static let dayAccent: [String: UInt32] = [
        "blue": 0x0A66D8, "teal": 0x0E8F84, "orange": 0xE0621B, "purple": 0x7C4DDB, "green": 0x15803D,
    ]

    static func of(accent: String, night: Bool) -> Palette {
        if night {
            return Palette(bg: Color(hex: 0x111416), panel: Color(hex: 0x1E2428), panel2: Color(hex: 0x2A3237),
                           line: Color(hex: 0x2A3237), text: Color(hex: 0xF2F4F5), muted: Color(hex: 0x9AA3A9),
                           accent: Color(hex: nightAccent[accent] ?? 0x4DA3FF), onAccent: Color(hex: 0x0B1220),
                           good: Color(hex: 0x3DDC84), warn: Color(hex: 0xFFB020), bad: Color(hex: 0xE53935),
                           route: Color(hex: 0x3D8BFF), dark: true)
        }
        return Palette(bg: Color(hex: 0xF3F5F6), panel: .white, panel2: Color(hex: 0xE1E6EA),
                       line: Color(hex: 0xDDE2E5), text: Color(hex: 0x0E1113), muted: Color(hex: 0x5A646B),
                       accent: Color(hex: dayAccent[accent] ?? 0x0A66D8), onAccent: .white,
                       good: Color(hex: 0x1B873F), warn: Color(hex: 0xB86E00), bad: Color(hex: 0xD32F2F),
                       route: Color(hex: 0x1A73E8), dark: false)
    }
}

/// Number and time formatting used on every screen.
enum Units {
    static func clock(_ d: Date) -> String {
        let f = DateFormatter()
        f.dateFormat = "HH:mm"
        return f.string(from: d)
    }

    static func day(_ d: Date) -> String {
        let f = DateFormatter()
        f.dateFormat = "EEE d MMM"
        return f.string(from: d)
    }

    static func whenShort(_ d: Date) -> String {
        let f = DateFormatter()
        f.dateFormat = "EEE HH:mm"
        return f.string(from: d)
    }

    static func km(_ km: Double) -> String {
        km >= 100 ? String(format: "%.0f", km) : String(format: "%.1f", km)
    }

    static func minutes(_ s: Double) -> String {
        let m = Int((s / 60).rounded())
        if m < 60 { return "\(m) min" }
        return "\(m / 60) h \(m % 60) min"
    }

    static func compass(_ deg: Double) -> String {
        let names = ["N", "NE", "E", "SE", "S", "SW", "W", "NW"]
        let i = Int(((deg.truncatingRemainder(dividingBy: 360) + 360 + 22.5) / 45).rounded(.down)) % 8
        return names[i]
    }
}

extension Double {
    /// nil for NaN (how SpeedoCore marks a missing number).
    var known: Double? { isNaN ? nil : self }
}

/// The rounded card every screen is built from.
struct Card<Content: View>: View {
    @EnvironmentObject var app: AppState
    var padding: CGFloat = 16
    @ViewBuilder var content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 8) { content() }
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(app.palette.panel, in: RoundedRectangle(cornerRadius: 22, style: .continuous))
    }
}

/// A round red-ringed speed-limit sign.
struct LimitSign: View {
    let kmh: Int
    var size: CGFloat = 64

    var body: some View {
        ZStack {
            Circle().fill(.white)
            Circle().stroke(Color(hex: 0xE53935), lineWidth: size * 0.11)
            Text("\(kmh)").font(.system(size: size * 0.38, weight: .bold, design: .rounded)).foregroundStyle(.black)
        }
        .frame(width: size, height: size)
    }
}

/// SF Symbol for a SpeedoCore maneuver kind.
func maneuverSymbol(_ kind: String) -> String {
    switch kind {
    case "LEFT", "SHARP_LEFT": return "arrow.turn.up.left"
    case "RIGHT", "SHARP_RIGHT": return "arrow.turn.up.right"
    case "SLIGHT_LEFT": return "arrow.up.left"
    case "SLIGHT_RIGHT": return "arrow.up.right"
    case "UTURN": return "arrow.uturn.down"
    case "ROUNDABOUT": return "arrow.triangle.turn.up.right.circle"
    case "ARRIVE": return "flag.checkered"
    case "DEPART": return "location.north.line"
    default: return "arrow.up"
    }
}
