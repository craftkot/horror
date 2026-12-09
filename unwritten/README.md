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

## Микрофон и голосовой мимик
Simple Voice Chat больше не нужен. Мод открывает выбранный в ОС микрофон через Java Sound (48, 44.1 или 16 кГц, моно). Для обычного определения шума никаких дополнительных программ не требуется.
- /unwrittenmic on — включить только измерение громкости. После команды две секунды помолчите для калибровки. Сервер получает только число 0–100; записи речи и распознавания нет.
- /unwrittenmic status — текущий уровень, чувствительность, число сохранённых слов.
- /unwrittenmic sensitivity 1..100 — выше значение, тем легче Сталкер услышит голос. Значение по умолчанию 50, порог игрового шума 60/100.
- /unwrittenmic off — выключить, очистить словарь и остановить воспроизведение. При выходе из мира микрофон автоматически отключается.

В шахте после примерно 90 доступных секунд может начаться 23-секундное событие тишины: 3 секунды на предупреждение, затем нужно не шуметь 20 секунд. Три громких отчёта, с постепенным спадом накопленного шума в паузах, привлекают Сталкера; он также может услышать громкость голоса прячущегося игрока в радиусе 18 блоков при погоне. При выключении микрофона или потере данных событие отменяется без наказания. Фоновый шум тоже считается шумом; используйте наушники.

### Необязательное распознавание слов для голосового мимика
На каждом компьютере, чей игрок хочет участвовать в голосовой мимикрии, установите Python 3.11 x64 и Vosk (py -3.11 -m pip install vosk==0.3.45), распакуйте русскую модель https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip. Перед запуском лаунчера задайте UNWRITTEN_VOSK_MODEL (путь к распакованной модели) и UNWRITTEN_VOSK_PYTHON (путь к python.exe). Запустите лаунчер из той же среды. Каждый участник вводит /unwrittenmic words вместо /unwrittenmic on. Мод сохраняет только ограниченный словарь распознанных аудиофрагментов в оперативной памяти. Только при наличии двух участников сервер запрашивает короткую составленную фразу и передаёт её единственному зрителю мимика; полного потока микрофона или списка слов сервер не получает. Никаких аудиофайлов, облака или стороннего голосового чата. При недостатке слов мимик молчит. Воспроизведение стерео использует направление и расстояние до двойника. Голос отсутствующих друзей Essential не имитируется. Прямой физический микрофон, драйвер и Vosk требуют проверки на компьютере игрока.

## Essential / Друзья Essential
Для игры вдвоём установите совместимую версию Essential на оба клиента. В своём мире каждый игрок может включить использование собственного списка друзей командой `/unwrittenfriends on`. Команды `/unwrittenfriends status` и `/unwrittenfriends off` проверяют и отключают участие. Согласие действует на текущее подключение. Мод читает только список уже добавленных друзей через API Essential, исключает себя и участников текущего мира, получает публичный профиль и скин через Minecraft. Сервер получает только один выбранный ник и случайный идентификатор запроса; UUID друга, список друзей и скин остаются на клиенте. Ник и скин появляются вместе или используется вымышленная личность при ошибке/тайм-ауте. TAB, сообщения и сущность остаются приватной игровой иллюзией, не настоящим входом аккаунта. Essential не является обязательной зависимостью. Проверка с авторизованным аккаунтом требует локального запуска обоих игроков.

## Установка готового комплекта
В успешном запуске **Unwritten Minecraft build** артефакт `the-unwritten-coop-pack` содержит импортируемый `.mrpack` для Modrinth App / Prism Launcher. Версии Minecraft, NeoForge, Alex's Caves Continued, CodxLib и Essential зафиксированы. Свой JAR включён только после успешной серверной проверки; внешние моды скачивает лаунчер. Голосовой чат не включён по умолчанию. Оба игрока импортируют одинаковый комплект и создают новый мир.

## Темп хоррора
Первый атмосферный сигнал нового игрока доступен сразу при двух или более участниках выживания, либо через 10 секунд в одиночку. Первое совместное событие запускается при первой доступной секунде рядом с напарником (до 24 блоков). При числе участников, отличном от двух, накопление напряжения и отсчёт основного кулдауна ускорены вдвое; интервалы проверки микрофона и атмосферных воспоминаний тоже ускорены. Освещённая знакомая зона больше не блокирует случайные события, но снижает их вероятность и ограничивает накопление напряжения. Сюжетные условия, согласие на микрофон, дистанция и защита от наложения событий сохранены. Сохранённое состояние не сбрасывается при входе.

## Дополнительные события
Расширенный набор включает фантомные пластинки, сердцебиение, ошибки и надписи, временные эффекты, иллюзии повреждённого мира, награду/предупреждение за карму. `/unwritten status` показывает собственное напряжение и карму. Администратор в выживании может отдельно проверить новые события через `/unwritten reference <название>` (при отсутствии активной сцены). Это адаптации, не полный перенос; см. REFERENCE_PORT.md.
