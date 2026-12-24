package net.uniz.dvrexport;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Маленький HTTP-сервер "раздачи" файлов на телефон — обратная задача по отношению к PhoneDrop
 * (там телефон ЗАГРУЖАЕТ файлы НА магнитолу; здесь магнитола ОТДАЁТ файлы телефону). Чистая
 * Java (как и PhoneDrop/FileReceiverServer), только GET, без приёма файлов.
 * <p>
 * Файлы НЕ сохраняются на магнитоле: по каждому запросу {@code /get} сервер на лету открывает
 * соединение к самому регистратору ({@link DvrClient#openStream}) и перекачивает байты тела
 * напрямую в сокет телефона — магнитола работает чистым туннелем (регистратор → магнитола →
 * телефон), без промежуточного файла на диске.
 *
 * GET /?k=TOKEN               -> HTML-страница со списком файлов и ссылками на скачивание
 * GET /get?k=TOKEN&n=NAME     -> перекачивает файл NAME напрямую с регистратора как attachment
 */
final class SendToPhoneServer {

    /** Уведомляет о том, что файл полностью перекачан на телефон. */
    interface Listener {
        void onFileSent(String name, long size);
    }

    private final List<DvrClient.FileInfo> files;
    private final String token;
    private final Listener listener;

    private ServerSocket serverSocket;
    private ExecutorService pool;
    private volatile boolean running;
    private int port;

    // Локализованные тексты для HTML-страниц сервера: класс чистый Java без Context, но T.t(...)
    // не нуждается в Context (язык хранится в статическом поле), так что строки берутся напрямую,
    // как и в остальном приложении — так же, как в PhoneDrop (T.java).
    SendToPhoneServer(List<DvrClient.FileInfo> files, String token, Listener listener) {
        this.files = files;
        this.token = token;
        this.listener = listener;
    }

    synchronized int start(int[] ports) throws IOException {
        if (running) return port;
        IOException last = null;
        ServerSocket ss = null;
        for (int p : ports) {
            try {
                ServerSocket s = new ServerSocket();
                s.setReuseAddress(true);
                s.bind(new InetSocketAddress(p));
                ss = s;
                break;
            } catch (IOException e) {
                last = e;
            }
        }
        if (ss == null) throw last != null ? last : new IOException("нет свободного порта");
        serverSocket = ss;
        port = ss.getLocalPort();
        pool = Executors.newCachedThreadPool(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "sendtophone-conn");
                t.setDaemon(true);
                return t;
            }
        });
        running = true;
        final ServerSocket acceptSocket = ss;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                acceptLoop(acceptSocket);
            }
        }, "sendtophone-accept");
        t.setDaemon(true);
        t.start();
        return port;
    }

    synchronized void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
        if (pool != null) {
            pool.shutdownNow();
            pool = null;
        }
    }

    boolean isRunning() {
        return running;
    }

    int port() {
        return port;
    }

    private void acceptLoop(ServerSocket ss) {
        while (running) {
            try {
                final Socket s = ss.accept();
                ExecutorService p = pool;
                if (p == null) {
                    s.close();
                    return;
                }
                p.execute(new Runnable() {
                    @Override
                    public void run() {
                        handle(s);
                    }
                });
            } catch (IOException e) {
                return;
            } catch (RuntimeException e) {
                return;
            }
        }
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(60000);
            s.setTcpNoDelay(true);
            BufferedInputStream in = new BufferedInputStream(s.getInputStream(), 64 * 1024);
            OutputStream out = s.getOutputStream();

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.length() == 0) return;
            Map<String, String> h = new HashMap<String, String>();
            for (int i = 0; i < 100; i++) {
                String line = readLine(in);
                if (line == null || line.length() == 0) break;
                int c = line.indexOf(':');
                if (c > 0) h.put(line.substring(0, c).trim().toLowerCase(Locale.ROOT), line.substring(c + 1).trim());
            }
            String[] parts = requestLine.split(" ");
            if (parts.length < 2 || !"GET".equals(parts[0])) {
                respond(out, 405, "text/plain; charset=utf-8", "Только GET".getBytes("UTF-8"));
                return;
            }
            String target = parts[1];
            String path = target;
            String query = "";
            int q = target.indexOf('?');
            if (q >= 0) {
                path = target.substring(0, q);
                query = target.substring(q + 1);
            }

            if ("/".equals(path)) {
                if (!tokenOk(query)) {
                    respond(out, 403, "text/html; charset=utf-8", forbiddenPage().getBytes("UTF-8"));
                    return;
                }
                respond(out, 200, "text/html; charset=utf-8", indexHtml().getBytes("UTF-8"));
            } else if ("/get".equals(path)) {
                if (!tokenOk(query)) {
                    respond(out, 403, "text/plain; charset=utf-8", "bad token".getBytes("UTF-8"));
                    return;
                }
                serveFile(out, queryParam(query, "n"));
            } else if ("/ping".equals(path)) {
                respond(out, 200, "text/plain; charset=utf-8", "ok".getBytes("UTF-8"));
            } else {
                respond(out, 404, "text/plain; charset=utf-8", "Not found".getBytes("UTF-8"));
            }
        } catch (IOException e) {
            // клиент отвалился/таймаут — ничего делать не нужно
        } catch (RuntimeException ignored) {
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private boolean tokenOk(String query) {
        String t = queryParam(query, "k");
        return t != null && t.equals(token);
    }

    /**
     * Было: просто список ссылок, по одной на файл — приходилось тапать по каждой отдельно
     * (жалоба Ceyhun 24.12.2026, п.4 бэклога: "нет возможности выбрать сразу несколько"). Теперь:
     * чекбокс у каждого файла (отмечен по умолчанию), "Выбрать все"/"Снять выбор" и кнопка
     * "Скачать всё" внизу — запускает скачивание всех отмеченных файлов по очереди (через
     * невидимую ссылку с .click(), с небольшой задержкой между файлами, чтобы браузер телефона не
     * терял часть запросов при залповом вызове). Сервер при этом не меняется — те же GET /get
     * запросы, что и раньше при одиночных тапах, так что прогресс на магнитоле
     * (listener.onFileSent на каждый /get) продолжает расти точно так же.
     */
    private String indexHtml() {
        List<DvrClient.FileInfo> list = new ArrayList<>(files);
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"></head>")
                .append("<body style=\"font-family:sans-serif;padding:16px\">")
                .append("<h3>UNI-Z DVR Export</h3>");
        if (list.isEmpty()) {
            sb.append("<p>").append(escapeHtml(T.t("Файлов нет.", "Fayl yoxdur.", "No files.")))
                    .append("</p>");
        } else {
            Collections.sort(list, new Comparator<DvrClient.FileInfo>() {
                @Override
                public int compare(DvrClient.FileInfo a, DvrClient.FileInfo b) {
                    return a.fileName.compareToIgnoreCase(b.fileName);
                }
            });

            String selectAllLabel = escapeHtml(T.t("Выбрать все", "Hamısını seç", "Select all"));
            String deselectAllLabel = escapeHtml(T.t("Снять выбор", "Seçimi ləğv et", "Deselect all"));
            String downloadAllLabel = escapeHtml(T.t("\u2b07\ufe0f Скачать всё", "\u2b07\ufe0f Hamısını yüklə",
                    "\u2b07\ufe0f Download all"));

            sb.append("<div style=\"display:flex;gap:8px;margin:0 0 12px 0\">")
                    .append("<button type=\"button\" onclick=\"setAll(true)\" ")
                    .append("style=\"flex:1;padding:10px;border:none;border-radius:8px;background:#e0e0e6\">")
                    .append(selectAllLabel).append("</button>")
                    .append("<button type=\"button\" onclick=\"setAll(false)\" ")
                    .append("style=\"flex:1;padding:10px;border:none;border-radius:8px;background:#e0e0e6\">")
                    .append(deselectAllLabel).append("</button>")
                    .append("</div>");

            sb.append("<ul style=\"list-style:none;padding:0\" id=\"fileList\">");
            for (DvrClient.FileInfo f : list) {
                String enc;
                try {
                    enc = URLEncoder.encode(f.fileName, "UTF-8");
                } catch (Exception e) {
                    enc = f.fileName;
                }
                // Чекбокс — после текста, а не перед ним (по просьбе Ceyhun, 24.12.2026): порядок
                // в разметке и есть порядок отображения при display:flex, доп. стилей не нужно.
                sb.append("<li style=\"margin:10px 0;padding:10px;background:#f2f2f5;border-radius:8px;")
                        .append("display:flex;align-items:center;gap:10px\">")
                        .append("<span style=\"flex:1;min-width:0\">")
                        .append("<span style=\"font-weight:bold;word-break:break-all\">")
                        .append(escapeHtml(f.fileName)).append("</span><br>")
                        .append("<span style=\"color:#777;font-size:13px\">")
                        .append(humanSize(f.fileSize)).append("</span></span>")
                        .append("<input type=\"checkbox\" class=\"filechk\" checked ")
                        .append("data-href=\"/get?k=").append(token).append("&n=").append(enc)
                        .append("\" data-name=\"").append(escapeHtml(f.fileName))
                        .append("\" style=\"width:22px;height:22px;flex:none\">")
                        .append("</li>");
            }
            sb.append("</ul>");

            sb.append("<button type=\"button\" onclick=\"downloadAll()\" ")
                    .append("style=\"width:100%;padding:14px;border:none;border-radius:10px;")
                    .append("background:#2170d4;color:#fff;font-weight:bold;font-size:16px\">")
                    .append(downloadAllLabel).append("</button>");

            // Невидимая ссылка-триггер + поочерёдный обход отмеченных чекбоксов с задержкой между
            // файлами — надёжнее, чем кликать сразу по всем (мобильные браузеры иногда "теряют"
            // часть запросов при залповом вызове нескольких .click() подряд в одном кадре).
            sb.append("<a id=\"dl\" style=\"display:none\"></a>")
                    .append("<script>")
                    .append("function setAll(v){var b=document.getElementsByClassName('filechk');")
                    .append("for(var i=0;i<b.length;i++){b[i].checked=v;}}")
                    .append("function downloadAll(){")
                    .append("var boxes=document.getElementsByClassName('filechk');")
                    .append("var queue=[];")
                    .append("for(var i=0;i<boxes.length;i++){if(boxes[i].checked){queue.push(boxes[i].getAttribute('data-href'));}}")
                    .append("var a=document.getElementById('dl');var idx=0;")
                    .append("function next(){if(idx>=queue.length){return;}")
                    .append("a.href=queue[idx];a.setAttribute('download','');a.click();idx++;")
                    .append("setTimeout(next,400);}")
                    .append("next();}")
                    .append("</script>");
        }
        sb.append("</body></html>");
        return sb.toString();
    }

    private void serveFile(OutputStream out, String rawName) throws IOException {
        if (rawName == null) {
            respond(out, 400, "text/plain; charset=utf-8", "no name".getBytes("UTF-8"));
            return;
        }
        DvrClient.FileInfo target = null;
        for (DvrClient.FileInfo f : files) {
            if (f.fileName.equals(rawName)) {
                target = f;
                break;
            }
        }
        if (target == null) {
            respond(out, 404, "text/plain; charset=utf-8", "Файл не найден".getBytes("UTF-8"));
            return;
        }

        DvrClient.RemoteStream remote;
        try {
            remote = DvrClient.openStream(target.filePath);
        } catch (IOException e) {
            respond(out, 502, "text/plain; charset=utf-8",
                    ("Регистратор недоступен: " + e.getMessage()).getBytes("UTF-8"));
            return;
        }
        try {
            String contentType = guessContentType(target.fileName);
            long size = remote.contentLength >= 0 ? remote.contentLength : target.fileSize;
            StringBuilder head = new StringBuilder();
            head.append("HTTP/1.1 200 OK\r\n")
                    .append("Content-Type: ").append(contentType).append("\r\n");
            if (size >= 0) head.append("Content-Length: ").append(size).append("\r\n");
            head.append("Content-Disposition: attachment; filename=\"")
                    .append(target.fileName.replace("\"", "")).append("\"\r\n")
                    .append("Cache-Control: no-store\r\n")
                    .append("Connection: close\r\n\r\n");
            out.write(head.toString().getBytes("ISO-8859-1"));

            // Было: читали remote.in до EOF без привязки к size — если реальный поток с
            // регистратора длиннее заявленного клиенту Content-Length (`size` может браться из
            // JSON-списка файлов, а не из реального ответа на ЭТОТ /get, если remote.contentLength
            // недоступен), телефон закрывает соединение, получив ровно size байт (для него файл
            // уже полный), а наш следующий out.write() в уже закрытый сокет бросает IOException —
            // listener.onFileSent() до него просто не доходит, хотя телефон файл принял полностью
            // (баг из docs/DVREXPORT-UI-TODO.md, п.3: "отправлено 0 из N", даже когда все дошли).
            // Теперь, когда size известен, копируем РОВНО size байт (как уже делает
            // DvrClient.downloadGet для сохранения на магнитолу/флешку), а не до EOF источника.
            byte[] buf = new byte[65536];
            long written = 0;
            if (size >= 0) {
                long remaining = size;
                while (remaining > 0) {
                    int n = remote.in.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n == -1) break;
                    out.write(buf, 0, n);
                    written += n;
                    remaining -= n;
                }
            } else {
                int n;
                while ((n = remote.in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                    written += n;
                }
            }
            out.flush();
            if (listener != null) listener.onFileSent(target.fileName, written);
        } finally {
            remote.close();
        }
    }

    private static String guessContentType(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".png")) return "image/png";
        return "application/octet-stream";
    }

    private static String humanSize(long n) {
        if (n < 1024) return n + " B";
        if (n < 1024 * 1024) return (n / 1024) + " KB";
        return String.format(Locale.US, "%.1f MB", n / (1024.0 * 1024.0));
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String forbiddenPage() {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"></head>"
                + "<body style=\"font-family:sans-serif;padding:24px\"><h3>UNI-Z DVR Export</h3>"
                + "<p>" + escapeHtml(T.t(
                        "Отсканируйте QR-код на экране магнитолы или введите полный адрес вместе с параметром ?k=...",
                        "Maqnitolanın ekranındakı QR-kodu skan edin və ya tam ünvanı ?k=... parametri ilə birlikdə daxil edin.",
                        "Scan the QR code on the head unit screen or enter the full URL including ?k=...")) + "</p>"
                + "</body></html>";
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        boolean any = false;
        int c;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) throw new IOException("header line too long");
        }
        return any ? sb.toString() : null;
    }

    private static String queryParam(String query, String key) {
        if (query == null || query.length() == 0) return null;
        for (String part : query.split("&")) {
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            if (k.equals(key)) {
                String v = eq < 0 ? "" : part.substring(eq + 1);
                try {
                    return URLDecoder.decode(v, "UTF-8");
                } catch (Exception e) {
                    return v;
                }
            }
        }
        return null;
    }

    private static void respond(OutputStream out, int status, String contentType, byte[] body) throws IOException {
        String reason = status == 200 ? "OK" : status == 403 ? "Forbidden"
                : status == 404 ? "Not Found" : status == 405 ? "Method Not Allowed"
                : status == 502 ? "Bad Gateway" : "Status";
        String head = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes("ISO-8859-1"));
        out.write(body);
        out.flush();
    }
}
