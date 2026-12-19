# QingYueAMOREAD · 情阅

![Platform](https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
![Tech](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Target](https://img.shields.io/badge/%E9%80%82%E9%85%8D-%E7%AC%AC%E4%B8%80%E7%89%88%E4%B8%BB%E7%AC%AC%E4%B8%89%E6%96%B9%E9%98%85%E8%AF%BB%E5%99%A8-C83E5B?style=flat-square)
![License](https://img.shields.io/badge/License-MIT-blue?style=flat-square)

**情阅（QingYue / AMOREAD）** 是一款基于 Kotlin 与 Jetpack Compose 打造的纯原生 Android 极简小说阅读器。目前专为阅读**第一版主**站点小说而深度定制，针对其动态与伪静态双路由、分页正文、硬断行排版以及敏感词图片字混合渲染进行了专项优化，带来温润克制、无广告干扰的原生阅读体验。

> **合规声明**：本开源仓库不包含任何内置第三方书源域名、受版权保护的文本内容或私有签名凭据。安装开源发行版后，请自行在应用「设置 → 书源与网络」中填写可用的兼容域名。

---

## 核心特性

- **第一版主专项解析与双书源支持**：
  - **主备双书源切换**：支持主/备两套书源配置与一键切换，自动隔离双源书籍 ID、简介索引与缓存。
  - **内置人工网页验证**：针对启用网页人机检查的站点，在需要时弹出内置网页视图供用户手动完成勾选，并与同会话阅读器及正文图片字加载无缝衔接。
  - 兼容多站点目录、榜单分页、搜索与作者作品集浏览；搜索兼容 UTF-8 / GBK 编码并联合本地简介索引。
  - **行内图片字去底着色（`InkTintTransformation`）**：支持通过同会话加载正文替代字符图片，去除白底并与当前阅读主题墨色实时融合，告别传统网页阅读的割裂黑块/白块。
  - **智能段落重排与跨页拼接**：自动清理网页广告与冗余重复标题，合并固定行宽硬断行及跨分页断裂句子，还原流畅自然的阅读排版。
  - **页码化目录跳读与章节书签**：支持大目录按 30 章分段快速跳读、真实末页倒序、自动标记「已读」章节与「关键章」书签筛选，阅读器内配紧凑目录定位弹层。
  - **强制刷新重抓与章节热缓存**：阅读器支持一键/长按「强制刷新本章」，绕过本地及分页缓存重新拉取正文与字符图片，平时辅以 Room 本地持久化与内存热缓存，切章更快。

- **零白闪冷启动与定制品牌动效**：采用透明系统启动图标配合缎面深底与定制品牌动画（约 1 秒，支持点击跳过，仅冷启动播放一次）。
- **Apple Books 风格四栏导航**：
  - **发现**：精选轮播、热门聚焦、最近更新（含底部「查看全部更新与翻页」入口）与新书/完本栏目展示，切换页面自动保持滚动位置与已加载内容。
  - **书库与榜单**：支持分类、排序、完结与榜单分页浏览，以及列表与搜索结果页的左右滑动翻页；自动按书源记住筛选条件与翻到的页码，搜索页同步记住各关键词翻页进度并支持快捷续搜与「回第 1 页」；发现页、书库页与搜索页均配备悬浮「回到顶部」按钮，顶部功能栏随滚动自动收起。
  - **足迹**：本地阅读进度与书籍/作者收藏管理（支持自定义文件夹归类收纳、分组折叠、长按多选批量移入/取消收藏、**收藏弹窗记住上次选择的文件夹**、**本地关键词实时筛选**以及单条删除/取消收藏 **5 秒撤销恢复**）；底部「继续阅读」浮条在冷启动进入首页后全局驻留 10 秒自动收起。
  - **设置**：支持主/备书源模式切换、自定义域名（含合法性实时校验）、内置网页验证入口、连通性测速、外观主题切换、**本地 JSON 完整备份与智能合并恢复（SAF）**、**后台防窥模式（防截屏与多任务隐私隐藏）**与本地章节及图片缓存清理。
- **极简纯上下滚动阅读器**：
  - 提供「纯白 / 护眼 / 纯黑」三种阅读主题，支持字号、行距、**独立亮度与跟随系统**、**屏幕常亮**、**上下区点屏翻页**、**音量键翻页**、**5 档自动阅读浮条**与**页脚实时时钟/电量**。
  - 支持左右滑动快速切章（左滑下一章、右滑上一章，含首次手势引导动画）、**两段式无缝续章预追加**与相邻章节后台静默预加载；提供**「缓存后续 20 章」与详情页「缓存本页」批量离线缓存**（防 LRU 淘汰）。
  - 配合上方专项解析与缓存引擎，沉浸式专注长篇连载与短篇阅读。

---

## 技术栈

| 维度 | 选型 |
| :--- | :--- |
| 语言与 UI | Kotlin 2.0.21 · Jetpack Compose (BOM 2024.12.01) · Material 3 |
| 导航与架构 | Navigation Compose 2.8.5 · Lifecycle Runtime/ViewModel Compose 2.8.7 |
| 本地存储 | Room 2.6.1 (KSP) · DataStore Preferences 1.1.1 |
| 网络与解析 | OkHttp 4.12.0 · Jsoup 1.18.3 · Coil Compose 2.7.0 |
| 构建基线 | AGP 8.7.3 · Gradle 8.11.1 · JDK 17 · `compileSdk 35` / `minSdk 26` / `targetSdk 35` |

---

## 本地构建指南

### 1. 编译 Debug 包与运行单元测试（开箱即用）

无需任何签名密钥或私密配置，克隆仓库后即可直接构建：

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain
```

> **Windows 路径提示**：若项目路径包含非 ASCII 字符（例如中文目录名），建议先通过 `subst` 映射为纯英文盘符再执行 Gradle：
> ```powershell
> subst Q: "你的项目路径"
> cd Q:\
> .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug --console=plain
> subst Q: /d
> ```

### 2. 配置 Release 签名（可选）

正式发布包读取仓库根目录被 `.gitignore` 忽略的 `keystore.properties`（或环境变量），仓库内不含任何密钥文件：

1. 复制模板文件：
   ```bash
   cp keystore.properties.example keystore.properties
   ```
2. 填入你的密钥库路径、别名与口令（或通过环境变量 `QINGYUE_STORE_FILE`、`QINGYUE_STORE_PWD`、`QINGYUE_KEY_ALIAS`、`QINGYUE_KEY_PWD` 传入）。
3. 执行构建：
   ```bash
   ./gradlew :app:assembleRelease --console=plain
   ```

### 3. 书源配置说明

- **默认开源构建**：源码不内置任何第三方站点域名，安装后前往应用内「设置 → 书源与网络」填写兼容主/备书源域名即可使用。
- **编译期预置（可选）**：如需为个人构建预填默认地址，可复制 `source.properties.example` 为 `source.properties`（同样已被 `.gitignore` 忽略），或通过环境变量 `QINGYUE_PRIMARY_BASE_URL` / `QINGYUE_DEFAULT_BASE_URL` 注入。

---

## 开源协议与第三方致谢

- 本项目基于 [MIT License](LICENSE) 开源。
- 第三方开源组件声明详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 更新日志详见 [CHANGELOG.md](CHANGELOG.md)。

---

## 免责声明

QingYueAMOREAD 仅作为本地阅读器客户端与 HTML 解析工具的开源技术实现，不提供、不存储、亦不分发任何小说文本或第三方站点资源。使用本软件访问外部网络资源所产生的一切内容合规与版权责任均由使用者自行承担。
