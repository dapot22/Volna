<div align="center">

# ▂▅▇▃　VOLNA　·　Волна

**Minecraft Radio　 /　 Purpur 26.3　 /　 Java 25**

Request a song for everyone near a radio, or take your own playlist on the road. Control playback in your browser and listen in Minecraft.

**[↓ Download Volna 3.2.0](https://github.com/dapot22/Volna/raw/refs/heads/main/dist/Volna-3.2.0.jar)**　 ·　 [Install](#install)　 ·　 [Changelog](CHANGELOG.md)　 ·　 [Русский](README.ru.md)

</div>

![Live station, search and request queue](docs/newyear.png)

**First listen.** Run /volna in Minecraft and open your personal link. Select «Заказать» beside a track and walk up to a receiver. For private listening, open [My Wave](Personal.md) and equip a [pocket radio](Pocket.md).

## 3.2.0　·　Seasons and celebrations

**One theme for the whole server.** Run /volna while online as an OP and select «Оформление». Pick a theme or leave «Автоматически» enabled. Your choice survives restarts.

<img align="right" width="42%" src="docs/op.png" alt="OP · Оформление">

New Year runs from December 20 through January 8 and Halloween from October 25 through November 1. February 14 and March 8 each have a theme. The four seasons cover all remaining dates, using the server clock.

The antenna sends out waves on air and a record spins in the personal player. Both stop on pause. The equalizer is decorative. Use «Анимации» to turn off effects in your browser.

<br clear="both">

### Summer and Halloween

| Summer broadcast | Halloween |
| --- | --- |
| ![Summer](docs/summer.png) | ![Halloween](docs/halloween.png) |

### My Wave

![Personal player](docs/mine.png)

_Screenshots of the Russian web interface with sample names and tracks._

<details>
<summary>Features from 3.0 and 3.1</summary>

**3.1.0 — Song sharing and player submissions**

- In My Wave, select «Передать песню другу» and enter the recipient's name. They receive an in-game notification and a request under «Песни от друзей». Offline delivery works for existing libraries.
- Requests survive restarts and expire after seven days. Acceptance creates an independent copy against the recipient's quota. Declining uses no space. Removing the original before acceptance cancels the request.
- Operators now have a dedicated «Заявки игроков» tab with separate views for shared station submissions and all personal tracks. Sharing with a friend does not publish a song.

**3.0.0 — My Wave**

- Players can upload MP3, WAV and Ogg Vorbis recordings without operator approval. Volna converts them to WAV and stores each player's library, playlists and playback position under their own UUID in `plugins/Volna/players/`.
- Sneak and right-click to switch between personal and shared radio. Use the swap-hands key with the receiver in your main hand to skip a personal track. The site supports pause, seeking, volume, repeat and shuffle.
- Players can submit songs for the shared library. Operators can preview, reject or approve submissions. Approval copies the track into the shared library. Stationary radios continue to play the shared station.
- Defaults are 500 MiB of converted WAV files per player, 30 MiB per upload and 15 minutes per track. Adjust them in `config.yml`.

[Personal radio](Personal.md) · [Pocket radio](Pocket.md) · [Русская инструкция](README.ru.md)

**Shared station**. Operators can use /volna to seek, jump ±10 seconds, pause and change speed (0.5× to 2×, pitch follows speed). Stop ends the track and holds the queue. Resume after Stop starts the next track. Each track starts at 1×. Keep config.yml, replace the previous JAR and restart the server.

</details>

<a id="install"></a>

## Requirements

| Where | Install | Purpose |
| --- | --- | --- |
| Server | [Purpur 26.3](https://purpurmc.org/) and Java 25 | Runtime |
| Server | [PacketEvents](https://modrinth.com/plugin/packetevents), Spigot build for 26.3 | Required by Simple Voice Radio |
| Server | [Plasmo Voice](https://modrinth.com/plugin/plasmo-voice), Paper build for 26.3 | Voice transport |
| Server | [Simple Voice Radio 0.0.9](https://modrinth.com/plugin/simple-voice-radio/version/0.0.9) | Radio blocks, broadcast API and bundled MP3/Vorbis decoders |
| Player | [Plasmo Voice](https://modrinth.com/plugin/plasmo-voice) client mod for the player's loader and game version | In-game audio |

Use Simple Voice Radio **0.0.9**. The converter uses internal decoder classes from that release. Volna runs its own web server and requires no FFmpeg, database, external music account or separate VPS.

## Install and test

1. Stop the server. Place the three server dependencies and **one** Volna JAR in the server's plugins directory. Keep an existing Volna data folder when upgrading.
2. Start the server once. Edit [plugins/Volna/config.yml](resources/config.yml), then restart. The default site at http://127.0.0.1:25562 is local to the server.
3. For Pterodactyl, allocate a separate TCP port. For example, with port 25562 and an HTTPS proxy forwarding to that allocation, set the following values. Replace the sample domain with your actual site address.

```yaml
bind: '0.0.0.0'
port: 25562
public-url: 'https://radio.example.org'
frequency: 2
```

Keep the other settings. Use a dedicated hostname with no path prefix. For a trusted private network, a direct URL can include the port, e.g. http://192.168.1.10:25562. Use HTTPS for public access, restrict direct access to the backend and allow 105 MiB request bodies on the proxy. The web port is independent of the Minecraft and voice ports.

4. Verify Plasmo Voice works. Place a radio in **Output** mode on frequency **2** and stand near it.
5. Run `/volna` in game and open the private chat link. Select **Volna FM**, then **Заказать** (request). Three original instrumental tracks are bundled for a first test. The browser controls playback. Audio comes through the receiver.

## Library and playback

Operators who are online can select multiple tracks under **Пакетный конвертер WAV** and click **Загрузить и конвертировать**. Keep the tab open during transfer. Each web upload is limited to 100 MiB. Existing names are preserved. For large collections, copy files or unpack an archive directly into `plugins/Volna/audio/`. Use audio you have permission to broadcast.

- MP3, OGG Vorbis and compatible WAV files are scanned up to ten levels deep. Use `Artist - Title.mp3`. The optional second folder defaults to `plugins/SimpleVoiceRadio/audio`. Set `library-path: ''` to disable it.
- A background worker converts one file at a time to 48 kHz mono 16-bit PCM WAV. Ready tracks become available automatically. The cache in `plugins/Volna/wav-cache/` survives restarts. Allow about 5.76 MB per minute plus originals, with a 512 MiB limit per converted file. To rebuild the cache, stop the server and clear only that folder. Keep the originals.
- Requests play before the background selection. **Моя музыка по кругу** shuffles your library without the bundled tracks. **Новогодний микс** selects seasonal titles by keywords. **Сейчас** interrupts the current Volna track. **Далее** moves a track to the front. **Стоп** ends the track and holds the queue. **Продолжить** starts the next track.
- The default is two pending requests per player, 100 total, 30-minute private sessions and a 30-second scan interval. A new link invalidates the previous one. Sessions and queue are held in memory. Keep the link private.

## Commands and diagnostics

| Command | Access | Action |
| --- | --- | --- |
| `/volna` | Player | Issue a personal site link |
| `/volna pocket [player]` | OP | Give a pocket radio |
| `/volna status` | OP or console | Show web address and converter status |
| `/volna scan` | OP or console | Rescan and retry failed conversions |
| `/volna skip` | OP or console | Skip the current Volna track |
| `/volna clear` | OP or console | Clear pending requests |

The operator panel requires an online player with OP. Open **Логи → Обновить → Скачать TXT** for diagnostics. If the site is unreachable, check the bind address, public URL and port allocation. For silence, check the receiver mode, frequency, voice connection and whether another broadcast is active.

## Build and verification

On Windows with JDK 25 on PATH, run `.\build.ps1` in PowerShell from the repository root. The script downloads the pinned build dependencies, verifies SHA-256 checksums, builds the JAR and runs Smoke.java. BatchTest.java is an additional integration test for local audio samples. The published binary is in [dist](dist/).

SHA-256 of the published JAR
```
A2697D93875307747D73ED8FF715080C71A5A6B78079F59349674AF613ADF5D2
```
