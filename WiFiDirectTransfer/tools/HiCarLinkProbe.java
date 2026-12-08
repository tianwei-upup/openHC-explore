import fi.iki.elonen.NanoHTTPD;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class HiCarLinkProbe extends NanoHTTPD {
    private static final int SAMPLE_SIZE = 32 * 1024;
    private static final int DOWNLOAD_OFFSET = 17;
    private static final int UPLOAD_OFFSET = 91;
    private static final int RUN_TIME_MS = 180_000;
    private static final byte[] DOWNLOAD_SAMPLE = sample(DOWNLOAD_OFFSET);
    private static final byte[] UPLOAD_SAMPLE = sample(UPLOAD_OFFSET);
    private static final String DOWNLOAD_SHA256 = sha256(DOWNLOAD_SAMPLE);
    private static final String UPLOAD_SHA256 = sha256(UPLOAD_SAMPLE);

    private final String pagePath;

    private HiCarLinkProbe(String bindAddress, int port, String token) {
        super(bindAddress, port);
        pagePath = "/" + token;
    }

    private static byte[] sample(int offset) {
        byte[] result = new byte[SAMPLE_SIZE];
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) ((i * 31 + offset) & 0xff);
        }
        return result;
    }

    private static String sha256(byte[] data) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder hex = new StringBuilder(64);
            for (byte value : hash) {
                hex.append(Character.forDigit((value & 0xff) >>> 4, 16));
                hex.append(Character.forDigit(value & 0x0f, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("SHA-256 is required", e);
        }
    }

    private static Response page() {
        String content = String.join("\n",
                "<!doctype html>",
                "<html lang=\"zh-CN\">",
                "<meta charset=\"utf-8\">",
                "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">",
                "<title>HiCar 双向传输探针</title>",
                "<button id=\"run\">验证双向传输</button>",
                "<p id=\"result\" role=\"status\">待执行</p>",
                "<script>",
                "const size = " + SAMPLE_SIZE + ";",
                "const sampleByte = (index, offset) => (index * 31 + offset) & 255;",
                "const button = document.getElementById('run');",
                "const result = document.getElementById('result');",
                "button.onclick = async () => {",
                "  button.disabled = true;",
                "  result.textContent = '正在校验';",
                "  try {",
                "    const download = await fetch(location.pathname + '/receive', {cache: 'no-store'});",
                "    if (!download.ok) throw Error('下载失败 ' + download.status);",
                "    const received = new Uint8Array(await download.arrayBuffer());",
                "    if (received.length !== size || received.some((byte, i) =>",
                "        byte !== sampleByte(i, " + DOWNLOAD_OFFSET + "))) {",
                "      throw Error('下载内容不匹配');",
                "    }",
                "    const source = Uint8Array.from({length: size}, (_, i) => sampleByte(i, " + UPLOAD_OFFSET + "));",
                "    const upload = await fetch(location.pathname + '/send', {",
                "      method: 'POST', headers: {'Content-Type': 'application/octet-stream'}, body: source",
                "    });",
                "    if (!upload.ok) throw Error('上传失败 ' + upload.status);",
                "    result.textContent = '双向传输校验通过，上传 SHA-256 ' + await upload.text();",
                "  } catch (error) {",
                "    result.textContent = '测试失败 ' + error.message;",
                "  } finally {",
                "    button.disabled = false;",
                "  }",
                "};",
                "</script>",
                "</html>");
        Response response = newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", content);
        response.addHeader("Cache-Control", "no-store");
        return response;
    }

    @Override public Response serve(IHTTPSession session) {
        String path = session.getUri();
        if (session.getMethod() == Method.GET && path.equals(pagePath)) {
            return page();
        }
        if (session.getMethod() == Method.GET && path.equals(pagePath + "/receive")) {
            System.out.println("DOWNLOAD bytes=" + SAMPLE_SIZE + " sha256=" + DOWNLOAD_SHA256);
            return newFixedLengthResponse(Response.Status.OK, "application/octet-stream",
                    new ByteArrayInputStream(DOWNLOAD_SAMPLE), SAMPLE_SIZE);
        }
        if (session.getMethod() == Method.POST && path.equals(pagePath + "/send")) {
            return upload(session);
        }
        return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not found");
    }

    private static Response upload(IHTTPSession session) {
        if (!Integer.toString(SAMPLE_SIZE).equals(session.getHeaders().get("content-length"))) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "Expected a 32 KiB sample");
        }
        byte[] received = new byte[SAMPLE_SIZE];
        try {
            new DataInputStream(session.getInputStream()).readFully(received);
        } catch (IOException e) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "Incomplete upload");
        }
        if (!MessageDigest.isEqual(received, UPLOAD_SAMPLE)) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", "Upload content mismatch");
        }
        System.out.println("UPLOAD_OK bytes=" + received.length + " sha256=" + UPLOAD_SHA256);
        return newFixedLengthResponse(Response.Status.OK, "text/plain", UPLOAD_SHA256);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3 || !args[0].matches("(?:[0-9]{1,3}\\.){3}[0-9]{1,3}")
                || !args[2].matches("[0-9a-f]{24}")) {
            throw new IllegalArgumentException("Usage: HiCarLinkProbe <local-ipv4> <port> <24-hex-token>");
        }
        InetAddress bind = InetAddress.getByName(args[0]);
        if (bind.isAnyLocalAddress() || bind.isMulticastAddress()) {
            throw new IllegalArgumentException("Use the specific IPv4 address of the HiCar interface.");
        }
        int port = Integer.parseInt(args[1]);
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port must be between 1 and 65535.");
        }
        HiCarLinkProbe probe = new HiCarLinkProbe(bind.getHostAddress(), port, args[2]);
        probe.start(10_000, false);
        try {
            System.out.println("PROBE_READY");
            Thread.sleep(RUN_TIME_MS);
        } finally {
            probe.stop();
        }
    }
}
