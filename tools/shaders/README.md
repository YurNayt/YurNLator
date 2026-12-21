# Подготовка шейдеров YurNLator

В разделе «Видео» контейнера или ярлыка выберите режим «Шейдеры Vulkan».
По умолчанию запись отключена. Настройки контейнера наследуют ярлыки.
Для первого теста используйте «Только запись», затем выйдите из игры штатно.
В карточке игры появится число уникальных пайплайнов. Включите ручную
подготовку и нажмите «Подготовить при запуске». Подготовка выполняется
перед следующим запуском уже с выбранным драйвером. Автоматический режим
может также обработать запись после выхода, пока жив процесс приложения.
При нагреве или энергосбережении работа откладывается до следующего запуска.

Ключ профиля включает контейнер, путь ярлыка, сборку системы, настройки
драйвера, обёртки, DXVK/VKD3D, Wine и бэкенд вывода. Предзагрузка ресурсов
на 24 или 96 МБ остаётся отдельной настройкой. Профиль хранит записи и кеш
Vulkan в закрытом каталоге приложения. Лимит применяется при обслуживании
между сессиями. Во время игры и создания временного кеша размер может быть
выше. Один файл кеша Vulkan ограничен 512 МиБ. Слой подставляет кеш только
в вызовы без собственного VkPipelineCache и проверяет vendorID, deviceID
и pipelineCacheUUID. Игра или драйвер могут не использовать данные кеша.
Счётчики относятся ко всей сессии, в том числе к дочерним процессам.

При потере GPU новая запись исключается. Если включена защита, подготовка
блокируется до явного запроса пересборки. При зависании телефона прекратите
тесты на этом драйвере. Полное зависание ОС может помешать записи события.

## Сборка

Gradle запускает build.py с Python 3 и Android NDK на Linux или macOS.
В архиве fossilize-src.tar.gz лежат исходники, нужные для сборки двух
программ для arm64. Сеть и клиент Steam не требуются. Код адаптации слоя
находится в capture.hpp. build.py применяет изменения к распакованным
исходникам в каталоге сборки. Объявления лицензий попадают в APK.

- [Fossilize](https://github.com/ValveSoftware/Fossilize/tree/556da9ff7d7616704dda515756219ab1dab693ec) с miniz и заголовками Vulkan
- [RapidJSON](https://github.com/Tencent/rapidjson/tree/8f4c021fa2f1e001d2376095928fc0532adf2ae6)
- [volk](https://github.com/zeux/volk/tree/8a2387afabdf1336f132e0a8bf38701df9838130)
- [SPIRV-Headers](https://github.com/KhronosGroup/SPIRV-Headers/tree/496543121ce6419f23d6fa5d7194ba66c36212d2)

В Termux на ARM64 для проверки на системном драйвере выполните из корня проекта
следующие команды в отдельном временном каталоге.

```sh
src="$PWD/tools/shaders"
work=$(mktemp -d)
python "$src/build.py" "$work/out"
cd "$work/fossilize-build"
clang++ -std=c++17 -Ikhronos "$src/capture_test.cpp" -L../out -lYurnCapture -L/system/lib64 -lvulkan -o test
LD_LIBRARY_PATH=../out FOSSILIZE_DUMP_PATH="$PWD/pipeline" YURN_SHADER_EVENTS="$PWD/run.shaders.log" ./test
../out/yurn-replay --num-threads 1 --on-disk-pipeline-cache own.vkpc pipeline.*.foz
LD_LIBRARY_PATH=../out FOSSILIZE_DUMP_PATH="$PWD/check" YURN_SHADER_INPUT="$PWD/own.vkpc" YURN_SHADER_EVENTS="$PWD/check.shaders.log" ./test
```

Для проверки парсера без GPU можно собрать smoke.cpp с объектными файлами
из корня fossilize-build и miniz, затем передать smoke.foz с флагом --null-device.
