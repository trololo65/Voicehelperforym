# Voice helper for YM

Android-приложение с **офлайн-распознаванием речи** на [tinyasr](https://github.com/dkaraush/tinyasr) и опциональным потоковым шумоподавлением DPDFNet. Фоновый сервис слушает команды и управляет музыкой/громкостью.

## Требования

- Android Studio Ladybug+ (или JDK 11+, Android SDK API 36).
- Android **7.0** (API 24) и выше.
- Для сборки нативной части: **Rust** (`rustup`) и **Android NDK 27**.
- Устройство **arm64-v8a** или эмулятор **x86_64**.

## Сборка

```bash
# один раз: Rust + Android targets
curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh
rustup target add aarch64-linux-android x86_64-linux-android

./gradlew assembleDebug
```

Gradle сам вызывает `scripts/build-tinyasr.sh` и собирает `libtinyvoice.so`.

Готовый APK: `app/build/outputs/apk/debug/app-debug.apk`. Модели распознавания в APK не входят.

## Первый запуск

1. Выдайте разрешения на микрофон и уведомления.
2. Выберите язык: русский или English. Язык задаёт интерфейс и сессию tinyasr (`ru` / `en`).
3. Дождитесь загрузки:
   - `en-ru-uk.tzf.gz` и `silero_vad.onnx.gz` (tinyasr / Hugging Face `TelegramMessenger/TinyASR`)
   - модель DPDFNet, если нейрошумодав включён
4. Нажмите **Запустить сервис**.

Смена языка позже не качает распознаватель заново: пересоздаётся только ASR-сессия.

## Использование

- Триггерное слово можно требовать или отключить.
- Команды громкости и музыки работают на русском и английском.
- **Стоп / pause** ставит музыку на паузу. Остановка сервиса: «останови сервис» / «stop service», кнопка Stop в уведомлении или в приложении.
- Настройки микрофона: дальность, DPDFNet, системные эффекты, источник записи. Изменения перезапускают пайплайн без ручного stop/start.

## Батарея

- tinyasr session: `beam=1`, `low_cpu=0`, 2 потока инференса.
- Внутри tinyasr уже есть Silero VAD.
- DPDFNet обрабатывает весь вход непрерывно до VAD/tinyasr, без RMS-гейта.
- AEC включается отдельно от системного NS. Громкость музыки по голосу не снижается.
- Источник по умолчанию `VOICE_COMMUNICATION`. Полный режим звонка и speakerphone не включаются: они часто приглушают музыку.
- Буфер записи кратен 40 ms.
- Wake lock не используется.

## Лицензии

- tinyasr: **GPL-3.0-or-later**. Встраивание в APK требует распространения исходников приложения на условиях GPL.
- DPDFNet / модели Ceva: Apache-2.0.
- ONNX Runtime: MIT.

Подробности: [NOTICE](NOTICE).
