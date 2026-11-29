# Android 页面交互 Agent Skills 调研

日期：2026-11-29。范围：GitHub 上用于 Android App 页面、导航、状态及交互设计的 Agent Skills。仅调研并记录，没有安装技能或修改业务代码。

## 结论与边界

Stark 的 ux-design + android-design 在内容上匹配需求：先梳理任务路径、页面清单、分支、状态和恢复路径，再转换为 Android 页面设计。但可靠性证据不足，目前降为备选参考，不作为已验证的首选。这是基于公开 Skill 正文的适配判断，尚未在 ABrain 实测，也不是用户已批准的选型。

2026-11-29 补充复核：用户质疑 Star 数偏少。仓库页面显示 54 stars、3 forks、40 commits；README 声明有 tests、evals 和 npm run check，但这些不能证明 Android 交互设计质量。本轮看到的三个开放 Issue 均涉及收录或展示，没有提供实际 Android 使用效果的证据；提交历史页读取超时，因此不据此判断维护频率。此前“优先试用”的表述过强，修正为“内容匹配、可供参考，成熟度待验证”。

ABrain 已采用原生 Kotlin/Compose 和亮色玻璃拟态，沿用现有视觉基调及组件。外部技能中的默认 Material Expressive 风格、动态配色、版本号和工程架构不能自动替换项目既有决定。Skill 是工作指导，不等于原型编辑器或经过验证的组件库。

## 候选比较

| 候选 | 核对内容与适用点 | 局限及建议 |
| --- | --- | --- |
| [f0d010c/stark](https://github.com/f0d010c/stark) | ux-design 覆盖用户旅程、信息架构、分支流程、空/加载/错误/权限/成功状态及恢复路径；android-design 覆盖 Compose、返回手势、自适应导航和状态交接 | 最贴近页面交互逻辑。Android 部分有较强的 Material Expressive 和版本预设，需服从项目约束。建议优先小范围试用 |
| [Albermonte/android-skills](https://github.com/Albermonte/android-skills) | material-3-expressive 提供组件选择、导航/弹窗/底部面板、Token、动效、无障碍和 Compose 映射；正文有 48dp 触控与关闭系统动画的检查项 | 适合 Android 组件行为审查，不能独立代替业务流程设计；动态配色默认值需结合项目判断 |
| [Drjacky/claude-android-ninja](https://github.com/Drjacky/claude-android-ninja) | 已核对 SKILL.md，原生 Kotlin/Compose、ViewModel、Navigation3、Room、模块化等按需路由 | 适合把交互方案落到 Android 工程，偏实现而非前期 UX。不可照搬依赖版本或引入无关架构 |
| [solinkz/micro-interactions-skill](https://github.com/solinkz/micro-interactions-skill) | 已核对 SKILL.md，以触发、规则、反馈、循环/模式四部分描述微交互；涵盖加载、表单反馈、手势、弹簧动画等 | 适合补齐点击反馈与动效，不是跨页面业务流程主技能；不应对每个状态变化机械添加动画 |
| [Yang-Ya-Chao/android-design-system-skills](https://github.com/Yang-Ya-Chao/android-design-system-skills) | README 提供 Glassmorphism、Neumorphism、Hyper Neumorphic 三类 Compose 设计文档；仓库有 glassmorphism.md | 与 ABrain 玻璃视觉相关，但主要是风格和组件参考，不宜作为交互逻辑主技能；本轮未充分核对整份玻璃正文和可运行代码 |

## 证据及成熟度

本轮读取仓库 README 及前三类相关 Skill 正文，并核对微交互 Skill 正文。GitHub 页面快照显示 Stark 54 stars、android-skills 11 stars、claude-android-ninja 143 stars、micro-interactions-skill 12 stars、android-design-system-skills 16 stars；这些是读取时的页面数值，可能变化，不能作为效果证明。未核实各技能安装量、端到端测试结果与持续维护承诺，因此不宣称成熟或最佳。

正文来源：

- [Stark ux-design](https://github.com/f0d010c/stark/blob/main/skills/ux-design/SKILL.md)
- [Stark android-design](https://github.com/f0d010c/stark/blob/main/skills/android-design/SKILL.md)
- [Material 3 Expressive](https://github.com/Albermonte/android-skills/blob/main/skills/material-3-expressive/SKILL.md)
- [Android Ninja](https://github.com/Drjacky/claude-android-ninja/blob/master/SKILL.md)
- [Micro-interactions](https://github.com/solinkz/micro-interactions-skill/blob/main/skills/micro-interactions/SKILL.md)

## 建议的 ABrain 试用方式

选一条已有功能路径，例如“选择原文 → 提炼 → 查看产物”，要求输出页面清单、流程图、每页主次操作、状态矩阵、返回/取消/草稿保留行为和验收场景。先评估方案是否完整，再决定是否引入技能及进入代码实现。

仍待确认：是否安装 Stark；试用哪条功能路径；是否需要可点击原型。以上都未形成用户确认的实施决定。
