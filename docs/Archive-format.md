# Rxsync encrypted archive format

A document for those who want to decrypt an archive without the application — with their own
script or program. The reference implementation is `tools/rxsync-decrypt.py` (Python 3). The
description covers version 1 of the index and objects (Rxsync 0.8.x).

This document is also available in [Russian](Формат-архива.md) and [Chinese](归档格式.md).

## Where the archive is

The archive of an encrypting profile is the folder `<destination>/<source name>-Encrypted`:

    <name>-Encrypted/
        .rxsync-index     encrypted archive index
        data/             encrypted objects (one per file, named by a random id)
        КАК-РАСШИФРОВАТЬ-ENCRYPTED.txt   note (not part of the encryption)

Each source of a profile has its own folder. If encryption has already been turned off,
the folder may remain. The archive is read-only: the index and the objects do not change.

## Keys

- **Data key** — 32 random bytes. It encrypts the contents of files (AES-256-GCM)
  and the list of files in the index.
- **Key-encryption key (KEK)** is derived from the archive password via Argon2id: 64 MiB of
  memory, 3 passes, 1 thread, version 0x13, a 16-byte salt from the index header, 32 bytes of
  output. The password is UTF-8, without normalisation.
- In the index the data key is stored wrapped with the key-encryption key: AES-256-GCM, a 16-byte
  tag, a 12-byte nonce, no additional data (empty AAD).
- On the device Rxsync also stores the data key in the Android Keystore (for automatic start);
  the archive itself has no plain form of it — only the wrapper by the password.

## The `.rxsync-index` index

Header (93 bytes), all numbers are big-endian:

| Offset | Size | What |
|---|---|---|
| 0 | 4 | `RXSI` (Latin letters) |
| 4 | 1 | index version = 1 |
| 5 | 4 | Argon2id memory, KiB |
| 9 | 4 | Argon2id passes |
| 13 | 4 | Argon2id threads |
| 17 | 16 | salt |
| 33 | 60 | key wrapper: nonce (12) + data key ciphertext with tag (48) |

Then the body: nonce (12 bytes) + ciphertext of the JSON list of files with tag (AES-256-GCM,
key — the data key). **The AAD for the ciphertext of the list is the whole header (93 bytes).**

How to open:

1. Derive the KEK from the password: `Argon2id(password, salt, memory, passes, threads) → 32 bytes`.
2. With AES-256-GCM using the KEK and the nonce from the wrapper, decrypt the 48 bytes of
   ciphertext (empty AAD) — this gives the 32 bytes of the data key. A tag error — wrong password.
3. With AES-256-GCM using the data key, the nonce from the body and AAD = the header,
   decrypt the JSON.

The list of files (JSON, UTF-8):

    {"v":1,"files":[{"p":"Internet/photos/a.jpg","s":12345,"m":1766171819000,
                     "h":"<sha256 hex>","o":"<object name>"}]}

- `p` — the path of the file in the archive: `<source folder name>/<path inside the source>`;
- `s` — the size of the file in bytes;
- `m` — modification time, milliseconds since the epoch;
- `h` — SHA-256 of the clear data of the file (hex);
- `o` — the name of the object file in the `data/` folder.

The path `p` is always relative, without `..`; records with other paths are skipped.

## The `data/<o>` object

Header (35 bytes):

| Offset | Size | What |
|---|---|---|
| 0 | 5 | `RXSE1` |
| 5 | 1 | object version = 1 |
| 6 | 16 | file id (random, not used for decryption) |
| 22 | 8 | nonce prefix |
| 30 | 4 | size of a chunk of clear data (in Rxsync 262144 = 256 KiB) |
| 34 | 1 | reserved, 0 |

Then chunks one after another:

    ciphertext length (4 bytes, big-endian) | ciphertext with GCM tag

For a chunk with number `i` (starting from 0):

- nonce = prefix (8 bytes) + chunk number (4 bytes, big-endian) = 12 bytes;
- AAD = object header (35 bytes) + chunk number (4 bytes) + one byte of the last-chunk flag
  (`1` — the last one, `0` — not the last one);
- encryption with AES-256-GCM using the data key, a 16-byte tag.

The last flag is part of the AAD, so when decrypting, for each chunk they first try
the "last" variant (AAD with `1`), and if the tag does not match — the "not last" one
(AAD with `0`). After a chunk with the "last" flag there must be no more data (an empty file
is one last chunk of zero length). The ciphertext length is from 16 bytes to
the chunk size + 16.

The contents of the file are the concatenation of the decrypted chunks; its SHA-256 must match
the `h` from the index.

## Strength

Archives and backups are encrypted symmetrically: the key is derived from the password via
Argon2id (64 MiB, 3 passes), the data — AES-256-GCM. There are no asymmetric algorithms
in the format, so post-quantum decryption (Shor's algorithm) does not apply to them.

SSH key exchange is hybrid — `mlkem768x25519-sha256` (ML-KEM-768 + X25519), if
the device and the server support it, or `sntrup761x25519-sha512` (NTRU Prime +
X25519), if the server supports it; otherwise — X25519. `mlkem768x25519-sha256` is
in OpenSSH 9.9 and later, `sntrup761x25519-sha512` — in OpenSSH 8.5 and later (there under
the name `sntrup761x25519-sha512@openssh.com`); with an old server Rxsync switches to
X25519 by itself without losing access.
The chosen exchange is visible in the profile editor and in the run log.

In FTPS the key exchange runs over TLS: by default only TLS 1.3 and TLS 1.2 are offered;
for older servers the FTPS profile has a "Compatibility mode" — then only
TLS 1.1/1.0 are offered. On TLS 1.3 the post-quantum hybrid X25519MLKEM768 is offered, if the
server supports it.

## Decrypting with the script

    pip install cryptography argon2-cffi
    python3 rxsync-decrypt.py <archive folder> <where to put files>

The script asks for the archive password, decrypts the files into the given folder (the paths
from the index are kept: `<where>/Internet/photos/a.jpg`), checks the SHA-256 of every file and
sets the modification time from the index. Existing files with the same size and
time are skipped; `--force` — overwrite. The archive is not changed.
