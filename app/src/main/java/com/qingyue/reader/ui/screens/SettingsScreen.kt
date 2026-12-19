package com.qingyue.reader.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.qingyue.reader.BuildConfig
import com.qingyue.reader.data.local.UserPreferences
import com.qingyue.reader.data.local.UserPreferencesRepository
import com.qingyue.reader.data.model.AppThemeMode
import com.qingyue.reader.data.model.SiteCatalog
import com.qingyue.reader.data.model.SiteSourceKind
import com.qingyue.reader.data.repository.BookRepository
import com.qingyue.reader.ui.components.AppleDivider
import com.qingyue.reader.ui.components.AppleInsetGroupedCard
import com.qingyue.reader.ui.components.AppleSegmentedControl
import com.qingyue.reader.ui.theme.LocalAppleColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalCoilApi::class)
@Composable
fun SettingsScreen(
    repository: BookRepository,
    bottomInsetPadding: Dp,
    scrollToTopSignal: Int = 0
) {
    val colors = LocalAppleColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { BuildConfig.VERSION_NAME }
    }
    val buildEditionLabel = remember {
        when {
            BuildConfig.DEBUG -> "调试版"
            SiteCatalog.PRIMARY_BASE_URL.isBlank() && SiteCatalog.DEFAULT_BASE_URL.isBlank() -> "正式签名纯净版"
            else -> "本地测试签名版"
        }
    }

    val prefs by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val cacheCount by repository.observeCacheCount().collectAsStateWithLifecycle(initialValue = 0)
    val pinnedCacheCount by repository.observePinnedCacheCount().collectAsStateWithLifecycle(initialValue = 0)
    val verificationVersion by repository.verificationVersion.collectAsStateWithLifecycle()

    var showDomainDialog by remember { mutableStateOf(false) }
    var showClearCacheDialog by remember { mutableStateOf(false) }
    var showClearCookieDialog by remember { mutableStateOf(false) }
    var domainInput by remember(prefs.activeSourceKind, prefs.baseUrl) { mutableStateOf(prefs.baseUrl) }
    var connectionStatus by remember(prefs.activeSourceKind, prefs.baseUrl) { mutableStateOf<String?>(null) }
    var isTestingConnection by remember { mutableStateOf(false) }
    var connectionTestJob by remember { mutableStateOf<Job?>(null) }
    var mirrorList by remember(prefs.activeSourceKind) { mutableStateOf(repository.getKnownMirrors()) }
    var isSyncingMirrors by remember { mutableStateOf(false) }
    var isBackupBusy by remember { mutableStateOf(false) }
    var statusTip by remember { mutableStateOf<String?>(null) }
    var cookieRefreshTick by remember { mutableIntStateOf(0) }

    var lastScrollSignal by remember { mutableIntStateOf(scrollToTopSignal) }
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal != lastScrollSignal) {
            lastScrollSignal = scrollToTopSignal
            listState.animateScrollToItem(0)
        }
    }

    LaunchedEffect(prefs.activeSourceKind, prefs.baseUrl) {
        connectionTestJob?.cancel()
        connectionTestJob = null
        isTestingConnection = false
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isBackupBusy = true
        val appContext = context.applicationContext
        val deferred = repository.appIoScope.async {
            val json = repository.exportBackupJson()
            val out = runCatching { appContext.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
                ?: appContext.contentResolver.openOutputStream(uri)
                ?: error("无法写入目标文件")
            out.use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
                stream.flush()
            }
        }
        scope.launch {
            try {
                deferred.await()
                statusTip = "本地数据已导出为 JSON 备份"
            } catch (err: kotlinx.coroutines.CancellationException) {
                throw err
            } catch (err: Throwable) {
                statusTip = "导出失败：${err.message ?: "请重试"}"
            } finally {
                isBackupBusy = false
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        isBackupBusy = true
        val appContext = context.applicationContext
        val maxBackupBytes = 16 * 1024 * 1024
        val deferred = repository.appIoScope.async {
            val declaredLen = runCatching {
                appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull() ?: -1L
            if (declaredLen > maxBackupBytes) {
                error("备份文件超过 16MB 限制")
            }
            val raw = appContext.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(chunk)
                    if (read <= 0) break
                    total += read
                    if (total > maxBackupBytes) error("备份文件超过 16MB 限制")
                    buffer.write(chunk, 0, read)
                }
                buffer.toString("UTF-8")
            } ?: error("无法读取备份文件")
            repository.importBackupJson(raw)
        }
        scope.launch {
            try {
                val summary = deferred.await()
                val parts = buildList {
                    add("${summary.bookmarksImported} 本书")
                    if (summary.authorsImported > 0) add("${summary.authorsImported} 位作者")
                    add("${summary.historyImported} 条足迹")
                    if (summary.foldersImported > 0) add("${summary.foldersImported} 个新文件夹")
                    if (summary.chapterBookmarksImported > 0) add("${summary.chapterBookmarksImported} 个关键章")
                }
                statusTip = "已恢复：${parts.joinToString(" · ")}"
            } catch (err: kotlinx.coroutines.CancellationException) {
                throw err
            } catch (err: Throwable) {
                statusTip = "恢复失败：${err.message ?: "备份格式无效"}"
            } finally {
                isBackupBusy = false
            }
        }
    }

    val defaultForActive = if (prefs.activeSourceKind == SiteSourceKind.PRIMARY_BRANCH) {
        SiteCatalog.PRIMARY_BASE_URL
    } else {
        SiteCatalog.DEFAULT_BASE_URL
    }
    val hasClearanceCookie = remember(prefs.baseUrl, verificationVersion, cookieRefreshTick) {
        prefs.baseUrl.isNotBlank() && repository.hasClearanceCookie(prefs.baseUrl)
    }

    LaunchedEffect(statusTip) {
        if (statusTip != null) {
            delay(3000L)
            statusTip = null
        }
    }

    if (showDomainDialog) {
        var domainError by remember(showDomainDialog) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showDomainDialog = false },
            title = { Text("配置${prefs.activeSourceKind.label}域名") },
            text = {
                Column {
                    Text(
                        text = if (defaultForActive.isNotBlank()) {
                            "默认地址：$defaultForActive"
                        } else {
                            "请输入兼容书源的完整域名（例如 https://your-source.example.com）"
                        },
                        color = colors.secondaryText,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = domainInput,
                        onValueChange = {
                            domainInput = it
                            domainError = null
                        },
                        singleLine = true,
                        isError = domainError != null,
                        label = { Text("域名地址") },
                        placeholder = { Text("https://your-source.example.com") },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (domainError != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = domainError.orEmpty(),
                            color = colors.accent,
                            fontSize = 12.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            if (domainInput.isBlank()) {
                                repository.preferences.setBaseUrlFor(prefs.activeSourceKind, "")
                                connectionStatus = null
                                showDomainDialog = false
                                statusTip = "已清空${prefs.activeSourceKind.label}域名"
                            } else {
                                val normalized = UserPreferencesRepository.normalizeBaseUrlOrEmpty(domainInput)
                                if (normalized.isEmpty()) {
                                    domainError = "请输入有效的 http/https 域名（如 https://your-source.example.com）"
                                } else {
                                    repository.preferences.setBaseUrlFor(prefs.activeSourceKind, normalized)
                                    connectionStatus = null
                                    showDomainDialog = false
                                    statusTip = "已更新${prefs.activeSourceKind.label}域名"
                                }
                            }
                        }
                    }
                ) {
                    Text("保存", color = colors.accent)
                }
            },
            dismissButton = {
                Row {
                    if (defaultForActive.isNotBlank()) {
                        TextButton(
                            onClick = {
                                domainInput = defaultForActive
                                domainError = null
                            }
                        ) {
                            Text("填入默认")
                        }
                    }
                    TextButton(onClick = { showDomainDialog = false }) {
                        Text("取消")
                    }
                }
            }
        )
    }

    if (showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            title = { Text("清理已缓存正文与图片？") },
            text = {
                Text(
                    if (pinnedCacheCount > 0) {
                        "当前共缓存 $cacheCount 章（含 $pinnedCacheCount 章手动离线下载），清理后将释放正文、本地简介索引与图片缓存，不影响收藏与阅读进度。"
                    } else {
                        "将清理全部已缓存正文（$cacheCount 章）、本地简介索引与图片缓存，不影响收藏与阅读进度。"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCacheDialog = false
                        scope.launch {
                            repository.clearChapterCache()
                            val imageLoader = context.imageLoader
                            imageLoader.memoryCache?.clear()
                            withContext(Dispatchers.IO) {
                                runCatching { imageLoader.diskCache?.clear() }
                            }
                            statusTip = "已清理章节、简介索引与图片缓存"
                        }
                    }
                ) {
                    Text("确认清理", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showClearCookieDialog) {
        AlertDialog(
            onDismissRequest = { showClearCookieDialog = false },
            title = { Text("清除验证 Cookie？") },
            text = { Text("清除后下次访问主书源时需重新完成一次网页人机勾选验证。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearCookieDialog = false
                        if (prefs.primaryBaseUrl.isNotBlank()) {
                            repository.clearSiteCookies(prefs.primaryBaseUrl)
                            cookieRefreshTick++
                            connectionStatus = null
                            statusTip = "已清除主书源验证 Cookie"
                        }
                    }
                ) {
                    Text("清除", color = colors.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearCookieDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 16.dp,
                bottom = bottomInsetPadding + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
        item {
            Text(
                text = "设置",
                style = MaterialTheme.typography.displaySmall,
                color = colors.primaryText
            )
        }

        // Source domain section
        item {
            SettingsSectionLabel("书源与网络")
            AppleInsetGroupedCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Text("当前使用书源", color = colors.primaryText, fontSize = 15.sp)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (prefs.activeSourceKind == SiteSourceKind.PRIMARY_BRANCH) {
                            "主书源支持全量书库（首次需网页勾选人机验证）"
                        } else {
                            "备用书源支持多镜像自动切换，免网页验证"
                        },
                        color = colors.secondaryText,
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    AppleSegmentedControl(
                        options = listOf(SiteSourceKind.PRIMARY_BRANCH.label, SiteSourceKind.BACKUP_LEGACY.label),
                        selectedIndex = if (prefs.activeSourceKind == SiteSourceKind.PRIMARY_BRANCH) 0 else 1,
                        onSelected = { idx ->
                            val targetKind = if (idx == 0) {
                                SiteSourceKind.PRIMARY_BRANCH
                            } else {
                                SiteSourceKind.BACKUP_LEGACY
                            }
                            if (targetKind != prefs.activeSourceKind) {
                                scope.launch {
                                    repository.preferences.setActiveSourceKind(targetKind)
                                    connectionStatus = null
                                    statusTip = "已切换至${targetKind.label}"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                AppleDivider(indent = 16.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            domainInput = prefs.baseUrl
                            showDomainDialog = true
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("${prefs.activeSourceKind.label}域名", color = colors.primaryText, fontSize = 15.sp)
                        Text(
                            text = prefs.baseUrl.ifBlank { "未配置（点击填写书源域名）" },
                            color = colors.secondaryText,
                            fontSize = 12.sp
                        )
                    }
                    Text("修改", color = colors.accentBlue, fontSize = 14.sp)
                }
                AppleDivider(indent = 48.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isTestingConnection) {
                            if (prefs.baseUrl.isBlank()) {
                                connectionStatus = "请先配置书源域名"
                            } else {
                                connectionTestJob?.cancel()
                                isTestingConnection = true
                                connectionStatus = "测速中..."
                                val targetUrl = prefs.baseUrl
                                connectionTestJob = scope.launch {
                                    try {
                                        val res = repository.testDomainConnection(targetUrl)
                                        if (prefs.baseUrl == targetUrl) {
                                            res.onSuccess { ms -> connectionStatus = "连接正常 · ${ms}ms" }
                                                .onFailure { err -> connectionStatus = "连接失败 · ${err.message}" }
                                        }
                                    } finally {
                                        if (prefs.baseUrl == targetUrl) {
                                            isTestingConnection = false
                                        }
                                    }
                                }
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("测试当前域名连通性", color = colors.primaryText, fontSize = 15.sp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = connectionStatus ?: "点击测试",
                        color = if (connectionStatus?.startsWith("连接正常") == true) {
                            colors.accentBlue
                        } else {
                            colors.secondaryText
                        },
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }

                if (prefs.activeSourceKind == SiteSourceKind.PRIMARY_BRANCH) {
                    AppleDivider(indent = 16.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (prefs.primaryBaseUrl.isBlank()) {
                                    statusTip = "请先配置主书源域名"
                                } else {
                                    repository.requestManualVerification(prefs.primaryBaseUrl)
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VerifiedUser,
                            contentDescription = null,
                            tint = colors.accentBlue,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("网页人机验证", color = colors.primaryText, fontSize = 15.sp)
                            Text(
                                text = if (hasClearanceCookie) "已获取验证 Cookie · 点击可重新验证" else "未验证 · 点击打开内置网页勾选",
                                color = if (hasClearanceCookie) colors.accentBlue else colors.secondaryText,
                                fontSize = 12.sp
                            )
                        }
                        Text("打开", color = colors.accentBlue, fontSize = 14.sp)
                    }
                    AppleDivider(indent = 48.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = prefs.primaryBaseUrl.isNotBlank()) {
                                showClearCookieDialog = true
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            tint = colors.secondaryText,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text("清除验证 Cookie", color = colors.primaryText, fontSize = 15.sp)
                    }
                } else if (SiteCatalog.RELEASE_PAGE_URL.isNotBlank()) {
                    AppleDivider(indent = 16.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isSyncingMirrors) {
                                isSyncingMirrors = true
                                scope.launch {
                                    repository.syncMirrorsFromReleasePage()
                                        .onSuccess { list ->
                                            mirrorList = list
                                            val firstAvailable = list.firstOrNull { it.isAvailable }
                                            if (firstAvailable != null) {
                                                repository.preferences.setBackupBaseUrl(firstAvailable.url)
                                                statusTip = "已同步发布页 ${list.size} 条线路，已切换至 ${firstAvailable.label}"
                                            } else {
                                                statusTip = "已同步 ${list.size} 条线路"
                                            }
                                        }
                                        .onFailure { err ->
                                            statusTip = "同步发布页失败：${err.message}"
                                        }
                                    isSyncingMirrors = false
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Sync,
                            contentDescription = null,
                            tint = colors.accentBlue,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = if (isSyncingMirrors) "正在同步官方发布页线路..." else "同步官方发布页最新线路",
                            color = colors.primaryText,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    AppleDivider(indent = 16.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                clipboard.setText(AnnotatedString(SiteCatalog.RELEASE_PAGE_URL))
                                statusTip = "已复制发布页地址"
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("官方最新地址发布页", color = colors.primaryText, fontSize = 15.sp)
                            Text(SiteCatalog.RELEASE_PAGE_URL, color = colors.secondaryText, fontSize = 12.sp)
                        }
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "复制",
                            tint = colors.accentBlue,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Available mirror list quick-switch (backup source only)
        if (prefs.activeSourceKind == SiteSourceKind.BACKUP_LEGACY && mirrorList.isNotEmpty()) {
            item {
                SettingsSectionLabel("可用线路快速切换（点击切换）")
                AppleInsetGroupedCard {
                    mirrorList.forEachIndexed { idx, mirror ->
                        val isSelected = prefs.backupBaseUrl.equals(mirror.url, ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        repository.preferences.setBackupBaseUrl(mirror.url)
                                        connectionStatus = null
                                        statusTip = "已切换至 ${mirror.label}"
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(mirror.label, color = colors.primaryText, fontSize = 14.sp)
                                Text(
                                    text = if (mirror.isAvailable) "推荐可用" else "发布页标记不可用",
                                    color = if (mirror.isAvailable) colors.accentBlue else colors.tertiaryText,
                                    fontSize = 11.sp
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "当前选中",
                                    tint = colors.accent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (idx < mirrorList.lastIndex) {
                            AppleDivider(indent = 16.dp)
                        }
                    }
                }
            }
        }

        // Appearance section (for browse/discovery UI)
        item {
            SettingsSectionLabel("书城外观（非阅读页）")
            AppleInsetGroupedCard {
                AppThemeMode.entries.forEachIndexed { idx, mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                scope.launch { repository.preferences.setAppThemeMode(mode) }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(mode.label, color = colors.primaryText, fontSize = 15.sp)
                        if (prefs.appThemeMode == mode) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = colors.accentBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (idx < AppThemeMode.entries.lastIndex) {
                        AppleDivider(indent = 16.dp)
                    }
                }
            }
        }

        // Privacy & Security section
        item {
            SettingsSectionLabel("隐私与安全")
            AppleInsetGroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            scope.launch {
                                repository.preferences.setPrivacyBlurEnabled(!prefs.privacyBlurEnabled)
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("切换后台防窥", color = colors.primaryText, fontSize = 15.sp)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "禁止应用内截屏与录屏，并在切换多任务时隐藏页面预览",
                            color = colors.secondaryText,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = prefs.privacyBlurEnabled,
                        onCheckedChange = { checked ->
                            scope.launch {
                                repository.preferences.setPrivacyBlurEnabled(checked)
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = colors.card,
                            checkedTrackColor = colors.accent
                        )
                    )
                }
            }
        }

        // Local Backup & Restore section
        item {
            SettingsSectionLabel("数据备份与换机迁移")
            AppleInsetGroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isBackupBusy) {
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.getDefault()).format(Date())
                            runCatching {
                                exportBackupLauncher.launch("qingyue-backup-$stamp.json")
                            }.onFailure {
                                statusTip = "当前设备未找到可用的文件管理器"
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Upload,
                        contentDescription = null,
                        tint = colors.accentBlue,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("导出本地数据备份（JSON）", color = colors.primaryText, fontSize = 15.sp)
                        Text(
                            text = "包含收藏、文件夹、足迹、关键章与阅读偏好（不含书源域名）",
                            color = colors.secondaryText,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = if (isBackupBusy) "处理中" else "导出",
                        color = colors.accentBlue,
                        fontSize = 14.sp
                    )
                }
                AppleDivider(indent = 48.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !isBackupBusy) {
                            runCatching {
                                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }.onFailure {
                                statusTip = "当前设备未找到可用的文件管理器"
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("从备份文件恢复数据", color = colors.primaryText, fontSize = 15.sp)
                        Text(
                            text = "智能合并收藏夹与阅读进度，不覆盖更新的本地记录",
                            color = colors.secondaryText,
                            fontSize = 12.sp
                        )
                    }
                    Text(
                        text = if (isBackupBusy) "处理中" else "导入",
                        color = colors.accent,
                        fontSize = 14.sp
                    )
                }
            }
        }

        // Cache & About
        item {
            SettingsSectionLabel("缓存与关于")
            AppleInsetGroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showClearCacheDialog = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("清理已缓存章节正文", color = colors.primaryText, fontSize = 15.sp)
                    Text(
                        text = if (pinnedCacheCount > 0) "已存 $cacheCount 章（离线 $pinnedCacheCount）" else "已存 $cacheCount 章",
                        color = colors.secondaryText,
                        fontSize = 13.sp
                    )
                }
                AppleDivider(indent = 16.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("关于情阅", color = colors.primaryText, fontSize = 15.sp)
                    Text("v$versionName · $buildEditionLabel", color = colors.secondaryText, fontSize = 13.sp)
                }
            }
        }
        }

        AnimatedVisibility(
            visible = statusTip != null,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 24.dp, vertical = bottomInsetPadding + 14.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = colors.primaryText.copy(alpha = 0.92f),
                shadowElevation = 6.dp
            ) {
                Text(
                    text = statusTip.orEmpty(),
                    color = colors.card,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    val colors = LocalAppleColors.current
    Text(
        text = text,
        color = colors.secondaryText,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
    )
}
