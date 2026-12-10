package com.stream.hub.catalog;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class XtreamChannelProvider implements ChannelProvider {

    private static final String TAG = "StreamHubXtream";
    private final String server;
    private final String username;
    private final String password;

    public XtreamChannelProvider(
            String server,
            String username,
            String password
    ) {
        this.server = normalizeServer(server);
        this.username = username;
        this.password = password;
    }

    private static String normalizeServer(String value) {
        String result = value == null ? "" : value.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        if (!result.startsWith("https://")
                && !result.startsWith("http://")) {
            throw new IllegalArgumentException(
                    "El servidor debe comenzar con HTTPS o HTTP."
            );
        }
        return result;
    }

    private JSONObject request(String action) throws Exception {
        Uri uri = Uri.parse(server + "/player_api.php")
                .buildUpon()
                .appendQueryParameter("username", username)
                .appendQueryParameter("password", password)
                .appendQueryParameter("action", action)
                .build();

        HttpURLConnection connection = null;

        try {
            connection = (HttpURLConnection)
                    new URL(uri.toString()).openConnection();

            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(true);

            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new java.io.IOException(
                        "El proveedor respondió HTTP " + status
                );
            }

            try (InputStream input = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(
                         new InputStreamReader(
                                 input, StandardCharsets.UTF_8))) {

                StringBuilder body = new StringBuilder();
                String line;

                while ((line = reader.readLine()) != null) {
                    body.append(line);
                }

                return new JSONObject()
                        .put("data", new JSONArray(body.toString()));
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    @Override
    public List<Channel> load(Context context) throws Exception {
        return loadLiveChannels();
    }

    public List<Channel> loadLiveChannels() throws Exception {
        JSONObject categoryResponse = request("get_live_categories");
        JSONArray categoryItems = categoryResponse.getJSONArray("data");
        Map<String, String> categories = new HashMap<>();
        for (int i = 0; i < categoryItems.length(); i++) {
            JSONObject item = categoryItems.getJSONObject(i);
            String id = item.optString("category_id", "").trim();
            String name = item.optString("category_name", "").trim();
            if (!id.isEmpty() && !name.isEmpty()) categories.put(id, name);
        }
        JSONObject response = request("get_live_streams");
        JSONArray streams = response.getJSONArray("data");
        List<Channel> channels = new ArrayList<>();

        // El catálogo de streams puede contener category_id.
        // Se usa una categoría genérica hasta consultar las categorías.
        for (int i = 0; i < streams.length(); i++) {
            JSONObject item = streams.getJSONObject(i);

            String id = item.optString("stream_id", "").trim();
            String name = item.optString("name", "").trim();

            if (id.isEmpty() || name.isEmpty()) {
                continue;
            }

            String categoryId =
                    item.optString("category_id", "").trim();
            String category = categories.get(categoryId);

            if (category == null || category.isEmpty()) {
                category = "General";
            }

            String logo = item.optString("stream_icon", "");

            channels.add(new Channel(
                    id,
                    name,
                    category,
                    logo
            ));
        }

        Log.i(TAG, "Canales recibidos: " + channels.size());
        return channels;
    }
}
