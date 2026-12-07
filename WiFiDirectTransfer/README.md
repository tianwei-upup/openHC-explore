# Magic9 与 Mate 40 Pro 双链路联调

荣耀 Magic9 运行 OpenHC 和传文件工具，Mate 40 Pro（HarmonyOS 4.2）使用系统 HiCar 和直连客户端。HiCar 走 Magic9 的个人热点，两个传文件应用走独立的 Wi‑Fi Direct 组。验收时，配对 P2P 和双向传文件期间，HiCar 画面都应持续刷新。

## 连接顺序

1. 在 Magic9 安装 OpenHC。先试 GitHub 发布的 0.3.0。若 HarmonyOS 4.2 无线连接失败，可试上游 README 提到的 LinkeZhang 分支。两版的签名不同，切换版本要卸载原包，原配对记录和设置会丢失。
2. 在 Magic9 打开个人热点。OpenHC 无线方式选「车机自带热点」，填个人热点的名称、密码和频段。让 Mate 40 Pro 完成无线 HiCar 配对，确认 Magic9 出现投屏画面。
3. 保持无线 HiCar 会话。Magic9 打开 `WiFiDirectTransfer.apk`，点「创建独立直连」。Mate 40 Pro 打开 `WiFiDirectMateClient.apk`，搜索 Wi-Fi Direct 设备并选择 Magic9。若弹出配对请求，在 Magic9 上确认。
4. 把 Magic9 显示的完整 `http://` 地址输入 Mate 40 Pro 的客户端，点「打开传文件页面」。Mate 40 Pro 发送后，在 Magic9 点「保存收到的文件」。Magic9 发送时先点「选择要发送的文件」，再在 Mate 40 Pro 的页面下载。
5. 先用小文件双向传一次，核对内容，并观察 HiCar 在配对和传输中是否持续刷新。客户端显示的原 WLAN 状态是辅助信息。若 HiCar 中途断开或回连，本次并发测试失败。

每个文件限 128 MiB。文件在直连网络内使用 HTTP 传输，通过每次创建时生成的随机链接访问。Magic9 收到的文件会暂存在应用缓存里，保存后才进入用户选定的目录。测试时保持工具运行，结束后关闭直连组。

## 导出日志

一次测试后保存以下三份文件。三份日志用于核对 P2P 建组、配对、原 WLAN 变化和 HiCar 会话事件的先后顺序。导出前保留本轮测试的日志，避免重复测试覆盖早期记录。

1. Magic9 的 OpenHC → 设置 → 诊断 → 导出诊断日志。
2. Magic9 的「Wi-Fi 直连传文件」→ 导出诊断日志，默认文件名为 `HiCar-P2P-Magic9.txt`。
3. Mate 40 Pro 的「HiCar 直连客户端」→ 导出诊断日志，默认文件名为 `HiCar-P2P-Mate40Pro.txt`。

两个自建应用的日志使用 UTC 时间，记录系统返回码和传输字节数，省略热点口令、传输链接、文件名和文件内容。HiCar 会话和投屏侧事件以 OpenHC 日志为准。下载日志记录服务端读出的字节数，Mate 40 Pro 上的实际落盘仍以浏览器下载结果和文件核对为准。

## 构建

在 Windows PowerShell 中运行 `build.ps1`，传入 Android SDK 的 API 34 `android.jar`、Build Tools 和 JDK 17 或以上。构建 Magic9 端需要 `-NanoHttpdJar` 指向 Maven Central 的 `org.nanohttpd:nanohttpd:2.3.1` JAR。构建 Mate 客户端时，`-ProjectDirectory` 指向 `MateClient`，`-Output` 指定 `WiFiDirectMateClient.apk`。可通过 `-D8Jar` 指定独立版本的 D8。本次使用 D8 9.5.34。脚本输出经过调试签名验证的 APK。

[OpenHC 官方发布](https://github.com/GGBondLab/OpenHC/releases/tag/v0.3.0) · [LinkeZhang 兼容分支](https://github.com/LinkeZhang/OpenHC/releases/tag/v-0.3.6-android6-v415) · [Android Wi-Fi Direct 文档](https://developer.android.com/develop/connectivity/wifi/wifip2p)
