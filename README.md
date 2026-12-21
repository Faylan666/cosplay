# cos / coss

[![最新 Release](https://img.shields.io/github/v/release/Faylan666/cosplay?sort=date&label=Release&color=2563eb)](https://github.com/Faylan666/cosplay/releases/latest)
[![MIT License](https://img.shields.io/badge/License-MIT-16a34a)](LICENSE)
[![Android 6.0+](https://img.shields.io/badge/Android-6.0%2B-3DDC84)](#下载和使用)

**简体中文** · [English](README_EN.md) · [更新日志](CHANGELOG.md) · [开发指南](docs/DEVELOPMENT.md)

cos 和 coss 是两款用 Java 开发的原生 Android AI 角色扮演聊天应用。你可以设定角色、世界观和开场场景，接入 DeepSeek 或兼容的模型服务，让故事在不同存档里延续。

## 下载和使用

两款应用支持 Android 6.0 及以上版本，可以同时安装。下方链接始终指向[最新发布页](https://github.com/Faylan666/cosplay/releases/latest)的安装包。

| 下载 | 适合的玩法 |
|---|---|
| [cos.apk](https://github.com/Faylan666/cosplay/releases/latest/download/cos.apk) | 和一个角色单独聊天，逐步发展关系 |
| [coss.apk](https://github.com/Faylan666/cosplay/releases/latest/download/coss.apk) | 多角色群聊，可轮流发言、用 `@名字` 点名或切换私聊 |

1. 安装后打开「设置」，填入自己的 API Key。默认服务地址为 `https://api.deepseek.com/v1`，模型为 `deepseek-chat`。
2. 创建存档，设置或导入角色人设，发送第一条消息。
3. 想让角色回忆更早的聊天，可以在「设置」中开启「动态剧情回顾」。

## 功能亮点

- **界面风格**。在「设置 → 界面风格」选择自适应玻璃、液态玻璃、柔雾玻璃或经典模式，点「保存」生效。三种玻璃风格支持五种主题色，背景图和气泡可在「聊天外观」里单独设置。
- **日记和长期记忆**。角色可以根据聊天写日记。你可以固定重要条目、排除不想带入的日记，并预览会发给模型的记忆。
- **世界状态**。在「日记 → 世界状态」记录剧情时间、地点、随身物品和未完成的约定，方便下次接着聊。
- **剧情分支**。长按消息，从那个时刻创建独立存档，尝试另一种选择。分支不会复制后续消息、日记或长期记忆。
- **本地存档**。支持搜索、收藏、分页浏览，以及 JSON 和 JSON.GZ 备份。换机或卸载前，请将完整备份导出到应用以外的位置。

## 从源码构建

准备 Bash、JDK（推荐 21）、Python 3、Android SDK Platform 34 和 Build Tools 34.0.0。在仓库根目录运行以下命令，将 SDK 路径替换为本机路径。

```bash
export ANDROID_HOME=/path/to/android-sdk
bash build.sh cos
bash build.sh coss
```

构建脚本直接在仓库根目录生成 `cos.apk` 和 `coss.apk`，无需 Gradle。签名校验、测试依赖、包结构和数据存储详见[开发指南](docs/DEVELOPMENT.md)。

## 已知限制

- 普通聊天使用最近 24 条可见消息。动态剧情回顾默认关闭，开启后向前查找最多 1,200 条可见消息，额外选取最多 5 条原话。长设定和旧消息可能被节选，模型也可能记错时间、人物或事件。
- coss 会按在场情况和私聊对象筛选历史，但同一存档内的长期记忆库和世界状态由角色共享。只想让个别角色知道的事，请留在私聊里。
- 发布包使用调试签名。自行构建的 APK 若签名不同，无法直接覆盖安装。卸载会清除本机数据和应用内恢复副本，请先导出备份。

## 第三方 API 与数据说明

聊天和日记保存在本机。生成回复、日记或局部重写时，应用会把相关内容发给你配置的模型服务。请求可能包含角色资料、玩家人设、聊天片段、日记摘录、长期记忆和世界状态。**私聊限制的是角色可见范围，私聊内容仍会发送给模型服务。**

请使用可信的 HTTPS 服务地址，避免输入敏感信息或公开分享密钥、存档和日记。应用锁不能加密数据或导出文件。接口费用、数据留存和使用规则由服务商决定。模型生成的内容可能与原始记录不符，请在保存重要信息前核对。

## 路线图（Roadmap）

以下是候选方向，尚未确定版本或日期。

- 让玩家更容易核对角色引用了哪条记忆，并纠正过时信息。
- 继续优化超长存档的搜索、备份和恢复速度。
- 建立自动构建和回归测试流程，覆盖两款应用。

## 开源协议

源代码和文档采用 [MIT 许可证](LICENSE)。分发时请保留版权和许可声明。第三方依赖、素材及用户导入的内容遵循各自的授权条款。
