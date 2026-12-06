# Third-Party Notices / 第三方开源组件声明

### English Summary

**QingYueAMOREAD** incorporates the following open-source libraries. Each component retains its own copyright and license terms as listed below.

### 中文说明

**QingYueAMOREAD（情阅）** 在构建与运行过程中使用了以下开源软件组件，各项组件均遵循其各自的原始开源协议与版权声明。

---

## Dependencies / 依赖清单

| Component / 组件 | Version / 版本 | License / 开源协议 | Purpose / 用途 |
| :--- | :--- | :--- | :--- |
| [AndroidX Compose BOM](https://developer.android.com/jetpack/compose) (`ui`, `material3`, `material-icons-extended`, `foundation`) | `2024.12.01` | Apache-2.0 | Declarative UI & Material 3 components |
| [AndroidX Core KTX](https://developer.android.com/jetpack/androidx/releases/core) | `1.15.0` | Apache-2.0 | Kotlin extensions for Android framework APIs |
| [AndroidX Activity Compose](https://developer.android.com/jetpack/androidx/releases/activity) | `1.9.3` | Apache-2.0 | Compose host integration in `ComponentActivity` |
| [AndroidX Lifecycle Compose](https://developer.android.com/jetpack/androidx/releases/lifecycle) (`runtime`, `viewmodel`) | `2.8.7` | Apache-2.0 | Lifecycle-aware state collection and ViewModel support |
| [AndroidX Navigation Compose](https://developer.android.com/jetpack/androidx/releases/navigation) | `2.8.5` | Apache-2.0 | Screen navigation graph for Compose |
| [AndroidX Room](https://developer.android.com/jetpack/androidx/releases/room) (`room-runtime`, `room-ktx`, `room-compiler`) | `2.6.1` | Apache-2.0 | Local SQLite database for history, bookmarks, and chapter cache |
| [AndroidX DataStore Preferences](https://developer.android.com/jetpack/androidx/releases/datastore) | `1.1.1` | Apache-2.0 | Asynchronous key-value storage for reader preferences |
| [Kotlin & Kotlinx Coroutines Android](https://github.com/Kotlin/kotlinx.coroutines) | `2.0.21` / `1.9.0` | Apache-2.0 | Language runtime and structured concurrency |
| [OkHttp](https://square.github.io/okhttp/) | `4.12.0` | Apache-2.0 | HTTP client with custom DNS and cookie management |
| [jsoup](https://jsoup.org/) | `1.18.3` | MIT | HTML parsing and DOM extraction |
| [Coil Compose](https://coil-kt.github.io/coil/) | `2.7.0` | Apache-2.0 | Asynchronous image loading and custom bitmap transformations |
| [JUnit 4](https://junit.org/junit4/) | `4.13.2` | EPL-1.0 | Unit testing framework (`testImplementation` only) |

---

## License Texts Summary / 协议要点说明

- **Apache License 2.0**: Permits commercial and non-commercial use, modification, and distribution with attribution and inclusion of the license notice. Full text: <https://www.apache.org/licenses/LICENSE-2.0>.
- **MIT License**: Permits use, copy, modify, and distribution with preservation of copyright and permission notices.
- **Eclipse Public License 1.0 (EPL-1.0)**: Used solely as a test-time dependency (`junit:junit`) and not bundled into release APKs.
