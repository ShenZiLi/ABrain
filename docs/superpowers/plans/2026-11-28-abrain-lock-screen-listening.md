# ABrain 锁屏静默倾听实施计划

**目标**　在 Android 真机上主动开始一段静默录音，锁屏后继续，结束后在 App 内回听。录音遇到系统终止、来电或空间不足时，已经保存的片段可以找回。

**架构**　一个原生 Android 应用负责收音、通知、档案和回放。麦克风前台服务独占录音设备，录音分段加密存入应用私有目录。Room 与 SQLCipher 保存会话状态和片段索引。首个可安装原型完全离线。

**技术栈**　JDK 17、Gradle Wrapper 8.14.5、AGP 8.13.2、Kotlin 2.2.21、Jetpack Compose、Room、SQLCipher、Android Keystore、AudioRecord 和 AudioTrack。最低版本 Android 13（API 33），编译与目标版本为 API 36。包名暂用 `app.abrain`，以调试 APK 验证。

依据 [产品和技术设计](../specs/2026-11-28-abrain-companion-design.md) 推进。实时语音、云端整理和记忆审批是随后的独立开发阶段。本阶段产物可以单独安装和使用。

## 1. 准备可重复构建的安卓项目

主要文件为 `settings.gradle.kts`、`gradle/libs.versions.toml`、`app/build.gradle.kts`、`app/src/main/AndroidManifest.xml` 和 `.gitignore`。

- [ ] 用本机 JDK 和 Gradle 生成 8.14.5 的 Wrapper，提交两平台启动脚本、Wrapper JAR 和其配置。SDK 路径使用 `ANDROID_HOME` 或本机 `local.properties`。忽略 `local.properties`、`.gradle/`、各模块 `build/`、IDE 配置和签名密钥。
- [ ] 安装或定位 SDK Platform 36、Build Tools 35.0.0 和 Platform Tools。开发机上已发现 JDK 和 Gradle，当前 PATH 与常用安装位置暂未发现 Android SDK 或 ADB。部署工具后运行 `adb version` 和 `adb devices -l`，识别能安装调试 APK 的手机。[Android SDK 工具](https://developer.android.com/tools)、[AGP 8.13 兼容矩阵](https://developer.android.com/build/releases/agp-8-13-0-release-notes)
- [ ] 创建单个 `:app` 模块，使用 Kotlin Compose 插件、Material 3、Room 2.8.4、KSP 2.2.21-2.0.5 和 SQLCipher 社区发行版。通过版本目录固定依赖版本。入口 `app/src/main/java/app/abrain/MainActivity.kt` 先显示「静默倾听」与「录音档案」。
- [ ] 运行 `./gradlew.bat :app:assembleDebug :app:lintDebug`。预期两项成功，生成 `app/build/outputs/apk/debug/app-debug.apk`。安装后从启动器能打开 App。提交 `build: bootstrap native Android app`。

## 2. 保存可恢复的本地录音

主要文件为 `app/src/main/java/app/abrain/archive/ArchiveDatabase.kt`、`ArchiveRepository.kt` 和 `EncryptedAudioFiles.kt`，测试放在 `app/src/androidTest/java/app/abrain/archive/`。

- [ ] 定义会话和片段两个 Room 实体。会话包含 UUID、开始时间、状态和结束原因。片段包含会话 UUID、递增序号、相对起始毫秒及帧数。片段由外键约束，`(sessionId, sequence)` 唯一。用随机数据密钥加密数据库和音频，分别生成密钥，由 Android Keystore 包裹。档案放入应用私有目录，并通过备份规则排除。
- [ ] 先用固定的 160,000 字节 PCM 测试夹具验证 5 秒录音能加密写入并逐字节读回。修改密文最后一个字节，读取应报告完整性失败。将片段的会话和时间元数据纳入完整性校验。每段使用新的随机 IV，磁盘只写密文。[Android Keystore](https://developer.android.com/privacy-and-security/keystore)
- [ ] 封存流程按顺序写临时文件、同步文件、同目录原子改名、提交 Room 索引。最终文件含版本和恢复所需的元数据。应用启动时清理半成品，验证已改名但尚未入库的文件并补入索引。仅恢复属于现存会话的片段。标记遗留的录音中或暂停中会话为「已中断」，不会开启麦克风。
- [ ] 写恢复测试，分别构造「仅有临时文件」「已改名但没有索引」「已提交索引」「损坏密文」四种状态。重开档案两次，预期有效片段各出现一次，可播放的前缀完整，损坏文件不会阻塞健康会话。运行 `./gradlew.bat :app:connectedDebugAndroidTest`。提交 `feat: add recoverable encrypted recording archive`。

## 3. 接通麦克风和锁屏通知

主要文件为 `app/src/main/java/app/abrain/recording/RecordingService.kt`、`RecordingSession.kt`、`MicrophoneInput.kt` 和 `RecordingNotification.kt`。

- [ ] 先在 `app/src/test/java/app/abrain/recording/RecordingSessionTest.kt` 中写状态测试。覆盖「开始 → 暂停 → 继续 → 完成」「重复开始保持单会话」「停止后拒绝迟到回调」「抢占或写入失败保留已提交片段」。纯 Kotlin 状态代码不调用 Android 框架，使用固定时钟和假的 PCM 输入执行测试。
- [ ] 从可见 Activity 在收到 `RECORD_AUDIO` 授权后启动 `microphone` 前台服务。声明 `FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MICROPHONE`、`RECORD_AUDIO` 与 `POST_NOTIFICATIONS`。服务立即更新通知，唯一地管理录音和状态。没有通知权限时，提示原因，只允许保持在 App 前台的录音体验。系统因锁屏设置隐藏通知时，可以从 App 回到正在进行的会话。[麦克风前台服务](https://developer.android.com/develop/background-work/services/fgs/service-types#microphone)、[通知权限](https://developer.android.com/develop/ui/compose/notifications/notification-permission)
- [ ] 用 AudioRecord 读取 16 kHz 单声道 PCM16。一个串行会话写入器最多累积 80,000 帧后封存片段。片段起始时间以 `SystemClock.elapsedRealtime()` 对齐，片段时长由实际帧数计算。暂停和结束提交完整帧组成的尾段。暂停释放麦克风，用户在 App 内继续后重建采集，保留暂停间隔。通知上的暂停、结束指令绑定会话标识，过期操作不作用于新会话。系统终止后用户可以另起一段会话。
- [ ] 处理采集初始化失败、系统将输入静音、麦克风撤回和写入失败。通过采集状态回调识别框架静音，普通的安静环境仍记录为正常音频。故障通知和档案显示可读的结束原因。用 `START_NOT_STICKY`，重启设备或进程不会重新启动采集。[AudioRecord](https://developer.android.com/reference/android/media/AudioRecord)、[系统停止应用](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping)
- [ ] 运行 `./gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`。安装 APK 手动录 30 秒，切到桌面和锁屏，再从通知结束。验证档案的会话状态和片段时长。提交 `feat: record silent listening sessions with the screen locked`。

## 4. 回听档案并验收原型

主要文件为 `app/src/main/java/app/abrain/ui/ListeningScreen.kt`、`ArchiveScreen.kt` 和 `app/src/main/java/app/abrain/archive/ArchivePlayback.kt`。

- [ ] 首页从服务状态显示准备、录音中、暂停、已结束及中断。录音档案按最新会话在前显示时间、录音长度和结束原因。打开档案时选择一段会话，提供播放、暂停及停止。播放时按序逐段在内存解密并送入 AudioTrack。跳过暂停间隔并在时间线标示，遇到单个损坏片段说明缺口。新的录音和回放相互排斥。
- [ ] 写真机流程用例，验证「正常结束后可以回听」「暂停和继续形成正确间隔」「结束后没有继续采集」「强制停止后重开能回放已提交的片段」。用 `./gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:connectedDebugAndroidTest` 验证自动化用例，调试 APK 安装使用 `./gradlew.bat :app:installDebug`。
- [ ] 在目标手机和另一台较新的 Android 真机上各锁屏录制 60 分钟。使用测试语料，记录手机型号、Android 版本、耗电、可用空间、音频实际长度和缺口。另测飞行模式、来电、关闭麦克风访问和低存储。短时用 `adb shell cmd activity stop-app app.abrain` 模拟系统界面停止，重开后验证最多丢失正在写入的 5 秒，服务没有自行恢复。未执行的真机用例逐项标为待测。
- [ ] 交付通过构建的 APK 和实测记录。提交 `feat: review silent listening recordings and verify recovery`。

## 后续开发顺序

| 阶段 | 可体验成果 | 验收条件 |
| --- | --- | --- |
| 实时对话 | 伴侣用固定声线回应，可以打断，记录能回看。 | 在目标手机和网络上用 30 轮中文测试，测回复首段音频的中位数和九成分位，以及打断后的停止时长。 |
| 转写与记忆 | 静默录音选段并授权转写，确认经历、灵感和决策案例，下一次会话能够引用。 | 确认、修订、删除、重试和迟到结果均保持一致，删除后能验证该来源退出检索。 |
| 伴侣成长和档案迁移 | 伴侣记住相处经验，核心人格更新可审批和回滚，可以备份及还原档案。 | 当前人格、历史版本和来源权限可追踪，过期材料无法通过回滚重新生效。 |
| 双分身试聊 | 在两个独立入口尝试你的分身和伴侣分身。 | 用保留样本比较事实、表达、决策和人格连续性，再决定是否值得做模型训练。 |

## 原型验证记录

- 已找到本机 Android SDK，路径位于 `%LOCALAPPDATA%\Android\Sdk`。使用本机缓存可用的 Kotlin 2.2.20、KSP 2.2.20-2.0.4 和 Room 2.8.5 构建。
- `gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --offline` 通过，5 个单元测试覆盖暂停间隔、5 秒封存、重复恢复、密文验证和片段恢复。调试 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。
- Android 模拟器验证了启动录音、暂停、在 App 内继续、正常结束和进入回听。飞行模式下熄屏 12 秒时新增了两个完整片段。系统停止 App 后再次打开，档案显示一段 10 秒的中断录音，可以回听，麦克风没有自行重启。
- 原型要求开启录音通知，以便能从系统界面暂停或结束。60 分钟锁屏、来电、低存储和真机音质仍待实测。
