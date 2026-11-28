# ABrain 底部导航与百炼实时语音设置

## 已确认

- 底部提供「首页」「分身记忆」「设置」。大模型服务配置放在设置页。
- 勾选阿里云百炼后，从实时语音模型下拉菜单选择模型。首次打开时不预选模型。应用使用选定的模型 ID 构造北京通用 WebSocket 地址，API Key 是唯一需要手动输入的连接参数。
- 启用百炼时，每次点击「保存设置」都发起一次 WebSocket 测试。服务返回 `session.created` 后发送与实时通话相同的会话配置，收到 `session.updated` 后关闭连接并加密保存。测试不启用麦克风，不发送音频。测试失败或超时会提示原因，并保留上次保存的设置。停用百炼时直接保存。
- 首页「实时语音」直接启动语音会话。缺少配置时引导到设置。会话界面显示连接、通话和错误状态。
- 语音由手机直连百炼。配置通过 Android Keystore 加密保存在手机，调试安装可通过本机的 Windows 用户加密缓存预填，凭据不参与打包或提交。

## 选择模型

下拉菜单提供 `qwen3.5-omni-flash-realtime` 和 `qwen3.5-omni-plus-realtime`，推荐个人自测先试 Flash。两个模型都已通过北京通用地址的会话握手，Flash 也已获得合成问候的音频返回。`qwen3.8-omni-flash-realtime` 需要业务空间专属域名，是否扩展 Workspace ID 配置留待后续确认。[百炼实时接口](https://help.aliyun.com/zh/model-studio/omni-realtime-websocket-access)

## 验证

调试版已安装在 GT7 Pro，已核对底部设置入口、凭据已预置、模型仍待选择。模拟器手动选择 Flash 后显示「连接测试通过，设置已保存在本机」。真机的实时语音通话待选定模型后验证。

同一手机覆盖安装会保留加密设置。首次安装或清空数据后，可在当前 Windows 账户运行 `python scripts/install_wireless_debug.py --device <无线地址:调试端口>`，用本机 DPAPI 缓存预填。已有设置优先，安装脚本不覆盖用户手动保存的 Key。
