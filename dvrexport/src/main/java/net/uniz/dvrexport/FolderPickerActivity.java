package net.uniz.dvrexport;

import android.app.Activity;
import android.app.usage.StorageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.UriPermission;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Свой мини-проводник по папкам — для внутренней памяти и обычных (раскрытых файловой системе)
 * томов используется java.io.File напрямую. Для USB-флешки на этой магнитоле прямой File-доступ
 * не проходит (подтверждено в реальном тесте 24.12.2026 — exists() даже на /mnt/media_rw/udisk
 * возвращает false из процесса приложения), поэтому флешка подключается через SAF
 * (StorageVolume.createAccessIntent() — разовый системный диалог "Allow", после чего разрешение
 * сохраняется навсегда через takePersistableUriPermission и больше не спрашивается), а навигация
 * внутри неё идёт через DocumentsContract вместо File. Важно: это НЕ общий SAF-chooser
 * ("открыть/поделиться файлом"), который на этой магнитоле действительно бросает на домашний
 * экран (см. docs/DVREXPORT-SPEC.md) — конкретно createAccessIntent() на этом устройстве работает
 * нормально, проверено вживую.
 *
 * Редизайн 24.12.2026 (по пожеланиям Ceyhun — "красивый, дружелюбный проводник, как в CX
 * Explorer/Google Files"): корни хранилища показаны объёмными карточками (та же формула заливки,
 * что и кнопки категорий на главном экране — см. UiStyle) со свободным местом вместо голого
 * списка путей; при просмотре папок — хлебные крошки сверху вместо одной длинной строки пути;
 * строки списка — иконка + имя + шеврон вместо голого текста.
 */
public class FolderPickerActivity extends Activity {
    public static final String EXTRA_RESULT_PATH = "result_path";
    /** Результат из SAF-ветки (флешка): content:// URI папки внутри уже предоставленного дерева. */
    public static final String EXTRA_RESULT_DOC_URI = "result_doc_uri";

    private static final String PREFS = "prefs";
    private static final String PREF_USB_TREE_URI = "usb_tree_uri";
    private static final int REQ_SAF_ACCESS = 4242;

    private final List<File> roots = new ArrayList<>();
    private File current; // null => показываем список корней (внутр. память / флешки)
    private TextView pathLabel;
    private HorizontalScrollView breadcrumbScroll;
    private LinearLayout breadcrumbRow;
    private ScrollView rootsScroll;
    private LinearLayout rootsColumn;
    private ListView listView;
    private Button hereButton;
    private List<File> shownDirs;
    private boolean atRootList = true;

    /** Разрешённое дерево флешки (SAF), либо null, если доступ ещё не предоставлен. */
    private Uri usbTreeUri;
    /** true, пока пользователь просматривает содержимое usbTreeUri (через DocumentsContract). */
    private boolean docMode;
    private final List<Uri> docStack = new ArrayList<>();
    private final List<String> docNameStack = new ArrayList<>();
    private List<DocEntry> shownDocDirs;

    /** Живое обновление списка томов при подключении/извлечении флешки (25.12.2026, по просьбе
     *  Ceyhun — раньше список строился один раз в onCreate(), и подключённая флешка появлялась
     *  только после выхода с этого экрана и повторного входа). "Штатный" андроидовский способ —
     *  broadcast по ACTION_MEDIA_*, а не постоянный опрос по таймеру. Обновляем список, только
     *  если сейчас открыт список корней (а не папка внутри тома), иначе не трогаем то, что
     *  пользователь уже просматривает. */
    private final BroadcastReceiver mediaReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (atRootList && !docMode) {
                buildRoots();
                buildRootCards();
            }
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_MEDIA_MOUNTED);
        filter.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
        filter.addAction(Intent.ACTION_MEDIA_REMOVED);
        filter.addAction(Intent.ACTION_MEDIA_EJECT);
        filter.addAction(Intent.ACTION_MEDIA_BAD_REMOVAL);
        filter.addDataScheme("file");
        registerReceiver(mediaReceiver, filter);
    }

    @Override
    protected void onStop() {
        super.onStop();
        try {
            unregisterReceiver(mediaReceiver);
        } catch (Throwable ignore) {
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        T.init(this);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(12);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText(T.t("Куда сохранить?", "Hara saxlansın?", "Where to save?"));
        title.setTextSize(22); // крупнее (24.12.2026, по просьбе Ceyhun)
        root.addView(title);

        breadcrumbRow = new LinearLayout(this);
        breadcrumbRow.setOrientation(LinearLayout.HORIZONTAL);
        breadcrumbRow.setGravity(Gravity.CENTER_VERTICAL);
        breadcrumbScroll = new HorizontalScrollView(this);
        breadcrumbScroll.setHorizontalScrollBarEnabled(false);
        breadcrumbScroll.addView(breadcrumbRow, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        breadcrumbScroll.setPadding(0, dp(4), 0, dp(8));
        breadcrumbScroll.setVisibility(View.GONE);
        root.addView(breadcrumbScroll);

        pathLabel = new TextView(this);
        pathLabel.setTextSize(19); // крупнее (24.12.2026, по просьбе Ceyhun)
        pathLabel.setTextColor(Color.DKGRAY);
        pathLabel.setPadding(0, dp(4), 0, dp(8));
        root.addView(pathLabel);

        rootsColumn = new LinearLayout(this);
        rootsColumn.setOrientation(LinearLayout.VERTICAL);
        rootsScroll = new ScrollView(this);
        rootsScroll.addView(rootsColumn, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(rootsScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        listView = new ListView(this);
        listView.setVisibility(View.GONE);
        root.addView(listView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setPadding(0, dp(8), 0, 0);

        hereButton = new Button(this);
        hereButton.setText(T.t("Сохранить сюда", "Buraya saxla", "Save here"));
        hereButton.setAllCaps(false);
        hereButton.setTextSize(18); // крупнее (24.12.2026, по просьбе Ceyhun)
        hereButton.setTextColor(Color.WHITE);
        hereButton.setTypeface(hereButton.getTypeface(), android.graphics.Typeface.BOLD);
        hereButton.setBackground(UiStyle.volumetricDrawable(UiStyle.STORAGE_CARD_COLOR, dp(14), dp(1)));
        if (Build.VERSION.SDK_INT >= 21) hereButton.setElevation(dp(8));
        setHereButtonEnabled(false);
        hereButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (docMode) {
                    if (docStack.isEmpty()) return;
                    Intent data = new Intent();
                    data.putExtra(EXTRA_RESULT_DOC_URI, docStack.get(docStack.size() - 1).toString());
                    setResult(RESULT_OK, data);
                    finish();
                    return;
                }
                if (current == null) return;
                if (!current.exists() && !current.mkdirs()) {
                    Toast.makeText(FolderPickerActivity.this, T.t("Не удалось создать папку", "Qovluq yaradıla bilmədi", "Could not create the folder"), Toast.LENGTH_LONG).show();
                    return;
                }
                Intent data = new Intent();
                data.putExtra(EXTRA_RESULT_PATH, current.getAbsolutePath());
                setResult(RESULT_OK, data);
                finish();
            }
        });
        buttons.addView(hereButton, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button cancel = new Button(this);
        cancel.setText(T.t("Отмена", "Ləğv et", "Cancel"));
        cancel.setAllCaps(false);
        cancel.setTextSize(18); // крупнее (24.12.2026, по просьбе Ceyhun)
        cancel.setTextColor(Color.WHITE);
        cancel.setBackground(UiStyle.volumetricDrawable(UiStyle.SECONDARY_BUTTON_COLOR, dp(14), dp(1)));
        if (Build.VERSION.SDK_INT >= 21) cancel.setElevation(dp(4));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setResult(RESULT_CANCELED);
                finish();
            }
        });
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cancelLp.leftMargin = dp(8);
        buttons.addView(cancel, cancelLp);
        root.addView(buttons);

        setContentView(root);
        TopInset.apply(root);

        loadPersistedUsbTree();
        buildRoots();
        showRootList();

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                onEntryClicked(position);
            }
        });
    }

    private void setHereButtonEnabled(boolean enabled) {
        hereButton.setEnabled(enabled);
        hereButton.setAlpha(enabled ? 1f : 0.65f);
    }

    // ------------------------------------------------------------- USB-флешка через SAF

    /** Читает сохранённое разрешение на дерево флешки (если оно ещё действительно). */
    private void loadPersistedUsbTree() {
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(PREF_USB_TREE_URI, null);
        if (saved == null) return;
        Uri uri = Uri.parse(saved);
        for (UriPermission p : getContentResolver().getPersistedUriPermissions()) {
            if (p.getUri().equals(uri) && p.isReadPermission() && p.isWritePermission()) {
                usbTreeUri = uri;
                return;
            }
        }
        // Система могла отозвать разрешение (например, если флешку когда-то переформатировали) —
        // сохранённая ссылка больше не действительна, сбрасываем её.
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(PREF_USB_TREE_URI).apply();
    }

    /** Есть ли прямо сейчас физически подключённый съёмный том (независимо от того, дали ли мы
     *  уже SAF-доступ к нему) — чтобы не показывать карточку флешки, когда её вообще нет. */
    private boolean hasRemovableVolume() {
        if (Build.VERSION.SDK_INT < 24) return false;
        try {
            StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
            for (StorageVolume v : sm.getStorageVolumes()) {
                if (!v.isPrimary()) return true;
            }
        } catch (Throwable ignore) {
        }
        return false;
    }

    /** Разовый системный запрос доступа к съёмному тому (StorageManager.getStorageVolumes() +
     *  StorageVolume.createAccessIntent()) — НЕ общий SAF-chooser ("открыть/поделиться файлом"),
     *  который на этой магнитоле ломается; этот конкретный экран проверен и работает. */
    private void requestSafAccessToRemovableVolume() {
        if (Build.VERSION.SDK_INT < 26) {
            Toast.makeText(this, T.t("Эта версия Android слишком старая для доступа к флешке",
                    "Bu Android versiyası fleş karta giriş üçün çox köhnədir",
                    "This Android version is too old for flash-drive access"), Toast.LENGTH_LONG).show();
            return;
        }
        try {
            StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
            StorageVolume target = null;
            for (StorageVolume v : sm.getStorageVolumes()) {
                if (!v.isPrimary()) {
                    target = v;
                    break;
                }
            }
            if (target == null) return;
            Intent intent = target.createAccessIntent(null);
            if (intent == null) return;
            startActivityForResult(intent, REQ_SAF_ACCESS);
        } catch (Throwable ignore) {
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_SAF_ACCESS) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Throwable ignore) {
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(PREF_USB_TREE_URI, uri.toString()).apply();
        usbTreeUri = uri;
        enterDocRoot();
    }

    /** Список подпапок через DocumentsContract (SAF) — используется вместо File.listFiles(). */
    private static final class DocEntry {
        final Uri uri;
        final String name;

        DocEntry(Uri uri, String name) {
            this.uri = uri;
            this.name = name;
        }
    }

    private List<DocEntry> listDocChildren(Uri parentDocUri) {
        List<DocEntry> out = new ArrayList<>();
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                parentDocUri, DocumentsContract.getDocumentId(parentDocUri));
        Cursor c = null;
        try {
            c = getContentResolver().query(childrenUri, new String[]{
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
            }, null, null, null);
            if (c != null) {
                while (c.moveToNext()) {
                    String docId = c.getString(0);
                    String name = c.getString(1);
                    String mime = c.getString(2);
                    if (name != null && !name.startsWith(".")
                            && DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                        out.add(new DocEntry(
                                DocumentsContract.buildDocumentUriUsingTree(parentDocUri, docId), name));
                    }
                }
            }
        } catch (Throwable ignore) {
        } finally {
            if (c != null) c.close();
        }
        Collections.sort(out, new Comparator<DocEntry>() {
            @Override
            public int compare(DocEntry a, DocEntry b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    private void enterDocRoot() {
        docMode = true;
        atRootList = false;
        docStack.clear();
        docNameStack.clear();
        Uri rootDoc = DocumentsContract.buildDocumentUriUsingTree(
                usbTreeUri, DocumentsContract.getTreeDocumentId(usbTreeUri));
        docStack.add(rootDoc);
        docNameStack.add(rootShortLabel(null));
        showDocDir();
    }

    private void showDocDir() {
        setHereButtonEnabled(true);
        rootsScroll.setVisibility(View.GONE);
        pathLabel.setVisibility(View.GONE);
        listView.setVisibility(View.VISIBLE);
        buildDocBreadcrumbs();
        shownDocDirs = listDocChildren(docStack.get(docStack.size() - 1));
        listView.setAdapter(new DirRowAdapter());
    }

    private void buildDocBreadcrumbs() {
        breadcrumbRow.removeAllViews();
        breadcrumbScroll.setVisibility(View.VISIBLE);
        for (int i = 0; i < docNameStack.size(); i++) {
            final int idx = i;
            TextView seg = new TextView(this);
            seg.setText(docNameStack.get(i));
            seg.setTextSize(14);
            boolean isLast = i == docNameStack.size() - 1;
            seg.setTextColor(isLast ? Color.DKGRAY : getResources().getColor(android.R.color.holo_blue_dark));
            seg.setPadding(dp(2), dp(2), dp(2), dp(2));
            if (!isLast) {
                seg.setClickable(true);
                seg.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        while (docStack.size() > idx + 1) {
                            docStack.remove(docStack.size() - 1);
                            docNameStack.remove(docNameStack.size() - 1);
                        }
                        showDocDir();
                    }
                });
            }
            breadcrumbRow.addView(seg);
            if (!isLast) {
                TextView sep = new TextView(this);
                sep.setText(" \u203A ");
                sep.setTextSize(14);
                sep.setTextColor(Color.GRAY);
                breadcrumbRow.addView(sep);
            }
        }
    }

    /**
     * ".../<корень_тома>/Android/data/<package>/files" -> "<корень_тома>" (4 уровня вверх).
     *
     * Было (баг, тест в машине 23.12, b103): стартовым "корнем" жёстко задавался
     * Environment.getExternalStoragePublicDirectory(DIRECTORY_DOWNLOADS) — пользователю сразу
     * показывали подпапку Download, а не корень накопителя.
     *
     * Основной механизм для внутренней памяти — getExternalFilesDirs(null): системный метод даёт
     * app-specific папку приложения на каждом смонтированном томе, не требуя доп. разрешений.
     * Для USB-флешки этот механизм и StorageVolume.getPath() (через рефлексию) ничего не находят
     * на этой прошивке (см. docs/CAR-FINDINGS.md) — для неё используется SAF, см. выше.
     */
    private void buildRoots() {
        roots.clear();
        Set<String> seen = new HashSet<>();

        File[] filesDirs = getExternalFilesDirs(null);
        if (filesDirs != null) {
            for (File fd : filesDirs) {
                File volumeRoot = volumeRootFromAppFilesDir(fd);
                if (volumeRoot != null && volumeRoot.exists()
                        && seen.add(volumeRoot.getAbsolutePath())) {
                    roots.add(volumeRoot);
                }
            }
        }

        if (Build.VERSION.SDK_INT >= 24) {
            try {
                StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
                for (StorageVolume v : sm.getStorageVolumes()) {
                    try {
                        Object o = StorageVolume.class.getMethod("getPath").invoke(v);
                        if (o == null) continue;
                        File f = new File(o.toString());
                        if (f.exists() && seen.add(f.getAbsolutePath())) roots.add(f);
                    } catch (Throwable ignore) {
                    }
                }
            } catch (Throwable ignore) {
            }
        }

        // Прямой путь к USB-флешке через java.io.File — на этой магнитоле подтверждено НЕ
        // работает (exists()==false из процесса приложения даже на /mnt/media_rw/udisk, тест
        // 24.12.2026), но оставлен как попытка на случай другой прошивки/устройства, где
        // ограничения мягче. Реальный путь для этой магнитолы — SAF, см. методы выше.
        String[] knownUsbMounts = {
                "/storage/udisk", "/storage/udisk1", "/storage/udisk2",
                "/mnt/media_rw/udisk", "/mnt/media_rw/udisk1", "/mnt/media_rw/udisk2",
        };
        for (String path : knownUsbMounts) {
            File f = new File(path);
            if (f.exists() && f.isDirectory() && f.canRead() && seen.add(f.getAbsolutePath())) {
                roots.add(f);
            }
        }

        // Съёмный том (флешка) показывается ТОЛЬКО через отдельную SAF-карточку
        // (buildUsbSafCard) — она и так всегда добавляется, когда hasRemovableVolume()==true.
        // После добавления WRITE_MEDIA_STORAGE (24.12.2026) File-попытки выше (которые раньше на
        // этой прошивке ничего не находили и были оставлены "на всякий случай") начали ТОЖЕ
        // находить флешку как File-корень — в списке появлялись две одинаковые карточки
        // "Xarici yaddaş". Поэтому здесь не оставляем ничего, кроме основной внутренней памяти.
        roots.removeIf(r -> !isPrimaryRoot(r));

        // Совсем крайний случай (ни один из способов выше ничего не нашёл) — хотя бы основная
        // внутренняя память, чтобы проводник не остался полностью пустым.
        if (roots.isEmpty()) {
            File primary = Environment.getExternalStorageDirectory();
            if (primary != null) roots.add(primary);
        }
    }

    /** ".../<корень_тома>/Android/data/<package>/files" -> "<корень_тома>" (4 уровня вверх). */
    private static File volumeRootFromAppFilesDir(File filesDir) {
        File f = filesDir;
        for (int i = 0; i < 4 && f != null; i++) f = f.getParentFile();
        return f;
    }

    private boolean isPrimaryRoot(File r) {
        File primary = Environment.getExternalStorageDirectory();
        return primary != null && r.getAbsolutePath().equals(primary.getAbsolutePath());
    }

    /** Короткое название корня для карточки/крошки — тот же термин, что уже утверждён
     * рецензентом внутри длинной строки списка (просто без эмодзи, двоеточия и пути).
     * r == null используется для корня SAF-дерева флешки (там нет File). */
    private String rootShortLabel(File r) {
        return (r != null && isPrimaryRoot(r))
                ? T.t("Внутр. память", "Daxili yaddaş", "Internal storage")
                : T.t("Флешка", "Xarici yaddaş", "Flash drive");
    }

    private void showRootList() {
        atRootList = true;
        docMode = false;
        current = null;
        setHereButtonEnabled(false);
        breadcrumbScroll.setVisibility(View.GONE);
        pathLabel.setVisibility(View.VISIBLE);
        pathLabel.setText(T.t("Выберите внутреннюю память или флешку", "Daxili yaddaşı və ya fleş kartı seçin", "Choose internal storage or a flash drive"));
        listView.setVisibility(View.GONE);
        rootsScroll.setVisibility(View.VISIBLE);
        buildRootCards();
    }

    /**
     * Было: File-корни (внутр. память) разбивались парами по 2 в ряд отдельным циклом, а
     * SAF-карточка флешки добавлялась ПОСЛЕ, уже своим собственным, всегда полноширинным рядом —
     * поэтому при одном File-корне и одной SAF-карточке получались два ряда одна под другой вместо
     * одного ряда из двух (баг из docs/DVREXPORT-UI-TODO.md, п.1; диагностирован 24.12.2026, но
     * тогда не был исправлен в коде — только описан). Теперь собираем ОБЩИЙ список карточек (File
     * вперемешку с SAF в конце) и разбиваем на пары уже его — независимо от того, какая карточка
     * из File, а какая из SAF.
     */
    private void buildRootCards() {
        rootsColumn.removeAllViews();
        int gap = dp(8);

        List<View> cards = new ArrayList<>();
        for (File r : roots) {
            cards.add(buildRootCard(r));
        }
        if (hasRemovableVolume()) {
            cards.add(buildUsbSafCard());
        } else if (BuildConfig.ENABLE_SERVER_SWITCH) {
            // Затычка-флешка только для dev-сборки (24.12.2026, по просьбе Ceyhun) — на телефоне
            // без настоящей флешки карточка "Xarici yaddaş" иначе вообще не появляется, и
            // проверить этот экран/поток сохранения дома (без машины) было нечем. Обычная
            // локальная папка под видом флешки — для car-сборки этой ветки вообще нет
            // (ENABLE_SERVER_SWITCH=false), так что в боевой сборке её никогда не будет.
            File fakeUsb = new File(getFilesDir(), "dev_fake_usb");
            if (!fakeUsb.exists()) fakeUsb.mkdirs();
            cards.add(buildRootCard(fakeUsb));
        }

        for (int i = 0; i < cards.size(); i += 2) {
            LinearLayout rowLayout = new LinearLayout(this);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) rowLp.topMargin = gap;

            View card1 = cards.get(i);
            LinearLayout.LayoutParams lp1 = (i + 1 < cards.size())
                    ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    : new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLayout.addView(card1, lp1);

            if (i + 1 < cards.size()) {
                View card2 = cards.get(i + 1);
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                lp2.leftMargin = gap;
                rowLayout.addView(card2, lp2);
            }
            rootsColumn.addView(rowLayout, rowLp);
        }
    }

    /** Карточка флешки для SAF-ветки: если доступ уже дан — открывает её содержимое; если нет —
     *  один тап показывает системный диалог "Allow" (см. requestSafAccessToRemovableVolume). */
    private View buildUsbSafCard() {
        final boolean granted = usbTreeUri != null;
        debugFile("buildUsbSafCard() вызван, granted=" + granted + " usbTreeUri=" + usbTreeUri);
        if (granted) dumpUsbRootListing();

        View card = buildStorageCardShell(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (granted) enterDocRoot();
                else requestSafAccessToRemovableVolume();
            }
        });

        String sub;
        if (granted) {
            long free = usbFreeBytes();
            sub = free >= 0
                    ? String.format(T.t("%1$s свободно", "Boş yer: %1$s", "%1$s free"), fmtSize(free))
                    : T.t("USB", "USB", "USB"); // не удалось узнать объём — заглушка как раньше
        } else {
            sub = T.t("Нажмите для доступа", "Giriş üçün toxunun", "Tap for access");
        }
        fillStorageCard((LinearLayout) card, R.drawable.ic_storage_usb, rootShortLabel(null), sub);
        return card;
    }

    private static final String TAG_USB_FREE = "UniZ.UsbFree";

    /** На этой прошивке Log.d стороннего приложения иногда не долетает до logcat (нестабильно) —
     *  дублируем диагностику usbFreeBytes() простой записью в текстовый файл на карте, который
     *  читается через adb без logcat (24.12.2026). */
    private void debugFile(String line) {
        try {
            FileWriter w = new FileWriter(new File("/sdcard/uniz_usbfree_debug.txt"), true);
            w.write(new java.util.Date() + " " + line + "\n");
            w.close();
        } catch (IOException ignore) {
        }
    }

    /** По просьбе Ceyhun (24.12.2026) — реальный список папок/файлов в корне флешки, записанный в
     *  тот же debug-файл. Обычный java.io.File/ls это получить не может (Permission denied даже
     *  от имени самого приложения через run-as — видимо, getFreeSpace()/statvfs не требует права
     *  на листинг каталога, а это отдельное, более строгое право), поэтому единственный путь —
     *  тот же DocumentsContract/SAF, которым уже пользуется сам проводник приложения. */
    private void dumpUsbRootListing() {
        try {
            Uri rootDoc = DocumentsContract.buildDocumentUriUsingTree(
                    usbTreeUri, DocumentsContract.getTreeDocumentId(usbTreeUri));
            List<DocEntry> children = listDocChildren(rootDoc);
            StringBuilder sb = new StringBuilder();
            sb.append("Корень флешки, всего элементов: ").append(children.size()).append("\n");
            for (DocEntry e : children) {
                sb.append("  - ").append(e.name).append("\n");
            }
            debugFile(sb.toString());
        } catch (Throwable t) {
            debugFile("dumpUsbRootListing() исключение: " + t);
        }
    }

    /**
     * Реальное свободное место на SAF-дереве флешки (п.2 бэклога, 24.12.2026).
     *
     * Было: попытка прочитать общую таблицу "root" провайдера (`DocumentsContract.buildRootsUri`)
     * — диагностика в предыдущей сборке (b144) по логам (24.12.2026) показала, что это в принципе
     * тупиковый путь: даже имея выданный доступ к КОНКРЕТНОМУ дереву (`usbTreeUri`), приложение не
     * может прочитать общий список всех root'ов провайдера целиком — `SecurityException:
     * Permission Denial... requires ACTION_OPEN_DOCUMENT or related APIs`. Это ограничение модели
     * прав Android (нужны системные права/MANAGE_EXTERNAL_STORAGE), а не баг сопоставления id —
     * само сопоставление (root id как префикс tree document id) подтвердилось логом верным.
     *
     * Было (b145): `StorageManager.getStorageVolume(Uri)` — по документации Google доступен с
     * Android 7.0 (API 24), но на ЭТОЙ прошивке магнитолы его physически нет в framework.jar:
     * `NoSuchMethodError: No virtual method getStorageVolume(Landroid/net/Uri;)...` — подтверждено
     * логом из debugFile() 24.12.2026. Урезанный/изменённый производителем образ AOSP.
     *
     * Теперь — тот же `StorageManager.getStorageVolumes()` (БЕЗ аргумента-Uri, список всех томов),
     * которым мы уже успешно пользуемся в hasRemovableVolume()/requestSafAccessToRemovableVolume()
     * (эти вызовы подтверждённо работают на этой прошивке) — берём из него первый съёмный том и его
     * UUID, а дальше как и раньше `StorageStatsManager.getFreeBytes(UUID)`. Доступно с Android 8.0
     * (API 26) — на магнитоле Android 9, подходит.
     */
    private long usbFreeBytes() {
        debugFile("usbFreeBytes() вызван, usbTreeUri=" + usbTreeUri);
        if (usbTreeUri == null) {
            Log.d(TAG_USB_FREE, "usbTreeUri == null");
            debugFile("usbTreeUri == null");
            return -1;
        }
        if (Build.VERSION.SDK_INT < 26) {
            Log.d(TAG_USB_FREE, "SDK " + Build.VERSION.SDK_INT + " < 26, StorageStatsManager недоступен");
            debugFile("SDK " + Build.VERSION.SDK_INT + " < 26, StorageStatsManager недоступен");
            return -1;
        }
        try {
            StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
            StorageVolume volume = null;
            for (StorageVolume v : sm.getStorageVolumes()) {
                if (!v.isPrimary()) {
                    volume = v;
                    break;
                }
            }
            if (volume == null) {
                Log.d(TAG_USB_FREE, "getStorageVolumes(): съёмный том не найден");
                debugFile("getStorageVolumes(): съёмный том не найден");
                return -1;
            }

            // Попытка №1 (24.12.2026, после добавления WRITE_MEDIA_STORAGE) — прямой File-доступ к
            // точке монтирования через ту же рефлексию getPath(), что уже используется в
            // buildRoots(); раньше (без этого разрешения) exists() там давал false. Для съёмной
            // FAT-флешки это надёжнее, чем StorageStatsManager (который рассчитан на тома с
            // настоящим UUID, а не на FAT-серийник вроде "98F8-D065").
            try {
                Object pathObj = StorageVolume.class.getMethod("getPath").invoke(volume);
                if (pathObj != null) {
                    File mount = new File(pathObj.toString());
                    debugFile("прямой File-путь: " + mount + " exists=" + mount.exists());
                    if (mount.exists()) {
                        long free = mount.getFreeSpace();
                        Log.d(TAG_USB_FREE, "File.getFreeSpace() на " + mount + " = " + free);
                        debugFile("File.getFreeSpace() на " + mount + " = " + free);
                        if (free > 0) return free;
                    }
                }
            } catch (Throwable t) {
                debugFile("прямой File-путь не сработал: " + t);
            }

            // Попытка №2 — как раньше, StorageStatsManager по UUID (сработает только для томов с
            // настоящим UUID, не для съёмной FAT-флешки — см. комментарий выше; оставлено на случай
            // другого типа накопителя).
            String uuidStr = volume.getUuid(); // null для основной/эмулированной памяти
            UUID uuid = uuidStr != null ? UUID.fromString(uuidStr) : StorageManager.UUID_DEFAULT;
            StorageStatsManager ssm = (StorageStatsManager) getSystemService(Context.STORAGE_STATS_SERVICE);
            long free = ssm.getFreeBytes(uuid);
            Log.d(TAG_USB_FREE, "volume=" + volume + " uuid=" + uuid + " free=" + free);
            debugFile("volume=" + volume + " uuid=" + uuid + " free=" + free);
            return free;
        } catch (Throwable t) {
            Log.d(TAG_USB_FREE, "исключение: " + t, t);
            debugFile("исключение: " + t);
        }
        return -1;
    }

    private View buildRootCard(final File r) {
        View card = buildStorageCardShell(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDir(r);
            }
        });
        fillStorageCard((LinearLayout) card,
                isPrimaryRoot(r) ? R.drawable.ic_storage_internal : R.drawable.ic_storage_usb,
                rootShortLabel(r),
                String.format(T.t("%1$s свободно", "Boş yer: %1$s", "%1$s free"), fmtSize(r.getFreeSpace())));
        return card;
    }

    /** Общий каркас карточки тома (память/флешка) — общий для buildRootCard и buildUsbSafCard,
     *  вынесен (24.12.2026) вместе с переходом иконка+текст с вертикальной раскладки на
     *  горизонтальную (иконка слева, текст справа), чтобы не дублировать код дважды. */
    private View buildStorageCardShell(View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        int padH = dp(14);
        int padV = dp(10);
        card.setPadding(padH, padV, padH, padV);
        card.setBackground(UiStyle.volumetricDrawable(UiStyle.STORAGE_CARD_COLOR, dp(14), dp(1)));
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(4));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(onClick);
        return card;
    }

    /** Иконка слева + столбец (название/объём) справа, оба крупнее прежнего (24.12.2026, по
     *  просьбе Ceyhun — "иконку и надписи побольше, насколько позволяет высота плашек"). Раскладка
     *  горизонтальная ниже, чем была вертикальная (icon+label+sub друг под другом), поэтому запас
     *  по высоте для увеличения есть, карточка в итоге даже компактнее по вертикали. */
    private void fillStorageCard(LinearLayout card, int iconRes, String labelText, String subText) {
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int iconSize = dp(40);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.rightMargin = dp(12);
        card.addView(icon, iconLp);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        // Центрировать содержимое столбца по горизонтали (24.12.2026, по просьбе Ceyhun — раньше
        // текст был прижат к иконке/левому краю оставшейся ширины, а не по центру).
        textCol.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams textColLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        card.addView(textCol, textColLp);

        TextView label = new TextView(this);
        label.setText(labelText);
        label.setTextColor(Color.WHITE);
        label.setTypeface(label.getTypeface(), android.graphics.Typeface.BOLD);
        label.setTextSize(19);
        label.setGravity(Gravity.CENTER);
        textCol.addView(label);

        TextView sub = new TextView(this);
        sub.setText(subText);
        sub.setTextColor(Color.argb(220, 255, 255, 255));
        sub.setTextSize(15);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(2), 0, 0);
        textCol.addView(sub);
    }

    private void showDir(File dir) {
        atRootList = false;
        docMode = false;
        current = dir;
        setHereButtonEnabled(true);
        rootsScroll.setVisibility(View.GONE);
        pathLabel.setVisibility(View.GONE);
        listView.setVisibility(View.VISIBLE);
        buildBreadcrumbs(dir);

        shownDirs = new ArrayList<>();
        File[] kids = dir.listFiles();
        if (kids != null) {
            for (File k : kids) if (k.isDirectory() && !k.getName().startsWith(".")) shownDirs.add(k);
        }
        Collections.sort(shownDirs, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });

        listView.setAdapter(new DirRowAdapter());
    }

    /** Корень, под которым лежит dir (самый длинный совпадающий путь из roots), либо null. */
    private File ownerRoot(File dir) {
        File best = null;
        for (File r : roots) {
            if (dir.getAbsolutePath().equals(r.getAbsolutePath())
                    || dir.getAbsolutePath().startsWith(r.getAbsolutePath() + File.separator)) {
                if (best == null || r.getAbsolutePath().length() > best.getAbsolutePath().length()) best = r;
            }
        }
        return best;
    }

    private void buildBreadcrumbs(File dir) {
        breadcrumbRow.removeAllViews();
        breadcrumbScroll.setVisibility(View.VISIBLE);

        File owner = ownerRoot(dir);
        final List<File> chain = new ArrayList<>();
        if (owner != null) {
            chain.add(owner);
            String rel = dir.getAbsolutePath().substring(owner.getAbsolutePath().length());
            File acc = owner;
            for (String part : rel.split(File.separator)) {
                if (part.isEmpty()) continue;
                acc = new File(acc, part);
                chain.add(acc);
            }
        } else {
            chain.add(dir);
        }

        for (int i = 0; i < chain.size(); i++) {
            final File node = chain.get(i);
            boolean isRootSeg = owner != null && i == 0;
            TextView seg = new TextView(this);
            seg.setText(isRootSeg ? rootShortLabel(node) : node.getName());
            seg.setTextSize(14);
            boolean isLast = i == chain.size() - 1;
            seg.setTextColor(isLast ? Color.DKGRAY : getResources().getColor(android.R.color.holo_blue_dark));
            seg.setPadding(dp(2), dp(2), dp(2), dp(2));
            if (!isLast) {
                seg.setClickable(true);
                seg.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (roots.contains(node)) showRootList();
                        else showDir(node);
                    }
                });
            }
            breadcrumbRow.addView(seg);
            if (!isLast) {
                TextView sep = new TextView(this);
                sep.setText(" \u203A ");
                sep.setTextSize(14);
                sep.setTextColor(Color.GRAY);
                breadcrumbRow.addView(sep);
            }
        }
    }

    private void onEntryClicked(int position) {
        if (docMode) {
            if (position == 0) {
                if (docStack.size() <= 1) {
                    docMode = false;
                    showRootList();
                } else {
                    docStack.remove(docStack.size() - 1);
                    docNameStack.remove(docNameStack.size() - 1);
                    showDocDir();
                }
                return;
            }
            DocEntry kid = shownDocDirs.get(position - 1);
            docStack.add(kid.uri);
            docNameStack.add(kid.name);
            showDocDir();
            return;
        }

        if (position == 0) {
            // ".." — назад: если текущая папка сама является одним из корней, уходим к списку корней
            if (roots.contains(current)) {
                showRootList();
            } else {
                File parent = current.getParentFile();
                if (parent == null) showRootList();
                else showDir(parent);
            }
            return;
        }
        File kid = shownDirs.get(position - 1);
        showDir(kid);
    }

    /** Строка списка: иконка + имя + шеврон (кроме ".." — там без шеврона). Работает как для
     *  File-режима (shownDirs), так и для SAF-режима (shownDocDirs), в зависимости от docMode. */
    private class DirRowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return (docMode ? shownDocDirs.size() : shownDirs.size()) + 1;
        }

        @Override
        public Object getItem(int position) {
            if (position == 0) return null;
            return docMode ? shownDocDirs.get(position - 1) : shownDirs.get(position - 1);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row = new LinearLayout(FolderPickerActivity.this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            int vpad = dp(12), hpad = dp(8);
            row.setPadding(hpad, vpad, hpad, vpad);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onEntryClicked(position);
                }
            });

            TextView icon = new TextView(FolderPickerActivity.this);
            icon.setTextSize(18);
            icon.setPadding(0, 0, dp(10), 0);

            TextView name = new TextView(FolderPickerActivity.this);
            name.setTextSize(17);

            boolean isBack = position == 0;
            icon.setText(isBack ? "\u2B06\uFE0F" : "\uD83D\uDCC1");
            String entryName = isBack ? null
                    : (docMode ? shownDocDirs.get(position - 1).name : shownDirs.get(position - 1).getName());
            name.setText(isBack
                    ? T.t(".. (назад)", ".. (geriyə)", ".. (back)")
                    : entryName);

            row.addView(icon);
            row.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            if (!isBack) {
                TextView chevron = new TextView(FolderPickerActivity.this);
                chevron.setText("\u203A");
                chevron.setTextSize(16);
                chevron.setTextColor(Color.GRAY);
                row.addView(chevron);
            }

            return row;
        }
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

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
