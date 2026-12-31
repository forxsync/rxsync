Rxsync 是一款 Android 文件同步客户端（rsync、FTP/FTPS、SSH/SFTP）。
版权所有 (C) 2026 Rxsync contributors

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, version 3 of the License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program.  If not, see <https://www.gnu.org/licenses/>.

本文是 [NOTICE](NOTICE) 的中文译文。译文与俄文原文不一致时，以俄文原文为准。

许可证全文见 LICENSE（GPL-3.0-only，逐字取自 https://www.gnu.org/licenses/gpl-3.0.txt），
APK 中也有同一文本：assets/gpl-3.0.txt。

Rxsync 的源代码就在本仓库中：app/src/main/java（Kotlin）、app/src/main/cpp
（rxssh）、vendor/rsync（rsync 3.5.2 的源代码，见第 1 项）、tools（构建脚本）。

APK 中包含的第三方组件
======================

1. rsync（APK 中 lib/<abi>/ 文件夹里的可执行文件 librsync.so，版本 3.5.2）
   许可证：GNU GPL v3 或更高版本（GPL-3.0-or-later）。
   源代码：https://download.samba.org/pub/rsync/src/rsync-3.5.2.tar.gz
   （2026 年 11 月 4 日发布，sha256 a10d591825251e070f74c98df3daad195def4ed81b4a2de16169026aea33f6c8）。
   该源代码的副本包含在 Rxsync 仓库中：vendor/rsync。
   该可执行文件由 Rxsync 从这份源代码用 NDK r23b（clang 12，API 21）构建：
   脚本 tools/build_rsync.sh。构建中只有 arm64-v8a 架构
   （不使用 x86 和 x86_64）。
   在 vendor/rsync 中为源代码添加了 config.h（适用于 Android 的配置）以及构建时
   生成的文件；在 log.c（filtered_char_len）中有一处修改：使用 -8 选项时文件名的
   高位字节（0x80–0x9F）不再转义，这正是该选项所承诺的行为（在没有 mbrtowc 的构建中
   上游总是转义它们，日志中的俄文名称会变成 \#ooo）。

2. rxssh（APK 中 lib/<abi>/ 文件夹里的可执行文件 librxssh.so）——Rxsync 项目的辅助程序，
   属于 Rxsync 源代码（app/src/main/cpp/rxssh.c），许可证与项目相同，为 GPL-3.0-only。
   由脚本 tools/build_helper.sh 构建。rsync 经 SSH 的传输：rsync 通过 -e 启动 rxssh，
   rxssh 使用一次性令牌连接应用内部的本地套接字（AF_UNIX），应用则向服务器打开
   SSH exec 通道并代理 rsync 的数据流。

3. sshj 0.50.0（net.schmizz.sshj、com.hierynomus.sshj）——Java 的 SSH/SFTP 客户端
   版权所有 (C) Jeroen van Erp 和 sshj 项目贡献者。
   许可证 Apache License 2.0：https://www.apache.org/licenses/LICENSE-2.0
   源代码：https://github.com/hierynomus/sshj（标签 v0.50.0）。
   同时提供的还有：slf4j-api 和 slf4j-nop（版权所有 QOS.ch，MIT 许可证，
   https://www.slf4j.org/）以及 asn-one（版权所有 Jeroen van Erp，Apache License 2.0）。
   用于 SFTP 文件夹浏览和 rsync 经 SSH。
   sshj 库的文件未作修改。

4. smbj 0.15.0（com.hierynomus.smbj）——Java 的 SMB2/SMB3 客户端库
   版权所有 (C) Jeroen van Erp 和 smbj 项目贡献者。
   许可证 Apache License 2.0：https://www.apache.org/licenses/LICENSE-2.0
   源代码：https://github.com/hierynomus/smbj（标签 v0.15.0）。
   同时提供的还有：asn-one（版权所有 Jeroen van Erp，Apache License 2.0）
   和 mbassador 1.3.2（版权所有 Benjamin Diedrichsen，MIT 许可证，
   https://github.com/bennidi/mbassador）；slf4j-api 和 BouncyCastle 见上文。
   用于通过 SMB/CIFS 浏览共享和执行文件操作。
   smbj 库文件未作修改。

5. AndroidX（AppCompat、RecyclerView、Core 等）
   版权所有 (C) The Android Open Source Project / Google LLC。
   许可证 Apache License 2.0：https://www.apache.org/licenses/LICENSE-2.0

6. Kotlin 标准库、kotlinx.coroutines
   版权所有 (C) JetBrains s.r.o. 许可证 Apache License 2.0。

7. Bouncy Castle（bcprov-jdk18on、bcpkix-jdk18on、bcutil-jdk18on、bctls-jdk18on）1.87
   版权所有 (c) The Legion Of The Bouncy Castle Inc.
   许可证 Bouncy Castle Licence（类似 MIT）：https://www.bouncycastle.org/licence.html
   用于：Argon2id（在加密的设置导出和加密归档中从密码派生密钥）、Ed25519 密钥生成
   （SSH 密钥）、SSH 的密码学提供者（Ed25519、X25519、密钥解析）、ML-KEM-768（混合
   SSH 密钥交换 mlkem768x25519-sha256）和 sntrup761 / NTRU Prime（混合
   SSH 密钥交换 sntrup761x25519-sha512），以及 FTPS 的 TLS——提供者
   BCJSSE（bctls-jdk18on）：TLS 1.3/1.2，对旧服务器支持 TLS 1.1/1.0，
   在 TLS 1.3 中提供后量子混合 X25519MLKEM768。
   数据加密（AES-256-GCM）由 Android 自带功能（javax.crypto）完成。

项目作品
========

应用图标是为 Rxsync 项目原创的作品（branding/gen_rxsync.py）；
按项目许可证 GPL-3.0-only 分发。

加密强度
========

归档和备份使用对称加密：密钥由密码经 Argon2id（64 MiB，3 轮）派生，
数据使用 AES-256-GCM。格式中没有非对称算法，因此后量子解密（Shor 算法）
不适用。SSH 密钥交换是混合方式——mlkem768x25519-sha256
（ML-KEM-768 + X25519）或 sntrup761x25519-sha512（NTRU Prime + X25519），前提是
设备和服务器支持；否则使用 X25519。
FTPS 的密钥交换经 TLS：默认 TLS 1.3/1.2，配置文件中的「兼容模式」
只用 TLS 1.1/1.0；在 TLS 1.3 上提供混合 X25519MLKEM768，
前提是服务器支持。
