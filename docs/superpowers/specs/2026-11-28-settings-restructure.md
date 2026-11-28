# 设置页重构与新主题条

## 需求

把当前设置页（全是模型厂商配置）包一层：
- 新设置页只有两条入口：**亮暗色主题切换**、**模型配置**。
- 点「模型配置」进子页，子页承载原来的全部内容（模型厂商、模型配置、连接配置）。
- 主题切换默认跟随系统，可手动覆盖并记住选择；暗色主题覆盖全应用。
- 模型配置子页用顶部返回箭头 + 系统返回键返回新设置页。

## 已确认决策

- 主题模式三态：跟随系统 / 亮色 / 暗色，默认跟随系统；手动切换后持久化，下次启动沿用。
- 暗色覆盖全应用：新增 `darkColorScheme`，所有页面跟随 `MaterialTheme`；玻璃面板与背景的硬编码色值按亮暗分别适配。
- 模型配置子页自带顶部返回箭头，同时 `BackHandler` 处理系统返回键。

## 设计

- 新增 `ui/ThemeMode.kt`：纯 Kotlin 枚举 `ThemeMode { SYSTEM, LIGHT, DARK }` + `label`；新增轻量 `ThemeModeStore`（SharedPreferences，键 `theme_mode`）负责读写。
- `ui/GlassTheme.kt`：`ABrainTheme(themeMode, systemDark, content)` 根据模式选 `lightColorScheme` / `darkColorScheme`；`GlassBackdrop` 与 `GlassPanel` 的雾蓝薄荷硬编码色值改为按 `isSystemInDarkTheme()` 或 `MaterialTheme.colorScheme` 取亮暗两套。
- `MainActivity`：
  - 新增 `var themeMode by mutableStateOf(...)`，启动时从 `ThemeModeStore` 载入；
  - `setContent` 传入 `themeMode`，`ABrainTheme` 内部用 `isSystemInDarkTheme()` 解析 SYSTEM；
  - 设置 Tab 从直接渲染 `SettingsScreen` 改为渲染新的 `SettingsHomeScreen`；
  - 新增 `var showModelSettings by mutableStateOf(false)`，控制子页；子页用 `BackHandler` 返回；
  - 设置 Tab 的返回键：子页打开时先关子页，否则回首页（现有 `page==2` 逻辑扩展）。
- 新增 `ui/SettingsHomeScreen.kt`：两条 `GlassPanel` 条目。主题条目用分段选择器（跟随系统/亮色/暗色）；模型配置条目点击后 `onOpenModelSettings()`，副标题显示当前是否已配置。
- `SettingsScreen.kt` 改名语义为模型配置子页：外层加顶部返回箭头 + 标题「模型配置」，其余表单原样保留；`onSave` 回调不变，保存成功后由 MainActivity 决定是否返回新设置页（本版保存后停留在子页并提示）。
- 系统栏颜色：`enableEdgeToEdge` 的 statusBar/NavigationBar 样式需随主题切换，改为在 `ABrainTheme` 内用 `SideEffect` 同步（或 MainActivity 观察 themeMode 后重设），避免暗色主题下状态栏仍为亮色图标。

## 验收

- 新设置页只显示两条：主题切换、模型配置入口。
- 主题跟随系统：系统切暗色时应用跟着变；手动选亮/暗后不随系统变；重启后保持。
- 暗色下首页、记忆、通话、设置全部可读，玻璃面板不刺眼。
- 模型配置子页保留原有全部能力（厂商/模型/连接/保存/连接测试），返回箭头与系统返回键都能回到新设置页。
- `testDebugUnitTest`、`lintDebug`、`assembleDebug` 通过；真机截图确认两种主题与两层设置页。

## 待确认

- 暗色主题的具体色板是否需要单独设计评审，本版先用 Material 3 默认 darkColorScheme + 玻璃面板暗色适配。
