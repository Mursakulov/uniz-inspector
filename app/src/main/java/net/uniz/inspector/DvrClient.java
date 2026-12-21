package net.uniz.inspector;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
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
 * Minimal client for the dash-cam/DVR module's own HTTP+JSON protocol (цель A).
 * <p>
 * This is not guesswork: it mirrors the factory app com.chinatsp.dvrcamera's own code
 * (classes NetUtil / FileRequestBean / FileListBean / PushUtil), read by decompiling the
 * APK extracted from the head unit. The module runs a plain, unauthenticated HTTP server at
 * {@link #HOST} (reachable from the head unit itself over interface usb1; head unit's own
 * address on that link is 192.168.3.99, the module is 192.168.3.101). Listing is a POST with a
 * JSON body; every listed file's filePath/thumbnailPath are themselves already direct,
 * unauthenticated download URLs on the same host — the factory app downloads a file with
 * nothing more than {@code new URL(filePath).openConnection().getInputStream()}, which is
 * exactly what {@link #download} does below.
 * <p>
 * Not yet confirmed on real hardware: whether a third-party app's process can reach this host
 * the same way the factory app does, and whether the response fields below are complete for
 * every firmware variant. Both are meant to be settled by one in-car test, not more reading.
 */
final class DvrClient {
    static final String HOST = "http://192.168.3.101:7788";
    private static final String GET_FILE_LIST_URL = HOST + "/getFileList";
    private static final String GET_NEWEST_FILE_URL = HOST + "/getNewestFile";
    private static final String GET_CALENDER_PARAM_URL = HOST + "/getCalenderParam";
    private static final int STATUS_OK = 0;
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 20000;

    // FileRequestBean.dirType — recording category. There is no single "show everything" value on
    // the wire; "all" means asking once per category and merging (see Dvr.allDirTypes()).
    static final int DIR_PHOTO = 0;
    static final int DIR_CYCLE = 1;       // обычная (кольцевая) запись
    static final int DIR_EMERGENCY = 2;   // по удару / SOS
    static final int DIR_DAS = 3;         // по срабатыванию ассистента водителя
    static final int DIR_CAM = 4;         // прочая запись с камер

    // FileRequestBean.fileType — NOT a free choice per category. Confirmed by reading the factory
    // app's own AlbumBrowerFragment.tabSwitch(): every video category (CYCLE/EMERGENCY/DAS/CAM)
    // always sends fileType=FILE_TYPE_VIDEO, and only the Photo category (dirType=PHOTO) sends
    // fileType=FILE_TYPE_PHOTO. FILE_TYPE_ALL is never sent by that screen at all — it exists in
    // the bean but isn't a value the listing endpoint actually accepts. Sending it (as this file
    // used to, for every category) got silently emptied for some dirTypes and an explicit
    // statue=-1 failure for others (confirmed in-car, 2026-12-18) — not a reachability problem.
    private static final int FILE_TYPE_VIDEO = 0;
    private static final int FILE_TYPE_PHOTO = 2;
    static final int CHANNEL_ALL = 5;

    private DvrClient() {
    }

    static String dirTypeName(int t) {
        switch (t) {
            case DIR_PHOTO:
                return "Фото";
            case DIR_CYCLE:
                return "Обычная запись";
            case DIR_EMERGENCY:
                return "Экстренная (удар/SOS)";
            case DIR_DAS:
                return "ДАС (ассистент водителя)";
            case DIR_CAM:
                return "Камера";
            default:
                return "тип " + t;
        }
    }

    /** All known categories, in the order worth checking (loop recording first — it is the biggest and most routine). */
    static int[] allDirTypes() {
        return new int[]{DIR_CYCLE, DIR_EMERGENCY, DIR_DAS, DIR_CAM, DIR_PHOTO};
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
        int statue = -1;
        String message = "";
        int returnFileNum;
        int totalFileNum;
        final List<FileInfo> files = new ArrayList<>();
        String rawRequest = "";   // exact JSON we sent, for diagnostics
        String rawResponse = "";  // exact JSON the server sent back, for diagnostics
    }

    // Factory AlbumBrowerFragment always queries with pageSize=30 (FileRequestBean's default) and
    // never anything else for this screen — our earlier pageSize=200 was a protocol difference the
    // factory app never actually exercises. Mirror it exactly and page through with index instead.
    private static final int PAGE_SIZE = 30;
    private static final int MAX_PAGES = 50; // safety cap — 1500 files per category is already a lot

    /** Pages through getFileList (pageSize=30, like the factory app) until the server says no more. */
    static ListResult getAllFiles(int dirType) {
        ListResult all = new ListResult();
        all.dirType = dirType;
        all.ok = true;
        int index = 0;
        for (int page = 0; page < MAX_PAGES; page++) {
            ListResult r = getFileList(dirType, index, PAGE_SIZE);
            if (!r.ok) {
                return r; // surface the failure as-is (e.g. statue=-1 for ДАС)
            }
            all.files.addAll(r.files);
            all.returnFileNum += r.returnFileNum;
            all.totalFileNum = r.totalFileNum;
            all.message = r.message;
            all.rawRequest = r.rawRequest;
            all.rawResponse = r.rawResponse;
            if (r.returnFileNum < PAGE_SIZE) break; // last page
            index++;
        }
        return all;
    }

    /** One blocking HTTP call — always run off the UI thread. */
    static ListResult getFileList(int dirType, int index, int pageSize) {
        ListResult r = new ListResult();
        r.dirType = dirType;
        try {
            JSONObject req = new JSONObject();
            JSONObject dateScope = new JSONObject();
            dateScope.put("StartDate", "1970-01-01 00:00:00");
            dateScope.put("EndDate", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
            req.put("dateScope", dateScope);
            req.put("index", index);
            req.put("pageSize", pageSize);
            req.put("dirType", dirType);
            req.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            req.put("channel", CHANNEL_ALL);
            r.rawRequest = req.toString();

            String body = postJson(GET_FILE_LIST_URL, req.toString());
            r.rawResponse = body;
            JSONObject resp = new JSONObject(body);
            r.statue = resp.optInt("statue", -1);
            if (r.statue != STATUS_OK) {
                r.ok = false;
                r.error = "сервер вернул statue=" + r.statue + (resp.has("message") ? (", " + resp.optString("message")) : "");
                return r;
            }
            r.message = resp.optString("message", "");
            r.returnFileNum = resp.optInt("returnFileNum", 0);
            r.totalFileNum = resp.optInt("totalFileNum", 0);
            JSONArray data = resp.optJSONArray("data");
            if (data != null) {
                for (int i = 0; i < data.length(); i++) {
                    JSONObject entry = data.getJSONObject(i);
                    JSONArray files = entry.optJSONArray("file");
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

    static final class RawResult {
        String rawRequest = "";
        String rawResponse = "";
        String error = "";
    }

    /**
     * NetUtil.getNewsFile — a completely separate endpoint from getFileList: no date range, no
     * pagination, just "give me the single newest file in this category". If the paginated list
     * is empty for a reason specific to how it searches (date range, index/paging), this endpoint
     * sidesteps all of that and should still answer honestly if there really is nothing, or expose
     * a difference if there isn't.
     */
    static RawResult getNewestFile(int dirType) {
        RawResult r = new RawResult();
        try {
            JSONObject req = new JSONObject();
            req.put("dirType", dirType);
            req.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            req.put("channel", CHANNEL_ALL);
            r.rawRequest = req.toString();
            r.rawResponse = postJson(GET_NEWEST_FILE_URL, req.toString());
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return r;
    }

    /**
     * NetUtil.getCalenderParam — asks the module which dates actually have recordings for this
     * category, instead of asking for the files themselves. If this comes back with real dates but
     * getFileList still returns nothing for those same dates, that pins the bug down to the listing
     * endpoint specifically rather than "there is nothing on the card".
     */
    static RawResult getCalenderParam(int dirType) {
        RawResult r = new RawResult();
        try {
            JSONObject req = new JSONObject();
            JSONObject dateScope = new JSONObject();
            dateScope.put("StartDate", "1970-01-01 00:00:00");
            dateScope.put("EndDate", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
            req.put("dateScope", dateScope);
            req.put("dirType", dirType);
            req.put("fileType", dirType == DIR_PHOTO ? FILE_TYPE_PHOTO : FILE_TYPE_VIDEO);
            req.put("channel", CHANNEL_ALL);
            r.rawRequest = req.toString();
            r.rawResponse = postJson(GET_CALENDER_PARAM_URL, req.toString());
        } catch (Throwable t) {
            r.error = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return r;
    }

    /**
     * 2026-12-21, подтверждено в машине, версия 1 (голый Socket, но ждал закрытия сокета
     * сервером после "Connection: close"): получил SocketTimeoutException — сервер этот
     * заголовок игнорирует и соединение не закрывает, так что ждать EOF нельзя. Версия 2
     * (эта): читает заголовки до "\r\n\r\n" построчно, берёт Content-Length (или
     * Transfer-Encoding: chunked) и забирает ровно столько байт тела, не дожидаясь, чтобы
     * сервер сам закрыл соединение. Раньше, через {@link HttpURLConnection}, тот же запрос
     * получал HTTP 200 с валидным JSON (statue=0), но "data":[] — пусто, хотя файлы
     * реально есть (тот же файл в тот же день скачан вручную через adb-forward + nc-relay).
     */
    private static String postJson(String url, String json) throws IOException {
        URL u = new URL(url);
        String host = u.getHost();
        int port = u.getPort() > 0 ? u.getPort() : 80;
        byte[] body = json.getBytes(StandardCharsets.UTF_8);

        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(READ_TIMEOUT_MS);

            StringBuilder req = new StringBuilder();
            req.append("POST ").append(u.getFile()).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append(':').append(port).append("\r\n");
            req.append("Content-Type: application/json; charset=utf-8\r\n");
            req.append("Content-Length: ").append(body.length).append("\r\n");
            req.append("Connection: close\r\n");
            req.append("\r\n");

            OutputStream os = socket.getOutputStream();
            os.write(req.toString().getBytes(StandardCharsets.US_ASCII));
            os.write(body);
            os.flush();

            return readHttpResponseBody(socket.getInputStream());
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** Читает один HTTP-ответ: заголовки до "\r\n\r\n", затем тело строго по Content-Length/chunked. */
    private static String readHttpResponseBody(InputStream in) throws IOException {
        ByteArrayOutputStream headerBuf = new ByteArrayOutputStream();
        int state = 0; // прогресс по последовательности \r \n \r \n
        while (state < 4) {
            int b = in.read();
            if (b == -1) throw new IOException("сервер закрыл соединение, не дождавшись конца заголовков");
            headerBuf.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = (b == '\r') ? 1 : 0;
        }
        String headerText = new String(headerBuf.toByteArray(), StandardCharsets.ISO_8859_1);

        if (headerText.toLowerCase(Locale.US).contains("transfer-encoding: chunked")) {
            return new String(readChunkedBody(in), StandardCharsets.UTF_8);
        }

        int contentLength = -1;
        for (String line : headerText.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("content-length")) {
                try {
                    contentLength = Integer.parseInt(line.substring(colon + 1).trim());
                } catch (NumberFormatException ignored) {
                }
                break;
            }
        }

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        if (contentLength >= 0) {
            int remaining = contentLength;
            while (remaining > 0) {
                int n = in.read(buf, 0, Math.min(buf.length, remaining));
                if (n == -1) break; // сервер оборвал раньше заявленной длины — отдаём что есть
                body.write(buf, 0, n);
                remaining -= n;
            }
        } else {
            // нет ни Content-Length, ни chunked — только тогда ждём, пока сервер сам закроет сокет
            int n;
            while ((n = in.read(buf)) != -1) body.write(buf, 0, n);
        }
        return new String(body.toByteArray(), StandardCharsets.UTF_8);
    }

    private static byte[] readChunkedBody(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (true) {
            String sizeLine = readLine(in);
            if (sizeLine == null) break;
            int semi = sizeLine.indexOf(';');
            if (semi >= 0) sizeLine = sizeLine.substring(0, semi);
            sizeLine = sizeLine.trim();
            if (sizeLine.isEmpty()) continue;
            int size;
            try {
                size = Integer.parseInt(sizeLine, 16);
            } catch (NumberFormatException e) {
                break;
            }
            if (size == 0) {
                readLine(in); // пустая строка после завершающего 0-чанка (трейлеры игнорируем)
                break;
            }
            byte[] chunk = new byte[size];
            int off = 0;
            while (off < size) {
                int n = in.read(chunk, off, size - off);
                if (n == -1) throw new IOException("оборвался chunked-ответ на середине чанка");
                off += n;
            }
            out.write(chunk);
            readLine(in); // CRLF после данных чанка
        }
        return out.toByteArray();
    }

    /** Строка до "\r\n", без него; null на немедленном EOF. */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int prev = -1;
        int b;
        boolean any = false;
        while ((b = in.read()) != -1) {
            any = true;
            if (prev == '\r' && b == '\n') {
                byte[] bytes = line.toByteArray();
                return new String(bytes, 0, bytes.length - 1, StandardCharsets.US_ASCII);
            }
            line.write(b);
            prev = b;
        }
        return any ? new String(line.toByteArray(), StandardCharsets.US_ASCII) : null;
    }

    interface Progress {
        /** Called repeatedly on a background thread; return false to cancel the download. */
        boolean onProgress(long written, long total);
    }

    /**
     * Plain unauthenticated GET on file.filePath — exactly what com.chinatsp.dvrcamera's own
     * PushUtil.startPush() does. Writes to a .part file first, then renames, so a cancelled or
     * failed download never leaves a half-written file under the final name.
     */
    static void download(FileInfo file, File dest, Progress progress) throws IOException {
        if (file.filePath == null || file.filePath.isEmpty()) throw new IOException("у файла нет filePath");
        HttpURLConnection c = (HttpURLConnection) new URL(file.filePath).openConnection();
        File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
        try {
            c.setConnectTimeout(CONNECT_TIMEOUT_MS);
            c.setReadTimeout(READ_TIMEOUT_MS);
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code + " от модуля регистратора");
            long total = c.getContentLength() > 0 ? c.getContentLength() : file.fileSize;
            InputStream in = new BufferedInputStream(c.getInputStream());
            OutputStream out = new FileOutputStream(tmp);
            long written = 0;
            try {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    written += n;
                    if (progress != null && !progress.onProgress(written, total)) {
                        throw new IOException("отменено");
                    }
                }
            } finally {
                out.close();
                in.close();
            }
            if (!tmp.renameTo(dest)) {
                throw new IOException("скачано, но не удалось переименовать " + tmp.getName() + " -> " + dest.getName());
            }
        } finally {
            c.disconnect();
            if (tmp.exists()) //noinspection ResultOfMethodCallIgnored
                tmp.delete();
        }
    }
}
