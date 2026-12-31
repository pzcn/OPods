<p align="center">
  <img src="docs/images/opods.svg" width="104" alt="">
</p>
<h1 align="center">OPods</h1>
<p align="center">为 OPPO 和一加耳机打造的开源 Android 应用</p>
<p align="center">
  <a href="README.md">English</a> · <strong>简体中文</strong>
</p>

<p align="center">
  <a href="https://github.com/pzcn/OPods/actions/workflows/android.yml"><img src="https://github.com/pzcn/OPods/actions/workflows/android.yml/badge.svg?branch=main" alt="Android Build"></a>
  <a href="https://github.com/pzcn/OPods/actions/workflows/tests.yml"><img src="https://github.com/pzcn/OPods/actions/workflows/tests.yml/badge.svg?branch=main" alt="Tests"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--only-2563eb" alt="GPL-3.0-only"></a>
</p>

OPods 通过蓝牙直接连接耳机。你可以在手机上调整降噪与音效、切换多设备连接，还可以为每副耳机单独布置仪表盘。日常使用无需厂商账号、Root 或 Shizuku。

<p align="center">
  <img src="docs/images/compose-x3.png" width="31%" alt="Enco X3 仪表盘上的降噪控制和多设备连接">
  <img src="docs/images/compose-controls.png" width="31%" alt="Enco X3 控制页">
  <img src="docs/images/compose-clip2.png" width="31%" alt="深色模式下的 Enco Clip2 仪表盘">
</p>
<p align="center"><sub>截图来自 OPods 实际界面，使用 Enco X3 和 Clip2 的模拟数据与自定义卡片布局。</sub></p>

## 安装与连接

**Android 8.0 及以上 · ARM64**，支持简体中文和英语。

1. 打开[最新正式版](https://github.com/pzcn/OPods/releases/latest)，在 **Assets** 下下载并安装 ARM64 APK。[发布列表](https://github.com/pzcn/OPods/releases)中标有 **Pre-release** 的版本供尝鲜测试。
2. 在手机的系统蓝牙设置中配对并连接耳机。
3. 打开 OPods 的「我的耳机」，点「添加耳机」，按提示允许访问附近的设备，选择已配对的耳机。

候选版（如 `1.0.0-rc1`）与稳定版使用相同的包名和签名，建议升级前先备份。[开发包](https://github.com/pzcn/OPods/actions/workflows/android.yml?query=branch%3Amain)的文件名带有提交短哈希。以 `OPods-preview-` 开头的预览包可与正式应用共存。

[型号清单](docs/DEVICES.md) 收录了 92 个候选产品 ID。具体可用功能取决于型号、固件和耳机的实际响应。目前重点验证 Enco X3 和 Enco Clip2。

## 主要功能

- **仪表盘**　「听音与电量」卡片展示今日听音时长和左右耳、充电盒过去 24 小时的电量变化。点上下两区可分别查看详情，每副耳机可单独排卡。
- **声音与操控**　按机型调节降噪强度、通透模式、均衡器和空间音频，自定义耳机手势。
- **蓝牙音频**　Android 13 及以上可查看系统返回的 A2DP 编码。支持修改时，可为每副耳机保存参数并选择是否在重连时自动应用。优先使用已授权的 Shizuku，其次使用后台伴随。
- **系统快捷操作**　通过快捷设置磁贴、桌面小组件和通知控制耳机。Android 13 及以上可在授权 Shizuku 13+ 后向系统同步左右耳和充电盒电量，部分 Android 16 及以上系统还可以在蓝牙详情页直接控制耳机。
- **听音与姿态**　回看听音记录、定时播放白噪音，在支持的耳机上查看姿态统计和活动度记录。
- **主题与外观**　可选 Material 3 Expressive 或 Miuix，支持深浅色、自定义配色与应用图标。

## 数据与备份

设备设置和历史记录保存在手机上。OPods 可联网获取型号库、设备图片、模型和声音素材。本地 `.opods` 文件**未经加密**，请妥善保管。可选的 WebDAV 备份在手机上加密，仅在手动备份时上传。两种备份均不包含系统蓝牙配对密钥。

详细操作见[使用指南](docs/GUIDE.zh-CN.md)，包括后台伴随、查找耳机、卡片编辑和换机恢复。

## 参与开发

客户端使用 Kotlin 和 Jetpack Compose，通过 JNI 调用 Rust 协议核心。请先按[构建指南](docs/BUILD.md)配置工具链，再从仓库根目录执行以下命令。

```sh
rustup target add aarch64-linux-android
cargo test --workspace --locked
bash android/gradlew -p android :app:assembleDebug
```

[技术架构](docs/ARCHITECTURE.md) · [协议说明](native/README.md) · [开发进度](docs/STATUS.md) · [验收计划](docs/ROADMAP.md) · [功能待办](docs/TODO.md)

[反馈问题](https://github.com/pzcn/OPods/issues)时，请附耳机型号、固件版本、手机型号、Android 版本和复现步骤。分享日志前请移除蓝牙地址等个人信息。

## 许可与致谢

© PedroZ · [GPL-3.0-only](LICENSE)。[Android 依赖](licenses/android.txt)、[Rust 依赖](licenses/rust.txt)和 [Filament](licenses/filament.txt) 各自保留原有许可。

感谢 [HeyMelody for Windows](https://github.com/swift-lee/heymelody-windows)、[Miuix](https://github.com/compose-miuix-ui/miuix)、[PrismUI](https://github.com/chen08209/prism_ui) 及其 [Compose 移植版](https://github.com/xiaomianguan/prismui-compose)。OPods 是独立项目，与 OPPO、一加无隶属关系。商标及产品图片归各自权利人所有。
