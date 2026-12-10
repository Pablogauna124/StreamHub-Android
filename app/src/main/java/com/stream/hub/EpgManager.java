package com.stream.hub;

import android.content.Context;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.zip.GZIPInputStream;

public final class EpgManager {

    private static final String EPG_URL =
        "https://www.open-epg.com/files/argentina.xml.gz";

    private static final Map<String, List<Programme>> schedules =
        new HashMap<>();

    private static volatile boolean loaded = false;
    private static volatile String lastError = null;

    private EpgManager() {}

    public static class Programme {
        public final String title;
        public final long start;
        public final long stop;

        Programme(String title, long start, long stop) {
            this.title = title;
            this.start = start;
            this.stop = stop;
        }
    }

    public static class NowNext {
        public final Programme now;
        public final Programme next;

        NowNext(Programme now, Programme next) {
            this.now = now;
            this.next = next;
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static String getLastError() {
        return lastError;
    }

    private static Map<String, List<Programme>> parseGuide(InputStream source)
            throws Exception {
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(source, "UTF-8");

        Map<String, List<Programme>> result = new HashMap<>();
        String channel = null;
        String title = null;
        long start = 0;
        long stop = 0;

        int event = parser.getEventType();

        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                String tag = parser.getName();

                if ("programme".equals(tag)) {
                    channel = canonicalChannel(
                        parser.getAttributeValue(null, "channel")
                    );
                    start = parseDate(
                        parser.getAttributeValue(null, "start")
                    );
                    stop = parseDate(
                        parser.getAttributeValue(null, "stop")
                    );
                    title = null;

                } else if ("title".equals(tag) && channel != null) {
                    title = parser.nextText().trim();
                }

            } else if (event == XmlPullParser.END_TAG
                    && "programme".equals(parser.getName())) {

                if (channel != null && title != null && !title.isEmpty()
                        && start > 0 && stop > start) {
                    List<Programme> list = result.get(channel);
                    if (list == null) {
                        list = new ArrayList<>();
                        result.put(channel, list);
                    }
                    list.add(new Programme(title, start, stop));
                }

                channel = null;
                title = null;
            }

            event = parser.next();
        }

        for (List<Programme> list : result.values()) {
            Collections.sort(list, Comparator.comparingLong(p -> p.start));
        }
        return result;
    }

    private static void publishGuide(Map<String, List<Programme>> result) {
        synchronized (schedules) {
            schedules.clear();
            schedules.putAll(result);
            loaded = true;
            lastError = null;
        }
    }

    public static void refresh(Context context, Runnable completion) {
        new Thread(() -> {
            try {
                Context app = context.getApplicationContext();
                File cache = new File(
                    app.getFilesDir(), "epg/argentina.xml.gz"
                );

                Map<String, List<Programme>> result;

                if (cache.isFile() && cache.length() > 0) {
                    try (InputStream raw = new BufferedInputStream(
                            new FileInputStream(cache));
                         InputStream gzip = new GZIPInputStream(raw)) {
                        result = parseGuide(gzip);
                    }
                    android.util.Log.i("StreamHub-EPG",
                        "Guía actualizada cargada desde caché");
                } else {
                    try (InputStream raw = new BufferedInputStream(
                            app.getAssets().open("argentina.xml"))) {
                        result = parseGuide(raw);
                    }
                    android.util.Log.i("StreamHub-EPG",
                        "Guía inicial cargada desde APK");
                }

                if (result.isEmpty()) {
                    throw new Exception("La guía no contiene programas válidos");
                }

                publishGuide(result);

            } catch (Exception e) {
                lastError = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
                android.util.Log.e("StreamHub-EPG",
                    "Error cargando la guía local", e);
            } finally {
                if (completion != null) completion.run();
            }
        }, "StreamHub-EPG").start();
    }

    public static boolean installDownloadedGuide(Context context, File tempFile) {
        try {
            File dir = new File(context.getApplicationContext()
                .getFilesDir(), "epg");

            if (!dir.exists() && !dir.mkdirs()) {
                throw new Exception("No se pudo crear el directorio EPG");
            }

            Map<String, List<Programme>> result;

            try (InputStream raw = new BufferedInputStream(
                    new FileInputStream(tempFile));
                 InputStream gzip = new GZIPInputStream(raw)) {
                result = parseGuide(gzip);
            }

            if (result.isEmpty()) {
                throw new Exception("La guía descargada no contiene programas válidos");
            }

            File target = new File(dir, "argentina.xml.gz");
            File backup = new File(dir, "argentina.xml.gz.bak");

            if (backup.exists()) backup.delete();

            boolean hadPrevious = target.exists();
            if (hadPrevious && !target.renameTo(backup)) {
                throw new Exception("No se pudo proteger la guía anterior");
            }

            if (!tempFile.renameTo(target)) {
                if (hadPrevious) backup.renameTo(target);
                throw new Exception("No se pudo guardar la nueva guía");
            }

            if (backup.exists()) backup.delete();

            publishGuide(result);

            android.util.Log.i("StreamHub-EPG",
                "Actualización correcta: " + result.size() + " canales");

            return true;

        } catch (Exception e) {
            lastError = e.getClass().getSimpleName()
                + (e.getMessage() == null ? "" : ": " + e.getMessage());
            android.util.Log.e("StreamHub-EPG",
                "No se pudo instalar la actualización", e);
            return false;
        }
    }

    public static NowNext getNowNext(String channelName) {
        String key = normalizeChannelName(channelName);
        if (key == null) return null;

        synchronized (schedules) {
            List<Programme> list = schedules.get(key);
            if (list == null || list.isEmpty()) return null;

            long now = System.currentTimeMillis();
            Programme current = null;
            Programme next = null;

            for (Programme programme : list) {
                if (programme.start <= now && programme.stop > now) {
                    current = programme;
                } else if (programme.start > now) {
                    next = programme;
                    break;
                }
            }

            if (current != null) {
                return new NowNext(current, next);
            }

            return next == null ? null : new NowNext(null, next);
        }
    }

    public static int getProgress(Programme programme) {
        if (programme == null || programme.stop <= programme.start) {
            return 0;
        }

        long now = System.currentTimeMillis();
        long elapsed = now - programme.start;
        long duration = programme.stop - programme.start;

        return (int) Math.max(0, Math.min(100,
            elapsed * 100 / duration));
    }

    public static String formatTime(long timestamp) {
        SimpleDateFormat format = new SimpleDateFormat(
            "HH:mm", new Locale("es", "AR")
        );
        format.setTimeZone(
            TimeZone.getTimeZone("America/Argentina/Buenos_Aires")
        );
        return format.format(timestamp);
    }

    private static long parseDate(String value) {
        if (value == null || value.trim().isEmpty()) return 0;

        String input = value.trim();
        String pattern = input.matches(".*[+-][0-9]{4}$")
            ? "yyyyMMddHHmmss Z"
            : "yyyyMMddHHmmss";

        try {
            SimpleDateFormat format =
                new SimpleDateFormat(pattern, Locale.US);
            format.setLenient(false);

            if (pattern.equals("yyyyMMddHHmmss")) {
                format.setTimeZone(TimeZone.getTimeZone("UTC"));
            }

            return format.parse(input).getTime();

        } catch (Exception e) {
            return 0;
        }
    }

    private static String canonicalChannel(String id) {
        if (id == null) return null;

        switch (id) {
            case "America.ar":
                return "america";
            case "A24.ar":
                return "a24";
            case "Telefe.ar":
                return "telefe";
            case "LaNacion+.ar":
                return "ln";
            case "ElNueve.ar":
                return "elnueve";
            case "ElTrece.ar":
                return "eltrece";
            case "Canal26.ar":
                return "canal26";
            case "TN.ar":
                return "tn";
            case "C5N.ar":
                return "c5n";
            case "TVPublica.ar":
                return "tvpublica";
            case "NetTV.ar":
                return "nettv";
            case "CronicaTV.ar":
                return "cronica";
            case "PakaPaka.ar":
                return "pakapaka";
            default:
                return null;
        }
    }

    private static String normalizeChannelName(String name) {
        if (name == null) return null;

        String value = name.trim().toLowerCase(Locale.ROOT)
            .replace("á", "a")
            .replace("é", "e")
            .replace("í", "i")
            .replace("ó", "o")
            .replace("ú", "u")
            .replace("ñ", "n")
            .replaceAll("[^a-z0-9]", "");

        if (value.equals("americatv") || value.equals("america")) {
            return "america";
        }
        if (value.equals("ln") || value.equals("lanacion")) {
            return "ln";
        }
        if (value.equals("elnueve") || value.equals("canal9")
                || value.equals("nueve")) {
            return "elnueve";
        }
        if (value.equals("eltrece") || value.equals("canal13")) {
            return "eltrece";
        }
        if (value.equals("tvpublica")) return "tvpublica";
        if (value.equals("canal26")) return "canal26";
        if (value.equals("nettv")) return "nettv";
        if (value.equals("cronicatv") || value.equals("cronica")) {
            return "cronica";
        }
        if (value.equals("pakapaka")) return "pakapaka";

        return value;
    }
}
