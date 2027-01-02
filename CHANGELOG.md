# История изменений / Changelog

## 3.2.0 — Сезоны и праздники / Seasonal themes

- Восемь тем с пиксельными пейзажами. По умолчанию сервер выбирает сезон или праздник по своей дате.
- Только OP в игре может изменить общий режим в меню «Оформление». Выбор хранится в `plugins/Volna/audio/.theme`. Панель получает обновление при следующем запросе состояния.
- В эфире появились радиоволны, ноты и декоративный эквалайзер, в личном плеере — вращающаяся пластинка. Игрок может отключить анимации у себя.
- Обновление с 3.1.0 — остановите сервер, замените JAR и запустите сервер. Сохраните папку Volna и обновите открытую страницу.

Eight seasonal and holiday themes follow the server calendar. Online operators can override the shared theme. Playback animations follow play and pause, with a per-browser toggle. Stop the server, replace the previous JAR, keep the data folder, restart and reload the page.

## 3.1.0 — Передача песен и заявки игроков

[Скачать / Download Volna 3.1.0](https://github.com/dapot22/Volna/raw/refs/heads/main/dist/Volna-3.1.0.jar)

- В «Моей волне» нажмите «Передать песню другу» и укажите ник. Получатель увидит уведомление в Minecraft и заявку в разделе «Песни от друзей». Отправка офлайн доступна игрокам с существующей библиотекой.
- Заявка действует семь дней и сохраняется после перезапуска. При принятии создаётся независимая копия в пределах квоты друга. При отказе место не расходуется. Если удалить оригинал до принятия, заявка исчезнет.
- Операторы получили отдельную вкладку «Заявки игроков» с разделами «Заявки в общий эфир» и «Все личные записи». Передача другу не публикует песню в общем эфире.

### Song sharing and player submissions

- In My Wave, select «Передать песню другу» and enter the recipient's name. They receive an in-game notification and a request under «Песни от друзей». Offline delivery works for existing libraries.
- Requests survive restarts and expire after seven days. Acceptance creates an independent copy against the recipient's quota. Declining uses no space. Removing the original before acceptance cancels the request.
- Operators now have a dedicated «Заявки игроков» tab with separate views for shared station submissions and all personal tracks. Sharing with a friend does not publish a song.

## 3.0.0 — Моя волна

[Скачать / Download Volna 3.0.0](https://github.com/dapot22/Volna/raw/refs/heads/main/dist/Volna-3.0.0.jar)

- Игроки могут загружать MP3, WAV и OGG Vorbis без одобрения оператора. Плагин преобразует записи в WAV и хранит музыку, плейлисты и позицию воспроизведения отдельно для каждого UUID в `plugins/Volna/players/`.
- Карманное радио переключается между общим и личным эфиром по Shift + ПКМ. В личном режиме клавиша смены рук с приёмником в основной руке переключает песню. На сайте доступны пауза, перемотка, громкость, повтор и случайный порядок.
- Кнопка «Предложить в общую волну» отправляет запись оператору. После прослушивания оператор может отклонить заявку или добавить копию в общую медиатеку. Стационарные радиоприёмники продолжают передавать общий эфир.
- По умолчанию игроку доступны 500 МиБ готовых WAV. Один исходный файл ограничен 30 МиБ и 15 минутами. Лимиты настраиваются в `config.yml`.

### My Wave

- Players can upload MP3, WAV and Ogg Vorbis recordings without operator approval. Volna converts them to WAV and stores each player's library, playlists and playback position under their own UUID in `plugins/Volna/players/`.
- Sneak and right-click to switch between personal and shared radio. Use the swap-hands key with the receiver in your main hand to skip a personal track. The site supports pause, seeking, volume, repeat and shuffle.
- Players can submit songs for the shared library. Operators can preview, reject or approve submissions. Approval copies the track into the shared library. Stationary radios continue to play the shared station.
- Defaults are 500 MiB of converted WAV files per player, 30 MiB per upload and 15 minutes per track. Adjust them in `config.yml`.
