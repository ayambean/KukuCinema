# Kuku Cinema · 酷酷影院

[简体中文](README.md) · **English**　|　[Release history](#release-history) · [Report TV compatibility](https://github.com/ayambean/KukuCinema/issues/new?template=compatibility.yml)

**Parents choose the library. Kids choose a story with the remote.** Kuku Cinema is an open-source Android TV player. Children see only approved titles inside the app, with no ads inserted by the player. Parents can let the current episode finish before a break.

**[Download the TV APK](https://github.com/ayambean/KukuCinema/releases/download/v1.6.2beta3/family-cinema-1.6.2beta3-share.apk)** · [Getting started](#getting-started) · [Mac and Windows library](#computer-library) · [All files and checksums](https://github.com/ayambean/KukuCinema/releases/tag/v1.6.2beta3)

**1.6.2beta3 public beta** · Android 8+ TV or box · Bring your own videos · For phone transfers or USB playback, install just the TV APK. The app interface is in Chinese.

![Kids home screen with bedtime stories, a resume point and estimated lengths](docs/screenshots/kids-home.png)

*The kids home screen shows sample stories. Upgrades keep your previous home screen. Switch under Cinema settings → Child's TV experience (影院设置 → 孩子的电视体验).*

## From picking a story to taking a break

| Send a video from your phone | Set viewing hours | Control playback from another room |
| --- | --- | --- |
| <img src="docs/screenshots/phone-inbox.png" width="240" alt="A video waiting for approval in the TV inbox"> | <img src="docs/screenshots/phone-schedule.png" width="240" alt="Separate weekday, weekend and holiday schedules"> | <img src="docs/screenshots/phone-remote.png" width="240" alt="Mobile controls for pausing, skipping and granting extra time"> |
| Transfer a file in a browser on the same LAN. Children can watch it after you approve it. | Set separate schedules for weekdays, weekends and holidays. Pick stories for bedtime. | See the estimated finish time, pause playback or grant one extra episode. |

**What fits in eight minutes?** The kids home screen suggests up to three approved episodes. For a partially watched story, only the remaining runtime counts. Parents can require a new episode to fit the available time or allow a few extra minutes. During playback, choose “Take a break after this episode” to stop autoplay when it ends.

![Daytime bear break screen showing an example next viewing time of 6:30 pm](docs/screenshots/bear-break.png)

*When the next viewing time is known, the bear tells children when they can watch again. This example uses a test schedule. [Screenshot sources, real TV poster wall and episode browser](docs/screenshots/README.en.md)*

## Getting started

1. **Install on the TV.** Check that your TV or box accepts Android APKs. Copy the [TV installer](https://github.com/ayambean/KukuCinema/releases/download/v1.6.2beta3/family-cinema-1.6.2beta3-share.apk) to USB and open it in the TV file manager. Non-Android systems such as Tizen, webOS and VIDAA need a compatible external box.
2. **Create a parent account.** Open Parent management (家长管理). On a phone connected to the same home network, scan the QR code or enter the displayed address. Use the TV pairing code to set a password. Save viewing hours and limits under Time rules (时间规则). Check the TV clock and date.
3. **Try one episode.** Pick a source under Sources (片源选择) using the table below. On the TV, select a title with the arrow keys and press OK to play. Press Back and reopen the episode to try resume.

| Where your videos are | How to add them |
| --- | --- |
| Phone | Open Wireless transfer → Select video (手机无线传片 → 选择视频) and keep the page open. Select the uploaded video and tap Add to playlist (加入片单). Up to 4 GB per file. Reselect the same file to resume an interrupted upload. Keep the original. |
| TV storage, USB or external drive | Allow storage access when prompted. Under 从本机 / U 盘选片, select files or folders and tap 加入片单. New files require separate approval. Storage permissions and decoders vary by TV. H.264/AAC MP4 is recommended. |
| Computer or NAS folder mounted on a computer | Set up the computer library below, pair it and approve series, seasons or episodes. |

Local playback works without a computer service or internet connection. Parents can also open detailed management on the TV with the remote and enter their password. No movies, streaming accounts or content subscriptions are included.

## Computer library

| Computer | Installer | Compatibility |
| --- | --- | --- |
| Mac | [Download DMG](https://github.com/ayambean/KukuCinema/releases/download/v1.6.2beta3/KukuCinema-Mac-AppleSilicon-1.6.2beta3.dmg) | Apple Silicon, macOS 14+. Locally signed, without Apple notarization. |
| Windows | [Download ZIP](https://github.com/ayambean/KukuCinema/releases/download/v1.6.2beta3/KukuCinema-Windows-x64-1.6.2beta3.zip) | Experimental Windows 10/11 x64. Extract fully and run 安装.cmd. Statically checked, pending native Windows testing. No Authenticode signature. |

Open the deployment assistant and follow the brand guide to check your TV system. Leave the computer address on `auto` and enter the IP from the TV's network details. Select a dedicated video folder, save and start the service. Enter the **computer library address and computer pairing code** in the parent interface. The computer code differs from the TV code used to create the parent account.

- Keep the computer awake and logged in to stream its library. Paired devices try to rediscover changed addresses. Cache approved episodes on the TV in advance for offline viewing.
- Optional FFmpeg runs on the computer for duration analysis, thumbnails and short previews. The assistant provides download guidance and path detection. TV-local sources use static thumbnails.
- With online matching enabled, the computer can look up artwork and Chinese descriptions by title and year from program websites, TVmaze and Wikipedia. You can also upload your own landscape cover.

Download the [installation guide](desktop/跨平台安装教程.html) and [validation notes](desktop/跨平台验收说明.html) to open them in a browser (Chinese). Both computer packages include the same TV APK.

## Everyday features

- **Find a story.** Favorites, watch later, tonight's list, bedtime stories, fixed numbering and remote safeguards. Split a long video by chapter or timestamp without editing the original. Playlists support up to 10,000 episodes.
- **Keep your place.** Daily history and resume points are stored separately. Send an episode from your phone and confirm it on the TV before playback.
- **Plan viewing.** Daily and per-session limits, rest intervals, day-specific schedules and temporary extensions. The release uses the TV's offline Chinese voice, with text reminders when unavailable.
- **Maintain and move a library.** Find unavailable files and relink them while keeping progress. Migration backups use a separate passphrase. Videos, cover files, login and pairing credentials, and detailed history are excluded.
- **Customize the experience.** Day/night themes, spoken titles, volume leveling and an exit password. Volume leveling depends on device support and leaves the system volume unchanged.

## Release history

**[1.6.2beta3 · December 27, 2026](docs/releases/v1.6.2beta3.md)** is the next public beta after [1.2.0beta4](docs/releases/v1.2.0beta4.md). It includes the following milestones.

| Version | Highlights |
| --- | --- |
| 1.6.2 | [Break cards and previews](docs/releases/v1.6.2beta3.md), [source checks and retry](docs/releases/v1.6.2beta2.md), [optional artwork and description matching](docs/releases/v1.6.2beta1.md) |
| [1.6.1](docs/releases/v1.6.1beta1.md) | Switch categories by moving focus and customize landscape covers |
| [1.6.0](docs/releases/v1.6.0beta3.md) | Kids home screen, schedules, mobile remote, offline cache and encrypted migration |
| [1.3](docs/releases/v1.3.0beta1.md) | Phone transfers, independent resume points, virtual episodes and bear breaks |

Stop playback, keep a backup, install the APK over the existing app from the same source and refresh the parent page. Keep the original app and data if the signature does not match. Update the computer service as well to use the new opt-in online metadata feature.

## Privacy and compatibility

Use only on a trusted home LAN. TV management and video transfers use HTTP. Do not forward ports to the public internet. The optional computer HTTPS gateway supports passkeys, including Face ID on iPhone after you configure your home certificate. HTTPS between the phone and computer does not cover the computer-to-TV connection.

Viewing rules apply inside the app. They cannot lock the system home screen, other apps or HDMI. Autostart, Wi-Fi recovery, brightness controls and storage access depend on the TV. The public build excludes the private home-screen helper. Selected workflows were tested on a TCL Android 9 TV using the household build. Other models, newer Android storage restrictions and physical USB reconnection still need testing.

## Contributing

[Share your TV model and playback results](https://github.com/ayambean/KukuCinema/issues/new?template=compatibility.yml), whether playback worked or you got stuck. Omit pairing codes, private network addresses, certificates and personal history. Report security concerns privately using the [security guide](SECURITY.md).

[Contributing](CONTRIBUTING.md) · [Build from source](BUILDING.md) · [Third-party notices](THIRD_PARTY.md) · [MIT license](LICENSE)

The original code is MIT-licensed. Third-party libraries, videos, artwork and trademarks remain subject to their owners' rights.
