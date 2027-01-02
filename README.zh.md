# Rxsync

Android 文件同步客户端：配置文件中包含设备与服务器上的文件夹，支持 rsync、FTP/FTPS、SSH/SFTP。使用 Kotlin 编写。本项目免费开源，许可证为 GPL-3.0-only。

界面和指南语言：русский、English、简体中文。[Русская версия](README.md) · [English version](README.en.md)

**当前版本：0.9.4-beta（versionCode 201）。** 这是测试版，以 GitHub Releases 预发布形式发布。

## 功能

- 配置文件：通过 rsync（守护进程或经 SSH）同步；通过 FTP/FTPS（含匿名）、SFTP、SMB（SMB2/3）或 rsync 守护进程浏览服务器文件夹。
- SMB/CIFS：Windows 和 Samba 共享——文件夹浏览和文件操作、SMB3 加密、按 NetBIOS（UDP 137）和端口 445 在局域网中搜索。
- 文件选择与预览：配置文件中的掩码过滤器、大小选项 `--max-size` 和 `--min-size`、计划预览（「将传输」、「将删除」）、`--delete` 的大批删除保护。
- 启动条件与外部启动：「仅在充电时」、电量阈值和流量节省；配置文件的快捷方式、快速设置磁贴以及供其他应用使用的 Intent（仅在开启「允许外部启动」复选框时接受，默认关闭）。
- 文件夹浏览中的文件操作：复制、「剪切」和「粘贴」（共用剪贴板）、删除和重命名——在设备和服务器上均可（FTP/FTPS、SFTP、SMB）。
- 回收站：删除的对象移到配置文件夹（设备上为共享存储最上层文件夹）中的隐藏文件夹 `.rxsync-trash`，有「回收站」窗口可恢复，保留 1–30 天，以及 rsync 的「备份文件夹」选项。
- 通过 SSH 使用 rsync：使用 `rxssh` 和 SSH 客户端 sshj；SSH 密钥——导入 OpenSSH/PEM/PuTTY 以及创建 Ed25519 密钥；服务器密钥校验（TOFU）并维护受信任密钥列表。
- 计划任务：设置中的统一时间和每个配置文件自己的计划；在重启、应用更新、时区变更和时间变更后重新安排。
- 关联（中转）配置文件：用两个配置文件完成“设备 → 本地文件夹 → 服务器”的同步。
- 归档加密：RXSE1 格式（Argon2id、AES-256-GCM），说明见 [docs/归档格式.md](docs/归档格式.md)；解密脚本：[tools/rxsync-decrypt.py](tools/rxsync-decrypt.py)。
- 应用设置和配置文件设置的导出和导入：不加密的 `.json` 文件，或用密码加密的 `.rxsb`（JSON）文件。
- 从归档恢复加密数据，包括从配置文件菜单恢复；查看归档内容并有选择地恢复已标记的文件。
- 安全性：归档和备份使用 Argon2id + AES-256-GCM，SSH 密钥交换为混合方式（ML-KEM-768 或 NTRU Prime）；详见 [NOTICE.zh.md](NOTICE.zh.md)。
- 外观：浅色和深色主题、“跟随系统”、预设主题、简洁视图和“终端”主题。
- 同步进度和结果的系统通知，以及后台运行。

## 系统要求

- Android 8.0（API 26）及以上；构建面向 arm64-v8a 手机。
- 手机上需要文件访问权限；首次启动时，如果后台运行受限，应用会说明如何关闭电池限制。

## 安装

- 已构建的安装包见 Releases 页面：`rxsync-0.9.4-beta.apk`。
- 签名证书：CN=Rxsync，SHA-256 `5f29cf0a6ae861ec67fc2bba739b6326451f314c08c665fc759ba71d75ead65b`。
- 新版本覆盖安装旧版本；证书指纹必须与上述一致。

## 从源代码构建

应用的完整源代码就在本仓库中：`app/src/main/java`（Kotlin）、`app/src/main/cpp`
（rxssh）、`app/src/main/jniLibs/arm64-v8a`（已构建好的可执行文件 `librsync.so` 和
`librxssh.so`，构建时由它们放入 APK）、`app/src/main/assets`（指南文本和许可证）、
`vendor/rsync`（rsync 3.5.2 源代码，来自 https://download.samba.org/pub/rsync/src/rsync-3.5.2.tar.gz）。

构建应用需要 JDK 17（目标字节码版本为 11）和 Android SDK（platform 37 和 build-tools 36.0.0）。
构建应用不需要 NDK——可执行文件已在 `jniLibs` 中。只有用 `tools/build_rsync.sh` 和
`tools/build_helper.sh` 重新构建它们时才需要 NDK。

1. 签名（可选，但没有它生成的 APK 未签名，无法覆盖安装到已安装的应用上）。在项目根目录
   创建 `keystore.properties` 文件，或用环境变量指定其路径：

```
export RXSYNC_KEYSTORE_PROPS=/path/to/keystore.properties
```

   文件内容：`storeFile`、`storePassword`、`keyAlias`、`keyPassword`。

2. 构建应用（Windows 下用 `gradlew.bat` 代替 `./gradlew`）：

```
export JAVA_HOME=/path/to/jdk-17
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
`app/src/main/cpp/rxssh.c`；脚本会把结果复制到 `app/src/main/jniLibs/arm64-v8a/`（文件 `librsync.so` 和 `librxssh.so`：
系统会这样解压它们，因此可以在 Android 10 及更高版本上运行；符号表已用 `strip` 删除——
文件更小，不影响运行）。
在 x86_64 主机上 NDK 工具直接运行；在其他主机（例如 arm64）上需要 qemu-user 和变量
`QEMU`。

## 第三方组件和许可证

完整列表见 [NOTICE.zh.md](NOTICE.zh.md)。简要如下：

- rsync 3.5.2 — GNU GPL v3 或更高版本（GPL-3.0-or-later）；由 rsync 3.5.2 源代码构建（https://download.samba.org/pub/rsync/src/rsync-3.5.2.tar.gz）。
- sshj 0.50.0（slf4j、asn-one）— Apache License 2.0 / MIT。
- smbj 0.15.0（mbassador、asn-one）— Apache License 2.0 / MIT。
- AndroidX — Apache License 2.0。
- Kotlin 标准库、kotlinx.coroutines — Apache License 2.0。
- Bouncy Castle 1.87 — Bouncy Castle Licence；包括 FTPS 所用 TLS（BCJSSE）。

项目许可证文本见 [LICENSE](LICENSE)（GPL-3.0-only），也可在应用中查看：“关于” → “打开许可证文本”。

## 用户指南

指南可在应用中查看（“关于” → “用户指南”），也可查阅以下文件：

- [docs/Руководство-пользователя.md](docs/Руководство-пользователя.md)（俄语）；
- [docs/User-guide.md](docs/User-guide.md)（英语）；
- [docs/用户指南.md](docs/用户指南.md)（简体中文）。

## 捐赠（仅在英语和中文界面显示）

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

如何构建项目、提交前运行哪些检查以及代码约定——见 [CONTRIBUTING.zh.md](CONTRIBUTING.zh.md)。

Rxsync 的源代码是借助 AI 助手编写的。作者确定需求并维护项目。

## 隐私

本应用不收集也不发送任何数据：没有分析、跟踪器、广告和错误报告收集。密码、SSH 密钥、服务器地址和配置文件数据仅保存在设备上，并且只发送到用户自己配置的服务器——否则无法同步文件。同步日志保存在设备上。应用仅为自身工作请求权限：文件访问、网络、Wi-Fi（检查网络和发现本地网络中的服务器）、位置（选择“仅指定 SSID”时 Android 需要它来读取 Wi-Fi 网络名称）、通知、后台运行。
