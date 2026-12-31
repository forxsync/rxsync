# 参与 Rxsync 项目

简要说明：如何报告问题，以及如何准备代码或文本的修改。

## 问题与错误报告

- 问题和错误报告请提交到本仓库的 Discussions 区（Issues 和 Pull requests 已关闭）。
- 请注明应用版本（可在“关于”中查看）、设备型号和 Android 版本、出现问题的操作步骤、预期结果和实际结果。如有，请附上截图或错误文本。
- 请不要发送密码、密钥、口令以及自己的服务器地址。

## 构建

如何构建应用，以及源代码和可执行文件的位置——见 [README.zh.md](README.zh.md) 的“从源代码构建”一节。需要 JDK 17 和 Android SDK：platform 37 和 build-tools 36.0.0。只有在重新构建 `librsync.so` 和 `librxssh.so` 时才需要 NDK。

## 提交修改前的检查

在项目根目录执行：

```
python3 tools/check_versions.py
python3 tools/check_docs.py
python3 tools/check_native_sha256.py
python3 tools/check_texts.py
./gradlew :app:testDebugUnitTest :app:lintRelease
```

Gradle 依赖按 `gradle/verification-metadata.xml` 中的哈希值检查：如果构建在文件中找不到对应记录或哈希值不符，构建会停止。在 `app/build.gradle` 中添加或更新依赖后，请更新该文件（只会增加记录）：

```
./gradlew --write-verification-metadata sha256 assembleDebug testDebugUnitTest
```

并随修改一起提交。

`check_versions.py` 会指出文档中的版本与 `app/build.gradle` 不一致的位置；`check_docs.py` 检查 README 和用户指南中的链接；`check_native_sha256.py` 检查 `jniLibs` 中的可执行文件是否未变；`check_texts.py` 检查代码和文档中没有内部备注。如果修改了 `docs/`，请用 `tools/make_guide_txt.py` 重新生成 `app/src/main/assets` 中的用户指南（方法见 README）。

`tools/run_rxssh_asan.sh` 用于在 AddressSanitizer 下检查 `rxssh`：它为 x86_64 构建 `rxssh` 和驱动 `tools/rxssh_asan_test.c`（需要 NDK r23b），并通过 adb 在 x86_64 ABI 的模拟器上运行。驱动检查 10 个场景（报头、参数、套接字名称和令牌的长度限制、无服务器、非阻塞 stdin、模糊测试）；出现 AddressSanitizer 消息即视为失败。在模拟器上 AddressSanitizer 有时在进入 `main` 之前启动失败——此时驱动会重新运行该场景，这不是 `rxssh` 的错误。

## 代码约定（简要）

- 不需要 Android 的计算、解析和规则放在独立对象中（`LangPick`、`HostSpec`、`ArchivePaths`、`FtpParsers`、`ProfileSlots`、`ProfileForm`、`RsyncArgs`），并在 JVM 上测试；界面只负责填入数值和显示结果。
- 一个方法只做一件事；大型界面由若干部分组成（`view_profile_*.xml` 块、独立的区块类），而不是一个上千行的方法。
- 错误不会被悄悄吞掉：`Diag.warn` 或向用户显示消息。
- 密钥类数据（密码、密钥、口令）——能用 `CharArray`/`ByteArray` 的地方不用 `String`；用后擦除，不写入日志，也不写入文件名。
- 界面字符串——只放在资源中（`values`、`values-en`、`values-zh`），三种语言一次改齐。应用中的字符串与用户指南中的文本必须一致；修改文本时，同时更新“i”提示、三种语言的用户指南和 `guide-*.txt`。
- RXSE1 归档格式和 `.rxsb` 备份格式保持不变：兼容性优先。

## 许可证

项目以 GPL-3.0-only 分发（见 [LICENSE](LICENSE) 和 [NOTICE.zh.md](NOTICE.zh.md)）；修改以相同条件分发。Rxsync 的源代码是借助 AI 助手编写的；作者确定需求并维护项目。
