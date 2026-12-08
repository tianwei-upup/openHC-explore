# Magic4 与 Mate 60 Pro 的 HiCar 和文件通路复测

2026 年 12 月 8 日，北京时间。荣耀 Magic4（MagicOS 9、Android 15）运行 OpenHC，Mate 60 Pro（HarmonyOS 7.0、API 26）发起系统 HiCar。测试期间临时停用荣耀端与 OpenHC 冲突的 Nearby 服务，结束后恢复。

## 实测结果

| 接收端与模式 | 实际网络 | 双向传输 | 画面 |
| --- | --- | --- | --- |
| OpenHC 0.3.0，车机开热点 | `wlan2`，2412 MHz | 各 32 KiB，内容校验通过 | PLAY 已确认，仍在等待首帧 |
| LinkeZhang 0.3.6-android6（415），车机开热点 | `wlan2`，2412 MHz | 等待 Mate 接入控制端口超时 | 未进入视频阶段 |
| LinkeZhang 0.3.6-android6（415），「5 GHz 直连」 | HiCar 自建 `p2p0`，实际 2437 MHz | Mate 扫码入组，双向各 32 KiB，内容校验通过 | PLAY 已确认，仍在等待首帧 |

Mate 使用系统扫一扫读取当次连接二维码并确认连接，组参数由 HiCar 协商。文件探针的网页链接单独打开。探针只绑定荣耀已建立的 HiCar 接口 IPv4。Mate 浏览器逐字节比较下载样本，荣耀逐字节校验上传样本并记录 SHA-256。USB 用于设备操作和日志采集，传输时没有端口转发。真实文件选择、下载落盘和连续画面并发仍待验证。

## 独立 Wi-Fi Direct 建组

在官方版的热点会话内运行 WiFiDirectTransfer，「创建独立直连」使 Magic4 先关闭 HiCar 的热点，再启动新的 P2P 组。原会话在 Mate 有机会加入新组之前已经结束。

| 时间 | 观察 |
| --- | --- |
| 建组前 | Wi-Fi 框架判断传文件应用无法取得额外 DIRECT 接口。以系统 shell 身份预检时，结果显示创建 DIRECT 将移除 OpenHC 使用的 AP。 |
| 09:38:00.105 | SoftAP 记录 `CMD_INTERFACE_DOWN`。 |
| 09:38:00.453 | OpenHC 控制连接报 `Software caused connection abort`，会话退出。 |
| 09:38:00.565 | 系统记录 `p2p0 ready`，随后传文件工具显示组已就绪。 |

这个接口互斥结论适用于 Magic4 的本地热点模式。[Magic9 与 Mate 40 Pro 的旧记录](field-test-2026-12-07.md)中，HiCar 在第二组入组超时时仍在线，超时原因尚未查明。华为在 HarmonyOS 5 起移除了系统 WLAN 直连分享入口，本仓库的 Mate 客户端为 Android APK。此轮未在 Mate 60 Pro 上发起第二组的独立入组。 [华为 WLAN 直连说明](https://consumer.huawei.com/cn/support/content/zh-cn00940322/)

## 复用 HiCar 直连组

兼容版在 09:46:37 启动 HiCar 自身的 `p2p0`，按系统回报的实际频率 2437 MHz 协商。Mate 在 09:46:38 连到了车机控制端口，并于 09:47:31 完成两个方向的测试传输。

| 方向 | 字节数 | SHA-256 |
| --- | ---: | --- |
| 荣耀 → Mate | 32768 | `743ef50a8a4a07d90d4c32f7dde33651e46a071611afd4c215684465a46fd45c` |
| Mate → 荣耀 | 32768 | `f083924ba6bd6bb4a6ba8709a45689d207fcd50a0a34f670da7270a5fa7bb719` |

官方版热点模式也通过了同样的样本校验。探针见[构建和操作步骤](../WiFiDirectTransfer/README.md#复用-hicar-链路的双向探针)。

## 首帧状态

两版均在 `PlayAccepted` 后收到四条未处理的 DMSDP `module=1, type=17` 消息，其中两个 JSON 负载含 `cmdId` 1、2 和 `version` 2.0。视频统计持续记录输入和解码为 0。该现象与上游公开记录一致，`type=17` 的处理与开始推流之间的因果关系仍待确认。 [OpenHC #132](https://github.com/GGBondLab/OpenHC/issues/132)

测试后关闭会话、P2P 组和临时 HTTP 服务，并恢复荣耀端 Nearby。荣耀保留兼容版和本轮验证的直连设置。
