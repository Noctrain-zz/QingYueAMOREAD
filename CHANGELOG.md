# Changelog

All notable changes to **QingYueAMOREAD (情阅)** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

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
