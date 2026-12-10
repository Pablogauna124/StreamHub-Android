package com.stream.hub.catalog;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public final class CatalogLoader {

    private CatalogLoader() {
    }

    public static List<Channel> load(Context context) throws Exception {
        return loadAsset(context, "catalogo_canales.json");
    }

    public static List<Channel> loadMaster(Context context) throws Exception {
        return loadAsset(context, "catalogo_streamhub.json");
    }


    public static List<Channel> loadUnifiedM3u(Context context)
            throws Exception {
        List<Channel> channels = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        context.getAssets().open("lista_unificada_categorias.m3u"),
                        StandardCharsets.UTF_8))) {

            String line;
            String name = null;
            String category = "General";
            String logo = "";
            boolean headerSeen = false;
            int index = 0;

            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if (line.equals("#EXTM3U")) {
                    headerSeen = true;
                    continue;
                }

                if (line.startsWith("#EXTINF:")) {
                    int comma = line.lastIndexOf(',');
                    if (comma < 0 || comma == line.length() - 1)
                        throw new IllegalArgumentException("Entrada sin nombre.");

                    name = line.substring(comma + 1).trim();
                    category = attribute(line, "group-title");
                    logo = attribute(line, "tvg-logo");
                    if (category.isEmpty()) category = "General";
                    continue;
                }

                if (name != null && !line.startsWith("#")) {
                    if (!line.startsWith("http://") && !line.startsWith("https://"))
                        throw new IllegalArgumentException("Enlace inválido: " + name);

                    index++;
                    channels.add(new Channel(
                            "m3u-" + index, name, category, logo, line));

                    name = null;
                    category = "General";
                    logo = "";
                }
            }

            if (!headerSeen)
                throw new IllegalArgumentException("Falta #EXTM3U.");
            if (name != null)
                throw new IllegalArgumentException("Falta el enlace de " + name);
            if (channels.isEmpty())
                throw new IllegalArgumentException("La lista está vacía.");
        }

        return channels;
    }

    private static String attribute(String line, String key) {
        String marker = key + "=\"";
        int start = line.indexOf(marker);
        if (start < 0) return "";
        start += marker.length();
        int end = line.indexOf('"', start);
        if (end < 0) return "";
        return line.substring(start, end).trim();
    }

    private static List<Channel> loadAsset(
            Context context, String assetName) throws Exception {
        byte[] buffer = new byte[4096];

        try (InputStream input = context.getAssets()
                .open(assetName);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {

            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
            }

            String json = new String(
                    output.toByteArray(),
                    StandardCharsets.UTF_8
            );

            JSONObject root = new JSONObject(json);

            if (!root.has("version") || !root.has("channels")) {
                throw new IllegalArgumentException(
                        "El catálogo no contiene los campos requeridos."
                );
            }

            JSONArray items = root.getJSONArray("channels");
            List<Channel> channels = new ArrayList<>();

            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.getJSONObject(i);

                String id = item.optString("id", "").trim();
                String name = item.optString("name", "").trim();

                if (id.isEmpty() || name.isEmpty()) {
                    continue;
                }

                channels.add(new Channel(
                        id,
                        name,
                        item.optString("category", item.optString("category_name", "General")),
                        item.optString("logo", "")
                ));
            }

            return channels;
        }
    }
}
