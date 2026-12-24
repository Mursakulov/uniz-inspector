package net.uniz.dvrexport;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Process;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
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

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Свой мини-проводник по папкам — системный SAF-пикер на этой магнитоле бросает на домашний
 * экран (см. docs/DVREXPORT-SPEC.md, раздел "Сохранить"), поэтому папку назначения пользователь
 * выбирает здесь, в момент нажатия "Сохранить", а не заранее одной строкой над списком.
 *
 * Редизайн 24.12.2026 (по пожеланиям Ceyhun — "красивый, дружелюбный проводник, как в CX
 * Explorer/Google Files"): корни хранилища показаны объёмными карточками (та же формула заливки,
 * что и кнопки категорий на главном экране — см. UiStyle) со свободным местом вместо голого
 * списка путей; при просмотре папок — хлебные крошки сверху вместо одной длинной строки пути;
 * строки списка — иконка + имя + шеврон вместо голого текста.
 */
public class FolderPickerActivity extends Activity {
    public static final String EXTRA_RESULT_PATH = "result_path";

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
        title.setTextSize(18);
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
        pathLabel.setTextSize(13);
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
        hereButton.setTextColor(Color.WHITE);
        hereButton.setTypeface(hereButton.getTypeface(), android.graphics.Typeface.BOLD);
        hereButton.setBackground(UiStyle.volumetricDrawable(UiStyle.STORAGE_CARD_COLOR, dp(14), dp(1)));
        if (Build.VERSION.SDK_INT >= 21) hereButton.setElevation(dp(8));
        setHereButtonEnabled(false);
        hereButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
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

        buildRoots();
        showRootList();
        showDiagnostics(); // ВРЕМЕННО (24.12.2026): живой тест доступа к флешке из нашего
        // процесса — группы CX Explorer (3003/9997/20046/50046, без media_rw=1023) из adb
        // не объясняют, почему он видит флешку, а мы нет; смотрим то же самое у себя.
        // Убрать этот вызов, когда разберёмся с флешкой.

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

    /**
     * Было (баг, тест в машине 23.12, b103): стартовым "корнем" жёстко задавался
     * Environment.getExternalStoragePublicDirectory(DIRECTORY_DOWNLOADS) — пользователю сразу
     * показывали подпапку Download, а не корень накопителя, и флешка не находилась вовсе (поиск
     * шёл только через StorageManager.getStorageVolumes() + приватный StorageVolume.getPath()
     * через рефлексию — на этой кастомной прошивке Android 9 это либо тихо падает, либо не видит
     * смонтированную флешку).
     *
     * Требование Ceyhun: максимально широкий доступ ко всей файловой системе устройства, включая
     * любые подключённые накопители, без искусственных ограничений на стартовую точку. Основной
     * механизм теперь — getExternalFilesDirs(null): этот системный метод даёт app-specific папку
     * приложения НА КАЖДОМ смонтированном томе (внутренняя память + любая флешка/SD), не требуя
     * вообще никаких доп. разрешений, и на Android 9 (в отличие от StorageVolume.getPath())
     * работает надёжно даже на нестандартных прошивках. Поднимаемся от
     * ".../<корень_тома>/Android/data/<package>/files" на 4 уровня вверх — получаем настоящий
     * корень тома. Старый путь через StorageManager/StorageVolume оставлен как дополнительная
     * попытка (вдруг добавит том, которого нет в getExternalFilesDirs на какой-то прошивке).
     */

    /**
     * ВРЕМЕННО (24.12.2026): диалог с реальным результатом доступа к флешке из ПРОЦЕССА
     * НАШЕГО приложения — группы процесса (adb shell даёт группы adb, не наши) и
     * exists/isDirectory/canRead/list() по каждому известному пути. Декомпиляция CX
     * Explorer показала его реальные группы в рантайме (3003/9997/20046/50046, без
     * media_rw=1023) — то есть обычные группы доступа к хранилищу по UID приложения, не
     * что-то специальное. Значит гипотеза про GID-стену неверна, и единственный способ
     * узнать правду — посмотреть то же самое у себя, а не гадать дальше.
     */
    private void showDiagnostics() {
        StringBuilder sb = new StringBuilder();
        sb.append("PID=").append(Process.myPid())
                .append("  UID=").append(Process.myUid()).append('\n');
        try {
            BufferedReader br = new BufferedReader(new FileReader("/proc/self/status"));
            String line;
            while ((line = br.readLine()) != null) {
                if (line.startsWith("Groups:")) {
                    sb.append(line.trim()).append('\n');
                    break;
                }
            }
            br.close();
        } catch (Throwable t) {
            sb.append("Groups: <ошибка: ").append(t).append(">\n");
        }
        sb.append('\n');

        String[] probe = {
                "/storage/udisk", "/storage/udisk1", "/storage/udisk2",
                "/mnt/media_rw/udisk", "/mnt/media_rw/udisk1", "/mnt/media_rw/udisk2",
        };
        for (String p : probe) {
            File f = new File(p);
            boolean ex = f.exists();
            boolean dir = ex && f.isDirectory();
            boolean canRead = ex && f.canRead();
            String[] list = canRead ? f.list() : null;
            sb.append(p).append('\n')
                    .append("  exists=").append(ex)
                    .append(" dir=").append(dir)
                    .append(" canRead=").append(canRead)
                    .append(" list=").append(list == null ? "null" : (list.length + " шт."))
                    .append('\n');
        }

        TextView tv = new TextView(this);
        tv.setText(sb.toString());
        tv.setTextIsSelectable(true);
        tv.setTextSize(12);
        int pad = dp(16);
        tv.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle("Диагностика флешки (временно)")
                .setView(tv)
                .setPositiveButton("OK", null)
                .setNeutralButton("Запросить доступ (SAF)", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dialog, int which) {
                        requestSafAccessToRemovableVolume();
                    }
                })
                .show();
    }

    private static final int REQ_SAF_ACCESS = 4242;

    /**
     * ВРЕМЕННО (24.12.2026): отдельная, более узкая проверка, чем общий SAF-chooser
     * ("открыть/поделиться файлом"), про который уже было известно, что он на этой
     * магнитоле бросает на домашний экран (см. класс-комментарий вверху файла). Здесь —
     * именно разовый системный запрос доступа К ТОМУ через
     * StorageVolume.createAccessIntent(), а не общий chooser. Раньше не проверялось,
     * падает ли конкретно этот экран так же — тест покажет прямо здесь, в машине.
     */
    private void requestSafAccessToRemovableVolume() {
        if (Build.VERSION.SDK_INT < 26) {
            Toast.makeText(this, "SDK " + Build.VERSION.SDK_INT + " < 26 — createAccessIntent() недоступен", Toast.LENGTH_LONG).show();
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
            if (target == null) {
                Toast.makeText(this, "Съёмный том не найден через getStorageVolumes()", Toast.LENGTH_LONG).show();
                return;
            }
            Intent intent = target.createAccessIntent(null);
            if (intent == null) {
                Toast.makeText(this, "createAccessIntent() вернул null", Toast.LENGTH_LONG).show();
                return;
            }
            startActivityForResult(intent, REQ_SAF_ACCESS);
        } catch (Throwable t) {
            Toast.makeText(this, "Ошибка: " + t, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_SAF_ACCESS) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Toast.makeText(this, "SAF дал доступ: " + data.getData(), Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(this, "SAF вернулся: resultCode=" + resultCode + " (data=" + data + ")", Toast.LENGTH_LONG).show();
            }
        }
    }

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

        // Флешка в пользовательский USB-порт: подтверждено в реальном тесте в машине
        // (24.12.2026, adb exec-out cat /proc/mounts) — эта прошивка монтирует её как
        // /mnt/media_rw/udisk (vfat), с публичным симлинком /storage/udisk -> .../udisk.
        // getExternalFilesDirs()/StorageManager её не находят вообще (подтверждено —
        // StorageManager.getStorageVolumes() видит только /storage/emulated/0, см.
        // docs/CAR-FINDINGS.md, раздел L), хотя сторонние файловые менеджеры (CX Explorer,
        // Google Files) её видят — значит доступ на уровне ФС для обычных приложений открыт
        // (WRITE/READ_EXTERNAL_STORAGE + requestLegacyExternalStorage у нас уже есть), просто
        // нужно знать конкретный путь и проверять его вручную, как делают эти менеджеры.
        // "udisk"/"udisk1"/"udisk2" — то же шаблонное имя, что и в декомпилированном заводском
        // FileScanner.java (для нескольких накопителей, если их когда-то подключат больше
        // одного). canRead(), а не только exists() — на этой прошивке есть пути, которые
        // exists()==true, но реально нечитаемы без root (см. /mnt/media_rw/udisk_dvr).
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

        // Совсем крайний случай (ни один из способов выше ничего не нашёл) — хотя бы основная
        // внутренняя память, чтобы проводник не остался полностью пустым.
        if (roots.isEmpty()) {
            File primary = Environment.getExternalStorageDirectory();
            if (primary != null) roots.add(primary);
        }

        // ВРЕМЕННО для теста редизайна 24.12.2026 (по просьбе Ceyhun — увидеть сетку из двух
        // карточек без физически подключённой флешки). Не настоящий съёмный накопитель, просто
        // записываемая папка внутри песочницы приложения. Убрать перед финальной сборкой для
        // магнитолы (или когда реальная флешка будет под рукой для настоящего теста).
        if (DEBUG_EMULATE_SECOND_ROOT) {
            File fake = getExternalCacheDir();
            if (fake != null) {
                fake = new File(fake, "fake_flash_drive_test");
                if (fake.exists() || fake.mkdirs()) roots.add(fake);
            }
        }
    }

    private static final boolean DEBUG_EMULATE_SECOND_ROOT = false;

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
     * рецензентом внутри длинной строки списка (просто без эмодзи, двоеточия и пути). */
    private String rootShortLabel(File r) {
        return isPrimaryRoot(r)
                ? T.t("Внутр. память", "Daxili yaddaş", "Internal storage")
                : T.t("Флешка", "Xarici yaddaş", "Flash drive");
    }

    private void showRootList() {
        atRootList = true;
        current = null;
        setHereButtonEnabled(false);
        breadcrumbScroll.setVisibility(View.GONE);
        pathLabel.setVisibility(View.VISIBLE);
        pathLabel.setText(T.t("Выберите внутреннюю память или флешку", "Daxili yaddaşı və ya fleş kartı seçin", "Choose internal storage or a flash drive"));
        listView.setVisibility(View.GONE);
        rootsScroll.setVisibility(View.VISIBLE);
        buildRootCards();
    }

    private void buildRootCards() {
        rootsColumn.removeAllViews();
        int gap = dp(8);
        for (int i = 0; i < roots.size(); i += 2) {
            LinearLayout rowLayout = new LinearLayout(this);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (i > 0) rowLp.topMargin = gap;

            final File r1 = roots.get(i);
            View card1 = buildRootCard(r1);
            LinearLayout.LayoutParams lp1 = (i + 1 < roots.size())
                    ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    : new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLayout.addView(card1, lp1);

            if (i + 1 < roots.size()) {
                View card2 = buildRootCard(roots.get(i + 1));
                LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                lp2.leftMargin = gap;
                rowLayout.addView(card2, lp2);
            }
            rootsColumn.addView(rowLayout, rowLp);
        }
    }

    private View buildRootCard(final File r) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = dp(14);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(UiStyle.volumetricDrawable(UiStyle.STORAGE_CARD_COLOR, dp(14), dp(1)));
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(dp(4));
        card.setClickable(true);
        card.setFocusable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDir(r);
            }
        });

        ImageView icon = new ImageView(this);
        icon.setImageResource(isPrimaryRoot(r) ? R.drawable.ic_storage_internal : R.drawable.ic_storage_usb);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(28));
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(icon, iconLp);

        TextView label = new TextView(this);
        label.setText(rootShortLabel(r));
        label.setTextColor(Color.WHITE);
        label.setTypeface(label.getTypeface(), android.graphics.Typeface.BOLD);
        label.setTextSize(14);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, dp(4), 0, 0);
        card.addView(label);

        TextView sub = new TextView(this);
        sub.setText(String.format(T.t("%1$s свободно", "Boş yer: %1$s", "%1$s free"), fmtSize(r.getFreeSpace())));
        sub.setTextColor(Color.argb(220, 255, 255, 255));
        sub.setTextSize(11);
        sub.setGravity(Gravity.CENTER);
        card.addView(sub);

        return card;
    }

    private void showDir(File dir) {
        atRootList = false;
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
            seg.setTextSize(12);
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
                sep.setTextSize(12);
                sep.setTextColor(Color.GRAY);
                breadcrumbRow.addView(sep);
            }
        }
    }

    private void onEntryClicked(int position) {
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

    /** Строка списка: иконка + имя + шеврон (кроме ".." — там без шеврона). */
    private class DirRowAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shownDirs.size() + 1;
        }

        @Override
        public Object getItem(int position) {
            return position == 0 ? null : shownDirs.get(position - 1);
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
            name.setTextSize(15);

            boolean isBack = position == 0;
            icon.setText(isBack ? "\u2B06\uFE0F" : "\uD83D\uDCC1");
            name.setText(isBack
                    ? T.t(".. (назад)", ".. (geriyə)", ".. (back)")
                    : shownDirs.get(position - 1).getName());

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
