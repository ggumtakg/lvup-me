package com.lvupme.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lvupme.app.AppContainer
import com.lvupme.app.ui.theme.GamePillBadge
import com.lvupme.app.ui.theme.GamifiedCard
import com.lvupme.app.ui.theme.TactileButton
import com.lvupme.app.ui.theme.TactileStyle
import com.lvupme.app.ui.theme.game
import com.lvupme.app.ui.viewmodel.CurriculumRevisionViewModel
import com.lvupme.app.ui.viewmodel.lvUpViewModelFactory
import kotlinx.coroutines.flow.map

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CurriculumEditScreen(
    container: AppContainer,
    subjectId: Long,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onAppliedAndStartStudy: (Long) -> Unit
) {
    val vm: CurriculumRevisionViewModel = viewModel(
        key = "curriculum_revision_$subjectId",
        factory = lvUpViewModelFactory { CurriculumRevisionViewModel(container, subjectId) }
    )
    val listState = rememberLazyListState()
    val g = MaterialTheme.game
    val lifecycleOwner = LocalLifecycleOwner.current
    val apiKeyState by remember {
        container.settingsRepository.apiKeyFlow.map<String, String?> { it }
    }.collectAsState(initial = null)
    val isApiKeyMissing = apiKeyState != null && apiKeyState!!.isBlank()
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showApplyConfirmDialog by remember { mutableStateOf(false) }

    val hasConversation = vm.messages.size > 1 && vm.appliedResult == null
    val handleBack: () -> Unit = {
        when {
            vm.isApplying -> Unit
            hasConversation -> showDiscardDialog = true
            else -> onBack()
        }
    }

    BackHandler(enabled = vm.isApplying || hasConversation) {
        handleBack()
    }

    LaunchedEffect(vm.appliedResult, lifecycleOwner) {
        if (vm.appliedResult != null) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                onAppliedAndStartStudy(subjectId)
            }
        }
    }

    LaunchedEffect(vm.messages.size, vm.pendingProposal) {
        if (vm.messages.isNotEmpty()) {
            val targetIdx = if (vm.pendingProposal != null) vm.messages.size else vm.messages.lastIndex
            runCatching { listState.animateScrollToItem(targetIdx.coerceAtLeast(0)) }
        }
    }

    val snap = vm.snapshot

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent
                ),
                title = {
                    Text(
                        text = snap?.let { "AI 커리큘럼 수정 · ${it.subject.name}" } ?: "AI 커리큘럼 수정",
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = handleBack, enabled = !vm.isApplying) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            if (snap != null) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    GamePillBadge(
                        text = "완료 보존 ${snap.completedUnits.size}단원",
                        containerColor = g.emeraldSoft,
                        contentColor = g.emerald,
                        icon = Icons.Default.CheckCircle
                    )
                    GamePillBadge(
                        text = if (snap.remainingUnits.isEmpty()) {
                            "모든 기존 단원 완료 (총 ${snap.totalUnitsCount}단원)"
                        } else {
                            "남은 재구성 ${snap.remainingUnits.size}단원 (현재 총 ${snap.totalUnitsCount}단원)"
                        },
                        containerColor = g.violetSoft,
                        contentColor = g.violet,
                        icon = Icons.Default.AutoAwesome
                    )
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isApiKeyMissing) {
                    item(key = "missing_api_key_banner") {
                        GamifiedCard(
                            containerColor = g.coralSoft,
                            borderColor = g.coral,
                            lipColor = g.coralLip
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "Gemini API 키 설정이 필요해요!",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = g.coral
                                )
                                Text(
                                    "AI와 대화해 남은 커리큘럼 단원을 재구성하려면 먼저 설정에서 개인 Gemini API 키를 등록해 주세요.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                TactileButton(
                                    onClick = onOpenSettings,
                                    style = TactileStyle.CORAL,
                                    height = 42.dp
                                ) {
                                    Text("설정에서 API 키 입력하기", fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }

                if (vm.isInitializing) {
                    item(key = "init_loading") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.padding(8.dp), color = g.violet)
                            Spacer(Modifier.width(8.dp))
                            Text("현재 커리큘럼 상태를 불러오는 중...", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                items(vm.messages, key = { "rev_msg_${it.id}" }) { msg ->
                    val isUser = msg.role == "user"
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
                    ) {
                        GamifiedCard(
                            containerColor = if (isUser) g.sky else g.cardBg,
                            borderColor = if (isUser) g.skyLip else g.cardBorder,
                            lipColor = if (isUser) g.skyLip else g.cardBorder,
                            cornerRadius = 18.dp,
                            modifier = Modifier.fillMaxWidth(0.88f)
                        ) {
                            Text(
                                text = msg.content,
                                modifier = Modifier.padding(14.dp),
                                color = if (isUser) Color.White else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (isUser) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }

                if (vm.messages.size == 1 && !vm.isChatLoading && !isApiKeyMissing) {
                    item(key = "revision_starter_chips") {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "단원을 더 세분화해서 총 단원 수를 늘려줘",
                                "난이도를 한 단계 높이고 실전 심화 위주로 바꿔줘",
                                "좀 더 쉽게 기초 개념부터 차근차근 다시 짜줘",
                                "취약 개념 보강과 실무 활용 주제를 추가해줘"
                            ).forEach { chip ->
                                SuggestionChip(
                                    onClick = { vm.sendMessage(chip) },
                                    label = { Text(chip, fontWeight = FontWeight.SemiBold) }
                                )
                            }
                        }
                    }
                }

                if (vm.isChatLoading) {
                    item(key = "chat_loading") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.padding(8.dp), color = g.violet)
                            Spacer(Modifier.width(8.dp))
                            Text("AI가 남은 단원 커리큘럼을 설계 중...", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                vm.errorMsg?.let { err ->
                    item(key = "chat_error") {
                        val isApiKeyError = err.contains("API 키", ignoreCase = true) ||
                            err.contains("API key", ignoreCase = true) ||
                            err.contains("API_KEY", ignoreCase = true) ||
                            err.contains("401") ||
                            err.contains("403")
                        GamifiedCard(
                            containerColor = g.coralSoft,
                            borderColor = g.coral,
                            lipColor = g.coralLip
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(err, color = g.coral, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (isApiKeyError) {
                                        TactileButton(
                                            onClick = onOpenSettings,
                                            style = TactileStyle.SKY,
                                            height = 40.dp
                                        ) {
                                            Text("설정에서 API 키 입력", fontWeight = FontWeight.ExtraBold)
                                        }
                                    }
                                    if (vm.failedMessage != null) {
                                        TactileButton(
                                            onClick = { vm.retryFailedMessage() },
                                            style = TactileStyle.CORAL,
                                            height = 40.dp
                                        ) {
                                            Text("다시 전송", fontWeight = FontWeight.ExtraBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                vm.pendingProposal?.let { proposal ->
                    item(key = "revision_proposal_card") {
                        val preservedCount = snap?.completedUnits?.size ?: 0
                        val prevTotal = snap?.totalUnitsCount ?: 0
                        val newTotal = preservedCount + proposal.remainingUnits.size
                        val diffUnits = newTotal - prevTotal
                        val unitChangeBadge = when {
                            diffUnits > 0 -> "총 ${prevTotal}단원 → ${newTotal}단원 (+${diffUnits}단원 확장)"
                            diffUnits < 0 -> "총 ${prevTotal}단원 → ${newTotal}단원 (${diffUnits}단원 압축)"
                            else -> "총 ${newTotal}단원 구성"
                        }

                        GamifiedCard(
                            modifier = Modifier.fillMaxWidth(),
                            containerColor = g.emeraldSoft,
                            borderColor = g.emerald,
                            lipColor = g.emeraldLip
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    text = "새 커리큘럼 재구성안이 준비됐어요! ✨",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = g.emerald
                                )
                                Spacer(Modifier.height(6.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    GamePillBadge(
                                        text = unitChangeBadge,
                                        containerColor = g.goldSoft,
                                        contentColor = g.gold
                                    )
                                    if (preservedCount > 0) {
                                        GamePillBadge(
                                            text = "1~${preservedCount}단원 완료 기록 유지",
                                            containerColor = g.skySoft,
                                            contentColor = g.sky
                                        )
                                    }
                                }

                                if (proposal.changeSummary.isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = proposal.changeSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = vm.editSubTopic,
                                        onValueChange = { vm.editSubTopic = it },
                                        label = { Text("상세 분야") },
                                        shape = RoundedCornerShape(12.dp),
                                        singleLine = true,
                                        enabled = !vm.isApplying && !vm.isChatLoading,
                                        modifier = Modifier.weight(1.3f)
                                    )
                                    OutlinedTextField(
                                        value = vm.editLevel,
                                        onValueChange = { vm.editLevel = it },
                                        label = { Text("수준") },
                                        shape = RoundedCornerShape(12.dp),
                                        singleLine = true,
                                        enabled = !vm.isApplying && !vm.isChatLoading,
                                        modifier = Modifier.weight(0.8f)
                                    )
                                }

                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "새로 적용될 남은 단원 (${proposal.remainingUnits.size}개)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = g.emerald
                                )
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    proposal.remainingUnits.sortedBy { it.orderIndex }.forEachIndexed { idx, draft ->
                                        val displayOrder = preservedCount + idx + 1
                                        Surface(
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                                Text(
                                                    text = "${displayOrder}단원 · ${draft.title}",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (draft.description.isNotBlank()) {
                                                    Text(
                                                        text = draft.description,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                vm.applyErrorMsg?.let { applyErr ->
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = applyErr,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = g.coral,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "💡 아래 채팅창에서 단원 추가·수정 요청을 더 이어가거나, 마음에 들면 바로 적용할 수 있어요.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(10.dp))
                                TactileButton(
                                    onClick = {
                                        if ((snap?.remainingUnits?.size ?: 0) > 0) {
                                            showApplyConfirmDialog = true
                                        } else {
                                            vm.applyRevision()
                                        }
                                    },
                                    enabled = !vm.isApplying && !vm.isChatLoading && !isApiKeyMissing,
                                    style = TactileStyle.EMERALD,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = when {
                                            vm.isApplying -> "새 단원 반영 & 첫 단원 카드 생성 중..."
                                            (snap?.remainingUnits?.isEmpty() == true) -> "이 커리큘럼으로 새 단원 추가하기 →"
                                            else -> "이 커리큘럼으로 남은 단원 재생성하기 →"
                                        },
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = vm.inputText,
                    onValueChange = { vm.inputText = it },
                    placeholder = { Text("원하는 수정 방향이나 단원 확장을 입력하세요") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !vm.isApplying && !isApiKeyMissing && snap != null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (vm.inputText.isNotBlank() && !vm.isChatLoading && !vm.isApplying && !isApiKeyMissing) {
                                vm.sendMessage(vm.inputText)
                            }
                        }
                    )
                )
                Spacer(Modifier.width(8.dp))
                IconButton(
                    onClick = { vm.sendMessage(vm.inputText) },
                    enabled = vm.inputText.isNotBlank() && !vm.isChatLoading && !vm.isApplying && !isApiKeyMissing && snap != null
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "전송", tint = g.sky)
                }
            }
        }
    }

    if (showApplyConfirmDialog) {
        val preservedCount = snap?.completedUnits?.size ?: 0
        AlertDialog(
            onDismissRequest = { showApplyConfirmDialog = false },
            title = { Text("새 커리큘럼을 적용할까요?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    if (preservedCount > 0) {
                        "이미 완료한 1~${preservedCount}단원의 학습·복습 기록은 그대로 보존되며, 현재 진행 중인 단원을 포함한 미완료 단원이 새 커리큘럼으로 교체됩니다."
                    } else {
                        "현재 진행 중인 단원을 포함한 미완료 단원이 새 커리큘럼으로 교체됩니다. 계속할까요?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showApplyConfirmDialog = false
                        vm.applyRevision()
                    }
                ) {
                    Text("적용하기", color = g.emerald, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showApplyConfirmDialog = false }) {
                    Text("취소", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("커리큘럼 수정을 취소할까요?", fontWeight = FontWeight.ExtraBold) },
            text = { Text("아직 변경안이 적용되지 않았습니다. 나가면 대화 내용과 초안이 사라집니다.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    }
                ) {
                    Text("나가기", color = g.coral, fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("계속 수정하기", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}
