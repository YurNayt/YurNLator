# Примеры для проверки правил

Каждая запись в `rule_cases.json` содержит источник, строку с совпадением и
строку без совпадения с конкретным правилом. Отрицательный пример может
совпадать с другим правилом. Идентификаторы, адреса, пути и имена заменены,
длинные сообщения сокращены. Для части примеров воспроизведён формат
диагностики из исходников, включая подстановку аргументов и уровня.

- Загрузка DLL, исключения, границы стека и завершение процессов основаны на локальных журналах Wine. Другие примеры загрузки взяты из [Debian](https://lists.debian.org/debian-user/2018/03/msg01018.html) и [Ask Ubuntu](https://askubuntu.com/questions/852407/wine-visual-c-redistributable-for-visual-studio-2015).
- Wine — [XAudio2](https://github.com/wine-mirror/wine/blob/master/dlls/xaudio2_7/xaudio_dll.c), [MMDevAPI](https://forum.winehq.org/viewtopic.php?t=19076), [шрифты](https://www.winehq.org/pipermail/wine-bugs/2006-April/028835.html), [Wine Mono](https://github.com/termux-user-repository/tur/issues/1309).
- Box64 — [SIGILL](https://github.com/ptitSeb/box64/issues/504) и [SIGSEGV](https://github.com/ptitSeb/box64/issues/3453). Android — [lowmemorykiller](https://forum.fairphone.com/t/fp5-android-15-killing-background-apps-more-aggressively/124216?page=4).
- DXVK — [расширение](https://github.com/doitsujin/dxvk/issues/403), [swapchain](https://github.com/doitsujin/dxvk/issues/4885), [уровень возможностей](https://github.com/doitsujin/dxvk/blob/master/src/d3d11/d3d11_main.cpp), [память](https://github.com/doitsujin/dxvk/issues/5744), [потеря устройства](https://github.com/doitsujin/dxvk/issues/3215), [создание устройства](https://github.com/doitsujin/dxvk/issues/5094). Предупреждения об OpenVR и кэше взяты из локальных журналов DXVK.
- VKD3D-Proton — [ошибка создания устройства](https://github.com/HansKristian-Work/vkd3d-proton/issues/3518) и [выбор профиля игры](https://github.com/HansKristian-Work/vkd3d-proton/issues/3110).

## Лестница YDC

В ladder/ находятся сокращённые обезличенные фрагменты запусков RDR2
в YurNLator. Пути сокращены. dll.txt и adapter.txt взяты из двух
запусков 11 декабря 2026 года на dev.529, mixed.txt — из запуска
20 декабря на dev.676. Сохранены метки времени, каналы, коды завершения
и сообщения драйверов. Примеры тайм-аута и потери GPU в тестах
воспроизводят формат GpuWatchdog.java и не свидетельствуют о сбое в этих запусках.
