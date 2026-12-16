package com.stream.hub;

import android.app.Activity;
import android.content.Intent;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.squareup.picasso.Picasso;
import android.text.Editable;
import android.text.TextWatcher;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Executors;

public class VodActivity extends Activity {
    private static final String BASE = "https://easyapi.sh/";
    private static final String AUDIO_LANGUAGE = "es-419";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService availabilityExecutor =
        Executors.newFixedThreadPool(2);
    private final ExecutorService subtitleExecutor =
        Executors.newSingleThreadExecutor();
    private static final String SUPABASE_URL =
        "https://jgvsciwfptexzqiqozck.supabase.co/functions/v1/get-subtitles";
    private static final String SUPABASE_ANON_KEY =
        "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImpndnNjaXdmcHRleHpxaXFvemNrIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTY5MzY2OTQsImV4cCI6MjExMjUxMjY5NH0.o96dtT27LH11YCkHNIPPKH_KJOgQ4JcfahIZ2SNi_IU";

    private final Map<String, String> episodeAvailability = new HashMap<>();
    private final Map<String, TextView> episodeAvailabilityViews = new HashMap<>();

    private static final String EP_CHECKING = "checking";
    private static final String EP_AVAILABLE = "available";
    private static final String EP_UNAVAILABLE = "unavailable";
    private static final String EP_UNKNOWN = "unknown";
    private final Handler handler = new Handler(Looper.getMainLooper());

    private LinearLayout root;
    private TextView status;
    private EditText search;
    private ListView list;
    private ArrayAdapter<String> adapter;

    private JSONArray metas = new JSONArray();
    private String kind = "movie";
    private String snapshot = "";
    private String policy = "";
    private String query = "";
    private int nextOffset = 0;
    private int total = 0;
    private boolean hasMore = false;
    private boolean loading = false;

    private LinearLayout detailScreen;
    private LinearLayout episodesContainer;
    private TextView episodesStatus;
    private Spinner seasonSpinner;
    private final LinkedHashMap<String, JSONArray> episodesBySeason =
        new LinkedHashMap<>();
    private String currentTitleId = "";
    private String currentTitle = "";
    private String currentPosterUrl = "";
    private String currentProvider = "easyplay";
    private String currentSeriesFlixUrl = "";
    private String currentSeriesFlixLanguage = null;
    private boolean resolvingPlayback = false;

    private static WeakReference<VodActivity> activeInstanceRef =
        new WeakReference<>(null);

    public interface EpisodeResolutionCallback {
        void onEpisodeResolved(
            String videoUrl,
            String mimeType,
            String headersJson,
            String subtitleUri,
            String subtitleLanguage,
            String displayTitle,
            String resolvedLanguage
        );

        void onEpisodeError(String errorMessage);
    }

    public static class EpisodeQueueItem {
        public final String provider;
        public final String seriesId;
        public final String seriesTitle;
        public final int season;
        public final int episode;
        public final String episodeTitle;
        public final String displayTitle;
        public final String seriesFlixUrl;
        public String selectedLanguage;

        public EpisodeQueueItem(
            String provider,
            String seriesId,
            String seriesTitle,
            int season,
            int episode,
            String episodeTitle,
            String displayTitle,
            String seriesFlixUrl,
            String selectedLanguage
        ) {
            this.provider = provider;
            this.seriesId = seriesId;
            this.seriesTitle = seriesTitle;
            this.season = season;
            this.episode = episode;
            this.episodeTitle = episodeTitle;
            this.displayTitle = displayTitle;
            this.seriesFlixUrl = seriesFlixUrl;
            this.selectedLanguage = selectedLanguage;
        }

        public JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("provider", provider == null ? "easyplay" : provider);
                obj.put("series_id", seriesId == null ? "" : seriesId);
                obj.put("series_title", seriesTitle == null ? "" : seriesTitle);
                obj.put("season", season);
                obj.put("episode", episode);
                obj.put("episode_title", episodeTitle == null ? "" : episodeTitle);
                obj.put("display_title", displayTitle == null ? "" : displayTitle);
                obj.put("seriesflix_url", seriesFlixUrl == null ? "" : seriesFlixUrl);
                obj.put("selected_language", selectedLanguage == null ? "" : selectedLanguage);
            } catch (Exception ignored) {
            }
            return obj;
        }

        public static EpisodeQueueItem fromJson(JSONObject obj) {
            if (obj == null) return null;
            String lang = obj.optString("selected_language", "");
            return new EpisodeQueueItem(
                obj.optString("provider", "easyplay"),
                obj.optString("series_id", ""),
                obj.optString("series_title", ""),
                obj.optInt("season", 1),
                obj.optInt("episode", 1),
                obj.optString("episode_title", ""),
                obj.optString("display_title", ""),
                obj.optString("seriesflix_url", ""),
                lang.isEmpty() ? null : lang
            );
        }
    }

    public static void requestNextEpisodeFromPlayer(
        EpisodeQueueItem item,
        EpisodeResolutionCallback callback
    ) {
        if (callback == null) return;
        if (item == null) {
            callback.onEpisodeError("Episodio inválido en la cola.");
            return;
        }
        VodActivity activity = activeInstanceRef.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            callback.onEpisodeError("La actividad del catálogo ya no está disponible.");
            return;
        }
        activity.resolveQueueItemForPlayer(item, callback);
    }

    private static class VodRowHolder {
        ImageView poster;
        TextView title;
    }

    private int bg = Color.rgb(11, 15, 20);
    private int green = Color.rgb(0, 230, 118);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        activeInstanceRef = new WeakReference<>(this);
        buildScreen();
        loadCatalog(true);
    }

    private void buildScreen() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), dp(12), dp(12), dp(8));
        root.setBackgroundColor(bg);

        TextView heading = new TextView(this);
        heading.setText("PELIS Y SERIES");
        heading.setTextColor(green);
        heading.setTextSize(22);
        heading.setTypeface(null, 1);
        heading.setPadding(0, 0, 0, dp(10));
        root.addView(heading);

        TextView warning = new TextView(this);
        warning.setText("Solo títulos con audio español latino confirmado. Reproducción aún no habilitada.");
        warning.setTextColor(Color.LTGRAY);
        warning.setTextSize(12);
        warning.setPadding(0, 0, 0, dp(10));
        root.addView(warning);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);

        Button movies = makeButton("PELÍCULAS");
        Button series = makeButton("SERIES");
        movies.setBackgroundTintList(null);
        series.setBackgroundTintList(null);
        movies.setTypeface(null, android.graphics.Typeface.BOLD);
        series.setTypeface(null, android.graphics.Typeface.BOLD);
        movies.setTextSize(13);
        series.setTextSize(13);

        LinearLayout.LayoutParams moviesTabParams = new LinearLayout.LayoutParams(0, dp(46), 1);
        moviesTabParams.rightMargin = dp(4);
        LinearLayout.LayoutParams seriesTabParams = new LinearLayout.LayoutParams(0, dp(46), 1);
        seriesTabParams.leftMargin = dp(4);

        tabs.addView(movies, moviesTabParams);
        tabs.addView(series, seriesTabParams);
        root.addView(tabs);

        final Runnable updateTabStyles = () -> {
            boolean isMovie = "movie".equals(kind);

            android.graphics.drawable.GradientDrawable moviesBg =
                new android.graphics.drawable.GradientDrawable();
            moviesBg.setCornerRadius(dp(12));
            if (movies.hasFocus()) {
                moviesBg.setColor(isMovie ? Color.rgb(14, 38, 28) : Color.rgb(26, 38, 48));
                moviesBg.setStroke(dp(3), Color.rgb(90, 255, 175));
                movies.setTextColor(Color.WHITE);
            } else if (isMovie) {
                moviesBg.setColor(green);
                moviesBg.setStroke(dp(1), Color.rgb(120, 255, 185));
                movies.setTextColor(Color.rgb(10, 16, 20));
            } else {
                moviesBg.setColor(Color.rgb(24, 32, 40));
                moviesBg.setStroke(dp(1), Color.rgb(48, 64, 74));
                movies.setTextColor(Color.LTGRAY);
            }
            movies.setBackground(moviesBg);

            android.graphics.drawable.GradientDrawable seriesBg =
                new android.graphics.drawable.GradientDrawable();
            seriesBg.setCornerRadius(dp(12));
            if (series.hasFocus()) {
                seriesBg.setColor(!isMovie ? Color.rgb(14, 38, 28) : Color.rgb(26, 38, 48));
                seriesBg.setStroke(dp(3), Color.rgb(90, 255, 175));
                series.setTextColor(Color.WHITE);
            } else if (!isMovie) {
                seriesBg.setColor(green);
                seriesBg.setStroke(dp(1), Color.rgb(120, 255, 185));
                series.setTextColor(Color.rgb(10, 16, 20));
            } else {
                seriesBg.setColor(Color.rgb(24, 32, 40));
                seriesBg.setStroke(dp(1), Color.rgb(48, 64, 74));
                series.setTextColor(Color.LTGRAY);
            }
            series.setBackground(seriesBg);
        };

        updateTabStyles.run();

        View.OnFocusChangeListener tabFocusAnim = (v, hasFocus) -> {
            updateTabStyles.run();
            v.setElevation(hasFocus ? dp(8) : dp(2));
            v.animate()
                .scaleX(hasFocus ? 1.04f : 1.0f)
                .scaleY(hasFocus ? 1.04f : 1.0f)
                .setDuration(130)
                .start();
        };

        movies.setOnFocusChangeListener(tabFocusAnim);
        series.setOnFocusChangeListener(tabFocusAnim);

        movies.setOnClickListener(v -> {
            v.animate()
                .scaleX(0.93f)
                .scaleY(0.93f)
                .alpha(0.85f)
                .setDuration(80)
                .withEndAction(() ->
                    v.animate()
                        .scaleX(v.hasFocus() ? 1.03f : 1.0f)
                        .scaleY(v.hasFocus() ? 1.03f : 1.0f)
                        .alpha(1.0f)
                        .setDuration(95)
                        .start()
                )
                .start();
            if (!"movie".equals(kind)) {
                kind = "movie";
                updateTabStyles.run();
                loadCatalog(true);
            }
        });

        series.setOnClickListener(v -> {
            v.animate()
                .scaleX(0.93f)
                .scaleY(0.93f)
                .alpha(0.85f)
                .setDuration(80)
                .withEndAction(() ->
                    v.animate()
                        .scaleX(v.hasFocus() ? 1.03f : 1.0f)
                        .scaleY(v.hasFocus() ? 1.03f : 1.0f)
                        .alpha(1.0f)
                        .setDuration(95)
                        .start()
                )
                .start();
            if (!"series".equals(kind)) {
                kind = "series";
                updateTabStyles.run();
                loadCatalog(true);
            }
        });

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        search = new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(Color.WHITE);
        search.setHintTextColor(Color.GRAY);
        search.setHint("Buscar título...");
        search.setTextSize(15);
        search.setPadding(dp(10), 0, dp(10), 0);
        search.setBackgroundColor(Color.rgb(28, 36, 44));

        Button searchButton = makeButton("BUSCAR");
        searchRow.addView(search, new LinearLayout.LayoutParams(0, dp(48), 1));
        searchRow.addView(searchButton, new LinearLayout.LayoutParams(dp(105), dp(48)));
        LinearLayout.LayoutParams searchParams =
            new LinearLayout.LayoutParams(-1, dp(48));
        searchParams.topMargin = dp(10);
        root.addView(searchRow, searchParams);

        searchButton.setOnClickListener(v -> {
            query = search.getText().toString().trim();
            loadCatalog(true);
        });

        search.setOnEditorActionListener((v, action, event) -> {
            query = search.getText().toString().trim();
            loadCatalog(true);
            return true;
        });

        status = new TextView(this);
        status.setTextColor(Color.LTGRAY);
        status.setTextSize(13);
        status.setPadding(0, dp(8), 0, dp(8));
        root.addView(status);

        list = new ListView(this);
        list.setBackgroundColor(bg);
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1) {
            @Override
            public View getView(int position, View convertView,
                                android.view.ViewGroup parent) {
                LinearLayout row;
                VodRowHolder holder;

                if (convertView == null) {
                    row = new LinearLayout(VodActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(6), dp(6), dp(8), dp(6));

                    ImageView poster = new ImageView(VodActivity.this);
                    poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    row.addView(poster, new LinearLayout.LayoutParams(
                        dp(76), dp(108)
                    ));

                    TextView title = new TextView(VodActivity.this);
                    title.setTextColor(Color.WHITE);
                    title.setTextSize(16);
                    title.setGravity(Gravity.CENTER_VERTICAL);
                    title.setPadding(dp(12), 0, dp(6), 0);
                    row.addView(title, new LinearLayout.LayoutParams(
                        0, -1, 1
                    ));

                    holder = new VodRowHolder();
                    holder.poster = poster;
                    holder.title = title;
                    row.setTag(holder);
                } else {
                    row = (LinearLayout) convertView;
                    holder = (VodRowHolder) row.getTag();
                }

                holder.title.setText(getItem(position));

                JSONObject item = metas.optJSONObject(position);
                String posterUrl = item != null
                    ? item.optString("poster", "") : "";

                Picasso.get().cancelRequest(holder.poster);
                if (!posterUrl.isEmpty() && posterUrl.startsWith("https://")) {
                    Picasso.get()
                        .load(posterUrl)
                        .placeholder(android.R.drawable.ic_menu_gallery)
                        .error(android.R.drawable.ic_menu_report_image)
                        .fit()
                        .centerCrop()
                        .into(holder.poster);
                } else {
                    holder.poster.setImageResource(
                        android.R.drawable.ic_menu_gallery
                    );
                }

                return row;
            }
        };
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < metas.length()) {
                showDetails(metas.optJSONObject(position));
            }
        });

        Button more = makeButton("CARGAR MÁS RESULTADOS");
        LinearLayout.LayoutParams moreParams =
            new LinearLayout.LayoutParams(-1, dp(48));
        moreParams.topMargin = dp(8);
        root.addView(more, moreParams);
        more.setOnClickListener(v -> {
            if (hasMore && !loading) loadCatalog(false);
        });

        Button back = makeButton("VOLVER A STREAMHUB");
        LinearLayout.LayoutParams backParams =
            new LinearLayout.LayoutParams(-1, dp(44));
        backParams.topMargin = dp(6);
        root.addView(back, backParams);
        back.setOnClickListener(v -> finish());

        setContentView(root);


    }

    private Button makeButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setTextColor(Color.rgb(10, 16, 20));
        b.setFocusable(true);
        b.setBackgroundTintList(null);

        final Runnable applyButtonVisual = () -> {
            boolean focused = b.hasFocus();
            android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(12));
            if (focused) {
                bg.setColor(Color.rgb(14, 34, 26));
                bg.setStroke(dp(3), Color.rgb(90, 255, 175));
                b.setTextColor(Color.WHITE);
            } else {
                bg.setColor(green);
                bg.setStroke(dp(1), Color.rgb(120, 255, 185));
                b.setTextColor(Color.rgb(10, 16, 20));
            }
            b.setBackground(bg);
            b.setElevation(focused ? dp(8) : dp(3));
        };

        applyButtonVisual.run();

        b.setOnFocusChangeListener((v, hasFocus) -> {
            applyButtonVisual.run();
            v.animate()
                .scaleX(hasFocus ? 1.04f : 1.0f)
                .scaleY(hasFocus ? 1.04f : 1.0f)
                .setDuration(130)
                .start();
        });

        b.setOnTouchListener((v, event) -> {
            int action = event.getAction();
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                v.animate()
                    .scaleX(0.95f)
                    .scaleY(0.95f)
                    .alpha(0.88f)
                    .setDuration(80)
                    .start();
            } else if (action == android.view.MotionEvent.ACTION_UP
                    || action == android.view.MotionEvent.ACTION_CANCEL) {
                float targetScale = v.hasFocus() ? 1.03f : 1.0f;
                v.animate()
                    .scaleX(targetScale)
                    .scaleY(targetScale)
                    .alpha(1.0f)
                    .setDuration(110)
                    .start();
            }
            return false;
        });

        return b;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String get(String path) throws Exception {
        HttpURLConnection c = (HttpURLConnection)
            new URL(BASE + path).openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("User-Agent", "StreamHub-Android/1.0");

        int code = c.getResponseCode();
        InputStream stream = code >= 200 && code < 300
            ? c.getInputStream() : c.getErrorStream();

        StringBuilder result = new StringBuilder();
        if (stream != null) {
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8)
            );
            String line;
            while ((line = reader.readLine()) != null) result.append(line);
            reader.close();
        }
        c.disconnect();

        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code + ": " + result);
        }
        return result.toString();
    }

    private String enc(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private void loadCatalog(boolean reset) {
        if (loading) return;

        if (reset) {
            nextOffset = 0;
            snapshot = "";
            metas = new JSONArray();
            adapter.clear();
        }

        loading = true;
        status.setText("Consultando catálogo...");
        final int offset = nextOffset;
        final String requestedKind = kind;
        final String requestedQuery = query;

        executor.execute(() -> {
            try {
                if (policy.isEmpty()) {
                    JSONObject config = new JSONObject(
                        get("content-platform/v1/config")
                    );
                    policy = config.optString("revision", "");
                    if (policy.isEmpty()) {
                        throw new Exception("El servidor no devolvió la revisión del catálogo.");
                    }
                }

                String path = "catalog/languages/v2/titles"
                    + "?kind=" + enc(requestedKind)
                    + "&mode=library"
                    + "&language=" + enc(AUDIO_LANGUAGE)
                    + "&q=" + enc(requestedQuery)
                    + "&offset=" + offset
                    + "&limit=50"
                    + "&policy=" + enc(policy);

                if (!snapshot.isEmpty()) {
                    path += "&snapshot=" + enc(snapshot);
                }

                JSONObject response = new JSONObject(get(path));
                JSONArray received = response.optJSONArray("metas");
                if (received == null) received = new JSONArray();

                JSONArray filtered = new JSONArray();
                for (int i = 0; i < received.length(); i++) {
                    JSONObject item = received.optJSONObject(i);
                    if (item != null && hasConfirmedAudio(item, AUDIO_LANGUAGE)) {
                        item.put("_provider", "easyplay");
                        filtered.put(item);
                    }
                }

                final int responseTotal = response.optInt("total", 0);
                final int responseNext = response.optInt(
                    "next_offset", offset + received.length()
                );
                final boolean responseMore = response.optBoolean("has_more", false);
                final String responseSnapshot = response.optString("snapshot", snapshot);

                JSONArray combined = new JSONArray();
                for (int i = 0; i < filtered.length(); i++) {
                    combined.put(filtered.optJSONObject(i));
                }

                String seriesFlixWarning = "";
                if (reset && "series".equals(requestedKind)
                    && !requestedQuery.trim().isEmpty()) {
                    try {
                        JSONArray sfResults = searchSeriesFlix(requestedQuery);
                        java.util.HashSet<String> known = new java.util.HashSet<>();

                        for (int i = 0; i < combined.length(); i++) {
                            JSONObject item = combined.optJSONObject(i);
                            if (item == null) continue;
                            String key = sfNormalize(item.optString("name", ""));
                            if (!key.isEmpty()) known.add(key);
                        }

                        for (int i = 0; i < sfResults.length(); i++) {
                            JSONObject item = sfResults.optJSONObject(i);
                            if (item == null) continue;
                            String key = sfNormalize(item.optString("name", ""));
                            if (key.isEmpty() || known.contains(key)) continue;
                            known.add(key);
                            combined.put(item);
                        }
                    } catch (Exception sfError) {
                        seriesFlixWarning = " · SeriesFlix no disponible: "
                            + sfError.getMessage();
                    }
                }


                // CINECALIDAD_CATALOGO_INTEGRADO
                if (reset && "movie".equals(requestedKind)
                    && !requestedQuery.trim().isEmpty()) {
                    try {
                        JSONArray cineResults = searchCineCalidad(requestedQuery);
                        java.util.HashSet<String> known = new java.util.HashSet<>();

                        for (int i = 0; i < combined.length(); i++) {
                            JSONObject item = combined.optJSONObject(i);
                            if (item == null) continue;
                            String key = sfNormalize(item.optString("name", ""));
                            if (!key.isEmpty()) known.add(key);
                        }

                        for (int i = 0; i < cineResults.length(); i++) {
                            JSONObject item = cineResults.optJSONObject(i);
                            if (item == null) continue;
                            String key = sfNormalize(item.optString("name", ""));
                            if (key.isEmpty() || known.contains(key)) continue;
                            known.add(key);
                            combined.put(item);
                        }
                    } catch (Exception cineError) {
                        seriesFlixWarning += " · Cine Calidad no disponible: "
                            + cineError.getMessage();
                    }
                }

                final JSONArray page = combined;
                final String finalSeriesFlixWarning = seriesFlixWarning;

                handler.post(() -> {
                    if (isFinishing()) return;

                    for (int i = 0; i < page.length(); i++) {
                        JSONObject item = page.optJSONObject(i);
                        if (item == null) continue;

                        metas.put(item);
                        String name = item.optString("name", "Sin título");
                        String year = item.has("year")
                            ? " (" + item.optString("year") + ")" : "";
                        String rating = item.optString("imdbRating", "");
                        String line = name + year;

                        if (!rating.isEmpty() && !"null".equals(rating)) {
                            line += "  ·  IMDb " + rating;
                        }
                        if ("seriesflix".equals(item.optString("_provider", ""))) {
                            line += "  ·  SeriesFlix";
                        }
                        if ("cinecalidad".equals(item.optString("_provider", ""))) {
                            line += "  ·  Cine Calidad";
                        }
                        adapter.add(line);
                    }

                    nextOffset = responseNext;
                    total = responseTotal;
                    hasMore = responseMore;
                    snapshot = responseSnapshot;

                    status.setText(
                        (requestedKind.equals("movie") ? "Películas" : "Series")
                        + " · " + metas.length() + " resultados"
                        + (hasMore ? " · Hay más resultados disponibles" : "")
                        + finalSeriesFlixWarning
                    );
                    loading = false;
                });
            } catch (Exception e) {
                handler.post(() -> {
                    loading = false;
                    status.setText("Error al consultar el catálogo: " + e.getMessage());
                });
            }
        });
    }

    private JSONArray searchSeriesFlix(String searchQuery) throws Exception {
        final String base = "https://seriesflixhd.lol/";
        final String userAgent =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/124.0.0.0 Safari/537.36";

        String searchUrl = base + "?s="
            + URLEncoder.encode(searchQuery, "UTF-8");
        String html = sfGetText(searchUrl, base, userAgent);

        java.util.regex.Matcher articles =
            java.util.regex.Pattern.compile(
                "<article\\b[^>]*class=[\"'][^\"']*\\bTPost\\s+B\\b[^\"']*[\"'][^>]*>(.*?)</article>",
                java.util.regex.Pattern.CASE_INSENSITIVE
                    | java.util.regex.Pattern.DOTALL
            ).matcher(html);

        JSONArray results = new JSONArray();

        while (articles.find()) {
            String article = articles.group(1);

            String title = sfGroup(
                article,
                "<h2\\b[^>]*class=[\"'][^\"']*\\bTitle\\b[^\"']*[\"'][^>]*>(.*?)</h2>",
                1
            );
            String href = sfGroup(
                article,
                "<a\\b[^>]*href=[\"']([^\"']+)[\"']",
                1
            );

            if (title == null || href == null) continue;

            title = sfCleanText(title);
            if (title.isEmpty()) continue;

            String seriesUrl = new URL(new URL(base), href).toString();

            String poster = sfGroup(
                article,
                "<img\\b[^>]*data-src=[\"']([^\"']+)[\"']",
                1
            );
            if (poster == null) {
                poster = sfGroup(
                    article,
                    "<img\\b[^>]*src=[\"']([^\"']+)[\"']",
                    1
                );
            }
            if (poster != null && poster.startsWith("//")) {
                poster = "https:" + poster;
            } else if (poster != null && !poster.isEmpty()) {
                poster = new URL(new URL(base), poster).toString();
            }

            String description = sfGroup(
                article,
                "<div\\b[^>]*class=[\"'][^\"']*\\bDescription\\b[^\"']*[\"'][^>]*>(.*?)</div>",
                1
            );

            JSONObject item = new JSONObject();
            item.put("id", "sf:" + seriesUrl);
            item.put("name", title);
            item.put("poster", poster == null ? "" : poster);
            item.put("description",
                description == null ? "" : sfCleanText(description));
            item.put("_provider", "seriesflix");
            item.put("_sf_url", seriesUrl);
            results.put(item);
        }

        return results;
    }


    private String cineGetText(String address) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)
            new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/151.0.0.0 Safari/537.36");
        connection.setRequestProperty("Accept-Language", "es-ES,es;q=0.9");
        int code = connection.getResponseCode();
        InputStream input = code >= 200 && code < 300
            ? connection.getInputStream() : connection.getErrorStream();
        StringBuilder html = new StringBuilder();
        if (input != null) {
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) html.append(line).append('\n');
            reader.close();
        }
        connection.disconnect();
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code);
        }
        return html.toString();
    }

    private String cineResolveUrl(String value) throws Exception {
        if (value == null || value.trim().isEmpty()) return "";
        value = value.trim().replace("&amp;", "&");
        return new URL(new URL("https://www.cinecalidad.ec/"), value).toString();
    }

    private JSONArray searchCineCalidad(String searchQuery) throws Exception {
        String address = "https://www.cinecalidad.ec/page/1?s="
            + URLEncoder.encode(searchQuery, "UTF-8");
        String html = cineGetText(address);
        java.util.regex.Matcher articles =
            java.util.regex.Pattern.compile(
                "<article\\b[^>]*>(.*?)</article>",
                java.util.regex.Pattern.CASE_INSENSITIVE
                    | java.util.regex.Pattern.DOTALL
            ).matcher(html);

        JSONArray results = new JSONArray();
        while (articles.find()) {
            String article = articles.group(1);

            String href = sfGroup(article,
                "<a\\b[^>]*href=[\\\"']([^\\\"']+)[\\\"']", 1);
            if (href == null || !href.contains("/ver-pelicula/")) continue;

            String title = sfGroup(article,
                "<img\\b[^>]*alt=[\\\"']([^\\\"']+)[\\\"']", 1);
            if (title == null || title.trim().isEmpty()) {
                title = sfGroup(article,
                    "<h[1-4]\\b[^>]*>(.*?)</h[1-4]>", 1);
            }
            if (title == null || title.trim().isEmpty()) continue;
            title = sfCleanText(title);

            String poster = sfGroup(article,
                "<img\\b[^>]*data-src=[\\\"']([^\\\"']+)[\\\"']", 1);
            if (poster == null) {
                poster = sfGroup(article,
                    "<img\\b[^>]*src=[\\\"']([^\\\"']+)[\\\"']", 1);
            }

            String movieUrl = cineResolveUrl(href);
            JSONObject item = new JSONObject();
            item.put("id", movieUrl);
            item.put("name", title);
            item.put("poster", poster == null ? "" : cineResolveUrl(poster));
            item.put("_provider", "cinecalidad");
            item.put("_cine_url", movieUrl);
            results.put(item);
        }
        return results;
    }

    private boolean hasConfirmedAudio(JSONObject item, String language) {
        JSONArray languages = item.optJSONArray("confirmed_audio_languages");
        if (languages == null) return false;

        for (int i = 0; i < languages.length(); i++) {
            if (language.equalsIgnoreCase(languages.optString(i))) {
                return true;
            }
        }
        return false;
    }

    private String joinArray(JSONArray array) {
        if (array == null) return "";
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < array.length(); i++) {
            if (i > 0) result.append(", ");
            result.append(array.optString(i));
        }
        return result.toString();
    }

    private void showDetails(JSONObject item) {
        if (item == null) return;

        String provider = item.optString("_provider", "easyplay");
        String id = item.optString("id", "");
        String requestedKind = kind;
        String title = item.optString("name", "Sin título");

        if (id.isEmpty()) return;

        status.setText("Cargando ficha de " + title + "...");

        if ("cinecalidad".equals(provider)) {
            String cineUrl = item.optString("_cine_url", id);
            executor.execute(() -> {
                try {
                    String html = cineGetText(cineUrl);
                    JSONObject detail = new JSONObject();

                    String detailTitle = sfGroup(
                        html,
                        "<h1\\b[^>]*>(.*?)</h1>", 1
                    );
                    String poster = sfGroup(
                        html,
                        "<div\\b[^>]*class=[\"'][^\"']*single_left[^\"']*[\"'][^>]*>.*?<img\\b[^>]*data-src=[\"']([^\"']+)[\"']",
                        1
                    );
                    String description = sfGroup(
                        html,
                        "<p\\b[^>]*>(?:(?!<span\\b).)*?</p>", 0
                    );
                    String rating = sfGroup(
                        html,
                        "TMDB</[^>]*>\\s*<b[^>]*>(.*?)</b>", 1
                    );

                    if (detailTitle != null) {
                        detail.put("name", sfCleanText(detailTitle));
                    } else {
                        detail.put("name", title);
                    }
                    detail.put("poster", poster == null
                        ? item.optString("poster", "") : cineResolveUrl(poster));
                    detail.put("description", description == null
                        ? item.optString("description", "")
                        : sfCleanText(description));
                    if (rating != null) {
                        detail.put("imdbRating", sfCleanText(rating));
                    }

                    java.util.regex.Matcher servers =
                        java.util.regex.Pattern.compile(
                            "(?is)<li[^>]*data-option\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</li>"
                        ).matcher(html);

                    String selectedServer = "";
                    String firstServer = "";

                    while (servers.find()) {
                        String serverUrl = servers.group(1)
                            .replace("&amp;", "&")
                            .trim();
                        String serverName = sfCleanText(servers.group(2));
                        String lower = serverName.toLowerCase(java.util.Locale.ROOT);

                        if (lower.contains("trailer")) continue;
                        if (!serverUrl.startsWith("http")) {
                            serverUrl = cineResolveUrl(serverUrl);
                        }
                        if (firstServer.isEmpty()) firstServer = serverUrl;

                        if (lower.contains("videoapp")) {
                            selectedServer = serverUrl;
                            break;
                        }
                    }

                    if (selectedServer.isEmpty()) selectedServer = firstServer;

                    if (selectedServer.isEmpty()) {
                        throw new Exception(
                            "No se encontraron servidores de reproducción en la ficha."
                        );
                    }

                    detail.put("_cine_play_url", cineResolveUrl(selectedServer));

                    handler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        renderDetail(item, detail, "movie", id);
                    });
                } catch (Exception e) {
                    handler.post(() ->
                        status.setText("No se pudo cargar Cine Calidad: " + e.getMessage())
                    );
                }
            });
            return;
        }

        if ("seriesflix".equals(provider)) {
            String seriesUrl = item.optString("_sf_url", "");
            if (seriesUrl.isEmpty()) {
                status.setText("SeriesFlix: falta la dirección de la serie.");
                return;
            }

            executor.execute(() -> {
                try {
                    final String userAgent =
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                        + "AppleWebKit/537.36 (KHTML, like Gecko) "
                        + "Chrome/124.0.0.0 Safari/537.36";
                    String html = sfGetText(
                        seriesUrl, "https://seriesflixhd.lol/", userAgent
                    );
                    String description = sfGroup(
                        html,
                        "<div\\b[^>]*class=[\"'][^\"']*\\bDescription\\b[^\"']*[\"'][^>]*>(.*?)</div>",
                        1
                    );

                    JSONObject detail = new JSONObject();
                    detail.put("name", title);
                    detail.put("description",
                        description == null
                            ? item.optString("description", "")
                            : sfCleanText(description));
                    detail.put("poster", item.optString("poster", ""));

                    handler.post(() -> {
                        if (isFinishing()) return;
                        try {
                            renderDetail(item, detail, "series", id);
                        } catch (Exception e) {
                            status.setText("Error al mostrar ficha: " + e.getMessage());
                        }
                    });
                } catch (Exception e) {
                    handler.post(() ->
                        status.setText("No se pudo cargar la ficha SeriesFlix: "
                            + e.getMessage())
                    );
                }
            });
            return;
        }

        executor.execute(() -> {
            try {
                String path = "catalog/languages/v2/title"
                    + "?kind=" + enc(requestedKind)
                    + "&id=" + enc(id);

                JSONObject detail = new JSONObject(get(path));

                handler.post(() -> {
                    if (isFinishing()) return;
                    renderDetail(item, detail, requestedKind, id);
                });
            } catch (Exception e) {
                handler.post(() ->
                    status.setText("No se pudo cargar la ficha: " + e.getMessage())
                );
            }
        });
    }

    private void renderDetail(
        JSONObject item,
        JSONObject detail,
        String requestedKind,
        String id
    ) {
        String title = detail.optString(
            "name", item.optString("name", "Sin título")
        );
        String year = detail.optString(
            "year", item.optString("year", "")
        );
        String rating = detail.optString(
            "imdbRating", item.optString("imdbRating", "")
        );
        String description = detail.optString(
            "description", item.optString("description", "")
        );
        String genres = detail.optJSONArray("genres") != null
            ? joinArray(detail.optJSONArray("genres")) : "";

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(16), dp(12), dp(16), dp(24));
        page.setBackgroundColor(bg);

        detailScreen = page;
        currentTitleId = id;
        currentTitle = title;
        currentPosterUrl = detail.optString("poster", item.optString("poster", ""));
        currentProvider = item.optString("_provider", "easyplay");
        currentSeriesFlixUrl = item.optString("_sf_url", "");
        currentSeriesFlixLanguage = null;
        episodesContainer = null;
        episodesStatus = null;
        seasonSpinner = null;
        episodesBySeason.clear();

        Button back = makeButton("← VOLVER AL CATÁLOGO");
        page.addView(back, new LinearLayout.LayoutParams(-1, dp(46)));
        back.setOnClickListener(v -> showCatalog());

        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.setBackgroundColor(Color.rgb(28, 36, 44));

        LinearLayout.LayoutParams posterParams =
            new LinearLayout.LayoutParams(-1, dp(250));
        posterParams.topMargin = dp(14);
        page.addView(poster, posterParams);

        String posterUrl = detail.optString(
            "poster", item.optString("poster", "")
        );

        if (posterUrl.startsWith("https://")) {
            Picasso.get()
                .load(posterUrl)
                .placeholder(android.R.drawable.ic_menu_gallery)
                .error(android.R.drawable.ic_menu_report_image)
                .fit()
                .centerCrop()
                .into(poster);
        } else {
            poster.setImageResource(android.R.drawable.ic_menu_gallery);
        }

        TextView name = new TextView(this);
        name.setText(title);
        name.setTextColor(Color.WHITE);
        name.setTextSize(25);
        name.setTypeface(null, 1);
        name.setPadding(0, dp(16), 0, dp(8));
        page.addView(name);

        StringBuilder metadata = new StringBuilder();
        if (!year.isEmpty()) metadata.append(year);

        if (!rating.isEmpty() && !"null".equals(rating)) {
            if (metadata.length() > 0) metadata.append("   ·   ");
            metadata.append("IMDb ").append(rating);
        }

        TextView info = new TextView(this);
       String sourceLabel = "cinecalidad".equals(currentProvider)
           ? "PELÍCULA · CINE CALIDAD"
           : "seriesflix".equals(currentProvider)
               ? "SERIE · SERIESFLIX" : "easyplay".equals(currentProvider)
                   ? ("series".equals(requestedKind) ? "SERIE" : "PELÍCULA")
                   : "";
        if (metadata.length() > 0) sourceLabel += "   ·   " + metadata;
        info.setText(sourceLabel);
        info.setTextColor(green);
        info.setTextSize(15);
        info.setTypeface(null, 1);
        page.addView(info);

        if (!genres.isEmpty()) {
            TextView genreView = new TextView(this);
            genreView.setText(genres);
            genreView.setTextColor(Color.LTGRAY);
            genreView.setTextSize(13);
            genreView.setPadding(0, dp(10), 0, dp(4));
            page.addView(genreView);
        }

        TextView synopsisTitle = new TextView(this);
        synopsisTitle.setText("SINOPSIS");
        synopsisTitle.setTextColor(green);
        synopsisTitle.setTextSize(15);
        synopsisTitle.setTypeface(null, 1);
        synopsisTitle.setPadding(0, dp(20), 0, dp(8));
        page.addView(synopsisTitle);

        TextView synopsis = new TextView(this);
        synopsis.setText(description.isEmpty()
            ? "No hay sinopsis disponible."
            : description);
        synopsis.setTextColor(Color.WHITE);
        synopsis.setTextSize(15);
        synopsis.setLineSpacing(dp(3), 1f);
        page.addView(synopsis);

        Button playback = makeButton(
            "series".equals(requestedKind)
                ? "SELECCIONÁ UN EPISODIO"
                : "REPRODUCIR PELÍCULA"
        );
       if ("movie".equals(requestedKind)) {
           if ("cinecalidad".equals(currentProvider)) {
               playback.setOnClickListener(v -> {
                   String cinePlayUrl = detail.optString(
                       "_cine_play_url",
                       ""
                   );
                   if (cinePlayUrl.isEmpty()
                       || !cinePlayUrl.startsWith("https://")) {
                       Toast.makeText(this,
                           "Cine Calidad no devolvió un servidor válido.",
                           Toast.LENGTH_LONG).show();
                       return;
                   }
                   Intent cineIntent = new Intent(
                       this, CineCalidadWebActivity.class
                   );
                   cineIntent.putExtra("url", cinePlayUrl);
                   startActivity(cineIntent);
               });
           } else {
               playback.setOnClickListener(v ->
                   resolveAndPlay(id, 0, 0, title)
               );
           }
       } else {
            playback.setEnabled(false);
        }
        LinearLayout.LayoutParams playbackParams =
            new LinearLayout.LayoutParams(-1, dp(48));
        playbackParams.topMargin = dp(20);
        page.addView(playback, playbackParams);

        if ("series".equals(requestedKind)) {
            TextView seasonsTitle = new TextView(this);
            seasonsTitle.setText("TEMPORADAS Y EPISODIOS");
            seasonsTitle.setTextColor(green);
            seasonsTitle.setTextSize(17);
            seasonsTitle.setTypeface(null, 1);
            seasonsTitle.setPadding(0, dp(24), 0, dp(10));
            page.addView(seasonsTitle);

            seasonSpinner = new Spinner(this);
            seasonSpinner.setBackgroundColor(Color.rgb(28, 36, 44));
            page.addView(seasonSpinner,
                new LinearLayout.LayoutParams(-1, dp(48)));

            episodesStatus = new TextView(this);
            episodesStatus.setText("Cargando episodios...");
            episodesStatus.setTextColor(Color.LTGRAY);
            episodesStatus.setTextSize(13);
            episodesStatus.setPadding(0, dp(12), 0, dp(8));
            page.addView(episodesStatus);

            episodesContainer = new LinearLayout(this);
            episodesContainer.setOrientation(LinearLayout.VERTICAL);
            page.addView(episodesContainer);
        }

        scroll.addView(page);
        setContentView(scroll);
        status.setText("Ficha de " + title);

        if ("series".equals(requestedKind)) {
            if ("seriesflix".equals(currentProvider)) {
                loadSeriesFlixEpisodes(currentSeriesFlixUrl, page);
            } else {
                loadEpisodesInto(id, page);
            }
        }
    }


    private int parseEpisodeNumber(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        } catch (Exception e) {
            return fallback;
        }
    }


    private static class SubtitleResult {
        final String uri;
        final String language;

        SubtitleResult(String uri, String language) {
            this.uri = uri;
            this.language = language;
        }
    }


    private boolean isSpanishSubtitle(String subtitle) {
        if (subtitle == null || subtitle.trim().isEmpty()) return false;

        int letters = 0;
        int arabic = 0;

        for (int i = 0; i < subtitle.length(); i++) {
            char c = subtitle.charAt(i);

            if (Character.isLetter(c)) {
                letters++;
            }

            if ((c >= '\u0600' && c <= '\u06FF')
                    || (c >= '\u0750' && c <= '\u077F')
                    || (c >= '\u08A0' && c <= '\u08FF')) {
                arabic++;
            }
        }

        if (letters == 0) return false;

        // Rechaza archivos con más de un 5% de caracteres árabes.
        return arabic * 20 <= letters;
    }

    private SubtitleResult fetchSubtitle(String imdbId, int season, int episode) {
        HttpURLConnection connection = null;
        try {
            File cacheDir = getCacheDir();
            String baseName = "subtitle_v2_" + imdbId + "_" + season + "_" + episode;
            File subtitleFile = new File(cacheDir, baseName + ".srt");
            File languageFile = new File(cacheDir, baseName + ".lang");

            if (subtitleFile.isFile() && subtitleFile.length() > 0
                    && languageFile.isFile()) {
                String cachedLanguage = "";
                try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(
                        new FileInputStream(languageFile),
                        StandardCharsets.UTF_8
                    )
                )) {
                    cachedLanguage = reader.readLine();
                }

                String cachedSubtitle = new String(
                    java.nio.file.Files.readAllBytes(subtitleFile.toPath()),
                    StandardCharsets.UTF_8
                );

                if (("es".equals(cachedLanguage) || "en".equals(cachedLanguage))
                        && isSpanishSubtitle(cachedSubtitle)) {
                    return new SubtitleResult(
                        android.net.Uri.fromFile(subtitleFile).toString(),
                        cachedLanguage
                    );
                }

                subtitleFile.delete();
                languageFile.delete();
            }

            URL url = new URL(SUPABASE_URL);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(4000);
            connection.setReadTimeout(7000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("apikey", SUPABASE_ANON_KEY);
            connection.setRequestProperty(
                "Authorization", "Bearer " + SUPABASE_ANON_KEY
            );

            JSONObject request = new JSONObject();
            request.put("imdb_id", imdbId);
            request.put("season", season);
            request.put("episode", episode);

            try (java.io.OutputStream output = connection.getOutputStream()) {
                output.write(request.toString().getBytes(StandardCharsets.UTF_8));
            }

            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                ? connection.getInputStream()
                : connection.getErrorStream();

            if (stream == null || code < 200 || code >= 300) return null;

            StringBuilder responseText = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8)
            )) {
                String line;
                while ((line = reader.readLine()) != null) {
                    responseText.append(line);
                }
            }

            JSONObject response = new JSONObject(responseText.toString());
            if (!response.optBoolean("found", false)) return null;

            String subtitle = response.optString("subtitle", "");
            if (subtitle.trim().isEmpty() || subtitle.length() > 2_000_000) {
                return null;
            }

            String language = response.optString("language", "");

            if (!"es".equals(language) && !"en".equals(language)) {
                return null;
            }

            if (!isSpanishSubtitle(subtitle)) {
                return null;
            }

            try (FileOutputStream output = new FileOutputStream(subtitleFile)) {
                output.write(subtitle.getBytes(StandardCharsets.UTF_8));
                output.flush();
            }

            try (FileOutputStream output = new FileOutputStream(languageFile)) {
                output.write(language.getBytes(StandardCharsets.UTF_8));
            }

            return new SubtitleResult(
                android.net.Uri.fromFile(subtitleFile).toString(),
                language
            );

        } catch (Exception e) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }


    private List<EpisodeQueueItem> buildOrderedEpisodeQueue(
        String provider,
        String seriesId,
        String seriesTitle,
        String seriesFlixUrl,
        String selectedLanguage
    ) {
        List<EpisodeQueueItem> queue = new ArrayList<>();
        if (episodesBySeason.isEmpty()) return queue;

        List<String> seasonKeys = new ArrayList<>(episodesBySeason.keySet());
        Collections.sort(seasonKeys, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return Integer.compare(
                    parseEpisodeNumber(a, Integer.MAX_VALUE),
                    parseEpisodeNumber(b, Integer.MAX_VALUE)
                );
            }
        });

        for (String seasonKey : seasonKeys) {
            JSONArray seasonArray = episodesBySeason.get(seasonKey);
            if (seasonArray == null || seasonArray.length() == 0) continue;

            final int seasonNum = parseEpisodeNumber(seasonKey, 1);
            List<JSONObject> epObjects = new ArrayList<>();
            for (int i = 0; i < seasonArray.length(); i++) {
                JSONObject ep = seasonArray.optJSONObject(i);
                if (ep != null) epObjects.add(ep);
            }

            Collections.sort(epObjects, new Comparator<JSONObject>() {
                @Override
                public int compare(JSONObject e1, JSONObject e2) {
                    int n1 = parseEpisodeNumber(
                        e1.optString("episode", ""),
                        Integer.MAX_VALUE
                    );
                    int n2 = parseEpisodeNumber(
                        e2.optString("episode", ""),
                        Integer.MAX_VALUE
                    );
                    return Integer.compare(n1, n2);
                }
            });

            for (int i = 0; i < epObjects.size(); i++) {
                JSONObject ep = epObjects.get(i);
                String numStr = ep.optString("episode", String.valueOf(i + 1));
                int epNum = parseEpisodeNumber(numStr, i + 1);
                String epTitle = ep.optString("title", "Episodio " + epNum);
                String safeSeriesTitle = seriesTitle == null ? "" : seriesTitle;
                String displayTitle = safeSeriesTitle.isEmpty()
                    ? epTitle
                    : safeSeriesTitle + " · " + epTitle;

                queue.add(new EpisodeQueueItem(
                    provider,
                    seriesId,
                    safeSeriesTitle,
                    seasonNum,
                    epNum,
                    epTitle,
                    displayTitle,
                    seriesFlixUrl,
                    selectedLanguage
                ));
            }
        }
        return queue;
    }

    private void attachEpisodeQueueToIntent(
        Intent intent,
        String provider,
        String seriesId,
        String seriesTitle,
        String seriesFlixUrl,
        String selectedLanguage,
        int selectedSeason,
        int selectedEpisode
    ) {
        if (selectedSeason <= 0 || selectedEpisode <= 0) return;
        List<EpisodeQueueItem> queue = buildOrderedEpisodeQueue(
            provider,
            seriesId,
            seriesTitle,
            seriesFlixUrl,
            selectedLanguage
        );
        if (queue.isEmpty()) return;

        int startIndex = 0;
        for (int i = 0; i < queue.size(); i++) {
            EpisodeQueueItem item = queue.get(i);
            if (item.season == selectedSeason && item.episode == selectedEpisode) {
                startIndex = i;
                break;
            }
        }

        JSONArray queueJson = new JSONArray();
        for (EpisodeQueueItem item : queue) {
            queueJson.put(item.toJson());
        }

        intent.putExtra("episode_queue", queueJson.toString());
        intent.putExtra("episode_queue_index", startIndex);
        if (selectedLanguage != null && !selectedLanguage.isEmpty()) {
            intent.putExtra("seriesflix_language", selectedLanguage);
        }
    }

    private void resolveQueueItemForPlayer(
        EpisodeQueueItem item,
        EpisodeResolutionCallback callback
    ) {
        if ("seriesflix".equals(item.provider)) {
            startSeriesFlixPlaybackInternal(
                item.seriesFlixUrl,
                item.seriesId,
                item.seriesTitle,
                item.season,
                item.episode,
                item.displayTitle,
                item.selectedLanguage,
                callback
            );
        } else {
            resolveEasyPlayInternal(
                item.seriesId,
                item.seriesTitle,
                item.season,
                item.episode,
                item.displayTitle,
                callback
            );
        }
    }

    private void playSeriesFlixEpisode(
        int season,
        int episode,
        String displayTitle
    ) {
        if (resolvingPlayback) return;

        if (currentTitle == null || currentTitle.trim().isEmpty()) {
            Toast.makeText(
                this, "Falta el título de la serie.", Toast.LENGTH_LONG
            ).show();
            return;
        }

        if (currentSeriesFlixUrl == null
                || currentSeriesFlixUrl.trim().isEmpty()) {
            Toast.makeText(
                this, "Falta la URL de la serie en SeriesFlix.",
                Toast.LENGTH_LONG
            ).show();
            return;
        }

        Toast.makeText(
            this, "Buscando episodio en SeriesFlix...", Toast.LENGTH_SHORT
        ).show();

        startSeriesFlixPlayback(
            currentSeriesFlixUrl, season, episode, displayTitle, currentSeriesFlixLanguage
        );
    }

    private void startSeriesFlixPlayback(
        String seriesUrl,
        int season,
        int episode,
        String displayTitle,
        String selectedLanguage
    ) {
        startSeriesFlixPlaybackInternal(
            seriesUrl,
            currentTitleId,
            currentTitle,
            season,
            episode,
            displayTitle,
            selectedLanguage,
            null
        );
    }

    private void startSeriesFlixPlaybackInternal(
        String seriesUrl,
        String seriesId,
        String seriesTitle,
        int season,
        int episode,
        String displayTitle,
        String selectedLanguage,
        EpisodeResolutionCallback callback
    ) {
        if (resolvingPlayback) {
            if (callback != null) {
                handler.post(() -> callback.onEpisodeError("Ya hay una solicitud de episodio en curso."));
            }
            return;
        }
        resolvingPlayback = true;

        executor.execute(() -> {
            try {
                JSONObject result = resolveSeriesFlixFromUrl(
                    seriesUrl, season, episode, selectedLanguage
                );

                if (result.optBoolean("needs_language_selection", false)) {
                    JSONArray available = result.optJSONArray(
                        "available_languages"
                    );

                    ArrayList<String> languages = new ArrayList<>();
                    if (available != null) {
                        for (int i = 0; i < available.length(); i++) {
                            String language = available.optString(i, "");
                            if (!language.isEmpty()) languages.add(language);
                        }
                    }

                    handler.post(() -> {
                        resolvingPlayback = false;
                        if (callback != null) {
                            callback.onEpisodeError(
                                "El idioma seleccionado no está disponible para este episodio en SeriesFlix."
                            );
                            return;
                        }
                        if (isFinishing() || isDestroyed()) return;

                        if (languages.isEmpty()) {
                            new AlertDialog.Builder(this)
                                .setTitle("SeriesFlix")
                                .setMessage(
                                    "No se encontraron idiomas disponibles."
                                )
                                .setPositiveButton("ACEPTAR", null)
                                .show();
                            return;
                        }

                        android.widget.LinearLayout languageList =
                            new android.widget.LinearLayout(this);
                        languageList.setOrientation(
                            android.widget.LinearLayout.VERTICAL
                        );
                        int listPadding = (int) (
                            16 * getResources().getDisplayMetrics().density
                        );
                        languageList.setPadding(
                            listPadding, listPadding,
                            listPadding, listPadding
                        );

                        AlertDialog.Builder languageBuilder =
                            new AlertDialog.Builder(this)
                                .setTitle("LATINO no está disponible")
                                .setMessage(
                                    "Seleccioná el idioma disponible para este episodio:"
                                )
                                .setView(languageList)
                                .setNegativeButton("CANCELAR", (d, w) -> {
                                    resolvingPlayback = false;
                                });

                        final AlertDialog languageDialog =
                            languageBuilder.create();

                        for (String language : languages) {
                            android.widget.Button languageButton =
                                new android.widget.Button(this);
                            languageButton.setText(language);
                            languageButton.setAllCaps(false);

                            android.widget.LinearLayout.LayoutParams params =
                                new android.widget.LinearLayout.LayoutParams(
                                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
                                );
                            params.bottomMargin = (int) (
                                6 * getResources().getDisplayMetrics().density
                            );

                            languageList.addView(languageButton, params);

                            languageButton.setOnClickListener(v -> {
                                languageDialog.dismiss();
                                currentSeriesFlixLanguage = language;
                                startSeriesFlixPlayback(
                                    seriesUrl,
                                    season,
                                    episode,
                                    displayTitle,
                                    language
                                );
                            });
                        }

                        languageDialog.setOnCancelListener(d -> {
                            resolvingPlayback = false;
                        });
                        languageDialog.show();
                    });
                    return;
                }

                final String videoUrl = result.getString("url");
                final JSONObject headers = result.optJSONObject("headers");
                final String mimeType = result.optString(
                    "mime_type", "application/x-mpegURL"
                );
                final String headersJson = headers == null ? "{}" : headers.toString();

                handler.post(() -> {
                    resolvingPlayback = false;
                    if (selectedLanguage != null && !selectedLanguage.isEmpty()) {
                        currentSeriesFlixLanguage = selectedLanguage;
                    }

                    if (callback != null) {
                        callback.onEpisodeResolved(
                            videoUrl,
                            mimeType,
                            headersJson,
                            null,
                            null,
                            displayTitle,
                            selectedLanguage
                        );
                        return;
                    }

                    if (isFinishing() || isDestroyed()) return;

                    Intent intent = new Intent(
                        this, VodPlayerActivity.class
                    );
                    intent.putExtra("url", videoUrl);
                    intent.putExtra("headers", headersJson);
                    intent.putExtra("mime_type", mimeType);
                    intent.putExtra("title", displayTitle);
                    attachEpisodeQueueToIntent(
                        intent,
                        "seriesflix",
                        seriesId,
                        seriesTitle,
                        seriesUrl,
                        selectedLanguage,
                        season,
                        episode
                    );
                    startActivity(intent);
                });

            } catch (Exception e) {
                android.util.Log.e(
                    "StreamHubProvider",
                    "Error reproduciendo SeriesFlix",
                    e
                );

                handler.post(() -> {
                    resolvingPlayback = false;
                    String msg = e.getMessage() == null
                        ? "Error desconocido."
                        : e.getMessage();
                    if (callback != null) {
                        callback.onEpisodeError(msg);
                        return;
                    }
                    if (isFinishing() || isDestroyed()) return;

                    new AlertDialog.Builder(this)
                        .setTitle("No se pudo reproducir")
                        .setMessage(msg)
                        .setPositiveButton("ACEPTAR", null)
                        .show();
                });
            }
        });
    }

    private void resolveAndPlay(
        String titleId,
        int season,
        int episode,
        String displayTitle
    ) {
        resolveEasyPlayInternal(
            titleId,
            currentTitle,
            season,
            episode,
            displayTitle,
            null
        );
    }

    private void resolveEasyPlayInternal(
        String titleId,
        String seriesTitle,
        int season,
        int episode,
        String displayTitle,
        EpisodeResolutionCallback callback
    ) {
        if (resolvingPlayback) {
            if (callback != null) {
                handler.post(() -> callback.onEpisodeError("Ya hay una solicitud de episodio en curso."));
            }
            return;
        }
        if (titleId == null || titleId.isEmpty()) {
            if (callback != null) {
                handler.post(() -> callback.onEpisodeError("Falta el identificador del título."));
            } else {
                Toast.makeText(this, "Falta el identificador del título.", Toast.LENGTH_LONG).show();
            }
            return;
        }

        resolvingPlayback = true;
        if (callback == null) {
            Toast.makeText(this, "Iniciando reproducción...", Toast.LENGTH_SHORT).show();
        }

        executor.execute(() -> {
            Future<SubtitleResult> subtitleFuture = null;
            if (season > 0 && episode > 0) {
                subtitleFuture = subtitleExecutor.submit(
                    () -> fetchSubtitle(titleId, season, episode)
                );
            }

            try {
                String videoUrl;
                String mimeType;
                JSONObject headers;

                JSONObject request = new JSONObject();
                request.put("mode", "library");
                request.put("title_id", titleId);
                request.put("audio_language", AUDIO_LANGUAGE);
                request.put("season", season);
                request.put("episode", episode);
                request.put("maximum_resolution", 1080);
                request.put("preferred_provider", "moviebox");

                URL url = new URL(BASE + "playback/v1/resolve");
                HttpURLConnection connection =
                    (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(20000);
                connection.setReadTimeout(30000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setRequestProperty("User-Agent", "Mozilla/5.0");

                byte[] body = request.toString().getBytes(StandardCharsets.UTF_8);
                connection.getOutputStream().write(body);
                connection.getOutputStream().close();

                int code = connection.getResponseCode();
                InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();

                StringBuilder responseText = new StringBuilder();
                if (stream != null) {
                    BufferedReader reader = new BufferedReader(
                        new InputStreamReader(stream, StandardCharsets.UTF_8)
                    );
                    String line;
                    while ((line = reader.readLine()) != null) {
                        responseText.append(line);
                    }
                    reader.close();
                }
                connection.disconnect();

                JSONObject result;
                try {
                    result = new JSONObject(responseText.toString());
                } catch (Exception parseError) {
                    throw new Exception(
                        "Respuesta inválida del servidor (HTTP " + code + ")."
                    );
                }

                JSONObject errorObject = result.optJSONObject("error");
                String errorCode = result.optString("code", "");
                if (errorCode.isEmpty() && errorObject != null) {
                    errorCode = errorObject.optString("code", "");
                }

                if ("language_episode_unavailable".equals(errorCode)
                    && season > 0 && episode > 0) {

                    android.util.Log.i(
                        "StreamHubProvider",
                        "Episodio no disponible en español en fuente principal. Buscando alternativa..."
                    );

                    String fallbackTitle = (seriesTitle != null && !seriesTitle.isEmpty())
                        ? seriesTitle
                        : currentTitle;

                    JSONObject fallback = resolveSeriesFlix(
                        fallbackTitle,
                        season,
                        episode
                    );

                    videoUrl = fallback.getString("url");
                    headers = fallback.getJSONObject("headers");
                    mimeType = fallback.optString(
                        "mime_type",
                        "application/x-mpegURL"
                    );

                } else {
                    if (code < 200 || code >= 300) {
                        throw new Exception(
                            "Error HTTP " + code + ": " + responseText
                        );
                    }

                    JSONObject playback = result.optJSONObject("playback");
                    if (playback != null) {
                        android.util.Log.i(
                            "StreamHubProvider",
                            "Proveedor devuelto=" + playback.optString("provider", "no informado")
                            + ", tipo=" + playback.optString("kind", "")
                        );
                    }

                    if (playback == null) {
                        throw new Exception("No se recibieron datos de reproducción.");
                    }

                    String playbackKind = playback.optString("kind", "");
                    if (!"direct".equals(playbackKind)) {
                        throw new Exception(
                            "El servidor devolvió reproducción tipo '" + playbackKind
                            + "'. Esta versión solo reproduce enlaces directos."
                        );
                    }

                    videoUrl = playback.optString("url", "");
                    if (videoUrl.isEmpty()) {
                        throw new Exception("No se recibió una URL de vídeo.");
                    }

                    headers = playback.optJSONObject("headers");
                    if (headers == null) headers = new JSONObject();

                    mimeType = playback.optString("mime_type", "");
                }

                SubtitleResult subtitleResult = null;
                if (subtitleFuture != null) {
                    try {
                        subtitleResult = subtitleFuture.get(2500, TimeUnit.MILLISECONDS);
                    } catch (Exception ignored) {
                        subtitleFuture.cancel(true);
                    }
                }

                final SubtitleResult selectedSubtitle = subtitleResult;
                final String selectedUrl = videoUrl;
                final String selectedMime = mimeType;
                final JSONObject selectedHeaders = headers;
                final String headersJson = selectedHeaders == null
                    ? "{}"
                    : selectedHeaders.toString();
                final String subUri = selectedSubtitle == null ? null : selectedSubtitle.uri;
                final String subLang = selectedSubtitle == null ? null : selectedSubtitle.language;

                handler.post(() -> {
                    resolvingPlayback = false;
                    if (callback != null) {
                        callback.onEpisodeResolved(
                            selectedUrl,
                            selectedMime,
                            headersJson,
                            subUri,
                            subLang,
                            displayTitle,
                            null
                        );
                        return;
                    }

                    if (isFinishing() || isDestroyed()) return;

                    Intent intent = new Intent(this, VodPlayerActivity.class);
                    intent.putExtra("url", selectedUrl);
                    intent.putExtra("headers", headersJson);
                    intent.putExtra("mime_type", selectedMime);

                    if (selectedSubtitle != null) {
                        intent.putExtra("subtitle_uri", selectedSubtitle.uri);
                        intent.putExtra("subtitle_language", selectedSubtitle.language);
                    }

                    intent.putExtra("title", displayTitle);
                    attachEpisodeQueueToIntent(
                        intent,
                        "easyplay",
                        titleId,
                        seriesTitle,
                        "",
                        null,
                        season,
                        episode
                    );
                    startActivity(intent);
                });

            } catch (Exception e) {
                if (subtitleFuture != null) subtitleFuture.cancel(true);

                android.util.Log.e(
                    "StreamHubProvider",
                    "Error de reproducción/fallback SeriesFlix",
                    e
                );

                handler.post(() -> {
                    resolvingPlayback = false;
                    String msg = e.getMessage() == null
                        ? "Error desconocido."
                        : e.getMessage();
                    if (callback != null) {
                        callback.onEpisodeError(msg);
                        return;
                    }
                    if (!isFinishing()) {
                        new AlertDialog.Builder(this)
                            .setTitle("No se pudo reproducir")
                            .setMessage(msg)
                            .setPositiveButton("ACEPTAR", null)
                            .show();
                    }
                });
            }
        });
    }

    private JSONObject resolveSeriesFlix(
        String seriesTitle,
        int seasonNumber,
        int episodeNumber
    ) throws Exception {

        if (seriesTitle == null || seriesTitle.trim().isEmpty()) {
            throw new Exception("SeriesFlix: falta el título de la serie.");
        }

        final String userAgent =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/124.0.0.0 Safari/537.36";

        String searchUrl = "https://seriesflixhd.lol/?s="
            + URLEncoder.encode(seriesTitle, "UTF-8");

        String searchHtml = sfGetText(searchUrl, "https://seriesflixhd.lol/", userAgent);

        java.util.regex.Matcher articles = java.util.regex.Pattern.compile(
            "<article\\b[^>]*class=[\"'][^\"']*\\bTPost\\s+B\\b[^\"']*[\"'][^>]*>(.*?)</article>",
            java.util.regex.Pattern.CASE_INSENSITIVE
                | java.util.regex.Pattern.DOTALL
        ).matcher(searchHtml);

        String wantedTitle = sfNormalize(seriesTitle);
        String seriesUrl = null;

        while (articles.find()) {
            String article = articles.group(1);

            String foundTitle = sfGroup(
                article,
                "<h2\\b[^>]*class=[\"'][^\"']*\\bTitle\\b[^\"']*[\"'][^>]*>(.*?)</h2>",
                1
            );

            if (foundTitle == null) continue;

            if (wantedTitle.equals(sfNormalize(foundTitle))) {
                seriesUrl = sfGroup(
                    article,
                    "<a\\b[^>]*href=[\"']([^\"']+)[\"']",
                    1
                );
                break;
            }
        }

        if (seriesUrl == null) {
            throw new Exception(
                "SeriesFlix: no se encontró una coincidencia exacta para "
                + seriesTitle + "."
            );
        }

        seriesUrl = new URL(new URL(searchUrl), seriesUrl).toString();

        return resolveSeriesFlixFromUrl(
            seriesUrl, seasonNumber, episodeNumber
        );
    }

    private JSONObject resolveSeriesFlixFromUrl(
        String seriesUrl,
        int seasonNumber,
        int episodeNumber
    ) throws Exception {
        return resolveSeriesFlixFromUrl(
            seriesUrl, seasonNumber, episodeNumber, null
        );
    }

    private JSONObject resolveSeriesFlixFromUrl(
        String seriesUrl,
        int seasonNumber,
        int episodeNumber,
        String selectedLanguage
    ) throws Exception {

        if (seriesUrl == null || !seriesUrl.startsWith("http")) {
            throw new Exception("SeriesFlix: URL de serie inválida.");
        }

        final String userAgent =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/124.0.0.0 Safari/537.36";

        String seriesHtml = sfGetText(
            seriesUrl, "https://seriesflixhd.lol/", userAgent
        );
        java.util.regex.Matcher seasons = java.util.regex.Pattern.compile(
            "<a\\b[^>]*href=[\"']([^\"']*/temporada/[^\"']*)[\"'][^>]*>(.*?)</a>",
            java.util.regex.Pattern.CASE_INSENSITIVE
                | java.util.regex.Pattern.DOTALL
        ).matcher(seriesHtml);

        String seasonUrl = null;

        while (seasons.find()) {
            String label = sfCleanText(seasons.group(2));
            java.util.regex.Matcher number = java.util.regex.Pattern.compile(
                "Temporada\\s*(\\d+)",
                java.util.regex.Pattern.CASE_INSENSITIVE
            ).matcher(label);

            if (number.find()
                && Integer.parseInt(number.group(1)) == seasonNumber) {
                seasonUrl = new URL(
                    new URL(seriesUrl),
                    seasons.group(1)
                ).toString();
                break;
            }
        }

        if (seasonUrl == null) {
            throw new Exception(
                "SeriesFlix: no se encontró la temporada " + seasonNumber + "."
            );
        }

        String seasonHtml = sfGetText(seasonUrl, seriesUrl, userAgent);
        java.util.regex.Matcher rows = java.util.regex.Pattern.compile(
            "<tr\\b[^>]*>(.*?)</tr>",
            java.util.regex.Pattern.CASE_INSENSITIVE
                | java.util.regex.Pattern.DOTALL
        ).matcher(seasonHtml);

        String episodeUrl = null;

        while (rows.find()) {
            String row = rows.group(1);

            String numberCell = sfGroup(
                row,
                "<[^>]*class=[\"'][^\"']*\\bNum\\b[^\"']*[\"'][^>]*>(.*?)</[^>]+>",
                1
            );

            if (numberCell == null) continue;

            java.util.regex.Matcher number = java.util.regex.Pattern.compile(
                "\\d+"
            ).matcher(sfCleanText(numberCell));

            if (!number.find()
                || Integer.parseInt(number.group()) != episodeNumber) {
                continue;
            }

            String href = sfGroup(
                row,
                "<td\\b[^>]*class=[\"'][^\"']*\\bMvTbTtl\\b[^\"']*[\"'][^>]*>.*?<a\\b[^>]*href=[\"']([^\"']+)[\"']",
                1
            );

            if (href == null) {
                href = sfGroup(
                    row,
                    "<a\\b[^>]*href=[\"']([^\"']+)[\"']",
                    1
                );
            }

            if (href != null) {
                episodeUrl = new URL(new URL(seasonUrl), href).toString();
                break;
            }
        }

        if (episodeUrl == null) {
            throw new Exception(
                "SeriesFlix: no se encontró el episodio "
                + seasonNumber + "x" + episodeNumber + "."
            );
        }

        String episodeHtml = sfGetText(episodeUrl, seasonUrl, userAgent);

        java.util.regex.Matcher dropdowns =
            java.util.regex.Pattern.compile(
                "<div\\b[^>]*class=\"[^\"]*\\bdrpdn\\b[^\"]*\"[^>]*>",
                java.util.regex.Pattern.CASE_INSENSITIVE
            ).matcher(episodeHtml);

        String nuploadUrl = null;
        String matchedLanguage = null;
        JSONArray availableLanguages = new JSONArray();

        while (dropdowns.find()) {
            int blockStart = dropdowns.start();
            int nextDropdown = episodeHtml.indexOf(
                "drpdn", dropdowns.end()
            );
            int nextStart = nextDropdown >= 0
                ? episodeHtml.lastIndexOf("<div", nextDropdown)
                : -1;
            int blockEnd = nextStart > blockStart
                ? nextStart
                : episodeHtml.length();

            String block = episodeHtml.substring(blockStart, blockEnd);

            String languageLabel = sfGroup(
                block,
                "<button\\b[^>]*class=\"[^\"]*\\bbstd\\b[^\"]*\"[^>]*>\\s*<span[^>]*>(.*?)<span[^>]*>\\s*Idioma\\s*</span>",
                1
            );

            if (languageLabel == null) continue;

            languageLabel = sfCleanText(languageLabel).trim();
            if (languageLabel.isEmpty()) continue;

            java.util.regex.Matcher encodedMatches =
                java.util.regex.Pattern.compile(
                    "data-url=\"([^\"]+)\"",
                    java.util.regex.Pattern.CASE_INSENSITIVE
                ).matcher(block);

            String candidateUrl = null;

            while (encodedMatches.find()) {
                try {
                    byte[] decoded = android.util.Base64.decode(
                        encodedMatches.group(1),
                        android.util.Base64.DEFAULT
                    );

                    String decodedUrl = new String(
                        decoded, StandardCharsets.UTF_8
                    ).trim();

                    if (decodedUrl.startsWith("http")
                            && decodedUrl.toLowerCase(
                                java.util.Locale.ROOT
                            ).contains("nupload")) {
                        candidateUrl = decodedUrl;
                        break;
                    }
                } catch (Exception ignored) {
                    // Probar el siguiente servidor del mismo idioma.
                }
            }

            android.util.Log.e(
                "StreamHubProvider",
                "Idioma detectado: " + languageLabel
                    + ", Nuupload compatible: " + (candidateUrl != null)
            );

            if (candidateUrl == null) continue;

            boolean alreadyAdded = false;
            for (int i = 0; i < availableLanguages.length(); i++) {
                if (languageLabel.equalsIgnoreCase(
                        availableLanguages.optString(i)
                )) {
                    alreadyAdded = true;
                    break;
                }
            }

            if (!alreadyAdded) {
                availableLanguages.put(languageLabel);
            }

            boolean isLatino = languageLabel.toUpperCase(
                java.util.Locale.ROOT
            ).contains("LATINO");

            boolean isSelected = selectedLanguage != null
                && languageLabel.equalsIgnoreCase(selectedLanguage);

            if ((selectedLanguage == null && isLatino) || isSelected) {
                nuploadUrl = candidateUrl;
                matchedLanguage = languageLabel;
                break;
            }
        }

        if (nuploadUrl == null && selectedLanguage == null
                && availableLanguages.length() > 0) {
            return new JSONObject()
                .put("needs_language_selection", true)
                .put("available_languages", availableLanguages);
        }

        if (nuploadUrl == null) {
            if (selectedLanguage != null) {
                throw new Exception(
                    "SeriesFlix: el idioma " + selectedLanguage
                    + " no tiene un servidor Nuupload compatible."
                );
            }

            throw new Exception(
                "SeriesFlix: no se encontraron servidores Nuupload compatibles."
            );
        }

       android.util.Log.e("StreamHubProvider", "URL página Nuupload: " + nuploadUrl);
        String nuploadHtml = sfGetText(nuploadUrl, episodeUrl, userAgent);

        StringBuilder nuuploadDiagnostic = new StringBuilder();
        nuuploadDiagnostic.append("HTML principal: ").append(nuploadHtml.length());
        nuuploadDiagnostic.append(" caracteres | scripts=").append(countMatches(nuploadHtml, "(?i)<script\\b"));
        nuuploadDiagnostic.append(" | iframes=").append(countMatches(nuploadHtml, "(?i)<iframe\\b"));
        nuuploadDiagnostic.append(" | title=").append(extractDiagnosticTitle(nuploadHtml));
        nuuploadDiagnostic.append(" | player=").append(containsDiagnostic(nuploadHtml, "player"));
        nuuploadDiagnostic.append(" | video=").append(containsDiagnostic(nuploadHtml, "video"));
        nuuploadDiagnostic.append(" | m3u8=").append(containsDiagnostic(nuploadHtml, "m3u8"));
        nuuploadDiagnostic.append(" | source=").append(containsDiagnostic(nuploadHtml, "source"));
        nuuploadDiagnostic.append(" | atob=").append(containsDiagnostic(nuploadHtml, "atob"));


        java.util.regex.Matcher decoder = java.util.regex.Pattern.compile(
           "([A-Za-z_$][A-Za-z0-9_$]*)\\s*\\.forEach\\s*\\(\\s*function\\s+\\w+\\s*\\(\\s*value\\s*\\)\\s*\\{\\s*([A-Za-z_$][A-Za-z0-9_$]*)\\s*\\+=\\s*String\\.fromCharCode\\s*\\(\\s*parseInt\\s*\\(\\s*atob\\s*\\(\\s*value\\s*\\)\\s*\\.replace\\s*\\(\\s*/\\\\D/g\\s*,\\s*['\"]['\"]\\s*\\)\\s*\\)\\s*-\\s*(\\d+)\\s*\\)"
       ).matcher(nuploadHtml);

              boolean decoderFound = decoder.find();

       if (!decoderFound) {
           java.util.regex.Matcher iframeMatches =
               java.util.regex.Pattern.compile(
                   "<iframe\\b[^>]*\\bsrc=[\"'](https?://[^\"']+)[\"']",
                   java.util.regex.Pattern.CASE_INSENSITIVE
               ).matcher(nuploadHtml);

           while (iframeMatches.find()) {
               String iframeSrc = iframeMatches.group(1);

               try {
                   String iframeHtml = sfGetText(
                       iframeSrc, nuploadUrl, userAgent
                   );

                   java.util.regex.Matcher iframeDecoder =
                       decoder.pattern().matcher(iframeHtml);

                   if (iframeDecoder.find()) {
                       nuploadHtml = iframeHtml;
                       nuploadUrl = iframeSrc;
                       decoder = iframeDecoder;
                       decoderFound = true;

                       android.util.Log.e(
                           "StreamHubProvider",
                           "Nuupload: decodificador encontrado en iframe: "
                               + iframeSrc
                       );
                       break;
                   }
               } catch (Exception iframeError) {
                   android.util.Log.w(
                       "StreamHubProvider",
                       "Iframe descartado: " + iframeSrc
                           + " - " + iframeError.getMessage()
                   );
               }
           }

           
if (!decoderFound) {
    throw new Exception("Nuupload sin decodificador. " + nuuploadDiagnostic);
}
       }
String arrayName = decoder.group(1);
       long offset = Long.parseLong(decoder.group(3));

       String valuesText = sfGroup(
           nuploadHtml,
           "var\\s+" + java.util.regex.Pattern.quote(arrayName)
               + "\\s*=\\s*\\[(.*?)\\]",
           1
       );

       String session = sfGroup(
           nuploadHtml,
           "var\\s+sesz\\s*=\\s*[\"']([^\"']+)[\"']",
           1
       );

       android.util.Log.e(
           "StreamHubProvider",
           "Nuupload: matriz=" + arrayName
               + ", constante=" + offset
               + ", matrizEncontrada=" + (valuesText != null)
               + ", sesionEncontrada=" + (session != null)
       );

       if (valuesText == null) {
           throw new Exception("Nuupload: no se encontró la matriz de reproducción.");
       }

       if (session == null) {
           throw new Exception("Nuupload: no se encontró la sesión sesz.");
       }

       java.util.regex.Matcher values = java.util.regex.Pattern.compile(
           "[\"']([^\"']+)[\"']"
       ).matcher(valuesText);

       StringBuilder decodedUrl = new StringBuilder();

       while (values.find()) {
           byte[] decoded = android.util.Base64.decode(
               values.group(1),
               android.util.Base64.DEFAULT
           );

           String digits = new String(
               decoded,
               StandardCharsets.UTF_8
           ).replaceAll("\\D", "");

           if (digits.isEmpty()) {
               throw new Exception("Nuupload: dato de reproducción inválido.");
           }

           long value = Long.parseLong(digits);
           long character = value - offset;

           if (character < 0 || character > 65535) {
               throw new Exception("Nuupload: URL reconstruida inválida.");
           }

           decodedUrl.append((char) character);
       }

       String baseVideoUrl = decodedUrl.toString();

        if (!baseVideoUrl.startsWith("http")) {
            throw new Exception("Nuupload: no se pudo reconstruir la URL HLS.");
        }

        String finalVideoUrl = baseVideoUrl + "?s=" + session;

        android.util.Log.e(
            "StreamHubProvider",
            "Nuupload URL HLS: " + finalVideoUrl
        );


        JSONObject headers = new JSONObject();
        headers.put("User-Agent", userAgent);
        headers.put("Referer", nuploadUrl);

        android.net.Uri nuploadUri = android.net.Uri.parse(nuploadUrl);
        headers.put(
            "Origin",
            nuploadUri.getScheme() + "://" + nuploadUri.getAuthority()
        );

        headers.put("Accept", "*/*");

        JSONObject output = new JSONObject();
        output.put("url", finalVideoUrl);
        output.put("headers", headers);
        output.put("mime_type", "application/x-mpegURL");

        android.util.Log.i(
            "StreamHubProvider",
            "SeriesFlix LATINO: episodio localizado y URL HLS reconstruida."
        );

        return output;
    }


    private int countMatches(String value, String regex) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(value);
        int count = 0;
        while (m.find()) count++;
        return count;
    }

    private boolean containsDiagnostic(String value, String token) {
        return value.toLowerCase(java.util.Locale.ROOT)
            .contains(token.toLowerCase(java.util.Locale.ROOT));
    }

    private String extractDiagnosticTitle(String html) {
        java.util.regex.Matcher m = java.util.regex.Pattern
            .compile("(?is)<title[^>]*>(.*?)</title>").matcher(html);
        if (!m.find()) return "sin título";
        return m.group(1).replaceAll("\\s+", " ").trim()
            .replaceAll("[^a-zA-Z0-9áéíóúÁÉÍÓÚñÑ _.-]", "");
    }

    private String sfGetText(
        String address,
        String referer,
        String userAgent
    ) throws Exception {

        HttpURLConnection connection =
            (HttpURLConnection) new URL(address).openConnection();

        connection.setRequestMethod("GET");
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(30000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", userAgent);
        connection.setRequestProperty("Referer", referer);
        connection.setRequestProperty(
            "Accept",
            "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        );

        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 400
            ? connection.getInputStream()
            : connection.getErrorStream();

        StringBuilder content = new StringBuilder();

        if (stream != null) {
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8)
            );
            String line;

            while ((line = reader.readLine()) != null) {
                content.append(line).append('\n');
            }

            reader.close();
        }

        connection.disconnect();

        if (status < 200 || status >= 400) {
            throw new Exception(
                "SeriesFlix/Nuupload HTTP " + status
                + " al consultar " + address
            );
        }

        return content.toString();
    }

    private static String sfGroup(
        String source,
        String expression,
        int group
    ) {
        if (source == null) return null;

        java.util.regex.Matcher matcher =
            java.util.regex.Pattern.compile(
                expression,
                java.util.regex.Pattern.CASE_INSENSITIVE
                    | java.util.regex.Pattern.DOTALL
            ).matcher(source);

        return matcher.find() ? matcher.group(group) : null;
    }

    private static String sfCleanText(String html) {
        if (html == null) return "";

        String decoded = android.text.Html.fromHtml(
            html,
            android.text.Html.FROM_HTML_MODE_LEGACY
        ).toString();

        return decoded.replaceAll("\\s+", " ").trim();
    }

    private static String sfNormalize(String value) {
        String clean = sfCleanText(value).toLowerCase(java.util.Locale.ROOT);

        clean = java.text.Normalizer.normalize(
            clean,
            java.text.Normalizer.Form.NFD
        );

        return clean
            .replaceAll("\\p{M}+", "")
            .replaceAll("[^a-z0-9]", "");
    }

    private void showCatalog() {
        detailScreen = null;
        episodesContainer = null;
        episodesStatus = null;
        seasonSpinner = null;
        setContentView(root);
    }

    private void loadSeriesFlixEpisodes(
        String seriesUrl,
        LinearLayout targetScreen
    ) {
        executor.execute(() -> {
            try {
                final String userAgent =
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/124.0.0.0 Safari/537.36";

                String seriesHtml = sfGetText(
                    seriesUrl, "https://seriesflixhd.lol/", userAgent
                );

                java.util.regex.Matcher seasons =
                    java.util.regex.Pattern.compile(
                        "<a\\b[^>]*href=[\"']([^\"']*/temporada/[^\"']*)[\"'][^>]*>(.*?)</a>",
                        java.util.regex.Pattern.CASE_INSENSITIVE
                            | java.util.regex.Pattern.DOTALL
                    ).matcher(seriesHtml);

                LinkedHashMap<String, JSONArray> grouped =
                    new LinkedHashMap<>();

                while (seasons.find()) {
                    String label = sfCleanText(seasons.group(2));
                    java.util.regex.Matcher number =
                        java.util.regex.Pattern.compile(
                            "Temporada\\s*(\\d+)",
                            java.util.regex.Pattern.CASE_INSENSITIVE
                        ).matcher(label);

                    if (!number.find()) continue;

                    String seasonNumber = number.group(1);
                    if (grouped.containsKey(seasonNumber)) continue;

                    String seasonUrl = new URL(
                        new URL(seriesUrl), seasons.group(1)
                    ).toString();

                    String seasonHtml = sfGetText(
                        seasonUrl, seriesUrl, userAgent
                    );

                    JSONArray seasonEpisodes = new JSONArray();
                    java.util.regex.Matcher rows =
                        java.util.regex.Pattern.compile(
                            "<tr\\b[^>]*>(.*?)</tr>",
                            java.util.regex.Pattern.CASE_INSENSITIVE
                                | java.util.regex.Pattern.DOTALL
                        ).matcher(seasonHtml);

                    while (rows.find()) {
                        String row = rows.group(1);

                        String numberCell = sfGroup(
                            row,
                            "<[^>]*class=[\"'][^\"']*\\bNum\\b[^\"']*[\"'][^>]*>(.*?)</[^>]+>",
                            1
                        );
                        if (numberCell == null) continue;

                        java.util.regex.Matcher episodeNumber =
                            java.util.regex.Pattern.compile("\\d+")
                                .matcher(sfCleanText(numberCell));
                        if (!episodeNumber.find()) continue;

                        String episodeTitleHtml = sfGroup(
                            row,
                            "<td\\b[^>]*class=[\"'][^\"']*\\bMvTbTtl\\b[^\"']*[\"'][^>]*>.*?<a\\b[^>]*>(.*?)</a>",
                            1
                        );
                        String episodeHref = sfGroup(
                            row,
                            "<td\\b[^>]*class=[\"'][^\"']*\\bMvTbTtl\\b[^\"']*[\"'][^>]*>.*?<a\\b[^>]*href=[\"']([^\"']+)[\"']",
                            1
                        );

                        if (episodeHref == null) continue;

                        JSONObject episode = new JSONObject();
                        episode.put("episode", episodeNumber.group());
                        episode.put("title", episodeTitleHtml == null
                            ? "Episodio " + episodeNumber.group()
                            : sfCleanText(episodeTitleHtml));
                        episode.put("_sf_episode_url", new URL(
                            new URL(seasonUrl), episodeHref
                        ).toString());
                        seasonEpisodes.put(episode);
                    }

                    grouped.put(seasonNumber, seasonEpisodes);
                }

                handler.post(() -> {
                    if (isFinishing() || detailScreen != targetScreen) return;

                    episodesBySeason.clear();
                    episodesBySeason.putAll(grouped);

                    if (episodesStatus == null || seasonSpinner == null) return;

                    if (episodesBySeason.isEmpty()) {
                        episodesStatus.setText(
                            "SeriesFlix no devolvió temporadas para esta serie."
                        );
                        return;
                    }

                    ArrayList<String> seasonKeys =
                        new ArrayList<>(episodesBySeason.keySet());
                    ArrayList<String> labels = new ArrayList<>();
                    int count = 0;

                    for (String key : seasonKeys) {
                        labels.add("Temporada " + key);
                        JSONArray values = episodesBySeason.get(key);
                        if (values != null) count += values.length();
                    }

                    ArrayAdapter<String> seasonAdapter =
                        new ArrayAdapter<>(
                            VodActivity.this,
                            android.R.layout.simple_spinner_item,
                            labels
                        );
                    seasonAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item
                    );

                    seasonSpinner.setAdapter(seasonAdapter);
                    seasonSpinner.setOnItemSelectedListener(
                        new android.widget.AdapterView.OnItemSelectedListener() {
                            @Override
                            public void onItemSelected(
                                android.widget.AdapterView<?> parent,
                                View view,
                                int position,
                                long itemId
                            ) {
                                if (position >= 0 && position < seasonKeys.size()) {
                                    displaySeason(seasonKeys.get(position));
                                }
                            }

                            @Override
                            public void onNothingSelected(
                                android.widget.AdapterView<?> parent
                            ) {
                            }
                        }
                    );

                    episodesStatus.setText(
                        labels.size() + " temporadas · " + count
                        + " episodios · Fuente SeriesFlix"
                    );
                });
            } catch (Exception e) {
                handler.post(() -> {
                    if (detailScreen == targetScreen && episodesStatus != null) {
                        episodesStatus.setText(
                            "Error al cargar episodios de SeriesFlix: "
                            + e.getMessage()
                        );
                    }
                });
            }
        });
    }

    private void loadEpisodesInto(String id, LinearLayout targetScreen) {
        executor.execute(() -> {
            try {
                JSONObject response = new JSONObject(
                    get("catalog/languages/v2/episodes?id=" + enc(id))
                );

                JSONArray episodes = response.optJSONArray("episodes");
                LinkedHashMap<String, JSONArray> grouped =
                    new LinkedHashMap<>();

                if (episodes != null) {
                    for (int i = 0; i < episodes.length(); i++) {
                        JSONObject episode = episodes.optJSONObject(i);
                        if (episode == null) continue;

                        String season = episode.optString("season", "1");
                        JSONArray seasonEpisodes = grouped.get(season);

                        if (seasonEpisodes == null) {
                            seasonEpisodes = new JSONArray();
                            grouped.put(season, seasonEpisodes);
                        }

                        seasonEpisodes.put(episode);
                    }
                }

                handler.post(() -> {
                    if (isFinishing() || detailScreen != targetScreen) return;

                    episodesBySeason.clear();
                    episodesBySeason.putAll(grouped);

                    if (episodesStatus == null || seasonSpinner == null) return;

                    if (episodesBySeason.isEmpty()) {
                        episodesStatus.setText(
                            "No se encontraron episodios para esta serie."
                        );
                        return;
                    }

                    ArrayList<String> seasons = new ArrayList<>();
                    for (String season : episodesBySeason.keySet()) {
                        seasons.add("Temporada " + season);
                    }

                    ArrayAdapter<String> seasonAdapter =
                        new ArrayAdapter<>(
                            VodActivity.this,
                            android.R.layout.simple_spinner_item,
                            seasons
                        );
                    seasonAdapter.setDropDownViewResource(
                        android.R.layout.simple_spinner_dropdown_item
                    );

                    seasonSpinner.setAdapter(seasonAdapter);
                    seasonSpinner.setOnItemSelectedListener(
                        new android.widget.AdapterView.OnItemSelectedListener() {
                            @Override
                            public void onItemSelected(
                                android.widget.AdapterView<?> parent,
                                View view,
                                int position,
                                long itemId
                            ) {
                                if (position >= 0 &&
                                    position < seasons.size()) {
                                    String season = new ArrayList<>(
                                        episodesBySeason.keySet()
                                    ).get(position);
                                    displaySeason(season);
                                }
                            }

                            @Override
                            public void onNothingSelected(
                                android.widget.AdapterView<?> parent
                            ) {
                            }
                        }
                    );

                    episodesStatus.setText(
                        episodes.length() + " episodios disponibles"
                    );
                });
            } catch (Exception e) {
                handler.post(() -> {
                    if (detailScreen == targetScreen &&
                        episodesStatus != null) {
                        episodesStatus.setText(
                            "Error al cargar episodios: " + e.getMessage()
                        );
                    }
                });
            }
        });
    }

    private void displaySeason(String season) {
        if (episodesContainer == null) return;

        episodesContainer.removeAllViews();
        episodeAvailabilityViews.clear();
        JSONArray episodes = episodesBySeason.get(season);

        if (episodes == null || episodes.length() == 0) {
            episodesStatus.setText("No hay episodios en esta temporada.");
            return;
        }

        episodesStatus.setText(
            episodes.length() + " episodios · Temporada " + season
        );

        for (int i = 0; i < episodes.length(); i++) {
            JSONObject episode = episodes.optJSONObject(i);
            if (episode == null) continue;

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12), dp(12), dp(12), dp(12));
            card.setBackgroundColor(Color.rgb(24, 31, 39));

            LinearLayout.LayoutParams cardParams =
                new LinearLayout.LayoutParams(-1, -2);
            cardParams.bottomMargin = dp(8);
            episodesContainer.addView(card, cardParams);

            String number = episode.optString("episode", String.valueOf(i + 1));
            String episodeTitle = episode.optString(
                "title", "Episodio " + number
            );

            TextView heading = new TextView(this);
            heading.setText("EPISODIO " + number + "  ·  " + episodeTitle);
            heading.setTextColor(Color.WHITE);
            heading.setTextSize(15);
            heading.setTypeface(null, 1);
            card.addView(heading);

            String overview = episode.optString(
                "description", episode.optString("overview", "")
            );

            if (!overview.isEmpty()) {
                TextView description = new TextView(this);
                description.setText(overview);
                description.setTextColor(Color.LTGRAY);
                description.setTextSize(13);
                description.setPadding(0, dp(7), 0, 0);
                card.addView(description);
            }

            final int selectedSeasonNumber = parseEpisodeNumber(season, 1);
            final int selectedEpisodeNumber =
                parseEpisodeNumber(number, i + 1);
            final String availabilityKey =
                currentTitleId + "|" + season + "|" + number;

            TextView state = new TextView(this);
            state.setTextSize(12);
            state.setPadding(0, dp(7), 0, 0);
            card.addView(state);

            final boolean isSeriesFlix =
                "seriesflix".equals(currentProvider);

            if (isSeriesFlix) {
                state.setVisibility(View.GONE);
            } else {
                episodeAvailabilityViews.put(availabilityKey, state);

                String availabilityState;
                boolean startAvailabilityCheck = false;

                synchronized (episodeAvailability) {
                    availabilityState = episodeAvailability.get(availabilityKey);

                    if (availabilityState == null ||
                        EP_UNKNOWN.equals(availabilityState)) {
                        availabilityState = EP_CHECKING;
                        episodeAvailability.put(
                            availabilityKey, availabilityState
                        );
                        startAvailabilityCheck = true;
                    }
                }

                setAvailabilityLabel(state, availabilityState);

                if (startAvailabilityCheck) {
                    checkEpisodeAvailability(
                        currentTitleId,
                        selectedSeasonNumber,
                        selectedEpisodeNumber,
                        availabilityKey
                    );
                }
            }

            Button playEpisode = makeButton("REPRODUCIR EPISODIO");
            LinearLayout.LayoutParams playParams =
                new LinearLayout.LayoutParams(-1, dp(44));
            playParams.topMargin = dp(12);
            card.addView(playEpisode, playParams);

            final String selectedEpisodeTitle = episodeTitle;
            playEpisode.setOnClickListener(v -> {
                String displayTitle = currentTitle + " · " + selectedEpisodeTitle;
                if (isSeriesFlix) {
                    playSeriesFlixEpisode(
                        selectedSeasonNumber,
                        selectedEpisodeNumber,
                        displayTitle
                    );
                } else {
                    resolveAndPlay(
                        currentTitleId,
                        selectedSeasonNumber,
                        selectedEpisodeNumber,
                        displayTitle
                    );
                }
            });
        }
    }

    private void setAvailabilityLabel(TextView view, String availability) {
        if (EP_UNAVAILABLE.equals(availability)) {
            view.setVisibility(View.VISIBLE);
            view.setText("No disponible");
            view.setTextColor(Color.RED);
        } else {
            view.setText("");
            view.setVisibility(View.GONE);
        }
    }

    private void checkEpisodeAvailability(
        String titleId,
        int season,
        int episode,
        String availabilityKey
    ) {
        try {
            availabilityExecutor.execute(() -> {
                String resultState = EP_UNKNOWN;
                HttpURLConnection connection = null;

                try {
                    JSONObject request = new JSONObject();
                    request.put("mode", "library");
                    request.put("title_id", titleId);
                    request.put("audio_language", AUDIO_LANGUAGE);
                    request.put("season", season);
                    request.put("episode", episode);
                    request.put("maximum_resolution", 1080);
                    request.put("preferred_provider", "moviebox");

                    URL url = new URL(BASE + "playback/v1/resolve");
                    connection = (HttpURLConnection) url.openConnection();
                    connection.setRequestMethod("POST");
                    connection.setConnectTimeout(12000);
                    connection.setReadTimeout(15000);
                    connection.setDoOutput(true);
                    connection.setRequestProperty(
                        "Accept", "application/json"
                    );
                    connection.setRequestProperty(
                        "Content-Type", "application/json; charset=utf-8"
                    );
                    connection.setRequestProperty(
                        "User-Agent", "Mozilla/5.0"
                    );

                    byte[] body = request.toString().getBytes(
                        StandardCharsets.UTF_8
                    );

                    java.io.OutputStream output =
                        connection.getOutputStream();
                    output.write(body);
                    output.close();

                    int code = connection.getResponseCode();
                    InputStream stream = code >= 200 && code < 300
                        ? connection.getInputStream()
                        : connection.getErrorStream();

                    StringBuilder responseText = new StringBuilder();

                    if (stream != null) {
                        BufferedReader reader = new BufferedReader(
                            new InputStreamReader(
                                stream, StandardCharsets.UTF_8
                            )
                        );
                        String line;
                        while ((line = reader.readLine()) != null) {
                            responseText.append(line);
                        }
                        reader.close();
                    }

                    JSONObject result = new JSONObject(
                        responseText.toString()
                    );

                    if (code >= 200 && code < 300) {
                        JSONObject playback =
                            result.optJSONObject("playback");

                        if (playback != null &&
                            "direct".equals(
                                playback.optString("kind", "")
                            ) &&
                            !playback.optString("url", "").isEmpty()) {
                            resultState = EP_AVAILABLE;
                        }
                    } else {
                        JSONObject errorObj = result.optJSONObject("error");
                        String errCode = result.optString("code", "");
                        if (errCode.isEmpty() && errorObj != null) {
                            errCode = errorObj.optString("code", "");
                        }
                        if ("language_episode_unavailable".equals(errCode)) {
                            try {
                                JSONObject fallback = resolveSeriesFlix(
                                    currentTitle,
                                    season,
                                    episode
                                );
                                if (fallback != null &&
                                    !fallback.optString("url", "").isEmpty()) {
                                    resultState = EP_AVAILABLE;
                                } else {
                                    resultState = EP_UNAVAILABLE;
                                }
                            } catch (Exception sfIgnored) {
                                resultState = EP_UNAVAILABLE;
                            }
                        }
                    }

                } catch (Exception ignored) {
                    resultState = EP_UNKNOWN;
                } finally {
                    if (connection != null) {
                        connection.disconnect();
                    }
                }

                final String finalState = resultState;

                synchronized (episodeAvailability) {
                    episodeAvailability.put(
                        availabilityKey, finalState
                    );
                }

                handler.post(() -> {
                    TextView currentView =
                        episodeAvailabilityViews.get(availabilityKey);

                    if (currentView != null &&
                        currentView.getParent() != null) {
                        setAvailabilityLabel(currentView, finalState);
                    }
                });
            });
        } catch (RuntimeException e) {
            synchronized (episodeAvailability) {
                episodeAvailability.put(availabilityKey, EP_UNKNOWN);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (detailScreen != null) {
            showCatalog();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeInstanceRef = new WeakReference<>(this);
        resolvingPlayback = false;
    }

    @Override
    protected void onDestroy() {
        availabilityExecutor.shutdownNow();
        subtitleExecutor.shutdownNow();
        executor.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
