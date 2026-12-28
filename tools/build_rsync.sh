#!/bin/bash
# Сборка rsync 3.5.2 для Android из исходного кода в vendor/rsync
# (исходный код rsync 3.5.2 с download.samba.org, sha256
# a10d591825251e070f74c98df3daad195def4ed81b4a2de16169026aea33f6c8).
#
# Пути по умолчанию — от корня проекта; их можно переопределить переменными окружения:
#   NDK   — каталог NDK r23b (linux-x86_64), по умолчанию $HOME/android-ndk-r23b
#   SRC   — каталог с исходным кодом rsync, по умолчанию vendor/rsync
#   OUTROOT — куда класть собранное, по умолчанию build/native/rsync
# На x86_64-хосте инструменты NDK запускаются напрямую; на другом (например, arm64)
# нужен qemu-user (qemu-x86_64-static) и переменная QEMU.
set -e
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="${SRC:-$ROOT/vendor/rsync}"
NDK="${NDK:-$HOME/android-ndk-r23b}"
TC="${TOOLCHAIN:-$NDK/toolchains/llvm/prebuilt/linux-x86_64}"
OUTROOT="${OUTROOT:-$ROOT/build/native/rsync}"
FILES="$ROOT/tools/rsync_files.txt"
if [ "$(uname -m)" = "x86_64" ]; then
  QEMU="${QEMU:-}"
else
  QEMU="${QEMU:-qemu-x86_64-static -B 0x40000000 -L /}"
fi
CLANG="$QEMU $TC/bin/clang"
LLD="$QEMU $TC/bin/ld.lld"
SYSROOT=$TC/sysroot
if [ ! -d "$SRC" ]; then echo "Нет исходного кода rsync: $SRC" >&2; exit 1; fi
if [ ! -x "$TC/bin/clang" ]; then echo "Не найден clang в NDK: $TC (задайте NDK=...)" >&2; exit 1; fi
if [ ! -f "$FILES" ]; then echo "Нет списка файлов: $FILES" >&2; exit 1; fi
cd "$SRC"

build() {
  ABI=$1; TRIPLE=$2; ARCH=$3; LIBDIR=$4; BUILTINS=$5
  OUT=$OUTROOT/$ABI
  mkdir -p $OUT
  LIB=$SYSROOT/usr/lib/$LIBDIR/21
  CFLAGS="--target=$TRIPLE --sysroot=$SYSROOT -O2 -DHAVE_CONFIG_H -I. -Ipopt -Izlib -fPIE -Wno-everything"
  OBJS=""
  while read -r f; do
    [ -z "$f" ] && continue
    o=$OUT/$(echo $f | tr '/' '_').o
    if [ ! -f "$o" ]; then
      $CLANG $CFLAGS -c $f -o $o
    fi
    OBJS="$OBJS $o"
  done < "$FILES"
  rm -f $OUT/rsync
  RT=$TC/lib64/clang/12.0.8/lib/linux/libclang_rt.builtins-$BUILTINS-android.a
  $LLD -m $ARCH -pie --dynamic-linker=/system/bin/linker64 --sysroot=$SYSROOT -o $OUT/rsync $LIB/crtbegin_dynamic.o $OBJS $LIB/crtend_android.o $RT -L$LIB -lc -ldl
  ls -la $OUT/rsync
  # Без интерпретатора /system/bin/linker64 Android не запустит исполняемый файл (PT_INTERP).
  if ! grep -aq "/system/bin/linker64" $OUT/rsync; then
    echo "rsync: нет интерпретатора /system/bin/linker64" >&2
    exit 1
  fi
  DEST=$ROOT/app/src/main/jniLibs/$ABI/librsync.so
  mkdir -p "$(dirname "$DEST")"
  cp -f $OUT/rsync "$DEST"
  chmod 755 "$DEST"
  # Таблица символов в поставке не нужна: без неё исполняемый файл меньше на ~11 %.
  if command -v llvm-strip >/dev/null 2>&1; then llvm-strip -s "$DEST"
  elif command -v strip >/dev/null 2>&1; then strip -s "$DEST"; fi
  echo "rsync ($ABI) скопирован в $DEST (sha256 $(sha256sum "$DEST" | cut -d' ' -f1))"
}

for t in "$@"; do
  case $t in
    arm64-v8a) build arm64-v8a aarch64-linux-android21 aarch64linux aarch64-linux-android aarch64 ;;
    armeabi-v7a) build armeabi-v7a armv7a-linux-androideabi21 armelf_linux_eabi arm-linux-androideabi arm ;;
    x86) build x86 i686-linux-android21 elf_i386 i686-linux-android i686 ;;
    x86_64) build x86_64 x86_64-linux-android21 elf_x86_64 x86_64-linux-android x86_64 ;;
    *) echo "Неизвестный ABI: $t" >&2; exit 1 ;;
  esac
done
