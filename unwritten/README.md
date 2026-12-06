# The Unwritten
Original adaptive horror mod for Minecraft 26.3, NeoForge 26.3.0.118, Java 25. Existing 1.20.1 modpack files are untouched.

## Implemented code
- Per-player director with tension, karma-dependent event probability and cooldowns.
- Separate atmospheric layer: occasional private footstep echoes along remembered routes in familiar areas, with a bounded per-world local save and independent cooldown. No remote tracking or gameplay changes.
- Bounded region visit history and per-world, per-player versioned state files under unwritten/. Periodic, disconnect and shutdown saves.
- Data-pack registered Help and Sacrifice story dimensions with a safe spawn manager, story-triggered transitions and distinct horror-pressure tuning.
- Karma changes from killing monsters (+1), passive land or water creatures (-3).
- Targeted spatial sounds and private apparitions rendered with the original Watcher model, plus a dedicated registered Stalker mob for bounded server-side chase encounters.
- Private temporary obsidian apparition restored from authoritative world state, without changing actual blocks.

## Model and asset provenance
- The social mimic uses Minecraft's vanilla player renderer, source player's skin and equipment data; this is intentional because it impersonates a real player.
- The Stalker and distant apparitions use the **original Watcher model, texture, glow layers and animations from Alex's Caves**, through the 26.3 NeoForge continuation **Alex's Caves Continued 1.1.3**. The project does not copy or repackage those assets; it uses the source mod's renderer at runtime.
- Required runtime dependencies: [Alex's Caves Continued](https://modrinth.com/mod/alexs-caves-continued) (LGPL-3.0) and [CodxLib](https://modrinth.com/mod/codxlib) (required by Alex's Caves Continued). Install the NeoForge 26.3 builds on both server and clients. A small compatibility mixin maps Alex's Caves 1.1.3's removed `ModConfig.Type.COMMON` reference to NeoForge 26.3's equivalent `LOCAL`; it does not patch or repackage the dependency.
- The source model is a Watcher, not a bespoke Stalker design. The Unwritten AI owns its movement/chase; the original Watcher possession mechanic is explicitly disabled in this adapter.
- The Broken Script and The Stalker Horror assets are not copied: their published asset terms do not grant unrestricted reuse. A compatible source model is used instead.

## Verification
- CI compiles the mod and runs standalone policy tests.
- The dedicated-server job boots Minecraft 26.3, verifies both story dimensions and safe arrival surfaces, and tests journal recovery after a server restart.
- The two-client in-world test verifies social projection, TAB isolation, synthetic identity cleanup and the Stalker entity lifecycle. The external Watcher renderer must also pass the client smoke test before this model integration is considered complete.
- Real-world gameplay, Essential-authenticated friends and third-party claim-mod compatibility still need runtime verification.

## Build
From repository root: `gradle -p unwritten build` (Gradle 9.2.1, JDK 25).

## Language / Язык
The mod uses each client's Minecraft language setting. English and Russian are included; players can use different languages in the same world. Русский: Настройки → Язык → Русский. Сюжет, сообщения, ложные личные сообщения, субтитры и названия существ переведены; имена игроков и команды не изменяются. Alex's Caves and CodxLib provide their own translations.

## Голосовой мимик / Voice mimicry (optional)
The mimic can build context-dependent sentences from a consenting partner's actual recorded words. It uses Simple Voice Chat's microphone packets, local Vosk recognition with word timings, and a private spatial audio channel. Only the selected viewer hears it. No voice files or transcripts are written by this mod; relevant words are kept in bounded session memory. No account impersonation outside this game. Group chat is excluded. No recording or playback before two players individually opt in. Leaving the world or opting out clears that player's clips and stops playback involving them.

### Установка для игры вдвоём (Windows)
1. Установите [Simple Voice Chat 2.6.27 для NeoForge 26.3](https://modrinth.com/mod/simple-voice-chat/version/qqFzNjgd) обоим игрокам и на сервер/хост. Голосовой чат должен уже работать между вами (UDP-порт настраивается самим Simple Voice Chat).
2. На компьютере, где работает сервер (в LAN — у хозяина мира), установите Python 3.11 x64 и Vosk: `py -3.11 -m pip install vosk==0.3.45`. Скачайте [русскую офлайн-модель](https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip) и распакуйте её.
3. Перед запуском лаунчера задайте переменные среды в PowerShell (путь к модели укажите свой):

```powershell
$env:UNWRITTEN_VOSK_MODEL = 'C:\\vosk\\vosk-model-small-ru-0.22'
$env:UNWRITTEN_VOSK_PYTHON = (py -3.11 -c "import sys; print(sys.executable)")
# Запустите Minecraft launcher из этого же PowerShell, чтобы унаследовать переменные.
```

4. Каждый игрок вводит `/unwrittenvoice on` и общается через обычный proximity chat (не группу). `/unwrittenvoice status` показывает число распознанных слов. `/unwrittenvoice off` отменяет участие, очищает свои записи и останавливает связанное воспроизведение. Согласие не сохраняется между сеансами.

Мимик использует только собранные слова одного игрока, выбирая подходящую фразу для наблюдения, копирования или шахты. Если не хватает слов, он молчит; поддельные имена офлайн-друзей не озвучиваются чужим голосом. Механика не синтезирует новые голоса и не отправляет аудио на сторонние серверы. Для английского нужен соответствующий локальный Vosk model. Для обычной игры без голосовой мимикрии дополнительные зависимости не нужны.

Dev runtime: `gradle -p unwritten -PunwrittenVoiceChat runServer`. The real microphone and UDP playback need an additional voice-enabled test; the standalone VoiceWordBankTest covers audio slicing, composition, context and speaker separation.

## Essential / Друзья Essential
Для игры вдвоём установите совместимую версию Essential на оба клиента. В своём мире каждый игрок может включить использование собственного списка друзей командой `/unwrittenfriends on`. Команды `/unwrittenfriends status` и `/unwrittenfriends off` проверяют и отключают участие. Согласие действует на текущее подключение. Мод читает только список уже добавленных друзей через API Essential, исключает себя и участников текущего мира, получает публичный профиль и скин через Minecraft. Сервер получает только один выбранный ник и случайный идентификатор запроса; UUID друга, список друзей и скин остаются на клиенте. Ник и скин появляются вместе или используется вымышленная личность при ошибке/тайм-ауте. TAB, сообщения и сущность остаются приватной игровой иллюзией, не настоящим входом аккаунта. Essential не является обязательной зависимостью. Проверка с авторизованным аккаунтом требует локального запуска обоих игроков.

## Установка готового комплекта
В успешном запуске **Unwritten Minecraft build** артефакт `the-unwritten-coop-pack` содержит импортируемый `.mrpack` для Modrinth App / Prism Launcher. Версии Minecraft, NeoForge, Alex's Caves Continued, CodxLib и Essential зафиксированы. Свой JAR включён только после успешной серверной проверки; внешние моды скачивает лаунчер. Голосовой чат не включён по умолчанию. Оба игрока импортируют одинаковый комплект и создают новый мир.
