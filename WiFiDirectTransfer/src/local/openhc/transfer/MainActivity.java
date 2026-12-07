package local.openhc.transfer;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import local.openhc.transfer.diagnostics.ProbeLog;

public final class MainActivity extends Activity {
    private static final int PICK = 10, SAVE = 11, WIFI_PERMISSION = 12, EXPORT_LOG = 13;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService files = Executors.newSingleThreadExecutor();
    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private TextView status, details, fileStatus;
    private Button start, stop, pick, save;
    private TransferServer server;
    private File inbox;
    private boolean busy, ownsGroup, fileBusy;
    private int generation;
    private int clientCount;
    private String interfaceName, networkName;
    private ProbeLog log;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        log = new ProbeLog(this, "Magic9", "1.3");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll = new ScrollView(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(22 * getResources().getDisplayMetrics().density);
        panel.setPadding(padding, padding, padding, padding);
        scroll.addView(panel);
        setContentView(scroll);
        label(panel, "Wi-Fi 直连传文件", 26);
        status = label(panel, "先用 OpenHC 的热点模式连上无线 HiCar，再创建直连。", 16);
        details = label(panel, "", 18);
        details.setTextIsSelectable(true);
        start = button(panel, "创建独立直连", () -> begin());
        stop = button(panel, "停止直连", () -> end("已停止直连。"));
        pick = button(panel, "选择要发送的文件", () -> choose(PICK, Intent.ACTION_OPEN_DOCUMENT, null));
        save = button(panel, "保存收到的文件", () -> {
            if (server != null && server.incomingName() != null)
                choose(SAVE, Intent.ACTION_CREATE_DOCUMENT, server.incomingName());
        });
        fileStatus = label(panel, "", 16);
        button(panel, "导出诊断日志", () -> startActivityForResult(log.exportIntent(), EXPORT_LOG));
        manager = getSystemService(WifiP2pManager.class);
        if (manager != null) {
            channel = manager.initialize(this, getMainLooper(), () -> end("系统 Wi-Fi 直连接口已断开。"));
        }
        refreshButtons();
    }

    private void begin() {
        log.event("group_start_requested");
        if (channel == null) {
            log.event("p2p_interface_unavailable");
            status.setText("无法使用系统 Wi-Fi Direct 接口。");
            return;
        }
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.NEARBY_WIFI_DEVICES : Manifest.permission.ACCESS_FINE_LOCATION;
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            log.event("request_wifi_permission");
            requestPermissions(new String[]{permission}, WIFI_PERMISSION);
            return;
        }
        busy = true;
        refreshButtons();
        status.setText("正在检查 Wi-Fi Direct…");
        int attempt = ++generation;
        handler.postDelayed(() -> {
            if (generation == attempt && server == null) end("创建直连超时。请确认 WLAN 已开启。");
        }, 22000);
        try {
            manager.requestGroupInfo(channel, group -> {
                if (attempt != generation) return;
                log.event("preflight_existing_group=" + (group != null));
                if (group != null) {
                    end("系统已存在 Wi-Fi Direct 组。请先用 OpenHC 的热点模式建立 HiCar，再测试独立直连。");
                    return;
                }
                String unique = UUID.randomUUID().toString().replace("-", "");
                WifiP2pConfig config = new WifiP2pConfig.Builder()
                        .setNetworkName("DIRECT-OH-Transfer-" + unique.substring(0, 4))
                        .setPassphrase(unique.substring(4, 24))
                        .enablePersistentMode(false)
                        .build();
                manager.createGroup(channel, config, new GroupCreated(attempt));
                log.event("create_group_dispatched");
            });
        } catch (SecurityException failure) {
            end("系统拒绝访问 Wi-Fi Direct。请检查附近设备权限。");
        }
    }

    private final class GroupCreated implements WifiP2pManager.ActionListener {
        private final int attempt;

        GroupCreated(int attempt) {
            this.attempt = attempt;
        }

        @Override public void onSuccess() {
            if (attempt != generation) return;
            ownsGroup = true;
            log.event("create_group_accepted");
            status.setText("直连组正在启动…");
            findGroup(attempt);
        }

        @Override public void onFailure(int reason) {
            log.event("create_group_failed reason=" + reason);
            if (attempt == generation) end("创建直连失败，系统错误码 " + reason + "。");
        }
    }

    private void findGroup(int attempt) {
        manager.requestGroupInfo(channel, group -> {
            if (attempt != generation) return;
            try {
                if (group != null && group.isGroupOwner() && group.getInterface() != null
                        && group.getPassphrase() != null && !group.getPassphrase().isEmpty()) {
                    String ip = ipv4(group.getInterface());
                    if (ip != null) {
                        serveGroup(group, ip, attempt);
                        return;
                    }
                }
            } catch (IOException failure) {
                end("无法在直连网卡上启动文件服务。");
                return;
            }
            handler.postDelayed(() -> findGroup(attempt), 600);
        });
    }

    private void serveGroup(WifiP2pGroup group, String ip, int attempt) throws IOException {
        inbox = File.createTempFile("incoming-", ".part", getCacheDir());
        server = new TransferServer(ip, inbox, log::event);
        server.start(15000, true);
        log.event("group_owner_and_file_listener_ready");
        clientCount = group.getClientList().size();
        log.event("group_clients=" + clientCount);
        interfaceName = group.getInterface();
        networkName = group.getNetworkName();
        details.setText("Wi-Fi Direct 组\n" + networkName
                + "\n\n传文件地址\n" + server.url(ip));
        status.setText("直连已就绪。请用 Mate 40 Pro 的直连客户端配对 Magic9。");
        busy = false;
        refreshButtons();
        handler.postDelayed(() -> watchGroup(attempt), 1500);
    }

    private void watchGroup(int attempt) {
        if (attempt != generation || server == null) return;
        manager.requestGroupInfo(channel, group -> {
            if (attempt != generation || server == null) return;
            if (group == null || !interfaceName.equals(group.getInterface())
                    || !networkName.equals(group.getNetworkName())) {
                ownsGroup = false;
                end("直连组已断开。");
                return;
            }
            int clients = group.getClientList().size();
            if (clients != clientCount) {
                clientCount = clients;
                log.event("group_clients=" + clients);
            }
            refreshButtons();
            handler.postDelayed(() -> watchGroup(attempt), 1500);
        });
    }

    private void end(String message) {
        log.event("session_end group_owned=" + ownsGroup + " listener_running=" + (server != null)
                + " message=" + message);
        ++generation;
        if (server != null) {
            server.closeTransfer();
            server = null;
        }
        if (ownsGroup && channel != null) {
            ownsGroup = false;
            manager.removeGroup(channel, null);
        }
        busy = false;
        fileBusy = false;
        details.setText("");
        status.setText(message);
        fileStatus.setText("");
        refreshButtons();
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (code == WIFI_PERMISSION) {
            boolean granted = grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED;
            log.event("wifi_permission_granted=" + granted);
            if (granted) begin();
        }
    }

    private void choose(int code, String action, String filename) {
        Intent intent = new Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        if (filename != null) intent.putExtra(Intent.EXTRA_TITLE, filename);
        startActivityForResult(intent, code);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (code == EXPORT_LOG) {
            files.execute(() -> {
                boolean exported;
                try {
                    log.exportTo(uri);
                    exported = true;
                } catch (IOException | SecurityException failure) {
                    log.event("export_failed issue=" + failure.getClass().getSimpleName());
                    exported = false;
                }
                String message = exported ? "诊断日志已保存。" : "诊断日志导出失败。";
                runOnUiThread(() -> fileStatus.setText(message));
            });
            return;
        }
        if (server == null || (code != PICK && code != SAVE)) return;
        TransferServer transfer = server;
        File received = inbox;
        fileBusy = true;
        refreshButtons();
        files.execute(() -> {
            File copy = null;
            String message;
            try {
                if (code == PICK) {
                    String name = filename(uri);
                    copy = File.createTempFile("outgoing-", ".part", getCacheDir());
                    long bytes;
                    try (InputStream input = getContentResolver().openInputStream(uri);
                         OutputStream output = new FileOutputStream(copy)) {
                        bytes = copyFile(input, output);
                    }
                    log.event("outgoing_file_ready bytes=" + bytes);
                    message = "可下载：" + name;
                    File ready = copy;
                    runOnUiThread(() -> {
                        if (transfer == server) transfer.share(ready, name);
                        else ready.delete();
                    });
                } else {
                    long bytes;
                    try (InputStream input = new FileInputStream(received);
                         OutputStream output = getContentResolver().openOutputStream(uri)) {
                        bytes = copyFile(input, output);
                    }
                    transfer.clearIncoming();
                    log.event("incoming_file_saved bytes=" + bytes);
                    message = "已保存。";
                }
            } catch (IOException | SecurityException failure) {
                log.event("file_operation_failed operation=" + (code == PICK ? "select" : "save")
                        + " issue=" + failure.getClass().getSimpleName());
                if (copy != null) copy.delete();
                message = "文件操作失败。发送文件需为 1 字节到 128 MiB。";
            }
            String resultMessage = message;
            runOnUiThread(() -> {
                if (transfer != server) return;
                fileBusy = false;
                fileStatus.setText(resultMessage);
                refreshButtons();
            });
        });
    }

    private void refreshButtons() {
        start.setEnabled(!busy && server == null);
        stop.setEnabled(!fileBusy && server != null);
        pick.setEnabled(!fileBusy && server != null);
        String name = server == null ? null : server.incomingName();
        save.setEnabled(!fileBusy && name != null);
        save.setText(name == null ? "保存收到的文件" : "保存：" + name);
    }

    private String filename(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
        }
        return "shared-file";
    }

    private static long copyFile(InputStream input, OutputStream output) throws IOException {
        if (input == null || output == null) throw new IOException("File unavailable");
        byte[] buffer = new byte[65536];
        long size = 0;
        int count;
        while ((count = input.read(buffer)) != -1) {
            size += count;
            if (size > TransferServer.MAX_BYTES) throw new IOException("File too large");
            output.write(buffer, 0, count);
        }
        if (size == 0) throw new IOException("Empty file");
        return size;
    }

    private static String ipv4(String name) throws IOException {
        NetworkInterface iface = NetworkInterface.getByName(name);
        if (iface == null) return null;
        Enumeration<InetAddress> addresses = iface.getInetAddresses();
        while (addresses.hasMoreElements()) {
            InetAddress address = addresses.nextElement();
            if (address instanceof Inet4Address && !address.isLoopbackAddress()) return address.getHostAddress();
        }
        return null;
    }

    private TextView label(LinearLayout parent, String title, int size) {
        TextView view = new TextView(this);
        view.setText(title);
        view.setTextSize(size);
        view.setPadding(0, 12, 0, 12);
        parent.addView(view);
        return view;
    }

    private Button button(LinearLayout parent, String title, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setOnClickListener(view -> action.run());
        parent.addView(button);
        return button;
    }

    @Override protected void onDestroy() {
        end("");
        handler.removeCallbacksAndMessages(null);
        files.shutdown();
        if (channel != null) channel.close();
        super.onDestroy();
    }
}
