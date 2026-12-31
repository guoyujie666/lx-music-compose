<p align="center"><a href="https://github.com/lyswhut/lx-music-mobile"><img width="200" src="https://github.com/lyswhut/lx-music-mobile/blob/master/doc/images/icon.png" alt="lx-music logo"></a></p>

<h1 align="center">LX Music Compose</h1>

<p align="center">
  <a href="https://github.com/guoyujie666/lx-music-compose/releases"><img src="https://img.shields.io/github/v/release/guoyujie666/lx-music-compose" alt="Release version"></a>
  <a href="https://github.com/guoyujie666/lx-music-compose/actions/workflows/android-release.yml"><img src="https://github.com/guoyujie666/lx-music-compose/actions/workflows/android-release.yml/badge.svg" alt="Build status"></a>
  <img src="https://img.shields.io/badge/Powered%20by-Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Compose">
  <a href="https://github.com/guoyujie666/lx-music-compose/blob/dev/LICENSE"><img src="https://img.shields.io/github/license/guoyujie666/lx-music-compose" alt="License"></a>
</p>

<p align="center">一个基于 <strong>Jetpack Compose</strong> 开发的 Android 音乐播放器</p>
<p align="center">本项目是 <a href="https://github.com/lyswhut/lx-music-mobile">LX Music 移动版</a> 的 Compose 重写分支</p>

## 说明

所用技术栈：

- [Jetpack Compose](https://developer.android.com/compose) + [Material 3](https://m3.material.io/)
- [Media3 ExoPlayer](https://developer.android.com/media/media3/exoplayer) — 音频播放
- [Hilt](https://dagger.dev/hilt/) — 依赖注入
- [Ktor](https://ktor.io/) — HTTP 客户端
- [Kotlin Serialization](https://github.com/Kotlin/kotlinx.serialization) — JSON 解析

已支持的平台：

- 手机端支持 Android 7.0（API 24）及以上
- 手表端最低要求 Android 8.0（API 26）的手表系统

***注：目前没有计划支持 iOS 和 HarmonyOS NEXT**。*<br>
*桌面版项目地址：<https://github.com/lyswhut/lx-music-desktop>*<br>
*原 React Native 移动版项目地址：<https://github.com/lyswhut/lx-music-mobile>*<br>
*LX Music 项目发展调整与新项目计划：<https://github.com/lyswhut/lx-music-desktop/issues/1912>*

软件变化请查看[更新日志](CHANGELOG.md)。

软件下载请查看 [GitHub Releases](https://github.com/guoyujie666/lx-music-compose/releases)。

使用常见问题请参阅[移动版常见问题](https://lyswhut.github.io/lx-music-doc/mobile/faq)。

目前本项目的发布地址只有 [**GitHub**](https://github.com/guoyujie666/lx-music-compose/releases)，其他渠道均为第三方转载发布，与本项目无关！

为了提高使用门槛，本软件内的默认设置、UI 操作不以新手友好为目标，所以使用前建议先根据你的喜好浏览调整一遍软件设置，阅读一遍[音乐播放列表机制](https://lyswhut.github.io/lx-music-doc/mobile/faq/playlist)。

### 数据同步服务

从 v1.0.0 起，我们发布了一个独立的[数据同步服务](https://github.com/lyswhut/lx-music-sync-server#readme)。如果你有服务器，可以将其部署到服务器上作为私人多端同步服务使用，详情看该项目说明。

## 贡献代码

本项目欢迎 PR，但为了 PR 能顺利合并，需要注意以下几点：

- 对于添加新功能的 PR，建议在提交 PR 前先创建 Issue 进行说明，以确认该功能是否确实需要；
- 对于修复 bug 的 PR，请提供修复前后的说明及重现方式；
- 对于其他类型的 PR，则适当附上说明。

贡献代码步骤：

1. 使用 **Android Studio** 打开项目根目录，等待 Gradle sync 完成；
2. Clone 本仓库代码并切换至 `dev` 分支进行开发；
3. 提交 PR 至 `dev` 分支。

### 构建

```bash
# 调试构建
./gradlew :app:assembleDebug

# 发布构建
./gradlew :app:assembleRelease
```

环境要求：JDK 17+、Android SDK 37。

### Wear OS 独立播放器

`:wear` 是独立的手表应用模块，使用 [Wear Compose Material 3](https://developer.android.com/training/wearables/compose)。当前 Horologist、Wear Tiles 和 ProtoLayout 依赖要求最低 API 26（Android 8.0）。手表系统还需声明 `android.hardware.type.watch`。

将音频放入手表的 `Music/` 目录并等待系统完成索引，在「正在播放」页打开「本地音乐」，授权读取音频后点选曲目。队列、系统媒体控制和后台播放由手表自己的 Media3 会话处理，无需连接手机。支持媒体外放的手表可直接用内置扬声器播放。断开耳机时会自动暂停，点播放即可继续。

手表端通过 [CN Wear Overlay](https://github.com/Star-ZER0/cnwearoverlay) 适配部分小米、OPPO 和安卓华为手表的表冠滚动与触觉反馈，无需另装模块。系统禁止读取动态配色时，应用使用默认配色。缺少 Google 环境模式组件时，应用保持交互模式，无法接收系统的息屏更新。具体机型和系统版本限制见[兼容说明](https://github.com/Star-ZER0/cnwearoverlay/blob/1.3.1/docs/compatibility.md)。

手表默认按系统报告的屏幕形状自动适配。若识别有误，可在手表「设置 → 外观与语言 → 屏幕类型」选择「方屏」或「圆屏」，切换后立即生效。方屏模式也适用于长方形屏幕，页面背景铺满屏幕，列表控件滚动时保持原尺寸，顶部时间和底部分页圆点水平排列。

在手表「设置 → 音源与平台」开启「显示真实来源名」，即可在搜索、歌单和排行榜等页面看到与手机端一致的平台名。默认显示别名，切换只影响名称显示，不会更换音源。

在手表搜索框输入关键词后，下方会优先显示匹配的历史搜索和热门搜索，再用在线联想补足，最多显示 5 条。点候选词可直接搜索，点放大镜可搜索原词。在结果页点搜索框右侧的「×」即可回到历史和热门搜索，保留当前平台和搜索分类。

在搜索结果、歌单或排行榜点播单曲后，手表会将歌曲加入「试听列表」，重复点播只保留一条。点播搜索结果会切换到试听列表，点播歌单和排行榜中的歌曲会保留所在列表作为播放队列。可在「设置 → 播放设置 → 试听列表添加位置」选择顶部或底部，默认添加到底部。播放全部、下一首播放和在试听列表内播放不会改变试听列表顺序。

开启「设置 → 外观与语言 → 封面动态取色」后，手表各页面会跟随当前歌曲封面配色。关闭开关或歌曲没有封面时，列表和设置页使用默认主题。

手表离线下载 MP3、FLAC 时会尝试嵌入封面和歌词。在「设置 → 存储与缓存 → 下载策略」开启「嵌入逐字歌词」后，新下载的歌曲会优先保留逐字时间，音源未提供时使用普通歌词。无法写入标签时保留原音频。

手表播放页和歌曲列表会自动滚动显示长歌名。退出再打开应用时，手表会恢复在线歌曲的来源和详细信息，并在重新获取歌词前先显示已缓存的歌词。

点评论卡片可展开或收起音源返回的全部回复。点配图查看大图，从屏幕左边缘向右滑返回。其他区域左右滑动切换图片，双击或转动表冠缩放，放大后可拖动图片。

### 更新与崩溃诊断

手机和手表均可在「设置 → 关于」独立开关「自动检查更新」。默认开启，应用进入前台时检查 GitHub Releases，成功后 24 小时内不重复检查，失败后至少间隔 1 小时再试。仅发现适用的正式版时提醒，不会自动下载。

随时可点「检查更新」手动查看新版信息和更新日志。直连检查失败时，可通过 GH-Proxy 重试。发现新版本后，可独立选择「直连下载」或「GH-Proxy 下载」，应用会匹配设备架构并在应用内下载 APK。校验通过后，点「安装更新」并在系统安装器中确认。若系统要求授权，请允许此应用安装未知应用，返回后再次点「安装更新」。手表无法打开系统安装器时，可点「扫码获取安装包」。

发生未捕获的 Java 或 Kotlin 异常时，应用会尝试立即打开独立的崩溃堆栈页。若系统拦截了页面，下次回到应用时会补显示。点「复制全部信息」可复制设备、系统、应用版本、线程和异常堆栈，分享前请检查敏感信息。最近 5 条记录仅保存在本机，可在「设置 → 关于 → 崩溃堆栈」查看或清空。

「设置 → 关于 → 崩溃测试」确认后会触发真实崩溃并中断播放，供验证记录和复制功能。

手机和手表共用版本配置。发布前，请递增根目录 `gradle.properties` 中的 `lxVersionCode`，更新 `lxVersionName`，并在 `CHANGELOG.md` 中写入对应版本的更新日志。

推送 `v*` 标签会自动构建手机和手表安装包，签名校验通过且安装包齐全后发布 GitHub Release。带连字符的标签（如 `v2.0.4-beta.1`）会标记为预发布。只想构建时请在 Actions 中手动运行 Android CI，保持发布开关关闭。需要手动补发时，请选择标签并勾选发布开关。

发布流程从各端通用版 APK 读取版本信息。手动编辑 Release 说明时，请保留手机端的 `<!-- lx-phone 100007 2.0.4 -->` 和手表端的 `<!-- lx-wear 100007 2.0.4 -->` 等版本标记。检查更新会跳过草稿、预发布、缺少本端标记或缺少兼容安装包的版本。

手机端的「设置 → 同步设置」包含「手表同步」和「服务器同步」。使用局域网配对时，请将两台设备连接到同一可信 Wi-Fi，在手机「手表同步」和手表「手机协同 → 局域网连接」页面开启发现，任一端选择附近设备，再在双方核对并确认六位配对码。配对码仅在配对时显示；设备发现不依赖 Google 服务，使用 UDP 组播/广播、实际 Wi-Fi 子网的 TCP 并发探测（TCP/UDP 18427）及 NSD；手表保留手动地址入口。扫描页会显示本机 Wi-Fi 地址，若未连接则提示等待 Wi-Fi。验证连接成功后双端停止并隐藏附近设备扫描；连接断开后自动恢复。路由器启用 AP 隔离时无法互相连接。

```bash
# 构建手表调试包（需要 Android SDK 37.1）
./gradlew :wear:assembleDebug

# 连接手表或启动 Wear OS 模拟器后运行界面测试
./gradlew :wear:connectedDebugAndroidTest
```

手表调试包使用独立 ID `cn.guoyujie666.music.compose.wear.preview`，发布包使用 `cn.guoyujie666.music.compose.wear`。当前手机和手表的应用 ID 不同，配对时请使用局域网通道。

<!--
## 用户界面

<p><img width="100%" src="https://github.com/lyswhut/lx-music-mobile/blob/master/doc/images/app.png" alt="lx-music mobile UI"></p> -->

## 第三方歌词发布组件

手机端可选的 SuperLyric 歌词发布使用未修改的 [SuperLyricApi 4.0](https://github.com/HChenX/SuperLyricApi/tree/eb8d91dbf7dcda6225338dbe9064149315e32e6a)，Copyright (C) 2025–2026 HChenX。
上游仓库的 LICENSE 为 LGPL 2.1，而 4.0 源文件标头注明 LGPL 3.0 或更高版本；在明确上游授权版本前，应用内“开源库”保留两种许可证文本及 LGPL 3.0 引用的 GPL 3.0。
该库的完整源代码见上述固定提交，可以在本项目 Gradle 构建中替换此依赖并重新编译应用；它不受本项目 Apache 2.0 补充协议的约束。
启用功能需要 Android 8.0 或更高版本及兼容的 SuperLyric 服务；默认关闭，与通过 MediaSession 标题传输的蓝牙歌词互斥。

## 项目协议

本项目基于 [Apache License 2.0](LICENSE) 许可证发行，以下协议是对于 Apache License 2.0 的补充，如有冲突，以以下协议为准。

---

*词语约定：本协议中的“本项目”指 LX Music（洛雪音乐）移动版项目；“使用者”指签署本协议的使用者；“官方音乐平台”指对本项目内置的包括酷我、酷狗、咪咕等音乐源的官方平台统称；“版权数据”指包括但不限于图像、音频、名字等在内的他人拥有所属版权的数据。*

### 一、数据来源

1.1 本项目的各官方平台在线数据来源原理是从其公开服务器中拉取数据（与未登录状态在官方平台 APP 获取的数据相同），经过对数据简单地筛选与合并后进行展示，因此本项目不对数据的合法性、准确性负责。

1.2 本项目本身没有获取某个音频数据的能力，本项目使用的在线音频数据来源来自软件设置内“自定义源”设置所选择的“源”返回的在线链接。例如播放某首歌，本项目所做的只是将希望播放的歌曲名、艺术家等信息传递给“源”，若“源”返回了一个链接，则本项目将认为这就是该歌曲的音频数据而进行使用，至于这是不是正确的音频数据本项目无法校验其准确性，所以使用本项目的过程中可能会出现希望播放的音频与实际播放的音频不对应或者无法播放的问题。

1.3 本项目的非官方平台数据（例如“我的列表”内列表）来自使用者本地系统或者使用者连接的同步服务，本项目不对这些数据的合法性、准确性负责。

### 二、版权数据

2.1 使用本项目的过程中可能会产生版权数据。对于这些版权数据，本项目不拥有它们的所有权。为了避免侵权，使用者务必在 **24 小时内** 清除使用本项目的过程中所产生的版权数据。

### 三、音乐平台别名

3.1 本项目内的官方音乐平台别名为本项目内对官方音乐平台的一个称呼，不包含恶意。如果官方音乐平台觉得不妥，可联系本项目更改或移除。

### 四、资源使用

4.1 本项目内使用的部分包括但不限于字体、图片等资源来源于互联网。如果出现侵权可联系本项目移除。

### 五、免责声明

5.1 由于使用本项目产生的包括由于本协议或由于使用或无法使用本项目而引起的任何性质的任何直接、间接、特殊、偶然或结果性损害（包括但不限于因商誉损失、停工、计算机故障或故障引起的损害赔偿，或任何及所有其他商业损害或损失）由使用者负责。

### 六、使用限制

6.1 本项目完全免费，且开源发布于 GitHub 面向全世界人用作对技术的学习交流。本项目不对项目内的技术可能存在违反当地法律法规的行为作保证。

6.2 **禁止在违反当地法律法规的情况下使用本项目。** 对于使用者在明知或不知当地法律法规不允许的情况下使用本项目所造成的任何违法违规行为由使用者承担，本项目不承担由此造成的任何直接、间接、特殊、偶然或结果性责任。

### 七、版权保护

7.1 音乐平台不易，请尊重版权，支持正版。

### 八、非商业性质

8.1 本项目仅用于对技术可行性的探索及研究，不接受任何商业（包括但不限于广告等）合作及捐赠。

### 九、接受协议

9.1 若你使用了本项目，即代表你接受本协议。

---

若对此有疑问请 mail to: lyswhut+qq.com (请将 `+` 替换成 `@`)
