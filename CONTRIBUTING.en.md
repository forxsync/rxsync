# Contributing to Rxsync

Briefly: how to report a problem and how to prepare a change to code or text.

## Questions and bug reports

- Questions and bug reports — the Discussions section of this repository (Issues and Pull requests are disabled).
- Please include the application version (shown in “About”), the device model and Android version, the steps that led to the problem, what you expected and what happened. If possible, attach a screenshot or the error text.
- Do not send passwords, keys, passphrases or your server addresses.

## Building

How to build the application and where the source code and executable files live — see [README.en.md](README.en.md), section “Building from source code”. You need JDK 17 and Android SDK: platform 37 and build-tools 36.0.0. NDK is only needed to rebuild `librsync.so` and `librxssh.so`.

## Checks before submitting a change

From the project root:

```
python3 tools/check_versions.py
python3 tools/check_docs.py
python3 tools/check_native_sha256.py
python3 tools/check_texts.py
./gradlew :app:testDebugUnitTest :app:lintRelease
```

Gradle dependencies are verified by checksums in `gradle/verification-metadata.xml`: if the build finds no matching entry in the file or a checksum does not match, it stops. After adding or updating a dependency in `app/build.gradle`, update the file (it only gains entries):

```
./gradlew --write-verification-metadata sha256 assembleDebug testDebugUnitTest
```

and include it in your change.

`check_versions.py` reports where the version in the documentation differs from `app/build.gradle`; `check_docs.py` checks links in the READMEs and guides; `check_native_sha256.py` checks that the executable files in `jniLibs` have not changed; `check_texts.py` checks that code and documentation contain no internal notes. If you edited `docs/`, regenerate the guides in `app/src/main/assets` with `tools/make_guide_txt.py` (see README).

`tools/run_rxssh_asan.sh` checks `rxssh` under AddressSanitizer: it builds `rxssh` and the driver `tools/rxssh_asan_test.c` for x86_64 (requires NDK r23b) and runs it via adb on an emulator with the x86_64 ABI. The driver checks 10 scenarios (header, arguments, socket name and token limits, no server, non-blocking stdin, fuzzing); AddressSanitizer messages count as a failure. On the emulator AddressSanitizer sometimes crashes at start-up before `main`; the driver then reruns the scenario, which is not an `rxssh` failure.

## How the code is organised (briefly)

- Calculations, parsing and rules that do not need Android live in separate objects (`LangPick`, `HostSpec`, `ArchivePaths`, `FtpParsers`, `ProfileSlots`, `ProfileForm`, `RsyncArgs`) with JVM tests; a screen only fills in values and shows the result.
- One method — one task; a large screen is assembled from parts (`view_profile_*.xml` blocks, separate section classes), not from a single thousand-line method.
- Errors are not swallowed: `Diag.warn` or a message to the user.
- Secrets (passwords, keys, passphrases) — not in `String` where `CharArray`/`ByteArray` can be used; wiped after use and never written to the log or to file names.
- Interface strings — resources only (`values`, `values-en`, `values-zh`), all three languages in one change. The string in the application and the text in the guide must match; when changing text, update the “i” tips, the guides ×3 and `guide-*.txt`.
- The RXSE1 archive format and the `.rxsb` backup format do not change: compatibility comes first.

## License

The project is distributed under GPL-3.0-only (see [LICENSE](LICENSE) and [NOTICE.en.md](NOTICE.en.md)); changes are distributed under the same terms. The Rxsync source code was created with the help of AI assistants; the author sets the requirements and maintains the project.
