package local.openhc.transfer.diagnostics;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;

public final class ProbeLog {
    private static final Object LOCK = new Object();
    private static final int MAX_BYTES = 128 * 1024;
    private final Context context;
    private final String role;
    private final String tag;
    private final File current, previous;

    public ProbeLog(Context context, String role, String version) {
        this.context = context.getApplicationContext();
        this.role = role;
        tag = "HiCarP2P-" + role;
        current = new File(context.getFilesDir(), "diagnostics.log");
        previous = new File(context.getFilesDir(), "diagnostics.previous.log");
        event("app_start version=" + version + " sdk=" + Build.VERSION.SDK_INT);
    }

    public void event(String message) {
        String line = Instant.now() + " elapsed_ms=" + SystemClock.elapsedRealtime()
                + " " + role + " " + message;
        Log.i(tag, line);
        byte[] encoded = (line + "\n").getBytes(StandardCharsets.UTF_8);
        synchronized (LOCK) {
            try {
                if (current.length() + encoded.length > MAX_BYTES) {
                    Files.move(current.toPath(), previous.toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
                try (FileOutputStream output = new FileOutputStream(current, true)) {
                    output.write(encoded);
                }
            } catch (IOException failure) {
                Log.w(tag, "diagnostics_write_failed " + failure.getClass().getSimpleName());
            }
        }
    }

    public Intent exportIntent() {
        return new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TITLE, "HiCar-P2P-" + role + ".txt");
    }

    public void exportTo(Uri destination) throws IOException {
        ByteArrayOutputStream snapshot = new ByteArrayOutputStream();
        synchronized (LOCK) {
            if (previous.isFile()) snapshot.write(Files.readAllBytes(previous.toPath()));
            if (current.isFile()) snapshot.write(Files.readAllBytes(current.toPath()));
        }
        try (OutputStream output = context.getContentResolver().openOutputStream(destination, "wt")) {
            if (output == null) throw new IOException("Destination unavailable");
            snapshot.writeTo(output);
        }
    }
}
