import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

public extension Color {
    init(hex: UInt32, alpha: Double = 1.0) {
        let r = Double((hex >> 16) & 0xFF) / 255.0
        let g = Double((hex >> 8) & 0xFF) / 255.0
        let b = Double(hex & 0xFF) / 255.0
        self.init(.sRGB, red: r, green: g, blue: b, opacity: alpha)
    }
}

#if canImport(UIKit)
public extension UIColor {
    convenience init(hex: UInt32, alpha: CGFloat = 1.0) {
        let r = CGFloat((hex >> 16) & 0xFF) / 255.0
        let g = CGFloat((hex >> 8) & 0xFF) / 255.0
        let b = CGFloat(hex & 0xFF) / 255.0
        self.init(red: r, green: g, blue: b, alpha: alpha)
    }
}
#endif

/// Exact Gamified Peaks design tokens ported 1:1 from Android Theme.kt
/// ("Aurora Peaks" Dark Mode & "Sunny Peaks" Light Mode).
public struct GamePalette: Equatable, Sendable {
    public let isDark: Bool
    public let emerald: Color
    public let emeraldLip: Color
    public let emeraldSoft: Color
    public let sky: Color
    public let skyLip: Color
    public let skySoft: Color
    public let gold: Color
    public let goldLip: Color
    public let goldSoft: Color
    public let violet: Color
    public let violetLip: Color
    public let violetSoft: Color
    public let coral: Color
    public let coralLip: Color
    public let coralSoft: Color
    public let cardBg: Color
    public let cardBorder: Color
    public let cardLip: Color
    public let trackBg: Color
    public let subtleSurface: Color
    public let background: Color
    public let textPrimary: Color
    public let textSecondary: Color

    public static let dark = GamePalette(
        isDark: true,
        emerald: Color(hex: 0x58CC02),
        emeraldLip: Color(hex: 0x439E00),
        emeraldSoft: Color(hex: 0x193616),
        sky: Color(hex: 0x1CB0F6),
        skyLip: Color(hex: 0x1286BF),
        skySoft: Color(hex: 0x143144),
        gold: Color(hex: 0xFFB020),
        goldLip: Color(hex: 0xCC8200),
        goldSoft: Color(hex: 0x3A2D12),
        violet: Color(hex: 0xCE82FF),
        violetLip: Color(hex: 0x9E52D1),
        violetSoft: Color(hex: 0x2D1E42),
        coral: Color(hex: 0xFF4B4B),
        coralLip: Color(hex: 0xCC2E2E),
        coralSoft: Color(hex: 0x3D1A1F, alpha: 0.85),
        cardBg: Color(hex: 0x182932, alpha: 0.88),
        cardBorder: Color(hex: 0x365363),
        cardLip: Color(hex: 0x233844),
        trackBg: Color(hex: 0x2A3E4A, alpha: 0.82),
        subtleSurface: Color(hex: 0x14232B, alpha: 0.86),
        background: Color(hex: 0x131F24),
        textPrimary: Color(hex: 0xF4F9FC),
        textSecondary: Color(hex: 0x94B0C0)
    )

    public static let light = GamePalette(
        isDark: false,
        emerald: Color(hex: 0x58CC02),
        emeraldLip: Color(hex: 0x46A302),
        emeraldSoft: Color(hex: 0xE7FAD6, alpha: 0.92),
        sky: Color(hex: 0x1CB0F6),
        skyLip: Color(hex: 0x1899D6),
        skySoft: Color(hex: 0xDDF4FF, alpha: 0.92),
        gold: Color(hex: 0xFF9600),
        goldLip: Color(hex: 0xCC7800),
        goldSoft: Color(hex: 0xFFF3D6, alpha: 0.92),
        violet: Color(hex: 0xA560E8),
        violetLip: Color(hex: 0x8442C7),
        violetSoft: Color(hex: 0xF3E8FF, alpha: 0.92),
        coral: Color(hex: 0xFF4B4B),
        coralLip: Color(hex: 0xD93636),
        coralSoft: Color(hex: 0xFFE5E5, alpha: 0.92),
        cardBg: Color(hex: 0xFFFFFF, alpha: 0.92),
        cardBorder: Color(hex: 0xD3E4EC),
        cardLip: Color(hex: 0xB7D1DE),
        trackBg: Color(hex: 0xDFECF3, alpha: 0.85),
        subtleSurface: Color(hex: 0xF4F9FC, alpha: 0.90),
        background: Color(hex: 0xF6F9FC),
        textPrimary: Color(hex: 0x1E293B),
        textSecondary: Color(hex: 0x5B7083)
    )
}

private struct GamePaletteKey: EnvironmentKey {
    static let defaultValue: GamePalette = .dark
}

public extension EnvironmentValues {
    var gamePalette: GamePalette {
        get { self[GamePaletteKey.self] }
        set { self[GamePaletteKey.self] = newValue }
    }
}

/// Full-bleed Peaks illustration background with atmospheric scrim matching Android LvUpBackground.
public struct LvUpBackground<Content: View>: View {
    @Environment(\.colorScheme) private var systemScheme
    public let themeMode: String
    public let content: Content

    public init(themeMode: String, @ViewBuilder content: () -> Content) {
        self.themeMode = themeMode
        self.content = content()
    }

    private var isDarkEffective: Bool {
        switch themeMode {
        case "DARK": return true
        case "LIGHT": return false
        default: return systemScheme == .dark
        }
    }

    public var body: some View {
        let palette: GamePalette = isDarkEffective ? .dark : .light
        ZStack {
            GeometryReader { geo in
                ZStack {
                    palette.background
                    Image(isDarkEffective ? "bg_peaks_dark" : "bg_peaks_light")
                        .resizable()
                        .scaledToFill()
                        .frame(width: geo.size.width, height: geo.size.height)
                        .clipped()
                        .opacity(isDarkEffective ? 0.55 : 0.62)

                    LinearGradient(
                        colors: isDarkEffective
                            ? [Color(hex: 0x0F191E, alpha: 0.68), Color(hex: 0x131F24, alpha: 0.80)]
                            : [Color(hex: 0xF6F9FC, alpha: 0.52), Color(hex: 0xF6F9FC, alpha: 0.75)],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                }
            }
            .ignoresSafeArea()

            content
                .foregroundStyle(palette.textPrimary)
        }
        .environment(\.gamePalette, palette)
    }
}

/// Responsive wrapping flow layout for badges and quick chips (iOS 17+ Layout protocol).
public struct WrappingFlowLayout: Layout {
    public var horizontalSpacing: CGFloat
    public var verticalSpacing: CGFloat

    public init(horizontalSpacing: CGFloat = 8, verticalSpacing: CGFloat = 8) {
        self.horizontalSpacing = horizontalSpacing
        self.verticalSpacing = verticalSpacing
    }

    public func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxWidth = proposal.width ?? .infinity
        var currentX: CGFloat = 0
        var currentY: CGFloat = 0
        var rowHeight: CGFloat = 0
        var usedWidth: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if currentX > 0 && currentX + size.width > maxWidth {
                currentX = 0
                currentY += rowHeight + verticalSpacing
                rowHeight = 0
            }
            usedWidth = max(usedWidth, currentX + size.width)
            rowHeight = max(rowHeight, size.height)
            currentX += size.width + horizontalSpacing
        }
        return CGSize(width: min(usedWidth, maxWidth), height: currentY + rowHeight)
    }

    public func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var currentX = bounds.minX
        var currentY = bounds.minY
        var rowHeight: CGFloat = 0

        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if currentX > bounds.minX && currentX + size.width > bounds.maxX {
                currentX = bounds.minX
                currentY += rowHeight + verticalSpacing
                rowHeight = 0
            }
            subview.place(
                at: CGPoint(x: currentX, y: currentY),
                anchor: .topLeading,
                proposal: ProposedViewSize(size)
            )
            rowHeight = max(rowHeight, size.height)
            currentX += size.width + horizontalSpacing
        }
    }
}
