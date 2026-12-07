# OpenHC Explore

用于验证安卓设备模拟 HiCar 车机时，能否在无线投屏期间通过独立的 Wi-Fi Direct 链路双向传文件。

- [OpenHC 源码](OpenHC/README.md)是 [GGBondLab/OpenHC 的公开快照](https://github.com/GGBondLab/OpenHC/tree/5acc74f776ae577ac8b395c74a9bcb78cc89f11e)，保留上游 GPL-3.0 许可证。构建无线 HiCar 接收端时，按上游说明准备连接参数。也可以直接用 [官方发布的 APK](https://github.com/GGBondLab/OpenHC/releases/tag/v0.3.0) 或 [LinkeZhang 兼容版 APK](https://github.com/LinkeZhang/OpenHC/releases/tag/v-0.3.6-android6-v415)。
- [Wi-Fi Direct 传文件](WiFiDirectTransfer/README.md)包含组主端、手机客户端、构建脚本和三份诊断日志的导出步骤。组主端与 OpenHC 一起装在接收设备上，客户端装在发起 HiCar 的设备上。

在荣耀 Magic9 超能版与 Mate 40 Pro（HarmonyOS 4.2）上，两台设备可以同时维持 Magic9 的热点连接和独立 Wi-Fi Direct 组。独立 P2P 双向测试文件通过了 SHA-256 校验。本次测试的无线 HiCar 握手在官方版和兼容版均报 Nearby `4000`，仍需用其他设备确认投屏和文件传输能否同时运行。
