#!/bin/bash
# Сборка rxssh с AddressSanitizer и прогон под драйвером tools/rxssh_asan_test.c.
#
# Пути по умолчанию — от корня проекта; их можно переопределить переменными окружения:
#   NDK — каталог NDK r23b (linux-x86_64), по умолчанию $HOME/android-ndk-r23b
#   OUT — куда класть собранное, по умолчанию build/native/asan
#   ADB — команда adb, по умолчанию adb (можно "adb -s emulator-5554")
#
# Собирается только x86_64 (образ Android для эмулятора): ASan из NDK r23b для
# arm64 на эмуляторе падает при запуске. Запуск — на эмуляторе или устройстве
# с ABI x86_64 через adb, каталог /data/local/tmp.
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
NDK="${NDK:-$HOME/android-ndk-r23b}"
TC="${TOOLCHAIN:-$NDK/toolchains/llvm/prebuilt/linux-x86_64}"
OUT="${OUT:-$ROOT/build/native/asan}"
ADB="${ADB:-adb}"
ITERS="${1:-50}"
if [ "$(uname -m)" = "x86_64" ]; then
  QEMU="${QEMU:-}"
else
  QEMU="${QEMU:-qemu-x86_64-static -B 0x40000000 -L /}"
fi
CLANG="$QEMU $TC/bin/clang"
LLD="$QEMU $TC/bin/ld.lld"
SYS=$TC/sysroot
L64=$TC/lib64/clang/12.0.8/lib/linux
L=$L64/x86_64
LIB="$SYS/usr/lib/x86_64-linux-android"
API=26
if [ ! -x "$TC/bin/clang" ]; then echo "Не найден clang в NDK: $TC (задайте NDK=...)" >&2; exit 1; fi
mkdir -p "$OUT"

CFLAGS="--target=x86_64-linux-android$API --sysroot=$SYS -fPIE"
LDFLAGS="--sysroot=$SYS -pie -z noexecstack -z now -z relro --hash-style=gnu --enable-new-dtags --eh-frame-hdr -m elf_x86_64 -dynamic-linker /system/bin/linker64"
LIBS="-L$L -L$LIB/$API -L$LIB -L$SYS/usr/lib $L64/libclang_rt.builtins-x86_64-android.a -l:libunwind.a -ldl -lc"

# 1. rxssh с AddressSanitizer: статический рантайм NDK r23b.
$CLANG $CFLAGS -fsanitize=address -g -O1 -c "$ROOT/app/src/main/cpp/rxssh.c" -o "$OUT/rxssh_asan.o"
$LLD $LDFLAGS -o "$OUT/rxssh_asan_x64" "$LIB/$API/crtbegin_dynamic.o" \
  --whole-archive "$L64/libclang_rt.asan-x86_64-android.a" --no-whole-archive \
  --dynamic-list="$L64/libclang_rt.asan-x86_64-android.a.syms" \
  "$OUT/rxssh_asan.o" --no-as-needed -lm $LIBS \
  "$LIB/$API/crtend_android.o"

# 2. Драйвер без AddressSanitizer.
$CLANG $CFLAGS -O0 -Wall -Wextra -c "$ROOT/tools/rxssh_asan_test.c" -o "$OUT/rxssh_asan_test.o"
$LLD -m elf_x86_64 -pie --dynamic-linker=/system/bin/linker64 --sysroot=$SYS \
  -o "$OUT/rxssh_asan_test" "$LIB/$API/crtbegin_dynamic.o" "$OUT/rxssh_asan_test.o" \
  "$LIB/$API/crtend_android.o" $L64/libclang_rt.builtins-x86_64-android.a -L"$LIB/$API" -lc

# 3. Выгрузка и запуск. На эмуляторе ASan иногда падает при запуске до main
# (область аллокатора ASan перекрывает случайный адрес загрузки), поэтому
# драйвер повторяет такой сценарий до 12 раз; сообщения ASan не повторяются.
$ADB push "$OUT/rxssh_asan_x64" /data/local/tmp/rxssh_asan_x64
$ADB push "$OUT/rxssh_asan_test" /data/local/tmp/rxssh_asan_test
$ADB shell chmod 755 /data/local/tmp/rxssh_asan_x64 /data/local/tmp/rxssh_asan_test
$ADB shell /data/local/tmp/rxssh_asan_test /data/local/tmp/rxssh_asan_x64 "$ITERS"
