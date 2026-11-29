# ABrain · 安卓 AI 伴侣与双分身设计

产品方向已确认。本文细化首版的交互、数据和技术设计，供实现前评审。

## 1. 产品目标和阶段

ABrain 是一位可以用语音交谈、安静听你讲述，并随着相处逐渐了解你的伴侣。它把你讲过的故事、灵感和决策保留下来，也积累自己与你相处的经验。长期目标是形成两套可延续的数字身份。

- **首版 · 语音陪伴和记忆闭环。** 面向一个人、一部 Android 手机。你可以实时交谈，也可以主动开始静默倾听后锁屏讲述。会话可以回看、转写、整理和修正。已确认的记忆能在之后的对话中被引用。同一个伴侣保持稳定的形象、声线和人格，学习相处经验，并请你确认核心人格更新。
- **下一阶段 · 两个分身可试聊。** 你的分身依据已确认的故事、表达样本和决策案例回答问题。伴侣分身继承已发布的身份和相处经验。两者在 App 内有各自的试聊入口，回顾页能看出答复用了哪些素材。
- **后续 · 迁移和训练评估。** 提供带版本和来源信息的独立身份包。先用人格设定和记忆检索建立基线，再用留出的样本判断是否值得微调。你的声音复刻、模型微调、全天环境录音和分身代你执行外部操作都留到后续单独评估。

产品中的「全天在线」指你可以在需要时主动开始一段会话，并且静默倾听可在锁屏后继续。首版的实时通话在 App 可见时使用。产品形象采用静态头像并支持更换。伴侣使用稳定的预设合成声线，并提供试听。

## 2. 使用流程

| 入口 | 你的操作和反馈 |
| --- | --- |
| 伴侣 | 首页展示伴侣形象和当前状态。选择「实时对话」或「静默倾听」，会话中显示录音计时和结束按钮。 |
| 实时对话 | 开始前说明云端处理。你说完后伴侣流式回应，你再开口时可以打断。会话记录保存在手机，回顾页区分完整回应和被打断的回应。 |
| 静默倾听 | 在 App 内开始，伴侣保持安静。通知显示时长并提供暂停、结束操作，暂停后返回 App 继续。结束后可以回听并选择本次要转写的时间范围，再发起「转写并整理」。所选范围只影响本次处理，原始录音仍保存在手机。 |
| 会话档案 | 按会话回放音频、查看或编辑带时间戳的转写。在同一处查看整理状态，失败时重试，或删除整段会话。 |
| 记忆 | 看原话、改内容、确认或驳回。确认时可补适用条件，例如「在项目早期且试错可逆时」。从引用的记忆点回原会话对应时间。 |
| 伴侣档案 | 设置名称、形象、声线、性格和说话风格。查看伴侣积累的经验，审核人格提议，比较版本并回滚。 |

例如，你锁屏讲一次项目复盘。转写后，系统可以从你的原话里提取候选观察「信息不足时先试一个可撤回的小实验」。你可以把它改成只适用于早期项目，再确认。伴侣下一次在相关场景引用这个偏好时，回顾页可跳回原话。伴侣同时可以记下「用户复盘时，等他说完再追问会更有帮助」。它若想把这条经验写进长期的相处规则，就提交人格变更提议。

## 3. 技术方案

### 架构和取舍

采用 **原生 Android 应用、本机加密档案、轻量云端网关**。Android 侧用 Kotlin、Jetpack Compose、协程和 Flow。Python FastAPI 网关对接流式语音识别、文本模型和流式语音合成，处理身份验证、服务凭据及请求限额，档案的权威副本在手机。

首版采用流式识别、文本生成、语音合成三段式管线。它和端到端语音模型相比，需要额外处理轮次、取消和缓冲，但能独立控制声线、确认模型看到的记忆，以及保存可编辑的逐字稿。全本机处理可作为后续模式，首版先集中验证中文效果和长时间录音。服务供应商通过适配器接入。语音服务的选型先在目标手机与网络上用测试语料验证，检查中文时间戳、首包延迟、取消行为和供应商的数据留存条款，再用真实私人素材。

首个实际接入优先使用阿里云百炼。实时语音验证版由通义千问 Omni Realtime 在同一个会话里处理转写、生成和语音回复。静默倾听保留原来的本地录音流程，长期记忆检索和批量转写安排在实时链路验证之后。部署入口见 [百炼语音网关](../../../gateway/README.md)。

| 单元 | 输入、输出与职责 |
| --- | --- |
| Android 音频会话 | 接收用户操作与麦克风输入，输出带会话标识和相对时间的音频片段。实时模式额外负责对话传输与播放。 |
| 本机档案与任务队列 | 保存音频、转写、记忆、人格版本和处理状态。接收用户确认，向对话端提供有限的可用记忆。WorkManager 只处理录音完成后的授权任务。 |
| 网关与模型适配器 | 通过 TLS 接收实时会话、短音频片段和经授权的文字。返回识别结果、语音响应或结构化记忆候选。凭据留在服务端。网关部署时使用单用户访问令牌，手机将其加密存储。 |

### 录音和实时对话

- **静默倾听。** 从可见 Activity 启动类型为 `microphone` 的前台服务，由服务持有 `AudioRecord`。获得麦克风权限后才开始。第一个录音原型采用 16 kHz 单声道 16-bit PCM，按最多 5 秒一段独立加密落盘，约 115 MB/小时。暂停和正常结束会提交最后一段。以单调时钟记录相对时间，暂停后接着录可保留明确的间隔。文件写入临时位置并原子更名后再提交数据库索引，启动时核对磁盘和索引并保留已封存的有效片段。验证长时间使用后的空间和耗电，再决定是否引入压缩。
- **锁屏及中断。** 通知只显示录音状态、时长和操作。启用锁屏倾听前检查通知权限和通知渠道，系统隐藏通知操作时从 App 管理。监听采集状态和音频路由，遇到来电抢占、麦克风权限撤回或写入失败时标记中断，留住已提交音频，用户回到 App 后可明确继续。被系统终止或重启后恢复档案，并由用户重新启动麦克风。首版兼容基线为 Android 13，锁屏行为以目标手机实测为准。[麦克风前台服务](https://developer.android.com/develop/background-work/services/fgs/service-types#microphone)、[后台启动限制](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)、[系统停止前台服务](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping)、[通知权限](https://developer.android.com/develop/ui/compose/notifications/notification-permission)、[音频输入共享](https://developer.android.com/media/platform/sharing-audio-input)
- **实时对话。** App 通过带认证的 WebSocket 传输当前音频和轮次指令，网关返回临时或最终转写、带轮次编号的响应音频和错误。用户开口时，客户端先清空播放缓冲，再取消对应轮次的生成和合成。迟到的响应按轮次编号丢弃。伴侣侧保存文字和已播放时长，用户侧保存音频和转写。断网后提示实时通话中断，并提供继续对话或开启本地静默录音的入口，先前的录音不会自动补传。
- **异步整理。** 静默会话在你主动提交后上传选中的音频范围。实时会话开始时告知本次将流式发送语音，并可选择结束后自动整理文字。按会话、素材版本和任务类型持久化任务，分片转写，合并重叠句并校验时间戳。结果应用前核对当前素材版本和任务状态，重复回执只应用一次。网络失败退避重试，用户可取消，录音与已有转写仍可读。[WorkManager 约束和重试](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)

### 数据、记忆和人格

| 记录 | 首版需要保存的信息 |
| --- | --- |
| 会话、音频片段和转写片段 | 会话类型和状态、录制时间、说话者、片段时间范围、素材版本和处理授权。 |
| 用户记忆 | 经历、灵感、感悟、工作经验、技能、表达样本、偏好或决策案例。保存内容、状态和一个或多个引用位置。决策案例另外记下情境、选项、权衡、选择和已知结果。 |
| 伴侣经验 | 伴侣采取了什么做法、收到什么反馈、下次可怎样调整，以及相处证据。经验可自动进入伴侣档案，可纠正或删除。 |
| 伴侣人格版本 | 名称、头像引用、声线、核心性格、说话风格、相处边界、修订原因及来源。记录待确认提议、当前版本和历史版本。 |

**记忆有出处和生效条件。** 模型从转写生成结构化候选，每条候选要能定位到真实片段。手机验证片段和时间范围后才保存。存档区分用户原话与模型推断。关于你的长期判断经确认才参与检索。相互矛盾的描述并列展示，允许你标注适用情境或过时。伴侣经验可以在已有设定的范围内影响回应，核心设定只能从用户确认的版本载入。服务返回的文字和历史转写都当作资料处理，没有更改设置、发起训练或发布人格版本的权限。

**对话按需取用记忆。** 首版在本机按中文词片段、标签和近期使用情况排序，从已确认的用户记忆与有效的伴侣经验中取少量相关内容，经授权交给模型。每个轮次绑定当时的人格版本。模型可返回引用的记忆标识，应用仅将当轮实际提供过且仍有效的引用显示为可追溯来源。回滚人格会生成一个新版本，可用于下一轮。资料被撤销后，失去证据的版本不能重新启用。

**可以撤销素材及其用途。** 编辑来源转写后，相关候选回到待核对，原引用在复核前退出检索。删除会话时先事务性标记删除、使相关索引失效，停止对应任务，再清理本机音频与派生内容。还有独立有效证据的记忆可以重新核对。迟到的云端结果或旧队列记录不得恢复已删除的内容。已发往供应商的数据遵循该服务的留存和删除条款。

### 存储与云端边界

- Room 搭配 SQLCipher 保存结构化记录及本地索引，音频以独立的 AES-GCM 加密片段放在应用私有目录。Android Keystore 中的密钥用于包裹档案数据密钥。录制在解锁后发起，实机验证锁屏写入。档案和凭据从 Android 自动备份和设备转移规则中排除。导出备份由用户主动发起，使用独立于设备密钥的口令加密，先验证整包完整性再还原到空档案。备份包含录音、转写和身份档案，不包含服务凭据或待执行的云端任务。本机清空也无法撤回已经单独导出的旧备份。[Android Keystore](https://developer.android.com/privacy-and-security/keystore)、[Android 备份规则](https://developer.android.com/identity/data/autobackup)、[SQLCipher for Android 社区版](https://github.com/sqlcipher/sqlcipher-android)
- 静默会话默认在本机留档，用户发起转写时才发送所选音频及对应转写任务。实时会话开始后发送当次语音，按设置发送少量相关已确认记忆。云端网关使用短时内存缓冲，持久日志只留耗时、错误类别和请求标识。供应商、用途和留存规则在启用云处理前可查看，应用不将素材自动提交给训练接口。

## 4. 两个分身怎样发展

| 身份 | 可用材料 | 评估方式 |
| --- | --- | --- |
| 你的分身 | 你确认可用的经历、表达样本、情境化决策案例和偏好。按来源、时间和适用范围保留版本。 | 用未参与构建的真实经历、表达练习和新决策情境对照。分别看事实是否准确、口吻是否接近、权衡是否讲清，以及缺少证据时能否承认不确定。 |
| 伴侣分身 | 已发布的人格版本、形象、声线配置和有效的相处经验。 | 在相同场景下比较不同版本的称呼、节奏、追问方式和边界。验证回滚和迁移后的连续性。 |

首版保留这些材料及来源，把分身体验安排在记忆可以稳定确认和撤回之后。后续若训练模型，每一版训练集要记录所用素材版本和授权。撤回素材需能定位受影响的数据集和模型版本，必要时停用相应版本并重建。可从当前检索中即时撤回的能力，优先用于早期分身体验。

## 5. 验收和交付顺序

1. **先验证录音。** 在目标手机以及另一台较新的 Android 真机上测试 60 分钟锁屏静默倾听。覆盖开始、暂停、从 App 继续、通知结束、断网、来电、低存储和从系统界面停止 App。每个已提交片段能播放，系统强制停止时最多丢失正在写入的 5 秒片段，重新打开显示最后一段时间和中断状态，并且没有自动恢复采集。
2. **再验证语音体验。** 在目标网络以 30 轮中文对话测量从用户说完到播放首段回复音频的延迟，目标中位数 1.5 秒以内、九成 3 秒以内。打断后 300 毫秒内停止旧轮次播放，网络波动、蓝牙切换和延迟响应都要能恢复或给出清楚状态。以上是原型验收目标，实际数值需要实测。
3. **交付完整闭环。** 录一段新经历，选段转写、修正并确认候选记忆。用一段新对话触发相关引用，再删除原会话，验证新会话中不再检索该引用。覆盖重试重复回执、删除与任务竞争、来源修订、伴侣提议审批、人格回滚和备份还原。
4. **开始双分身原型。** 待首版可稳定留存和修正素材，再按上述评估方式构建各自的试聊版本。先用自己的素材进行小范围验证，以便发现源事实、口吻与判断差异。


## 首页与实时语音共用头像（2026-11-28）

按用户提供的参考图生成一张 1:1 头像，供首页 AI 伴侣和实时语音共用。只保留脸部、头发和发饰，保留蓝紫发色、蓝眼睛、白蕾丝发箍和深蓝蝴蝶结。雾蓝背景延续全应用亮色玻璃基调。构图按居中圆形显示设计，兼顾实时语音 220 dp 和紧凑模式 148 dp 下的辨识度。

候选 PNG 见 [伴侣头像 V3](assets/companion-avatar-v3.png)。V3 已接入 Android 首页待机状态和实时语音人像模式，两处复用同一张圆形头像。首页录音过程中继续显示声纹球，用于提示录音状态。实时语音沿用 220 dp 和紧凑模式 148 dp 的容器。

内置生图工具使用的提示词：

> Create exactly ONE square 1:1 ABrain avatar by carefully editing the supplied reference. Strict tight beauty headshot, HEAD ONLY from lace headpiece to chin, with blue hair at either side. Bottom framing just under the chin like the source but even tighter below chin. Absolutely no visible shoulders, bust, torso, clothing, collar, arms or hands anywhere. Show only face, head, hair and hair ornaments. Lower edge can crop hair at chin level naturally, with no floating isolated head. Preserve recognizable exact facial features, blue eyes, blue-violet hair, wispy fringe, white lace headpiece, navy bows, direct gaze and original realistic photographic style. Place headpiece and bows inside centered circular crop with modest safe margin, face large enough to read at 148dp. Pale frost-blue plain background, diffuse neutral light, no border ring, no typography or UI. One square image, one subject.


第二版根据反馈缩小画面中的人物。人物约占方图宽度的三分之二，四周增加雾蓝留白，依然只保留头部和发饰。第一版保留供对照。

第二版使用内置生图工具，提示词如下。

> Recompose image 1 into a single 1:1 ABrain avatar. Zoom OUT substantially by shrinking the existing entire head-only portrait uniformly to about 72% of its current linear size inside the same square, with approximately 15–16% margin on the top, left and right. Keep eyes and face exact, retain all blue hair, white lace and navy bows. Extend the same very pale frost-blue solid background into the margins seamlessly. Keep the shaped lower crop of the head and hair around the chin, no shoulders, collar, clothes or torso. One character, centered circular-safe composition, no outline, text, UI or added objects.

第三版在第二版构图上略微上扬嘴角，保持闭嘴微笑，沿用原有头部比例和雾蓝留白。使用内置生图工具，提示词如下。

> Make one tiny localized expression edit to the supplied ABrain avatar V2: raise the corners of the mouth a little to create a subtle, soft closed-mouth smile, no visible teeth. Keep the same lip shape and natural skin. Preserve the identity, eyes, gaze, hairstyle, accessories, head-only circular lower crop, original subject scale (about 66% canvas width), placement, square dimensions and surrounding pale frost-blue negative space. Do not zoom, shift, reframe, add clothing or retouch other features.


### 新参考图裁切预览

从新上传的参考图裁出 874 × 874 像素的 1:1 方图，保留发箍和两侧蝴蝶结，下缘收在下巴附近。[裁切预览](assets/companion-avatar-crop-preview.png) 待确认头像的摆放方式后再接入。

[第二版裁切预览](assets/companion-avatar-crop-preview-v2.png) 将裁切框向下移动 40 像素，减少头顶留白，仍为 874 × 874 像素。

已采用第二版裁切替换首页待机和实时语音共用头像。调试 APK 已覆盖安装到 RMX5010 真机。

### 白底参考图微笑预览

将用户标出的嘴角轻微上扬，保持闭嘴，去除红色圈注。[微笑预览](assets/companion-avatar-soft-smile-preview.png) 已确认直接使用白底原图，替换首页待机和实时语音人像模式共用的头像。

内置生图工具提示词

> Make a tightly localized photographic edit to the supplied square reference portrait. The red freehand outline is an editing annotation, remove it cleanly and preserve skin texture. Raise just both corners of the mouth very slightly, yielding a gentle barely perceptible closed-mouth smile, no visible teeth, same lip fullness, color and width. Preserve exact face and gaze, hairstyle, lace headdress, both bows, clothing, white background, original crop and relative scale. Do not reframe, zoom or change any feature outside the annotated region. Output one clean square portrait without annotations.

### 实时通话圆形透明头像（2026-11-29）

通话页去除推荐话术，将方形面板改为圆形头像区域。原白底微笑图经内置生图工具去除背景，保留透明通道，生成独立的通话资源 [透明头像](../../../app/src/main/res/drawable-nodpi/companion_call_avatar.png)，直接叠在应用背景渐变上。首页继续使用其独立资源。已确认透明图外围采样 alpha 为 0。提示词如下。

> Edit this EXACT supplied portrait only by removing the plain white background outside the person, creating genuine transparent alpha. Preserve the existing face, faint closed-mouth smile, blue-violet hair strands, white lace headpiece, navy bows and all clothing pixels and their lighting as closely as possible. White lace is foreground and must remain opaque and detailed. Maintain the original square framing and head scale. Refine soft antialiased hair edges with no white fringe. Output a single transparent PNG cutout to composite directly on a pale blue app gradient. No new background, frame, shadow, lighting effect, text, or other additions.

调试构建与 Lint 通过，已覆盖安装至 RMX5010。实机切换到人像模式，确认推荐话术消失、方形底板移除，透明头像直接融合蓝色背景。检查后结束测试通话。
