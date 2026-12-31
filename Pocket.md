# Волна 2.0.1 • Карманное радио

[Моя волна и личные плейлисты](Personal.md) · Shift + ПКМ переключает волну, F в личном режиме переключает трек.

Остановите сервер и сохраните резервную копию plugins/Volna. Замените старый JAR Волны, оставьте один экземпляр. Сохраните рабочие bind, port, public-url и frequency в config.yml. Требуются Java 25, Purpur 26.3, PacketEvents, Simple Voice Radio 0.0.9, Plasmo Voice (сборка проверена компилятором с 2.2.2 Paper). На клиенте нужен мод Plasmo Voice. Полностью перезапустите сервер.

## Крафт карманного радио

OP может ввести /volna pocket или /volna pocket Ник. Игроки могут создать приёмник на верстаке.

![Рецепт карманного радио на верстаке Minecraft](docs/pocket-radio-craft.png)

    . . Г
    Ж К Ж
    . Р .

Г — громоотвод, Ж — железный слиток, К — компас, Р — красная пыль. Точка означает пустое место.

## Как пользоваться

Иконка — компас восстановления. Приёмник включён при создании. ПКМ в руке выключает или включает конкретный предмет. Слушатель получает один поток при наличии хотя бы одного включённого приёмника в основном инвентаре, на панели или во второй руке. Предмет в сундуке или внутри шалкера не работает. Во время смерти и в режиме наблюдателя звук отключён. В настройках Plasmo Voice ищите отдельную линию карманного радио.

Приёмник передаёт только музыку, которую запускает Волна. Частота берётся из настроек станции. Нет передачи микрофона и ретрансляции других раций. Стационарные радиоблоки работают независимо, поэтому рядом с ними при одновременном прослушивании может быть слышно эхо. Выключите один из приёмников.

Проверка в игре — запустите трек через /volna, отойдите от стационарных блоков и передайте включённый предмет другому игроку. Звук должен перейти новому владельцу. При ошибке проверьте /volna status, журнал сервера и подключение Plasmo Voice.

## English

See [My Wave](Personal.md) for private playback. Sneak and right-click to switch stations. Use the swap-hands key to skip a personal track.

Replace the existing Volna JAR while the server is stopped. Keep the existing config. Uses the original Volna 2.0.0 site and station. Requires Plasmo Voice on the server and client. Built against Plasmo Voice Paper 2.2.2. Operators can use /volna pocket [player]. Right-click to toggle the item. The owner hears Volna music in inventory or offhand. No microphone relay. The original stationary receivers remain independent.

Build with build.ps1 on Java 25. For the mocked transport test, compile PocketTest.java with the plugin and lib/* on the classpath and run volna.PocketTest with assertions enabled and a 48 kHz mono PCM16 WAV of at least two seconds.
