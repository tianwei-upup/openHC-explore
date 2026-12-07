package local.openhc.transfer.mate;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.net.wifi.WpsInfo;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.io.IOException;
import local.openhc.transfer.diagnostics.ProbeLog;

public final class MateActivity extends Activity {
    private static final int WIFI_PERMISSION = 20, EXPORT_LOG = 21;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private ConnectivityManager networks;
    private LinearLayout peers;
    private TextView status, wlanStatus;
    private EditText url;
    private Button scan, open, disconnect;
    private Set<String> originalWlan = Collections.emptySet();
    private boolean wlanChanged, scanning, joining, joined;
    private int scanGeneration;
    private long joinDeadline;
    private String ownerIp;
    private ProbeLog log;
    private int lastPeerCount = -1;
    private ConnectivityManager.NetworkCallback wifiObserver;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        log = new ProbeLog(this, "Mate40Pro", "1.2");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ScrollView scroll = new ScrollView(this);
        LinearLayout contents = new LinearLayout(this);
        contents.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(22 * getResources().getDisplayMetrics().density);
        contents.setPadding(padding, padding, padding, padding);
        scroll.addView(contents);
        setContentView(scroll);
        TextView title = text(contents, "HiCar 直连客户端");
        title.setTextSize(26);
        status = text(contents, "无线 HiCar 已投屏后，在 Magic9 创建传文件直连。");
        wlanStatus = text(contents, "");
        scan = button(contents, "搜索 Wi-Fi Direct 设备", this::startScan);
        peers = new LinearLayout(this);
        peers.setOrientation(LinearLayout.VERTICAL);
        contents.addView(peers);
        url = new EditText(this);
        url.setHint("Magic9 显示的完整 http:// 地址");
        url.setSingleLine(true);
        url.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        contents.addView(url);
        open = button(contents, "打开传文件页面", this::openPage);
        disconnect = button(contents, "结束传文件直连", this::disconnect);
        button(contents, "导出诊断日志", () -> startActivityForResult(log.exportIntent(), EXPORT_LOG));
        manager = getSystemService(WifiP2pManager.class);
        networks = getSystemService(ConnectivityManager.class);
        if (manager != null) channel = manager.initialize(this, getMainLooper(), null);
        watchWlan();
        renderButtons();
    }

    private void startScan() {
        log.event("discovery_requested");
        if (channel == null) {
            log.event("p2p_interface_unavailable");
            status.setText("此设备未提供可用的 Wi-Fi Direct 接口。");
            return;
        }
        String permission = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.NEARBY_WIFI_DEVICES : Manifest.permission.ACCESS_FINE_LOCATION;
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            log.event("request_wifi_permission");
            requestPermissions(new String[]{permission}, WIFI_PERMISSION);
            return;
        }
        scanning = true;
        int attempt = ++scanGeneration;
        originalWlan = currentWlan();
        wlanChanged = false;
        lastPeerCount = -1;
        log.event("wlan_baseline networks=" + originalWlan.size());
        updateWlan();
        renderButtons();
        manager.requestConnectionInfo(channel, existing -> {
            if (attempt != scanGeneration || !scanning) return;
            if (existing != null && existing.groupFormed) {
                log.event("discovery_blocked existing_p2p_group");
                scanning = false;
                status.setText("系统已有 Wi-Fi Direct 连接。请先用 OpenHC 的热点模式建立 HiCar，再测试独立直连。");
                renderButtons();
                return;
            }
            status.setText("正在搜索。请在 Magic9 上保持传文件工具运行。");
            manager.discoverPeers(channel, new Action(
                    () -> {
                        log.event("discovery_started");
                        pollPeers(attempt, SystemClock.elapsedRealtime() + 20000);
                    },
                    reason -> {
                        if (attempt != scanGeneration) return;
                        scanning = false;
                        log.event("discovery_failed reason=" + reason);
                        status.setText("无法搜索 Wi-Fi Direct 设备，系统错误码 " + reason + "。");
                        renderButtons();
                    }));
        });
    }

    private void pollPeers(int attempt, long deadline) {
        if (attempt != scanGeneration || !scanning) return;
        updateWlan();
        manager.requestPeers(channel, list -> {
            if (attempt != scanGeneration || !scanning) return;
            int count = list.getDeviceList().size();
            if (lastPeerCount != count) {
                lastPeerCount = count;
                log.event("discovered_peer_count=" + count);
            }
            peers.removeAllViews();
            for (WifiP2pDevice peer : list.getDeviceList()) {
                String name = peer.deviceName == null || peer.deviceName.isEmpty() ? peer.deviceAddress : peer.deviceName;
                button(peers, "连接 " + name, () -> join(peer));
            }
            if (SystemClock.elapsedRealtime() < deadline) {
                handler.postDelayed(() -> pollPeers(attempt, deadline), 1800);
            } else {
                scanning = false;
                log.event("discovery_window_ended peers=" + count);
                if (peers.getChildCount() == 0) status.setText("未找到设备。确认 Magic9 已创建直连后重新搜索。");
                renderButtons();
            }
        });
    }

    private void join(WifiP2pDevice peer) {
        if (joining || joined) return;
        scanning = false;
        joining = true;
        log.event("p2p_connect_requested advertised_group_owner=" + peer.isGroupOwner());
        int attempt = ++scanGeneration;
        peers.removeAllViews();
        status.setText("正在配对。若 Magic9 弹出请求，请在 Magic9 上确认。");
        renderButtons();
        WifiP2pConfig config = new WifiP2pConfig();
        config.deviceAddress = peer.deviceAddress;
        config.groupOwnerIntent = 0;
        config.wps.setup = WpsInfo.PBC;
        joinDeadline = SystemClock.elapsedRealtime() + 30000;
        manager.connect(channel, config, new Action(() -> {
            log.event("p2p_connect_accepted");
            pollConnection(attempt);
        }, reason -> {
            if (attempt != scanGeneration) return;
            log.event("p2p_connect_failed reason=" + reason);
            reset("Wi-Fi Direct 配对失败，系统错误码 " + reason + "。");
        }));
    }

    private void pollConnection(int attempt) {
        if (attempt != scanGeneration || (!joining && !joined)) return;
        updateWlan();
        manager.requestConnectionInfo(channel, info -> {
            if (attempt != scanGeneration) return;
            if (info != null && info.groupFormed && !info.isGroupOwner && info.groupOwnerAddress != null) {
                boolean firstJoin = !joined;
                joining = false;
                joined = true;
                ownerIp = info.groupOwnerAddress.getHostAddress();
                if (firstJoin) {
                    log.event("p2p_group_joined wlan_loss_seen=" + wlanChanged);
                    status.setText("Wi-Fi Direct 已连接。请确认 HiCar 画面仍在刷新，再打开传文件页面。");
                    renderButtons();
                }
            } else if (joined) {
                log.event("p2p_group_lost");
                reset("传文件直连已断开。");
                return;
            } else if (SystemClock.elapsedRealtime() >= joinDeadline) {
                log.event("p2p_connect_timeout");
                manager.cancelConnect(channel, null);
                reset("配对超时。请检查 Magic9 上的直连状态。");
                return;
            }
            handler.postDelayed(() -> pollConnection(attempt), 1000);
        });
    }

    private void openPage() {
        if (!joined) return;
        Uri address = Uri.parse(url.getText().toString().trim());
        int port;
        try {
            port = address.getPort();
        } catch (NumberFormatException failure) {
            port = -1;
        }
        boolean valid = "http".equals(address.getScheme()) && ownerIp != null
                && ownerIp.equals(address.getHost()) && port > 0 && port <= 65535
                && address.getUserInfo() == null && address.getPath() != null
                && address.getPath().matches("/[0-9a-f]{32}/");
        if (!valid) {
            log.event("browser_launch_rejected address_mismatch_or_format");
            url.setError("请输入 Magic9 显示的完整地址。");
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, address));
            log.event("browser_launched wlan_loss_seen=" + wlanChanged);
        } catch (ActivityNotFoundException failure) {
            log.event("browser_unavailable");
            status.setText("未找到可打开传文件页面的浏览器。");
        }
    }

    private void disconnect() {
        log.event("disconnect_requested joined=" + joined);
        if (joined) {
            manager.removeGroup(channel, new Action(() -> reset("已结束传文件直连。"),
                    reason -> status.setText("未能结束直连，系统错误码 " + reason + "。")));
        } else if (joining) {
            manager.cancelConnect(channel, new Action(() -> reset("已取消直连配对。"),
                    reason -> status.setText("未能取消配对，系统错误码 " + reason + "。")));
        }
    }

    private void reset(String message) {
        log.event("session_end message=" + message);
        ++scanGeneration;
        scanning = false;
        joining = false;
        joined = false;
        ownerIp = null;
        status.setText(message);
        updateWlan();
        renderButtons();
    }

    private Set<String> currentWlan() {
        Set<String> result = new TreeSet<>();
        for (Network network : networks.getAllNetworks()) {
            NetworkCapabilities caps = networks.getNetworkCapabilities(network);
            LinkProperties link = networks.getLinkProperties(network);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && link != null
                    && link.getInterfaceName() != null && !link.getInterfaceName().startsWith("p2p")) {
                result.add(network + "@" + link.getInterfaceName());
            }
        }
        return result;
    }

    private void updateWlan() {
        String message;
        if (originalWlan.isEmpty()) {
            message = "系统未提供配对前的 WLAN 状态。请观察 OpenHC 的 HiCar 画面。";
        } else {
            if (!currentWlan().containsAll(originalWlan)) recordWlanLoss("snapshot");
            message = wlanChanged ? "原 WLAN 曾离线或切换，请核对 HiCar 是否断开。"
                    : "仍检测到原 WLAN。请同时观察 HiCar 画面。";
        }
        if (!TextUtils.equals(wlanStatus.getText(), message)) {
            wlanStatus.setText(message);
        }
    }

    private void watchWlan() {
        wifiObserver = new ConnectivityManager.NetworkCallback() {
            @Override public void onLost(Network network) {
                for (String original : originalWlan) {
                    if (original.startsWith(network + "@")) {
                        recordWlanLoss("system_on_lost");
                        updateWlan();
                        return;
                    }
                }
            }
        };
        try {
            networks.registerNetworkCallback(new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifiObserver, handler);
        } catch (RuntimeException failure) {
            wifiObserver = null;
            log.event("wlan_observer_unavailable issue=" + failure.getClass().getSimpleName());
        }
    }

    private void recordWlanLoss(String source) {
        if (wlanChanged) return;
        wlanChanged = true;
        log.event("original_wlan_lost source=" + source + " p2p_joined=" + joined);
    }

    private void renderButtons() {
        scan.setEnabled(!scanning && !joining && !joined);
        open.setEnabled(joined);
        disconnect.setEnabled(joining || joined);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (code == WIFI_PERMISSION) {
            boolean granted = grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED;
            log.event("wifi_permission_granted=" + granted);
            if (granted) startScan();
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != EXPORT_LOG || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri destination = data.getData();
        new Thread(() -> {
            try {
                log.exportTo(destination);
                runOnUiThread(() -> android.widget.Toast.makeText(this, "诊断日志已保存。", android.widget.Toast.LENGTH_SHORT).show());
            } catch (IOException | SecurityException failure) {
                log.event("export_failed issue=" + failure.getClass().getSimpleName());
                runOnUiThread(() -> android.widget.Toast.makeText(this, "诊断日志导出失败。", android.widget.Toast.LENGTH_SHORT).show());
            }
        }, "diagnostics-export").start();
    }

    @Override protected void onDestroy() {
        log.event("activity_destroyed p2p_joined=" + joined);
        ++scanGeneration;
        handler.removeCallbacksAndMessages(null);
        if (wifiObserver != null) networks.unregisterNetworkCallback(wifiObserver);
        if (channel != null) channel.close();
        super.onDestroy();
    }

    private TextView text(LinearLayout parent, String content) {
        TextView view = new TextView(this);
        view.setText(content);
        view.setTextSize(16);
        view.setPadding(0, 12, 0, 12);
        parent.addView(view);
        return view;
    }

    private Button button(LinearLayout parent, String label, Runnable action) {
        Button view = new Button(this);
        view.setText(label);
        view.setOnClickListener(v -> action.run());
        parent.addView(view);
        return view;
    }

    private static final class Action implements WifiP2pManager.ActionListener {
        private final Runnable success;
        private final java.util.function.IntConsumer failure;

        Action(Runnable success, java.util.function.IntConsumer failure) {
            this.success = success;
            this.failure = failure;
        }

        @Override public void onSuccess() { success.run(); }
        @Override public void onFailure(int reason) { failure.accept(reason); }
    }
}
