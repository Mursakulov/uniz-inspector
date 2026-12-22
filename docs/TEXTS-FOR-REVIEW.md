# UNI-Z DVR Export — все тексты для рецензии (AZ / RU / EN)

Приложение-проводник по видеорегистратору магнитолы (DVR/видеорегистратор Changan Uni-Z):
просмотр, скачивание и отправка роликов/фото на телефон. Работает на самой магнитоле. Основной
язык — азербайджанский, как в Phone Drop.

**22.12.2026 — первый проход.** **23.12.2026 — первая правка рецензента получена и применена**
(RU/EN — полная редакторская проверка; AZ — категории регистратора и кнопка сохранения/отправки).
Остальные AZ-строки (экраны плеера, фото, выбора папки, отправки на телефон, страница в браузере
телефона) пока остаются черновыми, без проверки носителем — ждут следующего прохода.

## Важный контекст: категории видеорегистратора (решено 23.12.2026)

Встроенный видеорегистратор Changan Uni-Z имеет три основные категории: `循环视频`
(циклические/обычные записи, перезаписываются при заполнении карты), `紧急视频` (экстренные —
защищены от перезаписи при ударе/SOS, не обязательно только ДТП) и `图片` (фото). Отсюда:
"Protected videos" лучше "Crash videos" (не только про аварии), "Regular videos" лучше "Normal
videos" (не создаёт противопоставления нормального/ненормального), "All files" лучше "All at
once" (речь о файлах, а не об одновременном выполнении действий).

## Кнопка сохранения/отправки (решено 23.12.2026)

Это два АЛЬТЕРНАТИВНЫХ действия (выбор одного из двух), а не одно совмещённое — поэтому
`Saxla və göndər` не подходит (читается как "сохранить И отправить" одновременно). AZ-термин для
Save уточнён: короткое `Saxla` разработчику не понравилось, в азербайджанских интерфейсах для
Save принято `Yadda saxla` (так в DrawDB, LocalSend, IT-словарях) — используем его. Без пробелов
вокруг косой черты.

---

## 1. Главный экран

| | AZ | RU | EN |
|---|---|---|---|
| Кнопка-категория | Adi videolar | Обычные видео | Regular videos |
| Кнопка-категория | Qorunan videolar (zərbə/SOS) | Защищённые видео (удар/SOS) | Protected videos (impact/SOS) |
| Кнопка-категория | Foto | Фото | Photos |
| Кнопка-категория | Hamısı birdən \*(см. открытый вопрос ниже)\* | Все файлы | All files |
| Категория, запасной вариант | N növü | Тип N | Type N |
| Заглушка до выбора категории | Fayl siyahısını almaq üçün solda kateqoriya seçin. | Выберите категорию слева, чтобы получить список файлов. | Select a category on the left to view the file list. |
| Статус во время загрузки списка | Fayl siyahısı yüklənir, gözləyin... | Загружается список файлов, подождите... | Loading file list, please wait... |
| Статус со счётчиком | Tapılan fayllar: N | Найдено файлов: N | Files found: N |
| …сервер подтверждает | (server təsdiqləyir: cəmi M ✓) | (сервер подтверждает: всего M ✓) | (server confirms M files in total ✓) |
| …сервер сообщает другое количество | ⚠ server başqa say göstərir: M | ⚠ сервер сообщает другое количество: M | ⚠ server reports a different count: M |
| Префикс ошибок | Xətalar: | Ошибки: | Errors: |
| Заголовок-разделитель, дата неизвестна | Tarix naməlum | Дата неизвестна | Date unknown |
| Единицы размера файла | B / KB / MB / GB | Б / КБ / МБ / ГБ | B / KB / MB / GB |
| Подпись под миниатюрой | kanal N | канал N | channel N |
| Счётчик выбора (контекстная полоса) | Seçilib: N | Выбрано: N | Selected: N |
| Кнопка/заголовок диалога | Yadda saxla/göndər | Сохранить/отправить | Save/Send |
| Пункт диалога | \uD83D\uDCC1 Qovluq seç | \uD83D\uDCC1 Выбрать папку | \uD83D\uDCC1 Choose folder |
| Пункт диалога | \uD83D\uDCF1 Telefona göndər | \uD83D\uDCF1 Отправить на телефон | \uD83D\uDCF1 Send to phone |
| Кнопка диалога | Ləğv et | Отмена | Cancel |
| Статус при сохранении | N fayl saxlanılır... | Сохранение N файлов... | Saving N files... |
| Статус при сохранении, по одному | Saxlanılır N/M: ADI | Сохранение N из M: ИМЯ | Saving N of M: NAME |
| Статус, сохранение завершено | Hazır: QOVLUQ qovluğuna N/M fayl saxlanıldı | Готово: N из M файлов сохранено в папку «ПАПКА» | Done: N of M files saved to folder "FOLDER" |
| Статус при подготовке к отправке | Göndərməyə hazırlıq: 0/N | Подготовка к отправке: 0 из N | Preparing to send: 0 of N |
| Статус при подготовке, по одному | Göndərməyə hazırlıq N/M: ADI | Подготовка к отправке N из M: ИМЯ | Preparing to send N of M: NAME |
| Статус, подготовка не удалась | Faylları göndərməyə hazırlamaq mümkün olmadı. | Не удалось подготовить файлы для отправки. | Could not prepare the files for sending. |
| Статус, подготовка завершена | Hazır: N/M fayl hazırlandı. | Готово: N из M файлов подготовлено. | Done: N of M files prepared. |

**Открытый вопрос (не решён рецензентом, передать на следующий проход):** AZ `Hamısı birdən`
дословно значит «всё разом/одновременно» — та же проблема, которую рецензент указал для EN
`All at once` → `All files`. По той же логике, вероятно, стоит заменить на `Bütün fayllar`
(дословно «все файлы», параллельно RU/EN), но это моя (не рецензента) догадка — не менял сам,
нужно подтверждение.

## 2. Плеер видео

| | AZ \*(черновик, без проверки)\* | RU | EN |
|---|---|---|---|
| Кнопка | Bağla | Закрыть | Close |
| Сообщение | Fayl üçün keçid yoxdur | Нет ссылки на файл | No link to the file |
| Сообщение об ошибке воспроизведения | Videonu oxutmaq mümkün olmadı (what=…, extra=…) | Не удалось воспроизвести видео (what=…, extra=…) | Could not play the video (what=…, extra=…) |

## 3. Просмотр фото

| | AZ \*(черновик, без проверки)\* | RU | EN |
|---|---|---|---|
| Кнопка | Bağla | Закрыть | Close |
| Сообщение | Fayl üçün keçid yoxdur | Нет ссылки на файл | No link to the file |
| Сообщение | Fotonu açmaq mümkün olmadı | Не удалось открыть фото | Could not open the photo |
| Сообщение об ошибке (техническая, с именем класса исключения) | Xəta: … | Ошибка: … | Error: … |

## 4. Выбор папки сохранения

| | AZ \*(черновик, без проверки)\* | RU | EN |
|---|---|---|---|
| Заголовок | Hara saxlansın? | Куда сохранить? | Where to save? |
| Кнопка | Buraya saxla | Сохранить сюда | Save here |
| Сообщение | Qovluq yaradıla bilmədi | Не удалось создать папку | Could not create the folder |
| Кнопка | Ləğv et | Отмена | Cancel |
| Подпись | Daxili yaddaşı və ya fleş kartı seçin | Выберите внутреннюю память или флешку | Choose internal storage or a flash drive |
| Пункт списка | \uD83D\uDCF1 Daxili yaddaş: PATH | \uD83D\uDCF1 Внутр. память: PATH | \uD83D\uDCF1 Internal storage: PATH |
| Пункт списка | \uD83D\uDD0C Xarici yaddaş: PATH | \uD83D\uDD0C Флешка: PATH | \uD83D\uDD0C Flash drive: PATH |
| Пункт списка (переход в родительскую папку) | \u2B06\uFE0F .. (geriyə) | \u2B06\uFE0F .. (назад) | \u2B06\uFE0F .. (back) |

## 5. Экран «Отправить на телефон» (на магнитоле)

| | AZ \*(черновик, без проверки)\* | RU | EN |
|---|---|---|---|
| Заголовок | Telefona göndər | Отправить на телефон | Send to phone |
| Кнопка | Hazır | Готово | Done |
| Статус, нечего отправлять | Göndəriləcək fayl yoxdur. | Нет файлов для отправки. | No files to send. |
| Статус, сервер не запустился | Server işə salına bilmədi: … | Не удалось запустить сервер: … | Could not start the server: … |
| Счётчик, всё отправлено | Göndərildi və maqnitoladan silindi: N/M. Bu pəncərəni bağlaya bilərsiniz. | Отправлено и удалено с магнитолы: N из M. Можно закрыть это окно. | Sent and deleted from the head unit: N of M. You can close this screen. |
| Счётчик, в процессе | Göndərildi: N/M (hər fayl göndərildikdən dərhal sonra maqnitoladan silinir). | Отправлено: N из M (каждый файл удаляется с магнитолы сразу после отправки). | Sent: N of M (each file is deleted from the head unit immediately after it is sent). |
| Подсказка, нет Wi-Fi \*(дословно как в Phone Drop, уже одобрено рецензентом там)\* | Wi-Fi yoxdur. Maqnitolanı telefonun hotspotuna qoşun və bir neçə saniyə gözləyin. | Нет Wi-Fi. Подключите магнитолу к точке доступа телефона и подождите несколько секунд. | No Wi-Fi. Connect the head unit to the phone's hotspot and wait a few seconds. |
| Подсказка, готово к сканированию | Telefonunuzun kamerasını QR-koda yönəldin — fayl siyahısı açılacaq. | Наведите камеру телефона на QR-код — откроется список файлов. | Point your phone's camera at the QR code — the file list will open. |

## 6. Страница в браузере телефона (после сканирования QR)

| | AZ \*(черновик, без проверки)\* | RU | EN |
|---|---|---|---|
| Заголовок страницы | UNI-Z DVR Export *(название приложения, не переводится)* | UNI-Z DVR Export | UNI-Z DVR Export |
| Пусто | Fayl yoxdur. | Файлов нет. | No files. |
| Страница «нет доступа» (открыли адрес без ключа) | Maqnitolanın ekranındakı QR-kodu skan edin və ya tam ünvanı ?k=... parametri ilə birlikdə daxil edin. | Отсканируйте QR-код на экране магнитолы или введите полный адрес вместе с параметром ?k=... | Scan the QR code on the head unit screen or enter the full URL including ?k=... |

---

Пасхалка в "О программе" (About.java) — личная шутка Ceyhun для того, кто будет копаться в коде,
не пользовательская строка интерфейса, не переводится: "Ты нашёл пасхалку. А теперь найди
совесть и перестань продавать бесплатное через личку."
