package com.stream.hub;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.ui.PlayerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class VodPlayerActivity extends Activity {
    private static final String BASE = "https://easyapi.sh/";
    private static final String AUDIO_LANGUAGE = "es-419";
    private static final long NEXT_EPISODE_THRESHOLD_MS = 3L * 60L * 1000L;

    private ExoPlayer player;
    private PlayerView playerView;
    private DefaultTrackSelector trackSelector;
    private DefaultHttpDataSource.Factory httpFactory;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();

    private static class EpisodeEntry {
        int season;
        int episode;
        String title;
        String thumbnail;
    }

    private final List<EpisodeEntry> episodeQueue = new ArrayList<>();
    private final Map<Integer, EpisodeEntry> playlistEntryMap = new HashMap<>();

    private int currentSeason = 0;
    private int currentEpisode = 0;
    private int currentQueueIndex = -1;
    private String seriesTitle = "";
    private String seriesTitleId = "";
    private String seriesProvider = "easyplay";
    private String seriesSfUrl = "";
    private String seriesPoster = "";

    private LinearLayout nextEpisodeCard;
    private ImageView nextEpisodeThumb;
    private TextView nextEpisodeTitleText;
    private Button nextEpisodeButton;

    private boolean nextCardShown = false;
    private boolean preloadingNext = false;
    private boolean nextEpisodePreloaded = false;
    private boolean jumpRequestedWhenReady = false;
    private String loadedThumbUrl = "";

    private final Runnable progressMonitor = new Runnable() {
        @Override
        public void run() {
            checkNextEpisodeTrigger();
            uiHandler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        String videoUrl = getIntent().getStringExtra("url");
        String mimeType = getIntent().getStringExtra("mime_type");
        String headerJson = getIntent().getStringExtra("headers");

        if (videoUrl == null || videoUrl.isEmpty()) {
            Toast.makeText(this, "URL de vídeo vacía.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        parseSeriesExtras();

        Map<String, String> requestHeaders = new HashMap<>();
        try {
            JSONObject headers = new JSONObject(headerJson == null ? "{}" : headerJson);
            Iterator<String> keys = headers.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                requestHeaders.put(key, headers.optString(key, ""));
            }
        } catch (Exception e) {
            Toast.makeText(this, "Cabeceras de reproducción inválidas.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        String userAgent = requestHeaders.get("User-Agent");
        if (userAgent == null || userAgent.isEmpty()) {
            userAgent = "Mozilla/5.0";
        }

        httpFactory =
            new DefaultHttpDataSource.Factory()
                .setUserAgent(userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(requestHeaders);

        playerView = new PlayerView(this);
        playerView.setUseController(true);
        playerView.setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        playerView.setKeepScreenOn(true);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(playerView);
        setContentView(root);

        trackSelector = new DefaultTrackSelector(this);
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .setPreferredTextLanguage("es")
                .setSelectUndeterminedTextLanguage(false)
                .build()
        );

        player = new ExoPlayer.Builder(this)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(
                new DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(httpFactory)
            )
            .build();

        playerView.setPlayer(player);
        setupOverlayControls(root);

        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                Log.e("StreamHubPlayer", "ERROR: " + error.getMessage());
                Toast.makeText(
                    VodPlayerActivity.this,
                    "Error de reproducción: " + error.getMessage(),
                    Toast.LENGTH_LONG
                ).show();
            }

            @Override
            public void onMediaItemTransition(MediaItem mediaItem, int reason) {
                int idx = player.getCurrentMediaItemIndex();
                EpisodeEntry transitioned = playlistEntryMap.get(idx);
                if (transitioned != null) {
                    currentSeason = transitioned.season;
                    currentEpisode = transitioned.episode;
                    for (int i = 0; i < episodeQueue.size(); i++) {
                        EpisodeEntry e = episodeQueue.get(i);
                        if (e.season == transitioned.season && e.episode == transitioned.episode) {
                            currentQueueIndex = i;
                            break;
                        }
                    }
                    resetForNewEpisode();
                    Toast.makeText(
                        VodPlayerActivity.this,
                        "T" + transitioned.season + " · E" + transitioned.episode + ": " + transitioned.title,
                        Toast.LENGTH_SHORT
                    ).show();
                }
            }
        });

        MediaItem.Builder mediaItem = new MediaItem.Builder().setUri(videoUrl);
        if (mimeType != null && !mimeType.isEmpty()) {
            mediaItem.setMimeType(mimeType);
        }

        String subtitleUri = getIntent().getStringExtra("subtitle_uri");
        if (subtitleUri != null && !subtitleUri.isEmpty()) {
            MediaItem.SubtitleConfiguration subtitle =
                new MediaItem.SubtitleConfiguration.Builder(Uri.parse(subtitleUri))
                    .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                    .setLanguage(getIntent().getStringExtra("subtitle_language") == null
                        ? "es"
                        : getIntent().getStringExtra("subtitle_language"))
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build();

            mediaItem.setSubtitleConfigurations(Collections.singletonList(subtitle));
        }

        if (currentQueueIndex >= 0 && currentQueueIndex < episodeQueue.size()) {
            playlistEntryMap.put(0, episodeQueue.get(currentQueueIndex));
        }

        player.setMediaItem(mediaItem.build());
        player.prepare();
        player.play();

        if (currentSeason > 0 && currentEpisode > 0) {
            uiHandler.postDelayed(progressMonitor, 1000L);
        }
    }

    private void parseSeriesExtras() {
        currentSeason = getIntent().getIntExtra("series_season", 0);
        currentEpisode = getIntent().getIntExtra("series_episode", 0);
        seriesTitle = safeStr(getIntent().getStringExtra("series_title"));
        seriesTitleId = safeStr(getIntent().getStringExtra("series_title_id"));
        seriesProvider = safeStr(getIntent().getStringExtra("series_provider"));
        if (seriesProvider.isEmpty()) seriesProvider = "easyplay";
        seriesSfUrl = safeStr(getIntent().getStringExtra("series_sf_url"));
        seriesPoster = safeStr(getIntent().getStringExtra("series_poster"));

        String queueJson = getIntent().getStringExtra("series_queue");
        if (queueJson == null || queueJson.isEmpty()) return;
        try {
            JSONArray arr = new JSONArray(queueJson);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                EpisodeEntry entry = new EpisodeEntry();
                entry.season = o.optInt("season", 0);
                entry.episode = o.optInt("episode", 0);
                entry.title = o.optString("title", "Episodio " + entry.episode);
                entry.thumbnail = o.optString("thumbnail", seriesPoster);
                episodeQueue.add(entry);
                if (entry.season == currentSeason && entry.episode == currentEpisode) {
                    currentQueueIndex = episodeQueue.size() - 1;
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void setupOverlayControls(FrameLayout root) {
        int margin = dp(12);

        Button subtitlesButton = new Button(this);
        subtitlesButton.setText("Subtítulos");
        subtitlesButton.setAllCaps(false);
        subtitlesButton.setTextColor(Color.WHITE);
        styleTvFocusableButton(subtitlesButton, Color.argb(190, 20, 26, 32));

        FrameLayout.LayoutParams subtitlesParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END
        );
        subtitlesParams.setMargins(margin, margin, margin, margin);
        root.addView(subtitlesButton, subtitlesParams);

        subtitlesButton.setOnClickListener(v ->
            new AlertDialog.Builder(VodPlayerActivity.this)
                .setTitle("Seleccionar subtítulos")
                .setItems(
                    new String[]{"Automática", "Español", "Desactivados"},
                    (dialog, which) -> {
                        DefaultTrackSelector.Parameters.Builder parameters =
                            trackSelector.buildUponParameters();
                        parameters.clearOverridesOfType(C.TRACK_TYPE_TEXT);
                        parameters.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, which == 2);
                        if (which == 1) {
                            parameters.setPreferredTextLanguage("es");
                        } else if (which == 0) {
                            parameters.setPreferredTextLanguage(null);
                        }
                        trackSelector.setParameters(parameters);
                        String message = which == 2
                            ? "Subtítulos desactivados"
                            : which == 1 ? "Subtítulos en español" : "Selección automática";
                        Toast.makeText(VodPlayerActivity.this, message, Toast.LENGTH_SHORT).show();
                    }
                )
                .show()
        );

        nextEpisodeCard = new LinearLayout(this);
        nextEpisodeCard.setOrientation(LinearLayout.HORIZONTAL);
        nextEpisodeCard.setGravity(Gravity.CENTER_VERTICAL);
        nextEpisodeCard.setPadding(dp(10), dp(10), dp(12), dp(10));
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(Color.argb(235, 16, 22, 28));
        cardBg.setStroke(dp(2), Color.rgb(0, 230, 118));
        cardBg.setCornerRadius(dp(12));
        nextEpisodeCard.setBackground(cardBg);
        nextEpisodeCard.setVisibility(View.GONE);

        nextEpisodeThumb = new ImageView(this);
        nextEpisodeThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        GradientDrawable thumbBg = new GradientDrawable();
        thumbBg.setColor(Color.rgb(30, 38, 46));
        thumbBg.setCornerRadius(dp(6));
        nextEpisodeThumb.setBackground(thumbBg);
        LinearLayout.LayoutParams thumbParams = new LinearLayout.LayoutParams(dp(96), dp(54));
        thumbParams.rightMargin = dp(10);
        nextEpisodeCard.addView(nextEpisodeThumb, thumbParams);

        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        );
        infoParams.rightMargin = dp(12);
        nextEpisodeCard.addView(infoCol, infoParams);

        TextView headerLabel = new TextView(this);
        headerLabel.setText("SIGUIENTE EPISODIO");
        headerLabel.setTextColor(Color.rgb(0, 230, 118));
        headerLabel.setTextSize(11);
        headerLabel.setTypeface(null, 1);
        infoCol.addView(headerLabel);

        nextEpisodeTitleText = new TextView(this);
        nextEpisodeTitleText.setTextColor(Color.WHITE);
        nextEpisodeTitleText.setTextSize(13);
        nextEpisodeTitleText.setTypeface(null, 1);
        nextEpisodeTitleText.setMaxLines(2);
        nextEpisodeTitleText.setEllipsize(TextUtils.TruncateAt.END);
        infoCol.addView(nextEpisodeTitleText);

        nextEpisodeButton = new Button(this);
        nextEpisodeButton.setText("REPRODUCIR");
        nextEpisodeButton.setAllCaps(false);
        nextEpisodeButton.setTextColor(Color.WHITE);
        nextEpisodeButton.setTextSize(12);
        styleTvFocusableButton(nextEpisodeButton, Color.rgb(0, 168, 89));
        nextEpisodeCard.addView(nextEpisodeButton, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            dp(40)
        ));

        nextEpisodeButton.setOnClickListener(v -> triggerPlayNextEpisode());

        FrameLayout.LayoutParams cardParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM | Gravity.END
        );
        cardParams.setMargins(dp(16), dp(16), dp(16), dp(64));
        root.addView(nextEpisodeCard, cardParams);
    }

    private EpisodeEntry getNextEpisodeEntry() {
        int nextIdx = currentQueueIndex + 1;
        if (nextIdx >= 0 && nextIdx < episodeQueue.size()) {
            return episodeQueue.get(nextIdx);
        }
        if (currentSeason > 0 && currentEpisode > 0) {
            EpisodeEntry fallback = new EpisodeEntry();
            fallback.season = currentSeason;
            fallback.episode = currentEpisode + 1;
            fallback.title = "Episodio " + fallback.episode;
            fallback.thumbnail = seriesPoster;
            return fallback;
        }
        return null;
    }

    private void checkNextEpisodeTrigger() {
        if (player == null || currentSeason <= 0 || currentEpisode <= 0) return;
        EpisodeEntry nextEp = getNextEpisodeEntry();
        if (nextEp == null) return;

        long duration = player.getDuration();
        long position = player.getCurrentPosition();
        if (duration <= 0 || position < 0) return;

        long remaining = duration - position;
        if (remaining <= NEXT_EPISODE_THRESHOLD_MS) {
            if (!nextCardShown) {
                nextCardShown = true;
                nextEpisodeTitleText.setText("T" + nextEp.season + " · E" + nextEp.episode + " - " + nextEp.title);
                nextEpisodeCard.setVisibility(View.VISIBLE);
                loadThumbnailAsync(nextEp.thumbnail);
            }
            if (!preloadingNext && !nextEpisodePreloaded) {
                preloadNextEpisode(nextEp);
            }
        }
    }

    private void triggerPlayNextEpisode() {
        EpisodeEntry nextEp = getNextEpisodeEntry();
        if (nextEp == null || player == null) return;

        int nextPlaylistIdx = player.getCurrentMediaItemIndex() + 1;
        if (nextEpisodePreloaded && nextPlaylistIdx < player.getMediaItemCount()) {
            player.seekTo(nextPlaylistIdx, 0L);
            player.play();
            return;
        }

        jumpRequestedWhenReady = true;
        if (nextEpisodeButton != null) nextEpisodeButton.setText("CARGANDO...");
        if (!preloadingNext) {
            preloadNextEpisode(nextEp);
        }
    }

    private void resetForNewEpisode() {
        nextCardShown = false;
        preloadingNext = false;
        nextEpisodePreloaded = false;
        jumpRequestedWhenReady = false;
        if (nextEpisodeCard != null) nextEpisodeCard.setVisibility(View.GONE);
        if (nextEpisodeButton != null) nextEpisodeButton.setText("REPRODUCIR");
    }

    private void loadThumbnailAsync(String thumbUrl) {
        if (thumbUrl == null || thumbUrl.isEmpty() || thumbUrl.equals(loadedThumbUrl)) return;
        loadedThumbUrl = thumbUrl;
        bgExecutor.execute(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(thumbUrl).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0");
                try (InputStream is = conn.getInputStream()) {
                    Bitmap bmp = BitmapFactory.decodeStream(is);
                    if (bmp != null) {
                        uiHandler.post(() -> {
                            if (nextEpisodeThumb != null) nextEpisodeThumb.setImageBitmap(bmp);
                        });
                    }
                } finally {
                    conn.disconnect();
                }
            } catch (Exception ignored) {
            }
        });
    }

    private void preloadNextEpisode(EpisodeEntry nextEp) {
        if (preloadingNext || nextEpisodePreloaded) return;
        preloadingNext = true;

        bgExecutor.execute(() -> {
            try {
                JSONObject resolved = resolveEpisodeStream(nextEp.season, nextEp.episode);
                String nextUrl = resolved.getString("url");
                String nextMime = resolved.optString("mime_type", "");
                JSONObject nextHeaders = resolved.optJSONObject("headers");

                uiHandler.post(() -> {
                    preloadingNext = false;
                    if (player == null || isFinishing() || isDestroyed()) return;

                    if (nextHeaders != null && httpFactory != null) {
                        Map<String, String> reqProps = new HashMap<>();
                        Iterator<String> keys = nextHeaders.keys();
                        while (keys.hasNext()) {
                            String k = keys.next();
                            String v = nextHeaders.optString(k, "");
                            if (!v.isEmpty()) reqProps.put(k, v);
                        }
                        if (!reqProps.isEmpty()) {
                            httpFactory.setDefaultRequestProperties(reqProps);
                        }
                    }

                    MediaItem.Builder nextItem = new MediaItem.Builder().setUri(nextUrl);
                    if (!nextMime.isEmpty()) nextItem.setMimeType(nextMime);

                    int newIdx = player.getMediaItemCount();
                    playlistEntryMap.put(newIdx, nextEp);
                    player.addMediaItem(nextItem.build());

                    nextEpisodePreloaded = true;
                    if (nextEpisodeButton != null) nextEpisodeButton.setText("REPRODUCIR");

                    if (jumpRequestedWhenReady) {
                        jumpRequestedWhenReady = false;
                        player.seekTo(newIdx, 0L);
                        player.play();
                    }
                });
            } catch (Exception e) {
                Log.e("StreamHubPlayer", "Error cargando siguiente episodio", e);
                uiHandler.post(() -> {
                    preloadingNext = false;
                    if (nextEpisodeButton != null) nextEpisodeButton.setText("REPRODUCIR");
                    if (jumpRequestedWhenReady) {
                        jumpRequestedWhenReady = false;
                        Toast.makeText(
                            VodPlayerActivity.this,
                            "No se pudo cargar: " + e.getMessage(),
                            Toast.LENGTH_SHORT
                        ).show();
                    }
                });
            }
        });
    }

    private JSONObject resolveEpisodeStream(int season, int episode) throws Exception {
        Exception firstError = null;

        if ("seriesflix".equals(seriesProvider)) {
            try {
                if (seriesSfUrl.startsWith("http")) {
                    return resolveSeriesFlixDirect(seriesSfUrl, season, episode);
                }
                return resolveSeriesFlixByTitle(seriesTitle, season, episode);
            } catch (Exception e) {
                firstError = e;
            }
            if (!seriesTitleId.isEmpty()) {
                return resolveEasyPlayDirect(season, episode);
            }
            throw firstError;
        } else {
            try {
                if (!seriesTitleId.isEmpty()) {
                    return resolveEasyPlayDirect(season, episode);
                }
            } catch (Exception e) {
                firstError = e;
            }
            try {
                if (seriesSfUrl.startsWith("http")) {
                    return resolveSeriesFlixDirect(seriesSfUrl, season, episode);
                }
                if (!seriesTitle.isEmpty()) {
                    return resolveSeriesFlixByTitle(seriesTitle, season, episode);
                }
            } catch (Exception sfErr) {
                if (firstError != null) throw firstError;
                throw sfErr;
            }
            if (firstError != null) throw firstError;
            throw new Exception("Sin proveedor disponible.");
        }
    }

    private JSONObject resolveEasyPlayDirect(int season, int episode) throws Exception {
        JSONObject request = new JSONObject();
        request.put("mode", "library");
        request.put("title_id", seriesTitleId);
        request.put("audio_language", AUDIO_LANGUAGE);
        request.put("season", season);
        request.put("episode", episode);
        request.put("maximum_resolution", 1080);
        request.put("preferred_provider", "moviebox");

        URL url = new URL(BASE + "playback/v1/resolve");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(20000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
        conn.getOutputStream().write(request.toString().getBytes(StandardCharsets.UTF_8));
        conn.getOutputStream().close();

        int code = conn.getResponseCode();
        InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (stream != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
        }
        conn.disconnect();

        String rawResp = sb.toString().trim();
        if (!rawResp.startsWith("{")) {
            throw new Exception("Respuesta no JSON (HTTP " + code + ")");
        }
        JSONObject result = new JSONObject(rawResp);
        if (code < 200 || code >= 300) throw new Exception("EasyPlay HTTP " + code);
        JSONObject playback = result.optJSONObject("playback");
        if (playback == null || !"direct".equals(playback.optString("kind", "")) || playback.optString("url", "").isEmpty()) {
            throw new Exception("EasyPlay sin enlace directo.");
        }

        JSONObject out = new JSONObject();
        out.put("url", playback.getString("url"));
        out.put("mime_type", playback.optString("mime_type", ""));
        if (playback.optJSONObject("headers") != null) {
            out.put("headers", playback.optJSONObject("headers"));
        }
        return out;
    }

    private JSONObject resolveSeriesFlixByTitle(String title, int seasonNumber, int episodeNumber) throws Exception {
        String ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
        String searchUrl = "https://seriesflixhd.lol/?s=" + URLEncoder.encode(title, "UTF-8");
        String searchHtml = httpGetText(searchUrl, "https://seriesflixhd.lol/", ua);
        Matcher articles = Pattern.compile(
            "<article\\b[^>]*class=[\"'][^\"']*\\bTPost\\s+B\\b[^\"']*[\"'][^>]*>(.*?)</article>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
        ).matcher(searchHtml);

        String wanted = normalizeTitle(title);
        String foundSeriesUrl = null;
        while (articles.find()) {
            String art = articles.group(1);
            String t = extractGroup(art, "<h2\\b[^>]*class=[\"'][^\"']*\\bTitle\\b[^\"']*[\"'][^>]*>(.*?)</h2>", 1);
            if (t != null && wanted.equals(normalizeTitle(t))) {
                foundSeriesUrl = extractGroup(art, "<a\\b[^>]*href=[\"']([^\"']+)[\"']", 1);
                break;
            }
        }
        if (foundSeriesUrl == null) throw new Exception("SeriesFlix: serie no encontrada.");
        foundSeriesUrl = new URL(new URL(searchUrl), foundSeriesUrl).toString();
        seriesSfUrl = foundSeriesUrl;
        return resolveSeriesFlixDirect(foundSeriesUrl, seasonNumber, episodeNumber);
    }

    private JSONObject resolveSeriesFlixDirect(String sUrl, int seasonNumber, int episodeNumber) throws Exception {
        String ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
        String seriesHtml = httpGetText(sUrl, "https://seriesflixhd.lol/", ua);
        Matcher seasons = Pattern.compile(
            "<a\\b[^>]*href=[\"']([^\"']*/temporada/[^\"']*)[\"'][^>]*>(.*?)</a>",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
        ).matcher(seriesHtml);

        String seasonUrl = null;
        while (seasons.find()) {
            String label = seasons.group(2).replaceAll("<[^>]+>", " ").trim();
            Matcher num = Pattern.compile("Temporada\\s*(\\d+)", Pattern.CASE_INSENSITIVE).matcher(label);
            if (num.find() && Integer.parseInt(num.group(1)) == seasonNumber) {
                seasonUrl = new URL(new URL(sUrl), seasons.group(1)).toString();
                break;
            }
        }
        if (seasonUrl == null) throw new Exception("SeriesFlix: temporada " + seasonNumber + " no encontrada.");

        String seasonHtml = httpGetText(seasonUrl, sUrl, ua);
        Matcher rows = Pattern.compile("<tr\\b[^>]*>(.*?)</tr>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(seasonHtml);
        String episodeUrl = null;
        while (rows.find()) {
            String row = rows.group(1);
            String numberCell = extractGroup(row, "<[^>]*class=[\"'][^\"']*\\bNum\\b[^\"']*[\"'][^>]*>(.*?)</[^>]+>", 1);
            if (numberCell == null) continue;
            Matcher num = Pattern.compile("\\d+").matcher(numberCell.replaceAll("<[^>]+>", " ").trim());
            if (!num.find() || Integer.parseInt(num.group()) != episodeNumber) continue;
            String href = extractGroup(row, "<td\\b[^>]*class=[\"'][^\"']*\\bMvTbTtl\\b[^\"']*[\"'][^>]*>.*?<a\\b[^>]*href=[\"']([^\"']+)[\"']", 1);
            if (href == null) href = extractGroup(row, "<a\\b[^>]*href=[\"']([^\"']+)[\"']", 1);
            if (href != null) {
                episodeUrl = new URL(new URL(seasonUrl), href).toString();
                break;
            }
        }
        if (episodeUrl == null) throw new Exception("SeriesFlix: episodio " + seasonNumber + "x" + episodeNumber + " no encontrado.");

        String episodeHtml = httpGetText(episodeUrl, seasonUrl, ua);
        Matcher dropdowns = Pattern.compile("<div\\b[^>]*class=\"[^\"]*\\bdrpdn\\b[^\"]*\"[^>]*>", Pattern.CASE_INSENSITIVE).matcher(episodeHtml);
        String nuploadUrl = null;
        String fallbackUrl = null;

        while (dropdowns.find()) {
            int blockStart = dropdowns.start();
            int nextDropdown = episodeHtml.indexOf("drpdn", dropdowns.end());
            int nextStart = nextDropdown >= 0 ? episodeHtml.lastIndexOf("<div", nextDropdown) : -1;
            int blockEnd = nextStart > blockStart ? nextStart : episodeHtml.length();
            String block = episodeHtml.substring(blockStart, blockEnd);

            String langLabel = extractGroup(block, "<button\\b[^>]*class=\"[^\"]*\\bbstd\\b[^\"]*\"[^>]*>\\s*<span[^>]*>(.*?)<span[^>]*>\\s*Idioma\\s*</span>", 1);
            String cleanLang = langLabel != null ? langLabel.replaceAll("<[^>]+>", " ").trim().toUpperCase(Locale.ROOT) : "";

            Matcher encodedMatches = Pattern.compile("data-url=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE).matcher(block);
            while (encodedMatches.find()) {
                try {
                    byte[] decoded = Base64.decode(encodedMatches.group(1), Base64.DEFAULT);
                    String decodedUrl = new String(decoded, StandardCharsets.UTF_8).trim();
                    if (decodedUrl.startsWith("http") && decodedUrl.toLowerCase(Locale.ROOT).contains("nupload")) {
                        if (fallbackUrl == null) fallbackUrl = decodedUrl;
                        if (cleanLang.contains("LATINO")) {
                            nuploadUrl = decodedUrl;
                            break;
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            if (nuploadUrl != null) break;
        }
        if (nuploadUrl == null) nuploadUrl = fallbackUrl;
        if (nuploadUrl == null) throw new Exception("SeriesFlix: sin servidor Nuupload.");

        String nuploadHtml = httpGetText(nuploadUrl, episodeUrl, ua);
        Matcher decoder = Pattern.compile(
            "([A-Za-z_$][A-Za-z0-9_$]*)\\s*\\.forEach\\s*\\(\\s*function\\s+\\w+\\s*\\(\\s*value\\s*\\)\\s*\\{\\s*([A-Za-z_$][A-Za-z0-9_$]*)\\s*\\+=\\s*String\\.fromCharCode\\s*\\(\\s*parseInt\\s*\\(\\s*atob\\s*\\(\\s*value\\s*\\)\\s*\\.replace\\s*\\(\\s*/\\\\D/g\\s*,\\s*['\"]['\"]\\s*\\)\\s*\\)\\s*-\\s*(\\d+)\\s*\\)"
        ).matcher(nuploadHtml);
        if (!decoder.find()) throw new Exception("Nuupload: sin decodificador.");

        String arrayName = decoder.group(1);
        long offset = Long.parseLong(decoder.group(3));
        String valuesText = extractGroup(nuploadHtml, "var\\s+" + Pattern.quote(arrayName) + "\\s*=\\s*\\[(.*?)\\]", 1);
        String session = extractGroup(nuploadHtml, "var\\s+sesz\\s*=\\s*[\"']([^\"']+)[\"']", 1);
        if (valuesText == null || session == null) throw new Exception("Nuupload: datos incompletos.");

        Matcher values = Pattern.compile("[\"']([^\"']+)[\"']").matcher(valuesText);
        StringBuilder decodedUrl = new StringBuilder();
        while (values.find()) {
            byte[] decoded = Base64.decode(values.group(1), Base64.DEFAULT);
            String digits = new String(decoded, StandardCharsets.UTF_8).replaceAll("\\D", "");
            if (digits.isEmpty()) throw new Exception("Nuupload: dato inválido.");
            long character = Long.parseLong(digits) - offset;
            decodedUrl.append((char) character);
        }
        String baseVideoUrl = decodedUrl.toString();
        if (!baseVideoUrl.startsWith("http")) throw new Exception("Nuupload: URL inválida.");

        Uri nuploadUri = Uri.parse(nuploadUrl);
        JSONObject headers = new JSONObject();
        headers.put("User-Agent", ua);
        headers.put("Referer", nuploadUrl);
        headers.put("Origin", nuploadUri.getScheme() + "://" + nuploadUri.getAuthority());
        headers.put("Accept", "*/*");

        JSONObject out = new JSONObject();
        out.put("url", baseVideoUrl + "?s=" + session);
        out.put("headers", headers);
        out.put("mime_type", "application/x-mpegURL");
        return out;
    }

    private String httpGetText(String targetUrl, String referer, String userAgent) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(targetUrl).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(30000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", userAgent);
        if (referer != null) conn.setRequestProperty("Referer", referer);
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        int code = conn.getResponseCode();
        InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private String extractGroup(String text, String regex, int group) {
        Matcher m = Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(text);
        return m.find() ? m.group(group) : null;
    }

    private String normalizeTitle(String raw) {
        return raw.replaceAll("<[^>]+>", " ").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private void styleTvFocusableButton(Button btn, int normalBgColor) {
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(false);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(normalBgColor);
        normal.setStroke(dp(1), Color.argb(140, 255, 255, 255));
        normal.setCornerRadius(dp(8));

        GradientDrawable focused = new GradientDrawable();
        focused.setColor(Color.rgb(10, 14, 18));
        focused.setStroke(dp(3), Color.rgb(0, 230, 118));
        focused.setCornerRadius(dp(8));

        btn.setBackground(normal);
        btn.setOnFocusChangeListener((v, hasFocus) -> btn.setBackground(hasFocus ? focused : normal));
    }

    private String safeStr(String value) {
        return value == null ? "" : value;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacksAndMessages(null);
        bgExecutor.shutdownNow();
        if (playerView != null) {
            playerView.setPlayer(null);
        }
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
