package net.uniz.dvrexport;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 * Маленький HTTP-сервер "раздачи" файлов на телефон — обратная задача по отношению к PhoneDrop
 * (там телефон ЗАГРУЖАЕТ файлы НА магнитолу; здесь магнитола ОТДАЁТ уже скачанные с
 * регистратора файлы телефону). Чистая Java (как и PhoneDrop/FileReceiverServer), только GET,
 * без приёма файлов — раздаём статику из одной локальной папки (`dir`), токен в query ?k=.
 *
 * GET /?k=TOKEN               -> HTML-страница со списком файлов и ссылками на скачивание
 * GET /get?k=TOKEN&n=NAME     -> отдаёт содержимое файла NAME из dir как attachment
 */
final class SendToPhoneServer {

    /** Уведомляет о том, что файл полностью передан телефону и удалён с магнитолы. */
    interface Listener {
        void onFileSent(String name, long size);
    }

    private final File dir;
    private final String token;
    private final Listener listener;

    private ServerSocket serverSocket;
    private ExecutorService pool;
    private volatile boolean running;
    private int port;

    // Локализованные тексты для HTML-страниц сервера: класс чистый Java без Context, но T.t(...)
    // не нуждается в Context (язык хранится в статическом поле), так что строки берутся напрямую,
    // как и в остальном приложении — так же, как в PhoneDrop (T.java).
    SendToPhoneServer(File dir, String token, Listener listener) {
        this.dir = dir;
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

    private String indexHtml() {
        File[] files = dir.listFiles();
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"></head>")
                .append("<body style=\"font-family:sans-serif;padding:16px\">")
                .append("<h3>UNI-Z DVR Export</h3>");
        if (files == null || files.length == 0) {
            sb.append("<p>").append(escapeHtml(T.t("Файлов нет.", "Fayl yoxdur.", "No files.")))
                    .append("</p>");
        } else {
            java.util.Arrays.sort(files, new java.util.Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return a.getName().compareToIgnoreCase(b.getName());
                }
            });
            sb.append("<ul style=\"list-style:none;padding:0\">");
            for (File f : files) {
                String enc;
                try {
                    enc = URLEncoder.encode(f.getName(), "UTF-8");
                } catch (Exception e) {
                    enc = f.getName();
                }
                sb.append("<li style=\"margin:10px 0;padding:10px;background:#f2f2f5;border-radius:8px\">")
                        .append("<a style=\"text-decoration:none;color:#2170d4;font-weight:bold\" href=\"/get?k=")
                        .append(token).append("&n=").append(enc).append("\" download=\"")
                        .append(escapeHtml(f.getName())).append("\">\u2b07\ufe0f ").append(escapeHtml(f.getName()))
                        .append("</a><br><span style=\"color:#777;font-size:13px\">")
                        .append(humanSize(f.length())).append("</span></li>");
            }
            sb.append("</ul>");
        }
        sb.append("</body></html>");
        return sb.toString();
    }

    private void serveFile(OutputStream out, String rawName) throws IOException {
        if (rawName == null) {
            respond(out, 400, "text/plain; charset=utf-8", "no name".getBytes("UTF-8"));
            return;
        }
        String name = FileReceiverStyleSanitize.sanitizeName(rawName);
        File f = new File(dir, name);
        if (!f.exists() || !f.isFile() || !f.getParentFile().equals(dir)) {
            respond(out, 404, "text/plain; charset=utf-8", "Файл не найден".getBytes("UTF-8"));
            return;
        }
        String contentType = guessContentType(name);
        long size = f.length();
        String head = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + size + "\r\n"
                + "Content-Disposition: attachment; filename=\"" + name.replace("\"", "") + "\"\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes("ISO-8859-1"));
        InputStream fin = new FileInputStream(f);
        try {
            byte[] buf = new byte[65536];
            int n;
            while ((n = fin.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
        } finally {
            fin.close();
        }
        out.flush();
        // Память на магнитоле маленькая, видео весят много — как только файл целиком ушёл на
        // телефон (дочитали до конца без IOException), сразу удаляем его с магнитолы, не
        // дожидаясь закрытия экрана "Отправить на телефон".
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        if (listener != null) listener.onFileSent(name, size);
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
                : status == 404 ? "Not Found" : status == 405 ? "Method Not Allowed" : "Status";
        String head = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes("ISO-8859-1"));
        out.write(body);
        out.flush();
    }

    /** Та же санитизация имени файла, что в PhoneDrop (FileReceiverServer.sanitizeName). */
    private static final class FileReceiverStyleSanitize {
        static String sanitizeName(String raw) {
            String s = raw == null ? "" : raw;
            int cut = Math.max(s.lastIndexOf('/'), s.lastIndexOf('\\'));
            if (cut >= 0) s = s.substring(cut + 1);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char ch = s.charAt(i);
                if (ch < 32 || ch == 127 || "<>:\"|?*".indexOf(ch) >= 0) sb.append('_');
                else sb.append(ch);
            }
            s = sb.toString().trim();
            while (s.startsWith(".")) s = s.substring(1).trim();
            return s.length() == 0 ? "file" : s;
        }
    }
}
