# Ключ подписи — AOSP `platform` test-key

Намеренно НЕ секрет и намеренно лежит в репозитории (не в `.gitignore`, не в GitHub Secrets).

## Что это и почему именно этот

Все проверенные заводские APK на этой магнитоле (Changan Uni-Z) — `com.chinatsp.dvrcamera`,
`com.android.systemui`, `com.chinatsp.launcher`, `com.chinatsp.filemanager`,
`com.chinatsp.dashboard`, `com.chinatsp.settings`, `com.chinatsp.drivercenter`,
`com.chinatsp.customscene`, `com.chinatsp.automate`, `com.oushang.weather`,
`com.changan.oushangCos1`, `com.oushang.uploadservice`, `com.chinatsp.media.scan`,
`cn.loopon.app.navi/server/travel` (16 из 16 проверенных, 2026-12-22) — подписаны ОДНИМ и тем
же сертификатом:

```
SHA-256: C8:A2:E9:BC:CF:59:7C:2F:B6:DC:66:BE:E2:93:FC:13:F2:FC:47:EC:77:BC:6B:2B:0D:52:C1:1F:51:19:2A:B8
```

Это не секретный ключ и не ключ конкретно Changan — это один из 4 стандартных **публичных
тестовых ключей AOSP** (`testkey`/`platform`/`shared`/`media`), которые лежат открыто в исходниках
Android (`build/target/product/security/`) и предназначены НЕ для публичных релизов, а Changan
(как и многие другие китайские производители) просто не заменил их на свои перед прошивкой — так
бывает часто. Сверка отпечатков всех 4 ключей показала точное совпадение именно с **`platform`**
("test key for packages that are part of the core platform").

Файл `aosp-platform-testkey.p12` — конвертация официальных `platform.x509.pem` + `platform.pk8`
из `https://android.googlesource.com/platform/build/+/master/target/product/security/` в один
PKCS12-контейнер для Gradle. Пароль хранилища и ключа: `uniz-aosp-platform-testkey` (не секрет,
можно смело коммитить — оба файла-исходника публичны в AOSP, кто угодно может собрать то же самое
заново).

## Зачем подписывать этим ключом наши приложения

Приложения, подписанные ТЕМ ЖЕ сертификатом, что и системные APK, при определённых условиях
получают доступ к `signature`-уровневым permission'ам и могут участвовать в `sharedUserId`
с системными пакетами (сам факт одинаковой подписи — это НЕ root и не обход SELinux, но это
дополнительная легитимность на уровне Package Manager, которая раньше обсуждалась как гипотеза
"подписать тем же ключом, что и заводские" в разделе L `docs/CAR-FINDINGS.md`).

## Стандарт с 2026-12-22

Начиная со сборки dvrexport b (после коммита с этим файлом) — **все** наши будущие приложения
под эту магнитолу подписываются этим ключом вместо случайного debug-ключа Gradle. Применено в
`dvrexport/build.gradle` (`signingConfigs.platform`, подключён в `buildTypes.debug`). Для новых
модулей (`dvrtest`, будущие) — скопировать тот же блок `signingConfigs`/`buildTypes` из
`dvrexport/build.gradle`, путь к файлу: `../keystore/aosp-platform-testkey.p12` (относительно
папки модуля).
