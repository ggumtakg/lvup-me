import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

public enum TactileStyle: Sendable {
    case emerald
    case sky
    case gold
    case violet
    case coral
    case neutral
}

private struct TactilePressButtonStyle: ButtonStyle {
    let style: TactileStyle
    let palette: GamePalette
    let height: CGFloat
    let cornerRadius: CGFloat
    let isEnabled: Bool

    private var colors: (face: Color, lip: Color, fg: Color, border: Color?) {
        if !isEnabled {
            return (
                palette.trackBg,
                palette.cardBorder.opacity(0.6),
                palette.textSecondary.opacity(0.65),
                palette.cardBorder
            )
        }
        switch style {
        case .emerald:
            return (palette.emerald, palette.emeraldLip, .white, nil)
        case .sky:
            return (palette.sky, palette.skyLip, .white, nil)
        case .gold:
            return (palette.gold, palette.goldLip, Color(hex: 0x241500), nil)
        case .violet:
            return (palette.violet, palette.violetLip, .white, nil)
        case .coral:
            return (palette.coral, palette.coralLip, .white, nil)
        case .neutral:
            return (palette.cardBg, palette.cardLip, palette.textPrimary, palette.cardBorder)
        }
    }

    func makeBody(configuration: Configuration) -> some View {
        let lipDepth: CGFloat = 4
        let pressed = configuration.isPressed && isEnabled
        let c = colors
        ZStack(alignment: .top) {
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(c.lip)
                .frame(height: height)
                .offset(y: lipDepth)

            HStack(spacing: 8) {
                configuration.label
            }
            .font(.system(size: 15, weight: .heavy, design: .rounded))
            .foregroundStyle(c.fg)
            .padding(.horizontal, 16)
            .frame(maxWidth: .infinity)
            .frame(height: height)
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(c.face)
            )
            .overlay(
                Group {
                    if let border = c.border {
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .strokeBorder(border, lineWidth: 1.5)
                    }
                }
            )
            .offset(y: pressed ? lipDepth * 0.75 : 0)
        }
        .frame(height: height + lipDepth)
        .animation(.easeOut(duration: 0.09), value: pressed)
    }
}

public struct TactileButton<Label: View>: View {
    @Environment(\.gamePalette) private var g
    @Environment(\.isEnabled) private var envEnabled

    public let style: TactileStyle
    public let height: CGFloat
    public let cornerRadius: CGFloat
    public let enabled: Bool
    public let action: () -> Void
    public let label: Label

    public init(
        style: TactileStyle = .emerald,
        height: CGFloat = 50,
        cornerRadius: CGFloat = 15,
        enabled: Bool = true,
        action: @escaping () -> Void,
        @ViewBuilder label: () -> Label
    ) {
        self.style = style
        self.height = height
        self.cornerRadius = cornerRadius
        self.enabled = enabled
        self.action = action
        self.label = label()
    }

    public var body: some View {
        Button(action: action) {
            label
        }
        .disabled(!enabled)
        .buttonStyle(
            TactilePressButtonStyle(
                style: style,
                palette: g,
                height: height,
                cornerRadius: cornerRadius,
                isEnabled: enabled && envEnabled
            )
        )
    }
}

public struct GamifiedCard<Content: View>: View {
    @Environment(\.gamePalette) private var g

    public var containerColor: Color?
    public var borderColor: Color?
    public var lipColor: Color?
    public var cornerRadius: CGFloat
    public let content: Content

    public init(
        containerColor: Color? = nil,
        borderColor: Color? = nil,
        lipColor: Color? = nil,
        cornerRadius: CGFloat = 18,
        @ViewBuilder content: () -> Content
    ) {
        self.containerColor = containerColor
        self.borderColor = borderColor
        self.lipColor = lipColor
        self.cornerRadius = cornerRadius
        self.content = content()
    }

    public var body: some View {
        let bg = containerColor ?? g.cardBg
        let border = borderColor ?? g.cardBorder
        let lip = lipColor ?? g.cardLip

        content
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(bg)
            )
            .overlay(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .strokeBorder(border, lineWidth: 1.5)
            )
            .background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(lip)
                    .offset(y: 3.5)
            )
            .padding(.bottom, 3.5)
    }
}

public struct ChunkyProgressBar: View {
    @Environment(\.gamePalette) private var g
    public var progress: Float
    public var fillColor: Color?
    public var height: CGFloat

    public init(progress: Float, fillColor: Color? = nil, height: CGFloat = 12) {
        self.progress = min(max(progress.isNaN ? 0 : progress, 0), 1)
        self.fillColor = fillColor
        self.height = height
    }

    public var body: some View {
        let barColor = fillColor ?? g.emerald
        GeometryReader { geo in
            let w = max(0, geo.size.width * CGFloat(progress))
            ZStack(alignment: .leading) {
                Capsule()
                    .fill(g.trackBg)
                    .frame(height: height)

                if w > 0 {
                    ZStack(alignment: .top) {
                        Capsule()
                            .fill(barColor)
                            .frame(width: max(height, w), height: height)

                        Capsule()
                            .fill(Color.white.opacity(0.28))
                            .frame(width: max(4, max(height, w) - 10), height: max(2.5, height * 0.24))
                            .padding(.top, max(2, height * 0.16))
                    }
                }
            }
        }
        .frame(height: height)
        .animation(.spring(response: 0.35, dampingFraction: 0.82), value: progress)
    }
}

public struct GamePillBadge: View {
    public var text: String
    public var containerColor: Color
    public var contentColor: Color
    public var systemImage: String?
    public var onClick: (() -> Void)?

    public init(
        text: String,
        containerColor: Color,
        contentColor: Color,
        systemImage: String? = nil,
        onClick: (() -> Void)? = nil
    ) {
        self.text = text
        self.containerColor = containerColor
        self.contentColor = contentColor
        self.systemImage = systemImage
        self.onClick = onClick
    }

    private var pillContent: some View {
        HStack(spacing: 5) {
            if let systemImage {
                Image(systemName: systemImage)
                    .font(.system(size: 11, weight: .bold))
            }
            Text(text)
                .font(.system(size: 12, weight: .heavy, design: .rounded))
                .lineLimit(1)
        }
        .foregroundStyle(contentColor)
        .padding(.horizontal, 10)
        .padding(.vertical, 5.5)
        .background(
            Capsule()
                .fill(containerColor)
        )
    }

    public var body: some View {
        if let onClick {
            Button(action: onClick) {
                pillContent
            }
            .buttonStyle(.plain)
        } else {
            pillContent
        }
    }
}

public enum ChoiceVisualState: Equatable, Sendable {
    case idle
    case correct
    case wrong
    case dimmed
}

public struct ChoiceTileCard: View {
    @Environment(\.gamePalette) private var g

    public var letter: String
    public var text: String
    public var state: ChoiceVisualState
    public var enabled: Bool
    public var onClick: () -> Void
    public var onSpeakChoice: (() -> Void)?
    public var isSpeakingChoice: Bool

    public init(
        letter: String,
        text: String,
        state: ChoiceVisualState = .idle,
        enabled: Bool = true,
        onClick: @escaping () -> Void,
        onSpeakChoice: (() -> Void)? = nil,
        isSpeakingChoice: Bool = false
    ) {
        self.letter = letter
        self.text = text
        self.state = state
        self.enabled = enabled
        self.onClick = onClick
        self.onSpeakChoice = onSpeakChoice
        self.isSpeakingChoice = isSpeakingChoice
    }

    private var styleColors: (bg: Color, border: Color, lip: Color, badgeBg: Color, badgeFg: Color, textOpacity: Double) {
        switch state {
        case .idle:
            return (g.cardBg, g.cardBorder, g.cardLip, g.skySoft, g.sky, 1.0)
        case .correct:
            return (g.emeraldSoft, g.emerald, g.emeraldLip, g.emerald, .white, 1.0)
        case .wrong:
            return (g.coralSoft, g.coral, g.coralLip, g.coral, .white, 1.0)
        case .dimmed:
            return (g.cardBg.opacity(0.6), g.cardBorder.opacity(0.5), g.cardLip.opacity(0.4), g.trackBg, g.textSecondary, 0.58)
        }
    }

    public var body: some View {
        let c = styleColors
        HStack(spacing: 12) {
            Button(action: {
                if enabled { onClick() }
            }) {
                HStack(spacing: 12) {
                    Text(letter)
                        .font(.system(size: 13, weight: .black, design: .rounded))
                        .foregroundStyle(c.badgeFg)
                        .frame(width: 30, height: 30)
                        .background(
                            RoundedRectangle(cornerRadius: 9, style: .continuous)
                                .fill(c.badgeBg)
                        )

                    Text(text)
                        .font(.system(size: 15.5, weight: .bold))
                        .foregroundStyle(g.textPrimary.opacity(c.textOpacity))
                        .multilineTextAlignment(.leading)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(!enabled)

            if let onSpeakChoice {
                Button(action: onSpeakChoice) {
                    Image(systemName: "speaker.wave.2.fill")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(isSpeakingChoice ? .white : g.sky)
                        .frame(width: 34, height: 34)
                        .background(
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .fill(isSpeakingChoice ? g.sky : g.skySoft)
                        )
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 13)
        .background(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .fill(c.bg)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(c.border, lineWidth: state == .correct || state == .wrong ? 2.0 : 1.5)
        )
        .background(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .fill(c.lip)
                .offset(y: 3)
        )
        .padding(.bottom, 3)
    }
}

#if canImport(UIKit)
/// Native TextKit 2 word-tappable label:
/// - When `ttsEnabled` is true, tapping any individual word speaks that word via `onSpeakWord(word, "\(keyPrefix):\(index)")`.
/// - While that word's `speakKey` matches `activeSpeakKey`, ONLY that word occurrence highlights in
///   Sky Blue (`#1CB0F6`) + Heavy Bold + Single Underline + soft Sky background!
public struct TappableTtsText: View {
    @Environment(\.gamePalette) private var g

    public var text: String
    public var keyPrefix: String
    public var ttsEnabled: Bool
    public var activeSpeakKey: String?
    public var onSpeakWord: (String, String) -> Void
    public var nonTappablePrefixUtf16Length: Int
    public var fontSize: CGFloat
    public var isBold: Bool
    public var textColor: Color?

    public init(
        text: String,
        keyPrefix: String,
        ttsEnabled: Bool,
        activeSpeakKey: String?,
        onSpeakWord: @escaping (String, String) -> Void,
        nonTappablePrefixUtf16Length: Int = 0,
        fontSize: CGFloat = 17,
        isBold: Bool = false,
        textColor: Color? = nil
    ) {
        self.text = text
        self.keyPrefix = keyPrefix
        self.ttsEnabled = ttsEnabled
        self.activeSpeakKey = activeSpeakKey
        self.onSpeakWord = onSpeakWord
        self.nonTappablePrefixUtf16Length = nonTappablePrefixUtf16Length
        self.fontSize = fontSize
        self.isBold = isBold
        self.textColor = textColor
    }

    public var body: some View {
        let resolvedColor = textColor ?? g.textPrimary
        if !ttsEnabled || text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            Text(text)
                .font(.system(size: fontSize, weight: isBold ? .heavy : .medium))
                .foregroundStyle(resolvedColor)
                .fixedSize(horizontal: false, vertical: true)
        } else {
            TappableTtsTextViewRepresentable(
                text: text,
                keyPrefix: keyPrefix,
                activeSpeakKey: activeSpeakKey,
                nonTappablePrefixUtf16Length: nonTappablePrefixUtf16Length,
                fontSize: fontSize,
                isBold: isBold,
                baseUIColor: UIColor(resolvedColor),
                highlightUIColor: UIColor(hex: 0x1CB0F6),
                highlightBgUIColor: g.isDark
                    ? UIColor(hex: 0x143144, alpha: 0.90)
                    : UIColor(hex: 0xDDF4FF, alpha: 0.95),
                onSpeakWord: onSpeakWord
            )
        }
    }
}

private final class IntrinsicTtsTextView: UITextView {
    var wordSpans: [TtsWordSpan] = []
    var keyPrefix: String = ""
    var onSpeakWord: ((String, String) -> Void)?

    @objc func handleWordTap(_ recognizer: UITapGestureRecognizer) {
        guard recognizer.state == .ended, !wordSpans.isEmpty else { return }
        let pt = recognizer.location(in: self)
        guard let pos = closestPosition(to: pt) else { return }
        let utf16Offset = offset(from: beginningOfDocument, to: pos)

        // Verify tap is near actual rendered glyph bounds (12pt slop) rather than far empty trailing whitespace
        if let nextPos = position(from: pos, offset: 1) ?? position(from: pos, offset: -1),
           let range = textRange(from: pos, to: nextPos) {
            let glyphRect = firstRect(for: range).insetBy(dx: -14, dy: -12)
            if !glyphRect.isNull && !glyphRect.isEmpty && !glyphRect.contains(pt) {
                return
            }
        }

        if let hit = wordSpans.first(where: { utf16Offset >= $0.utf16Start && utf16Offset < $0.utf16EndExclusive })
            ?? wordSpans.first(where: { utf16Offset == $0.utf16EndExclusive }) {
            onSpeakWord?(hit.word, "\(keyPrefix):\(hit.index)")
        }
    }
}

private struct TappableTtsTextViewRepresentable: UIViewRepresentable {
    let text: String
    let keyPrefix: String
    let activeSpeakKey: String?
    let nonTappablePrefixUtf16Length: Int
    let fontSize: CGFloat
    let isBold: Bool
    let baseUIColor: UIColor
    let highlightUIColor: UIColor
    let highlightBgUIColor: UIColor
    let onSpeakWord: (String, String) -> Void

    private var activeWordIndex: Int? {
        let prefix = "\(keyPrefix):"
        guard let activeSpeakKey, activeSpeakKey.hasPrefix(prefix) else { return nil }
        return Int(activeSpeakKey.dropFirst(prefix.count))
    }

    func makeUIView(context: Context) -> IntrinsicTtsTextView {
        let tv = IntrinsicTtsTextView()
        tv.isEditable = false
        tv.isSelectable = false
        tv.isScrollEnabled = false
        tv.backgroundColor = .clear
        tv.textContainerInset = .zero
        tv.textContainer.lineFragmentPadding = 0
        tv.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        tv.setContentCompressionResistancePriority(.required, for: .vertical)

        let tap = UITapGestureRecognizer(target: tv, action: #selector(IntrinsicTtsTextView.handleWordTap(_:)))
        tv.addGestureRecognizer(tap)
        return tv
    }

    func updateUIView(_ uiView: IntrinsicTtsTextView, context: Context) {
        let spans = TtsWordTokenizer.extractWords(text, minUtf16StartOffset: nonTappablePrefixUtf16Length)
        uiView.wordSpans = spans
        uiView.keyPrefix = keyPrefix
        uiView.onSpeakWord = onSpeakWord

        let baseFont = UIFont.systemFont(ofSize: fontSize, weight: isBold ? .heavy : .medium)
        let activeFont = UIFont.systemFont(ofSize: fontSize, weight: .black)

        let paragraph = NSMutableParagraphStyle()
        paragraph.lineSpacing = 4

        let attr = NSMutableAttributedString(
            string: text,
            attributes: [
                .font: baseFont,
                .foregroundColor: baseUIColor,
                .paragraphStyle: paragraph
            ]
        )

        let fullHighlight = (activeSpeakKey == keyPrefix)
        if fullHighlight {
            let fullRange = NSRange(location: 0, length: (text as NSString).length)
            attr.addAttributes([
                .foregroundColor: highlightUIColor,
                .font: activeFont
            ], range: fullRange)
        } else if let activeIdx = activeWordIndex,
                  let target = spans.first(where: { $0.index == activeIdx }),
                  target.utf16EndExclusive <= (text as NSString).length {
            attr.addAttributes([
                .foregroundColor: highlightUIColor,
                .font: activeFont,
                .underlineStyle: NSUnderlineStyle.single.rawValue,
                .underlineColor: highlightUIColor,
                .backgroundColor: highlightBgUIColor
            ], range: target.nsRange)
        }

        uiView.attributedText = attr
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: IntrinsicTtsTextView, context: Context) -> CGSize {
        let targetWidth = proposal.width ?? UIScreen.main.bounds.width - 64
        guard targetWidth > 0 else { return .zero }
        let fitting = uiView.sizeThatFits(CGSize(width: targetWidth, height: .greatestFiniteMagnitude))
        return CGSize(width: targetWidth, height: ceil(fitting.height))
    }
}
#endif
