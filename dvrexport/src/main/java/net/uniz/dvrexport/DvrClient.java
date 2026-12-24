package net.uniz.dvrexport;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Клиент HTTP+JSON API видеорегистратора (дешборда), целиком на голом {@link Socket}.
 * <p>
 * Это не HttpURLConnection: тот метод подтверждённо не работает с этим сервером на реальной
 * магнитоле (успешный statue:0, но всегда пустой data:[] — см. docs/CAR-FINDINGS.md, раздел K).
 * Нынешний метод — тот же самый, что проверен в dvrtest 2026-12-22 (raw Socket, тело читается
 * строго по Content-Length, без ожидания закрытия соединения сервером).
 */
final class DvrClient {
    // Реальный адрес модуля регистратора на магнитоле — значение по умолчанию.
    static final String DEFAULT_HOST = "192.168.3.101";
    static final int DEFAULT_JSON_PORT = 7788;
    static final int DEFAULT_FILE_PORT = 80;

    // Не final — можно переключить на мок-сервер (тел./эмулятор) без пересборки APK,
    // см. ServerSettingsActivity. filePath/thumbnailPath, которые отдаёт сервер, уже содержат
    // свой полный адрес (http://...), так что этот HOST/порт влияют только на сам getFileList.
    private static final String PREFS_NAME = "dvr_server";
    static String HOST = DEFAULT_HOST;
    static int JSON_PORT = DEFAULT_JSON_PORT;
    static int FILE_PORT = DEFAULT_FILE_PORT;

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 20000;

    // Подтверждено фото экрана заводского приложения 2026-12-22: в штатном интерфейсе реально
    // существует ровно три вкладки — 循环视频 (циклическая), 紧急视频 (экстренная), 图片 (фото).
    // DIR_DAS/DIR_CAM ниже — были моей собственной догадкой по шаблону "0,1,2,3,4 подряд" и
    // обрывку "NOR/EVT/PHO/ADS" из более ранних находок, НЕ подтверждены декомпиляцией и не
    // существуют как отдельная папка на экране — оставлены в коде закомментированными для
    // памяти, но из allDirTypes() убраны, кнопок для них в приложении больше нет.
    static final int DIR_PHOTO = 0;
    static final int DIR_CYCLE = 1;       // обычная (кольцевая) запись — 循环视频, dirType=1 подтверждён декомпиляцией
    static final int DIR_EMERGENCY = 2;   // экстренная — 紧急视频, реально существует на экране, но номер dirType=2 не подтверждён декомпиляцией
    // static final int DIR_DAS = 3;      // не существует как отдельная папка — убрано 2026-12-22
    // static final int DIR_CAM = 4;      // не существует как отдельная папка — убрано 2026-12-22

    private static final int FILE_TYPE_VIDEO = 0;
    private static final int FILE_TYPE_PHOTO = 2;
    static final int CHANNEL_ALL = 5;

    // Подтверждено бисекцией 2026-12-22: pageSize<=134 работает, pageSize=137 и выше валит сервер
    // в 500 Internal Server Error (см. docs/CAR-FINDINGS.md). Берём с запасом ниже порога и
    // листаем через index, а не одним гигантским запросом.
    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 50; // защитный потолок — 5000 файлов на категорию

    private DvrClient() {
    }

    /** Вызывать один раз при старте приложения — подхватить сохранённый адрес сервера (если менялся). */
    static void loadServerFromPrefs(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        HOST = p.getString("host", DEFAULT_HOST);
        JSON_PORT = p.getInt("jsonPort", DEFAULT_JSON_PORT);
        FILE_PORT = p.getInt("filePort", DEFAULT_FILE_PORT);
    }

    static void setServer(Context ctx, String host, int jsonPort, int filePort) {
        HOST = host;
        JSON_PORT = jsonPort;
        FILE_PORT = filePort;
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putString("host", host).putInt("jsonPort", jsonPort).putInt("filePort", filePort).apply();
    }

    static boolean isDefaultServer() {
        return DEFAULT_HOST.equals(HOST) && JSON_PORT == DEFAULT_JSON_PORT && FILE_PORT == DEFAULT_FILE_PORT;
    }

    static String dirTypeName(int t) {
        switch (t) {
            case DIR_PHOTO:
                return T.t("Фото", "Foto", "Photos");
            case DIR_CYCLE:
                return T.t("Обычные видео", "Adi videolar", "Regular videos");
            case DIR_EMERGENCY:
                return T.t("Защищённые видео (удар/SOS)", "Qorunan videolar (zərbə/SOS)",
                        "Protected videos (impact/SOS)");
            default:
                return String.format(T.t("Тип %1$d", "%1$d növü", "Type %1$d"), t);
        }
    }

    static int[] allDirTypes() {
        return new int[]{DIR_CYCLE, DIR_EMERGENCY, DIR_PHOTO};
    }

    static final class FileInfo {
        String id = "";
        String fileName = "";
        String thumbnailPath = "";
        String filePath = "";
        long fileSize;
        int dirType;
        int fileType;
        int channel;
        long createTime; // epoch millis
    }

    static final class ListResult {
        boolean ok;
        String error;
        int dirType;
        String message = "";
        int returnFileNum;
        int totalFileNum;
        final List<FileInfo> files = new ArrayList<>();
    }

    /**
     * EndDate = конец текущих суток (23:59:59), а НЕ "сейчас" и НЕ произвольно далёкое будущее —
     * с "сейчас"/далёким будущим сервер молча отдаёт statue:0, data:[] (см. раздел Q находок).
     */
    private static String endOfToday() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + " 23:59:59";
    }

    /** Листает getFileList (index=0,1,2…) пока сервер отдаёт полные страницы. */
    static ListResult getAllFiles(int dirType) {
        ListResult all = new ListResult();
        all.dirType = dirType;
        all.ok = true;
        int index = 0;
        for (int page = 0; page < MAX_PAGES; page++) {
            ListResult r = getFileList(dirType, index, PAGE_SIZE);
            if (!r.ok) {
                if (page == 0) return r; // первая страница упала — отдаём ошибку как есть
                break; // уже что-то собрали — не теряем это из-за сбоя на следующей странице
            }
            all.files.addAll(r.files);
            all.returnFileNum += r.returnFileNum;
            // totalFileNum в ответе сервера — НЕ абсолютный итог по категории (это было неверное
            // предположение), а "сколько файлов осталось начиная с этого index" (убывающий
            // счётчик): на скриншотах 282 файла дали totalFileNum=82 на последней странице
            // (index=2), 250 файлов дали 50 — в обоих случаях 82=282-200, 50=250-200, то есть
            // index*PAGE_SIZE + totalFileNum. Исправлено — восстанавливаем настоящий итог именно
            // так, а не просто берём последнее totalFileNum как есть.
            all.totalFileNum = index * PAGE_SIZE + r.totalFileNum;
            all.message = r.message;
            if (r.returnFileNum < PAGE_SIZE) break; // последняя страница
            index++;
        }
        return all;
    }

    /** Один блокирующий HTTP-вызов — всегда вне UI-потока. */
    static ListResult getFileList(int dirType, int index, int pageSize) {
        ListResult r = new ListResult();
        r.dirType = dirType;
        try {
            JSONObject req = new JSONObject();
            JSONObject dateScope = new JSONObject();
            dateScope.put("StartDate", "1970-01-01 08:00:00");
            dateScope.put("EndDate", endOfToday());
            req.put("dateScope", dateScope);
            req.put("index", index);
            req.put("pageSize", pageSize);
            req.put("dirType", dirType);
            req.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            req.put("channel", CHANNEL_ALL);

            String body = rawPost(HOST, JSON_PORT, "/getFileList", req.toString());
            JSONObject resp = new JSONObject(body);
            r.message = resp.optString("message", "");
            r.returnFileNum = resp.optInt("returnFileNum", 0);
            r.totalFileNum = resp.optInt("totalFileNum", 0);
            JSONArray dates = resp.optJSONArray("data");
            if (dates != null) {
                for (int i = 0; i < dates.length(); i++) {
                    JSONObject dateGroup = dates.getJSONObject(i);
                    JSONArray files = dateGroup.optJSONArray("file");
                    if (files == null) continue;
                    for (int j = 0; j < files.length(); j++) {
                        JSONObject f = files.getJSONObject(j);
                        FileInfo fi = new FileInfo();
                        fi.id = f.optString("id", "");
                        fi.fileName = f.optString("fileName", "file_" + i + "_" + j);
                        fi.thumbnailPath = f.optString("thumbnailPath", "");
                        fi.filePath = f.optString("filePath", "");
                        fi.fileSize = f.optLong("fileSize", 0);
                        fi.dirType = f.optInt("dirType", dirType);
                        fi.fileType = f.optInt("fileType", 0);
                        fi.channel = f.optInt("channel", 0);
                        fi.createTime = f.optLong("createTime", 0) * 1000L;
                        r.files.add(fi);
                    }
                }
            }
            r.ok = true;
        } catch (Throwable t) {
            r.ok = false;
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return r;
    }

    private static String rawPost(String host, int port, String path, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);

            StringBuilder req = new StringBuilder();
            req.append("POST ").append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append(':').append(port).append("\r\n");
            req.append("Content-Type: application/json; charset=utf-8\r\n");
            req.append("Content-Length: ").append(body.length).append("\r\n");
            req.append("Connection: close\r\n");
            req.append("\r\n");
            OutputStream os = socket.getOutputStream();
            os.write(req.toString().getBytes(StandardCharsets.US_ASCII));
            os.write(body);
            os.flush();

            InputStream in = socket.getInputStream();
            String headerText = readHeaders(in);
            long contentLength = parseContentLength(headerText);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            if (contentLength >= 0) {
                long remaining = contentLength;
                while (remaining > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n == -1) break;
                    out.write(buf, 0, n);
                    remaining -= n;
                }
            } else {
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static String readHeaders(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int state = 0;
        while (state < 4) {
            int b = in.read();
            if (b == -1) throw new IOException("сервер закрыл соединение до конца заголовков");
            buf.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = (b == '\r') ? 1 : 0;
        }
        return new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static long parseContentLength(String headerText) {
        for (String line : headerText.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("content-length")) {
                try {
                    return Long.parseLong(line.substring(colon + 1).trim());
                } catch (NumberFormatException ignored) {
                    return -1;
                }
            }
        }
        return -1;
    }

    interface Progress {
        void onProgress(long written, long total);
    }

    /** Качает содержимое URL целиком в память — для маленьких миниатюр (thumbnailPath). */
    static byte[] fetchBytes(String urlStr) throws IOException {
        URL u = new URL(urlStr.startsWith("http") ? urlStr : "http://" + HOST + ":" + FILE_PORT + urlStr);
        String host = u.getHost();
        int port = u.getPort() > 0 ? u.getPort() : FILE_PORT;
        String path = u.getFile();

        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);

            StringBuilder req = new StringBuilder();
            req.append("GET ").append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append(':').append(port).append("\r\n");
            req.append("Connection: close\r\n");
            req.append("\r\n");
            OutputStream os = socket.getOutputStream();
            os.write(req.toString().getBytes(StandardCharsets.US_ASCII));
            os.flush();

            InputStream in = socket.getInputStream();
            String headerText = readHeaders(in);
            long contentLength = parseContentLength(headerText);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            if (contentLength >= 0) {
                long remaining = contentLength;
                while (remaining > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n == -1) break;
                    out.write(buf, 0, n);
                    remaining -= n;
                }
            } else {
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** Прямой GET по filePath (порт 80) — приложение сидит в той же сети, что и модуль. */
    static void download(FileInfo file, File dest, Progress progress) throws IOException {
        if (file.filePath == null || file.filePath.isEmpty()) throw new IOException("у файла нет filePath");
        downloadGet(file.filePath, dest, progress);
    }

    /**
     * То же, что {@link #download}, но пишет в произвольный OutputStream вместо java.io.File —
     * для сохранения на USB-флешку через SAF (ContentResolver.openOutputStream на content:// URI,
     * см. MainActivity.downloadSelectedToDoc), где готового File-назначения нет. Переиспользует
     * тот же туннель, что и {@link #openStream}, вместо дублирования сокет-логики.
     */
    static void downloadToStream(FileInfo file, OutputStream out, Progress progress) throws IOException {
        if (file.filePath == null || file.filePath.isEmpty()) throw new IOException("у файла нет filePath");
        RemoteStream rs = openStream(file.filePath);
        try {
            byte[] buf = new byte[65536];
            long written = 0;
            long contentLength = rs.contentLength;
            if (contentLength >= 0) {
                long remaining = contentLength;
                while (remaining > 0) {
                    int n = rs.in.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n == -1) break;
                    out.write(buf, 0, n);
                    written += n;
                    remaining -= n;
                    if (progress != null) progress.onProgress(written, contentLength);
                }
            } else {
                int n;
                while ((n = rs.in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    written += n;
                    if (progress != null) progress.onProgress(written, -1);
                }
            }
        } finally {
            rs.close();
        }
    }

    /**
     * Открытое соединение с регистратором, из которого можно читать тело файла напрямую —
     * для "Отправить на телефон" без промежуточного сохранения на магнитоле (чистый туннель
     * регистратор → магнитола → телефон). Вызывающий код обязан вызвать {@link #close()} после
     * того, как дочитал до конца (или прервался из-за ошибки).
     */
    static final class RemoteStream {
        final Socket socket;
        final InputStream in;
        final long contentLength; // -1, если сервер не прислал Content-Length

        RemoteStream(Socket socket, InputStream in, long contentLength) {
            this.socket = socket;
            this.in = in;
            this.contentLength = contentLength;
        }

        void close() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * Открывает GET-соединение к filePath и возвращает поток тела ответа как есть, БЕЗ чтения
     * его в файл или в память — байты читаются вызывающим кодом по мере необходимости (для
     * потоковой раздачи телефону через {@link SendToPhoneServer}).
     */
    static RemoteStream openStream(String filePath) throws IOException {
        if (filePath == null || filePath.isEmpty()) throw new IOException("у файла нет filePath");
        URL u = new URL(filePath.startsWith("http") ? filePath : "http://" + HOST + ":" + FILE_PORT + filePath);
        String host = u.getHost();
        int port = u.getPort() > 0 ? u.getPort() : FILE_PORT;
        String path = u.getFile();

        Socket socket = new Socket();
        boolean ok = false;
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);

            StringBuilder req = new StringBuilder();
            req.append("GET ").append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append(':').append(port).append("\r\n");
            req.append("Connection: close\r\n");
            req.append("\r\n");
            OutputStream os = socket.getOutputStream();
            os.write(req.toString().getBytes(StandardCharsets.US_ASCII));
            os.flush();

            InputStream in = socket.getInputStream();
            String headerText = readHeaders(in);
            long contentLength = parseContentLength(headerText);
            RemoteStream rs = new RemoteStream(socket, in, contentLength);
            ok = true;
            return rs;
        } finally {
            if (!ok) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    static void downloadGet(String filePath, File dest, Progress progress) throws IOException {
        URL u = new URL(filePath.startsWith("http") ? filePath : "http://" + HOST + ":" + FILE_PORT + filePath);
        String host = u.getHost();
        int port = u.getPort() > 0 ? u.getPort() : FILE_PORT;
        String path = u.getFile();

        Socket socket = new Socket();
        File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);

            StringBuilder req = new StringBuilder();
            req.append("GET ").append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append(':').append(port).append("\r\n");
            req.append("Connection: close\r\n");
            req.append("\r\n");
            OutputStream os = socket.getOutputStream();
            os.write(req.toString().getBytes(StandardCharsets.US_ASCII));
            os.flush();

            InputStream in = socket.getInputStream();
            String headerText = readHeaders(in);
            long contentLength = parseContentLength(headerText);

            FileOutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[65536];
            long written = 0;
            try {
                if (contentLength >= 0) {
                    long remaining = contentLength;
                    while (remaining > 0) {
                        int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                        if (n == -1) break;
                        out.write(buf, 0, n);
                        written += n;
                        remaining -= n;
                        if (progress != null) progress.onProgress(written, contentLength);
                    }
                } else {
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        written += n;
                        if (progress != null) progress.onProgress(written, -1);
                    }
                }
            } finally {
                out.close();
            }
            if (!tmp.renameTo(dest)) {
                throw new IOException("скачано, но не удалось переименовать " + tmp.getName() + " -> " + dest.getName());
            }
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
            if (tmp.exists()) //noinspection ResultOfMethodCallIgnored
                tmp.delete();
        }
    }
}
