# 酷酷影院 · Kuku Cinema

[简体中文](README.md) | **English**

A children's video player for the home local network, primarily installed on Android-based TVs. It is designed for families with children aged 18 months and older, providing viewing controls, content management, and related features. Its ad-free in-app experience is intended to help children stay focused.

Parents set up the entire content library, choose which cartoons are available, and define viewing rules. Children use the TV remote to browse, resume, and play approved content.

A home computer or NAS can serve as storage for the media server. The TV runs the player, while parents use a browser on a phone or computer to manage content and viewing behavior. This project does not provide movie downloads or streaming-service accounts.

**Latest update: 1.2.0 beta1 sharing test release.** The Apple Silicon Mac package has undergone some testing on real hardware. The Windows x64 package has been assembled and statically checked, but still needs testing on Windows hardware. The brand selector provides installation guidance, and some TV models have been tested. Bug reports and suggestions are welcome—help us improve the project together.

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

1. Download the original package for your computer and its SHA-256 checksum file from [GitHub Releases](https://github.com/ayambean/KukuCinema/releases/tag/v1.2.0beta1). Use the DMG for Apple Silicon Macs. On Windows 10/11 x64, download the ZIP and extract it completely.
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
| Network | Use the same trusted home local network. The computer must be powered on, logged in, and connected. The library is unavailable while the computer sleeps. |

## Features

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
