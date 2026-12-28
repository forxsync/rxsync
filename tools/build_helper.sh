#!/bin/bash
# Сборка вспомогательного исполняемого файла rxssh (транспорт rsync через SSH) из
# app/src/main/cpp/rxssh.c.
#
# Пути по умолчанию — от корня проекта; их можно переопределить переменными окружения:
#   NDK   — каталог NDK r23b (linux-x86_64), по умолчанию $HOME/android-ndk-r23b
#   OUTROOT — куда класть собранное, по умолчанию build/native/helper
# На x86_64-хосте инструменты NDK запускаются напрямую; на другом (например, arm64)
# нужен qemu-user (qemu-x86_64-static) и переменная QEMU.
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/app/src/main/cpp/rxssh.c"
NDK="${NDK:-$HOME/android-ndk-r23b}"
TC="${TOOLCHAIN:-$NDK/toolchains/llvm/prebuilt/linux-x86_64}"
OUTROOT="${OUTROOT:-$ROOT/build/native/helper}"
if [ "$(uname -m)" = "x86_64" ]; then
  QEMU="${QEMU:-}"
else
  QEMU="${QEMU:-qemu-x86_64-static -B 0x40000000 -L /}"
fi
CLANG="$QEMU $TC/bin/clang"
LLD="$QEMU $TC/bin/ld.lld"
SYSROOT=$TC/sysroot
if [ ! -f "$SRC" ]; then echo "Нет исходного кода: $SRC" >&2; exit 1; fi
if [ ! -x "$TC/bin/clang" ]; then echo "Не найден clang в NDK: $TC (задайте NDK=...)" >&2; exit 1; fi
mkdir -p "$OUTROOT"

build() {
  ABI=$1; TRIPLE=$2; ARCH=$3; LIBDIR=$4; BUILTINS=$5
  OUT=$OUTROOT/$ABI
  mkdir -p $OUT
  LIB=$SYSROOT/usr/lib/$LIBDIR/26
  RT=$TC/lib64/clang/12.0.8/lib/linux/libclang_rt.builtins-$BUILTINS-android.a
  $CLANG --target=$TRIPLE --sysroot=$SYSROOT -O2 -fPIE -Wall -c $SRC -o $OUT/rxssh.o
  rm -f $OUT/rxssh
  $LLD -m $ARCH -pie --dynamic-linker=/system/bin/linker64 --sysroot=$SYSROOT -o $OUT/rxssh $LIB/crtbegin_dynamic.o $OUT/rxssh.o $LIB/crtend_android.o $RT -L$LIB -lc
  chmod 755 $OUT/rxssh
  # Без интерпретатора /system/bin/linker64 Android не запустит исполняемый файл (PT_INTERP).
  if ! grep -aq "/system/bin/linker64" $OUT/rxssh; then
    echo "rxssh: нет интерпретатора /system/bin/linker64" >&2
    exit 1
  fi
  ls -la $OUT/rxssh
  DEST=$ROOT/app/src/main/jniLibs/$ABI/librxssh.so
  mkdir -p "$(dirname "$DEST")"
  cp -f $OUT/rxssh "$DEST"
  chmod 755 "$DEST"
  # Таблица символов в поставке не нужна: без неё исполняемый файл меньше на ~11 %.
  if command -v llvm-strip >/dev/null 2>&1; then llvm-strip -s "$DEST"
  elif command -v strip >/dev/null 2>&1; then strip -s "$DEST"; fi
  echo "rxssh ($ABI) скопирован в $DEST (sha256 $(sha256sum "$DEST" | cut -d' ' -f1))"
}

for t in "$@"; do
  case $t in
    arm64-v8a) build arm64-v8a aarch64-linux-android26 aarch64linux aarch64-linux-android aarch64 ;;
    armeabi-v7a) build armeabi-v7a armv7a-linux-androideabi26 armelf_linux_eabi arm-linux-androideabi arm ;;
    x86) build x86 i686-linux-android26 elf_i386 i686-linux-android i686 ;;
    x86_64) build x86_64 x86_64-linux-android26 elf_x86_64 x86_64-linux-android x86_64 ;;
    *) echo "Неизвестный ABI: $t" >&2; exit 1 ;;
  esac
done
