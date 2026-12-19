# Changelog

All notable changes to **QingYueAMOREAD (情阅)** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [2.0.20] - 2026-12-19

### English Summary

#### Added
- **Reader Controls & Interactive Reading**: Added per-reader brightness with "Follow System" mode, keep-screen-on toggle, top/bottom tap-to-page zones, hardware volume-key paging, a 5-speed smooth auto-reading floating bar, real-time clock and battery readout in the reader footer, layered system Back handling, and display-cutout safe-area adaptation.
- **Batch Offline Caching**: Added "Cache Next 20 Chapters" in the reader and one-tap "Cache This Page" with cached-chapter badges on Book Details. Backed by a non-destructive Room migration (`v5 -> v6`), pinned offline chapters are protected from LRU eviction and support cross-mirror fallback matching.
- **Remember Last Favorite Folder**: The favorite picker bottom sheet now defaults to the last folder you selected when saving a new book or author (already-favorited items remain in their current folder, and deleting a folder automatically clears stale memory).
- **Library & Search Page Memory**: Library remembers filters and page position per source across cold starts (with out-of-range fallback). Search remembers the last visited page per keyword, shows page badges (`第N页`) on recent search pills, adds a "Resume Last Search" card on the empty screen, and provides a quick "Back to Page 1" action on results.
- **Search Swipe Paging & Scroll-to-Top Button**: Added horizontal swipe paging with damped edge pills to Search results (matching Library), plus a unified floating "Back to Top" button across Discover, Library & Rankings, and Search.
- **History Live Filtering & 5-Second Undo**: Added real-time local keyword filtering in History, a 5-second "Undo" snackbar after single-item deletions or unfavoriting, full list virtualization, and unified scrolling header behavior.
- **Local JSON Backup & Merge Restore**: Added SAF-based full local JSON backup export and smart merge import in Settings (free of any embedded third-party source domains).

#### Improved
- **Thermal Reduction & Network Stability**: Rebuilt the built-in WebView fetch pipeline (removed short foreground auto-pause, separated HTML and image concurrency channels, enforced hard request abort timeouts, and added one-shot automatic retries on transient timeouts). Combined with a 50 MB Coil image disk cache and isolated reader paragraph recomposition, long reading sessions run noticeably cooler with far fewer request timeouts.
- **Seamless Two-Stage Chapter Appending & Stable Anchors**: Next chapters begin two-stage pre-appending earlier near the end of the current chapter with explicit footer states for loading more pages, loading the next chapter, manual verification, retry, and manual continue. Reworked scroll anchoring and continuous multi-page catalog tracking to eliminate sudden jumps back to chapter top, cross-page chapter skips, and truncated long chapters.
- **Book Details & Author Portfolio Polish**: Added last-page update checks for multi-page catalogs, pull-to-refresh and top-bar refresh on Book Details, a compact single-row catalog bar tailored for 360dp screens, and cross-source `sourceKind` propagation with full pagination on Author Portfolio screens.

#### Fixed
- **Reliability & Security Hardening**: Fixed reader status-bar restoration after closing the verification overlay, short final-chapter auto-reading loops, brightness slider snap-back on release, single-page catalog lock-in after clearing key chapters, accidental selection of collapsed groups in History, and multiple concurrency/deserialization edge cases across chapter cache, intro index, preferences, and local backups. Hardened host suffix matching, SQL `IN` chunking, and verification overlay crash/resource isolation.

### 中文更新摘要

#### 新增功能
- **阅读器控制与交互全面升级**：新增独立亮度调节与「跟随系统」开关、屏幕常亮、上下区点屏翻页、音量键翻页、5 档丝滑自动阅读浮条、页脚实时时钟与电量显示、系统返回键分层退出以及挖孔屏幕安全区适配。
- **批量离线缓存**：阅读器新增「缓存后续 20 章」，书籍详情页新增一键「缓存本页」与已缓存章节微标；基于本地数据库无损迁移（`v5 -> v6`），已离线章节享受防 LRU 淘汰保护并支持跨镜像兜底命中。
- **收藏记住上次文件夹**：新增收藏时，底部收藏弹窗自动默认选中上一次使用的收藏文件夹（已收藏条目保持当前所在文件夹不变，删除文件夹时自动清理对应记忆）。
- **书库与搜索页码记忆**：按书源独立记住书库页筛选条件与翻到的页码（支持冷启动恢复与越界自动回退）；搜索页按关键词记住上次翻到的页码，最近搜索胶囊显示 `第N页` 角标，空状态新增「继续上次搜索」快捷卡片，结果页提供「回第 1 页」入口。
- **搜索结果页左右滑翻页与全站「回到顶部」按钮**：搜索结果页接入与书库一致的左右滑动翻页与阻尼边缘指示胶囊；发现页、书库与榜单页及搜索结果页统一新增悬浮「回到顶部」快捷按钮。
- **足迹实时筛选与 5 秒撤销**：足迹页新增本地关键词实时过滤搜索、单条删除/取消收藏 5 秒「撤销」浮条一键恢复，并完成列表全量虚拟化与顶栏随滚统一交互。
- **本地 JSON 完整备份与换机恢复**：设置页新增基于系统文件选择器（SAF）的本地 JSON 完整备份导出与智能合并导入（不包含任何第三方书源域名）。

#### 体验与性能优化
- **全链路降发热与网络稳定性根治**：重构内置 WebView 抓取通道（移除前台短时自动休眠、分离 HTML 与图片并发通道、引入硬超时请求中止与瞬时超时自动重试 1 次），结合 50 MB Coil 图片磁盘缓存与阅读器段落重组隔离，显著降低长时间阅读发热并减少频繁「网页请求超时」。
- **阅读器无感两段式续章与长章防跳位**：提前触发下一章两段式无缝追加，并在章末补齐「加载后续内容 / 加载下一章 / 打开网页验证 / 点击重试 / 继续加载」完整反馈；重构滚动锚点与多页目录连续性追踪，消除滑动中突然跳回章首、跨页跳章与长章后半截缺页。
- **详情页与作者页打磨**：多页目录支持真末页追更刷新，详情页新增下拉/顶栏刷新与紧凑单行目录栏（适配 360dp 小屏防折行裁剪），作者作品集完善跨源透传与完整分页。

#### 问题修复与安全加固
- **稳定性修复与边界加固**：修复验证浮层关闭后阅读器状态栏异常、短末章自动阅读循环、亮度滑块松手回弹、单页书清空关键章后目录无法返回、折叠分组误全选、以及多项缓存/简介索引/备份并发竞态与异常数值反序列化边界问题；加固主机后缀校验、SQL `IN` 分片查询以及验证浮层崩溃与资源隔离。

---

## [2.0.11] - 2026-12-07

### English Summary

#### Added
- **Long-Press Multi-Select in Favorites**: Long-press any favorite author or favorite book inside History → Favorites (both root and inside folders) to enter multi-select mode with haptic feedback, circular selection checkboxes, top-bar "Select All / Clear All" and "Done" pills, system `BackHandler` exit, and a floating bottom action bar matching the Continue Reading bar style.
- **Batch Folder Move & Batch Unfavorite**: Select multiple books and authors together to move them in one step into an existing folder, a newly created folder, or back to Default Favorites, or batch-remove selected favorites via a confirmation dialog backed by atomic Room transactions.

### 中文更新摘要

#### 新增功能
- **足迹收藏长按多选**：在「足迹 → 收藏」默认页及自定义文件夹内部，长按任意「收藏作者」或「收藏书籍」即可震动进入多选模式；支持圆形勾选态、顶栏「全选 / 取消全选」与「完成」胶囊、系统返回键退出多选，以及贴合「继续阅读」视觉风格的底部悬浮批量操作栏。
- **批量移入文件夹与批量取消收藏**：支持一次勾选多位作者与多本书籍，批量移入已有文件夹、直接新建文件夹并移入、批量放回「默认收藏」，或通过二次确认弹窗事务级批量取消收藏。

---

## [2.0.10] - 2026-12-07

### English Summary

#### Added
- **Custom Favorite Folders**: Added custom folders inside History → Favorites to organize both favorite books and favorite authors together, supporting single-item moves, in-folder multi-select batch adding, renaming, and safe folder deletion (deleting a folder returns items to the default favorites list without un-favoriting them), backed by non-destructive Room database migration (`v4 -> v5`).
- **Collapsible Favorite Sections**: Made the Folders, Favorite Authors, and Favorite Books section headers tappable to smoothly collapse or expand their contents on both the favorites root view and inside individual folders (with system Back navigation from an open folder back to the favorites root).
- **Favorite Destination Bottom Sheet**: Connected Book Details, Author Portfolio, and the Reader top bar to a unified bottom sheet (`FavoritePickerBottomSheet`) allowing users to choose between Default Favorites and existing folders, create a new folder inline with automatic selection, or manage/remove already-favorited items.

#### Improved
- **Unified QingYue Visual & Copy Polish**: Aligned all new folder rows, dialogs, selection indicators, and bottom-sheet buttons with QingYue's Apple Books-inspired aesthetic (`colors.accent`, `AppleInsetGroupedCard` containers, `CircleShape` primary buttons, and compact pill actions), and made the picker list adapt flexibly on shorter/landscape screens so action buttons always remain visible.

### 中文更新摘要

#### 新增功能
- **足迹收藏自定义文件夹**：在「足迹 → 收藏」中支持创建自定义文件夹来统一归类收藏书籍与收藏作者，提供单条移入、文件夹内批量多选添加、重命名及安全删除文件夹（删除文件夹时自动将内部条目退回「默认收藏」，不会取消用户的收藏；支持本地数据库 `v4 -> v5` 无损平滑迁移）。
- **分组栏折叠与展开**：收藏根目录与文件夹内部视图的「文件夹」「收藏作者」「收藏书籍」栏均支持点击标题栏平滑折叠或展开内容，打开文件夹后支持按系统返回键回到收藏首页。
- **全入口收藏位置选择弹窗**：书籍详情页、作者作品集页与阅读器顶栏点击收藏时统一弹出底部收藏面板（「加入收藏 / 管理收藏」），支持自由选择加入「默认收藏」或已有文件夹、在弹窗内直接新建文件夹并自动选中，以及对已收藏条目调整所在目录或取消收藏。

#### 体验优化
- **情阅视觉与文案统一**：将新增文件夹列表、选择弹窗与对话框全面统一为情阅全站酒红主色、`AppleInsetGroupedCard` 细描边分组卡片、`CircleShape` 胶囊主按钮与克制自然的阅读器命名；同步优化小屏及横屏下弹窗列表的自适应高度，确保底部操作按钮始终完整可见。

---

## [2.0.7] - 2026-12-07

### English Summary

#### Added
- **Jump-Reading Catalog & True Last-Page Reversal**: Upgraded Book Details and the compact in-reader TOC sheet (`ReaderTocSheet`) to display paginated catalog segments with 30-chapter jump bands (`1-30`, `31-60`, etc.), dynamic last-page discovery, true reverse ordering (`倒序`) from the final chapter backward, one-tap localization to the active chapter, and persisted reader pagination cache across screens.
- **Read Chapter Tracking & Chapter Bookmarks**: Added read badges (`已读`) across catalog lists, toggleable key chapter bookmarks (`标记关键章`) with a dedicated "Key Chapters" filter tab inside the TOC sheet, and database migration (`v2 -> v3`) to store both tables cleanly.
- **Force Refresh Chapter**: Added a force-refresh chapter button in the reader top bar (plus long-press option on chapter headers) to bypass local memory/Room cache, reset multi-page cache entries, and reload fresh text and inline character images from the network.
- **Privacy & Anti-Peep Mode**: Added a "Switch Background Anti-Peep" toggle in Settings (`FLAG_SECURE` to block screenshots and hide previews in system recents), alongside an optional cover-image hiding option for subtle browsing in public.

#### Performance & Build
- **R8 Code & Resource Shrinking**: Enabled `isMinifyEnabled = true`, `isShrinkResources = true`, and dedicated ProGuard/R8 keep rules for Release builds, trimming APK size by more than 80% while preserving full parser, Room, Compose, and WebView functionality.
- **ViewModel Modular Refactoring**: Decoupled `BookDetailScreen`, `BrowseScreen`, and `ReaderScreen` into structured ViewModels (`BookDetailViewModel`, `BrowseViewModel`, `ReaderViewModel`), `ReaderDataSource`, and reusable UI components, expanding unit test coverage to 62 passing tests.

#### Security & Reliability
- **WebView Navigation & Process Hardening**: Enforced strict host matching for verification overlays (`WebViewNavigationGate` with read-write synchronization), handled `onRenderProcessGone` crashes gracefully, added `BackHandler` to close the verification overlay without exiting the app, disabled unnecessary `file://` / `content://` access in WebView settings, switched mixed-content handling to compatibility mode, and bounded HTTP HTML reads to 8 MB (`readBoundedBytes`).
- **Database & Cache Integrity**: Upgraded Room to `v4` (`exportSchema = true`) with query indexes on `reading_history.lastReadAt` and `chapter_cache.cachedAt` (`MIGRATION_3_4`), ensured clearing history removes `read_chapters`, and updated cache clearing in Settings to purge both catalog memory cache and Coil image memory/disk caches.
- **Settings URL Validation**: Validated custom source URLs with `toHttpUrlOrNull()` in real time inside the Settings dialog to reject invalid schemes or malformed hosts before saving.

#### Fixed
- **Reading History Persistence**: Fixed a Compose `rememberUpdatedState(::buildProgressSnapshot)` equality bug where Kotlin's `FunctionReferenceImpl.equals()` prevented snapshot updates from reaching the debounced saver and exit `onDispose` flush, ensuring chapter progress and history records persist reliably even on immediate chapter switches or back presses.
- **Parent-Domain Cookie Cleanup & Fallback POST**: Multi-level parent domain cookies are cleared properly when resetting site cookies, and Backup source search POST requests automatically fall back to WebView when HTTP requests are blocked or rate-limited.

### 中文更新摘要

#### 新增功能
- **目录页码化跳读与真实末页倒序**：重构书籍详情页与阅读器紧凑目录弹窗（`ReaderTocSheet`），支持按页分段跳读（如 `1-30`、`31-60`）、探测真实末页并从全书最末章开始真实「倒序」排列、一键「定位」到当前阅读章节，以及详情页与阅读器共享的目录页内存缓存。
- **章节已读标记与关键章书签**：自动记录已阅读章节并在目录展示「已读」状态；支持点击图标将重点章节加入「关键章」书签并在目录内切换「全部目录 / 关键章」筛选视图（支持本地数据库 `v2 -> v3` 无损迁移）。
- **章节强制刷新重新加载**：在阅读器顶部栏及章节标题长按菜单新增「强制刷新本章」，可绕过并清理本地内存/Room 分页缓存与损坏图片字缓存，直接从网络重新拉取最新正文与图片字。
- **隐私防窥模式**：设置页新增「切换后台防窥」开关（应用内防截屏/录屏 `FLAG_SECURE` 并在系统最近任务列表中隐藏画面预览），同时支持隐藏封面开关以兼顾公共场合阅读隐私。

#### 性能与架构优化
- **Release 包 R8 代码与资源瘦身**：正式构建启用 R8 代码混淆压缩与资源裁剪（`isMinifyEnabled = true`、`isShrinkResources = true`），安装包体积缩减至约 2.4 MB 级别，同时为 Room / Jsoup / Coil / WebView JS 桥接配置完备保留规则。
- **界面与 ViewModel 架构解耦**：将 `BookDetailScreen`、`BrowseScreen` 与 `ReaderScreen` 拆分为 `BookDetailViewModel`、`BrowseViewModel`、`ReaderViewModel` 与轻量 UI 组件，单测数量扩展至 62 个且全部通过。

#### 安全与稳定性加固
- **WebView 同源门控与异常恢复**：升级浏览器人机验证弹层与无头抓取器，加入同源白名单后缀校验与读写锁并发门控、`onRenderProcessGone` 渲染进程崩溃平滑恢复、`BackHandler` 返回键优先关闭验证浮层、禁用 WebView 不必要的本地文件/ContentProvider 访问、切换兼容混合内容模式，并限制单次 HTML 读取上限为 8 MB。
- **数据库迁移索引与全量缓存清理**：Room 升级至 `v4` 并导出 Schema，为阅读历史时间与章节缓存时间新增索引（`MIGRATION_3_4` 无损迁移）；清空历史时同步清理已读章节表，清理缓存时同步清空目录缓存与 Coil 图片内存/磁盘缓存。
- **设置页域名输入实时校验**：自定义书源域名弹窗在保存前通过 HTTP/HTTPS URL 解析器实时校验合法性并给出行内提示，阻止非法协议或空白地址写入。

#### 问题修复
- **阅读进度与足迹落盘修复**：修复了 `ReaderScreen` 中 `rememberUpdatedState(::buildProgressSnapshot)` 因函数引用比较未更新导致进度快照始终为空的问题，确保无论阅读防抖期间还是切章后立即按返回退出阅读器，阅读历史与章节进度均稳定落盘。
- **Cookie 多级清理与搜索兜底**：清理站点 Cookie 时自动覆盖多级父域名；备用书源 POST 搜索受阻时支持自动回退至内置 WebView 执行同会话请求。

---

## [2.0.1] - 2026-12-07

### English Summary

#### Added
- **Horizontal Swipe Pagination in Library**: Swipe left to load the next page and swipe right to return to the previous page across both the Category Library and paginated Rankings, complete with damped edge indicator pills and haptic feedback.
- **Discover Updates Footer Action**: Added a full-width "View All Updates & Pages" action card at the bottom of Discover's Recent Updates feed for one-tap paging.
- **Favorite Authors**: Added favorite toggling on Author Portfolio screens alongside a dedicated "Favorite Authors" section under History → Favorites with one-tap navigation and non-destructive local database migration (`v1 -> v2`).

### 中文更新摘要

#### 新增功能
- **书库与榜单左右滑动翻页**：在「分类书库」与可翻页「排行榜」页面支持左滑下一页、右滑上一页，配备阻尼边缘指示胶囊、触觉反馈与首末页边界提示。
- **发现页「最近更新」底部翻页入口**：在「最近更新」列表卡片底部新增「查看全部更新与翻页」通栏按钮，一键直达完整更新榜单。
- **作者作品集收藏**：作者作品集页新增收藏开关（顶栏图标 + 头部快捷胶囊），并在「足迹 → 收藏」中新增「收藏作者」独立分组卡片与直达入口（支持本地数据库无损平滑迁移）。

---

## [2.0.0] - 2026-12-07

### English Summary

#### Added
- **Dual-Source Primary & Backup Architecture**: Introduced Primary and Backup source modes with isolated source IDs, independent domain settings, quick source switching, and connectivity diagnostics in Settings.
- **Built-in Manual Web Verification**: Added an interactive in-app WebView verification sheet for protected sites, sharing verified session cookies seamlessly while stripping error-status `Set-Cookie` headers to prevent challenge loops.
- **Tab State & Scroll Preservation**: Discover, Library, and Search now preserve loaded results and scroll positions across tab switches; rankings support multi-page loading.
- **Expanded Search & Intro Index**: Search now handles both UTF-8 and GBK endpoints, pairs live results with locally indexed book introductions, and surfaces server search notices clearly.

#### Performance
- **Concurrent Same-Session WebView Engine**: Upgraded verified-host fetching to concurrent in-page requests with third-party tracker blocking, same-session inline character image loading, background origin warmup, and silent first-chapter prefetching when opening book details.

#### Fixed
- **Search Input & Submission**: Removed the multi-line search box placeholder, ensured keyboard `Enter` submits cleanly without inserting newlines, and immediately cleared stale results when triggering a new or recent-history search.

### 中文更新摘要

#### 新增功能
- **双书源主备切换架构**：支持主源与备用源独立域名配置、一键切换、分源 ID 隔离与设置页连通性测速。
- **内置网页人机验证弹层**：为受网页人机校验保护的站点提供内置手动验证视图，验证通过后与阅读请求共享同会话状态，并防止异常响应头污染本地 Cookie 造成循环跳转。
- **多栏状态与滚动位置保持**：「发现」「书库」「搜索」切换页面后不再丢失已加载内容与滚动位置，榜单列表支持分页加载。
- **多编码搜索与简介联合索引**：兼容 UTF-8 / GBK 搜索接口并联合本地简介索引匹配结果，显式提示服务端返回的搜索限制说明。

#### 性能优化
- **同会话并发抓取与预加载引擎**：将已过验证站点的网页与正文图片字请求统一升级为同会话并发加载（屏蔽无关第三方脚本并支持冷启动预热），进入书籍详情页时同步后台静默预加载第一章正文，显著提升详情打开与上下切章速度。

#### 问题修复
- **搜索交互与历史搜索体验**：取消搜索框内冗余占位提示词；修复软/硬键盘点击回车写入换行或未触发搜索的问题；点击「最近搜索」词语或发起新搜索时立即重置旧列表并展示加载进度条。

---

## [1.0.1] - 2026-12-07

### English Summary

#### Added
- **Horizontal Chapter Swipe**: Swipe left to jump to the next chapter and swipe right to return to the previous chapter, accompanied by edge indicator pills, subtle horizontal drag feedback, and haptic confirmation.
- **First-Time Reader Onboarding**: Added a brief animated swipe gesture guide on the user's first reading session (plays once and supports instant tap-to-skip).
- **Optional Version Overrides**: Added `-PappVersionCode` and `-PappVersionName` build properties to separate local test builds from official release versions.

#### Performance
- **Faster Chapter Loading & Switching**: Added an in-memory chapter cache for instant switching, background prefetching for adjacent chapters with request deduplication, DNS result caching, HTTP connection pooling, and deferred catalog loading so chapter text appears first.

### 中文更新摘要

#### 新增功能
- **左右滑动快速切章**：在上下滚动翻页的基础上，支持左滑进入下一章、右滑返回上一章，附带侧边跟手胶囊提示、章节标题预览与触觉反馈。
- **首次阅读手势引导**：首次进入阅读器时展示简短的左右滑切章动画演示（仅播放一次，支持点击跳过）。
- **构建版本双轨支持**：构建脚本支持通过可选参数覆盖版本号，便于区分本地测试构建与正式公开版本。

#### 性能优化
- **加载与切章提速**：新增章节内存热缓存实现秒切体验，支持相邻章节后台静默预加载与并发去重、DNS 缓存、HTTP 连接池复用，并推迟目录拉取以优先呈现首屏正文。

---

## [1.0.0] - 2026-12-06

### English Summary

First public open-source release of **QingYueAMOREAD**, a minimalist Android novel reader built with Kotlin and Jetpack Compose.

#### Added
- **Brand & Cold Launch**: Custom app icon and zero-flash cold-start splash animation with tap-to-skip support (plays once per cold launch).
- **Apple Books-Inspired Navigation**: Four-tab layout covering Discover, Library & Rankings, History/Bookmarks, and Settings, with collapsible library header controls and a global 10-second auto-hiding "Continue Reading" bar after launch.
- **Minimalist Vertical Reader**: Pure vertical scroll reading experience with White, Eye-Care Green, and Pure Black themes, customizable font size and line spacing, intelligent paragraph reflow, inline image ink-tinting, and two-stage chapter loading backed by Room caching.
- **Dual-Route Compatibility & Resilience**: Supports both dynamic and pseudo-static site routes, domain connectivity testing, and local reading progress/bookmark persistence.
- **Open-Source Infrastructure**: Externalized Release signing (`keystore.properties` / environment variables), build-time configurable source defaults (`source.properties`), MIT license, GitHub Actions CI workflow, and sanitized parser unit tests.

### 中文更新摘要

**QingYueAMOREAD（情阅）** 首个正式开源版本发布，定位为极简、纯净的 Kotlin + Jetpack Compose 原生安卓阅读器。

#### 新增与特性
- **品牌启动体验**：高定应用图标与零白闪冷启动动画（约 1 秒，支持点击跳过，仅冷启动触发一次）。
- **四栏阅读导航**：包含发现、书库与榜单、足迹与收藏、设置四大模块；书库页顶部功能栏随列表下滑自动隐藏（点击底部「书库」Tab 一键回顶）；底部「继续阅读」浮条在冷启动进入首页后全局驻留 10 秒自动收起。
- **极简纯上下滚动阅读器**：支持纯白、护眼、纯黑三款阅读主题与字号/行距调节，内置智能段落重排、行内图片字去底着色、两段式章节极速加载与 Room 本地章节缓存。
- **双路由解析与连通性工具**：兼容常见动态与伪静态站点结构，支持设置页自定义书源域名与连通性测速。
- **开源合规与工程基建**：全面脱敏第三方域名与签名配置（改由外部 `keystore.properties` / `source.properties` 或环境变量注入），补齐 MIT 开源协议、第三方依赖声明、GitHub Actions CI 及脱敏后的解析单元测试。
