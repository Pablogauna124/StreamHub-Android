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
    private static final int REQ_VOD_PLAYER = 7101;
    private android.app.Dialog introDialog;
    private boolean introFinished = false;
    private Runnable introTimeoutRunnable = null;
    private Runnable pendingAfterIntro = null;
    private static final String BASE = "https://easyapi.sh/";
    private static final String AUDIO_LANGUAGE = "es-419";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private ExecutorService catalogExecutor = Executors.newFixedThreadPool(2);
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
    private GridView list;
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
    private int catalogGeneration = 0;
    private TextView catalogSubtitleView;
    private View continueWatchingHeading;
    private View continueWatchingRow;
    private Button moviesTabBtn;
    private Button seriesTabBtn;
    private String selectedCategory = "Todos";
    private final java.util.List<JSONObject> masterMovieMetas = new java.util.ArrayList<>();
    private final java.util.List<JSONObject> masterSeriesMetas = new java.util.ArrayList<>();
    private final java.util.List<Button> categoryButtons = new java.util.ArrayList<>();
    private LinearLayout categoryBarContainer;
    private int catalogGridId = View.NO_ID;
    private Runnable searchDebounce;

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
    private String currentYear = "";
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

    private int bg = Color.rgb(0, 0, 0);
    private int green = Color.rgb(229, 9, 20);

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

        boolean isTv = getPackageManager().hasSystemFeature(
            android.content.pm.PackageManager.FEATURE_LEANBACK
        );

        TextView heading = new TextView(this);
        heading.setText("PELIS Y SERIES");
        heading.setTextColor(green);
        heading.setTextSize(18);
        heading.setTypeface(null, 1);
        heading.setPadding(0, 0, 0, 0);
        root.addView(heading);

        TextView warning = new TextView(this);
        warning.setText("Catálogo con audio español latino confirmado.");
        warning.setTextColor(Color.LTGRAY);
        warning.setTextSize(11);
        warning.setPadding(0, 0, 0, dp(5));
        catalogSubtitleView = warning;
        root.addView(warning);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);

        Button movies = makeButton("PELÍCULAS");
        Button series = makeButton("SERIES");
        movies.setId(View.generateViewId());
        series.setId(View.generateViewId());
        movies.setBackgroundTintList(null);
        series.setBackgroundTintList(null);
        movies.setTypeface(null, android.graphics.Typeface.BOLD);
        series.setTypeface(null, android.graphics.Typeface.BOLD);
        movies.setTextSize(12);
        series.setTextSize(12);

        movies.setPadding(dp(14), 0, dp(14), 0);
        series.setPadding(dp(14), 0, dp(14), 0);
        movies.setMinimumWidth(0);
        series.setMinimumWidth(0);
        LinearLayout.LayoutParams moviesTabParams =
            new LinearLayout.LayoutParams(-2, dp(32));
        moviesTabParams.rightMargin = dp(6);
        LinearLayout.LayoutParams seriesTabParams =
            new LinearLayout.LayoutParams(-2, dp(32));
        seriesTabParams.leftMargin = dp(2);

        tabs.addView(movies, moviesTabParams);
        tabs.addView(series, seriesTabParams);
        root.addView(tabs);
        categoryBarContainer = new LinearLayout(this);
        categoryBarContainer.setOrientation(LinearLayout.VERTICAL);
        categoryBarContainer.setVisibility(View.VISIBLE);
        categoryBarContainer.addView(buildCategoryBar());
        root.addView(categoryBarContainer, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        addContinueWatchingSection(root);

        final Runnable updateTabStyles = () -> {
            boolean isMovie = "movie".equals(kind);

            android.graphics.drawable.GradientDrawable moviesBg =
                new android.graphics.drawable.GradientDrawable();
            moviesBg.setCornerRadius(dp(12));
            if (movies.hasFocus()) {
                moviesBg.setColor(isMovie ? Color.rgb(65, 10, 14) : Color.rgb(38, 12, 15));
                moviesBg.setStroke(dp(3), Color.WHITE);
                movies.setTextColor(Color.WHITE);
            } else if (isMovie) {
                moviesBg.setColor(Color.rgb(229, 9, 20));
                moviesBg.setStroke(dp(1), Color.rgb(255, 110, 115));
                movies.setTextColor(Color.WHITE);
            } else {
                moviesBg.setColor(Color.rgb(20, 20, 20));
                moviesBg.setStroke(dp(1), Color.rgb(55, 55, 55));
                movies.setTextColor(Color.LTGRAY);
            }
            movies.setBackground(moviesBg);

            android.graphics.drawable.GradientDrawable seriesBg =
                new android.graphics.drawable.GradientDrawable();
            seriesBg.setCornerRadius(dp(12));
            if (series.hasFocus()) {
                seriesBg.setColor(!isMovie ? Color.rgb(65, 10, 14) : Color.rgb(38, 12, 15));
                seriesBg.setStroke(dp(3), Color.WHITE);
                series.setTextColor(Color.WHITE);
            } else if (!isMovie) {
                seriesBg.setColor(Color.rgb(229, 9, 20));
                seriesBg.setStroke(dp(1), Color.rgb(255, 110, 115));
                series.setTextColor(Color.WHITE);
            } else {
                seriesBg.setColor(Color.rgb(20, 20, 20));
                seriesBg.setStroke(dp(1), Color.rgb(55, 55, 55));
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
        search.setTextSize(13);
        search.setPadding(dp(8), 0, dp(8), 0);
        search.setBackgroundColor(Color.rgb(24, 24, 24));



        moviesTabBtn = movies;
        seriesTabBtn = series;

        int searchId = View.generateViewId();
        int resultsId = View.generateViewId();
        catalogGridId = resultsId;

        search.setId(searchId);
        search.setFocusable(true);
        search.setFocusableInTouchMode(true);
        search.setNextFocusDownId(movies.getId());
        movies.setNextFocusUpId(searchId);
        series.setNextFocusUpId(searchId);
        updateTabsDownNavigation();

        searchRow.addView(search,
            new LinearLayout.LayoutParams(-1, dp(38)));

        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        root.removeView(heading);
        topBar.addView(heading, new LinearLayout.LayoutParams(0, dp(42), 1));
        topBar.addView(searchRow,
            new LinearLayout.LayoutParams(isTv ? dp(260) : dp(190), dp(38)));
        root.addView(topBar, 0);

        search.setOnEditorActionListener((v, action, event) -> {
            if (searchDebounce != null) handler.removeCallbacks(searchDebounce);
            query = search.getText().toString().trim();
            loadCatalog(true);
            return true;
        });

        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable text) {
                updateSearchSpaceVisibility();

                if (searchDebounce != null) handler.removeCallbacks(searchDebounce);

                searchDebounce = () -> {
                    if (isFinishing()) return;

                    String newQuery = search.getText().toString().trim();
                    if (!newQuery.equals(query)) {
                        query = newQuery;
                        loadCatalog(true);
                    }
                };

                handler.postDelayed(searchDebounce, 600);
            }
        });

        search.setOnFocusChangeListener((v, hasFocus) -> updateSearchSpaceVisibility());

        search.setOnClickListener(v -> {
            search.requestFocus();
            updateSearchSpaceVisibility();
            search.setSelection(search.getText().length());
            search.postDelayed(() -> {
                android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(search,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                }
            }, 150);
        });

        search.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                    && event.getAction() == android.view.KeyEvent.ACTION_UP) {
                search.requestFocus();
                search.setSelection(search.getText().length());
                android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(search,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                }
                return true;
            }
            return false;
        });

        status = new TextView(this);
        status.setTextColor(Color.LTGRAY);
        status.setTextSize(13);
        status.setPadding(0, dp(8), 0, dp(8));
        root.addView(status);

        list = new GridView(this);
        list.setId(resultsId);
        list.setBackgroundColor(bg);
        list.setFocusable(true);
        list.setFocusableInTouchMode(true);
        list.setDescendantFocusability(
            android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        final int columns = isTv ? 7 : 3;
        final int horizontalGap = isTv ? 14 : 10;
        list.setNumColumns(columns);
        list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        list.setHorizontalSpacing(dp(horizontalGap));
        list.setVerticalSpacing(dp(isTv ? 12 : 10));
        list.setPadding(dp(4), dp(4), dp(4), 0);
        list.setClipToPadding(false);
        list.setSelector(android.R.color.transparent);

        float density = getResources().getDisplayMetrics().density;
        int screenWidthDp = (int) (getResources().getDisplayMetrics().widthPixels
            / density);
        int availableWidthDp = screenWidthDp - 24 - 8
            - horizontalGap * (columns - 1);
        int posterWidthDp = Math.max(40, availableWidthDp / columns);
        final int posterHeight = dp((int) Math.ceil(posterWidthDp * 1.5));

        adapter = new ArrayAdapter<String>(
            this, android.R.layout.simple_list_item_1
        ) {
            @Override
            public View getView(int position, View convertView,
                                android.view.ViewGroup parent) {
                LinearLayout card;
                VodRowHolder holder;

                if (convertView == null) {
                    card = new LinearLayout(VodActivity.this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                    card.setPadding(dp(4), dp(4), dp(4), dp(6));
                    card.setFocusable(false);
                    card.setFocusableInTouchMode(false);
                    card.setClickable(false);

                    card.setBackgroundColor(Color.TRANSPARENT);

                    ImageView poster = new ImageView(VodActivity.this);
                    poster.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    android.graphics.drawable.GradientDrawable posterShape =
                        new android.graphics.drawable.GradientDrawable();
                    posterShape.setColor(Color.rgb(20, 20, 20));
                    posterShape.setCornerRadius(dp(8));
                    poster.setBackground(posterShape);
                    poster.setClipToOutline(true);
                    card.addView(poster, new LinearLayout.LayoutParams(
                        -1, posterHeight
                    ));

                    TextView title = new TextView(VodActivity.this);
                    title.setTextColor(Color.WHITE);
                    title.setTextSize(isTv ? 13 : 12);
                    title.setTypeface(null, android.graphics.Typeface.BOLD);
                    title.setGravity(Gravity.CENTER);
                    title.setMaxLines(2);
                    title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    title.setPadding(dp(3), dp(7), dp(3), 0);

                    card.addView(title, new LinearLayout.LayoutParams(
                        -1, dp(isTv ? 43 : 39)
                    ));

                    holder = new VodRowHolder();
                    holder.poster = poster;
                    holder.title = title;
                    card.setTag(holder);
                } else {
                    card = (LinearLayout) convertView;
                    holder = (VodRowHolder) card.getTag();
                }

                boolean isSelected = list != null
                    && list.hasFocus()
                    && list.getSelectedItemPosition() == position;
                applyVodCardFocusVisual(card, holder.poster, isSelected);

                holder.title.setText(getItem(position));
                android.widget.ProgressBar cb = card.findViewWithTag("cpb"); TextView cw = card.findViewWithTag("cwb");
                if (cb == null) { cb = new android.widget.ProgressBar(VodActivity.this, null, android.R.attr.progressBarStyleHorizontal); cb.setTag("cpb"); cb.setProgressDrawable(buildCyanBar()); cb.setMax(100); card.addView(cb, 1, new LinearLayout.LayoutParams(-1, dp(4))); }
                if (cw == null) { cw = new TextView(VodActivity.this); cw.setTag("cwb"); cw.setTextSize(10); cw.setTypeface(null, 1); cw.setTextColor(Color.rgb(229, 9, 20)); cw.setGravity(Gravity.CENTER); card.addView(cw); }
                JSONObject mi = metas.optJSONObject(position);
                JSONObject mr = mi == null ? null : getProgRec(("series".equals(mi.optString("type", kind)) ? "series:" : "movie:") + mi.optString("_provider", "easyplay") + ":" + mi.optString("id", ""));
                int mp = getProgPct(mr);
                if (mp > 0) { cb.setVisibility(View.VISIBLE); cb.setProgress(mp); cw.setVisibility(View.VISIBLE); cw.setText((mr.optBoolean("watched", false) || mp >= 95) ? "✓ Visto" : "Visto " + mp + "%"); } else { cb.setVisibility(View.GONE); cw.setVisibility(View.GONE); }

                JSONObject item = metas.optJSONObject(position);
                String posterUrl = item != null
                    ? item.optString("poster", "") : "";

                Picasso.get().cancelRequest(holder.poster);

                if (!posterUrl.isEmpty()
                        && posterUrl.startsWith("https://")) {
                    Picasso.get()
                        .load(posterUrl)
                        .placeholder(android.R.drawable.ic_menu_gallery)
                        .error(android.R.drawable.ic_menu_gallery)
                        .fit()
                        .centerInside()
                        .into(holder.poster);
                } else {
                    holder.poster.setImageResource(
                        android.R.drawable.ic_menu_gallery
                    );
                }

                return card;
            }
        };

        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        list.setOnTouchListener((v, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_UP) {
                list.post(() -> {
                    int first = list.getFirstVisiblePosition();
                    int visible = list.getChildCount();
                    if (visible > 0) {
                        maybeLoadNextPage(first + visible - 1);
                    }
                });
            }
            return false;
        });

        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {
            }

            @Override
            public void onScroll(AbsListView view, int firstVisibleItem,
                                 int visibleItemCount, int totalItemCount) {
                if (visibleItemCount > 0) {
                    maybeLoadNextPage(firstVisibleItem + visibleItemCount - 1);
                }
            }
        });

        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < metas.length()) {
                showDetails(metas.optJSONObject(position));
            }
        });

        list.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent,
                                       View view, int position, long id) {
                android.util.Log.d("VOD_GRID", "onItemSelected pos=" + position
                    + " count=" + adapter.getCount()
                    + " first=" + list.getFirstVisiblePosition()
                    + " last=" + list.getLastVisiblePosition());
                refreshVodGridFocusVisuals();
                maybeLoadNextPage(position);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {
                refreshVodGridFocusVisuals();
            }
        });

        list.setOnFocusChangeListener((v, hasFocus) -> {
            android.util.Log.d("VOD_GRID", "gridFocus=" + hasFocus
                + " sel=" + list.getSelectedItemPosition()
                + " count=" + adapter.getCount());
            refreshVodGridFocusVisuals();
            list.post(this::refreshVodGridFocusVisuals);
            if (hasFocus) {
                int sel = list.getSelectedItemPosition();
                if (sel >= 0) {
                    maybeLoadNextPage(sel);
                }
            }
        });

        setContentView(root);


    }


    private boolean isSearchModeActive() { return search != null && search.getText().toString().trim().length() > 0; }
    private JSONObject getProgRec(String k) {
        try { String r = k == null ? null : getSharedPreferences("vod_progress", MODE_PRIVATE).getString(k, null); return r == null ? null : new JSONObject(r); } catch (Exception e) { return null; }
    }
    private int getProgPct(JSONObject r) {
        if (r == null) return -1;
        if (r.optBoolean("watched", false)) return 100;
        long p0 = r.optLong("position", 0L), d0 = r.optLong("duration", 0L);
        return (d0 <= 0 || p0 <= 0) ? -1 : (int) Math.min(100L, p0 * 100L / d0);
    }
    private android.graphics.drawable.Drawable buildCyanBar() {
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(); bg.setColor(Color.rgb(34, 34, 34)); bg.setCornerRadius(dp(3));
        android.graphics.drawable.GradientDrawable fg = new android.graphics.drawable.GradientDrawable(); fg.setColor(Color.rgb(229, 9, 20)); fg.setCornerRadius(dp(3));
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{bg, new android.graphics.drawable.ClipDrawable(fg, Gravity.START, 1)});
        ld.setId(0, android.R.id.background); ld.setId(1, android.R.id.progress); return ld;
    }

    private void updateSearchSpaceVisibility() {
        boolean hideExtras = isSearchModeActive();
        if (catalogSubtitleView != null) {
            catalogSubtitleView.setVisibility(hideExtras ? View.GONE : View.VISIBLE);
        }
        if (continueWatchingHeading != null) {
            continueWatchingHeading.setVisibility(hideExtras ? View.GONE : View.VISIBLE);
        }
        if (continueWatchingRow != null) {
            continueWatchingRow.setVisibility(hideExtras ? View.GONE : View.VISIBLE);
        }
        updateTabsDownNavigation();
    }

    private void updateTabsDownNavigation() {
        if (moviesTabBtn == null || seriesTabBtn == null) return;
        boolean hasContinueWatching = continueWatchingRow != null
            && continueWatchingRow.getVisibility() == View.VISIBLE
            && continueWatchingRow.getId() != View.NO_ID;
        int nextDown = hasContinueWatching
            ? continueWatchingRow.getId()
            : catalogGridId;
        moviesTabBtn.setNextFocusDownId(nextDown);
        seriesTabBtn.setNextFocusDownId(nextDown);
    }

    private void refreshContinueWatchingSection() {
        if (root == null) return;
        if (continueWatchingHeading != null) {
            root.removeView(continueWatchingHeading);
            continueWatchingHeading = null;
        }
        if (continueWatchingRow != null) {
            root.removeView(continueWatchingRow);
            continueWatchingRow = null;
        }
        // Insertar justo después de las pestañas (índice 2: topBar=0, tabs=1)
        int insertIndex = Math.min(2, root.getChildCount());
        addContinueWatchingSectionAt(root, insertIndex);
        updateSearchSpaceVisibility();
    }

    private void addContinueWatchingSection(LinearLayout container) {
        addContinueWatchingSectionAt(container, -1);
    }

    private void addContinueWatchingSectionAt(LinearLayout container, int index) {
        android.content.SharedPreferences prefs =
            getSharedPreferences("vod_progress", MODE_PRIVATE);

        java.util.ArrayList<java.util.Map.Entry<String, ?>> entries =
            new java.util.ArrayList<>(prefs.getAll().entrySet());

        entries.removeIf(entry -> !(entry.getValue() instanceof String));

        entries.sort((a, b) -> {
            try {
                long ta = new JSONObject((String) a.getValue()).optLong("updated_at");
                long tb = new JSONObject((String) b.getValue()).optLong("updated_at");
                return Long.compare(tb, ta);
            } catch (Exception e) {
                return 0;
            }
        });

        if (entries.isEmpty()) return;

        TextView heading = new TextView(this);
        heading.setText("SEGUIR VIENDO");
        heading.setTextColor(Color.WHITE);
        heading.setTextSize(14);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setPadding(0, dp(7), 0, dp(4));
        continueWatchingHeading = heading;

        android.widget.HorizontalScrollView horizontal =
            new android.widget.HorizontalScrollView(this);
        int cwRowId = View.generateViewId();
        horizontal.setId(cwRowId);
        horizontal.setHorizontalScrollBarEnabled(false);
        horizontal.setFillViewport(false);
        horizontal.setClipToPadding(false);
        horizontal.setPadding(dp(2), dp(2), dp(2), dp(2));
        horizontal.setDescendantFocusability(
            android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS);
        continueWatchingRow = horizontal;

        LinearLayout cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        cards.setClipToPadding(false);

        java.util.HashSet<String> seenSeriesKeys = new java.util.HashSet<>();
        int upTargetId = moviesTabBtn != null ? moviesTabBtn.getId() : View.NO_ID;

        for (java.util.Map.Entry<String, ?> entry : entries) {
            try {
                final String progressKey = entry.getKey();
                if (progressKey.startsWith("episode:")) {
                    String[] parts = progressKey.split(":");
                    if (parts.length >= 3 && !seenSeriesKeys.add(parts[1] + ":" + parts[2])) continue;
                }
                final JSONObject data = new JSONObject((String) entry.getValue());
                String title = data.optString("title", "Contenido");
                String posterUrl = data.optString("poster", "");
                long position = data.optLong("position", 0);
                long duration = data.optLong("duration", 0);

                if (data.optBoolean("watched", false) || duration <= 0 || position <= 0 || position >= duration - 15000L) continue;

                int percent = (int) Math.min(100, position * 100L / duration);

                LinearLayout card = new LinearLayout(this);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setPadding(dp(6), dp(6), dp(8), dp(6));
                card.setFocusable(true);
                card.setFocusableInTouchMode(false);
                card.setClickable(true);
                if (upTargetId != View.NO_ID) {
                    card.setNextFocusUpId(upTargetId);
                }
                if (catalogGridId != View.NO_ID) {
                    card.setNextFocusDownId(catalogGridId);
                }

                final Runnable applyCardFocusStyle = () -> {
                    boolean focused = card.hasFocus();
                    android.graphics.drawable.GradientDrawable background =
                        new android.graphics.drawable.GradientDrawable();
                    background.setColor(focused
                        ? Color.rgb(65, 10, 14)
                        : Color.rgb(20, 20, 20));
                    background.setCornerRadius(dp(10));
                    background.setStroke(
                        dp(focused ? 2 : 1),
                        focused ? Color.rgb(229, 9, 20) : Color.rgb(60, 60, 60)
                    );
                    card.setBackground(background);
                    card.setScaleX(focused ? 1.03f : 1.0f);
                    card.setScaleY(focused ? 1.03f : 1.0f);
                    card.setElevation(focused ? dp(8) : 0);
                };
                applyCardFocusStyle.run();

                ImageView cover = new ImageView(this);
                cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                cover.setBackgroundColor(Color.rgb(32, 32, 32));

                LinearLayout.LayoutParams coverParams =
                    new LinearLayout.LayoutParams(dp(60), dp(86));
                coverParams.rightMargin = dp(8);
                card.addView(cover, coverParams);

                if (!posterUrl.trim().isEmpty()) {
                    com.squareup.picasso.Picasso.get()
                        .load(posterUrl)
                        .fit()
                        .centerCrop()
                        .into(cover);
                }

                LinearLayout details = new LinearLayout(this);
                details.setOrientation(LinearLayout.VERTICAL);
                details.setGravity(Gravity.CENTER_VERTICAL);

                TextView name = new TextView(this);
                name.setText(title);
                name.setTextColor(Color.WHITE);
                name.setTextSize(12);
                name.setTypeface(null, android.graphics.Typeface.BOLD);
                name.setMaxLines(3);
                name.setEllipsize(android.text.TextUtils.TruncateAt.END);
                details.addView(name);

                TextView progressText = new TextView(this);
                progressText.setText("Continuar · " + percent + "%");
                progressText.setTextColor(Color.LTGRAY);
                progressText.setTextSize(11);
                progressText.setPadding(0, dp(4), 0, dp(3));
                details.addView(progressText);

                android.widget.ProgressBar progress =
                    new android.widget.ProgressBar(
                        this, null, android.R.attr.progressBarStyleHorizontal
                    );
                progress.setProgressDrawable(buildCyanBar()); progress.setMax(100); progress.setProgress(percent);
                details.addView(progress,
                    new LinearLayout.LayoutParams(-1, dp(5)));

                card.addView(details,
                    new LinearLayout.LayoutParams(0, -1, 1));

                card.setOnFocusChangeListener((v, hasFocus) -> {
                    applyCardFocusStyle.run();
                    name.setTextColor(hasFocus
                        ? Color.rgb(229, 9, 20)
                        : Color.WHITE);
                    if (hasFocus) {
                        horizontal.smoothScrollTo(
                            Math.max(0, card.getLeft() - dp(12)), 0
                        );
                    }
                });

                card.setOnClickListener(v ->
                    resumeFromContinueWatching(progressKey, data)
                );

                LinearLayout.LayoutParams cardParams =
                    new LinearLayout.LayoutParams(dp(245), dp(100));
                cardParams.rightMargin = dp(9);
                cards.addView(card, cardParams);
            } catch (Exception ignored) {
            }
        }

        if (cards.getChildCount() == 0) {
            continueWatchingHeading = null;
            continueWatchingRow = null;
            return;
        }

        horizontal.addView(cards);
        LinearLayout.LayoutParams rowParams =
            new LinearLayout.LayoutParams(-1, dp(108));

        if (index >= 0 && index <= container.getChildCount()) {
            container.addView(heading, index);
            container.addView(horizontal, index + 1, rowParams);
        } else {
            container.addView(heading);
            container.addView(horizontal, rowParams);
        }
    }

    private void resumeFromContinueWatching(String key, JSONObject data) {
        if (key == null || data == null) return;
        String displayTitle = data.optString("title", "Contenido");
        String posterUrl = data.optString("poster", "");

        if (key.startsWith("movie:")) {
            String rest = key.substring("movie:".length());
            int sep = rest.indexOf(':');
            if (sep <= 0 || sep >= rest.length() - 1) {
                Toast.makeText(this,
                    "No se pudo identificar la película guardada.",
                    Toast.LENGTH_SHORT).show();
                return;
            }
            String provider = rest.substring(0, sep);
            String movieId = rest.substring(sep + 1);

            currentTitleId = movieId;
            currentTitle = displayTitle;
            currentPosterUrl = posterUrl;
            currentProvider = provider;
            currentSeriesFlixUrl = "";
            episodesBySeason.clear();

            resolveAndPlay(movieId, 0, 0, displayTitle);
            return;
        }

        if (key.startsWith("episode:")) {
            String rest = key.substring("episode:".length());
            int firstSep = rest.indexOf(':');
            int lastSep = rest.lastIndexOf(':');
            int secondLastSep = lastSep > 0
                ? rest.lastIndexOf(':', lastSep - 1) : -1;

            if (firstSep <= 0 || secondLastSep <= firstSep || lastSep <= secondLastSep) {
                Toast.makeText(this,
                    "No se pudo identificar el episodio guardado.",
                    Toast.LENGTH_SHORT).show();
                return;
            }

            String provider = rest.substring(0, firstSep);
            String seriesId = rest.substring(firstSep + 1, secondLastSep);
            int season = parseEpisodeNumber(
                rest.substring(secondLastSep + 1, lastSep), 1);
            int episode = parseEpisodeNumber(
                rest.substring(lastSep + 1), 1);

            String baseSeriesTitle = displayTitle;
            int dotIdx = displayTitle.indexOf(" · ");
            if (dotIdx > 0) {
                baseSeriesTitle = displayTitle.substring(0, dotIdx).trim();
            }

            currentTitleId = seriesId;
            currentTitle = baseSeriesTitle;
            currentPosterUrl = posterUrl;
            currentProvider = provider;
            episodesBySeason.clear();

            if ("seriesflix".equals(provider)) {
                String sfUrl = seriesId.startsWith("sf:")
                    ? seriesId.substring(3) : seriesId;
                currentSeriesFlixUrl = sfUrl;
                currentSeriesFlixLanguage = null;
                Toast.makeText(this,
                    "Reanudando " + displayTitle + "...",
                    Toast.LENGTH_SHORT).show();
                startSeriesFlixPlayback(
                    sfUrl, season, episode, displayTitle, null
                );
            } else {
                currentSeriesFlixUrl = "";
                resolveAndPlay(seriesId, season, episode, displayTitle);
            }
        }
    }

    private Button makeButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTypeface(null, android.graphics.Typeface.BOLD);
        b.setTextColor(Color.WHITE);
        b.setFocusable(true);
        b.setBackgroundTintList(null);

        final Runnable applyButtonVisual = () -> {
            boolean focused = b.hasFocus();
            android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(10));
            if (focused) {
                bg.setColor(Color.rgb(18, 44, 56));
                bg.setStroke(dp(2), Color.rgb(229, 9, 20));
                b.setTextColor(Color.WHITE);
            } else {
                bg.setColor(Color.rgb(229, 9, 20));
                bg.setStroke(dp(1), Color.rgb(128, 238, 255));
                b.setTextColor(Color.WHITE);
            }
            b.setBackground(bg);
            b.setElevation(focused ? dp(8) : dp(2));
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

    private void applyVodCardFocusVisual(View cardView, ImageView posterView, boolean focused) {
        if (cardView == null || posterView == null) return;

        android.graphics.drawable.GradientDrawable cardBg =
            new android.graphics.drawable.GradientDrawable();
        cardBg.setCornerRadius(dp(10));
        if (focused) {
            cardBg.setColor(Color.rgb(20, 42, 52));
            cardBg.setStroke(dp(2), Color.rgb(229, 9, 20));
        } else {
            cardBg.setColor(Color.TRANSPARENT);
        }
        cardView.setBackground(cardBg);

        android.graphics.drawable.GradientDrawable posterBorder =
            new android.graphics.drawable.GradientDrawable();
        posterBorder.setColor(Color.TRANSPARENT);
        posterBorder.setCornerRadius(dp(8));
        if (focused) {
            posterBorder.setStroke(dp(3), Color.rgb(229, 9, 20));
        }
        posterView.setForeground(posterBorder);

        Object tag = cardView.getTag();
        if (tag instanceof VodRowHolder && ((VodRowHolder) tag).title != null) {
            ((VodRowHolder) tag).title.setTextColor(
                focused ? Color.rgb(229, 9, 20) : Color.WHITE
            );
        }

        cardView.setScaleX(focused ? 1.06f : 1.0f);
        cardView.setScaleY(focused ? 1.06f : 1.0f);
        cardView.setElevation(focused ? dp(10) : 0);
    }

    private void refreshVodGridFocusVisuals() {
        if (list == null) return;
        int first = list.getFirstVisiblePosition();
        int selected = list.getSelectedItemPosition();
        boolean gridFocused = list.hasFocus();
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (child == null) continue;
            Object tag = child.getTag();
            if (tag instanceof VodRowHolder) {
                boolean isFocused = gridFocused && ((first + i) == selected);
                applyVodCardFocusVisual(child, ((VodRowHolder) tag).poster, isFocused);
            }
        }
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

    private static final String[] VOD_CATEGORIES = {
        "Todos", "Acción", "Comedia", "Drama", "Terror", "Animación", "Sci-Fi", "Suspenso"
    };

    private String inferCategory(JSONObject item) {
        if (item == null) return "Otros";
        String raw = (item.optString("genre", "") + " " + item.optString("category", "") + " " + item.optString("name", "")).toLowerCase(java.util.Locale.ROOT);
        if (raw.contains("anim") || raw.contains("disney") || raw.contains("pixar") || raw.contains("anime")) return "Animación";
        if (raw.contains("terror") || raw.contains("horror") || raw.contains("scream") || raw.contains("conjuro")) return "Terror";
        if (raw.contains("sci-fi") || raw.contains("ciencia fic") || raw.contains("star wars") || raw.contains("alien") || raw.contains("galaxia")) return "Sci-Fi";
        if (raw.contains("comedia") || raw.contains("comedy") || raw.contains("risa")) return "Comedia";
        if (raw.contains("suspenso") || raw.contains("thriller") || raw.contains("misterio")) return "Suspenso";
        if (raw.contains("drama") || raw.contains("romance") || raw.contains("historia")) return "Drama";
        if (raw.contains("accion") || raw.contains("acción") || raw.contains("action") || raw.contains("guerra") || raw.contains("aventura")) return "Acción";
        return "Otros";
    }

    private boolean matchesCategory(JSONObject item) {
        if ("Todos".equals(selectedCategory)) return true;
        return selectedCategory.equalsIgnoreCase(inferCategory(item));
    }

    private void rebuildFilteredGrid() {
        if (adapter == null || list == null) return;
        java.util.List<JSONObject> pool = "series".equals(kind) ? masterSeriesMetas : masterMovieMetas;
        metas = new JSONArray();
        adapter.clear();
        for (JSONObject item : pool) {
            if (item == null || !matchesCategory(item)) continue;
            metas.put(item);
            String name = item.optString("name", "Sin título");
            String year = item.has("year") ? " (" + item.optString("year") + ")" : "";
            String rating = item.optString("imdbRating", "");
            String line = name + year;
            if (!rating.isEmpty() && !"null".equals(rating)) line += "  ·  IMDb " + rating;
            if ("seriesflix".equals(item.optString("_provider", ""))) line += "  ·  SeriesFlix";
            if ("cinecalidad".equals(item.optString("_provider", ""))) line += "  ·  Cine Calidad";
            if ("poseidon".equals(item.optString("_provider", ""))) line += "  ·  PG Stream 1";
            adapter.add(line);
        }
        updateCategoryButtonStyles();
        if (!"Todos".equals(selectedCategory) && metas.length() < 6 && hasMore && !loading) {
            loadCatalog(false);
        }
    }

    private void updateCategoryButtonStyles() {
        for (Button btn : categoryButtons) {
            boolean active = selectedCategory.equals(String.valueOf(btn.getTag()));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(10));
            bg.setColor(active ? Color.rgb(229, 9, 20) : Color.rgb(20, 20, 20));
            bg.setStroke(dp(1), active ? Color.rgb(255, 110, 115) : Color.rgb(55, 55, 55));
            btn.setBackground(bg);
            btn.setTextColor(active ? Color.WHITE : Color.LTGRAY);
        }
    }

    private View buildCategoryBar() {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(8), dp(4), dp(8), dp(6));
        categoryButtons.clear();
        for (String cat : VOD_CATEGORIES) {
            Button b = new Button(this);
            b.setTag(cat);
            b.setText(cat);
            b.setAllCaps(false);
            b.setTextSize(12);
            b.setPadding(dp(12), dp(4), dp(12), dp(4));
            b.setMinHeight(0);
            b.setMinimumWidth(0);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            b.setOnClickListener(v -> {
                selectedCategory = cat;
                rebuildFilteredGrid();
            });
            categoryButtons.add(b);
            row.addView(b, lp);
        }
        hsv.addView(row);
        updateCategoryButtonStyles();
        return hsv;
    }

    private void maybeLoadNextPage(int lastVisiblePosition) {
        if (list == null || adapter == null || loading || !hasMore) return;

        int count = adapter.getCount();
        if (count <= 0) return;

        int threshold = Math.max(2, list.getNumColumns() * 2);
        if (lastVisiblePosition >= count - threshold) {
            android.util.Log.d("VOD_GRID", "maybeLoadNextPage kind=" + kind + " pos=" + lastVisiblePosition + "/" + count + " nextOffset=" + nextOffset + " hasMore=" + hasMore);
            loadCatalog(false);
        }
    }

    private void loadCatalog(boolean reset) {
        if (!reset && loading) {
            android.util.Log.d("VOD_GRID", "loadCatalog SKIP loading=true kind=" + kind + " nextOffset=" + nextOffset);
            return;
        }
        android.util.Log.d("VOD_GRID", "loadCatalog ENTER reset=" + reset + " kind=" + kind + " nextOffset=" + nextOffset + " gen=" + catalogGeneration);

        final int gen = reset ? ++catalogGeneration : catalogGeneration;

        if (reset) {
            nextOffset = 0;
            snapshot = "";
            metas = new JSONArray();
            adapter.clear();
            if ("series".equals(kind)) masterSeriesMetas.clear();
            else masterMovieMetas.clear();
        }

        loading = true;
        status.setText("Consultando catálogo...");
        final int offset = nextOffset;
        final String requestedKind = kind;
        final String requestedQuery = query;

        if (catalogExecutor == null || catalogExecutor.isShutdown() || catalogExecutor.isTerminated()) {
            catalogExecutor = Executors.newFixedThreadPool(2);
        }
        android.util.Log.d("VOD_GRID", "loadCatalog SUBMIT kind=" + requestedKind + " offset=" + offset + " reset=" + reset);
        catalogExecutor.execute(() -> {
            android.util.Log.d("VOD_GRID", "loadCatalog RUN kind=" + requestedKind + " page=" + (reset ? 1 : Math.max(1, offset)));
            try {
                if (policy.isEmpty()) {
                    policy = "local";
                }

                // EasyPlay desactivado en catálogo: paginación real para SeriesFlix y CineCalidad
                int startPage = reset ? 1 : Math.max(1, offset);
                int maxPages = reset ? 3 : ("series".equals(requestedKind) ? 3 : 1);
                int currentPage = startPage;
                int addedTotal = 0;
                boolean reachedEnd = false;
                JSONArray combined = new JSONArray();
                java.util.HashSet<String> known = new java.util.HashSet<>();
                if (!reset) {
                    for (int i = 0; i < metas.length(); i++) {
                        JSONObject existing = metas.optJSONObject(i);
                        if (existing == null) continue;
                        String key = sfNormalize(existing.optString("name", ""));
                        if (!key.isEmpty()) known.add(key);
                    }
                }

                String seriesFlixWarning = "";
                for (int step = 0; step < maxPages; step++) {
                    JSONArray batch;
                    try {
                        if ("series".equals(requestedKind)) {
                            batch = searchSeriesFlix(requestedQuery, currentPage);
                            android.util.Log.d("VOD_GRID", "seriesFlix page=" + currentPage + " len=" + (batch == null ? -1 : batch.length()));
                        } else {
                            batch = searchCineCalidad(requestedQuery, currentPage);
                        }
                    } catch (Exception provErr) {
                        String msg = provErr.getMessage() == null ? "" : provErr.getMessage();
                        boolean benign = msg.contains("404") || msg.contains("Failed to connect") || msg.contains("Nuupload");
                        JSONArray fb = searchPoseidonCatalog(requestedKind, requestedQuery, currentPage);
                        android.util.Log.d("VOD_GRID", "poseidon catch kind=" + requestedKind + " page=" + currentPage + " len=" + (fb == null ? -1 : fb.length()));
                        if (fb != null && fb.length() > 0) {
                            batch = fb;
                        } else {
                            if (step == 0 && !benign) {
                                seriesFlixWarning = ("series".equals(requestedKind)
                                    ? " · SeriesFlix no disponible: "
                                    : " · Cine Calidad no disponible: ") + msg;
                            }
                            reachedEnd = true;
                            break;
                        }
                    }

                    if (batch == null || batch.length() == 0) {
                        JSONArray fb = searchPoseidonCatalog(requestedKind, requestedQuery, currentPage);
                        android.util.Log.d("VOD_GRID", "poseidon empty kind=" + requestedKind + " page=" + currentPage + " len=" + (fb == null ? -1 : fb.length()));
                        if (fb != null && fb.length() > 0) {
                            batch = fb;
                        } else {
                            reachedEnd = true;
                            break;
                        }
                    }

                    int addedInPage = 0;
                    for (int i = 0; i < batch.length(); i++) {
                        JSONObject item = batch.optJSONObject(i);
                        if (item == null) continue;
                        String key = sfNormalize(item.optString("name", ""));
                        if (key.isEmpty() || known.contains(key)) continue;
                        known.add(key);
                        combined.put(item);
                        addedInPage++;
                        addedTotal++;
                    }
                    currentPage++;
                    if (addedInPage == 0) {
                        reachedEnd = true;
                        break;
                    }
                    if (reset && addedTotal >= 24) {
                        break;
                    }
                }

                final int responseNext = currentPage;
                final boolean responseMore = (!reachedEnd && addedTotal > 0) || ("series".equals(requestedKind) && seriesFlixWarning.isEmpty() && addedTotal >= 10);
                final int responseTotal = (reset ? 0 : metas.length()) + addedTotal;
                final String responseSnapshot = "";

                final JSONArray page = combined;
                final String finalSeriesFlixWarning = seriesFlixWarning;

                handler.post(() -> {
                    if (gen != catalogGeneration) {
                        return;
                    }
                    if (isFinishing()) {
                        loading = false;
                        return;
                    }

                    for (int i = 0; i < page.length(); i++) {
                        JSONObject item = page.optJSONObject(i);
                        if (item == null) continue;

                        java.util.List<JSONObject> pool = "series".equals(requestedKind) ? masterSeriesMetas : masterMovieMetas;
                        pool.add(item);
                        if (!matchesCategory(item)) continue;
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
                        if ("poseidon".equals(item.optString("_provider", ""))) {
                            line += "  ·  PG Stream 1";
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
                    if (gen != catalogGeneration) return;
                    loading = false;
                    android.util.Log.e("VOD_GRID", "loadCatalog ERR: " + e.getMessage(), e);
                    status.setText("Error al consultar el catálogo: " + e.getMessage());
                });
            }
        });
    }

    private JSONArray searchSeriesFlix(String searchQuery) throws Exception {
        return searchSeriesFlix(searchQuery, 1);
    }

    private JSONArray searchSeriesFlix(String searchQuery, int page) throws Exception {
        final String base = "https://seriesflixhd.homes/";
        final String userAgent =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/124.0.0.0 Safari/537.36";

        String q = searchQuery == null ? "" : searchQuery.trim();
        int p = Math.max(1, page);
        String searchUrl;
        if (q.isEmpty()) {
            searchUrl = p <= 1 ? base : (base + "page/" + p + "/");
        } else {
            String encQ = URLEncoder.encode(q, "UTF-8");
            searchUrl = p <= 1
                ? (base + "?s=" + encQ)
                : (base + "page/" + p + "/?s=" + encQ);
        }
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

    private JSONArray searchPoseidon(String searchQuery) throws Exception {
        return searchPoseidon(searchQuery, 1);
    }

    private JSONArray searchPoseidon(String searchQuery, int page) throws Exception {
        String q = searchQuery == null ? "" : searchQuery.trim();
        int p = Math.max(1, page);
        String address = q.isEmpty()
            ? ("https://poseidonhd2.co/peliculas/page/" + p + "/")
            : ("https://poseidonhd2.co/?s=" + java.net.URLEncoder.encode(q, "UTF-8") + "&paged=" + p);
        JSONArray results = new JSONArray();
        try {
            String html = cineGetText(address);
            if (html == null || html.isEmpty()) return results;
            java.util.regex.Matcher articles = java.util.regex.Pattern.compile(
                "<article\\b[^>]*>(.*?)</article>",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.DOTALL
            ).matcher(html);
            while (articles.find()) {
                String article = articles.group(1);
                String href = sfGroup(article, "<a\\b[^>]*href=[\\\"']([^\\\"']+)[\\\"']", 1);
                if (href == null || href.trim().isEmpty()) continue;
                String title = sfGroup(article, "<img\\b[^>]*alt=[\\\"']([^\\\"']+)[\\\"']", 1);
                if (title == null || title.trim().isEmpty()) {
                    title = sfGroup(article, "<h[1-4]\\b[^>]*>(.*?)</h[1-4]>", 1);
                }
                if (title == null || title.trim().isEmpty()) continue;
                title = sfCleanText(title);
                String poster = sfGroup(article, "<img\\b[^>]*data-src=[\\\"']([^\\\"']+)[\\\"']", 1);
                if (poster == null) {
                    poster = sfGroup(article, "<img\\b[^>]*src=[\\\"']([^\\\"']+)[\\\"']", 1);
                }
                String movieUrl = href.startsWith("http")
                    ? href
                    : new java.net.URL(new java.net.URL("https://poseidonhd2.co/"), href).toString();
                JSONObject item = new JSONObject();
                item.put("id", movieUrl);
                item.put("name", title);
                item.put("poster", poster == null ? "" : poster);
                item.put("_provider", "poseidon");
                results.put(item);
            }
        } catch (Exception e) {
            android.util.Log.w("CineStream", "searchPoseidon error: " + e.getMessage());
        }
        return results;
    }

    private JSONArray searchCineCalidad(String searchQuery) throws Exception {
        return searchCineCalidad(searchQuery, 1);
    }

    private JSONArray searchCineCalidad(String searchQuery, int page) throws Exception {
        String q = searchQuery == null ? "" : searchQuery.trim();
        int p = Math.max(1, page);
        String address = q.isEmpty()
            ? ("https://www.cinecalidad.ec/page/" + p + "/")
            : ("https://www.cinecalidad.ec/page/" + p + "?s=" + URLEncoder.encode(q, "UTF-8"));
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

    private String buildPoseidonPageUrl(String providerKind, String titleId, int season, int episode) {
        if (titleId == null || titleId.isEmpty()) return "";
        String clean = titleId.trim();
        if (clean.startsWith("http")) return clean;
        if (clean.startsWith("poseidon:")) clean = clean.substring("poseidon:".length());
        String base = "https://www.poseidonhd2.co";
        if (season > 0 && episode > 0) {
            return base + "/serie/" + clean + "/temporada/" + season + "/episodio/" + episode;
        }
        if ("series".equals(providerKind)) {
            return base + "/serie/" + clean;
        }
        return base + "/pelicula/" + clean;
    }

    private JSONArray searchPoseidonCatalog(String kind, String searchQuery, int page) {
        JSONArray results = new JSONArray();
        try {
            int p = Math.max(1, page);
            String q = searchQuery == null ? "" : searchQuery.trim();
            String base = "https://www.poseidonhd2.co";
            String urlStr;
            if (!q.isEmpty()) {
                urlStr = base + "/search?q=" + URLEncoder.encode(q, "UTF-8");
            } else if ("series".equals(kind)) {
                urlStr = p <= 1 ? (base + "/series") : (base + "/series/page/" + p);
            } else {
                urlStr = p <= 1 ? (base + "/peliculas") : (base + "/peliculas/page/" + p);
            }
            String html = sfGetText(urlStr, base + "/", "Mozilla/5.0");
            if (html == null || html.isEmpty()) return results;
            String needle = "series".equals(kind) ? "/serie/" : "/pelicula/";
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "<a\\b[^>]*href=[\"']([^\"']*" + java.util.regex.Pattern.quote(needle) + "[^\"']*)[\"'][^>]*>(.*?)</a>",
                java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.DOTALL
            ).matcher(html);
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            while (m.find() && results.length() < 30) {
                String href = m.group(1);
                String inner = m.group(2);
                int pos = href.indexOf(needle);
                if (pos < 0) continue;
                String id = href.substring(pos + needle.length()).replaceAll("[/?#].*$", "");
                if (id.isEmpty() || !seen.add(id)) continue;
                String title = sfGroup(inner, "alt=[\"']([^\"']+)[\"']", 1);
                if (title == null || title.trim().isEmpty()) {
                    title = sfGroup(inner, "<h[1-4]\\b[^>]*>(.*?)</h[1-4]>", 1);
                }
                if (title == null || title.trim().isEmpty()) title = id.replace('-', ' ');
                title = sfCleanText(title);
                String poster = sfGroup(inner, "(?:data-lazy-src|data-src|src)=[\"']([^\"']+)[\"']", 1);
                if (poster != null) {
                    poster = poster.trim().replace("&amp;", "&");
                    if (poster.startsWith("//")) {
                        poster = "https:" + poster;
                    } else if (poster.startsWith("http://")) {
                        poster = "https://" + poster.substring(7);
                    } else if (!poster.startsWith("https://")) {
                        poster = base + (poster.startsWith("/") ? "" : "/") + poster;
                    }
                }
                JSONObject item = new JSONObject();
                item.put("id", id);
                item.put("name", title);
                item.put("poster", poster == null ? "" : poster);
                item.put("type", "series".equals(kind) ? "series" : "movie");
                item.put("_provider", "poseidon");
                item.put("_poseidon_url", base + needle + id);
                results.put(item);
            }
        } catch (Exception ignored) {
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
                        seriesUrl, "https://seriesflixhd.homes/", userAgent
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

        String itemProvider = item != null ? item.optString("_provider", "") : "";
        if ("poseidon".equals(itemProvider)) {
            executor.execute(() -> {
                try {
                    JSONObject detail = new JSONObject();
                    String pgTitle = item.optString("name", id);
                    detail.put("name", pgTitle);
                    detail.put("title", pgTitle);
                    detail.put("poster", item.optString("poster", ""));
                    detail.put("description", "Contenido desde PG Stream 1 (Poseidon).");
                    detail.put("url", item.optString("_poseidon_url", buildPoseidonPageUrl(requestedKind, id, 0, 0)));
                    handler.post(() -> {
                        if (isFinishing()) return;
                        try {
                            renderDetail(item, detail, requestedKind, id);
                        } catch (Exception e) {
                            status.setText("Error al mostrar ficha: " + e.getMessage());
                        }
                    });
                } catch (Exception e) {
                    handler.post(() ->
                        status.setText("No se pudo cargar la ficha PG Stream 1: " + e.getMessage())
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
        String yr = detail.optString("year", item.optString("year", "")).trim();
        if (yr.isEmpty()) yr = detail.optString("releaseInfo", item.optString("releaseInfo", "")).trim();
        java.util.regex.Matcher yrm = java.util.regex.Pattern.compile("\\b(19|20)\\d{2}\\b").matcher(yr);
        currentYear = yrm.find() ? yrm.group() : "";
        currentSeriesFlixUrl = item.optString("_sf_url", "");
        currentSeriesFlixLanguage = null;
        episodesContainer = null;
        episodesStatus = null;
        seasonSpinner = null;
        episodesBySeason.clear();

        boolean isTv = getPackageManager().hasSystemFeature(
            android.content.pm.PackageManager.FEATURE_LEANBACK
        );

        LinearLayout navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams navBarParams =
            new LinearLayout.LayoutParams(-1, -2);
        navBarParams.bottomMargin = dp(12);

        TextView back = new TextView(this);
        back.setText("← Volver");
        back.setTextSize(13);
        back.setTypeface(null, android.graphics.Typeface.BOLD);
        back.setPadding(dp(12), dp(7), dp(14), dp(7));
        back.setFocusable(true);
        back.setClickable(true);
        final Runnable applyBackStyle = () -> {
            boolean focused = back.hasFocus();
            android.graphics.drawable.GradientDrawable backBg =
                new android.graphics.drawable.GradientDrawable();
            backBg.setCornerRadius(dp(8));
            backBg.setColor(focused ? Color.rgb(65, 10, 14) : Color.rgb(20, 20, 20));
            backBg.setStroke(
                dp(focused ? 2 : 1),
                focused ? Color.rgb(229, 9, 20) : Color.rgb(55, 68, 80)
            );
            back.setBackground(backBg);
            back.setTextColor(focused ? Color.rgb(229, 9, 20) : Color.WHITE);
        };
        applyBackStyle.run();
        back.setOnFocusChangeListener((v, hasFocus) -> applyBackStyle.run());
        back.setOnClickListener(v -> showCatalog());
        navBar.addView(back, new LinearLayout.LayoutParams(-2, -2));
        page.addView(navBar, navBarParams);

        LinearLayout heroCard = new LinearLayout(this);
        heroCard.setOrientation(LinearLayout.HORIZONTAL);
        heroCard.setGravity(Gravity.TOP);
        heroCard.setPadding(dp(12), dp(12), dp(12), dp(12));
        android.graphics.drawable.GradientDrawable heroBg =
            new android.graphics.drawable.GradientDrawable();
        heroBg.setColor(Color.rgb(18, 24, 32));
        heroBg.setCornerRadius(dp(12));
        heroBg.setStroke(dp(1), Color.rgb(36, 48, 60));
        heroCard.setBackground(heroBg);

        ImageView poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.FIT_CENTER);
        android.graphics.drawable.GradientDrawable posterShape =
            new android.graphics.drawable.GradientDrawable();
        posterShape.setColor(Color.rgb(26, 33, 42));
        posterShape.setCornerRadius(dp(8));
        poster.setBackground(posterShape);
        poster.setClipToOutline(true);

        int posterW = isTv ? dp(130) : dp(108);
        int posterH = isTv ? dp(195) : dp(162);
        LinearLayout.LayoutParams posterParams =
            new LinearLayout.LayoutParams(posterW, posterH);
        posterParams.rightMargin = dp(14);
        heroCard.addView(poster, posterParams);

        String posterUrl = detail.optString(
            "poster", item.optString("poster", "")
        );

        if (posterUrl.startsWith("https://")) {
            Picasso.get()
                .load(posterUrl)
                .placeholder(android.R.drawable.ic_menu_gallery)
                .error(android.R.drawable.ic_menu_gallery)
                .fit()
                .centerInside()
                .into(poster);
        } else {
            poster.setImageResource(android.R.drawable.ic_menu_gallery);
        }

        LinearLayout heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);

        TextView name = new TextView(this);
        name.setText(title);
        name.setTextColor(Color.WHITE);
        name.setTextSize(isTv ? 22 : 19);
        name.setTypeface(null, 1);
        name.setPadding(0, 0, 0, dp(6));
        heroInfo.addView(name);

        StringBuilder metadata = new StringBuilder();
        if (!year.isEmpty()) metadata.append(year);

        if (!rating.isEmpty() && !"null".equals(rating)) {
            if (metadata.length() > 0) metadata.append("  ·  ");
            metadata.append("IMDb ").append(rating);
        }

        TextView info = new TextView(this);
        String sourceLabel = "cinecalidad".equals(currentProvider)
            ? "PELÍCULA · CINE CALIDAD"
            : "seriesflix".equals(currentProvider)
                ? "SERIE · SERIESFLIX" : "easyplay".equals(currentProvider)
                    ? ("series".equals(requestedKind) ? "SERIE" : "PELÍCULA")
                    : "";
        if (metadata.length() > 0) sourceLabel += "  ·  " + metadata;
        info.setText(sourceLabel);
        info.setTextColor(Color.rgb(229, 9, 20));
        info.setTextSize(13);
        info.setTypeface(null, 1);
        heroInfo.addView(info);

        if (!genres.isEmpty()) {
            TextView genreView = new TextView(this);
            genreView.setText(genres);
            genreView.setTextColor(Color.LTGRAY);
            genreView.setTextSize(12);
            genreView.setPadding(0, dp(6), 0, 0);
            heroInfo.addView(genreView);
        }

        if ("movie".equals(requestedKind)) {
            Button playback = makeButton("▶ REPRODUCIR PELÍCULA");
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
                    showIntroOverlay();
                    startBgCineResolver(
                        cinePlayUrl,
                        title,
                        currentPosterUrl,
                        id
                    );
                });
            } else {
                playback.setOnClickListener(v ->
                    resolveAndPlay(id, 0, 0, title)
                );
            }
            LinearLayout.LayoutParams playbackParams =
                new LinearLayout.LayoutParams(-2, dp(42));
            playbackParams.topMargin = dp(12);
            playback.setPadding(dp(16), 0, dp(16), 0);
            heroInfo.addView(playback, playbackParams);
            playback.requestFocus();
        }

        heroCard.addView(heroInfo, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(heroCard);

        TextView synopsisTitle = new TextView(this);
        synopsisTitle.setText("SINOPSIS");
        synopsisTitle.setTextColor(Color.rgb(229, 9, 20));
        synopsisTitle.setTextSize(13);
        synopsisTitle.setTypeface(null, 1);
        synopsisTitle.setPadding(0, dp(14), 0, dp(5));
        page.addView(synopsisTitle);

        TextView synopsis = new TextView(this);
        synopsis.setText(description.isEmpty()
            ? "No hay sinopsis disponible."
            : description);
        synopsis.setTextColor(Color.rgb(220, 226, 232));
        synopsis.setTextSize(14);
        synopsis.setLineSpacing(dp(3), 1f);
        page.addView(synopsis);

        if ("series".equals(requestedKind)) {
            LinearLayout seasonHeader = new LinearLayout(this);
            seasonHeader.setOrientation(LinearLayout.HORIZONTAL);
            seasonHeader.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams seasonHeaderParams =
                new LinearLayout.LayoutParams(-1, -2);
            seasonHeaderParams.topMargin = dp(16);
            seasonHeaderParams.bottomMargin = dp(6);

            TextView seasonsTitle = new TextView(this);
            seasonsTitle.setText("TEMPORADAS");
            seasonsTitle.setTextColor(Color.rgb(229, 9, 20));
            seasonsTitle.setTextSize(14);
            seasonsTitle.setTypeface(null, 1);
            seasonsTitle.setPadding(0, 0, dp(12), 0);
            seasonHeader.addView(seasonsTitle);

            seasonSpinner = new Spinner(this, Spinner.MODE_DIALOG); seasonSpinner.setFocusable(true);
            android.graphics.drawable.GradientDrawable pbg = new android.graphics.drawable.GradientDrawable(); pbg.setColor(Color.rgb(16, 22, 30)); pbg.setCornerRadius(dp(12)); pbg.setStroke(dp(2), Color.rgb(229, 9, 20)); seasonSpinner.setPopupBackgroundDrawable(pbg);
            final Runnable stSp = () -> { boolean f = seasonSpinner != null && seasonSpinner.hasFocus(); android.graphics.drawable.GradientDrawable sb = new android.graphics.drawable.GradientDrawable(); sb.setColor(f ? Color.rgb(20, 48, 60) : Color.rgb(24, 34, 44)); sb.setCornerRadius(dp(10)); sb.setStroke(dp(f ? 2 : 1), f ? Color.rgb(229, 9, 20) : Color.rgb(0, 172, 193)); if (seasonSpinner != null) { seasonSpinner.setBackground(sb); seasonSpinner.setElevation(f ? dp(8) : dp(2)); } };
            stSp.run(); seasonSpinner.setPadding(dp(12), 0, dp(12), 0);
            seasonSpinner.setOnFocusChangeListener((v, f) -> { stSp.run(); v.animate().scaleX(f ? 1.04f : 1f).scaleY(f ? 1.04f : 1f).setDuration(120).start(); });
            seasonSpinner.setOnTouchListener((v, ev) -> { if (ev.getAction() == 0) v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(75).start(); else if (ev.getAction() == 1 || ev.getAction() == 3) { float s = v.hasFocus() ? 1.04f : 1f; v.animate().scaleX(s).scaleY(s).setDuration(90).start(); } return false; });
            seasonHeader.addView(seasonSpinner, new LinearLayout.LayoutParams(isTv ? dp(250) : 0, dp(42), isTv ? 0 : 1));

            page.addView(seasonHeader, seasonHeaderParams);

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

        try {
            java.util.List<JSONObject> pool = "series".equals(requestedKind)
                ? masterSeriesMetas : masterMovieMetas;
            java.util.List<JSONObject> picks = new java.util.ArrayList<>();
            if (pool != null) {
                for (JSONObject cand : pool) {
                    if (cand == null) continue;
                    String cid = cand.optString("id", "");
                    if (!cid.isEmpty() && cid.equals(id)) continue;
                    picks.add(cand);
                    if (picks.size() >= 6) break;
                }
            }
            if (picks.isEmpty() && metas != null) {
                for (int i = 0; i < metas.length() && picks.size() < 6; i++) {
                    JSONObject cand = metas.optJSONObject(i);
                    if (cand == null) continue;
                    String cid = cand.optString("id", "");
                    if (!cid.isEmpty() && cid.equals(id)) continue;
                    picks.add(cand);
                }
            }
            if (!picks.isEmpty()) {
                TextView simTitle = new TextView(this);
                simTitle.setText("QUIZÁS TE INTERESE");
                simTitle.setTextColor(Color.rgb(229, 9, 20));
                simTitle.setTextSize(13);
                simTitle.setTypeface(null, 1);
                simTitle.setPadding(0, dp(18), 0, dp(8));
                page.addView(simTitle);

                HorizontalScrollView simScroll = new HorizontalScrollView(this);
                simScroll.setHorizontalScrollBarEnabled(false);
                simScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
                LinearLayout simRow = new LinearLayout(this);
                simRow.setOrientation(LinearLayout.HORIZONTAL);
                simRow.setPadding(0, 0, dp(8), 0);

                for (JSONObject cand : picks) {
                    LinearLayout card = new LinearLayout(this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setPadding(0, 0, dp(10), 0);
                    card.setFocusable(true);
                    card.setFocusableInTouchMode(true);

                    ImageView thumb = new ImageView(this);
                    thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    android.graphics.drawable.GradientDrawable bg =
                        new android.graphics.drawable.GradientDrawable();
                    bg.setColor(Color.rgb(24, 28, 36));
                    bg.setCornerRadius(dp(8));
                    bg.setStroke(dp(1), Color.rgb(55, 62, 76));
                    thumb.setBackground(bg);
                    thumb.setClipToOutline(true);

                    LinearLayout.LayoutParams thumbParams =
                        new LinearLayout.LayoutParams(dp(96), dp(142));
                    card.addView(thumb, thumbParams);

                    String pUrl = cand.optString("poster", "");
                    if (pUrl.startsWith("http://")) {
                        pUrl = "https://" + pUrl.substring(7);
                    }
                    if (pUrl.startsWith("https://")) {
                        try {
                            Picasso.get()
                                .load(pUrl)
                                .placeholder(android.R.drawable.ic_menu_gallery)
                                .error(android.R.drawable.ic_menu_gallery)
                                .resize(dp(96), dp(142))
                                .centerCrop()
                                .into(thumb);
                        } catch (Exception ignoredPicasso) {
                            thumb.setImageResource(android.R.drawable.ic_menu_gallery);
                        }
                    } else {
                        thumb.setImageResource(android.R.drawable.ic_menu_gallery);
                    }

                    TextView cap = new TextView(this);
                    cap.setText(cand.optString("name", cand.optString("title", "Título")));
                    cap.setTextColor(Color.rgb(220, 226, 232));
                    cap.setTextSize(11);
                    cap.setMaxLines(2);
                    cap.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    LinearLayout.LayoutParams capParams =
                        new LinearLayout.LayoutParams(dp(96), -2);
                    capParams.topMargin = dp(4);
                    card.addView(cap, capParams);

                    final JSONObject targetItem = cand;
                    card.setOnClickListener(v -> showDetails(targetItem));
                    simRow.addView(card);
                }
                simScroll.addView(simRow);
                page.addView(simScroll);
            }
        } catch (Exception ignored) {}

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
        if (callback == null) {
            showIntroOverlay();
        }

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
                    dismissIntroOverlay();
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
                    intent.putExtra("poster", currentPosterUrl);
                    intent.putExtra("content_id", seriesId);
                    intent.putExtra("content_provider", "seriesflix");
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
            showIntroOverlay();
        }

        executor.execute(() -> {
            Future<SubtitleResult> subtitleFuture = null;
            if (season > 0 && episode > 0) {
                subtitleFuture = subtitleExecutor.submit(
                    () -> fetchSubtitle(titleId, season, episode)
                );
            }

            if (season > 0 && episode > 0) {
                try {
                    String sfTitle = (seriesTitle != null && !seriesTitle.isEmpty())
                        ? seriesTitle
                        : currentTitle;
                    JSONObject sfResult = resolveSeriesFlix(sfTitle, season, episode);
                    String sfUrl = sfResult != null ? sfResult.optString("url", "") : "";
                    if (!sfUrl.isEmpty()) {
                        JSONObject sfHeaders = sfResult.optJSONObject("headers");
                        String sfHeadersJson = sfHeaders == null ? "{}" : sfHeaders.toString();
                        String sfMime = sfResult.optString("mime_type", "application/x-mpegURL");

                        SubtitleResult sfSub = null;
                        if (subtitleFuture != null) {
                            try {
                                sfSub = subtitleFuture.get(2500, TimeUnit.MILLISECONDS);
                            } catch (Exception ignored) {
                                subtitleFuture.cancel(true);
                            }
                        }

                        final String fUrl = sfUrl;
                        final String fMime = sfMime;
                        final String fHeaders = sfHeadersJson;
                        final String fSubUri = sfSub == null ? null : sfSub.uri;
                        final String fSubLang = sfSub == null ? null : sfSub.language;

                        handler.post(() -> {
                            resolvingPlayback = false;
                            if (callback != null) {
                                callback.onEpisodeResolved(
                                    fUrl, fMime, fHeaders, fSubUri, fSubLang, displayTitle, null
                                );
                                return;
                            }
                            if (!VodPlayerActivity.deliverPendingMedia(
                                fUrl, fMime, fHeaders, fSubUri, fSubLang,
                                displayTitle, currentPosterUrl, titleId, "seriesflix"
                            )) {
                                if (isFinishing() || isDestroyed()) return;
                                Intent intent = new Intent(this, VodPlayerActivity.class);
                                intent.putExtra("url", fUrl);
                                intent.putExtra("headers", fHeaders);
                                intent.putExtra("mime_type", fMime);
                                if (fSubUri != null) {
                                    intent.putExtra("subtitle_uri", fSubUri);
                                    intent.putExtra("subtitle_language", fSubLang);
                                }
                                intent.putExtra("title", displayTitle);
                                intent.putExtra("poster", currentPosterUrl);
                                intent.putExtra("content_id", titleId);
                                intent.putExtra("content_provider", "seriesflix");
                                attachEpisodeQueueToIntent(
                                    intent, "easyplay", titleId, seriesTitle, "", null, season, episode
                                );
                                startActivity(intent);
                            }
                        });
                        return;
                    }
                } catch (Exception sfEx) {
                    android.util.Log.w(
                        "StreamHubProvider",
                        "SeriesFlix prioritario falló, probando EasyPlay: " + sfEx.getMessage()
                    );
                }
            }

            // EasyPlay desactivado en reproducción: películas directo a CineCalidad; series solo SeriesFlix
            boolean disableEasyPlay = true;
            if (disableEasyPlay) if (season <= 0 && episode <= 0) {
                final String baseQuery = displayTitle == null ? "" : displayTitle.trim();
                final String fQuery = baseQuery;
                final String fDisplayTitle = displayTitle;
                final String fPosterUrl = currentPosterUrl;
                final String fTitleId = titleId;
                final String fResolvedUrl;
                if ("poseidon".equals(currentProvider)) {
                    String cachedUrl = (currentSeriesFlixUrl != null && currentSeriesFlixUrl.startsWith("http"))
                        ? currentSeriesFlixUrl : "";
                    if (cachedUrl.isEmpty() && episodesBySeason != null) {
                        // Mantener fallback canónico si no hay URL cacheada
                    }
                    fResolvedUrl = !cachedUrl.isEmpty()
                        ? cachedUrl
                        : (currentSeriesFlixUrl != null && currentSeriesFlixUrl.contains("poseidonhd2.co")
                            ? currentSeriesFlixUrl
                            : buildPoseidonPageUrl("movie", fTitleId, season, episode));
                } else {
                    fResolvedUrl = fQuery.isEmpty() ? "" : resolveCineCalidadUrlBg(fQuery);
                }
                String candidateUrl = fResolvedUrl;
                if ("poseidon".equals(currentProvider)
                        && candidateUrl != null
                        && (candidateUrl.contains("player.poseidonhd2.co/player.php")
                            || candidateUrl.contains("poseidonhd2.co/pelicula/"))
                        && fQuery != null && !fQuery.isEmpty()) {
                    String fallbackCine = resolveCineCalidadUrlBg(fQuery);
                    if (fallbackCine != null && !fallbackCine.isEmpty()) {
                        candidateUrl = fallbackCine;
                    }
                }
                final String fCinePlayUrl = candidateUrl;
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    resolvingPlayback = false;
                    if (fCinePlayUrl != null && !fCinePlayUrl.isEmpty()) {
                        android.util.Log.i("StreamHubProvider", "POSEIDON/BG URL: " + fCinePlayUrl);
                        startBgCineResolver(fCinePlayUrl, fDisplayTitle, fPosterUrl, fTitleId);
                    } else {
                        dismissIntroOverlay();
                        status.setText("Película no disponible.");
                        String errMsg = "poseidon".equals(currentProvider)
                            ? "No disponible en PG Stream 1."
                            : "No disponible en CineCalidad.";
                        Toast.makeText(this, errMsg, Toast.LENGTH_LONG).show();
                    }
                });
                return;
            } else {
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    resolvingPlayback = false;
                    dismissIntroOverlay();
                    status.setText("Episodio no disponible.");
                    Toast.makeText(this, "No disponible en SeriesFlix.", Toast.LENGTH_LONG).show();
                });
                return;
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
                // request.put("preferred_provider", "moviebox");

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

                if (("language_episode_unavailable".equals(errorCode) || code == 503 || "provider_busy".equals(errorCode))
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
                    intent.putExtra("poster", currentPosterUrl);
                    intent.putExtra("content_id", titleId);
                    intent.putExtra("content_provider", "easyplay");
                    if (!VodPlayerActivity.deliverPendingMedia(
                        selectedUrl,
                        selectedMime,
                        headersJson,
                        selectedSubtitle != null ? selectedSubtitle.uri : null,
                        selectedSubtitle != null ? selectedSubtitle.language : null,
                        displayTitle,
                        currentPosterUrl,
                        titleId,
                        "easyplay"
                    )) {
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
                        final String fSelectedUrl = selectedUrl;
                        final String fHeadersJson = headersJson;
                        final String fQuery = displayTitle == null ? "" : displayTitle.trim();
                        final java.util.concurrent.Future<String> cineFuture =
                            fQuery.isEmpty()
                                ? null
                                : subtitleExecutor.submit(() -> resolveCineCalidadUrlBg(fQuery));
                        executor.execute(() -> {
                            long durMs = probeStreamDurationMs(fSelectedUrl, fHeadersJson);
                            android.util.Log.i("StreamHubProvider", "Duración previa en segundo plano: " + durMs + " ms");
                            if (durMs > 0 && durMs < 90_000L && cineFuture != null) {
                                String cinePlayUrl = "";
                                try {
                                    cinePlayUrl = cineFuture.get(3, java.util.concurrent.TimeUnit.SECONDS);
                                } catch (Exception ignored) {}
                                final String fCinePlayUrl = cinePlayUrl;
                                final String fDisplayTitle = displayTitle;
                                final String fPosterUrl = currentPosterUrl;
                                final String fTitleId = titleId;
                                handler.post(() -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    resolvingPlayback = false;
                                    if (fCinePlayUrl != null && !fCinePlayUrl.isEmpty()) {
                                        startBgCineResolver(
                                            fCinePlayUrl,
                                            fDisplayTitle,
                                            fPosterUrl,
                                            fTitleId
                                        );
                                    } else {
                                        dismissIntroOverlay();
                                        status.setText("Película no disponible.");
                                        Toast.makeText(this, "No disponible en servidor alternativo.", Toast.LENGTH_LONG).show();
                                    }
                                });
                            } else {
                                if (cineFuture != null) cineFuture.cancel(true);
                                handler.post(() -> {
                                    if (isFinishing() || isDestroyed()) return;
                                    startActivityForResult(intent, REQ_VOD_PLAYER);
                                });
                            }
                        });
                    }
                });

            } catch (Exception e) {
                if (subtitleFuture != null) subtitleFuture.cancel(true);

                VodPlayerActivity.deliverPendingError(e.getMessage());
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

        String searchUrl = "https://seriesflixhd.homes/?s="
            + URLEncoder.encode(seriesTitle, "UTF-8");

        String searchHtml = sfGetText(searchUrl, "https://seriesflixhd.homes/", userAgent);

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
            seriesUrl, "https://seriesflixhd.homes/", userAgent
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
        String nuploadHtml = "";
        String session = null;
        java.util.List<Long> nums = null;
        long offset = 0L;
        StringBuilder diag = new StringBuilder();

        for (int att = 1; att <= 8; att++) {
            if (att > 1) { try { Thread.sleep(400); } catch (Exception ignored) {} }
            nuploadHtml = sfGetText(nuploadUrl, episodeUrl, userAgent);
            diag = new StringBuilder("Intento " + att + "/8 | HTML: " + nuploadHtml.length());
            session = sfGroup(nuploadHtml, "var\\s+sesz\\s*=\\s*[\"']([^\"']+)[\"']", 1);
            if (session == null) continue;

            java.util.regex.Matcher arrM = java.util.regex.Pattern.compile(
                "var\\s+[A-Za-z0-9_$]+\\s*=\\s*\\[(.*?)\\]", java.util.regex.Pattern.DOTALL
            ).matcher(nuploadHtml);
            while (arrM.find()) {
                java.util.regex.Matcher itemM = java.util.regex.Pattern.compile("[\"']([^\"']+)[\"']").matcher(arrM.group(1));
                java.util.List<Long> cand = new java.util.ArrayList<>();
                boolean ok = true;
                while (itemM.find()) {
                    try {
                        byte[] dec = android.util.Base64.decode(itemM.group(1), android.util.Base64.DEFAULT);
                        String dig = new String(dec, StandardCharsets.UTF_8).replaceAll("\\D", "");
                        if (dig.isEmpty()) { ok = false; break; }
                        cand.add(Long.parseLong(dig));
                    } catch (Exception e) { ok = false; break; }
                }
                if (ok && cand.size() > 10
                        && (cand.get(1) - cand.get(0)) == 12L
                        && (cand.get(2) - cand.get(0)) == 12L
                        && (cand.get(3) - cand.get(0)) == 8L) {
                    nums = cand;
                    offset = cand.get(0) - 104L;
                    break;
                }
            }
            if (nums != null) break;
        }

        if (nums == null || session == null) {
            throw new Exception("Nuupload sin decodificador. " + diag);
        }

        StringBuilder decodedUrl = new StringBuilder();
        for (long v : nums) {
            long ch = v - offset;
            if (ch < 0 || ch > 65535) throw new Exception("Nuupload: URL reconstruida inválida.");
            decodedUrl.append((char) ch);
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
        connection.setUseCaches(false);
        connection.setRequestProperty("Cache-Control", "no-cache");
        connection.setRequestProperty("Pragma", "no-cache");
        connection.setRequestProperty("Accept-Language", "es-AR,es;q=0.9,en;q=0.8");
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
        refreshContinueWatchingSection();
        if (adapter != null) adapter.notifyDataSetChanged();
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
                    seriesUrl, "https://seriesflixhd.homes/", userAgent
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
                        String tr = sfGroup(row, "<img\\b[^>]*\\b(?:data-src|data-lazy-src|src)=[\"']([^\"']+)[\"']", 1); episode.put("thumbnail", (tr != null && !tr.trim().isEmpty() && !tr.startsWith("data:")) ? new URL(new URL(seasonUrl), tr.trim()).toString() : ""); episode.put("_sf_episode_url", new URL(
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

                    ArrayAdapter<String> seasonAdapter = new ArrayAdapter<String>(VodActivity.this, android.R.layout.simple_spinner_item, labels) {
                        @Override public View getView(int pos, View conv, android.view.ViewGroup par) { TextView tv = (TextView) super.getView(pos, conv, par); tv.setTextColor(Color.rgb(229, 9, 20)); tv.setTypeface(null, 1); tv.setTextSize(14); return tv; }
                        @Override public View getDropDownView(int pos, View conv, android.view.ViewGroup par) {
                            TextView tv = (TextView) super.getDropDownView(pos, conv, par);
                            boolean sel = seasonSpinner != null && seasonSpinner.getSelectedItemPosition() == pos;
                            android.graphics.drawable.GradientDrawable focusedBg = new android.graphics.drawable.GradientDrawable();
                            focusedBg.setColor(Color.rgb(229, 9, 20));
                            focusedBg.setCornerRadius(dp(6));
                            android.graphics.drawable.GradientDrawable normalBg = new android.graphics.drawable.GradientDrawable();
                            normalBg.setColor(sel ? Color.rgb(38, 16, 18) : Color.rgb(16, 22, 30));
                            android.graphics.drawable.StateListDrawable sld = new android.graphics.drawable.StateListDrawable();
                            sld.addState(new int[]{android.R.attr.state_focused}, focusedBg);
                            sld.addState(new int[]{android.R.attr.state_pressed}, focusedBg);
                            sld.addState(new int[]{android.R.attr.state_selected}, focusedBg);
                            sld.addState(new int[]{}, normalBg);
                            tv.setBackground(sld);
                            tv.setTextColor(Color.WHITE);
                            tv.setTypeface(null, sel ? 1 : 0);
                            tv.setTextSize(15);
                            tv.setPadding(dp(18), dp(14), dp(18), dp(14));
                            return tv;
                        }
                    };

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

                    ArrayAdapter<String> seasonAdapter = new ArrayAdapter<String>(VodActivity.this, android.R.layout.simple_spinner_item, seasons) {
                        @Override public View getView(int pos, View conv, android.view.ViewGroup par) { TextView tv = (TextView) super.getView(pos, conv, par); tv.setTextColor(Color.rgb(229, 9, 20)); tv.setTypeface(null, 1); tv.setTextSize(14); return tv; }
                        @Override public View getDropDownView(int pos, View conv, android.view.ViewGroup par) {
                            TextView tv = (TextView) super.getDropDownView(pos, conv, par);
                            boolean sel = seasonSpinner != null && seasonSpinner.getSelectedItemPosition() == pos;
                            android.graphics.drawable.GradientDrawable focusedBg = new android.graphics.drawable.GradientDrawable();
                            focusedBg.setColor(Color.rgb(229, 9, 20));
                            focusedBg.setCornerRadius(dp(6));
                            android.graphics.drawable.GradientDrawable normalBg = new android.graphics.drawable.GradientDrawable();
                            normalBg.setColor(sel ? Color.rgb(38, 16, 18) : Color.rgb(16, 22, 30));
                            android.graphics.drawable.StateListDrawable sld = new android.graphics.drawable.StateListDrawable();
                            sld.addState(new int[]{android.R.attr.state_focused}, focusedBg);
                            sld.addState(new int[]{android.R.attr.state_pressed}, focusedBg);
                            sld.addState(new int[]{android.R.attr.state_selected}, focusedBg);
                            sld.addState(new int[]{}, normalBg);
                            tv.setBackground(sld);
                            tv.setTextColor(Color.WHITE);
                            tv.setTypeface(null, sel ? 1 : 0);
                            tv.setTextSize(15);
                            tv.setPadding(dp(18), dp(14), dp(18), dp(14));
                            return tv;
                        }
                    };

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
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            card.setFocusable(true);
            card.setClickable(true);

            final Runnable applyEpisodeCardStyle = () -> {
                boolean focused = card.hasFocus();
                android.graphics.drawable.GradientDrawable cardBg =
                    new android.graphics.drawable.GradientDrawable();
                cardBg.setColor(focused
                    ? Color.rgb(65, 10, 14)
                    : Color.rgb(20, 27, 35));
                cardBg.setCornerRadius(dp(10));
                cardBg.setStroke(
                    dp(focused ? 2 : 1),
                    focused ? Color.rgb(229, 9, 20) : Color.rgb(42, 54, 66)
                );
                card.setBackground(cardBg);
                card.setElevation(focused ? dp(6) : 0);
            };
            applyEpisodeCardStyle.run();

            LinearLayout.LayoutParams cardParams =
                new LinearLayout.LayoutParams(-1, -2);
            cardParams.bottomMargin = dp(7);
            episodesContainer.addView(card, cardParams);

            ImageView epTh = new ImageView(this); epTh.setScaleType(ImageView.ScaleType.CENTER_CROP);
            android.graphics.drawable.GradientDrawable thBg = new android.graphics.drawable.GradientDrawable(); thBg.setColor(Color.rgb(28, 37, 46)); thBg.setCornerRadius(dp(7)); epTh.setBackground(thBg); epTh.setClipToOutline(true);
            LinearLayout.LayoutParams thP = new LinearLayout.LayoutParams(dp(106), dp(62)); thP.rightMargin = dp(11); card.addView(epTh, thP);
            String epImg = episode.optString("thumbnail", episode.optString("still", episode.optString("image", episode.optString("poster", "")))).trim();
            if (epImg.isEmpty() || !epImg.startsWith("http")) epImg = currentPosterUrl;
            if (epImg != null && epImg.startsWith("http")) Picasso.get().load(epImg).fit().centerCrop().into(epTh); else epTh.setImageResource(android.R.drawable.ic_menu_gallery);
            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);

            String number = episode.optString("episode", String.valueOf(i + 1));
            String rawTitle = episode.optString("title", "").trim();
            String fallbackTitle = "Episodio " + number;
            boolean hasCustomTitle = !rawTitle.isEmpty()
                && !rawTitle.equalsIgnoreCase(fallbackTitle)
                && !rawTitle.equalsIgnoreCase("Episode " + number);
            String headingText = hasCustomTitle
                ? "Episodio " + number + " · " + rawTitle
                : fallbackTitle;
            String episodeTitle = hasCustomTitle ? rawTitle : fallbackTitle;

            TextView heading = new TextView(this);
            heading.setText(headingText);
            heading.setTextColor(Color.WHITE);
            heading.setTextSize(14);
            heading.setTypeface(null, 1);
            textCol.addView(heading);

            String overview = episode.optString(
                "description", episode.optString("overview", "")
            ).trim();

            if (!overview.isEmpty()) {
                TextView description = new TextView(this);
                description.setText(overview);
                description.setTextColor(Color.LTGRAY);
                description.setTextSize(12);
                description.setMaxLines(2);
                description.setEllipsize(android.text.TextUtils.TruncateAt.END);
                description.setPadding(0, dp(4), 0, 0);
                textCol.addView(description);
            }

            final int selectedSeasonNumber = parseEpisodeNumber(season, 1);
            final int selectedEpisodeNumber =
                parseEpisodeNumber(number, i + 1);
            final String availabilityKey =
                currentTitleId + "|" + season + "|" + number;

            TextView state = new TextView(this);
            state.setTextSize(11);
            state.setPadding(0, dp(4), 0, 0);
            textCol.addView(state);

            LinearLayout.LayoutParams textColParams =
                new LinearLayout.LayoutParams(0, -2, 1);
            textColParams.rightMargin = dp(10);
            card.addView(textCol, textColParams);

            JSONObject epR = getProgRec("episode:" + currentProvider + ":" + currentTitleId + ":" + selectedSeasonNumber + ":" + selectedEpisodeNumber);
            int epP = getProgPct(epR);
            if (epP > 0) {
                TextView epL = new TextView(this); epL.setText((epR.optBoolean("watched", false) || epP >= 95) ? "✓ Visto" : "Visto " + epP + "%"); epL.setTextColor(Color.rgb(229, 9, 20)); epL.setTextSize(11); epL.setTypeface(null, 1); epL.setPadding(0, dp(4), 0, dp(2)); textCol.addView(epL);
                android.widget.ProgressBar epB = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); epB.setProgressDrawable(buildCyanBar()); epB.setMax(100); epB.setProgress(epP); textCol.addView(epB, new LinearLayout.LayoutParams(-1, dp(4)));
            }
            TextView playBadge = new TextView(this);
            playBadge.setText(epP > 0 && !(epR.optBoolean("watched", false) || epP >= 95) ? "▶ Continuar" : "▶ Reproducir");
            playBadge.setTextSize(12);
            playBadge.setTypeface(null, android.graphics.Typeface.BOLD);
            playBadge.setTextColor(Color.WHITE);
            playBadge.setPadding(dp(12), dp(7), dp(12), dp(7));
            android.graphics.drawable.GradientDrawable badgeBg =
                new android.graphics.drawable.GradientDrawable();
            badgeBg.setColor(Color.rgb(229, 9, 20));
            badgeBg.setCornerRadius(dp(8));
            playBadge.setBackground(badgeBg);
            card.addView(playBadge, new LinearLayout.LayoutParams(-2, -2));

            card.setOnFocusChangeListener((v, hasFocus) -> {
                applyEpisodeCardStyle.run();
                heading.setTextColor(hasFocus
                    ? Color.rgb(229, 9, 20)
                    : Color.WHITE);
            });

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

            final String selectedEpisodeTitle = episodeTitle;
            card.setOnClickListener(v -> {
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
                    // request.put("preferred_provider", "moviebox");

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
        if (bgCineWebView == null && !getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
        activeInstanceRef = new WeakReference<>(this);
        resolvingPlayback = false;
        if (detailScreen == null && root != null) {
            refreshContinueWatchingSection();
        }
    }

    @Override
    protected void onDestroy() {
        availabilityExecutor.shutdownNow();
        subtitleExecutor.shutdownNow();
        executor.shutdownNow();
        if (catalogExecutor != null) catalogExecutor.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VOD_PLAYER
                && resultCode == RESULT_FIRST_USER
                && data != null
                && "moviebox_notice".equals(data.getStringExtra("fallback_reason"))) {
            String rawTitle = data.getStringExtra("fallback_title");
            final String query = rawTitle == null ? "" : rawTitle.trim();
            if (query.isEmpty()) {
                status.setText("Película no disponible.");
                return;
            }
            status.setText("Cargando servidor alternativo...");
            executor.execute(() -> {
                try {
                    JSONArray cineResults = searchCineCalidad(query);
                    if (cineResults == null || cineResults.length() == 0) {
                        handler.post(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            status.setText("Película no disponible.");
                            Toast.makeText(this, "No disponible en servidor alternativo.", Toast.LENGTH_LONG).show();
                        });
                        return;
                    }
                    JSONObject first = cineResults.optJSONObject(0);
                    String cineUrl = first.optString("_cine_url", first.optString("id", ""));
                    String html = cineGetText(cineUrl);

                    java.util.regex.Matcher servers =
                        java.util.regex.Pattern.compile(
                            "(?is)<li[^>]*data-option\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</li>"
                        ).matcher(html);

                    String selectedServer = "";
                    String firstServer = "";
                    while (servers.find()) {
                        String serverUrl = servers.group(1).replace("&amp;", "&").trim();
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
                        throw new Exception("Sin servidores");
                    }
                    final String cinePlayUrl = cineResolveUrl(selectedServer);
                    handler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        runAfterIntro(() -> {
                            Intent cineIntent = new Intent(this, CineCalidadWebActivity.class);
                            cineIntent.putExtra("url", cinePlayUrl);
                            startActivity(cineIntent);
                        });
                    });
                } catch (Exception e) {
                    handler.post(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        status.setText("Película no disponible.");
                        Toast.makeText(this, "No disponible en servidor alternativo.", Toast.LENGTH_LONG).show();
                    });
                }
            });
        }
    }

    private void showIntroOverlay() {
        if (isFinishing() || isDestroyed()) return;
        dismissIntroOverlay();
        introFinished = false;
        pendingAfterIntro = null;
        if (!getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }

        int rawRes = R.raw.presentacionparapelistv;

        introDialog = new android.app.Dialog(
            this, android.R.style.Theme_Black_NoTitleBar_Fullscreen
        );
        introDialog.setCancelable(false);

        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        android.widget.VideoView vv = new android.widget.VideoView(this);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.Gravity.CENTER
        );
        root.addView(vv, lp);
        introDialog.setContentView(root);

        android.net.Uri uri = android.net.Uri.parse(
            "android.resource://" + getPackageName() + "/" + rawRes
        );
        vv.setVideoURI(uri);
        vv.setOnCompletionListener(mp -> finishIntro());
        vv.setOnPreparedListener(mp -> {
            if (introTimeoutRunnable != null) {
                handler.removeCallbacks(introTimeoutRunnable);
            }
            int dur = mp.getDuration();
            long safeMs = dur > 0 ? (dur + 500L) : 10000L;
            introTimeoutRunnable = this::finishIntro;
            handler.postDelayed(introTimeoutRunnable, safeMs);
        });
        vv.setOnErrorListener((mp, what, extra) -> {
            finishIntro();
            return true;
        });

        android.view.Window w = introDialog.getWindow();
        if (w != null) {
            w.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN |
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN |
                android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            );
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                android.view.WindowManager.LayoutParams wlp = w.getAttributes();
                wlp.layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                w.setAttributes(wlp);
            }
            w.getDecorView().setSystemUiVisibility(
                android.view.View.SYSTEM_UI_FLAG_FULLSCREEN |
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            );
        }

        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        introDialog.show();
        vv.start();

        if (introTimeoutRunnable != null) {
            handler.removeCallbacks(introTimeoutRunnable);
        }
        introTimeoutRunnable = this::finishIntro;
        handler.postDelayed(introTimeoutRunnable, 10000);
    }

    private void finishIntro() {
        if (introFinished) return;
        introFinished = true;
        if (introTimeoutRunnable != null) {
            handler.removeCallbacks(introTimeoutRunnable);
            introTimeoutRunnable = null;
        }
        if (pendingAfterIntro != null) {
            Runnable action = pendingAfterIntro;
            pendingAfterIntro = null;
            action.run();
            overridePendingTransition(0, 0);
            handler.postDelayed(this::dismissIntroOverlay, 400);
        } else {
            dismissIntroOverlay();
        }
    }

    private void runAfterIntro(Runnable action) {
        if (introDialog == null || !introDialog.isShowing() || introFinished) {
            action.run();
            overridePendingTransition(0, 0);
            dismissIntroOverlay();
        } else {
            pendingAfterIntro = action;
        }
    }

    private void dismissIntroOverlay() {
        if (introTimeoutRunnable != null) {
            handler.removeCallbacks(introTimeoutRunnable);
            introTimeoutRunnable = null;
        }
        if (!getPackageManager().hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
        if (introDialog != null) {
            try {
                if (introDialog.isShowing()) introDialog.dismiss();
            } catch (Exception ignored) {}
            introDialog = null;
        }
        introFinished = false;
        pendingAfterIntro = null;
    }

    private long probeStreamDurationMs(String url, String headersJson) {
        android.media.MediaMetadataRetriever mmr = new android.media.MediaMetadataRetriever();
        try {
            java.util.HashMap<String, String> headers = new java.util.HashMap<>();
            if (headersJson != null && !headersJson.isEmpty()) {
                JSONObject obj = new JSONObject(headersJson);
                java.util.Iterator<String> keys = obj.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    headers.put(k, obj.optString(k, ""));
                }
            }
            mmr.setDataSource(url, headers);
            String d = mmr.extractMetadata(
                android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
            );
            return d == null ? -1L : Long.parseLong(d);
        } catch (Exception e) {
            return -1L;
        } finally {
            try { mmr.release(); } catch (Exception ignored) {}
        }
    }

    private String resolvePoseidonUrlBg(String query) {
        try {
            JSONArray list = searchPoseidon(query, 1);
            if (list != null && list.length() > 0) {
                JSONObject first = list.optJSONObject(0);
                if (first != null) return first.optString("id", "");
            }
        } catch (Exception e) {
            android.util.Log.w("CineStream", "resolvePoseidonUrlBg error: " + e.getMessage());
        }
        return "";
    }

    private String resolveCineCalidadUrlBg(String query) {
        try {
            JSONArray cineResults = searchCineCalidad(query);
            if (cineResults == null || cineResults.length() == 0) return "";
            String targetYear = "";
            java.util.regex.Matcher ym = java.util.regex.Pattern.compile("\\b(19|20)\\d{2}\\b").matcher(query == null ? "" : query);
            while (ym.find()) targetYear = ym.group();
            JSONObject first = cineResults.optJSONObject(0);
            if (!targetYear.isEmpty()) {
                for (int i = 0; i < cineResults.length(); i++) {
                    JSONObject cand = cineResults.optJSONObject(i);
                    if (cand == null) continue;
                    String cn = cand.optString("name", "");
                    String cu = cand.optString("_cine_url", cand.optString("id", ""));
                    if (cn.contains(targetYear) || cu.contains(targetYear)) {
                        first = cand;
                        break;
                    }
                }
            }
            String cineUrl = first.optString("_cine_url", first.optString("id", ""));
            String html = cineGetText(cineUrl);
            java.util.regex.Matcher servers =
                java.util.regex.Pattern.compile(
                    "(?is)<li[^>]*data-option\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</li>"
                ).matcher(html);
            String selectedServer = "";
            String firstServer = "";
            while (servers.find()) {
                String serverUrl = servers.group(1).replace("&amp;", "&").trim();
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
            return selectedServer.isEmpty() ? "" : cineResolveUrl(selectedServer);
        } catch (Exception e) {
            return "";
        }
    }

    private android.webkit.WebView bgCineWebView;
    private volatile boolean bgCineHandedOff = false;
    private int bgCineAttempts = 0;
    private final android.os.Handler bgCineHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable bgCineAutoTask;
    private Runnable bgCineFallbackTask;

    private static final String BG_CINE_AUTO_SCRIPT =
        "(function(){" +
        "var anyPlaying=false;" +
        "var videos=document.querySelectorAll('video');" +
        "for(var i=0;i<videos.length;i++){" +
        "var v=videos[i];v.muted=false;" +
        "if(!v.paused && v.currentTime>0){anyPlaying=true;continue;}" +
        "if(v.paused){var r=v.play();if(r&&r.catch)r.catch(function(){});}" +
        "}" +
        "if(!anyPlaying){" +
        "var plays=document.querySelectorAll('.jw-icon-display,.vjs-big-play-button,.plyr__control--overlaid,button[class*=play i],div[class*=play-btn i],div[class*=play_btn i]');" +
        "for(var k=0;k<plays.length;k++){var p=plays[k];if(p.getClientRects().length){p.click();break;}}" +
        "}" +
        "return anyPlaying ? 'playing' : String(videos.length);" +
        "})()";

    private void stopBgCineResolver() {
        if (bgCineAutoTask != null) {
            bgCineHandler.removeCallbacks(bgCineAutoTask);
            bgCineAutoTask = null;
        }
        if (bgCineFallbackTask != null) {
            bgCineHandler.removeCallbacks(bgCineFallbackTask);
            bgCineFallbackTask = null;
        }
        if (bgCineWebView != null) {
            try {
                android.view.ViewGroup parent = (android.view.ViewGroup) bgCineWebView.getParent();
                if (parent != null) parent.removeView(bgCineWebView);
                bgCineWebView.stopLoading();
                bgCineWebView.loadUrl("about:blank");
                bgCineWebView.destroy();
            } catch (Exception ignored) {}
            bgCineWebView = null;
        }
    }

    private void startBgCineResolver(String playUrl, String title, String poster, String contentId) {
        stopBgCineResolver();
        bgCineHandedOff = false;
        bgCineAttempts = 0;
        pendingAfterIntro = null;

        android.util.Log.i("CineStream", "BG_RESOLVE START: " + playUrl);

        bgCineWebView = new android.webkit.WebView(this);
        android.webkit.WebSettings s = bgCineWebView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setUserAgentString(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/151.0.0.0 Safari/537.36"
        );

        bgCineWebView.setVisibility(android.view.View.INVISIBLE);
        android.view.ViewGroup root = findViewById(android.R.id.content);
        if (root != null) {
            root.addView(bgCineWebView, new android.widget.FrameLayout.LayoutParams(320, 180));
        }

        bgCineWebView.setWebViewClient(new android.webkit.WebViewClient() {
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(
                android.webkit.WebView view, android.webkit.WebResourceRequest request
            ) {
                android.net.Uri uri = request.getUrl();
                String host = uri.getHost();
                if (host != null) {
                    String h = host.toLowerCase(java.util.Locale.US);
                    if (h.equals("agl003.com") || h.endsWith(".agl003.com") ||
                        h.equals("xbeat.space") || h.endsWith(".xbeat.space") ||
                        h.endsWith(".ffb7df5a878b59e42e257c042f54bed2.com") ||
                        h.equals("adangle.online") || h.endsWith(".adangle.online")) {
                        return new android.webkit.WebResourceResponse(
                            "text/plain",
                            "UTF-8",
                            new java.io.ByteArrayInputStream(new byte[0])
                        );
                    }
                }
                String fullUrl = uri.toString();
                String lowerUrl = fullUrl.toLowerCase(java.util.Locale.US);
                if (!bgCineHandedOff && (lowerUrl.contains(".m3u8") || lowerUrl.contains(".mp4"))) {
                    java.util.Map<String, String> reqHeaders = request.getRequestHeaders();
                    boolean isPreflight = false;
                    if (reqHeaders != null) {
                        for (String k : reqHeaders.keySet()) {
                            if ("access-control-request-method".equalsIgnoreCase(k)) {
                                isPreflight = true;
                                break;
                            }
                        }
                    }
                    if (!isPreflight) {
                        bgCineHandedOff = true;
                        final String mime = lowerUrl.contains(".m3u8")
                            ? "application/x-mpegURL"
                            : "video/mp4";
                        org.json.JSONObject headersJson = new org.json.JSONObject();
                        try {
                            if (reqHeaders != null) {
                                for (java.util.Map.Entry<String, String> e : reqHeaders.entrySet()) {
                                    String k = e.getKey();
                                    String kl = k.toLowerCase(java.util.Locale.US);
                                    if (kl.startsWith("sec-") || kl.startsWith("access-control-")) continue;
                                    headersJson.put(k, e.getValue());
                                }
                            }
                        } catch (Exception ignored) {}
                        final String fHeaders = headersJson.toString();
                        android.util.Log.i("CineStream", "BG_HANDOFF -> ExoPlayer: " + fullUrl);
                        runOnUiThread(() -> {
                            stopBgCineResolver();
                            if (isFinishing() || isDestroyed()) return;
                            runAfterIntro(() -> {
                                Intent p = new Intent(VodActivity.this, VodPlayerActivity.class);
                                p.putExtra("url", fullUrl);
                                p.putExtra("mime_type", mime);
                                p.putExtra("headers", fHeaders);
                                String handoffProvider = "poseidon".equals(currentProvider)
                                    ? "poseidon" : "cinecalidad";
                                p.putExtra("content_provider", handoffProvider);
                                if (title != null) p.putExtra("title", title);
                                if (poster != null) p.putExtra("poster", poster);
                                if (contentId != null) p.putExtra("content_id", contentId);
                                startActivity(p);
                                overridePendingTransition(0, 0);
                            });
                        });
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }
        });

        bgCineAutoTask = new Runnable() {
            @Override public void run() {
                if (bgCineWebView == null || bgCineHandedOff || isFinishing() || isDestroyed()) return;
                if (bgCineAttempts == 2 || bgCineAttempts == 5) {
                    float cx = bgCineWebView.getWidth() / 2f;
                    float cy = bgCineWebView.getHeight() / 2f;
                    if (cx > 0 && cy > 0) {
                        long t = android.os.SystemClock.uptimeMillis();
                        android.view.MotionEvent down = android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, cx, cy, 0);
                        android.view.MotionEvent up = android.view.MotionEvent.obtain(t, t + 60, android.view.MotionEvent.ACTION_UP, cx, cy, 0);
                        bgCineWebView.dispatchTouchEvent(down);
                        bgCineWebView.dispatchTouchEvent(up);
                        down.recycle();
                        up.recycle();
                    }
                }
                bgCineWebView.evaluateJavascript(BG_CINE_AUTO_SCRIPT, null);
                if (++bgCineAttempts < 30) {
                    bgCineHandler.postDelayed(this, 600);
                }
            }
        };

        bgCineFallbackTask = () -> {
            if (bgCineHandedOff || isFinishing() || isDestroyed()) return;
            stopBgCineResolver();
            if ("poseidon".equals(currentProvider)) {
                android.util.Log.w("CineStream", "BG_TIMEOUT -> poseidon sin stream directo");
                runAfterIntro(() -> {
                    resolvingPlayback = false;
                    status.setText("PG Stream 1 no devolvió stream directo.");
                    Toast.makeText(
                        VodActivity.this,
                        "PG Stream 1 tardó demasiado en responder.",
                        Toast.LENGTH_LONG
                    ).show();
                });
                return;
            }
            android.util.Log.w("CineStream", "BG_TIMEOUT -> fallback CineCalidadWebActivity");
            runAfterIntro(() -> {
                Intent cineIntent = new Intent(VodActivity.this, CineCalidadWebActivity.class);
                cineIntent.putExtra("url", playUrl);
                startActivity(cineIntent);
                overridePendingTransition(0, 0);
            });
        };

        bgCineWebView.loadUrl(playUrl);
        bgCineHandler.postDelayed(bgCineAutoTask, 500);
        bgCineHandler.postDelayed(bgCineFallbackTask, 12000);
    }
}
