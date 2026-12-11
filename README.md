<p align="center">
  <img src="app/src/main/res/drawable-nodpi/mimo_mascot_painted.png" width="144" alt="MIMO 晴天娃娃">
</p>

# MIMO · 心事情绪日记

**把今天的心事留一句给自己。再遇到相似的烦恼，读一封过去的来信。**

MIMO 是一款离线 Android 私人情绪日记。点一下表情就能记录心情，想写时再写一句。后来遇到相似的经历，MIMO 会在手机里找回符合条件的旧记录，让你用自己的话陪一陪现在的自己。

`Android 8.0+` · `Kotlin / Jetpack Compose` · `离线使用` · `MIT`

[下载体验](https://github.com/123jiancheng/mimo-android/releases/tag/v0.1.0) · [试读一封信](#试读一封信) · [本地构建](#本地构建)

## 下载与体验

在 [GitHub Releases](https://github.com/123jiancheng/mimo-android/releases/tag/v0.1.0) 下载 APK，在 Android 8.0 或更高版本的手机安装。当前是早期预览版，桌面组件和悬浮窗的体验会随系统版本、手机品牌和启动器变化。

## 核心体验

- **记个心情。** 五种心情里选一个，马上记下。想继续时点「想聊一聊」，可以连续写；也可以一步结束。
- **翻一个面。** 发送第一句后，可以另开一页，试着从朋友的视角给当时的自己留一句话。
- **收到过去的来信。** 新记录命中相似经历时，MIMO 会送出信封。拆开可读到过去亲手留下的话，再翻面看原来的经历。没有寄语时，信里会按已有内容呈现。匹配和投递在手机上完成，信封里的历史内容来自保存过的记录。
- **回看与搜索。** 按时间回看心情、倾诉、寄语、后来补记和收到的信，支持按文字查找。
- **桌面快速记录。** 将晴天娃娃添加到 Android 桌面，或在设置里开启可选的悬浮娃娃。桌面添加由系统确认，悬浮入口需要单独授权。

## 试读一封信

第一次打开，点首页「试读一封来自过去的信」，可以用演示内容体验拆信和翻面。也可以用下面的虚构经历测试真实匹配：

1. 写下「领导又骂我了」，点「翻一个面」，保存「先等自己缓一缓，再决定怎么回应」。
2. 新建另一条记录，发送「主管当众训了我一顿」。在设置开启「回声来信」且匹配到合适旧记录时，对话会弹出信封。
3. 打开信封读寄语，再翻面看原话。已送出的信也可以在对应条目的「回看」详情打开。

回声来信默认开启，可以在设置关闭。当前匹配覆盖预设场景的常见表达，过于模糊的描述或难以区分的候选可能跳过，不需要联网或配置 AI API。

## 本地构建

使用 JDK 17、Android SDK 36 和 Build Tools 35.0.0。可以用 Android Studio 打开仓库根目录，首次构建需要下载 Gradle 和依赖。

```bash
git clone https://github.com/123jiancheng/mimo-android.git
cd mimo-android
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Windows 使用 `gradlew.bat testDebugUnitTest lintDebug assembleDebug`。APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。连接测试设备后，可运行 `./gradlew connectedDebugAndroidTest`。

| 目录 | 用途 |
| --- | --- |
| `app/src/main/java/com/mimo/journal/ui/` | 首页、倾诉、翻面、回看和设置 |
| `app/src/main/java/com/mimo/journal/domain/` | 离线回声匹配 |
| `app/src/main/java/com/mimo/journal/data/` | Room 持久化、加密和设置 |
| `app/src/main/java/com/mimo/journal/widget/` | 桌面组件、快捷心情面板和悬浮娃娃 |
| `app/src/test/`、`app/src/androidTest/` | 单元测试和设备端测试 |

## 数据与隐私

- 日记和来信存储在本机。正文用 Android Keystore 管理的密钥加密；情绪、时间和关联 ID 等元数据目前没有整库加密。
- 应用排除 Android 系统备份。主动导出的 JSON 可直接读取，由用户选择保存位置。
- 桌面组件的展示和交互取决于启动器支持。悬浮授权用于显示用户主动开启的桌面入口。
- 当前发布面向 Android。后续重点是扩充中文相似表达的测试样本，以及复测不同品牌系统上的桌面组件和悬浮入口。

## 反馈与贡献

复现问题时，请在 [Issues](https://github.com/123jiancheng/mimo-android/issues) 附上版本、机型、Android 版本、操作步骤和预期结果。涉及日记或回声匹配，请使用虚构内容。欢迎提交修复和测试用例。

项目源码采用 [MIT 许可证](LICENSE)。MIMO 品牌名称、应用图标和晴天娃娃插画随仓库提供以便构建和体验，品牌与插画的独立复用不在源码许可范围内。第三方依赖沿用各自许可证。
