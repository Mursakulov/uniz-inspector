package net.uniz.dvrtest;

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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Маленький тестовый клиент — целиком на голом {@link Socket}, без HttpURLConnection.
 * Это ровно метод, подтверждённый рабочим 2026-12-21 через adb-forward + nc-relay (байт в байт,
 * 189 338 545 Б за 11.9с) и затем перенесённый в Inspector/DvrClient в виде двух версий:
 * v1 (ждать EOF после "Connection: close") — сервер порта 7788 этот заголовок игнорирует и
 * соединение не закрывает, получили SocketTimeoutException;
 * v2 (эта) — читать тело строго по Content-Length, не дожидаясь, чтобы сервер сам закрыл сокет.
 * <p>
 * Это приложение — чистый, отдельный от Inspector тест: та же голая механика, без истории
 * прежних попыток и легаси-кода, специально чтобы изолированно проверить на магнитоле, как
 * установленное стороннее приложение (не adb shell, не root) разговаривает с модулем
 * регистратора по сети.
 */
final class DvrTestClient {
    static final String HOST = "192.168.3.101";
    static final int JSON_PORT = 7788;

    /**
     * EndDate = конец текущих суток (23:59:59), а НЕ "сейчас" и НЕ произвольно далёкое будущее.
     * Подтверждено в машине 2026-12-22: с EndDate="сейчас" (секундная точность) или далёким
     * будущим (2099-...) сервер молча отдаёт statue:0, data:[] — валидный "успех", но пусто.
     * С EndDate = конец сегодняшнего дня сервер вернул реальный список (returnFileNum:30).
     * См. docs/CAR-FINDINGS.md, раздел Q.
     */
    static String endOfToday() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()) + " 23:59:59";
    }
    static final int FILE_PORT = 80;

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 20000;

    static final int DIR_PHOTO = 0;
    static final int DIR_CYCLE = 1;
    static final int DIR_EMERGENCY = 2;
    static final int DIR_DAS = 3;
    static final int DIR_CAM = 4;
    private static final int FILE_TYPE_VIDEO = 0;
    private static final int FILE_TYPE_PHOTO = 2;
    static final int CHANNEL_ALL = 5;

    private DvrTestClient() {
    }

    static String dirTypeName(int t) {
        switch (t) {
            case DIR_PHOTO: return "Фото";
            case DIR_CYCLE: return "Обычная";
            case DIR_EMERGENCY: return "Экстренная";
            case DIR_DAS: return "ДАС";
            case DIR_CAM: return "Камера";
            default: return "тип " + t;
        }
    }

    static int[] allDirTypes() {
        return new int[]{DIR_CYCLE, DIR_EMERGENCY, DIR_DAS, DIR_CAM, DIR_PHOTO};
    }

    static final class JsonResult {
        String rawRequest = "";
        String rawResponse = "";
        String error = "";
    }

    /** POST /getFileList на порт 7788 — голый сокет, тело читаем строго по Content-Length. */
    static JsonResult getFileList(int dirType) {
        return getFileList(dirType, CHANNEL_ALL);
    }

    /**
     * 2026-12-21: пробуем разные значения channel. Раньше всегда слали channel=5 ("все каналы",
     * наше собственное предположение) — ни разу не получили ни одного файла ни по одной категории,
     * хотя файл за сегодня точно есть на диске (/tmp/mmc01/NOR/...). Гипотеза: сервер не понимает
     * "channel=5" как спец-значение "всё", а ищет буквально канал №5, которого нет — и честно
     * отвечает "успех, 0 файлов". Проверяем channel=0.
     */
    static JsonResult getFileList(int dirType, int channel) {
        JsonResult r = new JsonResult();
        try {
            JSONObject req = new JSONObject();
            JSONObject dateScope = new JSONObject();
            dateScope.put("StartDate", "1970-01-01 08:00:00");
            dateScope.put("EndDate", endOfToday());
            req.put("dateScope", dateScope);
            req.put("index", 0);
            req.put("pageSize", 30);
            req.put("dirType", dirType);
            req.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            req.put("channel", channel);
            r.rawRequest = req.toString();
            r.rawResponse = rawPost(HOST, JSON_PORT, "/getFileList", r.rawRequest);
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return r;
    }

    /** Один файл из ответа getFileList — то, что нужно, чтобы показать его в списке и скачать. */
    static final class FileEntry {
        String fileName = "";
        String filePath = "";    // готовая полная ссылка на скачивание (сервер отдаёт сам)
        String thumbnailPath = "";
        long fileSize;
        long createTime;         // unix-секунды
        String date = "";        // дата из группировки ответа ("YYYY-MM-DD")
    }

    static final class FileListResult {
        String rawRequest = "";
        String rawResponse = "";
        String error = "";
        int returnFileNum;
        int totalFileNum;
        final List<FileEntry> entries = new ArrayList<>();
    }

    /**
     * 2026-12-22: то же самое, что getFileList(), но с разобранным JSON — чтобы показать список
     * в приложении как файловый менеджер (имя/размер/дата, кнопка "Скачать"), а не как сырой текст.
     * См. docs/CAR-FINDINGS.md, разделы Q/R — обязательные StartDate=08:00:00 и EndDate=конец суток.
     */
    static FileListResult getFileListParsed(int dirType, int channel, int pageSize) {
        FileListResult r = new FileListResult();
        try {
            JSONObject req = new JSONObject();
            JSONObject dateScope = new JSONObject();
            dateScope.put("StartDate", "1970-01-01 08:00:00");
            dateScope.put("EndDate", endOfToday());
            req.put("dateScope", dateScope);
            req.put("index", 0);
            req.put("pageSize", pageSize);
            req.put("dirType", dirType);
            req.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            req.put("channel", channel);
            r.rawRequest = req.toString();
            r.rawResponse = rawPost(HOST, JSON_PORT, "/getFileList", r.rawRequest);

            JSONObject resp = new JSONObject(r.rawResponse);
            r.returnFileNum = resp.optInt("returnFileNum", 0);
            r.totalFileNum = resp.optInt("totalFileNum", 0);
            JSONArray dates = resp.optJSONArray("data");
            if (dates != null) {
                for (int i = 0; i < dates.length(); i++) {
                    JSONObject dateGroup = dates.getJSONObject(i);
                    String date = dateGroup.optString("date", "");
                    JSONArray files = dateGroup.optJSONArray("file");
                    if (files == null) continue;
                    for (int j = 0; j < files.length(); j++) {
                        JSONObject f = files.getJSONObject(j);
                        FileEntry e = new FileEntry();
                        e.date = date;
                        e.fileName = f.optString("fileName", "");
                        e.filePath = f.optString("filePath", "");
                        e.thumbnailPath = f.optString("thumbnailPath", "");
                        e.fileSize = f.optLong("fileSize", 0);
                        e.createTime = f.optLong("createTime", 0);
                        r.entries.add(e);
                    }
                }
            }
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return r;
    }

    /**
     * 2026-12-22: заводское приложение шлёт этот же JSON (структура и поля совпадают 1:1 —
     * проверено по декомпилированному NetUtil.getFileList/FileRequestBean), но через OkHttp 4.5.0,
     * который автоматически добавляет заголовки, каких нет в rawPost(): "User-Agent: okhttp/4.5.0",
     * "Accept-Encoding: gzip" (и прозрачно распаковывает gzip-ответ), "Connection: Keep-Alive"
     * (с большой буквы K). Сервер при этом подтверждённо отдаёт заводскому приложению реальные файлы
     * (видели в машине 2026-12-22, сразу после ребута), а rawPost() с теми же dirType/channel —
     * честно пустой data:[]. JSON тела исключён как причина (идентичен), заголовки — следующая и
     * последняя оставшаяся гипотеза перед тем, как считать это особенностью самого сервера.
     * Этот метод послан нарочно отдельно от rawPost(), чтобы не трогать уже рабочие тесты выше.
     */
    static JsonResult getFileListMimicOkHttp(int dirType, int channel) {
        JsonResult r = new JsonResult();
        try {
            JSONObject req = new JSONObject();
            JSONObject dateScope = new JSONObject();
            dateScope.put("StartDate", "1970-01-01 08:00:00");
            dateScope.put("EndDate", endOfToday());
            req.put("dateScope", dateScope);
            req.put("index", 0);
            req.put("pageSize", 30);
            req.put("dirType", dirType);
            req.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            req.put("channel", channel);
            r.rawRequest = req.toString();
            r.rawResponse = rawPostMimicOkHttp(HOST, JSON_PORT, "/getFileList", r.rawRequest);
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return r;
    }

    /**
     * Та же механика, что rawPost(), но с заголовками, которые OkHttp 4.5.0 добавляет сам
     * (BridgeInterceptor): User-Agent, Accept-Encoding: gzip, Connection: Keep-Alive. Если сервер
     * ответит gzip'ом (Content-Encoding: gzip) — распаковываем, как это делает OkHttp прозрачно.
     */
    private static String rawPostMimicOkHttp(String host, int port, String path, String json) throws IOException {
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
            req.append("Accept-Encoding: gzip\r\n");
            req.append("Connection: Keep-Alive\r\n");
            req.append("User-Agent: okhttp/4.5.0\r\n");
            req.append("\r\n");
            OutputStream os = socket.getOutputStream();
            os.write(req.toString().getBytes(StandardCharsets.US_ASCII));
            os.write(body);
            os.flush();

            InputStream in = socket.getInputStream();
            String headerText = readHeaders(in);
            long contentLength = parseContentLength(headerText);
            boolean gzipped = headerText.toLowerCase(Locale.US).contains("content-encoding: gzip");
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
            byte[] rawBytes = out.toByteArray();
            if (gzipped) {
                ByteArrayOutputStream unzipped = new ByteArrayOutputStream();
                GZIPInputStream gz = new GZIPInputStream(new java.io.ByteArrayInputStream(rawBytes));
                int n;
                while ((n = gz.read(buf)) != -1) unzipped.write(buf, 0, n);
                return "[gzip] " + new String(unzipped.toByteArray(), StandardCharsets.UTF_8);
            }
            return new String(rawBytes, StandardCharsets.UTF_8);
        } finally {
            try { socket.close(); } catch (IOException ignored) { }
        }
    }

    /**
     * 2026-12-22: заголовки как у OkHttp (User-Agent/Accept-Encoding/Connection: Keep-Alive)
     * проверены и НЕ помогли — тоже data:[]. Следующая и последняя оставшаяся гипотеза перед тем,
     * как считать поведение сервера объяснимым только на уровне его собственного кода: rawPost()
     * пишет в сокет заголовки и тело ДВУМЯ отдельными os.write() — ОС может отправить их двумя
     * TCP-сегментами. OkHttp обычно пишет весь запрос (заголовки+тело) через один BufferedSink и
     * один flush() — одним сегментом, если всё помещается в MTU (здесь да, запрос мал). Если сервер
     * модуля (HIK-DVR/1.0 — минималистичный) наивно парсит JSON из того, что пришло в первом recv(),
     * не дожидаясь полного Content-Length, — он мог обработать пустое/обрезанное тело и честно
     * ответить "успех, но данных нет" дефолтными полями. Проверяем: заголовки те же, что в rawPost(),
     * но запрос собирается в ОДИН byte[] и уходит ОДНИМ os.write(), плюс TCP_NODELAY — максимально
     * похоже на то, как одним пакетом это уйдёт у OkHttp.
     */
    static JsonResult getFileListSingleWrite(int dirType, int channel) {
        JsonResult r = new JsonResult();
        try {
            JSONObject req = new JSONObject();
            JSONObject dateScope = new JSONObject();
            dateScope.put("StartDate", "1970-01-01 08:00:00");
            dateScope.put("EndDate", endOfToday());
            req.put("dateScope", dateScope);
            req.put("index", 0);
            req.put("pageSize", 30);
            req.put("dirType", dirType);
            req.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            req.put("channel", channel);
            r.rawRequest = req.toString();
            r.rawResponse = rawPostSingleWrite(HOST, JSON_PORT, "/getFileList", r.rawRequest);
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return r;
    }

    private static String rawPostSingleWrite(String host, int port, String path, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            socket.setTcpNoDelay(true);

            StringBuilder req = new StringBuilder();
            req.append("POST ").append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append(':').append(port).append("\r\n");
            req.append("Content-Type: application/json; charset=utf-8\r\n");
            req.append("Content-Length: ").append(body.length).append("\r\n");
            req.append("Connection: close\r\n");
            req.append("\r\n");
            byte[] headerBytes = req.toString().getBytes(StandardCharsets.US_ASCII);
            byte[] whole = new byte[headerBytes.length + body.length];
            System.arraycopy(headerBytes, 0, whole, 0, headerBytes.length);
            System.arraycopy(body, 0, whole, headerBytes.length, body.length);

            OutputStream os = socket.getOutputStream();
            os.write(whole);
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
            try { socket.close(); } catch (IOException ignored) { }
        }
    }

    interface Progress {
        void onProgress(long written, long total);
    }

    /**
     * Прямой GET на порт 80 — ровно то же самое, что делал curl через relay сегодня, но без
     * relay/forward: приложение на магнитоле обращается к 192.168.3.101 напрямую, т.к. сидит в
     * той же сети, что и сам модуль.
     */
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
            long[] headerInfo = new long[2]; // [0]=contentLength(-1 если нет), [1]=байт заголовков уже вычтен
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
            if (!tmp.renameTo(dest)) throw new IOException("не удалось переименовать .part в итоговое имя");
        } finally {
            try { socket.close(); } catch (IOException ignored) { }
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

    static final class ChainResult {
        String calStep = "";
        String listStep = "";
        String error = "";
    }

    /**
     * 2026-12-22: заводское приложение использует ОДИН общий (static) OkHttpClient
     * (OkHttpClientCreate.CreateClientLog()) для всех вызовов, без явного "Connection: close" —
     * то есть по умолчанию держит keep-alive/пул соединений между getCalenderParam и getFileList.
     * Наш rawPost() каждый раз шлёт "Connection: close" и открывает новый сокет. Проверяем:
     * возможно, сервер действительно хранит состояние внутри TCP-сессии, и getFileList начинает
     * видеть файлы только если ему предшествовал getCalenderParam В ТОМ ЖЕ соединении.
     */
    static ChainResult getFileListAfterCalendar(int dirType, int channel) {
        ChainResult r = new ChainResult();
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(HOST, JSON_PORT), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            OutputStream os = socket.getOutputStream();
            InputStream in = socket.getInputStream();

            String endDate = endOfToday();

            JSONObject calReq = new JSONObject();
            JSONObject calDate = new JSONObject();
            calDate.put("StartDate", "1970-01-01 08:00:00");
            calDate.put("EndDate", endDate);
            calReq.put("dateScope", calDate);
            calReq.put("dirType", dirType);
            calReq.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            calReq.put("channel", channel);
            r.calStep = "→ " + calReq + "\n← " + sendOnOpenSocket(os, in, "/getCalenderParam", calReq.toString());

            JSONObject listReq = new JSONObject();
            JSONObject listDate = new JSONObject();
            listDate.put("StartDate", "1970-01-01 08:00:00");
            listDate.put("EndDate", endDate);
            listReq.put("dateScope", listDate);
            listReq.put("index", 0);
            listReq.put("pageSize", 30);
            listReq.put("dirType", dirType);
            listReq.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            listReq.put("channel", channel);
            r.listStep = "→ " + listReq + "\n← " + sendOnOpenSocket(os, in, "/getFileList", listReq.toString());
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        } finally {
            try { socket.close(); } catch (IOException ignored) { }
        }
        return r;
    }

    /** Шлёт один POST на уже открытом сокете с Connection: keep-alive, не закрывая его. */
    private static String sendOnOpenSocket(OutputStream os, InputStream in, String path, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        StringBuilder req = new StringBuilder();
        req.append("POST ").append(path).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(HOST).append(':').append(JSON_PORT).append("\r\n");
        req.append("Content-Type: application/json; charset=utf-8\r\n");
        req.append("Content-Length: ").append(body.length).append("\r\n");
        req.append("Connection: keep-alive\r\n");
        req.append("\r\n");
        os.write(req.toString().getBytes(StandardCharsets.US_ASCII));
        os.write(body);
        os.flush();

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
            try { socket.close(); } catch (IOException ignored) { }
        }
    }

    // ---------------------------------------------------------------- проводник по папкам модуля
    //
    // Листинг через getFileList (порт 7788) подтверждённо не видит существующие файлы (2026-12-21,
    // см. docs/CAR-FINDINGS.md, раздел K). Реальные файлы лежат на самом модуле по путям вида
    // /tmp/mmc01/NOR/... Эти методы пробуют обычный GET на сам путь (как делают классические
    // встроенные HTTP-серверы для директорий — автоиндекс со списком ссылок <a href="...">) и
    // разбирают его, если сервер его отдаёт. Если нет — возвращают сырой текст, чтобы было видно,
    // что сервер реально прислал, и подстроиться по месту.

    static final class Entry {
        String name;
        boolean isDir;
    }

    static final class BrowseResult {
        String rawResponse = "";
        String error = "";
        final List<Entry> entries = new ArrayList<>();
    }

    private static final Pattern HREF = Pattern.compile("href=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE);

    /**
     * 2026-12-21: голый GET на путь каталога (без /file/root) отдавал 500 Internal Server Error —
     * сервер (HIK-DVR/1.0) вообще не мапит произвольные FS-пути напрямую в webroot.
     * Пробуем тот же самый подтверждённо рабочий эндпоинт /file/root?filepath=..., но передаём
     * туда путь папки вместо пути файла — вдруг именно этот обработчик понимает папки и отдаёт
     * листинг, а не просто качает файл.
     */
    static BrowseResult browse(String dirPath) {
        BrowseResult r = new BrowseResult();
        try {
            String fsPath = dirPath.endsWith("/") ? dirPath : dirPath + "/";
            String path = downloadPathFor(fsPath);
            r.rawResponse = rawGetText(HOST, FILE_PORT, path, 2 * 1024 * 1024);
            Matcher m = HREF.matcher(r.rawResponse);
            while (m.find()) {
                String href = m.group(1);
                if (href == null || href.isEmpty()) continue;
                if (href.startsWith("?") || href.startsWith("http://") || href.startsWith("https://")) continue;
                if (href.equals("../") || href.equals("./") || href.equals("/")) continue;
                Entry e = new Entry();
                e.isDir = href.endsWith("/");
                e.name = e.isDir ? href.substring(0, href.length() - 1) : href;
                // отбросить, если сервер вернул что-то вроде полного пути вместо просто имени
                if (e.name.contains("/")) {
                    String[] parts = e.name.split("/");
                    e.name = parts[parts.length - 1];
                }
                if (!e.name.isEmpty()) r.entries.add(e);
            }
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return r;
    }

    /** Собирает query для подтверждённо рабочего скачивания: /file/root?filepath=<urlencoded>. */
    static String downloadPathFor(String fullFsPath) {
        try {
            return "/file/root?filepath=" + URLEncoder.encode(fullFsPath, "UTF-8");
        } catch (Throwable t) {
            return "/file/root?filepath=" + fullFsPath;
        }
    }

    private static String rawGetText(String host, int port, String path, int maxBytes) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);
            StringBuilder req = new StringBuilder();
            req.append("GET ").append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append(':').append(port).append("\r\n");
            req.append("Connection: close\r\n\r\n");
            OutputStream os = socket.getOutputStream();
            os.write(req.toString().getBytes(StandardCharsets.US_ASCII));
            os.flush();

            InputStream in = socket.getInputStream();
            String headerText = readHeaders(in);
            long contentLength = parseContentLength(headerText);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            if (contentLength >= 0) {
                long remaining = Math.min(contentLength, maxBytes);
                while (remaining > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n == -1) break;
                    out.write(buf, 0, n);
                    remaining -= n;
                }
            } else {
                int n;
                while (out.size() < maxBytes && (n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            return headerText + "\r\n\r\n[тело, " + out.size() + " Б]\r\n" + new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try { socket.close(); } catch (IOException ignored) { }
        }
    }
}
