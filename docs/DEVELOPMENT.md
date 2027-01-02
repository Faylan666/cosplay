# 开发指南

[返回首页](../README.md) · [更新日志](../CHANGELOG.md)

## 目录结构

两个应用均使用 Java 实现，使用仓库内的脚本构建，无需 Gradle。构建后，APK 默认生成在仓库根目录。

```
cos/
├── AndroidManifest.xml
├── res/                          # 图标 + 主题
│   ├── mipmap-*/ic_launcher.png
│   └── values/{strings,styles}.xml
└── src/com/cos/chat/MainActivity.java     # 单人聊天界面与存档逻辑

coss/
├── AndroidManifest.xml
├── res/
└── src/com/coss/group/MainActivity.java   # 群聊界面与存档逻辑

common/src/com/cos/common/         # API、存档备份、角色卡、日记与文本处理
build.sh                          # 构建脚本
```

## 构建

安装 JDK、Python 3、Android SDK Platform 34 和 Build Tools 34.0.0。将
`ANDROID_HOME` 指向 SDK 根目录，然后在仓库根目录运行。

```bash
export ANDROID_HOME=/path/to/android-sdk
bash build.sh cos
bash build.sh coss
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify cos.apk
"$ANDROID_HOME/build-tools/34.0.0/apksigner" verify coss.apk
```

可用 `OUT` 指定 APK 路径。使用独立工具时，可通过 `ANDROID_JAR`
和 `D8_JAR` 指定相应文件，并将 `aapt`、`zipalign`、`apksigner` 加入
`PATH`。

## 本地测试

先构建两款应用。测试使用 JDK 21 和本地依赖，模拟请求仅连接本机的临时 HTTP 服务。

- 设置 `ANDROID_JSON_JAR` 指向 `com.vaadin.external.google:android-json:0.0.20131108.vaadin1` 的 JAR，运行 `bash tests/run.sh jvm` 检查核心逻辑和长文本压力用例。
- 设置 `ROBOLECTRIC_DIR` 指向包含 JUnit 4.13.2、Robolectric 4.14.1 及其依赖 JAR 的目录。其 `sdk/` 子目录需包含 API 23、34、35 的 `android-all-instrumented` i7 JAR。运行 `bash tests/run.sh ui` 执行模拟测试。
- 两项依赖都已配置时，可用 `bash tests/run.sh` 运行全部仓库测试。

## 签名

默认使用本机生成的调试密钥，保存在 `${XDG_CACHE_HOME:-$HOME/.cache}/cos-android`。
可通过 `DEBUG_KEY_DIR` 改变存放目录。需要沿用旧版本的签名时，在本地设置
`KS_FILE`、`KS_ALIAS` 和 `KS_PASS`，使用与已安装版本匹配的密钥。

## 数据存放在哪

短聊天、日记和角色资料保存在本机 SharedPreferences（文件名 `cos` / `coss`）。长聊天迁移后保存在应用私有 SQLite 数据库 `chat.db`。本机恢复副本保存在 `noBackupFilesDir`。聊天外观与隐私选项分别保存在 `chatAppearance` 和 `chatPrivacy`。头像与背景图存放在应用私有目录。

| 键 | 内容 |
|---|---|
| `history_<slotId>` / `log_<archiveId>` | 聊天记录（JSON 数组）或指向 SQLite 记录的 `@chat-v1/` 标识 |
| `timeline_<id>` | 本存档的剧情时间线，最后一个节点是最近保存的世界状态。修改剧情日期或时间时，节点的 `dateFrom` 记录生效时的消息数 |
| `showStoryClock` | 应用内顶部剧情时钟的显示开关，默认开启，不影响时间推算或模型上下文 |
| `diary_<slotId>` / `diary_<archiveId>` | 日记（JSON 数组）。`date` 和 `time` 为本机记录时间，`storyDay` 为可选剧情日期 |
| `diaryAnchor_<id>`（cos）/ `diaryAnchor_<id>_<角色名>`（coss） | 写日记到哪一条消息了 |
| `slots` / `archives` | 存档列表 |
| `cast_<id>` | coss 的群成员 |
| `world_<id>` / `scene_<id>` / `me_name_<id>` / `me_persona_<id>` | 世界观、场景、玩家身份 |
| `apiCiphertext` / `apiEndpoint` / `base` / `model` | API 配置。旧 `key` 在迁移验证成功后移除 |

**修改日记时**，先读取最新存储，修改后再整表写回。切换存档时如果直接写回内存中的旧快照，可能覆盖后台刚生成的日记。

## 自动化与压力测试

在装有 JDK 21、Android SDK、Maven、curl 和 unzip 的环境中，可以按下面的步骤准备依赖。首次准备需要联网。日常回归使用本地依赖和模拟请求，不会消耗模型额度。

```bash
export ROBOLECTRIC_DIR="$PWD/.test-deps"
bash tests/dependencies.sh
export ANDROID_JSON_JAR="$ROBOLECTRIC_DIR/android-json-0.0.20131108.vaadin1.jar"
bash build.sh cos
bash build.sh coss
bash tests/run.sh
COS_STRESS=true bash tests/run.sh ui
```

`LongChatTest` 默认使用 500 条消息，启用压力模式后分别生成 5 万条和 10 万条消息。测试覆盖压缩导出、解析、入库校验、分页加载、后台准备和首次日期及关系读取。输出中的堆占用是进度回调时采样的整个 JVM 已用堆，包含测试框架及未回收对象。准备耗时不含模型请求和网络传输。

GitHub Actions 对推送和拉取请求执行普通回归，保留测试日志和当次构建的 SHA-256 校验文件。CI 使用临时调试签名。覆盖安装时应使用与目标设备上旧包一致的签名。

## 记忆 2.0

- `eventMemory_<id>` 为当前存档的自动召回开关，默认关闭。它不随导入启用。消息的可选字段 `eventNote` 和 `eventOmit` 分别保存校正和停用标记。手动记忆新提取的来源同时保留 `sourceLine` 和 `sourceDigest`。
- `EventMemory` 从已选中的玩家消息建立索引。按参与者 ID、私聊对象和日期时间线区分范围，校验可见性后再提取和处理更正。不处理超过 4,096 个 UTF-16 代码单元的单条原话。事件文本节选至 220 个代码单元左右，最多索引 768 条。聊天原文不受此限制。
- `PagedChat.prepareTurn` 在后台更新索引，复用相同范围下的历史前缀。修改消息、截断和切换存档会清空索引。持久化的是消息及其校正，应用重启后从原文重新生成索引。旧版未记录在场范围的群聊继续按原有可见性规则处理。
- 回归用例见 `EventMemoryTest`、`EventDialogsTest` 和 `LongChatTest`。压力模式同时开启动态回顾和事件记忆。

## 剧情时间与日历

- `StoryDay.Clock` 按原消息下标和可见范围计算日期、钟点和冲突提醒。`moment(end)` 包含在该边界生效的手动校时，`row(index)` 只返回这一行所属日期。时钟只解析玩家开头的场景提示。分页记录按范围复用增量游标，后台结果须通过版本检查。
- `StoryBar` 展示公共时钟，私聊请求另用该角色的可见范围。世界状态对全群共享。切换存档、编辑原文、截断时不能复用旧游标。历史分支仅保留 `dateFrom < end` 的日期及钟点字段。
- `StoryCalendar` 复用 `EventMemory` 的有效事件，跳过过时和停用项。群聊共享日记逐段核对原文摘要值和剧情日期，个人视角匹配作者 ID。真实记录时间只用于原日记日历。
- 回归入口包括 `StoryClockTest`、`StoryDayTest`、`WorldEditorTest` 和 `LongChatTest`。联网模型检查使用虚构聊天，密钥仅运行时输入。

## 关系与剧情时间

- `RoleState` 从最近一次手动校正后回放已选、已回复的互动。`affection` 与 `familiarity` 默认 50，`tension` 默认 0，旧存档有未解决矛盾时默认 25。数值上限为 100。`apologized` 记录同一分歧是否已因道歉缓和。
- `RoleState.profile` 在缺少明确速度或启用 `autoSpeed` 时，读取人设前 2,000 个 UTF-16 代码单元中的关键词。手动设定的速度优先。角色回复的关系提示使用等级描述，界面可隐藏数值。
- `StoryDay.coolingSteps` 复用转场判断。待回复的消息仅在请求中预演情绪回落，确认回复后才纳入回放。按明确的小时、换日、周等相对提示计算，离线时间不参与。
- `GroupRelations` 分开保留个人和公共基准。检查点按角色、基准和知情范围区分。关系修正仅把玩家主动编辑的字段同步给公共基准。
- 回归测试包括 `EmotionTest`、`RelationshipDialogTest`、`RelationshipUpgradeTest` 和 `ChatStoreTest`。日常自动化测试不使用在线密钥。

### 聊天请求与中断恢复（cos 7.7 / coss 6.7）

- 两款应用先选取当前角色可见的记录，再由 ChatTuning 估计输入长度。候选窗口分别为 12、24、96 条，自定义模式按预算选 12～192 条。每条按 ASCII 四个字符约一个 Token、其他 UTF-16 单元约一个 Token 估算，另留消息开销。历史和设定仍有独立字符上限。
- ChatOptions 只调整聊天。ChatFlow 在发送前展示请求体，ChatApi 在传输时单独添加鉴权头。继续生成时附上未完成的 assistant 文本和续写指令，重新生成复用原请求。速度和临时片段不写入存档。
- ChatResponseTest 使用本地 HTTP 服务模拟提前断流、尾段重叠和重新生成。ChatOptionsTest 覆盖 Android 6 和 14 的预算、预览取消、默认值和长文本折叠。

## cos 8.0 / coss 7.0

### 剧情簿、角色视角和历史分支

- `PlotJournal` 按写入顺序保存带版本号的 JSON，存档键为 `plots_<id>`。每次变化有独立 ID、剧情线编号、消息边界、剧情时间和知情范围。上限为 1,024 次变化，序列化长度最多 1,048,576 个 UTF-16 代码单元。解析失败时拒绝带入并保留原数据。
- `PlotSnapshot` 按原消息位置复核正文、署名和可见范围，来源不匹配时排除该条及依赖它的传话。`PlotView` 先筛选边界和知情范围，再计算各条最新进展。转述时只提供本次说法、传话人及状态。禁止沿着来源编号把原始标题和密谈写入接收者的模型上下文。
- `PlotTime` 比较同一种日历下的时刻。场景的开始时刻包含在有效期内，结束时刻不包含。只有当前视角亲历的进展才能触发条件。场景字段叠加在请求副本上，结束后恢复仍有效的上一项或基础字段。`PlotAdvance` 在玩家确认后写入新的手动时间节点。
- `StoryBook.Turn` 为本轮生成按视角筛选的背景、时间和核对提示。提示只加到发送副本。每次最多取 8 项进展。`PlotTrail` 按可见范围和时间线缓存角色原话，和玩家事件分开。分页存档在 `PagedChat.prepareTurn` 中后台预热，编辑来源或切换候选时作废。旧话召回按存档开关 `roleTrail_<id>` 控制，默认关闭，最多选 3 条。
- `PlotDiary` 只读取作者在该批消息截止前知道的内容。原始 ID 和摘要保存在本地 `plotLinks` 中。重写前逐项核对来源，私聊召回还需覆盖每条线的当前可见版本。带此类链接的日记不进入群聊公共召回。日记生成回调按 `DiaryBatch.uid` 查找作者，不能按显示名重新分配。
- `ArchiveBackup` 的 `plots` 字段包含全部视角，单档导入和加密恢复创建副本后默认暂停剧情簿。通过 `plotsOff_<id>` 重新启用。历史分支按 `at < end` 截断，完整副本不截断。直接创建的本地分支继承原档开关。清空聊天和删除存档会清除相应记录与开关。
- [用户指南](STORY-JOURNAL.md)介绍操作入口。回归测试覆盖 `PlotJournalTest`、`PlotTrailTest`、`PlotIntegrationTest`、`DiaryScopeTest`、`ChatSearchTest`、`LongChatTest` 和 `ArchiveSetTest`，详见[验证记录](TESTING-8.0.md)。

## cos 8.1 / coss 7.1

- `PlotReview` 按记录名称、剧情时间、状态与原受众比较独立进展。忽略候选按行号和原话指纹保存，仅在本机生效。`PlotSources` 使用原始偏好设置进行写前检查，保留旧有效期或日记记忆模式。
- `ChatFlow` 与 `TurnDraft` 按存档、消息指纹和请求摘要核对中断片段。普通流式请求最多每 750 毫秒保存一次，后台和错误时另行尝试。仅保存片段和摘要，完整对话请求仅在内存中用于最近回复检查。
- 见[操作指南](REVIEW-8.1.md)与[验证记录](TESTING-8.1.md)。

## cos 8.2 / coss 7.2

- `PersonaGrowth` 在本机配对近期的两段经历，保存消息位置、指纹和方向。生成时只使用能在本次可见记录中重验的证据。角色卡不接收模型写入。分支在截断消息时同步清理后续依据。
- `ModelProtocol` 负责文本请求转换、鉴权和返回事件映射。`ChatApi.Request` 禁止跟随重定向，只在完整结束时提交输出。附加请求头和密钥分别加密，不进入请求预览、应用备份或错误正文。
- 测试可单独运行 `bash tests/run.sh jvm` 或 `bash tests/run.sh ui`。协议测试使用回环 HTTP 服务，覆盖连接和断流，无需 API Key。参见[功能说明](GROWTH-8.2.md)与[实测结果](TESTING-8.2.md)。

## cos 8.3 / coss 7.3

- 计划是 `PlotJournal` 中带固定角色 ID 的版本化记录。仅亲历版本可以保存优先级、阻碍与日期。转述不得携带这些字段。每次读档都会校验角色、知情范围、日期和状态。
- `PlanSchedule` 在单个 `PlotView` 内比较到期时间。个人预览只在本地展示。推进剧情只写时间线，计划进展必须另行确认。
- `Offstage` 在确认请求后使用已有模型服务。提交采用剧情簿的存档修订检查。见[操作指南](PLANS-8.3.md)与[测试记录](TESTING-8.3.md)。

## cos 8.3.1 / coss 7.3.1

- 聊天仍以 `chat.db` 的 `lines` 和原有偏好键为准。`page_hints_v1` 是可重建的辅助表，每 60 条为一页，至多缓存 5000 页。页内保存位置掩码、关键词位图和校验信息。不得用命中位图代替正文匹配或可见性检查。页大小、关键词规则或时间识别规则变动时，应使旧索引失效。
- `PagedChat` 的后台副本共享带修订号的页摘要，保留独立的消息对象缓存。修改、回退和换档时，分别检查页、事件记忆、角色关系、剧情时钟及搜索任务是否失效。跨角色共享读盘时，角色决策和授权仍各自计算。
- `PlotSnapshot` 只保留一套可见结果。成员编号、名称、频道、时间或记录位置变化时重新计算。日记只复用相同存档中未修改的只读输入，筛选时仍检查来源与归属。
- 汉字单字和相邻字对与英文三字符分别建立位图。首屏搜索预览在后台生成，点按定位时再按原消息下标查找当前对象。换档、更名和修改消息后应丢弃过期结果。
- 普通回复、流式单个事件和累计回复正文分别限 8,388,608 个 UTF-16 代码单元，模型目录每页限 4,194,304 个。解析 JSON 前限制最大嵌套深度为 512，字符串内的括号不计入深度。分页遇到重复游标时停止，保留已取得的有效模型。
- 性能测量与 CI 功能回归分开。比较新旧版本请使用同一份 `tests/perf` 驱动和已编译的两棵源码树。见[复现步骤](PERFORMANCE-8.3.1.md)。

### 覆盖安装检查

检查基线是已发布的 cos 8.3（`com.cos.chat`，72）和 coss 7.3（`com.coss.group`，70）。cos 8.3.1 和 coss 7.3.1 的版本号分别为 73 和 71。两款应用继续使用同一份原始签名密钥。相同的调试证书名称和别名不能证明签名相同。

在持有原密钥的环境中设置 `KS_FILE`、`KS_ALIAS` 和 `KS_PASS`，将旧版 APK 存入独立目录。以下检查会先核对原始文件散列，再检查两版包名、版本名、版本号、ZIP 对齐、证书 SHA-256 和 v1、v2、v3 签名。失败时请停止发布，保留用户现有安装。

```bash
gh release download cos-8.3-coss-7.3 --dir ../published-8.3 --pattern '*.apk'
bash build.sh cos
bash build.sh coss
bash scripts/verify-upgrade.sh ../published-8.3
```

在测试设备安装旧包，创建包含私聊、日记和长历史的虚构存档。使用 `adb install -r` 分别安装新版，重新启动并核对存档归属、早期消息、密钥迁移和恢复副本。不要将签名文件、口令或真实存档提交到 Git。若将来改用新的发布密钥，需要保留旧密钥，先验证签名轮换支持情况，并继续为 Android 6 等旧设备提供兼容签名。

## 数据格式与恢复（自 cos 7.9 / coss 6.9 起）

- `ApiVault` 使用应用私有的 Android Keystore AES 密钥和 GCM。把完整服务地址作为附加认证数据。连接测试、聊天、日记和局部重写共用相同的地址约束。密钥库异常时拒绝以明文保存新凭据。
- `EncryptedArchive` 以 `CSA`、版本字节 1、应用字节、存档数及随机 16 字节盐开头。密码按 UTF-8 转小写十六进制，使用 PBKDF2-HMAC-SHA1（1,300,000 次，兼容 API 23）派生 AES-128 密钥。每份存档独立 gzip，分块 AES-GCM 认证加密。每块最多 64 KiB，128 位标签，文件头作为附加认证数据。随机盐对应的新密钥只用于一次写入，块的 IV 为存档序号和单调递增计数器。空块认证边界。
- `ArchiveSet` 预览时验证所有分块与存档格式。确认后重新读取文件并核对摘要，长聊天使用独立 SQLite 令牌暂存和逐页校验。最后在同一次偏好设置提交中加入所有新 ID。原档始终保留。临时导出文件只存密文。
- `memory.db` 保存长期记忆的派生索引，按存档键、顺序、可见范围、角色 ID、来源消息和剧情日查询。首次召回时在事务中建表项并逐项核对。原 `memories_<id>` 仍用于备份和失败回退。群聊中没有明示范围的旧记录按待确认处理，锁定也不会绕过筛选。只在指定私聊中使用 `personal` 条目。原始事件仍由消息及校正重放，另存的记忆保留来源行号与摘要。
- 新测试见 `ArchiveSetTest`、`MemoryScopeTest`、`EventDialogsTest`、`ApiVaultTest` 和 `StoryClockTest`。压力模式会在两种模拟系统分别验证十万条消息的加密备份、预览和导入。
