# cos / coss 源码

两个 Android App 的完整源码（纯 Java、单文件、无 Gradle），随时可本地重新编译。

| 目录 | 包名 | 版本 | 说明 |
|---|---|---|---|
| `cos/` | `com.cos.chat` | 4.6（versionCode 37） | 单人聊天 |
| `coss/` | `com.coss.group` | 4.4（versionCode 35） | 群聊 |

构建后，APK 默认生成在仓库根目录。

## 目录结构

```
cos/
├── AndroidManifest.xml
├── res/                          # 图标 + 主题
│   ├── mipmap-*/ic_launcher.png
│   └── values/{strings,styles}.xml
└── src/com/cos/chat/MainActivity.java     # 全部逻辑（约 2800 行）

coss/
├── AndroidManifest.xml
├── res/
└── src/com/coss/group/MainActivity.java   # 全部逻辑（约 3000 行）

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

## 本版（cos 4.6 / coss 4.4）改动摘要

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
