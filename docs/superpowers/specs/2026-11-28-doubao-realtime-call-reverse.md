# 豆包实时通话界面反推与 ABrain 复刻

## 反推来源

- 目标：真机安装的豆包 `com.larus.nova` 15.9.0（versionCode 15090040），从真机拉取 `base.apk`，SHA-256 `c5b1007b8b7b6d300cc3d6989fc71cee2af6114952a62cdf1d543cb2ed0c93b9`。
- 方法：REA / JADX 静态分析（26.2 万类）+ aapt2 资源与布局表 + 真机截图。未执行 APK，未读取账号数据。
- 关键类：`com.larus.voicecall.impl.ui.RealtimeCallFragment`、`RealtimeCallActivity`、`RealtimeCallUIStatePlugin`、`RealtimeCallSubtitleLayout`、`com.larus.av_call.view.RealtimeCallInteractionLayout / RealtimeCallSuggestView`、`com.larus.audio.call.plugins.RealtimeCallConnectTimeoutPlugin`。
- 关键布局：`larus_fragment_realtime_call_content`、`larus_layout_realtime_call_top_new`、`larus_layout_realtime_call_bottom_new_v2`、`larus_layout_realtime_call_subtitle`、`larus_layout_view_realtime_call_suggest`。
- 资源 ID 印证结构：`realtime_call_avatar`、`realtime_call_status_anim`、`audio_visualizer`、`voice_call_subtitle`、`realtime_call_interrupt`、`realtime_call_mute`、`voice_call_hangup`、`realtime_call_suggest`、`realtime_call_subtitle_button`。

## 反推结论：通话界面的逻辑

1. **页面结构**：头像/名称/状态区在上，中间是字幕与建议区，底部是操作栏。状态用 Lottie + 声波可视化表达，不是纯文字状态。
2. **状态机**：连接中 → 请求中 → 正在听 → 对方回答 → 可打断；异常分支有连接失败、网络波动重连、重连成功、连接超时、忙线、到达时限。状态变化由 `MajorState` 主状态 + `MinorState` 次状态驱动。
3. **字幕**：ASR 与 TTS 双轨，自动滚动到底部，用户可手动停止跟随；字幕可开关；底部有「你可以问我」建议条，静默后出现。
4. **操作**：静音/取消静音、打断、挂断。挂断有二次确认；返回有「再按一次退出」；连接异常提供点击重试。
5. **文案**（取自 APK 中文资源）：「连接中...」「正在听...」「请稍后重试/你可以开始说话」「说话或点击打断」「当前网络波动中，正在重新连接」「网络已恢复，连接正常」「连接异常，点击重试」「网络延迟较高，请继续等待或挂断重试」「是否挂断当前通话?」「再按一次退出」「你可以问我」。

## ABrain 复刻决策

- 复刻**交互逻辑与信息层级**，不复刻豆包私有业务（账号、机器人列表、动态形象、云端建议、评分）。
- 沿用 ABrain 亮色玻璃拟态基调与现有 `BailianCall` 会话；不引入 Lottie 等新依赖，声波用现有 `ListeningOrb` 与 Canvas 表达。
- 状态文案本地化到 ABrain 语义：连接百炼/正在听你说/伴侣在回答/网络波动重连中/网络已恢复/连接异常可重试/通话已达时限。
- 字幕保留「用户右、伴侣左」和打断标记；增加自动跟随提示与「你可以问我」的建议入口，建议点击后填入本地提示，不自动发送（避免误触发开销）。
- 挂断增加二次确认；系统返回第一次提示「再按一次退出」，第二次才结束会话。
- 重连只针对网络类失败；鉴权、模型权限等永久性失败仍直接结束并给出明确原因。
- 静音/打断/字幕开关的读屏标签保留；新增状态文本 `liveRegion`，保证状态变化可播报。

## 字幕开关与人像⇄字幕框（已决策并复刻）

- 反推证据：右上角开关 `realtime_call_subtitle_button`（`larus_layout_realtime_call_top_new.txt:88-98`），图标族 `larus_ic_call_subtitle_cn[_dark]/_selected`，读屏 `显示字幕`/`关闭字幕`（`larus_call_accessibility_showCaptions/offCaptions`）。人像 `realtime_call_avatar` 圆形 220dp（`larus_layout_realtime_call_content.txt:15-25`），字幕框 `RealtimeCallSubtitleLayout` 最大 640dp、17sp、横 36dp/纵 12dp、顶部与底部各 60dp 渐变遮罩（`larus_fragment_realtime_call_content.txt:90-99`、`larus_layout_realtime_call_subtitle.txt`）。
- 方法体确证：人像与字幕是同容器兄弟节点，XML 初始全 GONE，靠 visibility 互斥切换；`RealtimeCallSubtitleLayout.setVisibility(int)` 覆写时通知状态监听器 `dca.d(visible)`；`setVisible(boolean isAuto)` 触发 `notifyDataSetChanged + scrollToPosition(last)` 与 `initObservers` 协程，isAuto 决定 0ms/300ms 动画。
- ABrain 复刻：新增纯模型 `CallDisplay.kt`（`CallDisplayMode` 两态 + `toggle` + 互斥属性），`VoiceScreen.kt` 用**唯一一个 `when (displayMode)` 舞台**保证人像与字幕框绝不同时展示。默认字幕框；点右上角字幕图标开关切到「人像 + 声纹球」，字幕模式隐藏声纹球。人像用 Canvas 手绘系统 person 图标（圆头 + 肩线）放 220dp 圆形玻璃底（compact 148dp），说话态带呼吸环；字幕框 640dp/17sp/渐变遮罩，「回到最新」按钮 follow 时下移 80dp 并透明。
- 已定边界：保留 ABrain 亮色玻璃基调，不改深色沉浸；不引入图片资源、material-icons、Lottie；显示模式只影响本次展示，双方转写继续本机保存；状态文字 `liveRegion` 保留，字幕逐条不播报。

## 待确认

- 是否需要真正把建议文本发送给百炼（当前仅本地提示，不发送）。

## 摄像头与跨应用共享

- 依据已有 REA 顶栏布局中的镜头切换控件，以及通话状态和底栏记录补齐操作。ABrain 使用自己的玻璃风格和图标，底栏提供麦克风、打断、摄像头、共享和挂断。摄像头开启后出现本地缩略预览和切镜头操作，字幕开关仍可独立使用。
- 摄像头与屏幕共享互斥。拒绝摄像头或 Android 共享授权时，已有语音继续。共享需允许通知，以便切到其他 App 后从通知返回、停止共享或挂断。系统撤销后回到纯语音，若通话页在后台则结束通话。锁屏与挂断释放采集和前台通知。
- 前台通话服务拥有百炼会话和采集生命周期。当前百炼 WebSocket 仅在用户发言时以每秒最多一张 JPEG 接收画面，网络拥塞时让语音优先。摄像头和屏幕画面不进入录音档案。
- 构建、单元测试和 Lint 通过。百炼协议测试用合成音频与绿色测试图验证图片识别和语音回复。模拟器验证了摄像头拒绝授权后的继续通话、预览与镜头切换、取消屏幕授权、切换到系统设置后保持共享和麦克风前台服务，以及从通知返回、停止共享和挂断。
- GT7 Pro 已覆盖安装，纯语音可进入监听状态。用户实测确认跨应用共享时，ABrain 能识别共享画面并语音回答。系统撤销共享和锁屏后的资源清理仍待真机验收。

## 满屏取景

- 根据用户提供的豆包摄像头截图，开启摄像头后把实时画面铺到整个通话页，控制区悬浮于画面上，支持切换镜头、手电筒和字幕。保留 ABrain 自绘图标和玻璃工具栏。
- 每次从语音启用摄像头默认后置。在设备暴露多个后置相机时，按视角优先选择最接近常见广角主摄的候选。手电筒只在当前镜头有闪光灯时显示。
- 连续本地预览和百炼画面采样分离。预览使用 Camera2 输出 Surface，百炼继续接收发言期间的限频 JPEG。关闭摄像头或切到共享时释放取景资源。
- 构建、单元测试和 Lint 通过。模拟器验证了满屏取景、默认后摄、切镜头和关闭摄像头。GT7 Pro 已安装新版，检查时处于锁屏，主摄选取与手电筒仍待真机确认。

## 头像与字幕页调整（2026-11-29）

- 根据用户提供的两张通话截图，沿用同一通话内切换头像与字幕的操作。默认打开字幕，右上角按钮显示字幕开关状态，切换保留当前通话与已有转写。
- 头像选择已经确认并接入首页的蓝发伴侣头像。使用圆角玻璃相框和细环突出头像。伴侣回答时光环呼吸，并适配减少动态效果设置。头像尺寸随可用空间缩放。
- 字幕使用 ABrain 的玻璃阅读面板和对话式字幕排版。没有字幕时给出开口提示，已有字幕时沿用自动跟随和回到最新操作。通话状态移至底部控制区上方，两种展示均使用 ABrain 的自绘图标和通话控件。

