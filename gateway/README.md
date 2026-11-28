# ABrain 阿里云百炼语音网关

Android 的「实时语音」通过独立网关接入 `qwen3.8-omni-flash-realtime`。百炼在同一会话中识别你的语音、生成多轮回答，以及输出语音和文字。默认声线是 Tina，使用百炼支持的声线可以在网关环境变量中替换。静默倾听仍然在设备上录音。

## 启动

在 Python 3.11 或以上版本中安装依赖。

```powershell
python -m venv .venv
.venv\Scripts\python.exe -m pip install -r gateway/requirements.txt
```

启动前在部署环境中配置下表变量。手机填写的是你创建的独立网关令牌。

| 环境变量 | 用途 |
| --- | --- |
| `DASHSCOPE_API_KEY` | 拥有工作空间和目标模型访问权限的百炼 API Key。只放在网关环境中。 |
| `DASHSCOPE_WORKSPACE_ID` | 目标百炼工作空间的 ID。 |
| `DASHSCOPE_REGION` | 默认 `cn-beijing`。使用新加坡工作空间时设为 `ap-southeast-1`。 |
| `ABRAIN_GATEWAY_TOKEN` | 32 至 128 个字母、数字、下划线或连字符。用 `python -c "import secrets; print(secrets.token_urlsafe(32))"` 生成独立随机值。 |
| `DASHSCOPE_VOICE` | 默认 `Tina`。 |
| `DASHSCOPE_MEMORY_MODEL` | 可选。记忆提炼与规则草稿使用的百炼文本模型，默认 `qwen-plus`，需要支持非思考模式 JSON 输出。 |

```powershell
.venv\Scripts\python.exe -m uvicorn gateway.bailian:from_environment --factory --host 127.0.0.1 --port 8000 --ws websockets --ws-max-size 8192 --no-access-log
```

部署到手机可访问的环境时，在网关前配置 HTTPS 及 WebSocket 升级，把 `wss://你的网关域名/v1/voice` 和独立网关令牌填到 App。以单进程运行网关时，同一时间允许一段会话，每段会话最长 20 分钟。网关转发音频和文字，不在服务端建立会话档案。启用真实百炼前，请核对你的工作空间和服务条款。

本机模拟器的调试 APK 可使用 `ws://10.0.2.2:8000/v1/voice`。模拟器访问宿主网关的这个地址是唯一的调试明文例外。真机使用 WSS。

## 测试

```powershell
.venv\Scripts\python.exe -m pip install -r gateway/requirements-dev.txt
.venv\Scripts\python.exe -m unittest gateway.test_bailian gateway.test_memory -v
```

测试用模拟上游验证握手、两个语音轮次、打断、丢弃迟到音频和凭据校验。真实模型验收需要有权限的百炼工作空间。配置后在 App 开始会话，连续问两个相关问题，打断一次，结束后从「录音档案」回听自己的语音、查看双方转写。

## 配置分身记忆

1. 进入 App 的「分身记忆」。导入 UTF-8 Markdown 或文本并填写资料日期，或勾选以会话开始日归档的实时语音转写。第一层保留原文。
2. 切到「提炼」，选「我的分身」或「伴侣分身」，主动新增自定义维度。分别给第二层与第三层选择整篇或逐日更新。提炼要求可手写，也可输入自己的意图，由百炼起草供你编辑。
3. 选原始材料，生成两层草稿。任何一层选了逐日更新时，一批材料使用同一天。确认后生成新版本，同日重提炼更新该日期下的文档。整篇更新保留上一个完整版本。
4. 到「分层文档」查看新旧版本、对应原文并导出 Markdown。音频和文本长期保存在本机。生成规则草稿只发送你输入的配置意图，提炼素材需要另行确认。

百炼文本提炼走同一网关的 `/v1/memory/extract`，规则草稿走 `/v1/memory/criteria`。升级 App 时也需更新网关代码。[百炼文本 API](https://www.alibabacloud.com/help/en/model-studio/qwen-api-via-openai-chat-completions)

[百炼 WebSocket 接入](https://www.alibabacloud.com/help/en/model-studio/omni-realtime-websocket-access) · [客户端事件](https://www.alibabacloud.com/help/en/model-studio/client-events) · [服务端事件](https://www.alibabacloud.com/help/en/model-studio/server-events)
