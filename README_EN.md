# cos / coss

[简体中文](README.md) · **English** · [Changelog (Chinese)](CHANGELOG.md) · [Latest release](https://github.com/Faylan666/cosplay/releases/latest)

## Overview

cos and coss are native Android apps for AI roleplay, written in Java. Create a character, define the setting, and continue the story across sessions. Both apps support OpenAI Chat Completions, Anthropic Messages and OpenAI Responses for text conversations.

| Download | Chat mode |
|---|---|
| [cos.apk](https://github.com/Faylan666/cosplay/releases/latest/download/cos.apk) | One-on-one conversations with a character |
| [coss.apk](https://github.com/Faylan666/cosplay/releases/latest/download/coss.apk) | Group chats with turn-taking, `@mentions`, and private conversations |

## Quick start

1. Install either APK on Android 6.0 or later. You can install both on the same device. The interface is in Chinese.
2. Open 设置 → 模型服务. Choose a protocol, enter the base URL and your API key, then tap 获取模型 to search and select a text model. You can enter an ID manually. For DeepSeek, select OpenAI and use `https://api.deepseek.com/v1`. Test the connection and save.
3. Create a save (存档), set up or import a character profile (人设), and send your first message.

## Long conversations

Open 设置 → 聊天参数与上下文 to adjust temperature (default 0.8), maximum output (1,024 tokens), and estimated input size. Choose 4,096, 12,288 (default), 32,768 or a custom budget. Settings and the latest message take priority and can exceed the estimate.

Enable request previews to inspect the conversation and memories before sending. Cancelling keeps your input. Tap a long message to expand it. Streaming speed is optional. After a stream interruption, continue or try again. Copy any unfinished text you want to keep before closing the dialog.

## New in cos 8.3.1 and coss 7.3.1

Search opens on recent messages and loads excerpts as you scroll. Long chats reuse earlier work when you switch between the group and a private conversation, star a message or switch replies. Each view still checks who was present and which messages they can see.

The first read of an older conversation can take longer while the app builds a local index. The index stays out of backups. If previews queue up during streaming, the app shows the latest text and keeps the full reply when generation ends. Model search ignores case and preserves the original ID you select. [Benchmarks and limitations in Chinese](docs/PERFORMANCE-8.3.1.md).

## Character plans in cos 8.3 and coss 7.3

Open 剧情簿 → 角色计划 to record goals, wishes, priorities, obstacles and appointments. Preview due items and scheduling conflicts before advancing the story clock. Outcomes stay unknown until you record them.

Use 补写离场经历 to write a personal recollection or review a single optional model request. Edit or discard the draft before saving. In coss, returning to the group leaves each character’s knowledge intact. [Guide in Chinese](docs/PLANS-8.3.md) · [Test results](docs/TESTING-8.3.md)

## Character growth and model selection

In 关系与表达 → 人设成长, choose whether a character can change how they delegate, express personal needs and collaborate with the player. Each change requires two exchanges and your confirmation. Choose zero, one (default) or two steps per trait. Review the evidence or undo decisions at any time. Original character files stay intact.

The model picker uses the configured service’s model directory. It sends no conversations. The connection test sends a short prompt and can incur charges. Existing configurations use OpenAI Chat Completions by default. [Guide in Chinese](docs/GROWTH-8.2.md) · [Test results](docs/TESTING-8.2.md)

## Review and recovery

Review proposed item changes and rescheduled meetings in 剧情簿. Compare same-name records and exclude outdated memories or diaries individually. Long-press the latest generated reply and select 检查 / 局部重写 → 本轮发送依据 to inspect the messages sent for that reply. These views may contain private information.

A local checkpoint can recover an unfinished visible stream in its original chat. Continuing requires a matching endpoint, speaker and request. Alternate replies and hidden previews are excluded. Checkpoints stay out of backups. Enable 沉浸模式 in settings to collapse the toolbar. [Detailed guide in Chinese](docs/REVIEW-8.1.md).

## Story journal

You can install the matching APK directly over the published cos 8.3 or coss 7.3. Export a backup first and leave the old app installed.

Open 剧情簿 beside the story clock or from 日记. Long-press a message and choose 记入剧情簿 to link a clue, promise, item or story arc to its source. Review local suggestions with 从聊天整理. Track handoffs, set a weather change to start when a task is finished, or preview a jump to the next appointment. A deadline never decides the outcome for you.

In coss, choose the members who witnessed an event. Use 转告 / 澄清 to pass on a different account or correct it. Recipients get the wording you entered and its speaker. Switch perspectives to see what is known to the group or a specific character. 前情提要 gives a local recap. 回放 lets you trace earlier character lines. Optional quote recall is off by default and includes up to three relevant lines per request.

Confirmed, visible records can be included in chat and diary requests. Pause this in 剧情簿 → 设置. Journal use starts paused in imported and restored copies. All perspectives, including player-only notes, are included in exports. See the [journal guide](docs/STORY-JOURNAL.md) and [test report](docs/TESTING-8.0.md) in Chinese.

## Highlights

- **Appearance.** In Settings → Interface style (设置 → 界面风格), choose Adaptive Glass, Liquid Glass, Frosted Glass, or Classic. Pick one of five accent colors for glass styles and tap Save (保存). You can customize the wallpaper and chat bubbles under 聊天外观.
- **Diaries and memory.** Characters can write diary entries from conversations. Pin or exclude entries and preview what the model will receive.
- **Event memory.** In 日记 → 记忆 2.0 · 事件与章节, review chapters, jump to the source and correct or disable individual events. Automatic recall is off by default for each save. Enabling it sends up to six selected events with chat requests and may increase usage.
- **Relationships and mood.** Open 人设 → 当前角色 · 关系与表达 in cos or 成员 → a character → 关系与表达 in coss. View recent changes, hide scores or lock a relationship. Affection, familiarity and conflict now complement trust, closeness, comfort and rapport. Explicit time jumps can cool emotions while unresolved issues persist. Local Chinese phrase matching can miss context. You can correct the estimates and set the reaction speed manually.
- **Story clock.** Send 【2028年12月31日 23:40】 followed by 两小时后，列车到了。 The clock shows 2029-01-01 at 01:40. Tap it to correct the time, location and weather. Long-press to hide it and use 日记 to show it again.
- **Story calendar.** Open 日记 → 剧情日历 to browse dated entries and important events. In coss, choose a shared or individual perspective. Tap an event to find its source.
- **Story dates.** Start separate player messages with clear Chinese scene headings such as 【第1天】 and 次日清晨，to split diaries by story day. The separate 日记日历 uses the recording date. Early writing at day changes is optional and may increase API usage.
- **World state.** Track the story’s date, location, items, and unfinished plans under 日记 → 世界状态.
- **Story branches.** Long-press a message to try a different choice in a separate save. Historical branches keep earlier journal records and manual clock settings and omit later messages, diaries and long-term memories.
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
- In coss, old chat messages without audience metadata are treated as public. Review older entries before enabling recall. Keep private facts out of shared memories and the shared world state.
- Published APKs use a debug signing key. A build signed with another key cannot replace an existing installation directly. Export a backup outside the app before uninstalling. Uninstalling removes local saves and recovery copies.

## Third-party APIs and data

Chats and diaries are stored locally. When generating replies, diary entries, or rewrites, the app sends relevant context to the configured provider. This can include character and player profiles, messages, diary excerpts, long-term memories, visible journal records, and world state. **Private chats limit what characters can see. The model provider still receives the relevant private messages.**

System backup is disabled. Before switching phones or uninstalling, export saves under 人设 (cos) or 存档 (coss) → 备份 / 恢复存档. Exports contain chats and diaries. Re-enter your API key on the new device.

Android 6 requires HTTPS. On Android 7 and newer, HTTP is limited to the exact hosts `localhost`, `127.0.0.1`, and `10.0.2.2` (typically the emulator host). Other LAN endpoints also require HTTPS. Update old HTTP base URLs manually.

Use a trusted HTTPS endpoint. Keep API keys and backups private. The app lock controls access. Single-save JSON and JSON.GZ exports remain unencrypted. Choose 加密备份全部存档 to protect all saves with a password. Keep the password safe. It cannot be recovered. Images, drafts, API keys and app settings are excluded. The app uses Android Keystore for credentials and clears the key field when you edit the service address. Your provider sets its own pricing, retention policies, and terms. Check generated details against the original conversation before saving important information.

## Roadmap

See the [development roadmap](ROADMAP.md) and [changelog](CHANGELOG.md) for long conversation improvements.

## License

The source code and documentation use the [MIT License](LICENSE). Third-party dependencies, assets, and user-imported content remain subject to their respective licenses.
