# Rxsync

A file sync client for Android: profiles with folders on the device and on a server, rsync, FTP/FTPS, SSH/SFTP. Written in Kotlin. The application is free and open source, licensed under GPL-3.0-only.

Interface and guide languages: русский, English, 简体中文. [Русская версия](README.md) · [中文版说明](README.zh.md)

**Current version: 0.9.4-beta (versionCode 201).** This is a beta: it is published as a GitHub Releases pre-release.

## Features

- Profiles: syncing over rsync (daemon or over SSH); browsing server folders over FTP/FTPS (including anonymous), SFTP, SMB (SMB2/3) or an rsync daemon.
- SMB/CIFS: Windows and Samba shares — folder browsing and file operations, SMB3 encryption, local network search over NetBIOS (UDP 137) and port 445.
- File selection and preview: mask filters in a profile, size options `--max-size` and `--min-size`, plan preview ("To transfer", "To delete"), mass-deletion guard for `--delete`.
- Launch conditions and external launch: "Charging only", battery level and data saver; profile shortcuts, Quick Settings tile and Intent for other apps (accepted only when "Allow external launch" is on, off by default).
- File operations in the folder browser: copy, “Cut” and “Paste” with a shared clipboard, delete and rename — on the device and on the server (FTP/FTPS, SFTP, SMB).
- Trash: deleted objects are moved to the hidden `.rxsync-trash` folder in the profile folder (on the device — in the top folder of shared storage), the “Trash” window with restore, retention 1–30 days, the rsync “backup folder” option.
- rsync over SSH: uses `rxssh` and the sshj SSH client; SSH keys — import of OpenSSH/PEM/PuTTY and Ed25519 key creation; server key verification (TOFU) with a trusted-key list.
- Schedule: a common time in Settings and an individual schedule per profile; the schedule is recalculated after reboot, app update, time zone change and time change.
- Linked (transit) profile: “device → local folder → server” sync using two profiles.
- Archive encryption: RXSE1 format (Argon2id, AES-256-GCM), described in [docs/Archive-format.md](docs/Archive-format.md); decryption script: [tools/rxsync-decrypt.py](tools/rxsync-decrypt.py).
- Export and import of application and profile settings: a `.json` file without encryption or an `.rxsb` (JSON) file encrypted with a password.
- Restoring encrypted data from an archive, including from the profile menu; viewing the archive contents and selective restore of marked files.
- Strength: archives and backups use Argon2id + AES-256-GCM, SSH key exchange is hybrid (ML-KEM-768 or NTRU Prime); details are in [NOTICE.en.md](NOTICE.en.md).
- Appearance: light and dark themes, “as in system”, a set of ready-made themes, a simple view and the “Terminal” theme.
- Notifications about sync progress and result, background work.

## Requirements

- Android 8.0 (API 26) or higher; the build is intended for arm64-v8a phones.
- File access permissions on the phone; on the first launch the application explains how to disable battery restrictions (if background work is restricted).

## Installation

- Ready builds are on the Releases page: `rxsync-0.9.4-beta.apk`.
- Signature: certificate CN=Rxsync, SHA-256 `5f29cf0a6ae861ec67fc2bba739b6326451f314c08c665fc759ba71d75ead65b`.
- A new version installs over the old one; the certificate fingerprint must match the one above.

## Building from source code

The full source code of the application is in this repository: `app/src/main/java`
(Kotlin), `app/src/main/cpp` (rxssh), `app/src/main/jniLibs/arm64-v8a` (the built executable
files `librsync.so` and `librxssh.so` put into the APK by the build), `app/src/main/assets`
(guide texts and licenses), `vendor/rsync` (the rsync 3.5.2 source code from https://download.samba.org/pub/rsync/src/rsync-3.5.2.tar.gz).

To build the application you need JDK 17 (the target bytecode version is 11) and the
Android SDK (platform 37 and build-tools 36.0.0). The NDK is not needed for the application build — the
executable files are already in `jniLibs`. The NDK is needed only to rebuild them with
`tools/build_rsync.sh` and `tools/build_helper.sh`.

1. Signing (optional, but without it the APK comes out unsigned, and it cannot be
   installed over the existing application). Create a `keystore.properties` file in the
   project root or set the path to it with an environment variable:

```
export RXSYNC_KEYSTORE_PROPS=/path/to/keystore.properties
```

   The file holds: `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.

2. Building the application (on Windows use `gradlew.bat` instead of `./gradlew`):

```
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleRelease
```

   The result is `app/build/outputs/apk/release/app-release.apk`.

3. Guide texts (if `docs/` was edited) are regenerated with
   `python3 tools/make_guide_txt.py docs/User-guide.md app/src/main/assets/guide-en.txt`
   (the same for `Руководство-пользователя.md` → `guide-ru.txt` and `用户指南.md` →
   `guide-zh.txt`).

Rebuilding the executable files (optional). You need Android NDK r23b (linux-x86_64);
the scripts take paths from the project root, the NDK directory is set by the `NDK`
variable:

```
NDK=/path/to/android-ndk-r23b tools/build_rsync.sh arm64-v8a
NDK=/path/to/android-ndk-r23b tools/build_helper.sh arm64-v8a
```

The rsync source code is taken from `vendor/rsync`, the file list from
`tools/rsync_files.txt`, rxssh from `app/src/main/cpp/rxssh.c`; the scripts copy the
result into `app/src/main/jniLibs/arm64-v8a/` (the files `librsync.so` and `librxssh.so`:
this way the system extracts them and they can be executed on Android 10 and later; their
symbol table is removed with `strip` — smaller files, execution is not affected). On an x86_64 host the NDK tools run
directly; on another host (for example, arm64) qemu-user and the `QEMU` variable are
needed.

## Third-party components and licenses

The full list is in [NOTICE.en.md](NOTICE.en.md). In brief:

- rsync 3.5.2 — GNU GPL v3 or later (GPL-3.0-or-later); built from the rsync 3.5.2 source code (https://download.samba.org/pub/rsync/src/rsync-3.5.2.tar.gz).
- sshj 0.50.0 (slf4j, asn-one) — Apache License 2.0 / MIT.
- smbj 0.15.0 (mbassador, asn-one) — Apache License 2.0 / MIT.
- AndroidX — Apache License 2.0.
- Kotlin standard library, kotlinx.coroutines — Apache License 2.0.
- Bouncy Castle 1.87 — Bouncy Castle Licence; including TLS for FTPS (BCJSSE).

The project license text is in [LICENSE](LICENSE) (GPL-3.0-only); it also opens in the application: “About” → “Open license text”.

## User guide

The guide is available in the application (“About” → “User guide”) and in the files:

- [docs/Руководство-пользователя.md](docs/Руководство-пользователя.md) (Russian);
- [docs/User-guide.md](docs/User-guide.md) (English);
- [docs/用户指南.md](docs/用户指南.md) (Simplified Chinese).

## Donation (English and Chinese interface only)

This project is free and open source. If you find it useful, you can make a voluntary, gratuitous donation.

<details>
<summary>Cryptocurrency (USDT, TRX, SOL, LTC)</summary>

Accepted: USDT (TRC-20) and TRX (Tron), SOL (Solana), LTC (Litecoin). Send only on the network listed next to the address — a wrong network means lost funds.

- USDT (TRC-20) / TRX — TRON network: `TNrajcnwWDD7g8DHn89s76hHxZpPSydaUY`
- SOL — Solana network: `JC1HU7M7GFrksSvPX48zU6jVr8vmXkUs5xdq95esKfDU`
- LTC — Litecoin network: `ltc1qjju8w5u0tgtxmtjal9fd4cd4j4ynn70dwdxdct`

</details>

## Author and feedback

Author: forxsync. Questions and bug reports — the Discussions section of this repository; please include the application version (shown in “About”) and, if possible, the steps that led to the problem.

How to build the project, which checks to run and what to follow in the code — see [CONTRIBUTING.en.md](CONTRIBUTING.en.md).

The Rxsync source code was created with the help of AI assistants. The author sets the requirements and maintains the project.

## Privacy

The application does not collect or send any data: there are no analytics, trackers, advertising or crash reports. Passwords, SSH keys, server addresses and profile data are stored only on the device and are sent only to the servers the user has configured — file syncing is impossible otherwise. The sync log is stored on the device. Permissions are requested only for the application's work: file access, network, Wi-Fi (network check and local network server discovery), location (Android requires it to read the Wi-Fi network name when “Only specified SSIDs” is selected), notifications, background work.
