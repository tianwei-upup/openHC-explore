# OpenHC Explore

用于验证安卓设备模拟 HiCar 车机时，能否通过独立 Wi-Fi Direct 或复用 HiCar 已建立的链路双向传输。

- [OpenHC 源码](OpenHC/README.md)是 [GGBondLab/OpenHC 的公开快照](https://github.com/GGBondLab/OpenHC/tree/5acc74f776ae577ac8b395c74a9bcb78cc89f11e)，保留上游 GPL-3.0 许可证。构建无线 HiCar 接收端时，按上游说明准备连接参数。也可以直接用 [官方发布的 APK](https://github.com/GGBondLab/OpenHC/releases/tag/v0.3.0) 或 [LinkeZhang 兼容版 APK](https://github.com/LinkeZhang/OpenHC/releases/tag/v-0.3.6-android6-v415)。
- [Wi-Fi Direct 传文件](WiFiDirectTransfer/README.md)包含组主端、手机客户端、构建脚本和三份诊断日志的导出步骤。组主端与 OpenHC 一起装在接收设备上，客户端装在发起 HiCar 的设备上。

在荣耀 Magic9 超能版与 Mate 40 Pro（HarmonyOS 4.2）上，独立 P2P 双向测试文件通过了 SHA-256 校验。定位并临时停用 Magic9 的荣耀 Nearby 后，OpenHC 兼容版使用「车机开热点」完成了无线投屏。投屏期间 Magic9 能创建第二个 Wi-Fi Direct 组，Mate 两次入组都超时，文件传输阶段尚未验证。

在荣耀 Magic4 与 Mate 60 Pro（HarmonyOS 7.0）上，独立建组会使 Magic4 关闭 HiCar 热点。复用 HiCar 热点或 HiCar 自建的直连组均通过双向数据校验，连续画面仍受首帧问题影响。

- [Magic9 与 Mate 40 Pro 真机联调](docs/field-test-2026-12-07.md)
- [Magic4 与 Mate 60 Pro 文件通路复测](docs/field-test-2026-12-08.md)
- [小米 13 Ultra 与荣耀 Magic4：HiCar 三场景 DVR 视频传输](docs/field-test-2026-12-09.md)
