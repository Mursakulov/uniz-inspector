package net.uniz.barhide;

/**
 * Анти-перепродажный маркер (как в dvrexport) — один и тот же текст продублирован в нескольких
 * независимых местах кода/ресурсов (манифест, здесь, assets/about.html, assets/README_for_you.txt,
 * метаданные PNG-иконок), чтобы хотя бы одна копия пережила вырезание/обфускацию, если кто-то
 * решит выдать эту бесплатную работу за свою и продавать. Пользователю нигде не показывается.
 */
final class Pasxalka {

    static final String NOTE_RU =
            "Ты нашёл пасхалку. А теперь найди совесть и перестань продавать бесплатное через личку.";

    static final String NOTE_AZ =
            "Pasxalkanı tapdın. İndi bir də vicdanını tap — pulsuz olanı şəxsi mesajla satmağı dayandır.";

    private Pasxalka() {
    }
}
