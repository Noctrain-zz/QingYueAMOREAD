# Changelog

All notable changes to **QingYueAMOREAD (情阅)** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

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
