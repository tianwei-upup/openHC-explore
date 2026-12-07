package local.openhc.transfer;

import fi.iki.elonen.NanoHTTPD;
import java.io.File;
import java.io.FileInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

final class TransferServer extends NanoHTTPD {
    static final long MAX_BYTES = 128L * 1024 * 1024;
    private final String path = "/" + randomToken();
    private final File inbox;
    private final Consumer<String> log;
    private String incomingName;
    private File outgoing;
    private String outgoingName;
    private boolean receiving;
    private boolean closed;

    TransferServer(String address, File inbox, Consumer<String> log) {
        super(address, 0);
        this.inbox = inbox;
        this.log = log;
    }

    String url(String address) {
        return "http://" + address + ":" + getListeningPort() + path + "/";
    }

    synchronized String incomingName() {
        return incomingName;
    }

    synchronized void clearIncoming() {
        incomingName = null;
        inbox.delete();
    }

    synchronized void share(File file, String name) {
        File previous = outgoing;
        outgoing = file;
        outgoingName = name;
        if (previous != null) previous.delete();
    }

    void closeTransfer() {
        synchronized (this) {
            closed = true;
            clearIncoming();
            share(null, null);
        }
        stop();
    }

    @Override public Response serve(IHTTPSession request) {
        try {
            String uri = request.getUri();
            Method method = request.getMethod();
            if (method == Method.GET && uri.equals(path + "/")) {
                log.accept("transfer_page_requested");
                return secure(newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", PAGE));
            }
            if (method == Method.GET && uri.equals(path + "/download")) return download();
            if (method == Method.PUT && uri.equals(path + "/upload")) return receive(request);
            return message(Response.Status.NOT_FOUND, "链接无效。");
        } catch (IOException | ResponseException | IllegalArgumentException failure) {
            log.accept("http_request_failed method=" + request.getMethod()
                    + " issue=" + failure.getClass().getSimpleName());
            return message(Response.Status.BAD_REQUEST, "传输失败，请重新选择文件后重试。");
        }
    }

    private synchronized Response download() throws IOException {
        if (outgoing == null) {
            log.accept("download_rejected no_selected_file");
            return message(Response.Status.NOT_FOUND, "荣耀手机尚未选择要发送的文件。");
        }
        long size = outgoing.length();
        Response response = newFixedLengthResponse(Response.Status.OK, "application/octet-stream",
                new DownloadStream(outgoing, size), size);
        log.accept("download_started bytes=" + size);
        String encoded = URLEncoder.encode(outgoingName, "UTF-8").replace("+", "%20");
        response.addHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
        return secure(response);
    }

    private Response receive(IHTTPSession request) throws IOException, ResponseException {
        Map<String, String> headers = request.getHeaders();
        String filename = headers.get("x-file-name");
        String length = headers.get("content-length");
        if (filename == null || length == null || headers.containsKey("transfer-encoding")) {
            log.accept("upload_rejected missing_or_unsupported_headers");
            return message(Response.Status.BAD_REQUEST, "缺少文件信息。");
        }
        long size = Long.parseLong(length);
        if (size <= 0 || size > MAX_BYTES) {
            log.accept("upload_rejected invalid_size bytes=" + size);
            return message(Response.Status.BAD_REQUEST, "请选择 1 字节到 128 MiB 的文件。");
        }
        String decoded = URLDecoder.decode(filename, "UTF-8").replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
        synchronized (this) {
            if (closed || receiving || incomingName != null) {
                log.accept("upload_rejected busy_or_inbox_full");
                return message(Response.Status.CONFLICT, "请等待当前传输结束，并在荣耀手机上保存收到的文件。");
            }
            receiving = true;
        }
        File staged = null;
        try {
            log.accept("upload_started bytes=" + size);
            Map<String, String> files = new HashMap<>();
            request.parseBody(files);
            File body = new File(files.getOrDefault("content", ""));
            if (!body.isFile() || body.length() != size) {
                log.accept("upload_incomplete expected_bytes=" + size + " received_bytes=" + body.length());
                return message(Response.Status.INTERNAL_ERROR, "接收未完成，请重试。");
            }
            staged = File.createTempFile("upload-", ".part", inbox.getParentFile());
            Files.copy(body.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
            synchronized (this) {
                if (closed) {
                    log.accept("upload_cancelled session_closed");
                    return message(Response.Status.INTERNAL_ERROR, "接收未完成，请重试。");
                }
                Files.move(staged.toPath(), inbox.toPath(), StandardCopyOption.REPLACE_EXISTING);
                incomingName = decoded.isEmpty() ? "received-file" : decoded;
            }
            log.accept("upload_complete bytes=" + size);
            return message(Response.Status.OK, "已发送。在荣耀手机上点「保存收到的文件」。");
        } finally {
            if (staged != null) staged.delete();
            synchronized (this) { receiving = false; }
        }
    }

    private final class DownloadStream extends FilterInputStream {
        private final long expected;
        private long count;
        private boolean logged;

        DownloadStream(File file, long expected) throws IOException {
            super(new FileInputStream(file));
            this.expected = expected;
        }

        @Override public int read() throws IOException {
            int value = in.read();
            if (value != -1) ++count;
            return value;
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = in.read(buffer, offset, length);
            if (read > 0) count += read;
            return read;
        }

        @Override public void close() throws IOException {
            try {
                super.close();
            } finally {
                if (!logged) {
                    logged = true;
                    log.accept("download_stream_closed read_bytes=" + count + " expected_bytes=" + expected);
                }
            }
        }
    }

    private static Response message(Response.Status status, String content) {
        return secure(newFixedLengthResponse(status, "text/plain; charset=utf-8", content));
    }

    private static Response secure(Response response) {
        response.addHeader("Cache-Control", "no-store");
        response.addHeader("Referrer-Policy", "no-referrer");
        response.addHeader("X-Content-Type-Options", "nosniff");
        response.addHeader("Content-Security-Policy",
                "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'");
        response.closeConnection(true);
        return response;
    }

    private static String randomToken() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        StringBuilder token = new StringBuilder();
        for (byte value : bytes) {
            int unsigned = value & 255;
            token.append(Character.forDigit(unsigned >>> 4, 16));
            token.append(Character.forDigit(unsigned & 15, 16));
        }
        return token.toString();
    }

    private static final String PAGE = """
            <!doctype html><html lang="zh-CN"><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Wi-Fi 直连传文件</title>
            <style>body{font:1rem system-ui;margin:2rem auto;padding:0 1.25rem;max-width:26rem;color:#172237}
            label,input,button,a{display:block;margin:1rem 0}button,a{padding:.65rem 1rem}a{width:fit-content}</style>
            <h1>Wi-Fi 直连传文件</h1>
            <label>从 Mate 40 Pro 发送<input id="file" type="file"></label>
            <button id="send">发送到荣耀手机</button>
            <p id="status" role="status"></p>
            <a href="download">下载荣耀手机选中的文件</a>
            <script>
            const send = document.getElementById('send');
            const statusLine = document.getElementById('status');
            send.addEventListener('click', async () => {
              const file = document.getElementById('file').files[0];
              if (!file || !file.size || file.size > 128 * 1024 * 1024) {
                statusLine.textContent = '请选择 1 字节到 128 MiB 的文件。';
                return;
              }
              send.disabled = true;
              statusLine.textContent = '正在发送…';
              try {
                const response = await fetch('upload', {
                  method: 'PUT', body: file,
                  headers: {'Content-Type': 'application/octet-stream', 'X-File-Name': encodeURIComponent(file.name)}
                });
                statusLine.textContent = await response.text();
              } catch {
                statusLine.textContent = '连接中断。请确认仍连接到直连网络。';
              } finally {
                send.disabled = false;
              }
            });
            </script></html>
            """;
}
