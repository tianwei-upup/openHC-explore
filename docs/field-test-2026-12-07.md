# 无线 HiCar 与独立 Wi-Fi Direct 真机测试报告

测试日期为 2026 年 12 月 7 日，以下设备事件时间使用北京时间（UTC+8）。

**无线 HiCar 已成功投屏。** Magic9 自带的荣耀 Nearby 与 OpenHC 同时注册蓝牙服务 `FE35`。临时停用荣耀 Nearby 后，Mate 40 Pro 进入了 OpenHC 的蓝牙控制和认证通道。使用 OpenHC 的「车机开热点」后，Magic9 显示了 HiCar 画面。

**投屏期间的独立 P2P 传文件未通过。** Magic9 成功创建第二个 Wi-Fi Direct 组，Mate 40 Pro 能发现该组，两次入组都在约 30 秒后超时。测试期间 HiCar 保持在线，结束后仍能响应车机侧触控。因为 Mate 未入组，这一轮没有开始文件传输。

## 测试环境

| 项目 | 配置 |
| --- | --- |
| 接收设备 | 荣耀 Magic9 超能版，MagicOS，Android API 37 |
| 发起设备 | 华为 Mate 40 Pro，HarmonyOS 4.2，Android API 31 |
| OpenHC | 官方 0.3.0、LinkeZhang 0.3.6-android6（415） |
| 自建工具 | Magic9 端 1.2、Mate 客户端 1.1 |
| USB 用途 | 两台手机各自接电脑，用于 ADB 操作和取日志。HiCar 投屏和测试文件均走无线链路。 |

## 测试矩阵

| 场景 | 结果 | 观察 |
| --- | --- | --- |
| 独立 P2P，无 HiCar 会话 | 通过 | 双向各传一个测试文件，两份落盘文件的 SHA-256 均与源文件一致。Magic9 → Mate 通过浏览器下载了 36 字节，Mate → Magic9 通过 ADB 上传探针发送了 41 字节。Mate 侧浏览器上传界面仍待验证。 |
| Mate 先加入 Magic9 个人热点，再加入独立 P2P，无 HiCar 会话 | 入组通过 | 两条链路同时在线，Mate 客户端记录 `wlan_loss_seen=false`。此轮用于验证建链顺序，文件校验来自上一轮。 |
| 荣耀 Nearby 运行时，启动无线 HiCar | 失败 | 官方版和兼容版均能让手机发现车机。OpenHC 已监听，配对请求进入荣耀 Nearby 的服务端，Mate 报 Nearby `4000`。 |
| 临时停用荣耀 Nearby，OpenHC 用「车机自带热点」 | 蓝牙通过，Wi-Fi 阶段失败 | 蓝牙加密握手和 PIN 认证通过。首轮 OpenHC 公布 5745 MHz，实际热点为 2437 MHz。随后将 OpenHC 调到 2.4 GHz，并让 Mate 预先接入个人热点，HiCar 仍在数据通道建立前断开。 |
| 临时停用荣耀 Nearby，OpenHC 用「车机开热点」 | 无线投屏通过 | 在兼容版上显示 HiCar 桌面，车机侧触控能切换到 HiCar 应用列表。 |
| 上述 HiCar 会话在线时，另建 Wi-Fi Direct | 入组失败 | Magic9 建组成功。Mate 的两次请求均获系统受理，随后超时。第二次日志还记录了系统 P2P 失败事件。两次尝试后投屏仍可交互。 |

## 关键日志

以下摘录省略了设备地址、进程 ID、联机凭据和与判断无关的内容。完整诊断来自本次两台真机，保存在本地。

| 时间 | 摘录 | 含义 |
| --- | --- | --- |
| 22:45:52–22:45:53 | Magic9 `RFCOMM NearbyServerSocket` 通道 9 短暂连入；Mate `CreateSocketListenerTransport:errorCode = 4000` | 配对时 Mate 打到了荣耀 Nearby 的蓝牙端点。兼容版 OpenHC 当时在另一通道监听。 |
| 23:24:20 | 停用前荣耀 Nearby 有 `FE35` 服务端记录；停用后其 GATT 注册数为 0，OpenHC 在通道 17 监听 | 停用变更已在 Magic9 上生效。 |
| 23:26:22–23:26:23 | `PhoneBluetoothConnected` → `BluetoothHandshakeCompleted` → `Authenticated(PIN_PAIRING)` | 同一对设备越过此前的蓝牙连接失败。 |
| 23:29–23:31 | `DataChannelNegotiated(2437 MHz)` → `ConnectionInfoSent` → Wi-Fi 数据通道建立前断开 | 调整为实际热点频段后，「车机自带热点」仍未完成数据通道建立。 |
| 23:34 起 | Magic9 显示 HiCar 投屏画面 | 兼容版切到「车机开热点」后建立了无线投屏。 |
| 23:36:59–23:37:29 | `p2p_connect_accepted` → `p2p_connect_timeout` | 第一次独立 P2P 入组超时。 |
| 23:37:56–23:38:27 | `stage=13, errorCode=1, subErrorCode=-1` → `p2p_connect_timeout` | 第二次入组失败。当前日志能定位到 P2P 入组阶段，具体系统原因仍待确认。 |

测试后关闭了测试 P2P 组，将 `com.hihonor.nearby` 恢复到原启用状态。恢复后现有 HiCar 会话仍可通过触控切换页面。本轮只验证了已建立的会话能继续工作，恢复后新建会话的表现仍待验证。

## 换设备复测

1. 保留 Mate 40 Pro，只更换运行 OpenHC 的接收端。先建立无线 HiCar 基线，记录接收端型号、Android 版本、OpenHC 版本和热点模式。
2. 如果手机能发现车机，但配对失败，从接收端的蓝牙诊断检查 `FE35` 注册者、RFCOMM 通道和实际接受连接的服务。只有证据指向同一个冲突包时，才在接收端临时停用它。
3. 确认 OpenHC 已出画面，再启动独立直连。记录接收端是否成功建组、发起端是否入组、原 WLAN 是否变化，以及 HiCar 是否重连。
4. 入组后双向传测试文件，比较两端 SHA-256，并确认投屏画面在传输期间持续更新或响应操作。三份日志的导出顺序见[传文件工具的日志说明](../WiFiDirectTransfer/README.md#导出日志)。

本次仅在 Magic9 上处理 `com.hihonor.nearby`。确认设备和包名后，可按下例核对状态并做临时测试。恢复命令所用的 `default-state` 对应本次记录到的原状态 `enabled=0`。

```powershell
adb -s $ReceiverId shell dumpsys bluetooth_manager | Select-String 'fe35|NearbyServerSocket|RFCOMM.*OpenHC'
adb -s $ReceiverId shell dumpsys package com.hihonor.nearby | Select-String '^\s+User 0:'
adb -s $ReceiverId shell pm disable-user --user 0 com.hihonor.nearby
# 完成测试后将接收端恢复至本轮记录的默认启用状态。
adb -s $ReceiverId shell pm default-state --user 0 com.hihonor.nearby
```

## ADB 上传探针

探针在 Mate 的 Android 环境里打开到 Wi-Fi Direct 组主的 TCP 连接。ADB 用来启动探针；探针读取 Mate 上已有的测试文件，再通过传文件页面对应的上传接口发送。先在 Magic9 创建直连，再用 Mate 客户端入组。将 `$TransferUrl` 设为 Magic9 上显示的完整临时地址，并在 Mate 的 `Download` 目录放置一个名为 `openhc-test-mate.txt` 的测试文件。

```powershell
$Probe = Join-Path $env:TEMP 'openhc-p2p-probe'
New-Item -ItemType Directory -Force $Probe | Out-Null
javac --release 8 -d $Probe .\WiFiDirectTransfer\tools\P2PUploadProbe.java
java -cp $D8Jar com.android.tools.r8.D8 --min-api 29 --output "$Probe\p2p-upload-probe.jar" "$Probe\P2PUploadProbe.class"
adb -s $MateId push "$Probe\p2p-upload-probe.jar" /data/local/tmp/p2p-upload-probe.jar
adb -s $MateId shell "CLASSPATH=/data/local/tmp/p2p-upload-probe.jar app_process /data/local/tmp P2PUploadProbe '$TransferUrl' /sdcard/Download/openhc-test-mate.txt"
```

收到 `UPLOAD_OK` 后，在 Magic9 应用里保存文件，再核对两端 SHA-256。探针用于验证数据通路，浏览器文件选择和上传交互单独验证。
