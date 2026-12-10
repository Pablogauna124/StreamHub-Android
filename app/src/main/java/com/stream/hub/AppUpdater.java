package com.stream.hub;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;

public class AppUpdater {
    private static final String API =
        "https://api.github.com/repos/Pablogauna124/StreamHub-Android/releases/latest";

    private static final String CERTIFICATE =
        "0FC5B5247E747CC65C32E29FD8E9B56AA58A2584C633003454F64479BBB68FEE";

    private final Activity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private volatile boolean destroyed;
    private volatile boolean downloading;
    private boolean checkStarted;
    private boolean pendingInstallAfterSettings;
    private ProgressDialog progress;

    public AppUpdater(Activity activity) {
        this.activity = activity;
    }

    public void checkForUpdates() {
        if (checkStarted || destroyed) return;
        checkStarted = true;

        new Thread(() -> {
            try {
                JSONObject release = requestJson(API);
                JSONArray assets = release.getJSONArray("assets");

                String metadataUrl = null;
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.getJSONObject(i);
                    if ("update.json".equals(asset.getString("name"))) {
                        metadataUrl = asset.getString("browser_download_url");
                        break;
                    }
                }

                if (metadataUrl == null) return;

                JSONObject metadata = requestJson(metadataUrl);
                int versionCode = metadata.getInt("versionCode");
                String versionName = metadata.getString("versionName");
                String apkUrl = metadata.getString("apk");
                String sha256 = metadata.getString("sha256")
                    .replace(":", "").trim().toUpperCase(Locale.US);

                int installed = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0).versionCode;

                if (versionCode <= installed) return;

                handler.post(() -> askToDownload(versionCode, versionName, apkUrl, sha256));

            } catch (Exception e) {
                android.util.Log.e("StreamHub-Updater", "Error comprobando actualización", e);
            }
        }, "StreamHub-UpdateCheck").start();
    }

    private JSONObject requestJson(String address) throws Exception {
        HttpURLConnection connection =
            (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        connection.setRequestProperty("User-Agent", "StreamHub-Android");
        connection.setRequestProperty("Accept", "application/vnd.github+json");

        try {
            if (connection.getResponseCode() != 200)
                throw new Exception("HTTP " + connection.getResponseCode());

            InputStream input = connection.getInputStream();
            byte[] data = readAll(input);
            input.close();
            return new JSONObject(new String(data, "UTF-8"));
        } finally {
            connection.disconnect();
        }
    }

    private byte[] readAll(InputStream input) throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        return output.toByteArray();
    }

    private void askToDownload(int code, String name, String url, String hash) {
        if (destroyed || activity.isFinishing()) return;

        new android.app.AlertDialog.Builder(activity)
            .setTitle("Actualización disponible")
            .setMessage("Hay una nueva versión de StreamHub (" + name + "). ¿Descargarla e instalarla?")
            .setNegativeButton("Más tarde", null)
            .setPositiveButton("Actualizar", (dialog, which) ->
                downloadUpdate(code, url, hash))
            .show();
    }

    private void downloadUpdate(int expectedCode, String url, String expectedHash) {
        if (downloading || destroyed) return;
        downloading = true;

        handler.post(() -> {
            if (destroyed) return;
            progress = new ProgressDialog(activity);
            progress.setTitle("Actualizando StreamHub");
            progress.setMessage("Descargando actualización...");
            progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
            progress.setMax(100);
            progress.setCancelable(true);
            progress.setOnCancelListener(dialog -> downloading = false);
            progress.show();
        });

        new Thread(() -> {
            File apk = null;
            try {
                File directory = new File(activity.getFilesDir(), "updates");
                if (!directory.exists() && !directory.mkdirs())
                    throw new Exception("No se pudo crear la carpeta de actualización");

                apk = new File(directory, "streamhub-update.apk");

                HttpURLConnection connection =
                    (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(30000);
                connection.setRequestProperty("User-Agent", "StreamHub-Android");
                connection.setInstanceFollowRedirects(true);

                try {
                    int response = connection.getResponseCode();
                    if (response != 200) throw new Exception("HTTP " + response);

                    int total = connection.getContentLength();
                    InputStream input = new BufferedInputStream(connection.getInputStream());
                    FileOutputStream output = new FileOutputStream(apk);

                    byte[] buffer = new byte[16384];
                    int count;
                    long received = 0;

                    while ((count = input.read(buffer)) != -1) {
                        if (!downloading || destroyed)
                            throw new Exception("Descarga cancelada");

                        output.write(buffer, 0, count);
                        received += count;

                        if (total > 0) {
                            final int percent = (int) (received * 100 / total);
                            handler.post(() -> {
                                if (progress != null && progress.isShowing())
                                    progress.setProgress(percent);
                            });
                        }
                    }

                    output.flush();
                    output.close();
                    input.close();
                } finally {
                    connection.disconnect();
                }

                if (!downloading || destroyed) throw new Exception("Descarga cancelada");

                String actualHash = calculateSha256(apk);
                if (!actualHash.equals(expectedHash))
                    throw new Exception("El SHA-256 del APK no coincide");

                verifyApk(apk, expectedCode);

                File finalApk = apk;
                handler.post(() -> {
                    closeProgress();
                    if (!destroyed) installOrRequestPermission(finalApk);
                });

            } catch (Exception e) {
                if (apk != null && apk.exists()) apk.delete();
                android.util.Log.e("StreamHub-Updater", "Error descargando actualización", e);
                handler.post(() -> {
                    closeProgress();
                    if (!destroyed)
                        Toast.makeText(activity, "No se pudo actualizar: " +
                            e.getMessage(), Toast.LENGTH_LONG).show();
                });
            } finally {
                downloading = false;
            }
        }, "StreamHub-UpdateDownload").start();
    }

    private String calculateSha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        InputStream input = new BufferedInputStream(new java.io.FileInputStream(file));
        byte[] buffer = new byte[16384];
        int count;

        while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        input.close();

        StringBuilder result = new StringBuilder();
        for (byte b : digest.digest())
            result.append(String.format(Locale.US, "%02X", b & 0xff));
        return result.toString();
    }

    private void verifyApk(File apk, int expectedCode) throws Exception {
        PackageManager manager = activity.getPackageManager();
        PackageInfo info;

        if (Build.VERSION.SDK_INT >= 28) {
            info = manager.getPackageArchiveInfo(apk.getAbsolutePath(),
                PackageManager.GET_SIGNING_CERTIFICATES);
        } else {
            info = manager.getPackageArchiveInfo(apk.getAbsolutePath(),
                PackageManager.GET_SIGNATURES);
        }

        if (info == null || !activity.getPackageName().equals(info.packageName))
            throw new Exception("El APK no pertenece a StreamHub");

        if (info.versionCode != expectedCode)
            throw new Exception("La versión del APK no coincide con update.json");

        Signature[] certificates;
        if (Build.VERSION.SDK_INT >= 28) {
            if (info.signingInfo == null) throw new Exception("Firma no encontrada");
            certificates = info.signingInfo.getApkContentsSigners();
        } else {
            if (info.signatures == null) throw new Exception("Firma no encontrada");
            certificates = info.signatures;
        }

        if (certificates == null || certificates.length == 0)
            throw new Exception("Firma del APK inválida");

        byte[] digest = MessageDigest.getInstance("SHA-256")
            .digest(certificates[0].toByteArray());

        StringBuilder fingerprint = new StringBuilder();
        for (byte b : digest)
            fingerprint.append(String.format(Locale.US, "%02X", b & 0xff));

        if (!CERTIFICATE.equals(fingerprint.toString()))
            throw new Exception("La firma digital no coincide con la de StreamHub");
    }

    private void installOrRequestPermission(File apk) {
        if (Build.VERSION.SDK_INT >= 26 &&
            !activity.getPackageManager().canRequestPackageInstalls()) {

            new android.app.AlertDialog.Builder(activity)
                .setTitle("Permiso necesario")
                .setMessage("Permití a StreamHub instalar actualizaciones desde esta aplicación.")
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Abrir ajustes", (dialog, which) -> {
                    try {
                        pendingInstallAfterSettings = true;
                        Intent settings = new Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + activity.getPackageName()));
                        activity.startActivity(settings);
                    } catch (Exception e) {
                        pendingInstallAfterSettings = false;
                        Toast.makeText(activity, "No se pudieron abrir los ajustes",
                            Toast.LENGTH_LONG).show();
                    }
                })
                .show();
            return;
        }

        try {
            Uri uri = FileProvider.getUriForFile(activity,
                activity.getPackageName() + ".fileprovider", apk);

            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity, "No se pudo abrir el instalador",
                Toast.LENGTH_LONG).show();
        }
    }

    public void onResume() {
        if (!pendingInstallAfterSettings || destroyed) return;

        if (Build.VERSION.SDK_INT >= 26 &&
            activity.getPackageManager().canRequestPackageInstalls()) {
            pendingInstallAfterSettings = false;

            File apk = new File(new File(activity.getFilesDir(), "updates"),
                "streamhub-update.apk");

            if (apk.exists()) {
                installOrRequestPermission(apk);
            }
        }
    }

    private void closeProgress() {
        if (progress != null) {
            if (progress.isShowing()) progress.dismiss();
            progress = null;
        }
    }

    public void destroy() {
        destroyed = true;
        downloading = false;
        handler.removeCallbacksAndMessages(null);
        closeProgress();
    }
}
