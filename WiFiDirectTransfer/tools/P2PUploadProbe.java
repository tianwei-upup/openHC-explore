import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;

public final class P2PUploadProbe {
    private static final long MAX_BYTES = 128L * 1024 * 1024;

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage: P2PUploadProbe <transfer-page-url> <test-file>");
        }
        URI page = URI.create(args[0]);
        if (!"http".equals(page.getScheme()) || page.getHost() == null || page.getPort() < 1
                || page.getPort() > 65535 || page.getUserInfo() != null || page.getPath() == null
                || !page.getPath().matches("/[0-9a-f]{32}/")) {
            throw new IllegalArgumentException("Use the complete test URL shown by the transfer app.");
        }
        URI endpoint = page.resolve("upload");
        File file = new File(args[1]);
        long length = file.length();
        if (!file.isFile() || length <= 0 || length > MAX_BYTES) {
            throw new IllegalArgumentException("Choose a test file between 1 byte and 128 MiB.");
        }

        try (Socket socket = new Socket(); FileInputStream input = new FileInputStream(file)) {
            socket.connect(new InetSocketAddress(endpoint.getHost(), endpoint.getPort()), 5000);
            socket.setSoTimeout(7000);
            OutputStream output = socket.getOutputStream();
            String header = "PUT " + endpoint.getRawPath() + " HTTP/1.1\r\n"
                    + "Host: " + endpoint.getAuthority() + "\r\n"
                    + "Content-Type: application/octet-stream\r\n"
                    + "X-File-Name: openhc-test-mate.txt\r\n"
                    + "Content-Length: " + length + "\r\nConnection: close\r\n\r\n";
            output.write(header.getBytes(StandardCharsets.US_ASCII));
            byte[] buffer = new byte[4096];
            for (long remaining = length; remaining > 0;) {
                int count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (count < 0) throw new IOException("Test file was truncated during upload.");
                output.write(buffer, 0, count);
                remaining -= count;
            }
            output.flush();
            BufferedReader response = new BufferedReader(
                    new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            String status = response.readLine();
            if (status == null || !status.startsWith("HTTP/1.1 200 ")) {
                throw new IOException("Upload did not succeed: " + status);
            }
            System.out.println("UPLOAD_OK bytes=" + length);
        }
    }
}
