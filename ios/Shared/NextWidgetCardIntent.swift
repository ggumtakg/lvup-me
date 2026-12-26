import AppIntents
import Foundation

public struct NextWidgetCardIntent: AppIntent {
    public static var title: LocalizedStringResource = "다음 학습 카드 보기"
    public static var description = IntentDescription("LvUp Me 위젯의 학습 카드를 다음 개념으로 넘깁니다.")

    public init() {}

    public func perform() async throws -> some IntentResult {
        SharedWidgetBridge.advanceCard()
        return .result()
    }
}
