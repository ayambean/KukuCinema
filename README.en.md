# 酷酷影院 · Kuku Cinema

[简体中文](README.md) | **English**

A children's video player for the home local network, primarily installed on Android-based TVs. It is designed for families with children aged 18 months and older, providing viewing controls, content management, and related features. Its ad-free in-app experience is intended to help children stay focused.

Parents set up the entire content library, choose which cartoons are available, and define viewing rules. Children use the TV remote to browse, resume, and play approved content.

A home computer or NAS can serve as storage for the media server. The TV runs the player, while parents use a browser on a phone or computer to manage content and viewing behavior. This project does not provide movie downloads or streaming-service accounts.

**Latest update: 1.2.0beta4 sharing test release (December 9, 2026).** The Apple Silicon Mac package has undergone some testing on real hardware. The Windows x64 package has been assembled and statically checked, but still needs testing on Windows hardware. The brand selector provides installation guidance, and some TV models have been tested. Bug reports and suggestions are welcome—help us improve the project together.

## Why Kuku Cinema?

**A small home cinema with content chosen by parents and controls children can use.** Choose the cartoons and viewing rules first, then hand over the remote without asking children to browse a recommendation feed.

| What you need | How Kuku Cinema helps |
| --- | --- |
| Only parent-approved content | Approve series, seasons, folders, or individual episodes. Children see only the approved playlist, with no ads inserted by this app. |
| No computer running all day | **TV / USB mode** plays files the TV can read directly. Local playback needs neither a computer service nor internet access; phone management still needs the same LAN. |
| A gentler end to viewing | When the rules allow, announce that this is the last episode, let it finish, then stop autoplay. Trying to choose content during a break also triggers a reminder. |
| Easy navigation and resume | Browse posters and seasons with the remote, scroll through episodes, resume from a saved position, and use continuous playback. |
| Visibility for parents | See current playback and daily records with start, end, and viewing duration. Manage from a phone, computer, or the TV's parent interface. |
| A library stored on a computer | Mac / Windows services expose only the selected folder, with playlists of up to 10,000 episodes. Paired devices use signed discovery to handle LAN address changes. |
| A family-friendly interface | Day/night colors, preview cards, optional cover numbering, session-level volume leveling, and an exit password. The parent HTTPS gateway supports passkey setup. |

[Download the latest test release](https://github.com/ayambean/KukuCinema/releases/tag/v1.2.0beta4) · [Getting started](#getting-started) · [Release history](#latest-release-and-history)

## Latest release and history

This public release is **1.2.0beta4-share**, combining the beta2 and beta3 features with the beta4 fix. The previous public release was beta1.

| Version | Changes |
| --- | --- |
| **beta4 · This release** | Fixes resume playback jumping back to the beginning on some videos with sparse keyframes, using more accurate seeking. |
| beta3 · Included | Announces a break after the final episode and stops autoplay. Selecting a poster, episode, or history entry during a break also triggers a reminder; repeated clicks do not overlap speech, and reminders do not consume viewing time. |
| beta2 · Included | Adds batch TV / USB import, folder and season grouping, background duration analysis, and static thumbnails. Volume identifiers and relative paths allow files to be located again when the same storage volume is remounted. |
| beta1 · Previous public release | Mac / Windows deployment assistants, TV-brand installation guidance, FFmpeg download help and detection, plus optional cover numbering, volume leveling, and an exit password. |

**Validation scope:** The same feature code has been tested on a TCL Android 9 TV for local import, playback while the computer service is offline, precise resume, and stopping autoplay at a break. The public sharing edition uses the TV's offline TTS engine, so voices depend on the device; text reminders are used when no offline Chinese voice is available. Physical USB unplug/replug behavior, scoped storage on newer Android versions, native Windows operation, and other TV models still need testing. See the [release notes](https://github.com/ayambean/KukuCinema/releases/tag/v1.2.0beta4) for this release's checks.

**Upgrading:** Install the APK from the same release source over the previous public version to retain accounts, playlists, and rules. Do not uninstall first. The computer assistants include the updated APK. If installation fails because of a signature mismatch, check its source before clearing any data.

## Interface preview

These screenshots show the application running. TV screenshots were captured on a real TV; the mobile parent interface uses test content. Posters and video frames illustrate the interface only; the software does not include these videos.

### TV home screen · Dark mode

The home screen brings together the poster wall, continue-watching panel, network connection, and server status. Screenshot version: 1.2.0beta1.

![Kuku Cinema TV home screen with a dark poster wall and continue-watching panel](docs/screenshots/tv-home-dark.png)

### Seasons and episodes · Dark and light modes

The interface also supports switching automatically between dark and light modes based on the time.

### Mobile parent interface

Manage approved programs, check playback status, and use the bottom navigation to switch between playback controls, viewing records, and time rules. This screenshot is from the 1.2.0beta1 browser test interface and uses sample programs.

<img src="docs/screenshots/parent-mobile.png" alt="Kuku Cinema mobile parent interface with program management and fixed bottom navigation" width="320">

[View screenshot details and original images](docs/screenshots/README.en.md)

## Getting started

### Option 1: TV storage / USB only (no computer library required)

1. Download `family-cinema-1.2.0beta4-share.apk` from the release and install it on an Android 8+ TV / box that permits APK installation.
2. Follow the TV's first-run instructions to create a parent account, then save the viewing rules. Use the LAN address displayed on the TV for phone management, or open detailed management on the TV itself.
3. Place your own videos in shared storage or a USB drive readable by the TV. Grant read access when prompted, then select files or folders under “Sources → TV / USB” (片源选择 → 从本机 / U 盘选片) and add them to the playlist.
4. Return to the cinema and play an episode. Keep the TV's system clock correct. Local-only playback does not require computer-library setup; phone management still requires the same LAN.

Local sources currently use static thumbnails, without the short previews generated by the computer service. H.264/AAC MP4 is recommended; actual support depends on the TV's decoders and storage permissions.

### Option 2: Store videos on a computer and play them on the TV

1. Download the original package for your computer and its SHA-256 checksum file from [GitHub Releases](https://github.com/ayambean/KukuCinema/releases/tag/v1.2.0beta4). Use the DMG for Apple Silicon Macs. On Windows 10/11 x64, download the ZIP and extract it completely.
2. Open the deployment assistant and select your TV brand. **Follow the instructions to check the TV's operating system before selecting it.** If unsure, leave it set to “Unknown” (未知). Continue only after confirming Android 8 or later and permission to install APKs.
3. Leave the computer address as `auto`. Find the TV's IP address in its network details. Select a dedicated video folder, then save and start the library service.
4. Export the APK to a USB drive, install it through the TV's file manager, and open the app. On your phone, use the address and pairing code displayed on the TV to create a parent account.
5. In the parent interface, enter the separate computer-library address and pairing code. Add programs, set viewing rules, and play an episode to verify the setup.

Detailed instructions: [Cross-platform installation guide](desktop/跨平台安装教程.html) (Chinese; download and open in a browser) · [Validation scope](desktop/跨平台验收说明.html) (Chinese) · [Build instructions](BUILDING.md) (Chinese)

| Device | Requirements and limitations |
| --- | --- |
| TV / TV box | Android 8+, APK installation allowed, and a remote with directional, confirm, and back buttons. Video codec support depends on the device. |
| Non-Android TV | Tizen, webOS, VIDAA, and similar systems cannot install this APK directly. Connect a compatible external Android TV box instead. |
| Mac | The package targets Apple Silicon and macOS 14+. No Intel Mac package is provided. |
| Windows | The package targets Windows 10/11 x64. Task Scheduler, WinForms, NTFS, and firewall behavior still require testing on Windows hardware. |
| Network | Phone management and computer media use the same trusted LAN. Computer media requires the computer to be powered on, logged in, and connected; local sources do not depend on its service. |

## Features

- Batch import of TV / USB files and folders, static thumbnails, and background duration analysis. Local and computer sources use the same viewing rules.

- Series, season, and episode management; a poster wall; resume playback; continuous playback; and viewing records grouped by day.
- Daily and per-session viewing limits, allowed time windows, and rest intervals to help children develop good viewing habits.
- When the conditions are met, let the current episode finish before taking a break, providing a gentler transition for children.
- FFmpeg is an optional computer-side tool for duration analysis, screenshots, and previews. It is not bundled. Once installed, it enables thumbnail extraction and previews. The assistant provides download guidance and automatic path detection; nothing needs to be installed on the TV.
- The computer library exposes only the selected folder. Paired devices use signed discovery to handle DHCP address changes, helping with some changes to server and TV IP addresses. For day-to-day use, fixed IP addresses for both devices are recommended.
- The parent interface supports local HTTPS and passkeys. On iPhone, Face ID can be used after the initial certificate setup.
- The sharing edition uses the TV's offline text-to-speech engine and does not include the developer household's voice recordings or videos.
- Optional cover numbering, per-playback-session volume leveling, and an in-app exit password are newly available and disabled by default. Volume leveling depends on Android audio-effect support and does not change the system volume.

## Limitations

In-app restrictions are not a TV-wide child lock. The system home screen, other apps, HDMI inputs, and system settings may still allow users to leave the cinema. Startup behavior, Wi-Fi reconnection, and brightness control depend on manufacturer permissions. The sharing edition does not include the private default-home-screen compatibility helper.

TV and media endpoints still use HTTP on the local network; HTTPS is used for the parent's passkey login endpoint. Do not forward these ports to the public internet. Passwords, viewing records, library paths, and pairing keys remain on the household's devices. Optional metadata lookup contacts external services; see the privacy notice. The installation packages currently have neither Apple Developer ID notarization nor Windows Authenticode signing.

## Contributing

When reporting compatibility, include the TV brand and model, operating system version, app version, and steps to reproduce the issue. See the [contribution guide](CONTRIBUTING.md), [security guidance](SECURITY.md), and [third-party notices](THIRD_PARTY.md) (currently in Chinese).

The project's original code is licensed under [MIT](LICENSE). Third-party runtime components retain their own licenses. This license does not grant rights to film or television content, third-party posters, or trademarks.
