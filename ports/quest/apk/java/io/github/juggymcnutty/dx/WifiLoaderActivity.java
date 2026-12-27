package io.github.juggymcnutty.dx;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Standalone Wi-Fi Game File Loader for Deus Ex VR (Meta Quest).
 *
 * Shown automatically on startup when /sdcard/Games/DeusEx is missing or incomplete
 * (or when launched directly for adding/updating game files). Hosts a lightweight
 * local HTTP server on port 8080 so the user can select their Steam or GOG Deus Ex
 * folder (or a .zip) from any PC or phone browser on the same Wi-Fi network.
 */
public class WifiLoaderActivity extends Activity {
    private static final String TAG = "DXWifiLoader";
    public static final String GAME_DIR_PATH = "/sdcard/Games/DeusEx";
    public static final int HTTP_PORT = 8080;

    private static final String[] REQUIRED_FOLDERS = {
        "System", "Maps", "Textures", "Sounds", "Music", "Help"
    };
    private static final Set<String> ALLOWED_FOLDERS = new HashSet<>(Arrays.asList(
        "system", "maps", "textures", "sounds", "music", "help"
    ));

    private Handler uiHandler;
    private TextView urlText;
    private TextView statusText;
    private TextView checklistText;
    private ProgressBar progressBar;
    private Button permButton;
    private Button launchButton;

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService workerPool;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicLong totalUploadedBytes = new AtomicLong(0);
    private final AtomicLong totalUploadedFiles = new AtomicLong(0);

    public static boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= 30) {
            return Environment.isExternalStorageManager();
        }
        return true;
    }

    public static boolean hasRequiredGameFiles() {
        if (!hasStoragePermission()) {
            return false;
        }
        File root = new File(GAME_DIR_PATH);
        if (!root.isDirectory()) {
            return false;
        }
        for (String folder : REQUIRED_FOLDERS) {
            File sub = findFolderIgnoreCase(root, folder);
            if (sub == null || !sub.isDirectory()) {
                return false;
            }
            String[] list = sub.list();
            if (list == null || list.length == 0) {
                return false;
            }
        }
        // Verify core Deus Ex package exists in System/
        File sys = findFolderIgnoreCase(root, "System");
        return sys != null && findFileIgnoreCase(sys, "DeusEx.u") != null;
    }

    private static File findFolderIgnoreCase(File parent, String name) {
        File direct = new File(parent, name);
        if (direct.isDirectory()) return direct;
        File[] children = parent.listFiles();
        if (children != null) {
            for (File f : children) {
                if (f.isDirectory() && f.getName().equalsIgnoreCase(name))
                    return f;
            }
        }
        return null;
    }

    private static File findFileIgnoreCase(File parent, String name) {
        File direct = new File(parent, name);
        if (direct.isFile()) return direct;
        File[] children = parent.listFiles();
        if (children != null) {
            for (File f : children) {
                if (f.isFile() && f.getName().equalsIgnoreCase(name))
                    return f;
            }
        }
        return null;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        uiHandler = new Handler(Looper.getMainLooper());
        buildUi();
        startHttpServer();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        stopHttpServer();
        super.onDestroy();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0B1018"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(64, 48, 64, 48);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("DEUS EX VR — WI-FI GAME LOADER");
        title.setTextColor(Color.parseColor("#38E8D8"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Original Deus Ex (GOTY / 1112fm) game files are needed in:\n" + GAME_DIR_PATH);
        subtitle.setTextColor(Color.parseColor("#B8C8DC"));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, 16, 0, 24);
        root.addView(subtitle);

        urlText = new TextView(this);
        urlText.setTextColor(Color.parseColor("#FFE45E"));
        urlText.setBackgroundColor(Color.parseColor("#162232"));
        urlText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        urlText.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        urlText.setGravity(Gravity.CENTER);
        urlText.setPadding(36, 24, 36, 24);
        root.addView(urlText);

        TextView hint = new TextView(this);
        hint.setText("Open the address above in your PC or phone browser (same Wi-Fi),\nthen pick your Steam or GOG 'Deus Ex' folder to upload automatically.");
        hint.setTextColor(Color.parseColor("#90A4BE"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, 14, 0, 24);
        root.addView(hint);

        checklistText = new TextView(this);
        checklistText.setTextColor(Color.parseColor("#E0ECF8"));
        checklistText.setTypeface(Typeface.MONOSPACE);
        checklistText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        checklistText.setBackgroundColor(Color.parseColor("#111A26"));
        checklistText.setPadding(32, 20, 32, 20);
        root.addView(checklistText);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pbParams.topMargin = 20;
        root.addView(progressBar, pbParams);

        statusText = new TextView(this);
        statusText.setTextColor(Color.parseColor("#A8C0D8"));
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(0, 12, 0, 24);
        root.addView(statusText);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER);

        permButton = new Button(this);
        permButton.setText("Grant Storage Permission");
        permButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestStoragePermission();
            }
        });
        btnRow.addView(permButton);

        launchButton = new Button(this);
        launchButton.setText("Launch Deus Ex VR");
        launchButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchGame();
            }
        });
        btnRow.addView(launchButton);

        root.addView(btnRow);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (Exception e) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION);
                startActivity(intent);
            }
        }
    }

    private void launchGame() {
        stopHttpServer();
        Intent intent = new Intent(this, DXActivity.class);
        intent.putExtra("skip_wifi_check", true);
        startActivity(intent);
        finish();
    }

    private void refreshStatus() {
        String ip = getLocalIpv4Address();
        if (ip != null) {
            urlText.setText("http://" + ip + ":" + HTTP_PORT);
        } else {
            urlText.setText("No Wi-Fi detected — connect Quest to Wi-Fi");
        }

        boolean perm = hasStoragePermission();
        permButton.setVisibility(perm ? View.GONE : View.VISIBLE);

        File root = new File(GAME_DIR_PATH);
        StringBuilder sb = new StringBuilder();
        int readyCount = 0;
        for (String folder : REQUIRED_FOLDERS) {
            File sub = perm && root.isDirectory() ? findFolderIgnoreCase(root, folder) : null;
            int count = 0;
            if (sub != null && sub.isDirectory()) {
                String[] list = sub.list();
                count = list == null ? 0 : list.length;
            }
            boolean ok = count > 0;
            if (folder.equals("System") && ok) {
                ok = findFileIgnoreCase(sub, "DeusEx.u") != null;
            }
            if (ok) readyCount++;
            sb.append(ok ? "[ OK ] " : "[ -- ] ");
            sb.append(String.format(Locale.US, "%-10s (%d files)\n", folder, count));
        }
        checklistText.setText(sb.toString().trim());

        boolean allReady = perm && hasRequiredGameFiles();
        launchButton.setEnabled(allReady);
        if (!perm) {
            statusText.setText("Step 1: Tap 'Grant Storage Permission' so the headset can save game files.");
        } else if (allReady) {
            progressBar.setProgress(100);
            statusText.setText("All 6 Deus Ex folders detected! Tap 'Launch Deus Ex VR' to play.");
        } else {
            int pct = (readyCount * 100) / REQUIRED_FOLDERS.length;
            if (progressBar.getProgress() < pct) progressBar.setProgress(pct);
            long files = totalUploadedFiles.get();
            if (files > 0) {
                double mb = totalUploadedBytes.get() / (1024.0 * 1024.0);
                statusText.setText(String.format(Locale.US,
                    "Uploaded %d files (%.1f MB) — waiting for remaining folders...", files, mb));
            } else {
                statusText.setText("Waiting for files from your PC/phone browser...");
            }
        }
    }

    private void postStatus(final String msg, final int progress) {
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                if (progress >= 0) progressBar.setProgress(Math.min(100, progress));
                statusText.setText(msg);
                refreshStatus();
            }
        });
    }

    private static String getLocalIpv4Address() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isUp() || nif.isLoopback()) continue;
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to get Wi-Fi IP", e);
        }
        return null;
    }

    private void startHttpServer() {
        if (running.getAndSet(true)) return;
        workerPool = Executors.newFixedThreadPool(4);
        acceptThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    serverSocket = new ServerSocket(HTTP_PORT);
                    Log.i(TAG, "Wi-Fi Loader listening on port " + HTTP_PORT);
                    while (running.get()) {
                        final Socket client = serverSocket.accept();
                        workerPool.execute(new Runnable() {
                            @Override
                            public void run() {
                                handleClient(client);
                            }
                        });
                    }
                } catch (IOException e) {
                    if (running.get()) {
                        Log.e(TAG, "HTTP server error", e);
                    }
                }
            }
        }, "DXWifiLoader-Accept");
        acceptThread.start();
    }

    private void stopHttpServer() {
        running.set(false);
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {}
        serverSocket = null;
        if (workerPool != null) {
            workerPool.shutdownNow();
            workerPool = null;
        }
    }

    private void handleClient(Socket socket) {
        try {
            socket.setSoTimeout(60000);
            BufferedInputStream in = new BufferedInputStream(socket.getInputStream(), 65536);
            OutputStream out = socket.getOutputStream();

            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String target = parts[1];

            long contentLength = 0;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String key = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    String val = line.substring(colon + 1).trim();
                    if (key.equals("content-length")) {
                        try { contentLength = Long.parseLong(val); } catch (NumberFormatException ignored) {}
                    }
                }
            }

            if (method.equals("GET") && (target.equals("/") || target.startsWith("/?"))) {
                sendResponse(out, 200, "text/html; charset=utf-8", buildWebPageHtml().getBytes(StandardCharsets.UTF_8));
            } else if (method.equals("GET") && target.equals("/api/status")) {
                sendResponse(out, 200, "application/json", buildStatusJson().getBytes(StandardCharsets.UTF_8));
            } else if (method.equals("POST") && target.startsWith("/api/upload?")) {
                handleFileUpload(in, out, target, contentLength);
            } else if (method.equals("POST") && target.equals("/api/upload-zip")) {
                handleZipUpload(in, out, contentLength);
            } else if (method.equals("POST") && target.equals("/api/launch")) {
                if (hasRequiredGameFiles()) {
                    sendResponse(out, 200, "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() { launchGame(); }
                    });
                } else {
                    sendResponse(out, 400, "application/json", "{\"ok\":false,\"error\":\"Game files incomplete\"}".getBytes(StandardCharsets.UTF_8));
                }
            } else {
                sendResponse(out, 404, "text/plain", "Not Found".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            Log.w(TAG, "Client error: " + e.getMessage());
        } finally {
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private void handleFileUpload(InputStream in, OutputStream out, String target, long contentLength) throws IOException {
        if (!hasStoragePermission()) {
            sendResponse(out, 403, "application/json", "{\"ok\":false,\"error\":\"Grant Storage Permission on Quest first\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        String relPath = getQueryParam(target, "path");
        String cleanRel = sanitizeGameRelativePath(relPath);
        if (cleanRel == null) {
            // Drain body cleanly and skip non-game files
            drainBytes(in, contentLength);
            sendResponse(out, 200, "application/json", "{\"ok\":true,\"skipped\":true}".getBytes(StandardCharsets.UTF_8));
            return;
        }

        File dest = new File(GAME_DIR_PATH, cleanRel);
        File parent = dest.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            drainBytes(in, contentLength);
            sendResponse(out, 500, "application/json", "{\"ok\":false,\"error\":\"mkdir failed\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }

        File tmp = new File(dest.getPath() + ".part");
        long written = 0;
        byte[] buf = new byte[65536];
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            long remaining = contentLength;
            while (remaining > 0) {
                int toRead = (int) Math.min(buf.length, remaining);
                int got = in.read(buf, 0, toRead);
                if (got <= 0) break;
                fos.write(buf, 0, got);
                remaining -= got;
                written += got;
            }
        }
        if (written != contentLength) {
            tmp.delete();
            sendResponse(out, 400, "application/json", "{\"ok\":false,\"error\":\"Incomplete upload\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        if (dest.exists()) dest.delete();
        if (!tmp.renameTo(dest)) {
            tmp.delete();
            sendResponse(out, 500, "application/json", "{\"ok\":false,\"error\":\"Rename failed\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }

        totalUploadedBytes.addAndGet(written);
        long count = totalUploadedFiles.incrementAndGet();
        if ((count % 5) == 0 || cleanRel.toLowerCase(Locale.US).endsWith("deusex.u")) {
            postStatus("Received " + cleanRel, -1);
        }
        sendResponse(out, 200, "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
    }

    private void handleZipUpload(InputStream in, OutputStream out, long contentLength) throws IOException {
        if (!hasStoragePermission()) {
            sendResponse(out, 403, "application/json", "{\"ok\":false,\"error\":\"Grant Storage Permission on Quest first\"}".getBytes(StandardCharsets.UTF_8));
            return;
        }
        File cacheZip = new File(getCacheDir(), "upload.zip");
        byte[] buf = new byte[65536];
        long remaining = contentLength;
        try (FileOutputStream fos = new FileOutputStream(cacheZip)) {
            while (remaining > 0) {
                int got = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                if (got <= 0) break;
                fos.write(buf, 0, got);
                remaining -= got;
            }
        }
        int extracted = 0;
        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new java.io.FileInputStream(cacheZip), 65536))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                String cleanRel = sanitizeGameRelativePath(entry.getName());
                if (cleanRel == null) continue;
                File dest = new File(GAME_DIR_PATH, cleanRel);
                File parent = dest.getParentFile();
                if (parent != null) parent.mkdirs();
                try (FileOutputStream fos = new FileOutputStream(dest)) {
                    int got;
                    while ((got = zis.read(buf)) > 0) {
                        fos.write(buf, 0, got);
                        totalUploadedBytes.addAndGet(got);
                    }
                }
                extracted++;
                totalUploadedFiles.incrementAndGet();
            }
        } finally {
            cacheZip.delete();
        }
        postStatus("Extracted " + extracted + " files from ZIP", -1);
        sendResponse(out, 200, "application/json",
            ("{\"ok\":true,\"extracted\":" + extracted + "}").getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Normalizes an uploaded path (e.g. "Deus Ex/Maps/01_NYC_UNATCOIsland.dx" or
     * "Maps/01_NYC_UNATCOIsland.dx") to "<CanonicalFolder>/<filename>", rejecting
     * traversal or anything outside the 6 required Deus Ex folders.
     */
    private static String sanitizeGameRelativePath(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        String norm = raw.replace('\\', '/');
        if (norm.contains("..")) return null;
        String[] segs = norm.split("/");
        int startIdx = -1;
        for (int i = 0; i < segs.length - 1; i++) {
            if (ALLOWED_FOLDERS.contains(segs[i].toLowerCase(Locale.US))) {
                startIdx = i;
                break;
            }
        }
        if (startIdx < 0) return null;
        String folderLower = segs[startIdx].toLowerCase(Locale.US);
        String canonicalFolder = folderLower.substring(0, 1).toUpperCase(Locale.US) + folderLower.substring(1);
        StringBuilder rel = new StringBuilder(canonicalFolder);
        for (int i = startIdx + 1; i < segs.length; i++) {
            String s = segs[i];
            if (s.isEmpty() || s.equals(".") || s.equals("..")) return null;
            rel.append('/').append(s);
        }
        return rel.toString();
    }

    private String buildStatusJson() {
        boolean perm = hasStoragePermission();
        boolean ready = hasRequiredGameFiles();
        File root = new File(GAME_DIR_PATH);
        StringBuilder folders = new StringBuilder("{");
        for (int i = 0; i < REQUIRED_FOLDERS.length; i++) {
            String f = REQUIRED_FOLDERS[i];
            File sub = perm && root.isDirectory() ? findFolderIgnoreCase(root, f) : null;
            int count = 0;
            if (sub != null && sub.isDirectory()) {
                String[] list = sub.list();
                count = list == null ? 0 : list.length;
            }
            if (i > 0) folders.append(',');
            folders.append('"').append(f).append("\":").append(count);
        }
        folders.append('}');
        return "{\"permission\":" + perm + ",\"ready\":" + ready + ",\"folders\":" + folders + "}";
    }

    private static String getQueryParam(String target, String key) {
        int q = target.indexOf('?');
        if (q < 0) return null;
        String[] pairs = target.substring(q + 1).split("&");
        for (String p : pairs) {
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).equals(key)) {
                try {
                    return URLDecoder.decode(p.substring(eq + 1), "UTF-8");
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    private static void drainBytes(InputStream in, long count) throws IOException {
        byte[] buf = new byte[16384];
        while (count > 0) {
            int got = in.read(buf, 0, (int) Math.min(buf.length, count));
            if (got <= 0) break;
            count -= got;
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') baos.write(b);
        }
        if (b == -1 && baos.size() == 0) return null;
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void sendResponse(OutputStream out, int code, String contentType, byte[] body) throws IOException {
        String status = code == 200 ? "OK" : code == 400 ? "Bad Request" : code == 403 ? "Forbidden" : code == 404 ? "Not Found" : "Internal Server Error";
        String hdr = "HTTP/1.1 " + code + " " + status + "\r\n" +
            "Content-Type: " + contentType + "\r\n" +
            "Content-Length: " + body.length + "\r\n" +
            "Connection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static String buildWebPageHtml() {
        return "<!doctype html><html><head><meta charset='utf-8'>"
            + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<title>Deus Ex VR — Wi-Fi Game Loader</title>"
            + "<style>"
            + "body{font-family:system-ui,sans-serif;background:#0b1018;color:#e0ecf8;max-width:680px;margin:32px auto;padding:0 20px;}"
            + "h1{color:#38e8d8;margin-bottom:6px;} .sub{color:#9ab0c8;margin-top:0;}"
            + ".card{background:#131c29;border:1px solid #223247;border-radius:10px;padding:20px;margin:16px 0;}"
            + "button{background:#1f8a82;color:#fff;border:none;border-radius:6px;padding:12px 20px;font-size:15px;font-weight:600;cursor:pointer;margin:6px 6px 6px 0;}"
            + "button:disabled{opacity:0.45;cursor:not-allowed;} button.launch{background:#2d9d48;}"
            + ".grid{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-top:10px;}"
            + ".pill{background:#0e1520;border:1px solid #243448;border-radius:6px;padding:8px 10px;font-family:monospace;font-size:13px;}"
            + ".ok{border-color:#2d9d48;color:#7cf29c;} .miss{color:#9ab0c8;}"
            + "progress{width:100%;height:18px;margin:10px 0;} #log{font-family:monospace;font-size:13px;color:#ffe45e;min-height:22px;}"
            + "</style></head><body>"
            + "<h1>Deus Ex VR — Wi-Fi Game Loader</h1>"
            + "<p class='sub'>Copy your Steam or GOG <b>Deus Ex (GOTY / 1112fm)</b> files straight to your Meta Quest 3 over Wi-Fi.</p>"
            + "<div class='card'><b>Quest Status</b><div id='perm' style='color:#ff9070;margin-top:6px'></div>"
            + "<div id='folders' class='grid'></div></div>"
            + "<div class='card'><b>Option 1 (Easiest): Pick your Deus Ex folder</b>"
            + "<p class='sub'>Select your Steam/GOG <code>Deus Ex</code> folder. Only <code>Help, Maps, Music, Sounds, System, Textures</code> are uploaded.</p>"
            + "<input id='dirInput' type='file' webkitdirectory multiple style='display:none'>"
            + "<button onclick=\"document.getElementById('dirInput').click()\">Select Deus Ex Folder</button>"
            + "<hr style='border:0;border-top:1px solid #223247;margin:16px 0'>"
            + "<b>Option 2: Upload a .zip of those 6 folders</b><br>"
            + "<input id='zipInput' type='file' accept='.zip' style='display:none'>"
            + "<button onclick=\"document.getElementById('zipInput').click()\">Upload Game .zip</button>"
            + "<progress id='prog' value='0' max='100'></progress>"
            + "<div id='log'>Ready.</div></div>"
            + "<button id='launchBtn' class='launch' disabled onclick='launchVR()'>Launch Deus Ex VR on Quest</button>"
            + "<script>"
            + "const ALLOWED=new Set(['system','maps','textures','sounds','music','help']);"
            + "async function refresh(){const r=await fetch('/api/status');const s=await r.json();"
            + "document.getElementById('perm').textContent=s.permission?'':'Tap Grant Storage Permission on your Quest first!';"
            + "const g=document.getElementById('folders');g.innerHTML='';"
            + "for(const [k,v] of Object.entries(s.folders)){const d=document.createElement('div');"
            + "d.className='pill '+(v>0?'ok':'miss');d.textContent=(v>0?'[OK] ':'[--] ')+k+' ('+v+')';g.appendChild(d);}"
            + "document.getElementById('launchBtn').disabled=!s.ready;}"
            + "function keepFile(f){const p=(f.webkitRelativePath||f.name).replace(/\\\\/g,'/').split('/');"
            + "for(let i=0;i<p.length-1;i++){if(ALLOWED.has(p[i].toLowerCase()))return true;}return false;}"
            + "document.getElementById('dirInput').onchange=async e=>{"
            + "const all=[...e.target.files].filter(keepFile);const log=document.getElementById('log');const prog=document.getElementById('prog');"
            + "if(!all.length){log.textContent='No Deus Ex folders (System/Maps/Textures/Sounds/Music/Help) found in that folder.';return;}"
            + "let total=all.reduce((a,f)=>a+f.size,0),sent=0,done=0;"
            + "for(const f of all){const rel=f.webkitRelativePath||f.name;"
            + "log.textContent=`Uploading (${++done}/${all.length}): ${rel}`;"
            + "const res=await fetch('/api/upload?path='+encodeURIComponent(rel),{method:'POST',body:f});"
            + "if(!res.ok){const j=await res.json().catch(()=>({}));log.textContent='Error: '+(j.error||res.status);return;}"
            + "sent+=f.size;prog.value=Math.round(sent*100/Math.max(total,1));if(done%8===0)refresh();}"
            + "log.textContent='Upload complete! Ready to launch Deus Ex VR.';prog.value=100;refresh();};"
            + "document.getElementById('zipInput').onchange=async e=>{"
            + "const f=e.target.files[0];if(!f)return;const log=document.getElementById('log');"
            + "log.textContent='Uploading & extracting '+f.name+'...';document.getElementById('prog').removeAttribute('value');"
            + "const res=await fetch('/api/upload-zip',{method:'POST',body:f});const j=await res.json();"
            + "document.getElementById('prog').value=j.ok?100:0;"
            + "log.textContent=j.ok?('Extracted '+j.extracted+' files! Ready to launch.'):('Error: '+j.error);refresh();};"
            + "async function launchVR(){await fetch('/api/launch',{method:'POST'});document.getElementById('log').textContent='Launching Deus Ex VR on Quest...';}"
            + "refresh();setInterval(refresh,4000);"
            + "</script></body></html>";
    }
}
