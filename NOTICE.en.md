Rxsync is a file synchronization client for Android (rsync, FTP/FTPS, SSH/SFTP).
Copyright (C) 2026 Rxsync contributors

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, version 3 of the License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program.  If not, see <https://www.gnu.org/licenses/>.

This is an English translation of [NOTICE](NOTICE). If the translation and the
Russian text differ, the Russian text prevails.

The full license text is in LICENSE (GPL-3.0-only, verbatim from https://www.gnu.org/licenses/gpl-3.0.txt),
the same text in the APK: assets/gpl-3.0.txt.

The Rxsync source code is in this same repository: app/src/main/java (Kotlin), app/src/main/cpp
(rxssh), vendor/rsync (the source code of rsync 3.5.2, see item 1), tools (build scripts).

Third-party components included in the APK
==========================================

1. rsync (the executable file librsync.so in the APK folder lib/<abi>/, version 3.5.2)
   License: GNU GPL v3 or later (GPL-3.0-or-later).
   Source code: https://download.samba.org/pub/rsync/src/rsync-3.5.2.tar.gz
   (released on 4 November 2026, sha256 a10d591825251e070f74c98df3daad195def4ed81b4a2de16169026aea33f6c8).
   A copy of this source code is part of the Rxsync repository: vendor/rsync.
   The executable file is built for Rxsync from this source code with NDK r23b (clang 12, API 21):
   script tools/build_rsync.sh. The build contains the arm64-v8a architecture
   (x86 and x86_64 are not used).
   In vendor/rsync the source code has config.h (configuration for Android) and files
   created during the build added; in log.c (filtered_char_len) there is a change: with the -8 option
   the high bytes of names (0x80–0x9F) are not escaped, as this option promises (in a build
   without mbrtowc upstream always escaped them, and Russian names in the log turned into \#ooo).

2. rxssh (the executable file librxssh.so in the APK folder lib/<abi>/) — a helper program of the Rxsync project,
   part of the Rxsync source code (app/src/main/cpp/rxssh.c), license GPL-3.0-only, like the project.
   Built by the script tools/build_helper.sh. Transport of rsync over SSH: rsync starts rxssh
   with -e, rxssh connects to a local socket (AF_UNIX) inside the application with a one-time
   token, and the application opens an SSH exec channel to the server and proxies the rsync streams.

3. sshj 0.50.0 (net.schmizz.sshj, com.hierynomus.sshj) — an SSH/SFTP client for Java
   Copyright (C) Jeroen van Erp and the sshj project contributors.
   License Apache License 2.0: https://www.apache.org/licenses/LICENSE-2.0
   Source code: https://github.com/hierynomus/sshj (tag v0.50.0).
   Shipped with it: slf4j-api and slf4j-nop (Copyright QOS.ch, MIT license,
   https://www.slf4j.org/) and asn-one (Copyright Jeroen van Erp, Apache License 2.0).
   Used for SFTP folder browsing and rsync over SSH.
   The files of the sshj library were not modified.

4. smbj 0.15.0 (com.hierynomus.smbj) — an SMB2/SMB3 client library for Java
   Copyright (C) Jeroen van Erp and the smbj project contributors.
   License Apache License 2.0: https://www.apache.org/licenses/LICENSE-2.0
   Source code: https://github.com/hierynomus/smbj (tag v0.15.0).
   Supplied with it: asn-one (Copyright Jeroen van Erp, Apache License 2.0)
   and mbassador 1.3.2 (Copyright Benjamin Diedrichsen, MIT license,
   https://github.com/bennidi/mbassador); slf4j-api and BouncyCastle are listed above.
   Used for browsing shares and file operations over SMB/CIFS.
   The smbj library files were not modified.

5. AndroidX (AppCompat, RecyclerView, Core and others)
   Copyright (C) The Android Open Source Project / Google LLC.
   License Apache License 2.0: https://www.apache.org/licenses/LICENSE-2.0

6. Kotlin standard library, kotlinx.coroutines
   Copyright (C) JetBrains s.r.o. License Apache License 2.0.

7. Bouncy Castle (bcprov-jdk18on, bcpkix-jdk18on, bcutil-jdk18on, bctls-jdk18on) 1.87
   Copyright (c) The Legion Of The Bouncy Castle Inc.
   License Bouncy Castle Licence (MIT-like): https://www.bouncycastle.org/licence.html
   Used for: Argon2id (key derivation from the password in the encrypted export of settings
   and in the encrypted archive), Ed25519 key generation (SSH keys), the cryptography
   provider for SSH (Ed25519, X25519, key parsing), ML-KEM-768 (hybrid
   SSH key exchange mlkem768x25519-sha256) and sntrup761 / NTRU Prime (hybrid
   SSH key exchange sntrup761x25519-sha512), as well as TLS for FTPS — the
   BCJSSE provider (bctls-jdk18on): TLS 1.3/1.2, for older servers TLS 1.1/1.0,
   in TLS 1.3 the post-quantum hybrid X25519MLKEM768.
   Data encryption (AES-256-GCM) is done by Android tools (javax.crypto).

Works of the project
====================

The application icon is an original work for the Rxsync project (branding/gen_rxsync.py);
it is distributed under the project license GPL-3.0-only.

Encryption strength
===================

Archives and backups are encrypted symmetrically: the key is derived from the password via
Argon2id (64 MiB, 3 passes), the data — AES-256-GCM. There are no asymmetric algorithms
in the format, so post-quantum decryption (Shor's algorithm) does not apply to them.
SSH key exchange is hybrid — mlkem768x25519-sha256
(ML-KEM-768 + X25519) or sntrup761x25519-sha512 (NTRU Prime + X25519), if the device
and the server support them; otherwise — X25519.
In FTPS the key exchange runs over TLS: TLS 1.3/1.2 by default, the compatibility mode
in the profile — TLS 1.1/1.0 only; on TLS 1.3 the hybrid X25519MLKEM768 is offered
if the server supports it.
