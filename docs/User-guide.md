# Rxsync — user guide

Rxsync syncs folders on your phone with each other and with a server: over an rsync daemon
(port 873) or rsync over SSH, with folder browsing on the server over FTP/FTPS, SFTP (SSH), SMB or an rsync daemon.
Version at the time of writing: 0.9.4-beta (versionCode 201).

Contents

1. [What you need](#1-what-you-need)
2. [Main screen](#2-main-screen)
3. [Creating and setting up a profile](#3-creating-and-setting-up-a-profile)
4. [Choosing folders (browser)](#4-choosing-folders-browser)
5. [rsync options](#5-rsync-options)
6. [Running, stopping and batch](#6-running-stopping-and-batch)
7. [Profile card: tags and badges](#7-profile-card-tags-and-badges)
8. [Log, cloning, deleting](#8-log-cloning-deleting)
    - [Restoring from an archive](#restoring-from-an-archive)
9. [About the app and license](#9-about-the-app-and-license)
10. [Limitations of this version](#10-limitations-of-this-version)
11. [Troubleshooting](#11-troubleshooting)
12. [Settings](#12-settings)
    - [Language](#language)
    - [Appearance](#appearance)
    - [Notifications](#notifications)
    - [Sync settings](#sync-settings)
    - [Background work](#background-work)
    - [External launch](#external-launch)
    - [Export and import of app settings](#export-and-import-of-app-settings)
    - [Restoring encrypted data](#restoring-encrypted-data)

## 1. What you need

- Android 8.0 or newer, arm64-v8a processor (builds are arm64-v8a only for now).
- Access to folders in shared storage. On Android 8–10 the app asks for the storage
  permission; on Android 11 and later it opens the system screen «All files access» (turn the
  switch on). Until access is granted only the app folder `Android/data/org.rxsync.app/files`
  is available.
- On Android 13 and later the app asks for the notification permission on first launch:
  without it syncing works, but progress and result are not shown in the shade.
- For a server: address, rsync daemon login and password (port 873) or SSH access with rsync
  on the server (port 22, key or password). For folder browsing — FTP/FTPS (port 21) or SFTP.
- rsync 3.5.2 is built in, nothing to install separately.
- Allow background work (section 12, "Background work"), otherwise scheduled sync may not run.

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
the search uses mDNS (FTP and SMB announcements), NetBIOS (Windows computer names) and
SSDP (UPnP), IPv4 only. The port is not filled in when a device is chosen; with the access
type "SMB" port 445 is set automatically. The address is shared
by the folder browser and sync. An IPv6 address can be entered as is or in square brackets:
Rxsync adds the brackets where rsync requires them.

**Access type** — how Rxsync browses the server:

- "FTP" — unencrypted, login and password are sent in plain text: trusted local networks
  only (a warning is shown under the field);
- "FTPS" — FTP with encryption (AUTH TLS); on first connect the SHA-256 fingerprint of the
  server certificate is shown and trust is remembered (TOFU); if the certificate changes,
  browsing stops. The fingerprint is shown and can be reset in the spoiler "Server
  certificate (FTPS)" → "Reset trust"; changing the address or port resets trust itself.
  Under the access type selector the TLS version of the last connection to this server is
  shown: "Connection over TLS 1.3.", and for the outdated TLS 1.0/1.1 a warning
  "Connection over the outdated protocol TLS 1.0 — update the server."; modern versions are
  shown in green: "Connection over TLS 1.2." or "Connection over TLS 1.3. X25519MLKEM768 —
  if the server supports it.". There is also
  the FTPS checkbox "Compatibility mode (outdated TLS 1.1/1.0 only)" for old servers
  (off by default; see the "FTPS: TLS and compatibility mode" subsection and the "i"
  tip at the checkbox);
- "SFTP" — browsing over SSH, recommended for the Internet. The SSH connection and SFTP
  channel stay open while the folder picking window is open: moving between folders does not
  reconnect or create the channel again (on a slow connection that takes seconds); if the
  server has closed the connection, browsing reconnects once;
- "Rsync (daemon)" — browsing via an rsync daemon: the module list is shown at the top,
  and folders and files inside a module. Marks and file and folder actions are not shown;
  "New folder" creates a folder if the module is writable. There is no persistent connection: each
  transition is a separate listing request without a handshake. This same choice sets the
  sync protocol (rsync daemon), so the "Sync protocol" field is hidden, and the rsync
  daemon settings (login method, port, login, password) and the extra rsync options are
  placed right under the access type — above the source and destination fields.
- "SMB" — Windows and Samba shares over SMB2/3; offered for the local network only. The
  browser root shows the server share list, inside a share there are folders and files with
  the usual file and folder actions. SMB3 encryption turns on by itself when the server
  supports it; under the access type the SMB version and cipher are shown: in green
  "Connected via SMB 3.1.1, encryption AES-128-GCM.", and without encryption (SMB 2, guest
  sign-in or a server without encryption) in orange "Connected via SMB 2.1 without
  encryption — the server does not support encryption or the sign-in is a guest one.". The
  SMB port is 445, the "Default port" button restores it. An empty login means guest
  access (such a session is not encrypted even when the server supports encryption); the
  domain is needed only in an Active Directory domain or in a workgroup with domain
  checking. Old NAS devices with SMB1 only will not work. Syncing does not run over
  SMB — it still uses the protocol from the settings below.

Browsing is only for picking folders; sync uses the protocol from the settings below.
With the access type "Rsync (daemon)" the protocol is set by the access type.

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

In «From server to device» mode the source can also be the server root — `/` (for example
the root of an SFTP user or of the rsync connection): the destination subfolder and the
encrypted archive are then called `root`. For the rsync daemon the source is always a module
(for example `ro` or `ro/folder`): a bare `/` has no module.

**Destination** — the folder the sources are copied to.

**Sync protocol**: "Rsync (daemon)" — an rsync server on port 873 with the login
and password from its settings; "Rsync (SSH)" — rsync over SSH, no separate rsync server
needed, data goes through an encrypted channel (recommended for the Internet). With the access
type "Rsync (daemon)" this choice is not shown: the protocol is set by the access type.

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
| Advanced settings | "Trash folder" (any server profile), "Path root (SFTP browser)", "Path root (rsync)", "Path to rsync on the server" |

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

### FTPS: TLS and compatibility mode

FTPS is encrypted by Bouncy Castle (BCJSSE), not by the Android
stack, so it works on any Android version and with old servers. By default only TLS 1.3
and TLS 1.2 are offered. If the server is old and does not understand them (a
`protocol_version` or `handshake_failure` reply), browsing stops with the message "The
server does not support TLS 1.2/1.3. Enable «Compatibility mode…»" — after ticking
"Compatibility mode (outdated TLS 1.1/1.0 only)" in the FTPS profile only outdated TLS 1.1
and TLS 1.0 are offered (TLS 1.3/1.2 are not offered).
If the server rejects them too (a TLS internal error reply), the message is "The
server did not accept the outdated TLS 1.0/1.1. Turn off «Compatibility mode…» — it is
only for old servers."

The «Compatibility mode» checkbox takes effect right after the profile is saved: no need
to restart the app, even if a normal FTPS connection has already been made in the same
run. Connections of profiles without this checkbox still offer only TLS 1.3 and TLS 1.2.

On TLS 1.3 BCJSSE offers the hybrid `X25519MLKEM768` (X25519 + ML-KEM-768) when the server
supports it; on TLS 1.2 and older the exchange is classical. The data channel resumes the
control channel TLS session — this is required by servers with `require_ssl_reuse=YES`
(for example, vsftpd). The session is also resumed on old servers with TLS 1.0/1.1 without
the Extended Master Secret extension: the full key-exchange handshake runs once, on
connecting, not before every folder. The passive-mode address and port (PASV/EPSV) are
assigned by the server.

The connection to the FTP/FTPS server stays open while the folder picking window is open:
moving between folders does not open a new connection or repeat the TLS handshake (on a slow
server that takes seconds). If the server has closed the connection, Rxsync reconnects once.

A folder listing is requested with the path in the command (MLSD with a path, RFC 3659) —
without a separate CWD, saving one round trip per folder; if the server does not accept a
path in MLSD, CWD and a listing without a path are used. The TLS version line shows the
previous connection; after toggling the «Compatibility mode» checkbox it is hidden until
the next successful connection.

### SSH: keys and server key

SSH is used for SFTP browsing and for "Rsync (SSH)" sync. They share the server address and
the list of trusted server keys (`known_hosts.json`, per "server:port"); everything else is
configured separately. If both rsync parameters come from SFTP browsing, no separate
connection is needed; otherwise its own fields appear (a separate connection has its own port
and its own "Server key (host key)" spoiler) — for example for a dedicated rsync user
(rrsync).

Keys are stored in the app (`ssh_keys.json`), the private part only encrypted with an Android
Keystore key. The round key button at "SSH key" opens the list:

- pick a key from the list — tap a row (if the key passphrase is already saved, the
  "Key passphrase" spoiler expands and the field shows asterisks);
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

**Key exchange.** SSH key exchange is hybrid: `mlkem768x25519-sha256`
(ML-KEM-768 + X25519) when the device and the server support it, otherwise
`sntrup761x25519-sha512` (NTRU Prime + X25519) when the server supports it,
otherwise X25519. Under the sign-in method in the SSH block a line shows the result
of the last connection: "Post-quantum key exchange: mlkem768x25519-sha256
(ML-KEM-768 + X25519).", "Post-quantum key exchange: sntrup761x25519-sha512
(NTRU Prime + X25519)." or "The server does not support post-quantum key exchange —
using X25519.". Before the first connection the line is neutral: a hybrid is chosen
if the server supports it. The same line goes to the run log: "SSH: key exchange ...".
`mlkem768x25519-sha256` is in OpenSSH 9.9 and newer, `sntrup761x25519-sha512` —
in OpenSSH 8.5 and newer (also under the name `sntrup761x25519-sha512@openssh.com`);
older servers work over X25519 without setup.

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

The "Advanced settings" spoiler holds the fields for the access type and protocol: "Trash
folder" (in any server profile, including LAN), "Path root (SFTP browser)" (SFTP), "Path root
(rsync)" and "Path to rsync on the server" (rsync over SSH; default `rsync`; set
`/usr/bin/rsync` if rsync is not in PATH on a non-interactive login). The spoiler is shown in
any server profile; "Device only" has none. "Trash folder": empty — the profile folder; the
path is given the same way as the destination path (over FTP/FTPS from the login folder, over
SFTP from the path root of the profile, over SMB "/share/folder"), section 4.

How rsync over SSH works: the app starts its rsync 3.5.2 and passes it the helper `rxssh`
(via `-e`). The helper connects to a Unix socket inside the app (random name and token, no
TCP port), the app opens an SSH exec channel `rsync --server …` and passes the data through.
Remote command arguments are escaped, so spaces, quotes and non-ASCII names work; `rrsync`
understands such a command (it starts exactly with `rsync --server`). `--protect-args` is not
used — compatible with older rsync. `RSYNC_PASSWORD` is not used in this mode.

## 4. Choosing folders (browser)

Opened by the folder button at "Sources" and "Destination" or by a folder icon on a card. The
title: "Choose folder", "Folder on the server (FTP)", "(FTPS)", "(SFTP)" or "(Rsync)". Below it — the current
path and "Folders: N, files: M".

- **⬆ ..** — parent folder; **＋ New folder** — asks for a name and creates it (MKD or SFTP on
  the server, mkdir on the device).
- Folders on the device have a 📁 icon, on the server a network icon and 📁; files are shown
  as "name · size", a file cannot be picked.
- Checkboxes above the list: "Show files" and "Hide hidden items" (both on, remembered app-wide).
- At the bottom left — the side switch "Device" / "Server" (or "Destination folder" /
  "Source folder" for "On device only"), "Cancel" and "Choose".
- Browsing does not go above the root of shared storage (for example, `/storage/emulated/0`).
  Without access to shared storage, browsing shows only the app folder
  `Android/data/org.rxsync.app/files` — the system does not allow reading other folders.
- While a list is loading, taps on rows do not change the folder. If a folder could not be
  opened, the path line and the list stay on the previous folder, and the error is shown in
  the status line and as a pop-up message.

### Browsing over the rsync daemon

With the access type "Rsync (daemon)" the browser shows the daemon modules at the top and
the folders and files inside a module. Browsing is view only: there are no marks, file action
menu or trash; to make an accidental deletion during syncing reversible, enable the "backup
folder" option in the extra rsync options. The "＋ New folder" row is available inside a module: it sends an empty folder to the
module and the receiving side creates it (the rsync daemon has no separate "create folder"
command). Into a module open for reading only (`read only = yes` or a `ro` rule for the login)
nothing can be written: the daemon refuses, and Rxsync shows "The module is read-only — a
folder cannot be created". The module list has no "＋ New folder" row. In the module list the
"Choose" button does not pick a folder — enter a module first (message "Choose a module
first"). Each transition is a
separate request to the daemon without a handshake; there is no cache or background loading,
so the list is always current. A daemon error (for example, "Unknown module" or "access
denied") is shown in the status line and as a pop-up message. The daemon gives the module
list even without a password; to enter a module with the "Login" method the password must be
saved in the profile — otherwise Rxsync refuses with "Login and password are required — enter
them in the profile settings".

### Working with files and folders

In the browser you can copy, cut, paste, delete and rename folders and files — on the
device and on the server (FTP/FTPS, SFTP). rsync synchronization is not affected: it has
its own settings, including `--delete`.

- **Marks.** A long press on a folder or file turns on marks: checkboxes appear on the
  right, and the buttons "Select all" and "Clear selection" appear above the list. A short
  tap on an object marks or unmarks it; removing the last mark turns the mode off.
  While marks are on, the "Choose" button at the bottom of the window is disabled: marks
  belong to file actions, not to choosing a folder.
- **The "⋮" menu** above the list holds the actions. For marked objects: "Copy", "Cut",
  "Rename" (for one object), "Delete". "Paste" and "Clear clipboard" are shown when the
  clipboard is not empty, "Refresh" — always.
- **One clipboard** for the whole app: what was copied or cut on one server can be pasted
  on another server or on the device and vice versa. The clipboard is cleared by itself
  when something new is copied, after a cut is moved, when the source profile is deleted,
  and when the source profile's address or access type changes; until then it is visible
  in all profiles. "Clear clipboard" forgets what was copied at once — nothing changes on
  the servers. The clipboard is empty when the app is closed. "Cut" followed by "Paste" is
  a move (a rename on the same side). If a cut move skipped or failed for some objects, the
  clipboard stays, and the move can be repeated.
- **Folders** are copied and moved entirely, with all their contents; a folder cannot be
  copied or moved into itself.
- **Symbolic links** are not followed: when copying, such a link is reported as a failure
  with a message; when deleting, only the link itself is removed and its target stays.
  On FTP/FTPS a link is recognized only if the server itself reports it in the folder
  listing; otherwise it looks like an ordinary file or folder.
- **If the destination object already exists**, the window asks: "Replace", "Replace all",
  "Merge", "Merge all" (merging is for folders), "Skip", "Skip all". The "all" answer
  applies until the end of the task. When renaming a folder to an existing folder,
  "Merge" is not offered: only "Replace" or "Skip".
- **Deletion** always asks for confirmation: "Move to trash", "Delete permanently", "Cancel".
  **Renaming** is a name field without confirmation. A name cannot be empty, ".", "..", or
  contain a slash or control characters; the same rule applies to "New folder".
- **Trash.** "Move to trash" moves marked objects by renaming into the hidden folder
  `.rxsync-trash` in the trash folder of the profile; inside it there is a date folder like
  "31-12-2026" with the object's previous path. The folder `.rxsync-trash` is not shown in
  browsing and is excluded from syncing. On the device the trash is common to all local
  profiles — in the top folder of shared storage. On the server every profile has its own
  trash: by default in the profile folder — in the destination folder for "Device to server"
  and in the top folder of the sources for "Server to device" (with several sources it is
  their common folder, with one source — the source itself). Another folder can be set
  explicitly in "Advanced settings" (the "Trash folder" field): an empty field means the
  profile folder, "/" means the root. If the trash folder has changed (for example, the
  destination was changed), after saving a window "The trash will be cleared and moved" with
  the buttons "Continue" and "Cancel" is shown: the trash in the old folder will be cleared
  automatically, and new deletions will go to the new folder.
  If the move cannot be done (the trash location is occupied by another object or the object
  is outside the trash folder), the window "Cannot move to trash" offers to delete the objects
  permanently; the reason is shown under the message. "Delete permanently" asks a second
  confirmation "The objects cannot be restored later. Delete?"
  with the checkbox "Do not show this warning again".
- **The "Trash" window** opens from the "Trash" item in the browsing window's "⋮" menu —
  separately for the device and for the server. A list row is the object's previous path and
  the line "size · deletion date"; tapping a row offers "Restore" or "Delete" ("Replace?"
  if the name is already taken). At the top there are the number of objects and the size, on
  the right a "⋮" button with the items "Refresh" and "Empty trash", at the bottom the
  "Close" button. A long press turns on selection: checkboxes appear on the right of the
  rows, to the left of "⋮" the "Select all" and "Clear selection" buttons, above "Close"
  "Restore (N)" and "Delete (N)" for the marked objects; a short tap marks or unmarks an
  object. If the name is already taken when restoring marked objects, all occupied places are
  offered to be replaced in one window. While restoring, deleting or emptying is in progress,
  the status line at the top shows the progress and the object's name, and the buttons are
  disabled. On the device the trash is common to all local profiles, on the
  server it is the trash of the profile, so the window shows the objects of this profile and
  the leftovers of the old trash in the root if any remain from previous versions: they are
  deleted by the retention and when the trash is emptied. An rsync reserve has no list: such objects are shown
  under their own name, and a folder restored from the reserve with replacement is not replaced
  as a whole — its files are merged into the existing folder and extra files are kept; if the
  restore is interrupted, the remaining files stay in the trash — restore again, already
  moved files are not moved again and no data is lost. Expired objects are
  deleted when browsing this side opens, when the
  "Trash" window opens and before a new deletion; the retention is 1 to 30 days, an object is
  kept at least the given number of full days (section
  12). The trash size is not limited; it is measured in the "Trash" window, and if it is
  larger than 1 GB, a warning "Trash is larger than 1 GB" is shown there once with the buttons
  "Empty trash" and "Not now" (moving to trash does not measure the size — on a slow server
  that would delay the deletion).
  Moving to trash, restoring and deleting expired objects are recorded in the profile log. A
  profile with an rsync daemon has no trash: it has no file actions and no "Trash" item.
- **Task progress** — a window with a status line (file name, size and speed) and a
  "Stop" button; a partly written destination file is removed, a partly copied new
  folder is removed entirely, the old object being replaced stays in place until the copy
  is ready, what was done before stays. On replacement the new copy is written under a
  hidden name and the old object is moved aside under a hidden name like `.rxsync-old-…`.
  Hidden names created by the task are removed by the task itself; leftovers of interrupted
  tasks and other files with similar names are not removed.
- **If the old object could not be put back** (the server refused to rename twice in a
  row), the result adds the hidden name under which it was left in the folder.
- **Result** — an "Operation complete" window ("Operation finished with failures" when
  there were failures, "Operation stopped" when stopped) with the text "Completed: N,
  skipped: M" ("Stopped: completed N, skipped M" when stopped) and a list of failures
  with paths; the "Close" button closes it. After a failure the task continues with the
  next object. If a name conflict question finds the app in the background (nobody to
  ask), the task stops and the object is skipped. A stop is not a completed transfer:
  "Cut → Paste" keeps the clipboard.

## 5. rsync options

The sliders button at "Extra rsync options": `-v` verbose, `-r` recursive, `-t` keep
modification time, `-h` human-readable sizes, `-z` compression, `-a` archive mode (enables
`-r`, `-t`, `--no-perms`), `--no-perms` do not change permissions, `--delete` delete extra
files on the receiver (only in this source's subfolder; a warning on first enabling),
`--backup` backup folder: replaced and deleted files are moved to the hidden folder
`.rxsync-trash/<date>` in the trash folder of the profile (on the device — the top folder of
shared storage, on the server — the destination folder or the folder from "Advanced
settings") keeping the path from that folder, so replacement and `--delete` become reversible
and the reserve is visible in the "Trash" window (a profile with an rsync daemon has no
"Trash" window); a run always adds `--exclude=.rxsync-trash`, and for `--backup` without its
own `--backup-dir` — `--backup-dir` with that path; if the destination folder is outside the
trash folder (for example, "Trash folder" points to another folder), `--backup-dir` stays
relative: the reserve is placed in the destination folder and is not visible in the "Trash"
window; an rsync daemon module or rrsync may forbid these
options — then the run ends with an rsync error), `--partial` keep partial files, `-u` skip
files newer on the receiver, `-n` dry run, `--max-size` do not transfer files larger than
the given size (e.g. `100M`), `--min-size` do not transfer files smaller than the given size
(e.g. `1K`). Both options have a value field next to the check box; an option without a value
is not added, a wrong value is not accepted. rsync has no file age options.

**File filters** — a field under the rsync options: selection rules, one per line. A line is
a path mask (exclusion): matching files and folders are not copied and are not deleted at
the destination. A line starting with «+» includes matching files instead and overrides the
exclusions below it; the first matching rule wins. A rule cannot start with «-»; a line with
an error prevents saving the profile (a message with the line number). Examples: `cache/` —
a cache folder at any level, `*.tmp` — all .tmp files, `/temp/` — only the temp folder in
the source root, `+ important.tmp` — include important.tmp files. The app's service objects —
the `.rxsync-trash` folder and hidden replacement names (`*.rxsync-part-*`,
`*.rxsync-old-*`) — are always excluded, including under `--delete`. In an encrypted run the
filters and the size limits from the options apply when the source files are
collected: an excluded file does not get into the archive, and a file already in the
archive stays there.

Service options (grey, always on, not stored in the profile): `--stats`,
`--info=progress2`, `-8`. A new profile defaults to `-v -r -t --no-perms`. In an encrypted
run `--delete` removes outdated objects in the archive `data/` folder and `-n` does not
apply.

**Preview** — an item of the profile menu (long press on a card): a trial run without
changes. For a non-encrypted profile rsync reports how many files it would transfer, how
many it would delete and the size; the window shows the plan — the lines "To transfer: N
files", "To delete: N files" and "Size: …" (if there is nothing to transfer or delete,
"No data was changed.") — with the buttons "Run" and "Close". The preview writes its own
log and does not overwrite the log of the last run. For an encrypted profile the plan is
calculated from the archive working index on the device: how many files will be encrypted
and the size, how many entries will be removed from the archive; the file contents are not
read and nothing is sent to the server. The number of deletions may differ from a run if
the index on the device is not there yet or «Delete unencrypted transit data» is on.

**Mass deletion guard** — for a profile with `--delete` (not encrypted) a run from the main
screen first makes a trial run. If more files would be deleted than set in the settings
(50 by default), the app stops and asks for confirmation ("Many files to delete", the number
of files and the threshold); "Continue" starts the sync. Confirmation is asked on runs
started from the main screen and from a shortcut. In a batch, from the tile and on a
scheduled run the guard does not apply. On an external Intent launch the guard does not ask:
if more than the threshold would be deleted, or if the trial pass failed, the run is
cancelled and the profile log gets "External launch cancelled: …".

## 6. Running, stopping and batch

- **▶** on a card runs the profile (while running it becomes **■** and stops it). **▶** and
  **■** in the main header are the batch: all configured profiles in card order.
- While running, the card shows a line like "Syncing… 2% • 5.20MB/s • ~10.3 GB •
  ~0:28:19" and a green "Running" badge. The same is shown for a scheduled sync while the
  main screen is open; in the background the card is not updated and the result comes as a
  notification.
- The notification shade shows progress and, at the end, the result ("No errors: …",
  "Error: …" or "Stopped"); with `--delete` the result adds "· N files deleted". Tapping the notification opens the log. Notifications can be
  turned off or made silent (section 12). A pair shows two notifications but plays one sound —
  when both tasks finish.
- An incomplete profile (no source, destination or server) does not start: badge "Error", the
  log says "Sync is not possible — configure the profile first: <reason>".
- Launch limits from the general settings — "Sync over Wi-Fi only" and "Only listed SSIDs",
  "Only while charging", "Run when battery is at least, %", "Do not run with Data Saver" —
  apply to every profile and every way of launching: manually, in a batch, on schedule, from
  a shortcut, a tile and from other apps. If a condition is not met, nothing starts: a manual
  run or a batch shows a message with the reason, the rest add "Skipped. …" to the log.
- Scheduled sync runs in the background (section 12), the app may be closed. All profiles
  work, including rsync over SSH with key or password. Profiles run one by one like a batch;
  while running, the shade
  shows the service notification "Scheduled sync" — Android requires it even if Rxsync
  notifications are off.
- Each source folder is synced by a separate rsync run into its own destination subfolder —
  `destination/<source folder name>/`.

### External launch: shortcuts, tile and Intent

- **Shortcuts** — a long press on the Rxsync icon in the app list (Android 8 and later; a shortcut
  request is accepted only with a random token from the app settings, so another app cannot
  launch a shortcut this way):
  "Run all profiles" and one shortcut per active configured profile (as many as the system
  allows — usually 4–5 items). A shortcut opens the main screen and runs the profile under
  the same rules as the "▶" button.
- **Tile** — the "Rxsync" tile in the Quick Settings panel. What it runs — all profiles or one
  selected profile — is set in Settings, section "External launch". The tile is added to the
  panel by hand: open the Quick Settings panel, tap "Edit" (the pencil icon) and drag the
  "Rxsync" tile into the panel; the item name depends on the phone. On the tile (Android 10
  and later) the name of the selected profile or "All profiles" is shown.
- **Intent (Tasker and similar)** — a broadcast Intent with action `org.rxsync.app.action.RUN`;
  the package `org.rxsync.app` (or the class `org.rxsync.app.sync.RunReceiver`) must be set,
  otherwise Android 8 and later does not deliver the broadcast to a background app. It is
  accepted only when the «Allow external launch» checkbox is on in the settings (off by
  default — then requests are ignored). Risk: the request is accepted from any app on the
  device, and it can start synchronization. The mass deletion guard does not ask here: if
  more than the threshold would be deleted, the run is cancelled and the profile log gets a
  line. Extra fields: `profile` — profile code or name (a string), or `batch` — `true` (all
  active profiles, like the "▶" button in the header). The run goes in the background, the
  app need not open; the result comes as a notification. If Android does not allow the receiver to
  start the service (Android 12 and later, the app is closed), the run is retried a second
  later by an alarm — this needs the "Alarms & reminders" (exact alarms) permission, as for
  the schedule; it can be granted in the app's system settings. Without it the profile log
  gets "External launch: the system did not allow
  starting the background service…". Then send the same Intent as an Activity start or open
  Rxsync yourself: the app opens and runs the profile (app shortcuts always work, while an
  external Intent as an Activity start is accepted only when the «Allow external launch»
  checkbox is on).

## 7. Profile card: tags and badges

Top left — tags in the same order: browse access type → sync protocol → direction → "Auto".
A network profile: **FTPS**, **FTP** or **SFTP**, then **Rsync** (or **Rsync/SSH**), then
**LAN** or **Internet**. The protocol tag appears only when the protocol is configured (the
rsync daemon has a saved password or "Anonymous login"; rsync over SSH has a key or a saved
SSH password). With the access type "Rsync (daemon)" there is one tag — **Rsync**, the first
one on the left: the access type and protocol tags are not duplicated. A local profile:
**Rsync**, then **Locally**.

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

Under the name — "Last update: Sunday" (the weekday in the application language), and below it
"27.12.2026 10:47". A profile that has never run — one line "Last update: Never".

The result badge spans the full width of the card: the round run button sits in the
top-right corner and does not get in the way of long text. The badge font size is fixed.
If a line does not fit even across the full width of the card, it scrolls slowly like
the name.

| Badge | Meaning |
|---|---|
| "Never run" (grey) | the profile has not been run yet |
| "No errors · No changes" | run succeeded, files unchanged |
| "No errors · 475 MB" | run succeeded, volume transferred |
| "Transferred 1 file" / "Transferred 2 files" | run succeeded, volume unknown |
| "No errors · Transferred 2 files · 1 file deleted" | same with `--delete`: deleted files are appended to the result; if files were only deleted — "No errors · 2 files deleted", not "No changes"; with no deletions — the usual result |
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
- **Empty trash** — empties the trash of the device (common to all local profiles) and the
  trash of this profile on the server, and the leftovers of the old trash in the root if any
  (section 4); the item is missing for a profile with an rsync daemon;
- **Delete profile** — with confirmation, passwords are deleted too; for a pair's leader —
  "Unlink the follower" or "Delete both". Before deletion the trash is emptied (for a pair — of both profiles; on the device the trash is common to all local profiles, section 4): after
  the cleanup a message "Trash emptied (objects: N, size)" is shown, and if the
  server is unavailable — "The server is unavailable — automatic trash cleanup was not done,
  delete unneeded files manually", if the device storage fails — "The device trash was not
  fully emptied — delete unneeded files manually" (both messages if both fail), and the
  profile is deleted anyway;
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
   in the archive, failed. If you press Back while restoring, a question "Restore is in
   progress" appears: "Stop" ends the work (the log says "Stopped by the user."),
   "Continue" keeps the screen open. Closing the screen in another way (from the recent
   apps list) also stops the restore.

**"View contents"** — the "Archive view" window for an opened archive (the button is also in
the archive list after the key or password is entered). The window is laid out like the
folder browser: at the top the title, the profile name, the path in the archive in the
accent colour, the status line and the search field; above the list a row with "⋮" where
"Mark all" and "Clear marks" appear once marks exist; at the bottom the "Skip already
restored" check box and the buttons "Restore to server" | "Restore to device" | "Cancel".
While restoring, the row is replaced by the "Stop" button and the progress is shown by the
bar above the status line and by the status line itself.

The file tree is built from the index: nothing is downloaded or decrypted while you browse.
Folders are shown with a folder icon (on a server archive — the network icon, as in the
browser), files with a file icon; the first row "⬆ .." goes up. A short tap on a folder opens
it. A long tap on a file or folder turns on marks and marks the object (for a folder all
files inside); the box on the right shows the mark. While marking, a short tap marks or
unmarks a file, and on a folder all files inside; when no marks are left the mode is turned
off. "Mark all" and "Clear marks" apply to the files of the current folder or to the search
results. The "⋮" menu holds "Refresh" (re-read the archive index). Search looks for files by
name in every folder of the archive.

"Restore to server" and "Restore to device" decrypt only the marked files into the folder
chosen in the browser (the server is only the one of this same profile). Only the objects of
the marked files are downloaded; no extra decrypted copies are left on the device or on the
server. The "Skip already restored" check box works as in a full restore. With the "Rsync
(daemon)" access type only restoring to the device is available: the "Restore to server"
button is disabled. In the browser opened from the main screen, opening a `*-Encrypted`
folder also opens the "Archive view" window instead of the folder list. The window has an
"i" tip with the same explanation.

Details: objects from the server are downloaded one by one into a temporary folder and
deleted after decryption; every file is verified by SHA-256 and written via `.part`. The
archive is only read. When restoring to a server the files are decrypted into a temporary
folder, sent via rsync and wiped; profile options (including `--delete`) do not apply and
nothing is deleted on the server; free space equal to the archive size plus a small reserve
(1% or 1 MiB, whichever is larger) for temporary files is needed. The restore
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
selected language). Right below it is the "SSH: post-quantum key exchange" block: the list
of exchanges available on the device. The line "Available: mlkem768x25519-sha256" with
the grey explanation "(ML-KEM-768 + X25519)" on the next line — when the device supports
ML-KEM-768; then "Available: sntrup761x25519-sha512" and "(NTRU Prime + X25519)".
If neither is available — one line "Not available on this device: using X25519".
Then the list of components: rsync 3.5.2
(GPL-3.0-or-later), AndroidX (Apache 2.0), Kotlin and kotlinx.coroutines (Apache 2.0),
sshj 0.50.0 with slf4j and asn-one (Apache 2.0 / MIT), smbj 0.15.0 with mbassador and asn-one
(Apache 2.0 / MIT), Bouncy Castle 1.87 (Bouncy Castle Licence;
SSH cryptography, ML-KEM-768, sntrup761/NTRU Prime, TLS for FTPS — BCJSSE). The helper program `rxssh` is part of the
Rxsync source code (GPL-3.0-only, see NOTICE). The icon is original work for the Rxsync
project, GPL-3.0-only. Full texts are the `LICENSE` and `NOTICE` files in the repository (`NOTICE.en.md` is the English
  translation of `NOTICE`).
Below the card with the name and version there is a line: “The source code was created with the
help of AI assistants. Author: forxsync.”

At the bottom of the screen (English and Chinese interface only) there is a Donation
section: a line about a voluntary, gratuitous donation and a "Cryptocurrency (USDT, TRX, SOL, LTC)" spoiler
with the accepted coins and wallet addresses. Tap an address to copy it; send only on the
network named next to the address.

## 10. Limitations of this version

- The schedule works while the phone is on; the time may shift because of battery saving.
- Network search covers the local network and IPv4 only; the port is not filled in when a device is chosen, except for the "SMB" access type: it sets port 445.
- rsync over SSH needs rsync on the server (protocol 30 or newer); with
  `ForceCommand internal-sftp` it will not run — use a dedicated rsync user.
- `--protect-args` is not used; spaces, quotes and non-ASCII characters in paths work due to
  argument escaping.
- Export and import carry app settings, profiles, trusted server keys and (optionally) SSH
  keys; schedules are included, logs are not.
- An encrypted archive cannot be read by plain rsync: `…-Encrypted` holds objects in `data/`
  and an encrypted index. Decrypt it with the app (section 8, section 12) or with the
  `rxsync-decrypt.py` script (Python 3); the format is described in `docs/Archive-format.md`.
- In an encrypted run `-n` does not apply: comparison uses size and time from the index
  and SHA-256 for changed files.
- The trash works for the device, FTP/FTPS, SFTP and SMB; a profile with an rsync
  daemon has none. On the device the trash is common to all local profiles, on the server
  every profile has its own (in the profile folder or in the "Trash folder"); emptying the
  trash on profile deletion affects the objects of this profile and the leftovers of the old
  trash in the root. On the server only objects inside the trash folder of the profile are
  moved to the trash, the rest is offered to be deleted permanently. An rsync daemon module or a
  restricted SSH login (rrsync) may forbid
  `--backup` and `--backup-dir` — then a run with the "backup folder" option ends with an
  rsync error.
- If profile deletion is interrupted (for example, the app is closed by the system) between
  emptying the trash and deleting the passwords, unused passwords of the deleted profile
  remain in the app's protected storage.
- Builds are arm64-v8a only.

## 11. Troubleshooting

- **The schedule did not run** — check that background work is allowed (section 12,
  "Background work"), the profile is active and configured, the global schedule is on (or
  the profile has its own). If the log says "Server key is not confirmed…" — run the profile
  once by hand.
- **The log says "Schedule: the background service notification was not shown…"** — Android
  did not allow the service notification, sync was not started. Check the app notifications
  and "Background work" (section 12); the app retries in 15 minutes.
- **The log says "Schedule: the system did not allow starting the background service…" or
  "Schedule: could not start the background service…"** — Android did not let the scheduled
  sync service start (for example, the system stopped it or auto-start is disabled). Check
  "Background work" (section 12); the app retries in 15 minutes.
- **"Sync is not possible — configure the profile first: …"** — fill in the source, destination
  or server as stated.
- **"rsync password not set"** — "Login" mode with an empty password: enter it or pick
  "Anonymous login" if the module allows it.
- **"rsync error (code 5)"** — the path must start with the rsync daemon module name (e.g.
  `backup/Test`), no leading `/`.
- **"The destination folder on the server was not created: rsync does not create nested
  folders…"** — the parent folder of the destination is missing: rsync creates only the
  last folder of the path. Create the parent folder on the server beforehand (for example
  with the browser) or set the destination one level up.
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
- **"rrsync … error: SSH_ORIGINAL_COMMAND does not run rsync"** — leave `rsync` in "Path to
  rsync on the server" (rrsync is set only in `authorized_keys` on the server) and set "Path root
  (rsync)" to the rrsync folder.
- **"SSH: the server forbids running commands (exec)"** — a normal SSH login with rsync is
  needed (not available with `ForceCommand internal-sftp`).
- **"SSH login not specified" / "SSH key not selected" / "SSH password not specified"** — fill in the SSH
  fields for rsync or turn on "Use SFTP browse SSH… for rsync".
- **"helper rxssh not found"** — reinstall the app.
- **No access to device folders** — on Android 8–10 check the storage permission, on
  Android 11 and later — «All files access» (section 1).
- **No log** — open "Open log"; for an incomplete profile it shows the reason at once.
- **Network search found nothing** — the phone must be on the same Wi-Fi, multicast must be
  on in the router; otherwise enter the address by hand.
- **Deleted a file on the server but it is still in the archive** — see "Delete unencrypted
  transit data on the device" in section 3.

## 12. Settings

Opened from **⋮** → "Settings"; the top has the title and a round **✕** button.
Every item has an **i** icon with an explanation — the same things, briefly.

### Language

The topmost block: under the title "Language" the drop-down list comes right away (there is
no separate "Language" row). Items: "As in system" (default; an unknown language means
English), "Русский/Russian", "中文/Chinese", "English". After a change the screen is rebuilt at
once and the choice is remembered. System elements inside the app — dates and buttons in
system dialogs ("Cancel"/"OK") — also follow the chosen language.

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
appears next to it (off): off — the "Utilitarian" theme (black, white, grey), on —
"Terminal": on the dark side a black background and green text #33FF33, on the light side a
white background and green #00A000, coloured status badges. The light or dark side comes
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

With a large system font (from about 130 %), rows where a label sits next to a field or
button stack into two lines, and buttons and captions wrap by width — the right edge is
not cut off.

### Notifications

- **"Enable notifications"** (on) — show sync progress and result in the shade. If off, there
  are no notifications at all and "Silent" becomes inactive.
- **"Silent"** (on) — notifications without sound or vibration. If off, the result comes with
  sound; progress is always silent (two separate Android channels). A pair plays one sound —
  when both tasks finish. Each result arrives as a new notification even when its text is the
  same as last time ("No errors · No changes"); the previous result of the profile is replaced.
- If notifications are off in the system, a link appears under the switches: "App
  notifications are off in the system — open settings".
- On Android 13 and later notifications need a system permission: Rxsync asks for it on
  first launch. If you decline, there will be no notifications; you can turn them on via the
  link under the switches or in Android settings → «Apps» → Rxsync → «Notifications» (may
  differ).

### Sync settings

**"Enable scheduled sync"** (off) — run active profiles set to "As in general settings" at the
global time. A profile with "Own schedule" runs at its own time even when the global one is
off.

**"Start time"** — "Daily" or "Weekly", the time, and for weekly the day of week (default
"Daily, 08:00"). The global time is single. If profiles depend on it, a dialog lists them
before the change or turning off: their time is kept as "Own schedule". After a reboot, an app
update, a time or time zone change the schedule is recalculated.

**"Mass deletion guard"** (on) — before a run from the main screen for a profile with
`--delete` (not encrypted) the app makes a trial run and asks for confirmation if more files
would be deleted than set in "Delete no more than this many files per run" (50 by default;
0 — do not check the threshold). A batch, the tile and a scheduled run go without a
question; on an external Intent launch the run is cancelled and recorded in the log if more
than the threshold would be deleted or the check failed.

**"Trash retention, days"** (1) — how many days to keep objects deleted to the
trash: 1 to 30. Expired objects (and the leftovers of the old trash in the root) are deleted
when the browsing window of this side opens, when the "Trash" window opens and before a new
deletion; no background service is needed. Details are behind the "i" icon next to the title.

**"Exact alarms"** (Android 12 and later; appears when the schedule is used) — the system
"Alarms & reminders" permission. With it the schedule runs at the exact time. The "Allow"
button opens the system screen, on the right the status "Allowed" or "Not allowed", under
the button a short note "Without this permission the schedule still works, but runs may be
delayed." Details are behind the "i" icon next to the title: without the permission the
system runs an inexact alarm with a delay (usually a few minutes, longer in battery saving
mode), and what was missed Rxsync catches up (it checks the schedule for the last 12 hours);
after the permission is granted the schedule is recalculated by itself.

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

**"Only while charging"** (off) — run sync (manual, batch, scheduled and external) only
while the phone is charging. If the condition is not met — a message with the reason or
"Skipped. …" in the log.

**"Run when battery is at least, %"** (0) — the minimum battery level: 0 — do not check,
otherwise the run goes only when the battery is at or above the set value (0 to 100). The
level is read from the system battery data at the moment of start; if the system does not
report it, the check is skipped.

**"Do not run with Data Saver"** (off) — do not run sync when the system Data Saver is on or
the phone is on a metered network (mobile data or a Wi-Fi network marked as metered in the
system).

### Background work

Android limits background work (battery saving), so the schedule may not run. The **"Allow"**
button opens the system "Battery optimization" screen with a list of apps; on the right the
status "Allowed" or "Not allowed". Find Rxsync in the list and choose "Don't optimize" /
"Unrestricted" (the name may differ; if there is no list, switch "Allowed" / "All apps").
If Rxsync is not in the list or a different screen opens — phone settings → "Battery" →
"Battery saving" (may differ) → Rxsync → "Don't optimize" / "Unrestricted"; some phones
also have "Auto-start". On first install Rxsync offers to do this itself once.

### External launch

Rxsync can be launched not only from the main screen: shortcuts by a long press on the app
icon, the tile in Quick Settings and a broadcast Intent from other apps — see section 6,
"External launch: shortcuts, tile and Intent". All launch limits (profile activity, Wi-Fi
and networks, charging, Data Saver) apply here as well.

**"Allow external launch"** (off) — accept a broadcast Intent from other apps (Tasker and
similar). Shortcuts (with the random token) and the tile work regardless of this checkbox.
Risk: any app on the device can start synchronization; such a launch does not ask for the
mass deletion guard confirmation — above the threshold or on a failed check it is cancelled
and recorded in the log.

**"Quick Settings tile: what to run"** — a list: "All profiles" or one of the active
configured profiles. The chosen action is run by the "Rxsync" tile in the Quick Settings
panel; the tile is added to the panel by hand.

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

**How to decrypt without the app.** The note in the archive root is described in section 8.
The `rxsync-decrypt.py` script (Python 3, in the source code and in the release): `pip install cryptography argon2-cffi`,
then `python3 rxsync-decrypt.py <archive folder> <where to put files>`; the script asks for
the password itself. On Android run it in Termux or a similar app with Python. The format is
described in `docs/Archive-format.md`.
