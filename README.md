# cos / coss

cos 和 coss 是两款原生 Android AI 角色扮演聊天应用。你可以为对话设置角色人设、世界观和场景，用独立存档延续不同的故事。角色可以根据聊天内容写日记，并在后续对话中参考近期的日记摘录。

| 应用 | 包名 | 版本 | 玩法 |
|---|---|---|---|
| `cos` | `com.cos.chat` | 4.8（versionCode 39） | 与一个角色进行一对一聊天 |
| `coss` | `com.coss.group` | 4.6（versionCode 37） | 与多个角色在同一存档里群聊，可逐轮发言、切换台前模式或用 `@名字` 点名 |

两款应用都支持在本机保存多份聊天存档、导入和导出日记，以及切换深色模式。聊天和日记生成时，应用会将所需的对话上下文发给你配置的模型服务。

## 下载和使用

1. 在 [GitHub Releases](https://github.com/Faylan666/cosplay/releases) 下载 `cos.apk` 或 `coss.apk`。两款应用均支持 Android 6.0 及以上版本，可以同时安装。
2. 打开应用的「设置」，填写 API Key，并确认服务地址和模型名称。默认使用 DeepSeek 的 `deepseek-chat`，也可以配置使用兼容 `/chat/completions` 的模型服务。
3. 创建存档，设置或导入角色人设，即可开始聊天。

发布的 APK 使用调试签名。如果设备上已有使用其他签名的同包名应用，请先导出需要保留的内容，再卸载旧版或使用旧版密钥重新构建。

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

common/src/com/cos/common/         # API、角色卡、日记与文本处理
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

## 签名

默认使用本机生成的调试密钥，保存在 `${XDG_CACHE_HOME:-$HOME/.cache}/cos-android`。
可通过 `DEBUG_KEY_DIR` 改变存放目录。需要沿用旧版本的签名时，在本地设置
`KS_FILE`、`KS_ALIAS` 和 `KS_PASS`，使用与已安装版本匹配的密钥。

## 数据存放在哪

全部在 SharedPreferences（文件名 `cos` / `coss`），没有数据库、没有外部文件：

| 键 | 内容 |
|---|---|
| `history_<slotId>` / `log_<archiveId>` | 聊天记录（JSON 数组） |
| `diary_<slotId>` / `diary_<archiveId>` | 日记（JSON 数组） |
| `diaryAnchor_<id>`（cos）/ `diaryAnchor_<id>_<角色名>`（coss） | 写日记到哪一条消息了 |
| `slots` / `archives` | 存档列表 |
| `cast_<id>` | coss 的群成员 |
| `world_<id>` / `scene_<id>` / `me_name_<id>` / `me_persona_<id>` | 世界观、场景、玩家身份 |
| `key` / `base` / `model` | API 配置 |

**日记的原则**：存储是唯一可信来源，内存里的 `diaries` 只是缓存。所有改动都走「读最新 → 改 → 整表写回」，切换存档时不能拿内存快照回写（会抹掉后台刚写好的那篇）。

## cos 4.8 / coss 4.6 更新内容

### 两款应用

- 日记请求绑定发起时的存档。清空聊天、清空日记或删除该存档时，未完成的写作会取消。自动日记成功保存后才扣减累计轮数。
- 文件选择结果会核对发起时的存档。界面重建后会恢复文件选择目标，以及最多 32,000 字符的聊天草稿。
- 可填写带查询参数的 API 地址或完整的 `/chat/completions` 地址。聊天兼容流式 SSE 和普通 JSON 回复，连接提前中断时会提示重试。
- 支持批量 JSON 角色卡和带 BOM 的 UTF-16 文件。日记 TXT 导入导出保留心情和多段正文，群聊日记同时保留作者。旧版纯文本日记里以日期或大括号开头的正文也能导入。

### coss 4.6

- 新增或导入重名角色时会生成不同的名字。点名优先匹配消息中第一个提及的位置，遇到相同前缀时匹配更完整的名字。
- 关闭临时客串后，台前模式只把现有角色和旁白识别为发言人。

## cos 4.7 / coss 4.5 更新内容

### 两款应用

- 上下文过滤保留用户原话，模型回复也会保留作为正文出现的 `null`。
- 返回键可以在连接建立前中断请求。中断或切换存档后，旧请求不能接管当前连接，网络出错时也会清理未保存的半截回复。
- 生成日记与导入、删除操作按顺序写入存档。清空聊天记录时重置日记进度，已保存的日记仍可查看。

### cos 4.7

- 修复未带角色标签的回复在流结束时显示两遍的问题。
- 空回复不再计入自动写日记的轮数。

### coss 4.5

- 收到流结束标记后立即完成回复，即使服务端仍保持连接。
- 自动日记在回复保存后计数。写日记期间积累的轮数会保留，下一次完成回复时可继续触发。
- 修正台前模式混用全角和半角冒号时的发言解析，角色名有相同前缀时优先匹配更完整的 `@角色名`。

## cos 4.6 / coss 4.4 更新内容

- 日记列表重做：单行条目 + 限高滚动，条目再多也能全部看到；删除按内容定位，不再删错篇。
- 修 coss 切存档/新建存档时用旧快照覆盖存储、导致刚写好的日记被抹掉的问题。
- 修 coss 读文件时把换行换成空格（导入日记只会变成 1 篇、段落全丢）。
- 写日记遇到 401/429/5xx 不再静默，会给失败提示并补回计次。
- 修新建存档时"上一条还在回复中…"卡死（cos）与在途回复写进新存档（coss）。
- 中断回复后清掉"正在输入…"和半截气泡。
- 角色改名会迁移旧日记归属和写日记锚点（coss）。
- 导入文件支持 UTF-8 BOM；导入流用 try-with-resources；读取保留换行。
- 存档 id 改成防撞（同一毫秒批量导入也不会串档）。
- 若干边界修复：解析器保留首个时间戳前的正文、台前模式 `[名字] 内容` 不再残留 `]`、空正文日记不落库、切深色重建时旧实例不再写存储等。
