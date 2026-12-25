package net.uniz.barhide;

/**
 * Тексты интерфейса на трёх языках (AZ по умолчанию, затем RU, EN) — утверждены с рецензентом
 * 2026-12-25. Отдельно от Android-ресурсов (strings.xml): переключатель языка в приложении
 * никак не связан с системной локалью магнитолы (которая должна оставаться английской/китайской
 * для корректной работы самой прошивки — см. обсуждение в этом же коммите).
 */
final class UiStrings {

    static final int AZ = 0;
    static final int RU = 1;
    static final int EN = 2;

    static final String[] LANG_CODE = {"AZ", "RU", "EN"};

    static final String[] OVERLAY_STATUS = {
            "Digər proqramların üzərində göstərmə (Display over other apps)",
            "Оверлей — показ поверх других приложений (Display over other apps)",
            "Overlay — display over other apps",
    };

    static final String[] USAGE_STATUS = {
            "İstifadə statistikasına giriş (Usage access)",
            "Доступ к статистике использования (Usage access)",
            "Usage access",
    };

    static final String[] OVERLAY_BUTTON = {
            "\"Display over other apps\" parametrlərini aç",
            "Открыть настройки «Display over other apps»",
            "Open settings for \"Display over other apps\"",
    };

    static final String[] USAGE_BUTTON = {
            "\"Usage access\" parametrlərini aç",
            "Открыть настройки «Usage access»",
            "Open settings for \"Usage access\"",
    };

    static final String[] RESTART_BUTTON = {
            "Xidməti yenidən başlat",
            "Перезапустить сервис",
            "Restart service",
    };

    /** Объединённая подсказка (утверждена рецензентом 2026-12-25, включая правку keçid düyməsini). */
    static final String[] HINT = {
            "Sətrin qarşısında \"-\" varsa, eyni adlı düyməyə basın, keçid düyməsini aktiv edin"
                    + " və geri qayıdın. Bütün sətirlərin qarşısında \"+\" olanda,"
                    + " \"Xidməti yenidən başlat\" düyməsinə basın.",
            "Если напротив строки «−» — нажмите кнопку с таким же названием, включите"
                    + " переключатель и вернитесь назад. Когда напротив всех строк будут «+»,"
                    + " нажмите «Перезапустить сервис».",
            "If you see \"-\" next to a line, tap the button with the same name, turn on the"
                    + " toggle, and go back. Once every line shows \"+\", tap \"Restart service\".",
    };

    private UiStrings() {
    }
}
