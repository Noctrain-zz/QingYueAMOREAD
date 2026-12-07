package com.qingyue.reader.ui.screens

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Sync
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoilApi::class)
@Composable
fun SettingsScreen(
    repository: BookRepository,
    bottomInsetPadding: Dp
) {
    val colors = LocalAppleColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty().ifBlank { BuildConfig.VERSION_NAME }
    }

    val prefs by repository.preferences.preferencesFlow.collectAsStateWithLifecycle(initialValue = UserPreferences())
    val cacheCount by repository.observeCacheCount().collectAsStateWithLifecycle(initialValue = 0)
    val verificationVersion by repository.verificationVersion.collectAsStateWithLifecycle()

    var showDomainDialog by remember { mutableStateOf(false) }
    var domainInput by remember(prefs.activeSourceKind, prefs.baseUrl) { mutableStateOf(prefs.baseUrl) }
    var connectionStatus by remember(prefs.activeSourceKind, prefs.baseUrl) { mutableStateOf<String?>(null) }
    var mirrorList by remember { mutableStateOf(repository.getKnownMirrors()) }
    var isSyncingMirrors by remember { mutableStateOf(false) }
    var statusTip by remember { mutableStateOf<String?>(null) }
    var cookieRefreshTick by remember { mutableIntStateOf(0) }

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        LazyColumn(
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
                        .clickable {
                            if (prefs.baseUrl.isBlank()) {
                                connectionStatus = "请先配置书源域名"
                            } else {
                                connectionStatus = "测速中..."
                                scope.launch {
                                    repository.testDomainConnection(prefs.baseUrl)
                                        .onSuccess { ms -> connectionStatus = "连接正常 · ${ms}ms" }
                                        .onFailure { err -> connectionStatus = "连接失败 · ${err.message}" }
                                }
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("测试当前域名连通性", color = colors.primaryText, fontSize = 15.sp)
                    Text(
                        text = connectionStatus ?: "点击测试",
                        color = if (connectionStatus?.startsWith("连接正常") == true) {
                            colors.accentBlue
                        } else {
                            colors.secondaryText
                        },
                        fontSize = 13.sp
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
                            .clickable {
                                if (prefs.primaryBaseUrl.isNotBlank()) {
                                    repository.clearSiteCookies(prefs.primaryBaseUrl)
                                    cookieRefreshTick++
                                    connectionStatus = null
                                    statusTip = "已清除主书源验证 Cookie"
                                }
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

        // Cache & About
        item {
            SettingsSectionLabel("缓存与关于")
            AppleInsetGroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            scope.launch {
                                repository.clearChapterCache()
                                val imageLoader = context.imageLoader
                                imageLoader.memoryCache?.clear()
                                withContext(Dispatchers.IO) {
                                    runCatching { imageLoader.diskCache?.clear() }
                                }
                                statusTip = "已清理章节与图片缓存"
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("清理已缓存章节正文", color = colors.primaryText, fontSize = 15.sp)
                    Text("已存 $cacheCount 章", color = colors.secondaryText, fontSize = 13.sp)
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
                    Text("v$versionName · 正式签名纯净版", color = colors.secondaryText, fontSize = 13.sp)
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
