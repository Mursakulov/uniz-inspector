package net.uniz.dvrexport;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * UNI-Z DVR Export — проводник по роликам/фото видеорегистратора.
 *
 * Дизайн (по пожеланиям Ceyhun, 2026-12-22/23, см. docs/DVREXPORT-SPEC.md): вёрстка реагирует
 * на поворот экрана (колонка категорий слева ~27% ширины + плитка круглых миниатюр справа —
 * пропорции одинаковые что в портретной, что в альбомной; жёсткой фиксации ориентации нет).
 * Тап по миниатюре — воспроизведение. Долгий тап включает режим множественного выбора: на всех
 * миниатюрах появляется точка-индикатор, кнопка "Сохранить выбранное" показывается только
 * пока есть выбранные файлы — никаких чекбоксов/иконок, постоянно видимых на экране.
 *
 * Про "Сохранить": системные интенты (SAF-пикер, шаринг) на этой магнитоле бросают на домашний
 * экран (подтверждено на проекте PhoneDrop). Поэтому вместо системного пикера — свой
 * FolderPickerActivity, выбор папки происходит в момент нажатия "Сохранить" (не заранее).
 */
public class MainActivity extends Activity {
    private static final int REQ_WRITE = 1;
    private static final int REQ_FOLDER_BATCH = 3;

    // Место 3 — строка-константа рядом с остальным кодом (не видна пользователю).
    private static final String PASXALKA_RU = About.NOTE_RU;
    private static final String PASXALKA_AZ = About.NOTE_AZ;

    // DVR пишет createTime в списке файлов как честный UTC-эпох (подтверждено декомпиляцией —
    // см. docs/CAR-FINDINGS.md: "в списке время по UTC, в имени файла местное (+4ч)"), поэтому
    // накладываемое на превьюшку время и заголовки дат форматируем ЯВНО в часовом поясе Баку,
    // а не полагаемся на системный часовой пояс устройства (на магнитоле он может быть выставлен
    // неверно — это как раз и объясняло то расхождение в 4 часа у заводского приложения).
    private static final java.util.TimeZone LOCAL_TZ = java.util.TimeZone.getTimeZone("Asia/Baku");
    private static final java.text.SimpleDateFormat TIME_FMT =
            new java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    // Названия месяцев раньше были жёстко на русском (new Locale("ru")) независимо от выбранного
    // в приложении языка (см. T.java) — Ceyhun заметил это на скриншоте (заголовок даты "22
    // декабря" не переключался вместе с остальным интерфейсом). Чтобы не зависеть от того, есть
    // ли у конкретного устройства полные данные ICU для азербайджанской локали (на магнитоле
    // этого можно не гарантировать), даты в заголовках теперь всегда чисто цифрами — одинаково
    // для всех трёх языков, без привязки к локали.
    private static final java.text.SimpleDateFormat DATE_HEADER_FMT =
            new java.text.SimpleDateFormat("dd.MM.yyyy", Locale.US);
    private static final java.text.SimpleDateFormat DAY_KEY_FMT =
            new java.text.SimpleDateFormat("yyyyMMdd", Locale.US);
    static {
        TIME_FMT.setTimeZone(LOCAL_TZ);
        DATE_HEADER_FMT.setTimeZone(LOCAL_TZ);
        DAY_KEY_FMT.setTimeZone(LOCAL_TZ);
    }

    private LinearLayout contentColumn;
    private ScrollView scroll;
    private TextView status;
    private TextView serverBanner;
    private TextView topInsetDebug;
    private LinearLayout selectionBar;
    private TextView selectionCountText;
    private boolean selectionMode = false;
    private int[] currentDirTypes;
    private List<DvrClient.FileInfo> lastFiles;
    private String lastErrors = "";
    private int lastTotalReported = 0;
    private final Set<DvrClient.FileInfo> selected = new HashSet<>();
    private final Map<DvrClient.FileInfo, SelectionDotView> dotByFile = new HashMap<>();
    private final Map<DvrClient.FileInfo, TextView> flashByFile = new HashMap<>();
    private ExecutorService thumbPool = Executors.newFixedThreadPool(2);
    private int columnCount = 4;

    /**
     * Кэш уже декодированных миниатюр по thumbnailPath (п.7 бэклога, 24.12.2026). Без кэша КАЖДАЯ
     * перестройка экрана (смена языка, смена категории на тот же набор файлов) заново качала по
     * сети и декодировала превью для ВСЕХ видимых файлов — Ceyhun заметил тормоза/рывки даже на
     * быстром телефоне, не только на слабом железе магнитолы, а это явный признак, что дело не в
     * CPU-стоимости перестройки вью, а в повторных сетевых запросах к регистратору. Теперь
     * loadThumbnail() сначала проверяет кэш — если миниатюра уже когда-то загружалась, ставится
     * мгновенно, без похода в сеть.
     */
    private final Map<String, Bitmap> thumbCache = new ConcurrentHashMap<>();

    // Размер плитки превью — ориентир, собранный 23.12 по фото заводского родного приложения
    // (сайдбар ~20% ширины экрана, 5 колонок) и по реальному кадру регистратора (ffprobe:
    // 2560x1920, ровно 4:3): на экране магнитолы 1920x1080dp при этих размерах автосетка сама
    // даёт ~5 колонок, без хардкода их числа (см. columnCount ниже — голое деление, без границ).
    private static final int THUMB_W_DP = 300;
    private static final int THUMB_H_DP = 225; // 300 * 3/4 — тот же 4:3, что у реального кадра
    private static final int TILE_GAP_DP = 12;

    // Было 0.27f, затем 0.20f — расхождение с заводским (~20% по фото-сравнению 24.12.2026, см.
    // docs/DVREXPORT-UI-TODO.md п.5). Но 0.20f оказалось недостаточно: экран магнитолы 1920dp,
    // при весе 0.20 контент = 1920*0.80 = 1536dp, а 5 колонок требуют >= 5*(300+12) = 1560dp —
    // не хватило 24dp, снова получалось 4 колонки. При 0.18 контент = 1920*0.82 = 1574dp >= 1560 —
    // с запасом. Освобождённую ширину компенсирует перенос самой длинной категории в две строки
    // (см. twoLineIfNeeded()/fitCategoryFontSp() ниже) — шрифт не мельчает, а даже растёт.
    private static final float LEFT_COL_WEIGHT = 0.18f;

    /** Единый размер шрифта кнопок категорий — подобран в buildUi() под самую длинную строку. */
    private int categoryFontSp = 14;

    /**
     * Единая высота ВСЕХ кнопок категорий (в px), подобранная в buildUi() под самую высокую из
     * них — двухстрочную "Защищённые видео"/"(удар/SOS)". По просьбе Ceyhun (24.12.2026): раньше
     * высота у каждой кнопки была по контенту (WRAP_CONTENT), поэтому двухстрочная кнопка
     * оказалась выше однострочных — хочет, чтобы ВСЕ кнопки были одной высоты (под самую высокую),
     * а у коротких названий просто больше "воздуха" сверху/снизу, шрифт при этом не увеличивать.
     */
    private int categoryButtonHeightPx = 0;

    /** Переживает пересоздание Activity при повороте экрана (см. onRetainNonConfigurationInstance). */
    private static final class RetainedState {
        int[] dirTypes;
        List<DvrClient.FileInfo> files;
        String errors = "";
        int totalReported;
        Set<DvrClient.FileInfo> selected;
        boolean selectionMode;
    }

    @Override
    public Object onRetainNonConfigurationInstance() {
        RetainedState rs = new RetainedState();
        rs.dirTypes = currentDirTypes;
        rs.files = lastFiles;
        rs.errors = lastErrors;
        rs.totalReported = lastTotalReported;
        rs.selected = new HashSet<>(selected);
        rs.selectionMode = selectionMode;
        return rs;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.init(this);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        if (BuildConfig.ENABLE_SERVER_SWITCH) {
            DvrClient.loadServerFromPrefs(this);
        }
        askStorage();
        buildUi();

        Object retained = getLastNonConfigurationInstance();
        if (retained instanceof RetainedState) {
            // Поворот экрана: Activity пересоздаётся (нужно для пересчёта columnCount под новую
            // ширину), но содержимое открытой папки раньше терялось — восстанавливаем его здесь,
            // а не заново показываем заглушку "выберите категорию слева".
            RetainedState rs = (RetainedState) retained;
            currentDirTypes = rs.dirTypes;
            selectionMode = rs.selectionMode;
            selected.clear();
            if (rs.selected != null) selected.addAll(rs.selected);
            if (rs.files != null) {
                showFiles(rs.files, rs.errors, rs.totalReported);
                updateSelectionUi();
            }
        } else {
            // Автооткрытие: по умолчанию сразу показываем "Обычная запись" (основные ролики),
            // остальные категории — по желанию пользователя, кнопками слева.
            load(new int[]{DvrClient.DIR_CYCLE});
        }
    }

    /**
     * Строит весь экран (leftCol/rightCol и всё внутри) и вызывает setContentView. Вынесено из
     * onCreate отдельным методом, чтобы при смене языка можно было перестроить UI на месте
     * (см. rebuildUiKeepingState()) БЕЗ recreate() — полное пересоздание Activity на магнитоле
     * (Android 9, слабый CPU) давало заметное чёрное мигание ~1с между уничтожением и новой
     * прорисовкой (обнаружено в реальном тесте в машине, 24.12.2026). Здесь же Activity не
     * уничтожается вообще, экран просто перестраивается с уже актуальными T.t()/T.code().
     */
    private void buildUi() {
        int screenWidthDp = (int) (getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        int contentWidthDp = (int) (screenWidthDp * (1f - LEFT_COL_WEIGHT));
        // Было: Math.max(3, Math.min(6, contentWidthDp / 170)) — результат деления насильно
        // зажимался в диапазон 3-6 колонок, что прямо противоречило цели (на узком экране могло
        // ужимать плитки мельче желаемого размера лишь бы набрать минимум 3, на широком — обрезать
        // до 6 и оставлять неиспользованное место). Теперь — голое деление без границ: сколько
        // плиток реально влезает по их целевому размеру, столько и показываем (минимум естественно
        // 1, а не 3; максимума нет вообще).
        columnCount = Math.max(1, contentWidthDp / (THUMB_W_DP + TILE_GAP_DP));

        int leftColWidthDp = (int) (screenWidthDp * LEFT_COL_WEIGHT);
        categoryFontSp = fitCategoryFontSp(leftColWidthDp);
        categoryButtonHeightPx = categoryButtonHeightPx(categoryFontSp);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);

        // ---------------- левая колонка: категории ----------------
        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setBackgroundColor(Color.rgb(245, 245, 248));
        int padH = dp(10);
        leftCol.setPadding(padH, dp(10), padH, dp(10));

        // Переключатель языка — одна капсула (дизайн фона/формы из b123), но внутри не три кода,
        // а глобус + один текущий код (AZ/RU/EN), тап по всей капсуле цикличный, как было
        // изначально (обсуждение 24.12.2026: громоздкость была именно от трёх кодов сразу, а не
        // от самой формы капсулы — её решили оставить). Глобус внутри капсулы белый — фон
        // капсулы цветной (STORAGE_CARD_COLOR), в отличие от отдельно стоящего глобуса на
        // светлой панели (b124/b125), где потребовался тёмно-серый цвет.
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        langRow.setGravity(Gravity.END);

        int capsuleH = dp(44);
        LinearLayout langCapsule = new LinearLayout(this);
        langCapsule.setOrientation(LinearLayout.HORIZONTAL);
        langCapsule.setGravity(Gravity.CENTER_VERTICAL);
        langCapsule.setBackground(volumetricButtonDrawable(UiStyle.STORAGE_CARD_COLOR, capsuleH / 2));
        langCapsule.setPadding(dp(12), dp(4), dp(14), dp(4));
        if (Build.VERSION.SDK_INT >= 21) langCapsule.setElevation(dp(2));
        langCapsule.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                T.next(MainActivity.this);
                // Было recreate() — полное пересоздание Activity на магнитоле (Android 9,
                // слабый CPU) давало заметное чёрное мигание ~1с (обнаружено в реальном тесте
                // в машине, 24.12.2026). rebuildUiKeepingState() перестраивает экран на месте,
                // без уничтожения Activity, поэтому мигания нет.
                rebuildUiKeepingState();
            }
        });

        int globeIconD = dp(18);
        GlobeIconView globeIcon = new GlobeIconView(this);
        globeIcon.setLineColor(Color.WHITE);
        LinearLayout.LayoutParams globeIconLp = new LinearLayout.LayoutParams(globeIconD, globeIconD);
        globeIconLp.rightMargin = dp(8);
        langCapsule.addView(globeIcon, globeIconLp);

        TextView langCodeText = new TextView(this);
        langCodeText.setText(T.code());
        langCodeText.setTextSize(13);
        langCodeText.setTextColor(Color.WHITE);
        langCapsule.addView(langCodeText);

        langRow.addView(langCapsule, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, capsuleH));

        // MATCH_PARENT — без этого Gravity.END на langRow не имел эффекта (строка сжималась по
        // содержимому и реального выравнивания по правому краю не было). Плюс отступ снизу —
        // "воздух" перед первой настоящей кнопкой папки.
        LinearLayout.LayoutParams langRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        langRowLp.bottomMargin = dp(16);
        leftCol.addView(langRow, langRowLp);

        if (BuildConfig.ENABLE_SERVER_SWITCH) {
            LinearLayout devRow = new LinearLayout(this);
            devRow.setOrientation(LinearLayout.HORIZONTAL);
            devRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView tiny = new TextView(this);
            tiny.setText("DVR Export (dev)");
            tiny.setTextSize(11);
            tiny.setTextColor(Color.GRAY);
            devRow.addView(tiny, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            Button serverBtn = new Button(this);
            serverBtn.setText("\u2699");
            serverBtn.setAllCaps(false);
            serverBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showServerDialog();
                }
            });
            devRow.addView(serverBtn);
            leftCol.addView(devRow);

            serverBanner = new TextView(this);
            serverBanner.setTextSize(10);
            serverBanner.setTextColor(Color.rgb(160, 90, 0));
            leftCol.addView(serverBanner);
            updateServerBanner();

            // Диагностика отступа сверху (только dev-сборка) — показывает реальные цифры с
            // этого конкретного устройства вместо гаданий: Ceyhun жаловался на "огромный"
            // отступ, но прошлая правка (условная проверка позиции окна) могла не помочь, если
            // окно и так рисуется с y=0 — тогда дело в самом значении systemStatusBarPx().
            topInsetDebug = new TextView(this);
            topInsetDebug.setTextSize(9);
            topInsetDebug.setTextColor(Color.rgb(180, 60, 60));
            leftCol.addView(topInsetDebug);
        }

        // Раньше каждая кнопка категории получала жёстко фиксированную долю высоты (weight=1f
        // внутри categories, которая сама тоже была weight=1f) — при переходе на более длинные
        // переведённые названия ("Защищённые видео (удар/SOS)") текст уже не помещался в
        // отведённую долю экрана и обрезался снизу (баг, который заметил Ceyhun на скриншоте).
        // Теперь каждая кнопка сама определяет свою высоту по содержимому (WRAP_CONTENT), а весь
        // список кнопок кладём в ScrollView — если кнопки суммарно не влезают в отведённое место
        // (узкий портретный экран, длинный перевод), список просто прокручивается, а не обрезается.
        ScrollView categoriesScroll = new ScrollView(this);
        LinearLayout categories = new LinearLayout(this);
        categories.setOrientation(LinearLayout.VERTICAL);
        categoriesScroll.addView(categories, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams categoriesLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        categoriesLp.topMargin = dp(8);
        int[] colors = {Color.rgb(33, 112, 212), Color.rgb(214, 69, 65), Color.rgb(46, 160, 100)};
        int ci = 0;
        for (final int dirType : DvrClient.allDirTypes()) {
            categories.addView(categoryButton(twoLineIfNeeded(DvrClient.dirTypeName(dirType)), colors[ci % colors.length],
                    new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            load(new int[]{dirType});
                        }
                    }));
            ci++;
        }
        categories.addView(categoryButton(T.t("Все файлы", "Bütün fayllar", "All files"),
                Color.rgb(130, 90, 200), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load(DvrClient.allDirTypes());
            }
        }));
        leftCol.addView(categoriesScroll, categoriesLp);

        TextView author = new TextView(this);
        author.setText(About.line(this));
        // Было 10sp/GRAY — мелко и сливалось со светлым фоном панели (rgb 245,245,248),
        // заметил Ceyhun 24.12.2026. DKGRAY темнее GRAY почти вдвое — тот же тон, что уже
        // используется для глобуса и крестика отмены выбора на этой панели.
        author.setTextSize(12);
        author.setTextColor(Color.DKGRAY);
        author.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams authorLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        authorLp.topMargin = dp(6);
        leftCol.addView(author, authorLp);

        root.addView(leftCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, LEFT_COL_WEIGHT));

        // ---------------- правая колонка: статус + плитка миниатюр + "Сохранить выбранное" ----------------
        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        rightCol.setPadding(dp(10), dp(10), dp(10), dp(10));

        status = new TextView(this);
        status.setTextSize(16);
        status.setText(T.t("Выберите категорию слева, чтобы получить список файлов.",
                "Fayl siyahısını almaq üçün solda kateqoriya seçin.",
                "Select a category on the left to view the file list."));
        rightCol.addView(status);

        // Контекстная полоса режима выбора (вместо status, пока выбор активен): крестик слева
        // снимает выбор со всех файлов и выходит из режима, счётчик по центру, компактная
        // кнопка "Сохранить" справа — ничего не перекрывает сетку снизу, т.к. полоса в шапке.
        selectionBar = new LinearLayout(this);
        selectionBar.setOrientation(LinearLayout.HORIZONTAL);
        selectionBar.setGravity(Gravity.CENTER_VERTICAL);
        selectionBar.setVisibility(View.GONE);

        // Увеличен (24.12.2026, жалоба "не с первого раза попадаешь") — textSize 20->30, шире
        // отступы для тап-зоны. Высота самой полосы selectionBar при этом не растёт: её задаёт
        // более высокая saveSelectedBtn (обычная Button со своим чипом), крестик с запасом
        // укладывается внутрь неё, поэтому сетка превью снизу не сдвигается.
        TextView cancelX = new TextView(this);
        cancelX.setText("\u2715");
        cancelX.setTextSize(30);
        cancelX.setTextColor(Color.DKGRAY);
        cancelX.setPadding(dp(14), dp(4), dp(22), dp(4));
        cancelX.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearSelectionMode();
            }
        });
        selectionBar.addView(cancelX);

        selectionCountText = new TextView(this);
        selectionCountText.setTextSize(17);
        selectionCountText.setTextColor(Color.DKGRAY);
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        selectionBar.addView(selectionCountText, countLp);

        Button saveSelectedBtn = new Button(this);
        saveSelectedBtn.setAllCaps(false);
        saveSelectedBtn.setText(T.t("Сохранить/отправить", "Yadda saxla/göndər", "Save/Send"));
        // Крупнее (24.12.2026, по просьбе Ceyhun) — но без раздувания самой полосы: высоту строки
        // и так задаёт эта кнопка (WRAP_CONTENT), запас по высоте у обычного Button есть.
        saveSelectedBtn.setTextSize(18);
        saveSelectedBtn.setTextColor(Color.WHITE);
        saveSelectedBtn.setPadding(dp(10), 0, dp(10), 0);
        saveSelectedBtn.setBackground(volumetricButtonDrawable(UiStyle.STORAGE_CARD_COLOR));
        if (Build.VERSION.SDK_INT >= 21) saveSelectedBtn.setElevation(dp(4));
        saveSelectedBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                offerSaveChoice(false);
            }
        });
        selectionBar.addView(saveSelectedBtn);

        rightCol.addView(selectionBar);

        // Вместо одной сплошной сетки — вертикальная колонка, куда showFiles() вставляет для
        // каждой календарной даты (по часовому поясу Баку) заголовок "20 декабря" и под ним
        // отдельную GridLayout-плитку с роликами этого дня — как в заводском приложении.
        contentColumn = new LinearLayout(this);
        contentColumn.setOrientation(LinearLayout.VERTICAL);
        scroll = new ScrollView(this);
        scroll.addView(contentColumn, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        scrollLp.topMargin = dp(8);
        rightCol.addView(scroll, scrollLp);

        root.addView(rightCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0.73f));

        setContentView(root);
        TopInset.apply(leftCol);
        TopInset.apply(rightCol);
        if (topInsetDebug != null) {
            // apply() сам делает root.post(...) — читаем last() следующим post'ом на той же
            // вью, чтобы точно оказаться в очереди после него.
            rightCol.post(new Runnable() {
                @Override
                public void run() {
                    topInsetDebug.setText(TopInset.last());
                }
            });
        }
    }

    /** Перестроить UI на месте (см. buildUi()) и показать то, что было открыто до перестройки —
     *  используется сменой языка вместо recreate(). */
    private void rebuildUiKeepingState() {
        buildUi();
        if (currentDirTypes != null && lastFiles != null) {
            showFiles(lastFiles, lastErrors, lastTotalReported);
            updateSelectionUi();
        } else if (currentDirTypes != null) {
            load(currentDirTypes);
        } else {
            load(new int[]{DvrClient.DIR_CYCLE});
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        thumbPool.shutdownNow();
        thumbCache.clear();
    }

    /**
     * Найдена настоящая причина тормозов и "снова пустых плиток" при 2-3 нажатиях на смену языка
     * (жалоба Ceyhun 24.12.2026): {@code thumbPool} был ОДНИМ пулом из 2 потоков на всю жизнь
     * экрана, и каждая перестройка UI (смена языка, смена категории) заново ставила в него задачи
     * загрузки превью для новых плиток — ничего не отменяя от предыдущих. Через 2-3 перестройки
     * очередь из 2 потоков забивалась старыми задачами для уже невидимых плиток, и свежие задачи
     * подолгу ждали своей очереди (визуально — пустые плитки и ощущение тормозов). Теперь перед
     * каждым показом нового списка файлов (внутри showFiles(), общая точка для обоих путей) старый
     * пул останавливается (shutdownNow — отменяет ещё не начатые задачи) и создаётся новый.
     */
    private void resetThumbPool() {
        thumbPool.shutdownNow();
        thumbPool = Executors.newFixedThreadPool(2);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode != REQ_FOLDER_BATCH) return;
        String docUriStr = data.getStringExtra(FolderPickerActivity.EXTRA_RESULT_DOC_URI);
        if (docUriStr != null) {
            downloadSelectedToDoc(Uri.parse(docUriStr));
            return;
        }
        String path = data.getStringExtra(FolderPickerActivity.EXTRA_RESULT_PATH);
        if (path == null) return;
        downloadSelected(new File(path));
    }

    // ---------------------------------------------------------------- small UI helpers

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Button categoryButton(String text, int color, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        // Было фиксированное 14sp при вертикальном отступе dp(10) сверху/снизу. По наблюдению
        // Ceyhun (24.12.2026): по высоте в левой колонке много свободного места — кнопки можно
        // сделать выше, используя эту высоту, и за счёт неё поднять шрифт. Единый размер шрифта
        // для ВСЕХ кнопок категорий подобран один раз в buildUi() (fitCategoryFontSp()) под самую
        // длинную категорию ("Защищённые видео (удар/SOS)" на русском, перенесённую в две строки
        // через twoLineIfNeeded()) так, чтобы каждая из двух строк умещалась по ширине кнопки с
        // запасом — сюда просто подставляется готовое значение.
        // Было WRAP_CONTENT — у каждой кнопки высота была по своему контенту, поэтому двухстрочная
        // ("Защищённые видео"/"(удар/SOS)") получалась выше однострочных. По просьбе Ceyhun
        // (24.12.2026): ВСЕ кнопки категорий должны быть одной высоты — под самую высокую
        // (categoryButtonHeightPx, посчитана в buildUi()); у коротких названий просто больше
        // "воздуха" сверху/снизу за счёт центрирования текста, шрифт не меняется.
        b.setTextSize(categoryFontSp);
        b.setPadding(dp(14), dp(20), dp(14), dp(20));
        b.setTextColor(Color.WHITE);
        b.setTypeface(b.getTypeface(), android.graphics.Typeface.BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackground(volumetricButtonDrawable(color));
        // Было dp(5) — с плоской заливкой тень была единственным намёком на объём. Теперь заливка
        // сама объёмная (см. ниже), но тень тоже усилена — по фото-мокапам Ceyhun выбрал вариант
        // "B" (глянцевый), который был самым выпуклым на вид из трёх (24.12.2026).
        if (Build.VERSION.SDK_INT >= 21) b.setElevation(dp(8));
        b.setOnClickListener(l);
        int height = categoryButtonHeightPx > 0 ? categoryButtonHeightPx : LinearLayout.LayoutParams.WRAP_CONTENT;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, height);
        lp.topMargin = dp(12);
        b.setLayoutParams(lp);
        return b;
    }

    /**
     * Подбирает единый размер шрифта (в sp) для всех кнопок категорий слева: берёт САМУЮ длинную
     * строку категории ("Защищённые видео (удар/SOS)" на русском — см.
     * docs/DVREXPORT-UI-TODO.md, п.1/5/6) и находит максимальный размер, при котором она умещается
     * в одну строку по реальной ширине кнопки (ширина левой колонки минус её паддинг минус паддинг
     * самой кнопки), с небольшим запасом по бокам (90% доступной ширины — "немного воздуха",
     * как просил Ceyhun), а не впритык. Перебор сверху вниз от 20sp до 10sp, первый подходящий —
     * и есть ответ; если даже 10sp не влезает (экран совсем узкий), берём 10sp как пол.
     */
    private int fitCategoryFontSp(int leftColWidthDp) {
        // После сужения колонки (0.20f -> 0.18f, см. LEFT_COL_WEIGHT) самая длинная категория
        // переносится в две строки (twoLineIfNeeded()) — поэтому шрифт теперь подбирается не под
        // ВСЮ фразу целиком в одну строку, а под САМУЮ ДЛИННУЮ ИЗ ДВУХ строк по отдельности. Это
        // и даёт заметно более крупный шрифт, чем раньше (уточнение Ceyhun, 24.12.2026, продолжение
        // п.5): "Защищённые видео" / "(удар/SOS)" по отдельности короче, чем вся фраза вместе.
        String[] lines = twoLineIfNeeded(DvrClient.dirTypeName(DvrClient.DIR_EMERGENCY)).split("\n");
        int leftColPadDp = 10 * 2; // leftCol.setPadding(dp(10)) слева/справа
        int buttonPadDp = 14 * 2; // горизонтальный padding кнопки, см. выше
        int availableWidthDp = leftColWidthDp - leftColPadDp - buttonPadDp;
        float availableWidthPx = dp(availableWidthDp) * 0.9f; // запас по бокам ("воздух")
        Paint measure = new Paint(Paint.ANTI_ALIAS_FLAG);
        measure.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); // кнопки жирные
        float density = getResources().getDisplayMetrics().scaledDensity;
        for (int sp = 28; sp >= 10; sp--) {
            measure.setTextSize(sp * density);
            boolean fits = true;
            for (String line : lines) {
                if (measure.measureText(line) > availableWidthPx) {
                    fits = false;
                    break;
                }
            }
            if (fits) return sp;
        }
        return 10;
    }

    /**
     * Переносит длинную категорию вида "Текст (уточнение)" на две строки — "Текст" / "(уточнение)"
     * — по просьбе Ceyhun (24.12.2026, п.5): так самая длинная из двух строк заметно короче всей
     * фразы, и шрифт кнопок можно сделать крупнее, при этом ещё и сузив саму колонку. Срабатывает
     * для любой категории с такой структурой (сейчас это только "Защищённые видео (удар/SOS)"),
     * остальные короткие названия проходят через метод без изменений.
     */
    private static String twoLineIfNeeded(String text) {
        int idx = text.indexOf(" (");
        if (idx < 0) return text;
        return text.substring(0, idx) + "\n" + text.substring(idx + 1);
    }

    /**
     * Высота кнопки категории (px) под ДВЕ строки текста при данном шрифте — именно столько
     * занимает самая высокая кнопка ("Защищённые видео"/"(удар/SOS)"). По просьбе Ceyhun
     * (24.12.2026): все кнопки категорий должны быть ОДНОЙ высоты (под эту, самую высокую), а не
     * каждая по своему контенту — у однострочных названий просто появится больше "воздуха"
     * сверху/снизу, шрифт при этом не меняется.
     */
    private int categoryButtonHeightPx(int sp) {
        Paint measure = new Paint(Paint.ANTI_ALIAS_FLAG);
        measure.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        float density = getResources().getDisplayMetrics().scaledDensity;
        measure.setTextSize(sp * density);
        Paint.FontMetrics fm = measure.getFontMetrics();
        int lineHeight = Math.round(fm.bottom - fm.top);
        int twoLinesHeight = lineHeight * 2;
        return twoLinesHeight + dp(20) * 2; // + вертикальный padding кнопки (dp(20) сверху/снизу)
    }

    /**
     * "Объёмная" (не плоская) заливка кнопки категории папок — по пожеланию Ceyhun (23-24.12):
     * прежний вариант был один сплошной цвет + лёгкая тень (elevation) — аккуратно, но плоско,
     * как он и указал ("красивые, но не объёмные"). Прислал три мокапа-варианта (A — неоморфный,
     * B — глянцевый/выпуклый, C — плоский с усиленной тенью), выбрал B. Реализовано как два слоя:
     * базовый вертикальный градиент (светлее сверху -> темнее снизу, имитирует выпуклую
     * поверхность) с тёмной окантовкой-фаской по краю, и поверх — полупрозрачный блик у верхнего
     * края (затухающий к середине), как специфический блик на глянцевой кнопке в мокапе B.
     */
    private android.graphics.drawable.Drawable volumetricButtonDrawable(int color) {
        return volumetricButtonDrawable(color, dp(14));
    }

    /** Та же объёмная заливка, но с явным радиусом скругления — радиус >= половины стороны
     *  даёт настоящий круг (для квадратного бокса), а не просто сильно скруглённый прямоугольник. */
    private android.graphics.drawable.Drawable volumetricButtonDrawable(int color, int radius) {
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{lighten(color, 0.45f), color, darken(color, 0.30f)});
        base.setCornerRadius(radius);
        base.setStroke(dp(1), darken(color, 0.45f));

        GradientDrawable sheen = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(90, 255, 255, 255), Color.argb(0, 255, 255, 255),
                        Color.argb(0, 255, 255, 255)});
        sheen.setCornerRadius(radius);

        return new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{base, sheen});
    }

    private static int lighten(int color, float amt) {
        float r = Color.red(color) + (255 - Color.red(color)) * amt;
        float g = Color.green(color) + (255 - Color.green(color)) * amt;
        float b = Color.blue(color) + (255 - Color.blue(color)) * amt;
        return Color.rgb(clamp255(r), clamp255(g), clamp255(b));
    }

    private static int darken(int color, float amt) {
        float r = Color.red(color) * (1 - amt);
        float g = Color.green(color) * (1 - amt);
        float b = Color.blue(color) * (1 - amt);
        return Color.rgb(clamp255(r), clamp255(g), clamp255(b));
    }

    private static int clamp255(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    private static String fmtSize(long b) {
        if (b < 1024) return b + " " + T.t("Б", "B", "B");
        if (b < 1024L * 1024) {
            return String.format(Locale.US, "%.1f ", b / 1024.0) + T.t("КБ", "KB", "KB");
        }
        if (b < 1024L * 1024 * 1024) {
            return String.format(Locale.US, "%.1f ", b / 1048576.0) + T.t("МБ", "MB", "MB");
        }
        return String.format(Locale.US, "%.2f ", b / 1073741824.0) + T.t("ГБ", "GB", "GB");
    }

    private boolean hasRead() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void askStorage() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE,
                        android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
            }
        } catch (Throwable ignore) {
        }
    }

    // ---------------------------------------------------------------- тестовый сервер

    /** Показывается только когда адрес сервера не стандартный (т.е. мы тестируем, не в машине). */
    private void updateServerBanner() {
        if (DvrClient.isDefaultServer()) {
            serverBanner.setVisibility(View.GONE);
        } else {
            serverBanner.setVisibility(View.VISIBLE);
            serverBanner.setText(DvrClient.HOST + ":" + DvrClient.JSON_PORT + " (тест)");
        }
    }

    private void showServerDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, pad);

        final EditText hostField = new EditText(this);
        hostField.setHint("host, напр. 10.0.2.2 для эмулятора");
        hostField.setText(DvrClient.HOST);
        box.addView(hostField);

        final EditText jsonPortField = new EditText(this);
        jsonPortField.setHint("порт getFileList (обычно 7788)");
        jsonPortField.setText(String.valueOf(DvrClient.JSON_PORT));
        jsonPortField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(jsonPortField);

        final EditText filePortField = new EditText(this);
        filePortField.setHint("запасной порт файлов (обычно 80)");
        filePortField.setText(String.valueOf(DvrClient.FILE_PORT));
        filePortField.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        box.addView(filePortField);

        TextView hint = new TextView(this);
        hint.setTextSize(12);
        hint.setTextColor(Color.DKGRAY);
        hint.setText("Для теста без машины: мок-сервер (tools/mock_dvr_server.py) на этом же "
                + "телефоне через Termux — host=127.0.0.1, или на ПК с эмулятором — host=10.0.2.2.");
        hint.setPadding(0, dp(8), 0, 0);
        box.addView(hint);

        new AlertDialog.Builder(this)
                .setTitle("Сервер регистратора")
                .setView(box)
                .setPositiveButton("Применить", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String host = hostField.getText().toString().trim();
                        int jsonPort = parseIntOr(jsonPortField.getText().toString(), DvrClient.DEFAULT_JSON_PORT);
                        int filePort = parseIntOr(filePortField.getText().toString(), DvrClient.DEFAULT_FILE_PORT);
                        if (!host.isEmpty()) {
                            DvrClient.setServer(MainActivity.this, host, jsonPort, filePort);
                            updateServerBanner();
                        }
                    }
                })
                .setNeutralButton("Сбросить (магнитола)", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        DvrClient.setServer(MainActivity.this, DvrClient.DEFAULT_HOST,
                                DvrClient.DEFAULT_JSON_PORT, DvrClient.DEFAULT_FILE_PORT);
                        updateServerBanner();
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private static int parseIntOr(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    // ---------------------------------------------------------------- listing

    private void load(final int[] dirTypes) {
        currentDirTypes = dirTypes;
        lastFiles = null;
        lastErrors = "";
        lastTotalReported = 0;
        selected.clear();
        selectionMode = false;
        dotByFile.clear();
        flashByFile.clear();
        updateSelectionBar();
        contentColumn.removeAllViews();
        status.setText(T.t("Загружается список файлов, подождите...",
                "Fayl siyahısı yüklənir, gözləyin...", "Loading file list, please wait..."));
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<DvrClient.FileInfo> all = new ArrayList<>();
                final StringBuilder errors = new StringBuilder();
                // totalReported — то, что сам регистратор сообщает как общее число файлов в
                // категории (поле totalFileNum в ответе getFileList), независимо от постраничной
                // загрузки. Сверяем с all.size() после загрузки — расхождение означало бы, что
                // пагинация (index/pageSize) что-то теряет или дублирует.
                int totalReported = 0;
                for (int dirType : dirTypes) {
                    DvrClient.ListResult r = DvrClient.getAllFiles(dirType);
                    if (r.ok) {
                        all.addAll(r.files);
                        totalReported += r.totalFileNum;
                    } else {
                        errors.append(DvrClient.dirTypeName(dirType)).append(": ").append(r.error).append("\n");
                    }
                }
                final int totalReportedFinal = totalReported;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        showFiles(all, errors.toString(), totalReportedFinal);
                    }
                });
            }
        }).start();
    }

    private void showFiles(List<DvrClient.FileInfo> files, String errors, int totalReported) {
        contentColumn.removeAllViews();
        resetThumbPool();
        lastFiles = files;
        lastErrors = errors;
        lastTotalReported = totalReported;
        StringBuilder st = new StringBuilder();
        st.append(String.format(T.t("Найдено файлов: %1$d", "Tapılan fayllar: %1$d", "Files found: %1$d"),
                files.size()));
        // Проверка пагинации "раз и навсегда": сверяем число реально загруженных файлов с тем,
        // что сам регистратор заявляет как totalFileNum. Совпадает — пагинация точно не теряет и
        // не дублирует файлы. Если расходится — видно сразу на экране, без похода в Termux.
        if (totalReported > 0) {
            if (totalReported == files.size()) {
                st.append(String.format(T.t(" (сервер подтверждает: всего %1$d ✓)",
                        " (server təsdiqləyir: cəmi %1$d ✓)", " (server confirms %1$d files in total ✓)"),
                        totalReported));
            } else {
                st.append(String.format(T.t(" ⚠ сервер сообщает другое количество: %1$d",
                        " ⚠ server başqa say göstərir: %1$d", " ⚠ server reports a different count: %1$d"),
                        totalReported));
            }
        }
        if (!errors.isEmpty()) {
            st.append("\n").append(T.t("Ошибки:\n", "Xətalar:\n", "Errors:\n")).append(errors);
        }
        status.setText(st.toString());
        if (files.isEmpty()) return;

        java.util.Collections.sort(files, new java.util.Comparator<DvrClient.FileInfo>() {
            @Override
            public int compare(DvrClient.FileInfo a, DvrClient.FileInfo b) {
                return Long.compare(b.createTime, a.createTime);
            }
        });

        // Разбиваем по календарным дням (в часовом поясе Баку, не UTC и не системном TZ
        // устройства) — как в заводском приложении: заголовок "20 декабря", под ним плитка
        // роликов этого дня, затем "21 декабря" и т.д.
        String currentDayKey = null;
        GridLayout dayGrid = null;
        for (final DvrClient.FileInfo f : files) {
            String dayKey = f.createTime > 0 ? DAY_KEY_FMT.format(new Date(f.createTime)) : "?";
            if (!dayKey.equals(currentDayKey)) {
                currentDayKey = dayKey;

                TextView header = new TextView(this);
                header.setText(f.createTime > 0
                        ? DATE_HEADER_FMT.format(new Date(f.createTime))
                        : T.t("Дата неизвестна", "Tarix naməlum", "Date unknown"));
                header.setTextSize(18);
                header.setTypeface(null, android.graphics.Typeface.BOLD);
                header.setTextColor(Color.rgb(60, 60, 60));
                LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                headerLp.topMargin = dp(12);
                headerLp.bottomMargin = dp(4);
                contentColumn.addView(header, headerLp);

                dayGrid = new GridLayout(this);
                dayGrid.setColumnCount(columnCount);
                contentColumn.addView(dayGrid);
            }
            dayGrid.addView(tile(f));
        }
    }

    private View tile(final DvrClient.FileInfo f) {
        int thumbW = dp(THUMB_W_DP);
        int thumbH = dp(THUMB_H_DP);
        FrameLayout box = new FrameLayout(this);
        GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
        glp.width = thumbW + dp(TILE_GAP_DP);
        glp.height = thumbH + dp(34);
        box.setLayoutParams(glp);
        box.setPadding(dp(6), dp(6), dp(6), dp(6));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        final RectThumbView thumb = new RectThumbView(this);
        LinearLayout.LayoutParams thumbLp = new LinearLayout.LayoutParams(thumbW, thumbH);
        thumb.setLayoutParams(thumbLp);
        String when = f.createTime > 0 ? TIME_FMT.format(new Date(f.createTime)) : "";
        thumb.setTimeText(when);
        col.addView(thumb);
        loadThumbnail(f.thumbnailPath, thumb);

        TextView info = new TextView(this);
        info.setText(fmtSize(f.fileSize) + " \u00b7 "
                + String.format(T.t("канал %1$d", "kanal %1$d", "channel %1$d"), f.channel));
        info.setTextSize(13);
        info.setTextColor(Color.DKGRAY);
        info.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(info);

        box.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        // Обычный тап — воспроизведение/просмотр. Долгий тап — вход в режим множественного
        // выбора: точка-индикатор появляется на ВСЕХ миниатюрах, кнопка "Сохранить выбранное" —
        // только пока есть выбранные файлы. Никаких чекбоксов/иконок, видимых постоянно.
        col.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selectionMode) {
                    toggleSelection(f);
                    return;
                }
                // Свайп влево/вправо внутри просмотрщика (PhotoViewActivity/PlayerActivity)
                // листает ТОЛЬКО файлы того же типа (фото отдельно от видео) из текущего
                // загруженного списка (lastFiles — он же тот, что сейчас на экране), в том же
                // порядке, в котором плитки отрисованы (сортировка по времени, см. showFiles()).
                boolean isPhoto = f.dirType == DvrClient.DIR_PHOTO;
                List<DvrClient.FileInfo> sameType = new ArrayList<>();
                int startIndex = 0;
                if (lastFiles != null) {
                    for (DvrClient.FileInfo other : lastFiles) {
                        boolean otherIsPhoto = other.dirType == DvrClient.DIR_PHOTO;
                        if (otherIsPhoto != isPhoto) continue;
                        if (other == f) startIndex = sameType.size();
                        sameType.add(other);
                    }
                }
                int n = sameType.size();
                String[] names = new String[n];
                String[] urls = new String[n];
                for (int k = 0; k < n; k++) {
                    names[k] = sameType.get(k).fileName;
                    urls[k] = sameType.get(k).filePath;
                }
                if (isPhoto) {
                    Intent i = new Intent(MainActivity.this, PhotoViewActivity.class);
                    i.putExtra(PhotoViewActivity.EXTRA_NAMES, names);
                    i.putExtra(PhotoViewActivity.EXTRA_URLS, urls);
                    i.putExtra(PhotoViewActivity.EXTRA_START_INDEX, startIndex);
                    startActivity(i);
                } else {
                    Intent i = new Intent(MainActivity.this, PlayerActivity.class);
                    i.putExtra(PlayerActivity.EXTRA_NAMES, names);
                    i.putExtra(PlayerActivity.EXTRA_URLS, urls);
                    i.putExtra(PlayerActivity.EXTRA_START_INDEX, startIndex);
                    startActivity(i);
                }
            }
        });
        col.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                selectionMode = true;
                toggleSelection(f);
                return true;
            }
        });

        // Крупная цифра порядка выбора — всплывает по центру превью на долю секунды в момент
        // выбора файла (не при снятии выбора), затем сама гаснет. Обсуждение 24.12.2026.
        final TextView flash = new TextView(this);
        flash.setTextColor(Color.WHITE);
        flash.setTypeface(android.graphics.Typeface.DEFAULT); // не bold — легче, воздушнее
        flash.setTextSize(TypedValue.COMPLEX_UNIT_PX, thumbH * 0.32f);
        flash.setShadowLayer(dp(8), 0, 0, Color.argb(110, 0, 0, 0)); // мягче и светлее тень
        flash.setAlpha(0f);
        flash.setVisibility(View.INVISIBLE);
        box.addView(flash, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        flashByFile.put(f, flash);

        int dotSize = dp(26);
        SelectionDotView dot = new SelectionDotView(this);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dotSize, dotSize, Gravity.TOP | Gravity.END);
        dotLp.topMargin = dp(4);
        dotLp.rightMargin = dp(4);
        dot.setLayoutParams(dotLp);
        dot.setVisibility(selectionMode ? View.VISIBLE : View.GONE);
        applyDotStyle(dot, selected.contains(f));
        box.addView(dot, dotLp);
        dotByFile.put(f, dot);

        return box;
    }

    /** Точка-индикатор выбора: с рамкой — не выбран, залитая с галочкой внутри — выбран. */
    private static class SelectionDotView extends View {
        private boolean checked;

        SelectionDotView(android.content.Context ctx) {
            super(ctx);
        }

        void setChecked(boolean c) {
            if (checked != c) {
                checked = c;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (!checked) return;
            float s = getWidth();
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(Color.WHITE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s * 0.12f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            float cx = s / 2f, cy = getHeight() / 2f;
            Path path = new Path();
            path.moveTo(cx - s * 0.22f, cy + s * 0.02f);
            path.lineTo(cx - s * 0.04f, cy + s * 0.2f);
            path.lineTo(cx + s * 0.26f, cy - s * 0.18f);
            canvas.drawPath(path, p);
        }
    }

    /**
     * Значок "глобус" рядом с круглой кнопкой языка — круг + горизонтальная линия-экватор +
     * узкий вертикальный овал-меридиан, всё белым контуром. Геометрия (радиус овала = 0.42 от
     * радиуса круга) заранее проверена отдельным рендером (cairo) перед переносом в Android —
     * не нарисована на глаз из памяти, а именно простая проверенная геометрическая конструкция
     * (круг/линия/овал), в отличие от сложного значка типа USB-трезубца.
     */
    private static class GlobeIconView extends View {
        // Белый контур был рассчитан на капсулу с синим фоном (b123) — на светлой панели leftCol
        // (rgb 245,245,248) он сливался с фоном и был не виден (обнаружено по скриншоту b124).
        // DKGRAY — тот же тон, что у соседних некрупных элементов панели (крестик "✕" отмены
        // выбора, подпись автора внизу), так что глобус читается как часть той же приглушённой
        // палитры, а не выпадает.
        private int lineColor = Color.DKGRAY;

        GlobeIconView(android.content.Context ctx) {
            super(ctx);
        }

        void setLineColor(int color) {
            if (lineColor != color) {
                lineColor = color;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(lineColor);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s * 0.09f);
            p.setStrokeCap(Paint.Cap.ROUND);
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            float r = s / 2f - p.getStrokeWidth() / 2f;
            canvas.drawCircle(cx, cy, r, p);
            canvas.drawLine(cx - r, cy, cx + r, cy, p);
            float rx = r * 0.42f;
            canvas.drawOval(cx - rx, cy - r, cx + rx, cy + r, p);
        }
    }

    private void applyDotStyle(SelectionDotView dot, boolean sel) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        if (sel) {
            gd.setColor(Color.rgb(33, 112, 212));
            gd.setStroke(dp(1), Color.WHITE);
        } else {
            gd.setColor(Color.argb(60, 255, 255, 255));
            gd.setStroke(dp(2), Color.WHITE);
        }
        dot.setBackground(gd);
        dot.setChecked(sel);
    }

    /** Порядковый номер, под которым файл только что попал в выбранные — всплывает по центру
     *  превью и гаснет сам; это не постоянный индикатор (та роль — у SelectionDotView). */
    private void flashSelectionOrder(DvrClient.FileInfo f, int order) {
        final TextView flash = flashByFile.get(f);
        if (flash == null) return;
        flash.animate().cancel();
        flash.setText(String.valueOf(order));
        flash.setAlpha(0f);
        flash.setVisibility(View.VISIBLE);
        final android.view.animation.Interpolator ease =
                new android.view.animation.AccelerateDecelerateInterpolator();
        // Пик не 1.0, а 0.78 — цифра лёгкая, полупрозрачная, сквозь неё видно превью, не "печать".
        flash.animate().alpha(0.78f).setInterpolator(ease).setDuration(160).withEndAction(new Runnable() {
            @Override
            public void run() {
                flash.animate().alpha(0f).setInterpolator(ease).setStartDelay(220).setDuration(300)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                flash.setVisibility(View.INVISIBLE);
                            }
                        }).start();
            }
        }).start();
    }

    private void toggleSelection(DvrClient.FileInfo f) {
        if (selected.contains(f)) {
            selected.remove(f);
        } else {
            selected.add(f);
            flashSelectionOrder(f, selected.size());
        }
        if (selected.isEmpty()) selectionMode = false;
        updateSelectionUi();
    }

    /** Снять выбор со всех файлов и выйти из режима выбора одним действием (крестик или "назад"). */
    private void clearSelectionMode() {
        selected.clear();
        selectionMode = false;
        updateSelectionUi();
    }

    @Override
    public void onBackPressed() {
        if (selectionMode) {
            clearSelectionMode();
            return;
        }
        super.onBackPressed();
    }

    private void updateSelectionUi() {
        for (Map.Entry<DvrClient.FileInfo, SelectionDotView> e : dotByFile.entrySet()) {
            e.getValue().setVisibility(selectionMode ? View.VISIBLE : View.GONE);
            applyDotStyle(e.getValue(), selected.contains(e.getKey()));
        }
        updateSelectionBar();
    }

    /**
     * БАГ (найден 24.12.2026, тест на телефоне: телефон завис, приложение вылетело, Termux
     * перезапустился — классическая картина OutOfMemoryError): декодирование превью не
     * уменьшало картинку. Пока превью с мок-сервера были крошечными синтетическими заглушками
     * (160x90), это было незаметно. Как только подменили заглушку на настоящий кадр регистратора
     * в родном разрешении (2560x1920 — по собственной просьбе Ceyhun проверить реальные
     * пропорции), каждая из ~300 плиток в категории "Все файлы" стала декодироваться в
     * ПОЛНОРАЗМЕРНЫЙ Bitmap ARGB_8888 — это ~19.6 МБ ОЗУ на один битмап, и все ~300 загружались
     * почти одновременно при открытии списка (GridLayout внутри ScrollView строит все плитки
     * сразу, не лениво по мере прокрутки). Телефон не выдержал ни один реальный тест превью не
     * привёл бы к такому — так что это не проблема мок-данных, это реальная дыра в коде, которая
     * вылезла бы и на магнитоле, если бы её собственные превью с регистратора когда-нибудь
     * оказались крупнее ожидаемого.
     *
     * Фикс — по стандартному рецепту Android (inJustDecodeBounds + inSampleSize): сначала узнаём
     * реальные размеры картинки БЕЗ её декодирования в память, считаем во сколько раз его нужно
     * уменьшить, чтобы оно было не крупнее размера самой плитки, и только потом декодируем уже
     * уменьшенную версию. Плюс RGB_565 вместо ARGB_8888 (превью не прозрачные — без альфа-канала),
     * экономит ещё вдвое. Итог — на плитку уходят десятки-сотни КБ, а не десятки МБ.
     */
    private void loadThumbnail(final String thumbnailPath, final RectThumbView target) {
        if (thumbnailPath == null || thumbnailPath.isEmpty()) return;
        // Если эта миниатюра уже когда-то грузилась (например, до смены языка) — ставим сразу из
        // кэша, без похода в сеть. Именно повторная сетевая загрузка ВСЕХ миниатюр при каждой
        // перестройке экрана и была настоящей причиной "долго думает + моргание" при смене языка.
        Bitmap cached = thumbCache.get(thumbnailPath);
        if (cached != null) {
            target.setBitmap(cached);
            return;
        }
        final int reqW = dp(THUMB_W_DP);
        final int reqH = dp(THUMB_H_DP);
        thumbPool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final byte[] bytes = DvrClient.fetchBytes(thumbnailPath);
                    final Bitmap bmp = decodeSampledBitmap(bytes, reqW, reqH);
                    if (bmp == null) return;
                    thumbCache.put(thumbnailPath, bmp);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            target.setBitmap(bmp);
                        }
                    });
                } catch (Throwable ignore) {
                    // миниатюра не критична — просто остаётся серый плейсхолдер
                }
            }
        });
    }

    private static Bitmap decodeSampledBitmap(byte[] bytes, int reqWidth, int reqHeight) {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        opts.inSampleSize = calculateInSampleSize(opts, reqWidth, reqHeight);
        opts.inJustDecodeBounds = false;
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    private static int calculateInSampleSize(BitmapFactory.Options options, int reqWidth, int reqHeight) {
        int height = options.outHeight;
        int width = options.outWidth;
        int inSampleSize = 1;
        if (height > reqHeight || width > reqWidth) {
            int halfHeight = height / 2;
            int halfWidth = width / 2;
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2;
            }
        }
        return inSampleSize;
    }

    // ---------------------------------------------------------------- "Сохранить": папка или телефон

    /** Диалог с двумя вариантами — свой мини-проводник по папкам, или "Отправить на телефон". */
    /**
     * Было: стандартный AlertDialog.setItems(...) — размер текста пунктов списка берётся из
     * системной темы диалогов, мы его никак не стилизуем (жалоба Ceyhun 24.12.2026, п.6 бэклога:
     * "диалог выбора тоже всё мелко"). Теперь — своя вёрстка (setView с двумя кнопками в том же
     * стиле, что и кнопки категорий слева), размер текста полностью под нашим контролем.
     */
    private void offerSaveChoice(final boolean single) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        box.setPadding(pad, pad, pad, pad);

        Button folderBtn = dialogChoiceButton(
                T.t("\uD83D\uDCC1 Выбрать папку", "\uD83D\uDCC1 Qovluq seç", "\uD83D\uDCC1 Choose folder"),
                UiStyle.STORAGE_CARD_COLOR);
        Button phoneBtn = dialogChoiceButton(
                T.t("\uD83D\uDCF1 Отправить на телефон", "\uD83D\uDCF1 Telefona göndər",
                        "\uD83D\uDCF1 Send to phone"),
                Color.rgb(46, 160, 100));

        box.addView(folderBtn);
        LinearLayout.LayoutParams phoneLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        phoneLp.topMargin = dp(12);
        box.addView(phoneBtn, phoneLp);

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(T.t("Сохранить/отправить", "Yadda saxla/göndər", "Save/Send"))
                .setView(box)
                .setNegativeButton(T.t("Отмена", "Ləğv et", "Cancel"), null)
                .create();

        folderBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                startActivityForResult(new Intent(MainActivity.this, FolderPickerActivity.class),
                        REQ_FOLDER_BATCH);
            }
        });
        phoneBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                sendSelectedToPhone();
            }
        });

        dialog.show();
    }

    private Button dialogChoiceButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        // Значительно крупнее, второй заход (24.12.2026, по просьбе Ceyhun — прошлый раз было
        // мало заметно). Эмодзи-иконка (📁/📱) идёт прямо в тексте строки, поэтому вместе с
        // текстом вырастает и она — отдельного ImageView тут нет. Воздух (падding) чуть увеличен
        // вместе с текстом, чтобы плашка не казалась тесной.
        b.setTextSize(26);
        b.setPadding(dp(16), dp(20), dp(16), dp(20));
        b.setTextColor(Color.WHITE);
        b.setTypeface(b.getTypeface(), android.graphics.Typeface.BOLD);
        b.setBackground(volumetricButtonDrawable(color));
        if (Build.VERSION.SDK_INT >= 21) b.setElevation(dp(4));
        b.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    /**
     * Контекстная полоса выбора сверху вместо обычной status-строки, пока selectionMode активен.
     * INVISIBLE, а не GONE — место под эту строку всегда зарезервировано (видна она или нет),
     * поэтому её появление/исчезновение не сдвигает сетку с роликами на несколько пикселей вниз
     * и обратно (раньше сдвигало, т.к. GONE убирает строку из вёрстки целиком).
     */
    private void updateSelectionBar() {
        int n = selected.size();
        boolean show = selectionMode && n > 0;
        selectionBar.setVisibility(show ? View.VISIBLE : View.INVISIBLE);
        status.setVisibility(show ? View.INVISIBLE : View.VISIBLE);
        if (show) {
            selectionCountText.setText(String.format(
                    T.t("Выбрано: %1$d", "Seçilib: %1$d", "Selected: %1$d"), n));
        }
    }

    private void downloadSelected(final File dir) {
        final List<DvrClient.FileInfo> toDownload = new ArrayList<>(selected);
        if (toDownload.isEmpty()) return;
        // Выходим из режима выбора сразу — дальше статус-строка показывает прогресс сохранения
        // (полоса "Выбрано: N" больше не нужна, сами файлы уже переданы в toDownload).
        clearSelectionMode();
        status.setText(String.format(
                T.t("Сохранение %1$d файлов...", "%1$d fayl saxlanılır...", "Saving %1$d files..."),
                toDownload.size()));
        new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                final StringBuilder errors = new StringBuilder();
                if (!dir.exists()) //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                for (int i = 0; i < toDownload.size(); i++) {
                    final DvrClient.FileInfo f = toDownload.get(i);
                    final int idx = i + 1;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText(String.format(T.t(
                                    "Сохранение %1$d из %2$d: %3$s",
                                    "Saxlanılır %1$d/%2$d: %3$s",
                                    "Saving %1$d of %2$d: %3$s"),
                                    idx, toDownload.size(), f.fileName));
                        }
                    });
                    try {
                        DvrClient.download(f, uniqueName(dir, f.fileName), null);
                        ok++;
                    } catch (Throwable t) {
                        errors.append(f.fileName).append(": ").append(t.getMessage()).append("\n");
                    }
                }
                final int okFinal = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String msg = String.format(T.t(
                                "Готово: %1$d из %2$d файлов сохранено в папку «%3$s»",
                                "Hazır: %3$s qovluğuna %1$d/%2$d fayl saxlanıldı",
                                "Done: %1$d of %2$d files saved to folder \"%3$s\""),
                                okFinal, toDownload.size(), dir.toString());
                        if (errors.length() > 0) {
                            msg += "\n" + T.t("Ошибки:\n", "Xətalar:\n", "Errors:\n") + errors;
                        }
                        status.setText(msg);
                    }
                });
            }
        }).start();
    }

    /**
     * То же самое, что {@link #downloadSelected(File)}, но для случая, когда назначение —
     * USB-флешка через SAF (см. FolderPickerActivity): прямой java.io.File туда не пишет
     * (подтверждено в реальном тесте 24.12.2026), поэтому файлы создаются и записываются через
     * DocumentsContract/ContentResolver, без промежуточного temp-файла и атомарного rename
     * (DocumentsContract этого не даёт так же просто, как java.io.File.renameTo) — при ошибке
     * недописанный документ просто удаляется.
     */
    private void downloadSelectedToDoc(final Uri parentDocUri) {
        final List<DvrClient.FileInfo> toDownload = new ArrayList<>(selected);
        if (toDownload.isEmpty()) return;
        clearSelectionMode();
        status.setText(String.format(
                T.t("Сохранение %1$d файлов...", "%1$d fayl saxlanılır...", "Saving %1$d files..."),
                toDownload.size()));
        new Thread(new Runnable() {
            @Override
            public void run() {
                int ok = 0;
                final StringBuilder errors = new StringBuilder();
                Set<String> existingNames = listDocChildNames(parentDocUri);
                for (int i = 0; i < toDownload.size(); i++) {
                    final DvrClient.FileInfo f = toDownload.get(i);
                    final int idx = i + 1;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            status.setText(String.format(T.t(
                                    "Сохранение %1$d из %2$d: %3$s",
                                    "Saxlanılır %1$d/%2$d: %3$s",
                                    "Saving %1$d of %2$d: %3$s"),
                                    idx, toDownload.size(), f.fileName));
                        }
                    });
                    String name = uniqueDocName(existingNames, f.fileName);
                    existingNames.add(name);
                    Uri childUri = null;
                    try {
                        childUri = DocumentsContract.createDocument(
                                getContentResolver(), parentDocUri, guessMimeType(name), name);
                        if (childUri == null) throw new IOException("createDocument вернул null");
                        OutputStream os = getContentResolver().openOutputStream(childUri);
                        if (os == null) throw new IOException("openOutputStream вернул null");
                        try {
                            DvrClient.downloadToStream(f, os, null);
                        } finally {
                            os.close();
                        }
                        ok++;
                    } catch (Throwable t) {
                        errors.append(f.fileName).append(": ").append(t.getMessage()).append("\n");
                        if (childUri != null) {
                            try {
                                DocumentsContract.deleteDocument(getContentResolver(), childUri);
                            } catch (Throwable ignore) {
                            }
                        }
                    }
                }
                final int okFinal = ok;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        String msg = String.format(T.t(
                                "Готово: %1$d из %2$d файлов сохранено на флешку",
                                "Hazır: %1$d/%2$d fayl fleş karta saxlanıldı",
                                "Done: %1$d of %2$d files saved to the flash drive"),
                                okFinal, toDownload.size());
                        if (errors.length() > 0) {
                            msg += "\n" + T.t("Ошибки:\n", "Xətalar:\n", "Errors:\n") + errors;
                        }
                        status.setText(msg);
                    }
                });
            }
        }).start();
    }

    private Set<String> listDocChildNames(Uri parentDocUri) {
        Set<String> names = new HashSet<>();
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                parentDocUri, DocumentsContract.getDocumentId(parentDocUri));
        Cursor c = null;
        try {
            c = getContentResolver().query(childrenUri,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null);
            if (c != null) while (c.moveToNext()) names.add(c.getString(0));
        } catch (Throwable ignore) {
        } finally {
            if (c != null) c.close();
        }
        return names;
    }

    private static String uniqueDocName(Set<String> existingNames, String name) {
        if (!existingNames.contains(name)) return name;
        String base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int i = 2;
        String alt;
        do {
            alt = base + "_" + i + ext;
            i++;
        } while (existingNames.contains(alt));
        return alt;
    }

    private static String guessMimeType(String name) {
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        return "application/octet-stream";
    }

    /**
     * "Отправить на телефон": сначала скачиваем выбранные файлы с регистратора во временную
     * файлы на телефон напрямую с регистратора, без сохранения на магнитоле: экран
     * {@link SendToPhoneActivity} поднимает {@link SendToPhoneServer}, который по каждому
     * запросу открывает соединение к регистратору и перекачивает байты в сокет телефона —
     * магнитола выступает чистым туннелем. Поэтому тут нет никакой предварительной загрузки:
     * список файлов передаётся в экран сразу, и QR появляется мгновенно.
     */
    private void sendSelectedToPhone() {
        final List<DvrClient.FileInfo> toSend = new ArrayList<>(selected);
        if (toSend.isEmpty()) return;
        clearSelectionMode();
        String[] names = new String[toSend.size()];
        String[] paths = new String[toSend.size()];
        long[] sizes = new long[toSend.size()];
        for (int i = 0; i < toSend.size(); i++) {
            DvrClient.FileInfo f = toSend.get(i);
            names[i] = f.fileName;
            paths[i] = f.filePath;
            sizes[i] = f.fileSize;
        }
        Intent i = new Intent(MainActivity.this, SendToPhoneActivity.class);
        i.putExtra(SendToPhoneActivity.EXTRA_NAMES, names);
        i.putExtra(SendToPhoneActivity.EXTRA_PATHS, paths);
        i.putExtra(SendToPhoneActivity.EXTRA_SIZES, sizes);
        startActivity(i);
    }

    private static void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    private static File uniqueName(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        String base = name;
        String ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            base = name.substring(0, dot);
            ext = name.substring(dot);
        }
        int i = 2;
        File alt;
        do {
            alt = new File(dir, base + "_" + i + ext);
            i++;
        } while (alt.exists());
        return alt;
    }
}
