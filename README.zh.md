# Rxsync

Android 文件同步客户端：配置文件中包含设备与服务器上的文件夹，支持 rsync、FTP/FTPS、SSH/SFTP。使用 Kotlin 编写。本项目免费开源，许可证为 GPL-3.0-only。

界面和指南语言：русский、English、简体中文。[Русская версия](README.md) · [English version](README.en.md)

**当前版本：0.8.78-beta（versionCode 108）。** 这是测试版，以 GitHub Releases 预发布形式发布。

## 功能

- 配置文件：通过 rsync、FTP/FTPS、匿名 FTP 上传和下载，浏览服务器文件夹。
- 通过 SSH 使用 rsync：使用 `rxssh` 和 SSH 客户端 sshj；SSH 密钥——导入 OpenSSH/PEM/PuTTY 以及创建 Ed25519 密钥；服务器密钥校验（TOFU）并维护受信任密钥列表。
- 计划任务：设置中的统一时间和每个配置文件自己的计划；在重启、应用更新、时区变更和时间变更后重新安排。
- 关联（中转）配置文件：用两个配置文件完成“设备 → 本地文件夹 → 服务器”的同步。
- 归档加密：RXSE1 格式（Argon2id、AES-256-GCM），说明见 [docs/Формат-архива.md](docs/Формат-архива.md)；解密脚本：[tools/rxsync-decrypt.py](tools/rxsync-decrypt.py)。
- 配置文件设置的导出和导入：`.rxsb` 文件（JSON），可用密码加密。
- 从归档恢复加密数据，包括从配置文件菜单恢复。
- 外观：浅色和深色主题、“跟随系统”、预设主题、简洁视图和“终端”主题。
- 同步进度和结果的系统通知，以及后台运行。

## 系统要求

- Android 8.0（API 26）及以上；构建面向 arm64-v8a 手机。
- 手机上需要文件访问权限；首次启动时，如果后台运行受限，应用会说明如何关闭电池限制。

## 安装

- 已构建的安装包见 Releases 页面：`rxsync-0.8.78-beta.apk`。
- 签名证书：CN=Rxsync，SHA-256 `5f29cf0a6ae861ec67fc2bba739b6326451f314c08c665fc759ba71d75ead65b`。
- 新版本可直接覆盖安装旧版本；新版本的证书指纹必须与上述一致。

## 从源代码构建

应用的完整源代码就在本仓库中：`app/src/main/java`（Kotlin）、`app/src/main/cpp`
（rxssh）、`app/src/main/assets`（已构建好的 rsync 和 rxssh 可执行文件、指南文本）、
`vendor/rsync`（rsync 3.1.1 源代码，仓库 `https://github.com/fengshaun/android_external_rsync`
的提交 `d0e3b12049e91c8502e1abb7b9adc90343e1a7ab`）。

构建应用需要 JDK 11 和 Android SDK（platform 28）；build-tools 由 Gradle 自行下载。
构建应用不需要 NDK——可执行文件已在 assets 中。

1. 签名（可选，但没有它生成的 APK 未签名，无法覆盖安装到已安装的应用上）。在项目根目录
   创建 `keystore.properties` 文件，或用环境变量指定其路径：

```
export RXSYNC_KEYSTORE_PROPS=/path/to/keystore.properties
```

   文件内容：`storeFile`、`storePassword`、`keyAlias`、`keyPassword`。

2. 构建应用（Windows 下用 `gradlew.bat` 代替 `./gradlew`）：

```
export JAVA_HOME=/path/to/jdk-11
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleRelease
```

   结果位于 `app/build/outputs/apk/release/app-release.apk`。

3. 指南文本（如果修改了 `docs/`）用
   `python3 tools/make_guide_txt.py docs/用户指南.md app/src/main/assets/guide-zh.txt`
   重新生成（`User-guide.md` → `guide-en.txt`、`Руководство-пользователя.md` →
   `guide-ru.txt` 同理）。

重新构建可执行文件（可选）。需要 Android NDK r23b（linux-x86_64）；脚本中的路径以项目
根目录为基准，NDK 目录由变量 `NDK` 指定：

```
NDK=/path/to/android-ndk-r23b tools/build_rsync.sh arm64-v8a
NDK=/path/to/android-ndk-r23b tools/build_helper.sh arm64-v8a
```

rsync 源代码取自 `vendor/rsync`，文件列表为 `tools/rsync_files.txt`，rxssh 取自
`app/src/main/cpp/rxssh.c`；脚本会把结果复制到 `app/src/main/assets/arm64-v8a/`。
在 x86_64 主机上 NDK 工具直接运行；在其他主机（例如 arm64）上需要 qemu-user 和变量
`QEMU`。

## 第三方组件和许可证

完整列表见 [NOTICE](NOTICE)。简要如下：

- rsync 3.1.1 — GNU GPL v3；由仓库 `github.com/fengshaun/android_external_rsync` 的源代码构建（Android 移植：Dylan Simon，之后为仓库所有者）。
- sshj 0.50.0（slf4j、asn-one）— Apache License 2.0 / MIT。
- AndroidX 和 Material Components — Apache License 2.0。
- Kotlin 标准库、kotlinx.coroutines — Apache License 2.0。
- Bouncy Castle 1.77 — Bouncy Castle Licence。

项目许可证文本见 [LICENSE](LICENSE)（GPL-3.0-only），也可在应用中查看：“关于” → “打开许可证文本”。

## 用户指南

指南可在应用中查看（“关于” → “用户指南”），也可查阅以下文件：

- [docs/Руководство-пользователя.md](docs/Руководство-пользователя.md)（俄语）；
- [docs/User-guide.md](docs/User-guide.md)（英语）；
- [docs/用户指南.md](docs/用户指南.md)（简体中文）。

## 捐赠

本项目免费开源。如果它对你有帮助，可以做一笔自愿的无偿捐赠。

<details>
<summary>加密货币（USDT、TRX、SOL、LTC）</summary>

接受：USDT（TRC-20）和 TRX（TRON）、SOL（Solana）、LTC（Litecoin）。请只通过地址旁标注的网络发送——网络错误将导致资金丢失。

- USDT (TRC-20) / TRX — TRON 网络：`TNrajcnwWDD7g8DHn89s76hHxZpPSydaUY`
- SOL — Solana 网络：`JC1HU7M7GFrksSvPX48zU6jVr8vmXkUs5xdq95esKfDU`
- LTC — Litecoin 网络：`ltc1qjju8w5u0tgtxmtjal9fd4cd4j4ynn70dwdxdct`

</details>

## 作者与反馈

作者：forxsync。问题和错误报告请提交到本仓库的 Discussions 区；请注明应用版本（可在“关于”中查看），并尽可能说明出现问题的操作步骤。

Rxsync 的源代码是在作者的指导下借助 AI 助手编写的。作者确定需求并维护项目。作者：forxsync。

## 隐私

本应用不收集也不发送任何数据：没有分析、跟踪器、广告和错误报告收集。密码、SSH 密钥、服务器地址和配置文件数据仅保存在设备上，并且只发送到用户自己配置的服务器——否则无法同步文件。同步日志保存在设备上。应用仅为自身工作请求权限：文件访问、网络、Wi-Fi（检查网络和发现本地网络中的服务器）、位置（选择“仅指定 SSID”时 Android 需要它来读取 Wi-Fi 网络名称）、通知、后台运行。
