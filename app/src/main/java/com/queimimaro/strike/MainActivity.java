package com.queimimaro.strike;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.webkit.WebViewAssetLoader;
import androidx.webkit.WebViewClientCompat;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends android.app.Activity {
    private static final String VERSION_URL =
            "https://raw.githubusercontent.com/queimimaro-coder/Jogo/main/game/version.json";
    private static final String GAME_URL =
            "https://raw.githubusercontent.com/queimimaro-coder/Jogo/main/game/index.html";
    private static final String LOCAL_GAME_URL =
            "https://appassets.androidplatform.net/assets/index.html";
    private static final long UPDATE_CHECK_INTERVAL_MS = 30L * 60L * 1000L;
    private static final int MAX_GAME_BYTES = 64 * 1024 * 1024;

    private WebView webView;
    private File gameDirectory;
    private File gameFile;
    private File versionFile;
    private WebViewAssetLoader assetLoader;
    private final ExecutorService updateExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean updateCheckRunning = new AtomicBoolean(false);
    private volatile boolean activityVisible = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        enterImmersiveMode();

        gameDirectory = new File(getFilesDir(), "game");
        gameFile = new File(gameDirectory, "index.html");
        versionFile = new File(gameDirectory, "version.json");

        try {
            if (!gameDirectory.exists() && !gameDirectory.mkdirs()) {
                throw new IOException("Não foi possível preparar os arquivos do jogo.");
            }
            copyBundledFileIfMissing("game/index.html", gameFile);
            copyBundledFileIfMissing("game/version.json", versionFile);
        } catch (IOException e) {
            Toast.makeText(this, "Falha ao preparar o jogo: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        assetLoader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.InternalStoragePathHandler(this, gameDirectory))
                .build();

        webView = new WebView(this);
        webView.setBackgroundColor(0xFF15191D);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setSupportMultipleWindows(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);

        webView.setWebViewClient(new WebViewClientCompat() {
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(
                    WebView view, WebResourceRequest request) {
                return assetLoader.shouldInterceptRequest(request.getUrl());
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        setContentView(webView);
        activityVisible = true;
        loadLocalGame();

        // O jogo abre imediatamente. A atualização é baixada em segundo plano e
        // só pede para reiniciar se uma nova versão estiver pronta.
        checkForUpdates(false);
    }

    private void copyBundledFileIfMissing(String assetName, File destination) throws IOException {
        if (destination.isFile() && destination.length() > 0) return;
        File temporary = new File(destination.getParentFile(), destination.getName() + ".tmp");
        try (InputStream in = getAssets().open(assetName);
             FileOutputStream out = new FileOutputStream(temporary)) {
            copyStream(in, out, MAX_GAME_BYTES);
            out.getFD().sync();
        }
        if (destination.exists() && !destination.delete()) {
            throw new IOException("Não foi possível substituir " + destination.getName());
        }
        if (!temporary.renameTo(destination)) {
            throw new IOException("Não foi possível salvar " + destination.getName());
        }
    }

    private void loadLocalGame() {
        if (webView != null) {
            webView.loadUrl(LOCAL_GAME_URL + "?local=" + System.currentTimeMillis());
        }
    }

    private void checkForUpdates(boolean force) {
        if (isFinishing() || !updateCheckRunning.compareAndSet(false, true)) return;
        updateExecutor.execute(() -> {
            try {
                JSONObject local = readJsonFile(versionFile);
                long lastCheck = getPreferences(MODE_PRIVATE).getLong("last_update_check", 0L);
                long now = System.currentTimeMillis();
                if (!force && now - lastCheck < UPDATE_CHECK_INTERVAL_MS) return;
                getPreferences(MODE_PRIVATE).edit().putLong("last_update_check", now).apply();

                JSONObject remote = readJsonFromUrl(VERSION_URL + "?t=" + now);
                long localCode = local.optLong("versionCode", 0L);
                long remoteCode = remote.optLong("versionCode", 0L);
                if (remoteCode <= localCode) return;

                String expectedHash = remote.optString("sha256", "").trim().toLowerCase();
                if (expectedHash.length() != 64) {
                    throw new IOException("Manifesto de atualização sem SHA-256 válido.");
                }

                File temporary = new File(gameDirectory, "index.html.download");
                downloadFile(GAME_URL + "?v=" + remoteCode + "&t=" + now, temporary);
                String actualHash = sha256(temporary);
                if (!expectedHash.equals(actualHash)) {
                    //noinspection ResultOfMethodCallIgnored
                    temporary.delete();
                    throw new IOException("A verificação de integridade da atualização falhou.");
                }

                File backup = new File(gameDirectory, "index.html.previous");
                if (backup.exists()) //noinspection ResultOfMethodCallIgnored
                    backup.delete();
                if (gameFile.exists() && !gameFile.renameTo(backup)) {
                    throw new IOException("Não foi possível guardar a versão atual.");
                }
                if (!temporary.renameTo(gameFile)) {
                    if (backup.exists()) //noinspection ResultOfMethodCallIgnored
                        backup.renameTo(gameFile);
                    throw new IOException("Não foi possível aplicar a atualização.");
                }
                writeText(versionFile, remote.toString());
                if (backup.exists()) //noinspection ResultOfMethodCallIgnored
                    backup.delete();

                String newVersion = remote.optString("version", "nova versão")
                        + " (build " + remoteCode + ")";
                runOnUiThread(() -> showUpdateReady(newVersion));
            } catch (Exception ignored) {
                // Falhas de rede não impedem o jogo atual de abrir.
            } finally {
                updateCheckRunning.set(false);
            }
        });
    }

    private void showUpdateReady(String version) {
        if (!activityVisible || isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("Atualização pronta")
                .setMessage("A versão " + version + " foi baixada. Reinicie o jogo agora para aplicá-la? "
                        + "Você também pode escolher Depois; a nova versão será aberta na próxima vez.")
                .setPositiveButton("Reiniciar agora", (dialog, which) -> loadLocalGame())
                .setNegativeButton("Depois", (dialog, which) ->
                        Toast.makeText(this, "Atualização salva para a próxima abertura.", Toast.LENGTH_SHORT).show())
                .setCancelable(true)
                .show();
    }

    private JSONObject readJsonFile(File file) throws Exception {
        try (FileInputStream in = new FileInputStream(file)) {
            return new JSONObject(new String(readAll(in, 1024 * 1024), StandardCharsets.UTF_8));
        }
    }

    private JSONObject readJsonFromUrl(String address) throws Exception {
        HttpURLConnection connection = openConnection(address);
        try (InputStream in = connection.getInputStream()) {
            return new JSONObject(new String(readAll(in, 1024 * 1024), StandardCharsets.UTF_8));
        } finally {
            connection.disconnect();
        }
    }

    private void downloadFile(String address, File destination) throws Exception {
        HttpURLConnection connection = openConnection(address);
        try (InputStream in = connection.getInputStream();
             FileOutputStream out = new FileOutputStream(destination)) {
            copyStream(in, out, MAX_GAME_BYTES);
            out.getFD().sync();
        } finally {
            connection.disconnect();
        }
    }

    private HttpURLConnection openConnection(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(9000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(true);
        connection.setUseCaches(false);
        connection.setRequestProperty("Cache-Control", "no-cache");
        connection.setRequestProperty("User-Agent", "QueimimaroStrike-Android/1.0");
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) {
            connection.disconnect();
            throw new IOException("HTTP " + status);
        }
        return connection;
    }

    private void copyStream(InputStream in, FileOutputStream out, int limit) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        int read;
        int total = 0;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > limit) throw new IOException("Arquivo de atualização maior que o limite permitido.");
            out.write(buffer, 0, read);
        }
    }

    private byte[] readAll(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        int total = 0;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > limit) throw new IOException("Resposta remota muito grande.");
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private String sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[32 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) digest.update(buffer, 0, read);
        }
        StringBuilder result = new StringBuilder();
        for (byte value : digest.digest()) result.append(String.format("%02x", value & 0xff));
        return result.toString();
    }

    private void writeText(File file, String content) throws IOException {
        File temporary = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temporary)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        if (file.exists() && !file.delete()) throw new IOException("Não foi possível atualizar o manifesto.");
        if (!temporary.renameTo(file)) throw new IOException("Não foi possível salvar o manifesto atualizado.");
    }

    private void enterImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityVisible = true;
        enterImmersiveMode();
        if (webView != null) checkForUpdates(false);
    }

    @Override
    protected void onPause() {
        activityVisible = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.loadUrl("about:blank");
            webView.destroy();
            webView = null;
        }
        updateExecutor.shutdownNow();
        super.onDestroy();
    }
}
