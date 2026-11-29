# 倾听独立页面与实时字幕

2026-11-29 已确认。首页进入独立全屏倾听页，顶部收起，上方透明圆形头像和计时，中部实时字幕，底部暂停或继续与结束。返回首页和锁屏后录音、识别都继续。聊天保留当前人像与字幕切换方式。

字幕采用百炼 qwen3-asr-flash-realtime，只做识别，同一份 16kHz PCM 同时用于本机录音和识别。使用独立有界网络队列，失败继续录音并标记字幕缺失，网络错误退避重连，鉴权错误手动重试。暂停、结束先收齐尾句，最多等 5 秒，超时保存未确认文本。

最终句写入本机加密数据库，以会话、连接代次和识别条目标识去重，保存近似音频偏移。结束确认后在原页展示保存结果，提供查看原文和返回首页。倾听原文进入记忆的对话分类并标为「倾听记录」，支持现有提炼和删除，音频在录音档案管理。

实现涉及录音服务、独立倾听界面、识别客户端、字幕数据表与迁移、原文和档案入口。沿用现有采集与加密录音，不改变聊天的采集链路。验证暂停继续、结束尾句、通知返回、后台锁屏、识别失败、升级和归档。每次修改完成后构建安装 RMX5010。

协议参考 https://help.aliyun.com/zh/model-studio/qwen-asr-realtime-client-events 与 https://help.aliyun.com/zh/model-studio/qwen-asr-realtime-server-events。
## 实机反馈与模型比较

用户已确认倾听功能正常。2026-11-29 比较 qwen-audio-3.1-asr-flash-message 与当前 qwen3-asr-flash-realtime，暂未确认更换模型。

Message 面向语音消息和输入法，默认返回最终句，可开启 intermediate_result_enabled 中间结果，支持热词、业务上下文及可选的原生润色。润色会整理语气词、重复和自我纠正，ABrain 原文记录若采用该模型，应默认关闭润色。使用 /api-ws/v1/inference 和二进制音频帧，现有 /realtime 的 JSON Base64 客户端需适配新协议。

Realtime 当前已接入，提供中间与最终结果，支持 VAD 和手动断句，未提供转写文本的句级与逐字时间戳。对现有持续倾听字幕，可继续作为已验证基线。若需要 Message 的热词、上下文或文本处理能力，应使用相同录音对比再确定切换，官方资料不足以断言两个模型谁准确率或延迟更优。

北京区原价，Message 输入每百万 Token 6 元、输出每百万 Token 4.5 元；Realtime 每秒 0.00033 元，即每小时提交音频约 1.188 元。两者计费单位不同，实际费用应按音频时长与接口返回 usage 比较。

来源
- https://help.aliyun.com/zh/model-studio/qwen-audio-3-1-asr-flash-message
- https://help.aliyun.com/zh/model-studio/qwen3-asr-flash-realtime
- https://help.aliyun.com/zh/model-studio/qwen-asr-message-client-events
- https://help.aliyun.com/zh/model-studio/real-time-speech-recognition-user-guide