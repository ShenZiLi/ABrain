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

## 待确认

- 是否需要真正把建议文本发送给百炼（当前仅本地提示，不发送）。
- 是否需要豆包式上下分栏背景图与头像资源（当前用玻璃面板与声波球表达）。
