# Rxsync — user guide

Rxsync syncs folders on your phone with each other and with a server: over an rsync daemon
(port 873) or rsync over SSH, with folder browsing on the server over FTP/FTPS or SFTP (SSH).
Version at the time of writing: 0.8.72-beta (versionCode 102).

Contents

1. [What you need](#1-what-you-need)
2. [Main screen](#2-main-screen)
3. [Creating and setting up a profile](#3-creating-and-setting-up-a-profile)
4. [Choosing folders (browser)](#4-choosing-folders-browser)
5. [rsync options](#5-rsync-options)
6. [Running, stopping and batch](#6-running-stopping-and-batch)
7. [Profile card: tags and badges](#7-profile-card-tags-and-badges)
8. [Log, cloning, deleting](#8-log-cloning-deleting)
9. [About the app and license](#9-about-the-app-and-license)
10. [Limitations of this version](#10-limitations-of-this-version)
11. [Troubleshooting](#11-troubleshooting)
12. [Settings](#12-settings)
    - [Language](#language)
    - [Appearance](#appearance)
    - [Notifications](#notifications)
    - [Sync settings](#sync-settings)
    - [Background work](#background-work)
    - [Export and import of app settings](#export-and-import-of-app-settings)
    - [Restoring encrypted data](#restoring-encrypted-data)

## 1. What you need

- Android 8.0 or newer, arm64-v8a processor (builds are arm64-v8a only for now).
- Storage permission — the app asks for it on first launch.
- For a server: address, rsync daemon login and password (port 873) or SSH access with rsync
  on the server (port 22, key or password). For folder browsing — FTP/FTPS (port 21) or SFTP.
- rsync 3.1.1 is built in, nothing to install separately.
- Allow background work (Settings → Background work, section 12), otherwise scheduled sync
  may not run. On first launch Rxsync offers this itself.

## 2. Main screen

- Top left — "Rxsync". On the right — round buttons **▶** (batch: all configured profiles
  one by one), **■** (stop the sync and the queue), **+** (new profile "Profile N") and the
  menu **⋮**: "Change card order" (with two or more profiles), "Settings" (section 12),
  "About".
- Profile cards are described in section 7. A tap opens the profile, a long press opens the
  menu: "Clone profile", "Restore from archive…" (if the profile has a destination and
  sources), "Deactivate profile" / "Activate profile", "Delete profile", "Open log".
- **Card order**: menu **⋮** → "Change card order". The header shows "Cancel" and "Done",
  cards are dragged with a finger and the order is saved at once. "Cancel" and "Back" restore
  the previous order. Card order is the batch order. The mode is available when no sync is
  running.
- **A deactivated profile** is shown dimmed: ▶ says "Activate the profile in its settings
  first", batch and schedule skip it.
- **Linked profiles**: the leader has a 🔗 at the end of its name, the linked profile is
  shown as "🔗 <leader name> — <own name>" right under the leader. They are dragged and
  started in a batch only as a pair: leader first, then the linked one.

## 3. Creating and setting up a profile

Profile screen: top right **✓** (save), **✕** (close) and **⋮** (menu: "Restore from
archive…", "Deactivate profile" / "Activate profile", "Reset all inactive settings (keeps settings of the current screen only)",
"Delete profile").

- If the form has changes when you close it, you are asked "The profile has changes, save?":
  "Save" (default), "Don't save", "Cancel".
- Screen rotation keeps the entered values and open dialogs.
- Round icons at the fields: 🔍 — search the server in the network, folder — folder browser,
  sliders — rsync options.
- Settings labels have an **i** icon: tapping opens an explanation (the text can be selected and copied if needed). Settings described right on the screen (spoilers "Server key (host
  key)", "Key passphrase", "Advanced settings") have no icon.

**Sync direction**: "From device to server", "From server to device", "On device only".
A linked profile has only "From device to server" and "On device only": its source is the
leader's destination.

**Where the server is**: "Local network (LAN)" (FTP/FTPS and rsync daemon by default,
network search works) or "Internet" (SFTP and rsync over SSH by default). Each direction and
network keeps its own address, access, protocol, sources and destination. The profile name
and rsync options are shared.

**Profile name** — the card caption, it does not affect syncing.

**Server address** — IP or domain name. On a local network the magnifier often finds it:
the search uses mDNS and SSDP (IPv4 only, the port is not filled in). The address is shared
by the folder browser and sync.

**Access type (folder browser)** — how Rxsync browses the server:

- "FTP" — unencrypted, login and password are sent in plain text: trusted local networks
  only (a warning is shown under the field);
- "FTPS" — FTP with encryption (AUTH TLS); on first connect the SHA-256 fingerprint of the
  server certificate is shown and trust is remembered (TOFU); if the certificate changes,
  browsing stops. The fingerprint is shown and can be reset in the spoiler "Server
  certificate (FTPS)" → "Reset trust"; changing the address or port resets trust itself;
- "SFTP" — browsing over SSH, recommended for the Internet.

Browsing is only for picking folders; sync uses the protocol from the settings below.

**FTP port** — usually 21, the "Default port" button restores it.

**FTP login and password** — for the FTP/FTPS server. An empty login means anonymous access
(name "anonymous", no password; the server must allow it). Different folders on one server
may have different logins — then each folder needs its own profile.

**SSH port (browser)**, **SSH login (browser)**, **Login method (SSH)** ("Key" or "Password";
"Key" is recommended for the Internet), **SSH key (browser)**, **SSH password (browser)** —
access for SFTP browsing. The round key button opens the key list (see "SSH: keys and
server key").

**Sources** — one or more folders, one per line. Each source is copied into a destination
subfolder with the same name: `files` → `destination/files`. So `--delete` cleans only that
subfolder, and folders removed from the source list stay in the destination.

**Destination** — the folder the sources are copied to.

**Sync protocol and access**: "Rsync (daemon)" — an rsync server on port 873 with the login
and password from its settings; "Rsync (SSH)" — rsync over SSH, no separate rsync server
needed, data goes through an encrypted channel (recommended for the Internet).

**Login method (rsync)**: "Login" — by the module's user name and password; "Anonymous
access" — if the module allows it without a password (no login is sent, the "Login" field is
disabled, the "Password" row is hidden; a module with `auth users` will not open this way).

**Rsync daemon port, login and password** — port usually 873; the password is passed to the
daemon via `RSYNC_PASSWORD`. In "Login" mode without a saved password the profile is treated
as not configured: no "Rsync" tag, and a run says "rsync password not set".

**Use the SFTP browser's SSH login for rsync** and **Use the SFTP browser's SSH keys/password for rsync** —
take the login, port, login method, key or password for rsync from the SFTP browsing settings
(first checkbox off, second on). If a checkbox is off, its own fields appear: **SSH port (for
rsync)**, **rsync login**, **Login method (SSH for rsync)**, **SSH key (for rsync)** or **SSH
password (for rsync)**. The checkboxes are shown only when browsing is over SFTP. With "Rsync
(SSH)" the rsync daemon fields are hidden.

**Scheduled sync**: the "Run profile on schedule" checkbox (off) — whether the profile takes
part in timed runs; below, "As in general settings" (the single global time from app settings)
or "Own schedule" (its own time, works even when the global one is off). Rows: "Daily" or
"Weekly", time, and for weekly the day of week; "+ Add time" adds a row, the cross removes it.
Under the switches a status line says when the profile will run or that the global schedule
is off. If the global schedule is changed or turned off, profiles set to "As in global
settings" keep their time as "Own schedule". The schedule is per profile and does not depend
on direction or network. A linked profile has an extra checkbox above: "After the linked
task succeeds" (on).

**Spoilers without an "i" icon** (collapsed, they show a status line):

| Item | What it sets |
|---|---|
| Key passphrase | only with key login: "not set" or "saved", and an input field |
| Server key (host key) | fingerprint "trusted: SHA256:… (type)" or "not checked yet — the fingerprint will be asked on first connection", "Reset trust" |
| Extra rsync options | the chosen options; the round sliders button opens the list (section 5) |
| Advanced settings | "Path root (SFTP browser)", "Path root (rsync)", "Path to rsync on the server" |

**Details:**

- Settings are stored separately for each direction + network pair. A new "Internet" screen
  defaults to SFTP and Rsync (SSH), a new "LAN" screen to FTPS and Rsync (daemon); on LAN you
  can also pick SFTP and rsync over SSH. For "On device only" network fields are hidden.
- Saving keeps the settings of all configured screens. **⋮** → "Reset all inactive settings (keeps settings of the current screen only)"
  deletes the settings of the other screens (address, access, protocol, SSH parameters,
  sources, destination, FTP fingerprint); name, rsync options, passwords and SSH keys stay.
- Passwords and passphrases are stored encrypted only (Android Keystore key) and shown as
  `********`. Leave the field alone — the secret stays; clear it — it is erased. Changing the
  address or port resets the FTPS fingerprint.
- Passwords get into a backup only inside an encrypted file and only with "Add passwords to
  encrypted export" enabled (section 12).
- The "Transferred …" label counts only files of the last run: if the files were copied
  earlier, the counter is 0.

### Linked (transit) profile

Used for two-step sync: for example, a server copies files to the phone and the linked
profile immediately sends them from the phone to a NAS or another server.

How to create: open a profile whose destination is on the device ("From server to device" or
"On device only") and tap "Create linked profile" at the bottom in the "Transit sync" block.
The leader is saved and the editor of the new linked profile "Transit 1" opens. A leader can
have only one linked profile; the linked profile has no such button.

What is special: the name is 🔗, the leader's name and your own name separated by a dash
(the leader's name is not editable); the source is not chosen (it is the leader's
destination, shown dimmed); the direction is "From device to server" or "On device only";
network, address, access, protocol and destination are set as usual; the first schedule
checkbox is "After the linked task succeeds".

**Transit archive encryption.** The "Transit sync" block is present on a linked profile and
on a regular profile that has neither leader nor linked one (it is not shown for "From server
to device"). The "Encrypt archive" checkbox enables encryption: data is read on the device,
encrypted (AES-256-GCM, key from the password via Argon2id — 64 MiB, 3 passes) and written
into the folder `<source name>-Encrypted` next to the source folder in the destination, e.g.
`<destination>/Internet-Encrypted`. `data/` holds objects with random names, `.rxsync-index`
holds the encrypted index (paths, sizes, times, SHA-256 and object name). The archive is not
inside the regular sync target folder, so a regular profile's `--delete` does not remove it.
The password must be at least 8 characters and is mandatory; the data key is kept under an
Android Keystore key, so automatic runs need no password, while the password is needed to
restore on another device.

With encryption enabled:

- unchanged files (same size and time) are not re-encrypted;
- new objects and the index are sent before old objects are deleted;
- `--delete` removes on the receiver only objects missing from the new index, and only if a
  complete working copy of the archive exists on the device; fresh objects (under an hour
  old) are not deleted;
- `-n` (dry run) does not apply;
- a single "From device to server" profile encrypts the same way.

The "Delete unencrypted transit data on the device" checkbox (off, a warning when enabled):
after a successful encrypted upload the original files on the device are deleted. In a pair
that is the leader's destination, so after a run the linked profile's source holds only what
the leader downloaded again (it compares with the server file list via `rsync --list-only`).
Older archive entries stay: the open copy was deleted by Rxsync itself. A file you deleted on
the source server is removed from the archive on the next successful run of a pair whose
leader is "From server to device"; a pair with a local leader does not track deletions in the
archive. If the archive on the receiver is empty, the leader fetches everything again.
Deleting files on Android does not guarantee physical wiping. On error or stop the
unencrypted data is not deleted, and the card shows a red "Warning: data is not encrypted"
next to the result badge.

In a pair encryption is enabled on the linked profile; the leader's block only has a note.
The `…-Encrypted` folder on the server is created on the first upload.

**When the linked profile runs**: after the leader finishes successfully (manually, in a
batch or on schedule) if "After the linked task succeeds" is on. An encrypted linked profile
always runs after the leader, even when the leader has "No changes": it checks the archive on
the destination and, if it is in place, finishes with "No changes". If the leader fails or is
stopped, the linked profile does not run. With "No changes" on the leader the linked one also
does not run — unless it has never finished successfully or its source or destination changed
since the last successful run. The ▶ button on the linked card runs it alone.

**Changing the pair**: deactivating the leader deactivates the linked profile (activating
activates it); deleting the leader asks "Unlink the follower" or "Delete both"; cloning
asks "Clone both profiles" or "Main profile only" (the linked profile has no "Clone profile"
item).

### SSH: keys and server key

SSH is used for SFTP browsing and for "Rsync (SSH)" sync. They share the server address and
the list of trusted server keys (`known_hosts.json`, per "server:port"); everything else is
configured separately. If both rsync parameters come from SFTP browsing, no separate
connection is needed; otherwise its own fields appear (a separate connection has its own port
and its own "Server key (host key)" spoiler) — for example for a dedicated rsync user
(rrsync).

Keys are stored in the app (`ssh_keys.json`), the private part only encrypted with an Android
Keystore key. The round key button at "SSH key" opens the list:

- pick a key from the list — tap a row (if the key has a passphrase, the "Key passphrase"
  spoiler expands);
- **Import key from file…** — up to 64 KB, formats OpenSSH (`ssh-ed25519`, `ssh-rsa`,
  `ecdsa-…`), PEM/PKCS#8 and PuTTY (`.ppk`); a protected key asks for its passphrase, on error
  "Wrong passphrase or corrupted key"; re-importing the same key makes no duplicate;
- **Create a new key (Ed25519)** — asks for a name and shows the public key with "Copy"; add it
  to the server, e.g. to `~/.ssh/authorized_keys`;
- **Delete key "…"** — with confirmation; a key used by any profile cannot be deleted ("Key
  is in use" with the profile list).

First connection to a server: the "New SSH server" dialog with the key type and SHA-256
fingerprint, buttons "Trust" / "Cancel". After trusting, the fingerprint is saved and checked
on later connections. If the server presents another key, the connection is blocked until
trust is reset ("Reset trust" in the "Server key (host key)" spoiler); reset applies to the
"server:port" pair and all profiles with that server. Trust is shared by all SSH connections
to that address and port. The "trusted" line is the server key, not the user SSH key you
selected.

With SSH password login and the "Internet" network, a hint under the password field says a
key is safer.

### SSH: path roots and rsync over SSH

Source and destination paths are stored canonical — real absolute server paths (e.g.
`/srv/data/files`). If an SSH connection does not see the whole server (SFTP in a chroot,
`rrsync -ro /folder`), set **"Path root"** — the real path the connection sees as its "/"
(default "/"):

- a regular user — "/";
- SFTP in a chroot — the chroot path (e.g. `/srv/data`): browsing shows `/files`, the profile
  gets `/srv/data/files`;
- `rrsync -ro DIR` — the path `DIR`: folder `DIR` gives rsync the path `/`, subfolder `sub`
  gives `/sub`.

SFTP browsing shows the path as the connection sees it and puts the canonical path into the
profile. On a run the path is recalculated from the rsync connection's root; if the path is
outside the root, the run does not start and the log says "Path outside the rsync user's
root: …".

The "Advanced settings" spoiler holds "Path root (SFTP browser)", "Path root (rsync)" and
"Path to rsync on the server" (default `rsync`; set `/usr/bin/rsync` if rsync is not in PATH on a
non-interactive login).

How rsync over SSH works: the app starts its rsync 3.1.1 and passes it the helper `rxssh`
(via `-e`). The helper connects to a Unix socket inside the app (random name and token, no
TCP port), the app opens an SSH exec channel `rsync --server …` and passes the data through.
Remote command arguments are escaped, so spaces, quotes and non-ASCII names work; `rrsync`
understands such a command (it starts exactly with `rsync --server`). `--protect-args` is not
used — compatible with older rsync. `RSYNC_PASSWORD` is not used in this mode.

## 4. Choosing folders (browser)

Opened by the folder button at "Sources" and "Destination" or by a folder icon on a card. The
title: "Choose folder", "Folder on the server (FTP)", "(FTPS)" or "(SFTP)". Below it — the current
path and "Folders: N, files: M".

- **⬆ ..** — parent folder; **＋ New folder** — asks for a name and creates it (MKD or SFTP on
  the server, mkdir on the device).
- Folders on the device have a 📁 icon, on the server a network icon and 📁; files are shown
  as "name · size", a file cannot be picked.
- Checkboxes above the list: "Show files" and "Hide hidden items" (both on, remembered app-wide).
- At the bottom left — the side switch "Device" / "Server" (or "Destination folder" /
  "Source folder" for "On device only"), "Cancel" and "Choose".

## 5. rsync options

The sliders button at "Extra rsync options": `-v` verbose, `-r` recursive, `-t` keep
modification time, `-h` human-readable sizes, `-z` compression, `-a` archive mode (enables
`-r`, `-t`, `--no-perms`), `--no-perms` do not change permissions, `--delete` delete extra
files on the receiver (only in this source's subfolder; a warning on first enabling),
`--partial` keep partial files, `-u` skip files newer on the receiver, `-n` dry run.

Service options (grey, always on, not stored in the profile): `--stats`,
`--info=progress2`, `-8`. A new profile defaults to `-v -r -t --no-perms`. In an encrypted
run `--delete` removes outdated objects in the archive `data/` folder and `-n` does not
apply.

## 6. Running, stopping and batch

- **▶** on a card runs the profile (while running it becomes **■** and stops it). **▶** and
  **■** in the main header are the batch: all configured profiles in card order.
- While running, the card shows a line like "Syncing… 2% • 5.20MB/s • ~10.3 GB •
  ~0:28:19" and a green "Running" badge.
- The notification shade shows progress and, at the end, the result ("No errors: …",
  "Error: …" or "Stopped"). Tapping the notification opens the log. Notifications can be
  turned off or made silent (section 12). A pair shows two notifications but plays one sound —
  when both tasks finish.
- An incomplete profile (no source, destination or server) does not start: badge "Error", the
  log says "Sync is not possible — configure the profile first: <reason>".
- If "Sync over Wi-Fi only" (or "Only listed SSIDs") is on and the conditions are not met,
  nothing starts: a manual run or batch shows a message with the reason, a scheduled run adds
  "Skipped. …" to the log.
- Scheduled sync runs in the background, the app may be closed. All profiles work, including
  rsync over SSH with key or password. Confirm the server key once by hand: in the background
  there is no way to ask. Profiles run one by one like a batch; while running, the shade
  shows the service notification "Scheduled sync" — Android requires it even if Rxsync
  notifications are off.
- Each source folder is synced by a separate rsync run into its own destination subfolder —
  `destination/<source folder name>/`.

## 7. Profile card: tags and badges

Top left — tags in the same order: browse access type → sync protocol → direction → "Auto".
A network profile: **FTPS**, **FTP** or **SFTP**, then **Rsync** (or **Rsync/SSH**), then
**LAN** or **Internet**. The protocol tag appears only when the protocol is configured (the
rsync daemon has a saved password or "Anonymous login"; rsync over SSH has a key or a saved
SSH password). A local profile: **Rsync**, then **Locally**.

**Auto** — the profile starts by itself: active, with "Run profile on schedule" and its own
schedule or "As in general settings" with the global schedule on; for a linked profile — with
"After the linked task succeeds" or a schedule. A deactivated profile has no "Auto" tag. The
tag row scrolls horizontally.

After "Auto" — icons: a **key** (the profile encrypts data; in a pair only on the linked
one), a **bin** (the unencrypted copy is deleted after upload; in a pair on the leader's
card).

Top right — folder icons "source → destination" (device, LAN or globe); with several sources
the source icon is doubled. A tap opens that folder in the browser. If a device folder is
already gone, the nearest existing parent opens. A long name scrolls slowly.

Under the name — "Last update: <date>" or "Never".

| Badge | Meaning |
|---|---|
| "Never run" (grey) | the profile has not been run yet |
| "No errors · No changes" | run succeeded, files unchanged |
| "No errors · 475 MB" | run succeeded, volume transferred |
| "Transferred 1 file" / "Transferred 2 files" | run succeeded, volume unknown |
| "1 file deleted / Transferred 2 files" | same with `--delete` |
| "Error" (red) | failed; with unencrypted data left, a red "Warning: data is not encrypted" on the right |
| "No errors · 1 file deleted" (on the leader) | the linked profile deleted unencrypted files from the device |
| "No errors · 2 files encrypted" | encrypting profile: files encrypted and sent |
| "Stopped" (amber) | stopped by the user |
| "Outdated: N d" (amber) | the last successful run was over a week ago |
| "Running" (green) | sync is going on right now |

## 8. Log, cloning, deleting

The long-press menu on a card (also in the profile editor's **⋮**):

- **Deactivate / Activate profile**;
- **Clone profile** — a copy "<name> - copy N" with the same passwords; for a pair's leader
  you are asked "Clone both profiles" or "Main profile only";
- **Delete profile** — with confirmation, passwords are deleted too; for a pair's leader —
  "Unlink the follower" or "Delete both";
- **Restore from archive…** — see below;
- **Open log** — the last run's log (refreshed every half second, "Copy" puts it on the
  clipboard). Each source is a block "=== 1/N: source → destination ===", at the end
  "Finished successfully." or "Error, code N.".

### Restoring from an archive

"Restore from archive…" is in the editor's **⋮** and in the long-press menu when the profile
has a destination and at least one source (encryption may already be off — the archive was
left by earlier runs).

1. **Find the archive** — `<destination>/<name>-Encrypted` is checked for each source (for a
   linked profile the source is taken from the leader). If there are several archives — a list
   with file count and size. If nothing is found — "Encrypted archive not found. Choose the
   archive path manually" and the "Restore from" block (the same block is below a found
   archive): the destination path and the "Choose folder…" button. The browser always opens
   in the profile's destination; if the chosen folder is an archive itself, it is taken at
   once, otherwise archives inside it are listed. A failed manual search does not drop what
   the auto search found.
2. **Key** — if the archive was created on this device, the key comes from Android Keystore
   and no password is asked; otherwise enter the archive password and tap "Open archive" (a
   summary shows how many files and how much).
3. **Where to restore** — `/Download/Rxsync` by default; "Choose folder…" opens the browser,
   which has a "Server" / "Device" button at the bottom left — you can decrypt straight onto
   the profile's server. The chosen folder and side are remembered per profile; if the folder
   is gone, `/Download/Rxsync` is offered again. Archive paths are kept:
   `Internet/photos/a.jpg` → `<chosen folder>/Internet/photos/a.jpg`.
4. **"Skip already restored (do not overwrite existing)"** (on): files with the same size and time are not overwritten;
   when restoring to a server, files already there are not overwritten.
5. **"Restore"** — progress, "Stop" button, and a final summary: restored, skipped, not found
   in the archive, failed.

Details: objects from the server are downloaded one by one into a temporary folder and
deleted after decryption; every file is verified by SHA-256 and written via `.part`. The
archive is only read. When restoring to a server the files are decrypted into a temporary
folder, sent via rsync and wiped; profile options (including `--delete`) do not apply and
nothing is deleted on the server; free space equal to the archive size is needed. The restore
log is `restore_<id>.txt` in the app's service folder.

In the archive root there is a note named and written in the app language at the time the
archive was created: `КАК-РАСШИФРОВАТЬ-ENCRYPTED.txt`, `HOW-TO-DECRYPT-ENCRYPTED.txt` or
`如何解密-ENCRYPTED.txt`; it is not part of encryption. In archives from before 0.8.56 it is
added on the next profile run. If the app language has changed, the note is added again in
the new language on the next run (the previous one stays in the archive).

## 9. About the app and license

**⋮** → "About": name and version in one copyable line, GPL-3.0-only license, the "Open
license text" button (local copy) and a link to the official text
https://www.gnu.org/licenses/gpl-3.0.html, the "User guide" button (this document in the
selected language) and the list of components: rsync 3.1.1 (GPL v3), AndroidX and Material
(Apache 2.0), Kotlin and kotlinx.coroutines (Apache 2.0), sshj 0.50.0 with slf4j (Apache 2.0
/ MIT), Bouncy Castle 1.77 (Bouncy Castle Licence). The helper program `rxssh` is part of the
Rxsync source code (GPL-3.0-only, see NOTICE). The icon is original work for the Rxsync
project, GPL-3.0-only. Full texts are the `LICENSE` and `NOTICE` files in the repository.
Below the card with the name and version there is a line: “The source code was created with the
help of AI assistants under the author's direction. Author: forxsync.”

At the bottom of the screen (English and Chinese interface only) there is a Donation
section: a line about a voluntary, gratuitous donation and a "Cryptocurrency (USDT, TRX, SOL, LTC)" spoiler
with the accepted coins and wallet addresses. Tap an address to copy it; send only on the
network named next to the address.

## 10. Limitations of this version

- The schedule works while the phone is on; the time may shift because of battery saving. If
  the SSH server key is not confirmed yet, a scheduled run is rejected with "Server key is
  not confirmed…" — run the profile once by hand.
- Network search covers the local network and IPv4 only, the port is not filled in.
- rsync over SSH needs rsync on the server (protocol 30 or newer); with
  `ForceCommand internal-sftp` it will not run — use a dedicated rsync user.
- `--protect-args` is not used; spaces, quotes and non-ASCII characters in paths work due to
  argument escaping.
- Export and import carry app settings, profiles, trusted server keys and (optionally) SSH
  keys; schedules are included, logs are not.
- An encrypted archive cannot be read by plain rsync: `…-Encrypted` holds objects in `data/`
  and an encrypted index. Decrypt it with the app (section 8, section 12) or with the
  `rxsync-decrypt.py` script (Python 3); the format is described in `docs/Формат-архива.md`.
- In an encrypted run `-n` and `-c` do not apply: comparison uses size and time from the index
  and SHA-256 for changed files.
- Builds are arm64-v8a only.

## 11. Troubleshooting

- **The schedule did not run** — allow background work (Settings → Background work → "Allow",
  status "Allowed"; some phones also have "Auto-start"). Check the profile is active and
  configured, the global schedule is on (or the profile has its own). If the log says "Server
  key is not confirmed…" — run the profile once by hand.
- **"Sync is not possible — configure the profile first: …"** — fill in the source, destination
  or server as stated.
- **"rsync password not set"** — "Login" mode with an empty password: enter it or pick
  "Anonymous login" if the module allows it.
- **"rsync error (code 5)"** — the path must start with the rsync daemon module name (e.g.
  `backup/Test`), no leading `/`.
- **"Could not log in to the FTP server: wrong login or password (server reply: …)"** — check
  the login and password (different folders may have different ones); for anonymous access
  leave both empty.
- **FTP/FTPS error** — check address, port, login, password; for FTPS the server must support
  AUTH TLS. After a certificate change use "Reset trust" in "Server certificate (FTPS)".
- **"The server key … has changed!"** — the server presented another key. If you changed the
  server's keys, reset trust and confirm the new fingerprint; if not, do not trust it.
- **"SFTP subsystem is not available on the server"** — `Subsystem sftp` is disabled in
  `sshd_config`.
- **"The key is protected with a passphrase" / "Wrong passphrase or corrupted key"** — enter the
  passphrase in the "Key passphrase" spoiler or import the key again.
- **"Auth fail"** (the text comes from the sshj library, in English) — check the login and
  login method: with "Key" the public key must be in `~/.ssh/authorized_keys`, with
  "Password" the server needs `PasswordAuthentication yes`.
- **"Could not agree on encryption with the server: it is too old or uses disabled
  algorithms"** — the SSH server lacks algorithms used by sshj 0.50.0; update the server.
- **"Path outside the rsync user's root: …"** — choose a folder inside "Path root (rsync)" or
  fix the root in "Advanced settings".
- **"rsync over SSH error (code 12)" / "ssh: rsync: command not found"** — set the full path
  in "Path to rsync on the server" (e.g. `/usr/bin/rsync`).
- **"rrsync … error: SSH_ORIGINAL_COMMAND does not run rsync"** — leave `rsync` in "Remote
  rsync path" (rrsync is set only in `authorized_keys` on the server) and set "Path root
  (rsync)" to the rrsync folder.
- **"SSH: the server forbids running commands (exec)"** — a normal SSH login with rsync is
  needed (not available with `ForceCommand internal-sftp`).
- **"SSH login not specified" / "SSH key is not selected or not found" / "SSH password not specified"** — fill in the SSH
  fields for rsync or turn on "Use SFTP browse SSH… for rsync".
- **"helper rxssh not found"** — reinstall the app.
- **No access to device folders** — check the storage permission.
- **No log** — open "Open log"; for an incomplete profile it shows the reason at once.
- **Network search found nothing** — the phone must be on the same Wi-Fi, multicast must be
  on in the router; otherwise enter the address by hand.
- **Deleted a file on the server but it is still in the archive** — it is removed on the next
  successful run of a pair whose leader is "From server to device"; with a single profile or a
  pair with a local leader the entry stays.

## 12. Settings

Opened from **⋮** → "Settings"; the top has the title and a round **✕** button. The export
password is erased when leaving the screen or rotating the phone. Every item has an **i**
icon with an explanation — the same things, briefly.

### Language

The topmost block: under the title "Language" the drop-down list comes right away (there is
no separate "Language" row). Items: "As in system" (default; an unknown language means
English), "Русский/Russian", "中文/Chinese", "English". After a change the screen is rebuilt at
once and the choice is remembered.

Translated: screens, settings, the "i" explanations, dialogs, messages, toasts, the log, this
guide, and also the note in an archive and the copy name on import ("Copy" / "Дубль" / "副本").
Protocol and program names (rsync, SSH, SFTP, FTPS) and the full license text stay as they
are.

### Appearance

**Theme** — "As in system", "Light", "Dark" (with "As in system" the theme follows the
phone). **Theme list** — "Default", "Blue", "Teal", "Green", "Yellow" for the current side;
the light and dark sides keep their own choice.

**"Simple view"** (off) — the theme list and the extra settings become inactive and the look
becomes utilitarian: no shadows, stripes, noise, gradients or outlines, opaque cards with
sharp corners and a 1 dp border, folder icons and tags without a backing, buttons as
underlined accent links, fields and checkboxes in theme colours. A **"Terminal"** checkbox
appears on the right (off): off — the "Utilitarian" theme (black, white, grey), on —
"Terminal": on the dark side a black background and green text #33FF33, on the light side a
white background and dark green #007A00, coloured status badges. The light or dark side comes
from the "Theme" row.

**"Extra theme settings"** — a spoiler (collapsed by default):

- **"Reset"** — return the selected theme to defaults;
- **"Monochrome"** — desaturate the app; with it, "Keep status tags colored" (on);
- **"Striped background"** — sliders "Stripe spacing" (1–10 dp) and "Stripe brightness" (0–30 %);
- **"Gradient"** — checkboxes "Card" and "Background", "Gradient strength" and "Gradient
  direction" (0° — lighter at the top, 90° — left, 180° — bottom, 270° — right);
- **"Profile card"** — "Card transparency", "Card matte" (above 0 % transparency has no
  effect), "Corner radius", "Outline width", the checkbox "Folder icons and tag outlines in the accent color" and "Tag outline brightness".

Changes are stored separately for the light and dark side. Unticking a checkbox returns the
field to the theme value. The accent checkbox works with "Monochrome" too. The base look
is always light on a dark system theme: colours come from the app theme, so dialogs, lists
and buttons stay readable.

### Notifications

- **"Enable notifications"** (on) — show sync progress and result in the shade. If off, there
  are no notifications at all and "Silent" becomes inactive.
- **"Silent"** (on) — notifications without sound or vibration. If off, the result comes with
  sound; progress is always silent (two separate Android channels). A pair plays one sound —
  when both tasks finish.
- If notifications are off in the system, a link appears under the switches: "App
  notifications are off in the system — open settings".

### Sync settings

**"Enable scheduled sync"** (off) — run active profiles set to "As in general settings" at the
global time. A profile with "Own schedule" runs at its own time even when the global one is
off.

**"Start time"** — "Daily" or "Weekly", the time, and for weekly the day of week (default
"Daily, 08:00"). The global time is single. If profiles depend on it, a dialog lists them
before the change or turning off: their time is kept as "Own schedule". After a reboot, an app
update, a time or time zone change the schedule is recalculated.

**"Sync over Wi-Fi only"** (off) — run (manually, in a batch and on schedule) only when
connected to Wi-Fi; on mobile data Rxsync shows the reason, and a scheduled run adds "Skipped.
…" to the log.

**"Only listed SSIDs"** (off, appears with Wi-Fi only on) — run only on the listed networks.
Names separated by commas or one per line, case matters. To read the network name Android
requires the location permission and location on: Rxsync asks for it only when the checkbox
is enabled, does not determine coordinates and does not send them anywhere. Without the
permission the checkbox will not turn on, and if the permission is revoked later a run stops
with "Could not determine the Wi-Fi network name". "Sync over Wi-Fi only" itself works without
the permission. If the network is not listed — "Wi-Fi network "…" is not in the allowed
list".

### Background work

Android limits background work (battery saving), so the schedule may not run. The **"Allow"**
button opens the system window; on the right the status "Allowed" or "Not allowed". If Rxsync
is not in that window — phone settings → "Battery" → "Battery saving" (may differ) →
Rxsync → "Don't optimize" / "Unrestricted"; some phones also have "Auto-start". On first
install Rxsync opens this window once.

### Export and import of app settings

The file holds app settings (notifications, browser checkboxes, schedules, Wi-Fi limits) and
all profile settings; run results and logs are not included.

- **"Encrypt exported file"** (on) — encrypted with a password (Argon2id 64 MiB, 3 passes,
  AES-256-GCM). If off, a plain JSON without passwords is saved, and importing it shows a
  warning.
- **"Password"** and **"Repeat password"** — at least 8 characters; never saved, cleared after
  export and when leaving the screen. A lost password cannot be recovered. On mismatch —
  "Passwords do not match".
- **"Include passwords in the encrypted export"** (on, encryption only) — rsync, FTP, SSH passwords
  and key passphrases go into the encrypted file.
- **"Include SSH keys"** (off, encryption only) — private keys go into the file; before export a
  warning "Export with SSH keys" is shown.
- **"All saved"** (off) — include all keys from the Rxsync store, not only those used by
  profiles.
- **"Save location"** and **"Save"** — the folder and the export start; the suggested file
  name is `rxsync-backup-YYYYMMDD-HHmm.rxsb` (or `.json` unencrypted).
- **"Import app settings"** — pick a file with the folder button. An encrypted file asks for
  the password; a plain one must be JSON with `"format":"rxsync-backup"` and `"version":2`
  (version 1 from 0.7.x is read too); otherwise — "The file is not an Rxsync backup or is
  damaged". Then the "Import settings" dialog: for profiles "Replace all" (default) or "Add to
  existing", for settings "Replace" or "Keep existing". When adding, a matching profile is not
  overwritten: an inactive copy named "Copy" in the app language is created ("Copy 2", "Copy
  3"…), the pair link is kept. On full replacement passwords of deleted profiles are erased;
  if some password could not be saved, the import is not interrupted — the message lists the
  profiles where the password must be entered again. Trusted server keys are taken from the
  file on "Replace all" and merged on "Add"; SSH keys are re-encrypted with this device's key.
The import changes trusted SSH server keys and FTPS certificates, so the "Import settings"
dialog always shows a warning — import only a file you trust. Do not interrupt an import:
if the app is closed in the middle of it, some profiles may be left without passwords —
in that case, run the import again.

### Restoring encrypted data

The bottom settings section: decrypting an archive without opening a profile (for example,
the profile was deleted or its destination changed).

The **"Choose what to decrypt"** row opens a dialog:

- **Archives of encrypting profiles** — profile name, path `<destination>/<source
  name>-Encrypted`, marks "(server)" and "(inactive)";
- **Other paths from profiles** — destinations and sources of all profiles: search for
  `*-Encrypted` archives in that folder (if encryption was already turned off or the archive
  was moved by hand);
- **Folder on the device** → "Choose folder…" — any folder without a profile; if it is an
  archive itself, it is taken at once;
- a hint: an archive from a network resource can be downloaded to the device by yourself or
  a profile can be set up on the main screen.

Then the same steps as in section 8: this device's key or the archive password, a summary, the
destination folder (device or server), "Skip already restored (do not overwrite existing)", "Restore". For an archive from
a device folder without a profile there is no key — the password is needed, and it can be
restored to the device only.

**How to decrypt without the app.** The archive root has the note
`КАК-РАСШИФРОВАТЬ-ENCRYPTED.txt` (in the app language at creation). The `rxsync-decrypt.py`
script (Python 3, in the source code and in the release): `pip install cryptography argon2-cffi`,
then `python3 rxsync-decrypt.py <archive folder> <where to put files>`; the script asks for
the password itself. On Android run it in Termux or a similar app with Python. The format is
described in `docs/Формат-архива.md`.
