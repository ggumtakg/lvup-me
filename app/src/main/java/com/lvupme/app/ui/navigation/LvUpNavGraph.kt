package com.lvupme.app.ui.navigation

import android.util.Base64
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.lvupme.app.AppContainer
import com.lvupme.app.ui.exam.ExamScreen
import com.lvupme.app.ui.home.HomeScreen
import com.lvupme.app.ui.onboarding.CurriculumEditScreen
import com.lvupme.app.ui.onboarding.LevelTestScreen
import com.lvupme.app.ui.onboarding.OnboardingChatScreen
import com.lvupme.app.ui.onboarding.OnboardingProposal
import com.lvupme.app.ui.settings.SettingsScreen
import com.lvupme.app.ui.stats.StatsScreen
import com.lvupme.app.ui.study.StudyScreen
import com.lvupme.app.ui.theme.LvUpBackground
import com.lvupme.app.ui.theme.game
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object Routes {
    const val HOME = "home"
    const val STATS = "stats"
    const val SETTINGS = "settings"
    const val SETTINGS_AI_MODAL = "settings_ai_modal"
    const val ONBOARDING_CHAT = "onboarding_chat"
    const val LEVEL_TEST = "level_test/{proposalJson}"
    const val CURRICULUM_EDIT = "curriculum_edit/{subjectId}"
    const val STUDY = "study/{subjectId}?cardId={cardId}&unitId={unitId}&extraPractice={extraPractice}"
    const val EXAM = "exam/{subjectId}?unitId={unitId}"

    private val json = Json { ignoreUnknownKeys = true }

    fun levelTest(proposal: OnboardingProposal): String {
        val rawBytes = json.encodeToString(proposal).toByteArray(Charsets.UTF_8)
        val encoded = Base64.encodeToString(rawBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return "level_test/$encoded"
    }

    fun parseProposal(raw: String?): OnboardingProposal? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val decoded = String(
                Base64.decode(raw, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING),
                Charsets.UTF_8
            )
            json.decodeFromString<OnboardingProposal>(decoded)
        }.getOrNull()
    }

    fun study(subjectId: Long, cardId: Long = -1L, unitId: Long = -1L, extraPractice: Boolean = false) =
        "study/$subjectId?cardId=$cardId&unitId=$unitId&extraPractice=$extraPractice"

    fun exam(subjectId: Long, unitId: Long = -1L) =
        "exam/$subjectId?unitId=$unitId"

    fun curriculumEdit(subjectId: Long) =
        "curriculum_edit/$subjectId"
}

@Composable
fun LvUpNavGraph(
    container: AppContainer,
    deepLinkSubjectId: Long?,
    deepLinkCardId: Long?,
    onDeepLinkConsumed: () -> Unit
) {
    val navController = rememberNavController()

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val showBottomBar = currentRoute in listOf(Routes.HOME, Routes.STATS, Routes.SETTINGS)
    var settingsResetTick by rememberSaveable { mutableIntStateOf(0) }
    var pendingOpenAiSettings by rememberSaveable { mutableStateOf(false) }
    var pendingDeepLinkConfirm by remember { mutableStateOf<Pair<Long, Long>?>(null) }

    val navigateToTopLevelTab: (String) -> Unit = { targetRoute ->
        val activeRoute = navController.currentDestination?.route
        if (activeRoute != targetRoute) {
            if (targetRoute == Routes.HOME) {
                val popped = navController.popBackStack(Routes.HOME, inclusive = false)
                if (!popped) {
                    navController.navigate(Routes.HOME) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            inclusive = true
                        }
                        launchSingleTop = true
                    }
                }
            } else {
                navController.navigate(targetRoute) {
                    popUpTo(Routes.HOME) {
                        inclusive = false
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }

    val openAiApiSettings: () -> Unit = {
        val activeRoute = navController.currentDestination?.route
        if (activeRoute in listOf(Routes.ONBOARDING_CHAT, Routes.LEVEL_TEST, Routes.CURRICULUM_EDIT)) {
            navController.navigate(Routes.SETTINGS_AI_MODAL) {
                launchSingleTop = true
            }
        } else {
            pendingOpenAiSettings = true
            navigateToTopLevelTab(Routes.SETTINGS)
        }
    }

    val safePopBack: (NavBackStackEntry) -> Unit = { entry ->
        if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            navController.previousBackStackEntry != null
        ) {
            navController.popBackStack()
        }
    }

    val safeNavigate: (NavBackStackEntry, String) -> Unit = { fromEntry, route ->
        if (fromEntry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            navController.navigate(route) {
                launchSingleTop = true
            }
        }
    }

    val executeDeepLinkToStudy: (Long, Long) -> Unit = { targetSubId, targetCardId ->
        val activeEntry = navController.currentBackStackEntry
        val activeRoute = activeEntry?.destination?.route
        val activeSubjectId = activeEntry?.arguments?.getLong("subjectId") ?: -1L
        if (activeRoute == Routes.STUDY && activeSubjectId == targetSubId) {
            if (targetCardId > 0L) {
                activeEntry.savedStateHandle["deeplink_card_id"] = targetCardId
            }
        } else {
            navController.navigate(Routes.study(targetSubId, targetCardId)) {
                popUpTo(Routes.HOME) { inclusive = false }
                launchSingleTop = true
            }
        }
    }

    LaunchedEffect(deepLinkSubjectId, deepLinkCardId) {
        if (deepLinkSubjectId != null && deepLinkSubjectId > 0L) {
            val targetSubId = deepLinkSubjectId
            val targetCardId = deepLinkCardId ?: -1L
            try {
                val exists = container.database.subjectDao().getById(targetSubId) != null
                if (exists) {
                    val activeRoute = navController.currentDestination?.route
                    val inSensitiveFlow = activeRoute in listOf(
                        Routes.EXAM,
                        Routes.LEVEL_TEST,
                        Routes.ONBOARDING_CHAT,
                        Routes.CURRICULUM_EDIT,
                        Routes.SETTINGS_AI_MODAL
                    )
                    if (inSensitiveFlow) {
                        pendingDeepLinkConfirm = targetSubId to targetCardId
                    } else {
                        executeDeepLinkToStudy(targetSubId, targetCardId)
                    }
                }
            } finally {
                onDeepLinkConsumed()
            }
        }
    }

    val g = MaterialTheme.game
    val navItemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = g.sky,
        selectedTextColor = g.sky,
        indicatorColor = g.skySoft,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
    )

    Box(modifier = Modifier.fillMaxSize()) {
        LvUpBackground()
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            bottomBar = {
                if (showBottomBar) {
                    Column {
                        HorizontalDivider(thickness = 1.dp, color = g.cardBorder.copy(alpha = 0.7f))
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f),
                            tonalElevation = 0.dp
                        ) {
                        NavigationBarItem(
                            selected = currentRoute == Routes.HOME,
                            onClick = { navigateToTopLevelTab(Routes.HOME) },
                            colors = navItemColors,
                            icon = { Icon(Icons.Default.Home, contentDescription = "홈") },
                            label = { Text("홈", fontWeight = FontWeight.Bold) }
                        )
                        NavigationBarItem(
                            selected = currentRoute == Routes.STATS,
                            onClick = { navigateToTopLevelTab(Routes.STATS) },
                            colors = navItemColors,
                            icon = { Icon(Icons.Default.BarChart, contentDescription = "통계") },
                            label = { Text("통계", fontWeight = FontWeight.Bold) }
                        )
                        NavigationBarItem(
                            selected = currentRoute == Routes.SETTINGS,
                            onClick = {
                                if (currentRoute == Routes.SETTINGS) {
                                    settingsResetTick++
                                } else {
                                    pendingOpenAiSettings = false
                                    navigateToTopLevelTab(Routes.SETTINGS)
                                }
                            },
                            colors = navItemColors,
                            icon = { Icon(Icons.Default.Settings, contentDescription = "설정") },
                            label = { Text("설정", fontWeight = FontWeight.Bold) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            composable(Routes.HOME) { entry ->
                HomeScreen(
                    container = container,
                    onAddSubject = { safeNavigate(entry, Routes.ONBOARDING_CHAT) },
                    onOpenStudy = { id, unitId ->
                        safeNavigate(entry, Routes.study(id, unitId = unitId ?: -1L))
                    },
                    onOpenExam = { id, unitId ->
                        safeNavigate(entry, Routes.exam(id, unitId = unitId ?: -1L))
                    },
                    onOpenSettings = openAiApiSettings,
                    onEditCurriculum = { id ->
                        safeNavigate(entry, Routes.curriculumEdit(id))
                    }
                )
            }
            composable(Routes.STATS) { entry ->
                StatsScreen(
                    container = container,
                    onPracticeWeakCard = { subjectId, cardId ->
                        safeNavigate(entry, Routes.study(subjectId, cardId))
                    },
                    onOpenStudy = { subjectId ->
                        safeNavigate(entry, Routes.study(subjectId))
                    }
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    container = container,
                    resetToRootTick = settingsResetTick,
                    openAiSettings = pendingOpenAiSettings,
                    onOpenAiSettingsConsumed = { pendingOpenAiSettings = false }
                )
            }
            composable(Routes.SETTINGS_AI_MODAL) { entry ->
                SettingsScreen(
                    container = container,
                    standaloneAiModal = true,
                    onExitStandaloneModal = { safePopBack(entry) }
                )
            }
            composable(
                route = Routes.CURRICULUM_EDIT,
                arguments = listOf(navArgument("subjectId") { type = NavType.LongType })
            ) { entry ->
                val subjectId = entry.arguments?.getLong("subjectId") ?: return@composable
                CurriculumEditScreen(
                    container = container,
                    subjectId = subjectId,
                    onBack = { safePopBack(entry) },
                    onOpenSettings = openAiApiSettings,
                    onAppliedAndStartStudy = { revisedSubjectId ->
                        if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            navController.navigate(Routes.study(revisedSubjectId)) {
                                popUpTo(Routes.HOME) { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }
            composable(Routes.ONBOARDING_CHAT) { entry ->
                OnboardingChatScreen(
                    container = container,
                    onBack = { safePopBack(entry) },
                    onOpenSettings = openAiApiSettings,
                    onProceedToLevelTest = { proposal ->
                        safeNavigate(entry, Routes.levelTest(proposal))
                    }
                )
            }
            composable(
                route = Routes.LEVEL_TEST,
                arguments = listOf(navArgument("proposalJson") { type = NavType.StringType })
            ) { entry ->
                val proposal = Routes.parseProposal(entry.arguments?.getString("proposalJson"))
                if (proposal == null) {
                    LaunchedEffect(Unit) {
                        if (navController.previousBackStackEntry != null) {
                            navController.popBackStack()
                        }
                    }
                } else {
                    LevelTestScreen(
                        container = container,
                        proposal = proposal,
                        onBack = { safePopBack(entry) },
                        onOpenSettings = openAiApiSettings,
                        onFinished = { newSubjectId ->
                            if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                navController.navigate(Routes.study(newSubjectId)) {
                                    popUpTo(Routes.HOME) { inclusive = false }
                                    launchSingleTop = true
                                }
                            }
                        }
                    )
                }
            }
            composable(
                route = Routes.STUDY,
                arguments = listOf(
                    navArgument("subjectId") { type = NavType.LongType },
                    navArgument("cardId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("unitId") { type = NavType.LongType; defaultValue = -1L },
                    navArgument("extraPractice") { type = NavType.BoolType; defaultValue = false }
                )
            ) { entry ->
                val subjectId = entry.arguments?.getLong("subjectId") ?: return@composable
                if (!entry.savedStateHandle.contains("deeplink_card_id")) {
                    entry.savedStateHandle["deeplink_card_id"] = entry.arguments?.getLong("cardId") ?: -1L
                }
                val liveDeepLinkCardId by entry.savedStateHandle
                    .getStateFlow("deeplink_card_id", -1L)
                    .collectAsState()
                val effectivePinnedCardId = liveDeepLinkCardId.takeIf { it > 0L }
                val unitId = entry.arguments?.getLong("unitId")?.takeIf { it > 0L }
                val extraPractice = entry.arguments?.getBoolean("extraPractice") ?: false
                StudyScreen(
                    container = container,
                    subjectId = subjectId,
                    initialPinnedCardId = effectivePinnedCardId,
                    initialFocusUnitId = unitId,
                    initialExtraPractice = extraPractice,
                    onPinnedCardConsumed = {
                        entry.savedStateHandle["deeplink_card_id"] = -1L
                    },
                    onBack = { safePopBack(entry) },
                    onOpenExam = { id, targetUnitId ->
                        safeNavigate(entry, Routes.exam(id, unitId = targetUnitId ?: -1L))
                    },
                    onEditCurriculum = { id ->
                        safeNavigate(entry, Routes.curriculumEdit(id))
                    }
                )
            }
            composable(
                route = Routes.EXAM,
                arguments = listOf(
                    navArgument("subjectId") { type = NavType.LongType },
                    navArgument("unitId") { type = NavType.LongType; defaultValue = -1L }
                )
            ) { entry ->
                val subjectId = entry.arguments?.getLong("subjectId") ?: return@composable
                val unitId = entry.arguments?.getLong("unitId")?.takeIf { it > 0L }
                ExamScreen(
                    container = container,
                    subjectId = subjectId,
                    initialUnitId = unitId,
                    onBack = { safePopBack(entry) },
                    onGoStudy = { id, targetUnitId, extraPractice ->
                        if (entry.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            navController.navigate(
                                Routes.study(id, unitId = targetUnitId ?: -1L, extraPractice = extraPractice)
                            ) {
                                popUpTo(Routes.HOME) { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    },
                    onEditCurriculum = { id ->
                        safeNavigate(entry, Routes.curriculumEdit(id))
                    }
                )
            }
        }

        pendingDeepLinkConfirm?.let { (targetSubId, targetCardId) ->
            AlertDialog(
                onDismissRequest = { pendingDeepLinkConfirm = null },
                title = { Text("학습 카드로 이동할까요?", fontWeight = FontWeight.ExtraBold) },
                text = {
                    Text("현재 진행 중인 시험 또는 AI 설계 화면을 나가고 선택한 학습 카드로 이동합니다. 계속할까요?")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingDeepLinkConfirm = null
                            executeDeepLinkToStudy(targetSubId, targetCardId)
                        }
                    ) {
                        Text("이동하기", color = g.coral, fontWeight = FontWeight.ExtraBold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeepLinkConfirm = null }) {
                        Text("현재 화면 유지", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }
    }
    }
}
