# cos / coss

[简体中文](README.md) · **English** · [Changelog (Chinese)](CHANGELOG.md) · [Latest release](https://github.com/Faylan666/cosplay/releases/latest)

## Overview

cos and coss are native Android apps for AI roleplay, written in Java. Create a character, define the setting, and continue the story across sessions. Both apps work with DeepSeek and services that support the OpenAI-compatible `/chat/completions` endpoint.

| Download | Chat mode |
|---|---|
| [cos.apk](https://github.com/Faylan666/cosplay/releases/latest/download/cos.apk) | One-on-one conversations with a character |
| [coss.apk](https://github.com/Faylan666/cosplay/releases/latest/download/coss.apk) | Group chats with turn-taking, `@mentions`, and private conversations |

## Quick start

1. Install either APK on Android 6.0 or later. You can install both on the same device. The interface is in Chinese.
2. Open Settings (设置) and enter your own API key. The defaults are `https://api.deepseek.com/v1` and `deepseek-chat`. For another provider, change both the base URL and model name.
3. Create a save (存档), set up or import a character profile (人设), and send your first message.

## Long conversations

Open 设置 → 聊天参数与上下文 to adjust temperature (default 0.8), maximum output (1,024 tokens), and estimated input size. Choose 4,096, 12,288 (default), 32,768 or a custom budget. Settings and the latest message take priority and can exceed the estimate.

Enable request previews to inspect the conversation and memories before sending. Cancelling keeps your input. Tap a long message to expand it. Streaming speed is optional. After a stream interruption, continue or try again. Copy any unfinished text you want to keep before closing the dialog.

## Highlights

- **Appearance.** In Settings → Interface style (设置 → 界面风格), choose Adaptive Glass, Liquid Glass, Frosted Glass, or Classic. Pick one of five accent colors for glass styles and tap Save (保存). You can customize the wallpaper and chat bubbles under 聊天外观.
- **Diaries and memory.** Characters can write diary entries from conversations. Pin or exclude entries and preview what the model will receive.
- **Event memory.** In 日记 → 记忆 2.0 · 事件与章节, review chapters, jump to the source and correct or disable individual events. Automatic recall is off by default for each save. Enabling it sends up to six selected events with chat requests and may increase usage.
- **Relationships and mood.** Open 人设 → 当前角色 · 关系与表达 in cos or 成员 → a character → 关系与表达 in coss. View recent changes, hide scores or lock a relationship. Affection, familiarity and conflict now complement trust, closeness, comfort and rapport. Explicit time jumps can cool emotions while unresolved issues persist. Local Chinese phrase matching can miss context. You can correct the estimates and set the reaction speed manually.
- **Story clock.** Send 【2028年12月31日 23:40】 followed by 两小时后，列车到了。 The clock shows 2029-01-01 at 01:40. Tap it to correct the time, location and weather. Long-press to hide it and use 日记 to show it again.
- **Story calendar.** Open 日记 → 剧情日历 to browse dated entries and important events. In coss, choose a shared or individual perspective. Tap an event to find its source.
- **Story dates.** Start separate player messages with clear Chinese scene headings such as 【第1天】 and 次日清晨，to split diaries by story day. The separate 日记日历 uses the recording date. Early writing at day changes is optional and may increase API usage.
- **World state.** Track the story’s date, location, items, and unfinished plans under 日记 → 世界状态.
- **Story branches.** Long-press a message to try a different choice in a separate save. Historical branches keep earlier manual clock settings and omit later messages, diaries, long-term memories and other timeline data.
- **Local saves.** Search and bookmark messages, browse older pages, and export backups in JSON or compressed JSON.GZ format.

## Build from source

Install Bash, a JDK (21 recommended), Python 3, Android SDK Platform 34, and Build Tools 34.0.0. From the repository root, substitute your SDK path and run the following commands.

```bash
export ANDROID_HOME=/path/to/android-sdk
bash build.sh cos
bash build.sh coss
```

The script produces `cos.apk` and `coss.apk` in the repository root without Gradle. The [developer guide (Chinese)](docs/DEVELOPMENT.md) covers signing, test dependencies, and storage.

## Known limitations

- Balanced mode includes up to 24 recent visible messages. Optional story recall (动态剧情回顾) searches up to 1,200 earlier visible messages for up to five excerpts. It is off by default. Excerpts can miss details, and models can misremember events.
- In the 7.9 / 6.9 candidate, coss can limit a memory to one character’s private chat. Review older entries before enabling recall. Keep private facts out of shared memories and the shared world state.
- Published APKs use a debug signing key. A build signed with another key cannot replace an existing installation directly. Export a backup outside the app before uninstalling. Uninstalling removes local saves and recovery copies.

## Third-party APIs and data

Chats and diaries are stored locally. When generating replies, diary entries, or rewrites, the app sends relevant context to the configured provider. This can include character and player profiles, messages, diary excerpts, long-term memories, and world state. **Private chats limit what characters can see. The model provider still receives the relevant private messages.**

System backup is disabled. Before switching phones or uninstalling, export saves under 人设 (cos) or 存档 (coss) → 备份 / 恢复存档. Exports contain chats and diaries. Re-enter your API key on the new device.

Android 6 requires HTTPS. On Android 7 and newer, HTTP is limited to the exact hosts `localhost`, `127.0.0.1`, and `10.0.2.2` (typically the emulator host). Other LAN endpoints also require HTTPS. Update old HTTP base URLs manually.

Use a trusted HTTPS endpoint. Keep API keys and backups private. The app lock controls access. Single-save JSON and JSON.GZ exports remain unencrypted. In the 7.9 / 6.9 candidate, choose 加密备份全部存档 to protect all saves with a password. Keep the password safe. It cannot be recovered. Images, drafts, API keys and app settings are excluded. The app uses Android Keystore for credentials and clears the key field when you edit the service address. Your provider sets its own pricing, retention policies, and terms. Check generated details against the original conversation before saving important information.

## Roadmap

See the [development roadmap](ROADMAP.md) and [changelog](CHANGELOG.md) for long conversation improvements.

## License

The source code and documentation use the [MIT License](LICENSE). Third-party dependencies, assets, and user-imported content remain subject to their respective licenses.
