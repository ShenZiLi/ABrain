# ABrain 阿里云百炼语音网关

当前 Android App 在「设置」中配置百炼业务空间后直连百炼。本文档供需要运行独立网关的客户端使用。网关的实时语音模型是 `qwen3.8-omni-flash-realtime`，默认声线为 Tina。

## 启动

在 Python 3.11 或以上版本中安装依赖。

```powershell
python -m venv .venv
.venv\Scripts\python.exe -m pip install -r gateway/requirements.txt
```

启动前在部署环境中配置下表变量。访问网关的客户端使用你创建的独立网关令牌。

| 环境变量 | 用途 |
| --- | --- |
| `DASHSCOPE_API_KEY` | 拥有工作空间和目标模型访问权限的百炼 API Key。只放在网关环境中。 |
| `DASHSCOPE_WORKSPACE_ID` | 目标百炼工作空间的 ID。 |
| `DASHSCOPE_REGION` | 默认 `cn-beijing`。使用新加坡工作空间时设为 `ap-southeast-1`。 |
| `ABRAIN_GATEWAY_TOKEN` | 32 至 128 个字母、数字、下划线或连字符。用 `python -c "import secrets; print(secrets.token_urlsafe(32))"` 生成独立随机值。 |
| `DASHSCOPE_VOICE` | 默认 `Tina`。 |
| `DASHSCOPE_MEMORY_MODEL` | 可选。记忆提炼与规则草稿使用的百炼文本模型，默认 `qwen3.8-flash`，需要支持非思考模式 JSON 输出。 |

```powershell
.venv\Scripts\python.exe -m uvicorn gateway.bailian:from_environment --factory --host 127.0.0.1 --port 8000 --ws websockets --ws-max-size 8192 --no-access-log
```

对外部署时，在网关前配置 HTTPS 及 WebSocket 升级。客户端通过 `wss://你的网关域名/v1/voice` 和独立令牌连接。以单进程运行时，同一时间允许一段会话，每段会话最长 20 分钟。网关仅转发音频和文字。

## 测试

```powershell
.venv\Scripts\python.exe -m pip install -r gateway/requirements-dev.txt
.venv\Scripts\python.exe -m unittest gateway.test_bailian gateway.test_memory -v
```

测试用模拟上游验证握手、两个语音轮次、打断、丢弃迟到音频和凭据校验。真实模型验收需要有权限的百炼工作空间，并使用指向本服务的网关客户端。

## 配置分身记忆

1. 进入 App 的「分身记忆」。导入 UTF-8 Markdown 或文本并填写资料日期，或勾选以会话开始日归档的实时语音转写。第一层保留原文。
2. 切到「提炼」，选「我的分身」或「伴侣分身」，主动新增自定义维度。分别给第二层与第三层选择整篇或逐日更新。提炼要求可手写，也可输入自己的意图，由百炼起草供你编辑。
3. 选原始材料，生成两层草稿。任何一层选了逐日更新时，一批材料使用同一天。确认后生成新版本，同日重提炼更新该日期下的文档。整篇更新保留上一个完整版本。
4. 到「分层文档」查看新旧版本、对应原文并导出 Markdown。音频和文本长期保存在本机。生成规则草稿只发送你输入的配置意图，提炼素材需要另行确认。

当前 App 通过百炼文本 API 直连。独立网关仍提供 `/v1/memory/extract` 和 `/v1/memory/criteria` 两个入口供网关客户端调用。[百炼文本 API](https://www.alibabacloud.com/help/en/model-studio/qwen-api-via-openai-chat-completions)

[百炼 WebSocket 接入](https://www.alibabacloud.com/help/en/model-studio/omni-realtime-websocket-access) · [客户端事件](https://www.alibabacloud.com/help/en/model-studio/client-events) · [服务端事件](https://www.alibabacloud.com/help/en/model-studio/server-events)
