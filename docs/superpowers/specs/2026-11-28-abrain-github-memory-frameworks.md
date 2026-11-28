# ABrain GitHub 记忆框架调研

## 已确认的边界

- 安卓手机是 ABrain 唯一的持久存储，保存对话实录、文档原件、提炼产物、版本和检索索引。
- 用户没有自己的云端服务器。可以调用阿里云百炼的模型服务，包括回复、提炼、嵌入和重排序。
- 两层文档和「提炼维度」「提炼提示词」「产物类型」由 ABrain 管理。框架需要适应用户确认、来源追溯和双分身隔离。[分身记忆设计](2026-11-28-abrain-memory-layers-design.md)

## GitHub 候选

| 候选 | 运行方式与相关能力 | 对 ABrain 的适用性 |
| --- | --- | --- |
| **JetBrains Koog** | Kotlin Agent 框架，支持 Android。长期记忆模块提供检索、上下文注入和可选写入，可实现自己的存储接口。官方示例的内存存储用于测试。 | 本次调研中最贴近安卓的完整框架。可先试只读检索，把现有 SQLCipher 作为存储。产物的更新操作、出处、版本和百炼实时接入仍由 ABrain 实现。长期记忆模块的具体版本、Android 依赖和兼容性待实测。[GitHub](https://github.com/JetBrains/koog) · [长期记忆](https://docs.koog.ai/features/long-term-memory/) |
| **sqlite-vec** | SQLite 向量扩展，有 Android 发布包。可以给 SQLite 增加向量查询，项目处于 1.0 之前。 | 与现有 SQLCipher 一库保存的方向最接近。先验证 ARM64 扩展装载、删除和迁移。首轮可先做 Kotlin 精确向量计算，把它作为实测后可替换的组件。[GitHub](https://github.com/asg017/sqlite-vec) · [发布包](https://github.com/asg017/sqlite-vec/releases) |
| **AndroidX AppSearch LocalStorage** | 原生安卓设备内全文索引，提供嵌入搜索相关接口。是否可用由所选版本和后端特性检查决定。 | 适合作为检索对照。它在 App 私有空间建立独立索引，不能假设沿用 SQLCipher 的加密。采用前验证索引内容、落盘保护和删除同步。[GitHub](https://github.com/androidx/androidx/tree/androidx-main/appsearch) · [LocalStorage](https://developer.android.com/reference/androidx/appsearch/localstorage/LocalStorage) · [功能检查](https://developer.android.com/reference/androidx/appsearch/app/Features) |
| **ObjectBox Java/Kotlin** | 安卓嵌入式数据库，支持设备内向量近邻搜索。Java 仓库许可与数据库其他组件许可需要分别查看。 | 适合作为向量规模变大后的备选。会引入独立存储，需核对授权、静态数据保护及与原文版本同步的成本。[GitHub](https://github.com/objectbox/objectbox-java) · [端侧向量搜索](https://docs.objectbox.io/on-device-vector-search) |
| **Basic Memory** | 本地版以 Markdown 管理知识，通过 Python 和 MCP 提供搜索，支持全文加向量及增量索引。仓库说明本地版没有其云版的移动端访问方式。 | 最贴近 ABrain 的文档组织思路。借鉴 Markdown 标题切分、增量索引和出处展示，原生 APK 不依赖它的 Python 运行环境。[GitHub](https://github.com/basicmachines-co/basic-memory) · [本地模式](https://docs.basicmemory.com/start-here/quickstart-local) · [混合检索](https://docs.basicmemory.com/concepts/semantic-search) |
| **Mem0** | Python 或 TypeScript 库，也有自托管服务。核心能力包括记忆提取、更新和搜索。 | 可借鉴记忆提取和召回。官方开源接入路径未提供适合当前架构的原生 Android 持久化模块，引入自托管服务会增加用户没有的基础设施。[GitHub](https://github.com/mem0ai/mem0) · [开源架构](https://docs.mem0.ai/open-source/overview) |
| **Graphiti / Letta** | Graphiti 管理时序关系、事实有效期和原始出处，依赖其运行时及图存储。Letta 的本地 CLI 或自托管服务负责 Agent 状态和归档记忆。 | 借鉴发生时间、失效时间和引用管理。当前未找到可直接嵌入 ABrain APK 的接入方式。[Graphiti](https://github.com/getzep/graphiti) · [Letta](https://github.com/letta-ai/letta) · [Letta 运行方式](https://docs.letta.com/self-hosting) |

## 建议组合

现有 **Room 和 SQLCipher** 继续保存所有档案。首轮在手机用 **Kotlin 和 SQLite 全文检索做原型**，再接百炼的 **text-embedding-v4** 和按需 **qwen3-rerank**。向量和索引始终在手机保存。先用本机数据验证关键词、语义、版本隔离和出处，再依据真机的延迟、内存和 APK 体积判断是否引入 sqlite-vec。若以后需要多个 Agent 复用提炼与检索流程，再评估 Koog 的只读检索适配层。[百炼嵌入 API](https://www.alibabacloud.com/help/en/model-studio/text-embedding-synchronous-api) · [百炼重排序 API](https://docs.modelstudio.console.alibabacloud.com/en/model-studio/text-rerank-api)

## 百炼直连与实际留存

当前原型依赖自建 FastAPI 网关。手机独立运行时需要更换模型接入方式。建议先用在可信环境签发的临时 API Key 做 Android 直连验证。百炼临时 Key 最长有效 30 分钟，并继承签发 Key 的权限。应逐个验证目标工作空间上的实时语音、文本、嵌入及重排接口。手动签发适合原型验证。无人值守的续签及重连仍需解决，长期 Key 不写入 APK。[百炼临时 API Key](https://www.alibabacloud.com/help/en/model-studio/application-obtain-temporary-authentication-token) · [实时 WebSocket 鉴权](https://help.aliyun.com/zh/model-studio/omni-realtime-websocket-access)

云推理需要发送获准的请求文字、音频或候选片段。手机是唯一的项目档案存储位置，云服务商仍可能按照条款留存请求。百炼国际站公布的标准政策允许留存模型输入和输出，符合条件的企业、地域、工作空间及模型才适用零数据留存选项。涉及私人原文前应核对账户和接口。严格要求模型服务也无持久留存时，未确认满足条件的资料只留本机。[百炼数据留存政策](https://www.alibabacloud.com/help/en/model-studio/data-retention-policy)

## 验证状态

本次查看的是开源仓库及官方文档。未在项目中安装框架、部署服务或修改代码。需要真机验证的重点是 SQLCipher 扩展兼容性、中文检索命中率、模型鉴权和云端留存范围。
