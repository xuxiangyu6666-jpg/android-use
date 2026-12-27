# Fairy · 安卓手机助手

用中文说出想做的事，Fairy 可以帮你打开应用、查找信息、滚动列表和读取页面内容。默认在主屏执行，你可以直接接着用。想同时用手机做别的事时，在指令前后加一句「在后台运行」。

**[下载 Fairy 测试版 APK（50.2 MB）](https://github.com/xuxiangyu6666-jpg/android-use/releases/download/v0.5.3-preview.6/Fairy-0.5.3-preview.6.apk)**　·　[版本说明](https://github.com/xuxiangyu6666-jpg/android-use/releases/tag/v0.5.3-preview.6)　·　[校验文件](https://github.com/xuxiangyu6666-jpg/android-use/releases/download/v0.5.3-preview.6/SHA256SUMS.txt)　·　[本版源码](https://github.com/xuxiangyu6666-jpg/android-use/tree/v0.5.3-preview.6)

**0.5.3-preview.6 公开测试版**　｜　Android 9 及以上　｜　后台虚拟屏需要 Android 14 及以上

## 从这三条指令开始

| 直接输入或说出 | Fairy 会怎么做 |
| --- | --- |
| 打开哔哩哔哩 | 在主屏打开 B 站，方便你接着浏览。 |
| 打开设置向下滑动一次，在后台运行 | 在临时虚拟屏里打开设置，滚动一次并检查列表变化。你可以继续使用主屏。 |
| 在后台打开哔哩哔哩，告诉我首页推荐了哪些视频 | 读取首页推荐区域的可见文字，让模型提取视频标题。无法确认列表时停止，不主动播放视频。 |

后台指令只对当次任务生效，不需要输入冒号。**任务结束后虚拟屏会关闭**，因此想自己看视频时，直接说「打开 B 站」即可。部分手机系统或应用会限制副屏操作。

## 安装和首次设置

1. **安装 Fairy。** 用手机打开上方 APK 下载链接，下载后按系统提示安装。也可以在[发布页](https://github.com/xuxiangyu6666-jpg/android-use/releases/tag/v0.5.3-preview.6)的 Assets 中选择以 `.apk` 结尾的文件。上一版 Fairy 0.5.2-preview.5 可直接覆盖安装。
2. **连接 Shizuku。** 安装并启动 [Shizuku](https://github.com/RikkaApps/Shizuku/releases)，回到 Fairy 点「授权」。手机重启后若无法操作，先检查 Shizuku 是否仍在运行。
3. **登录账号。** 在 Fairy 中点「使用 ChatGPT 登录」，按浏览器提示完成授权。模型和可用额度取决于账号权限。
4. **按需启用无障碍。** 进入 Fairy 的「设置 → 后台运行与无障碍 → 打开系统无障碍设置」，启用「Fairy 控件操作」。返回后确认显示「已连接」。仅在信任应用并了解权限用途时开启。
5. **试一次简单任务。** 保持手机解锁，发送「打开设置向下滑动一次」。任务卡会显示执行位置。允许任务通知后，也可以从通知栏停止任务。

## 怎么选识别模式

在「设置 → 屏幕识别模式」中切换，下一次任务生效。

| 模式 | 工作方式 | 适用场景 |
| --- | --- | --- |
| **智能模式（默认）** | 优先读文字和控件，信息不足或需要看图时再截图 | 日常操作 |
| **极省模式** | 只读控件，不自动截图 | 文字列表、系统设置 |
| **视觉模式** | 每轮识别都附上截图和控件 | 图片、自绘界面和复杂布局 |

部分简单指令由手机本地执行。复杂任务可能调用模型，消耗账号额度。展开任务卡的「查看报告」，可以查看执行位置、控件读取次数、模型请求次数、截图数量和耗时。报告中的请求数只统计任务执行阶段，不能直接换算成套餐扣费。

## 隐私与测试反馈

无障碍服务能读取界面并代表你操作手机。任务可能将指令、页面文字或截图发送给 OpenAI。**极省模式仍可能发送文字**，手动添加的附件也会随消息发送。请避开支付、密码、验证码和私人聊天页面。若操作偏离预期，请立即停止任务。

遇到问题时，请提供机型、系统版本、Fairy 版本、测试指令和脱敏后的错误提示。请勿公开登录链接、账号凭证、私人截图或完整诊断日志。[查看更多测试步骤](https://github.com/xuxiangyu6666-jpg/android-use/blob/v0.5.3-preview.6/TESTING.zh-CN.md)

## 源码与许可

本仓库的 `main` 分支保留原项目程序代码。要构建或修改本页的 Fairy 测试版，请使用 **[v0.5.3-preview.6 对应源码](https://github.com/xuxiangyu6666-jpg/android-use/tree/v0.5.3-preview.6)**，或查看[中文测试分支](https://github.com/xuxiangyu6666-jpg/android-use/tree/test/fairy-0.5.3-preview.6)。

Fairy 基于 [Android Use](https://github.com/Pegoku/android-use) 修改，按 [GPL v3](LICENSE) 分发，保留[上游项目说明](https://github.com/xuxiangyu6666-jpg/android-use/blob/v0.5.3-preview.6/README.upstream.md)。本项目由第三方独立维护，与 OpenAI 无隶属关系。

随应用提供的 Bricolage Grotesque、Instrument Sans 和 JetBrains Mono 字体采用 [SIL Open Font License 1.1](https://openfontlicense.org)。
