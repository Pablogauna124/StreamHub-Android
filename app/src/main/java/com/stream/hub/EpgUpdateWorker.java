package com.stream.hub;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.TimeUnit;

public class EpgUpdateWorker extends Worker {

    private static final String URL_EPG =
        "https://www.open-epg.com/files/argentina.xml.gz";

    public EpgUpdateWorker(@NonNull Context context,
                           @NonNull WorkerParameters params) {
        super(context, params);
    }

    public static void schedule(Context context) {
        Constraints constraints = new Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build();

        OneTimeWorkRequest firstUpdate =
            new OneTimeWorkRequest.Builder(EpgUpdateWorker.class)
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES
                )
                .build();

        PeriodicWorkRequest dailyUpdate =
            new PeriodicWorkRequest.Builder(
                EpgUpdateWorker.class, 24, TimeUnit.HOURS
            )
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES
                )
                .build();

        WorkManager manager = WorkManager.getInstance(context);

        manager.enqueueUniqueWork(
            "streamhub_epg_initial_update",
            ExistingWorkPolicy.KEEP,
            firstUpdate
        );

        manager.enqueueUniquePeriodicWork(
            "streamhub_epg_daily",
            ExistingPeriodicWorkPolicy.KEEP,
            dailyUpdate
        );
    }

    @NonNull
    @Override
    public Result doWork() {
        HttpURLConnection connection = null;

        File dir = new File(
            getApplicationContext().getFilesDir(), "epg"
        );

        if (!dir.exists() && !dir.mkdirs()) {
            return Result.retry();
        }

        File temp = new File(dir, "argentina.xml.gz.tmp");

        try {
            URL url = new URL(URL_EPG);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(120000);
            connection.setRequestProperty("User-Agent", "StreamHub/1.0");
            connection.setRequestProperty("Accept", "application/gzip");

            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new Exception("HTTP " + status);
            }

            long total = 0;
            byte[] buffer = new byte[16384];

            try (InputStream in = new BufferedInputStream(
                    connection.getInputStream());
                 FileOutputStream out = new FileOutputStream(temp)) {

                int count;
                while ((count = in.read(buffer)) != -1) {
                    total += count;

                    if (total > 15L * 1024L * 1024L) {
                        throw new Exception("Archivo EPG demasiado grande");
                    }

                    out.write(buffer, 0, count);
                }

                out.getFD().sync();
            }

            if (total < 1000) {
                throw new Exception("Descarga incompleta");
            }

            if (!EpgManager.installDownloadedGuide(
                    getApplicationContext(), temp)) {
                throw new Exception("La validación del XMLTV falló");
            }

            Log.i("StreamHub-EPG", "Actualización online terminada");
            return Result.success();

        } catch (Exception e) {
            Log.e("StreamHub-EPG", "Falló actualización online; se conserva la guía anterior", e);
            if (temp.exists()) temp.delete();
            return Result.retry();

        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
