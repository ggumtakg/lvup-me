import Foundation

public enum AppRoute: Hashable, Sendable {
    case onboarding
    case levelTest(OnboardingProposal)
    case study(subjectId: Int64, pinnedCardId: Int64? = nil, focusUnitId: Int64? = nil, extraPractice: Bool = false)
    case exam(subjectId: Int64, unitId: Int64? = nil)
    case curriculumEdit(subjectId: Int64)
}
