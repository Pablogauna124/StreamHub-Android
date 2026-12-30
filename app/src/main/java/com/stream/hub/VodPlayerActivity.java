package com.stream.hub;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ViewGroup;
import android.view.Gravity;
import android.view.View;
import android.graphics.Color;
import android.widget.TextView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Toast;

import android.net.Uri;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.LoadControl;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.TrackSelectionDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

public class VodPlayerActivity extends Activity {

    private static final long INTRO_DURATION_MS = 4_000L;
    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 15_000;
    private static final int DEFAULT_READ_TIMEOUT_MS = 20_000;
    private final Handler introHandler = new Handler(Looper.getMainLooper());
    private boolean introActive = false;
    private String pendingMovieUrl;
    private String pendingMovieMimeType;
    private java.util.Map<String, String> pendingMovieHeaders;
    private String pendingMovieSubtitleUri;
    private String pendingMovieSubtitleLanguage;
    private final Runnable introFinishRunnable = this::startMovieAfterIntro;

    private ExoPlayer player;
    private PlayerView playerView;
    private DefaultTrackSelector trackSelector;
    private Button nextEpisodeButton;
    private final List<VodActivity.EpisodeQueueItem> episodeQueue =
        new ArrayList<>();
    private int currentQueueIndex = -1;
    private boolean isRequestingNextEpisode = false;
    private static java.lang.ref.WeakReference<VodPlayerActivity> pendingPlayerRef;
    private android.view.View loadingOverlay;
    private android.widget.TextView loadingText;
    private boolean isPendingLoad = false;
    private android.widget.TextView nowPlayingView;
    private final Handler progressHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressSaveTask = new Runnable() {
        @Override public void run() {
            savePlaybackProgress();
            progressHandler.postDelayed(this, 10000L);
        }
    };

    
    
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        String videoUrl = getIntent().getStringExtra("url");
        String mimeType = getIntent().getStringExtra("mime_type");
        String headerJson = getIntent().getStringExtra("headers");

        isPendingLoad = getIntent().getBooleanExtra("pending_load", false);
        if ((videoUrl == null || videoUrl.isEmpty()) && !isPendingLoad) {
            Toast.makeText(this, "URL de vídeo vacía.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        Map<String, String> requestHeaders = new HashMap<>();
        try {
            JSONObject headers = new JSONObject(
                headerJson == null ? "{}" : headerJson
            );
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

        DefaultHttpDataSource.Factory httpFactory =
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
        playerView.setBackgroundColor(Color.BLACK);
        FrameLayout root = new FrameLayout(this);
        root.addView(playerView);
        android.widget.LinearLayout loaderBox = new android.widget.LinearLayout(this);
        loaderBox.setOrientation(android.widget.LinearLayout.VERTICAL);
        loaderBox.setGravity(Gravity.CENTER);
        loaderBox.setBackgroundColor(Color.BLACK);
        loaderBox.setVisibility(isPendingLoad ? View.VISIBLE : View.GONE);

        android.widget.ProgressBar spinner = new android.widget.ProgressBar(this);
        spinner.setIndeterminate(true);
        loaderBox.addView(spinner);

        loadingText = new android.widget.TextView(this);
        loadingText.setText("Iniciando reproducción...");
        loadingText.setTextColor(Color.WHITE);
        loadingText.setTextSize(16);
        loadingText.setTypeface(null, android.graphics.Typeface.BOLD);
        loadingText.setPadding(0, buttonDp(14), 0, 0);
        loaderBox.addView(loadingText);

        loadingOverlay = loaderBox;
        root.addView(loadingOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));
        if (isPendingLoad) {
            pendingPlayerRef = new java.lang.ref.WeakReference<>(this);
        }

        setContentView(root);

        trackSelector = new DefaultTrackSelector(this);
        trackSelector.setParameters(
            trackSelector.buildUponParameters()
                .setPreferredTextLanguage("es")
                .setSelectUndeterminedTextLanguage(false)
                .build()
        );

        player = new ExoPlayer.Builder(this)
                .setLoadControl(buildLoadControl())
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(
                new DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(new androidx.media3.datasource.DefaultDataSource.Factory(this, httpFactory))
            )
            .build();

        playerView.setPlayer(player);

        Button subtitlesButton = new Button(this);
        subtitlesButton.setText("Subtítulos");
        subtitlesButton.setAllCaps(false);
        subtitlesButton.setContentDescription("Seleccionar pista de subtítulos");
        stylePlayerButton(subtitlesButton);

        FrameLayout.LayoutParams subtitlesParams =
            new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END
            );

        int margin = (int) (12 * getResources().getDisplayMetrics().density);

        loadEpisodeQueueFromIntent();

        nextEpisodeButton = new Button(this);
        nextEpisodeButton.setText("Siguiente episodio");
        nextEpisodeButton.setAllCaps(false);
        nextEpisodeButton.setContentDescription("Reproducir siguiente episodio");
        stylePlayerButton(nextEpisodeButton);

        FrameLayout.LayoutParams nextParams =
            new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START
            );
        nextParams.setMargins(margin, margin, margin, margin);
        nextEpisodeButton.setVisibility(
            episodeQueue.isEmpty() ? View.GONE : View.VISIBLE
        );
        root.addView(nextEpisodeButton, nextParams);

        nextEpisodeButton.setOnClickListener(v -> requestNextEpisode(false));

        Button skipButton = new Button(this);
        skipButton.setText("Omitir +2 min");
        skipButton.setAllCaps(false);
        skipButton.setContentDescription("Avanzar dos minutos");

        FrameLayout.LayoutParams skipParams =
            new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END
            );
        skipParams.setMargins(margin, margin, margin, margin * 6);
        root.addView(skipButton, skipParams);

        skipButton.setOnClickListener(v -> {
            if (player == null) return;

            long duration = player.getDuration();
            long target = player.getCurrentPosition() + 120000L;

            if (duration != C.TIME_UNSET && duration > 0) {
                target = Math.min(target, duration);
            }

            player.seekTo(Math.max(0L, target));
        });


        subtitlesParams.setMargins(margin, margin, margin, margin);
        root.addView(subtitlesButton, subtitlesParams);

        nowPlayingView = new android.widget.TextView(this);
        nowPlayingView.setTextColor(Color.WHITE);
        nowPlayingView.setTextSize(14);
        nowPlayingView.setTypeface(null, android.graphics.Typeface.BOLD);
        nowPlayingView.setMaxLines(2);
        nowPlayingView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nowPlayingView.setPadding(buttonDp(12), buttonDp(7), buttonDp(12), buttonDp(7));
        nowPlayingView.setFocusable(false);
        android.graphics.drawable.GradientDrawable infoBg = new android.graphics.drawable.GradientDrawable();
        infoBg.setColor(Color.argb(195, 14, 20, 28));
        infoBg.setCornerRadius(buttonDp(8));
        infoBg.setStroke(buttonDp(1), Color.argb(150, 0, 229, 255));
        nowPlayingView.setBackground(infoBg);
        FrameLayout.LayoutParams infoParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.START
        );
        infoParams.setMargins(margin, margin + buttonDp(48), margin, 0);
        root.addView(nowPlayingView, infoParams);
        updateNowPlayingInfo();

        // Sincronizar los botones adicionales con los controles nativos.
        subtitlesButton.setVisibility(View.GONE);
        skipButton.setVisibility(View.GONE);
        nextEpisodeButton.setVisibility(View.GONE);
        nowPlayingView.setVisibility(View.GONE);

        playerView.setControllerVisibilityListener(
            (PlayerView.ControllerVisibilityListener) visibility -> {
                subtitlesButton.setVisibility(visibility);
                skipButton.setVisibility(visibility);
                nextEpisodeButton.setVisibility(
                    episodeQueue.isEmpty() ? View.GONE : visibility
                );
                if (nowPlayingView != null) {
                    nowPlayingView.setVisibility(
                        nowPlayingView.getText().length() == 0 ? View.GONE : visibility
                    );
                }
            }
        );

        playerView.showController();


        subtitlesButton.setOnClickListener(v ->
            new AlertDialog.Builder(VodPlayerActivity.this)
                .setTitle("Seleccionar subtítulos")
                .setItems(
                    new String[]{"Automática", "Español", "Desactivados"},
                    (dialog, which) -> {
                        DefaultTrackSelector.Parameters.Builder parameters =
                            trackSelector.buildUponParameters();

                        parameters.clearOverridesOfType(C.TRACK_TYPE_TEXT);
                        parameters.setTrackTypeDisabled(
                            C.TRACK_TYPE_TEXT, which == 2
                        );

                        if (which == 1) {
                            parameters.setPreferredTextLanguage("es");
                        } else if (which == 0) {
                            parameters.setPreferredTextLanguage(null);
                        }

                        trackSelector.setParameters(parameters);

                        String message = which == 2
                            ? "Subtítulos desactivados"
                            : which == 1
                                ? "Subtítulos en español"
                                : "Selección automática";

                        Toast.makeText(
                            VodPlayerActivity.this,
                            message,
                            Toast.LENGTH_SHORT
                        ).show();
                    }
                )
                .show()
        );
        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                Log.e("StreamHubSubtitles", "ERROR: " + error.getMessage());
                Toast.makeText(
                    VodPlayerActivity.this,
                    "Error de reproducción: " + error.getMessage(),
                    Toast.LENGTH_LONG
                ).show();
            }

            @Override
            public void onTracksChanged(androidx.media3.common.Tracks tracks) {
                Log.e("StreamHubSubtitles", "========== PISTAS DETECTADAS ==========");
                for (androidx.media3.common.Tracks.Group group : tracks.getGroups()) {
                    androidx.media3.common.TrackGroup trackGroup =
                        group.getMediaTrackGroup();

                    for (int i = 0; i < group.length; i++) {
                        androidx.media3.common.Format format =
                            trackGroup.getFormat(i);

                        Log.e("StreamHubSubtitles",
                            "tipo=" + group.getType()
                            + " idioma=" + format.language
                            + " mime=" + format.sampleMimeType
                            + " seleccionado=" + group.isTrackSelected(i)
                            + " compatible=" + group.isTrackSupported(i)
                            + " etiqueta=" + format.label
                        );
                    }
                }
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_ENDED) {
                if (introActive) {
                    startMovieAfterIntro();
                    return;
                }
                    if (!episodeQueue.isEmpty()) {
                        requestNextEpisode(true);
                    }
                }
            }
        });

        if (!isPendingLoad && videoUrl != null && !videoUrl.isEmpty()) {
            MediaItem.Builder mediaItem = new MediaItem.Builder().setUri(videoUrl);
            if (mimeType != null && !mimeType.isEmpty()) {
                mediaItem.setMimeType(mimeType);
            }

            String subtitleUri = getIntent().getStringExtra("subtitle_uri");
            Log.e("StreamHubSubtitles", "URI subtítulo externo: " + subtitleUri);
            if (subtitleUri != null && !subtitleUri.isEmpty()) {
                MediaItem.SubtitleConfiguration subtitle =
                    new MediaItem.SubtitleConfiguration.Builder(
                        Uri.parse(subtitleUri)
                    )
                        .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage(getIntent().getStringExtra("subtitle_language") == null
                            ? "es"
                            : getIntent().getStringExtra("subtitle_language"))
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build();

                mediaItem.setSubtitleConfigurations(
                    Collections.singletonList(subtitle)
                );
            }

            String __introUrl = getIntent() != null ? getIntent().getStringExtra("intro_url") : null;
            if (__introUrl != null && !__introUrl.isEmpty() && !introActive) {
                String __mainUrl = getIntent().getStringExtra("url");
                String __mainMime = getIntent().getStringExtra("mime_type");
                String __subUri = getIntent().getStringExtra("subtitle_uri");
                String __subLang = getIntent().getStringExtra("subtitle_language");
                @SuppressWarnings("unchecked")
                java.util.Map<String, String> __hdrs = (getIntent().getSerializableExtra("headers") instanceof java.util.Map)
                        ? (java.util.Map<String, String>) getIntent().getSerializableExtra("headers")
                        : null;
                player.setMediaItem(new MediaItem.Builder().setUri(Uri.parse(__introUrl)).build());
                armIntroAutoTransition(__mainUrl, __mainMime, __hdrs, __subUri, __subLang);
            } else {
                player.setMediaItem(mediaItem.build());
                restorePlaybackProgress();
            }
            player.prepare();
            player.play();
            progressHandler.postDelayed(progressSaveTask, 10000L);
        }
    }


    public void replaceMedia(
        String videoUrl,
        String mimeType,
        String headerJson,
        String subtitleUri,
        String subtitleLanguage
    ) {
        cancelIntroTransition();
        if (loadingOverlay != null) loadingOverlay.setVisibility(View.GONE);
        if (player == null || videoUrl == null || videoUrl.isEmpty()) {
            Toast.makeText(this, "No se pudo cargar el siguiente episodio.", Toast.LENGTH_LONG).show();
            return;
        }

        try {
            Map<String, String> requestHeaders = new HashMap<>();
            JSONObject headers = new JSONObject(
                headerJson == null ? "{}" : headerJson
            );

            Iterator<String> keys = headers.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                requestHeaders.put(key, headers.optString(key, ""));
            }

            String userAgent = requestHeaders.get("User-Agent");
            if (userAgent == null || userAgent.isEmpty()) {
                userAgent = "Mozilla/5.0";
            }

            DefaultHttpDataSource.Factory httpFactory =
                new DefaultHttpDataSource.Factory()
                    .setUserAgent(userAgent)
                    .setAllowCrossProtocolRedirects(true)
                    .setDefaultRequestProperties(requestHeaders);

            MediaItem.Builder mediaItem =
                new MediaItem.Builder().setUri(videoUrl);

            if (mimeType != null && !mimeType.isEmpty()) {
                mediaItem.setMimeType(mimeType);
            }

            if (subtitleUri != null && !subtitleUri.isEmpty()) {
                MediaItem.SubtitleConfiguration subtitle =
                    new MediaItem.SubtitleConfiguration.Builder(
                        Uri.parse(subtitleUri)
                    )
                        .setMimeType(MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage(
                            subtitleLanguage == null || subtitleLanguage.isEmpty()
                                ? "es"
                                : subtitleLanguage
                        )
                        .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                        .build();

                mediaItem.setSubtitleConfigurations(
                    Collections.singletonList(subtitle)
                );
            }

            DefaultMediaSourceFactory mediaSourceFactory =
                new DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(new androidx.media3.datasource.DefaultDataSource.Factory(this, httpFactory));

            player.setMediaSource(
                mediaSourceFactory.createMediaSource(mediaItem.build())
            );
            restorePlaybackProgress();
            player.prepare();
            player.play();

        } catch (Exception e) {
            Log.e("StreamHubVOD", "Error al reemplazar el contenido", e);
            Toast.makeText(
                this,
                "Error al cargar el siguiente episodio: " + e.getMessage(),
                Toast.LENGTH_LONG
            ).show();
        }
    }

    private void loadEpisodeQueueFromIntent() {
        episodeQueue.clear();
        currentQueueIndex = -1;
        String queueJsonStr = getIntent().getStringExtra("episode_queue");
        if (queueJsonStr == null || queueJsonStr.isEmpty()) return;

        try {
            JSONArray array = new JSONArray(queueJsonStr);
            String savedLanguage = getIntent().getStringExtra("seriesflix_language");
            for (int i = 0; i < array.length(); i++) {
                VodActivity.EpisodeQueueItem item =
                    VodActivity.EpisodeQueueItem.fromJson(array.optJSONObject(i));
                if (item != null) {
                    if ((item.selectedLanguage == null || item.selectedLanguage.isEmpty())
                        && savedLanguage != null && !savedLanguage.isEmpty()) {
                        item.selectedLanguage = savedLanguage;
                    }
                    episodeQueue.add(item);
                }
            }
            int idx = getIntent().getIntExtra("episode_queue_index", 0);
            if (!episodeQueue.isEmpty()) {
                currentQueueIndex = Math.max(0, Math.min(idx, episodeQueue.size() - 1));
            }
        } catch (Exception e) {
            Log.e("StreamHubVOD", "Error leyendo cola de episodios", e);
            episodeQueue.clear();
            currentQueueIndex = -1;
        }
    }

    private void setNextButtonLoading(boolean loading) {
        if (nextEpisodeButton == null) return;
        nextEpisodeButton.setEnabled(!loading);
        nextEpisodeButton.setText(
            loading ? "Cargando siguiente..." : "Siguiente episodio"
        );
    }

    private void requestNextEpisode(boolean isAutoAdvance) {
        if (isRequestingNextEpisode) return;

        if (episodeQueue.isEmpty()) {
            if (!isAutoAdvance) {
                Toast.makeText(
                    this,
                    "No hay más episodios en la cola.",
                    Toast.LENGTH_SHORT
                ).show();
            }
            return;
        }

        int nextIndex = currentQueueIndex + 1;
        if (nextIndex < 0 || nextIndex >= episodeQueue.size()) {
            Toast.makeText(
                this,
                "Has llegado al último episodio de la serie.",
                Toast.LENGTH_LONG
            ).show();
            return;
        }

        final VodActivity.EpisodeQueueItem nextItem = episodeQueue.get(nextIndex);
        isRequestingNextEpisode = true;
        setNextButtonLoading(true);

        if (!isAutoAdvance) {
            Toast.makeText(
                this,
                "Cargando T" + nextItem.season + "E" + nextItem.episode + "...",
                Toast.LENGTH_SHORT
            ).show();
        }

        VodActivity.requestNextEpisodeFromPlayer(
            nextItem,
            new VodActivity.EpisodeResolutionCallback() {
                @Override
                public void onEpisodeResolved(
                    String videoUrl,
                    String mimeType,
                    String headersJson,
                    String subtitleUri,
                    String subtitleLanguage,
                    String displayTitle,
                    String resolvedLanguage
                ) {
                    isRequestingNextEpisode = false;
                    setNextButtonLoading(false);

                    if (isFinishing() || isDestroyed() || player == null) return;

                    currentQueueIndex = nextIndex;
                    if (resolvedLanguage != null && !resolvedLanguage.isEmpty()) {
                        for (int i = currentQueueIndex; i < episodeQueue.size(); i++) {
                            episodeQueue.get(i).selectedLanguage = resolvedLanguage;
                        }
                    }

                    String titleToShow = (displayTitle != null && !displayTitle.isEmpty())
                        ? displayTitle
                        : nextItem.displayTitle;
                    getIntent().putExtra("title", titleToShow);
                    updateNowPlayingInfo();

                    replaceMedia(
                        videoUrl,
                        mimeType,
                        headersJson,
                        subtitleUri,
                        subtitleLanguage
                    );

                    Toast.makeText(
                        VodPlayerActivity.this,
                        "Reproduciendo: " + titleToShow,
                        Toast.LENGTH_SHORT
                    ).show();
                }

                @Override
                public void onEpisodeError(String errorMessage) {
                    isRequestingNextEpisode = false;
                    setNextButtonLoading(false);

                    if (isFinishing() || isDestroyed()) return;

                    String detail = (errorMessage == null || errorMessage.isEmpty())
                        ? "No se pudo resolver el siguiente episodio."
                        : errorMessage;
                    Toast.makeText(
                        VodPlayerActivity.this,
                        "Error al cargar siguiente episodio: " + detail,
                        Toast.LENGTH_LONG
                    ).show();
                }
            }
        );
    }



    
    private void updateNowPlayingInfo() {
        if (nowPlayingView == null) return;
        String label = "";
        if (currentQueueIndex >= 0 && currentQueueIndex < episodeQueue.size()) {
            VodActivity.EpisodeQueueItem item = episodeQueue.get(currentQueueIndex);
            String sTitle = item.seriesTitle != null ? item.seriesTitle.trim() : "";
            String epCode = (item.season > 0 && item.episode > 0) ? ("T" + item.season + " E" + item.episode) : "";
            String epName = item.episodeTitle != null ? item.episodeTitle.trim() : "";
            if (!sTitle.isEmpty() && !epCode.isEmpty()) {
                label = sTitle + "  •  " + epCode;
                if (!epName.isEmpty() && !epName.equalsIgnoreCase(epCode)) label += " — " + epName;
            } else if (item.displayTitle != null && !item.displayTitle.trim().isEmpty()) {
                label = item.displayTitle.trim();
            }
        }
        if (label.isEmpty()) {
            String raw = getIntent().getStringExtra("title");
            if (raw != null) label = raw.trim();
        }
        nowPlayingView.setText(label);
    }

    public static boolean deliverPendingMedia(
        String videoUrl,
        String mimeType,
        String headersJson,
        String subtitleUri,
        String subtitleLanguage,
        String title,
        String poster,
        String contentId,
        String contentProvider
    ) {
        VodPlayerActivity act = pendingPlayerRef != null ? pendingPlayerRef.get() : null;
        if (act == null || act.isFinishing() || act.isDestroyed() || !act.isPendingLoad) {
            return false;
        }
        act.runOnUiThread(() -> {
            if (act.isFinishing() || act.isDestroyed() || act.player == null) return;
            act.isPendingLoad = false;
            pendingPlayerRef = null;
            act.getIntent().putExtra("url", videoUrl);
            act.getIntent().putExtra("mime_type", mimeType);
            act.getIntent().putExtra("headers", headersJson);
            if (title != null) act.getIntent().putExtra("title", title);
            if (poster != null) act.getIntent().putExtra("poster", poster);
            if (contentId != null) act.getIntent().putExtra("content_id", contentId);
            if (contentProvider != null) act.getIntent().putExtra("content_provider", contentProvider);
            if (act.loadingOverlay != null) act.loadingOverlay.setVisibility(View.GONE);
            act.replaceMedia(videoUrl, mimeType, headersJson, subtitleUri, subtitleLanguage);
        });
        return true;
    }

    public static void deliverPendingError(String message) {
        VodPlayerActivity act = pendingPlayerRef != null ? pendingPlayerRef.get() : null;
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        act.runOnUiThread(() -> {
            act.isPendingLoad = false;
            pendingPlayerRef = null;
            if (!act.isFinishing() && !act.isDestroyed()) {
                Toast.makeText(act, message != null ? message : "Error al iniciar reproducción.", Toast.LENGTH_LONG).show();
                act.finish();
            }
        });
    }

        private void stylePlayerButton(Button button) {
        int radius = buttonDp(10);
        int strokeNormal = Math.max(1, buttonDp(1));
        int strokeFocused = Math.max(2, buttonDp(2));

        android.graphics.drawable.GradientDrawable normal = new android.graphics.drawable.GradientDrawable();
        normal.setColor(android.graphics.Color.parseColor("#CC141414"));
        normal.setCornerRadius(radius);
        normal.setStroke(strokeNormal, android.graphics.Color.parseColor("#66FFFFFF"));

        android.graphics.drawable.GradientDrawable focused = new android.graphics.drawable.GradientDrawable();
        focused.setColor(android.graphics.Color.parseColor("#E50914"));
        focused.setCornerRadius(radius);
        focused.setStroke(strokeFocused, android.graphics.Color.WHITE);

        android.graphics.drawable.GradientDrawable disabled = new android.graphics.drawable.GradientDrawable();
        disabled.setColor(android.graphics.Color.parseColor("#66141414"));
        disabled.setCornerRadius(radius);
        disabled.setStroke(strokeNormal, android.graphics.Color.parseColor("#33FFFFFF"));

        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled}, disabled);
        states.addState(new int[]{android.R.attr.state_pressed}, focused);
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{android.R.attr.state_selected}, focused);
        states.addState(new int[]{}, normal);

        android.content.res.ColorStateList textColors = new android.content.res.ColorStateList(
            new int[][]{
                new int[]{-android.R.attr.state_enabled},
                new int[]{android.R.attr.state_focused},
                new int[]{android.R.attr.state_pressed},
                new int[]{}
            },
            new int[]{
                android.graphics.Color.parseColor("#88FFFFFF"),
                android.graphics.Color.WHITE,
                android.graphics.Color.WHITE,
                android.graphics.Color.parseColor("#F2F2F2")
            }
        );

        button.setBackground(states);
        button.setTextColor(textColors);
        button.setTextSize(14);
        button.setTypeface(null, android.graphics.Typeface.BOLD);
        button.setAllCaps(false);
        button.setIncludeFontPadding(false);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(buttonDp(16), buttonDp(10), buttonDp(16), buttonDp(10));
        button.setFocusable(true);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            button.setStateListAnimator(null);
            button.setElevation(0f);
        }
    }

        private int buttonDp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    

    private String getProgressKey() {
        if (currentQueueIndex >= 0 && currentQueueIndex < episodeQueue.size()) {
            VodActivity.EpisodeQueueItem item = episodeQueue.get(currentQueueIndex);
            if (item.seriesId != null && !item.seriesId.isEmpty()) {
                return "episode:" + item.provider + ":" + item.seriesId
                    + ":" + item.season + ":" + item.episode;
            }
        }
        String id = getIntent().getStringExtra("content_id");
        if (id == null || id.isEmpty()) return null;
        String provider = getIntent().getStringExtra("content_provider");
        return "movie:" + (provider == null ? "unknown" : provider) + ":" + id;
    }


    private void restorePlaybackProgress() {
        String key = getProgressKey();
        if (key == null) return;

        try {
            String saved = getSharedPreferences("vod_progress", MODE_PRIVATE)
                .getString(key, null);
            if (saved == null) return;

            JSONObject record = new JSONObject(saved);
            long position = record.optLong("position", 0L);
            long duration = record.optLong("duration", 0L);

            if (position > 0 && duration > 0 && position < duration - 15000L) {
                player.seekTo(position);
                Log.i("StreamHubProgress", "Reanudando desde " + position + " ms");
            }
        } catch (Exception e) {
            Log.e("StreamHubProgress", "Error recuperando progreso", e);
        }
    }

    private void savePlaybackProgress() {
        if (player == null) return;
        String key = getProgressKey();
        if (key == null) return;

        long position = player.getCurrentPosition();
        long duration = player.getDuration();
        if (duration == C.TIME_UNSET || duration <= 0 || position < 5000L) return;

        android.content.SharedPreferences prefs =
            getSharedPreferences("vod_progress", MODE_PRIVATE);

        boolean done = position >= duration - 15000L || (position * 100L / duration) >= 95L;

        try {
            JSONObject record = new JSONObject();
            record.put("title", getIntent().getStringExtra("title"));
            record.put("poster", getIntent().getStringExtra("poster"));
            record.put("position", done ? duration : position);
            record.put("watched", done);
            record.put("duration", duration);
            record.put("updated_at", System.currentTimeMillis());
            prefs.edit().putString(key, record.toString()).apply();
        } catch (Exception e) {
            Log.e("StreamHubProgress", "No se pudo guardar el progreso", e);
        }
    }

    @Override
    protected void onStop() {
        savePlaybackProgress();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        progressHandler.removeCallbacks(progressSaveTask);
        savePlaybackProgress();
        if (playerView != null) {
            playerView.setPlayer(null);
        }
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    private DefaultHttpDataSource.Factory buildHttpDataSourceFactory(
            java.util.Map<String, String> headers) {
        DefaultHttpDataSource.Factory factory = new DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(DEFAULT_CONNECT_TIMEOUT_MS)
                .setReadTimeoutMs(DEFAULT_READ_TIMEOUT_MS)
                .setAllowCrossProtocolRedirects(true);
        if (headers != null && !headers.isEmpty()) {
            factory.setDefaultRequestProperties(headers);
        }
        return factory;
    }

    private LoadControl buildLoadControl() {
        return new DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                        15_000,
                        50_000,
                        2_500,
                        5_000
                )
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();
    }

    private void armIntroAutoTransition(
            String movieUrl,
            String mimeType,
            java.util.Map<String, String> headers,
            String subtitleUri,
            String subtitleLanguage) {
        if (movieUrl == null || movieUrl.isEmpty()) {
            return;
        }
        introHandler.removeCallbacks(introFinishRunnable);
        this.introActive = true;
        this.pendingMovieUrl = movieUrl;
        this.pendingMovieMimeType = mimeType;
        this.pendingMovieHeaders = headers;
        this.pendingMovieSubtitleUri = subtitleUri;
        this.pendingMovieSubtitleLanguage = subtitleLanguage;
        introHandler.postDelayed(introFinishRunnable, INTRO_DURATION_MS);
    }

    private void cancelIntroTransition() {
        introHandler.removeCallbacks(introFinishRunnable);
        this.introActive = false;
        this.pendingMovieUrl = null;
        this.pendingMovieMimeType = null;
        this.pendingMovieHeaders = null;
        this.pendingMovieSubtitleUri = null;
        this.pendingMovieSubtitleLanguage = null;
    }

    private void startMovieAfterIntro() {
        if (!introActive || pendingMovieUrl == null || pendingMovieUrl.isEmpty()) {
            cancelIntroTransition();
            return;
        }
        String movieUrl = pendingMovieUrl;
        String mimeType = pendingMovieMimeType;
        java.util.Map<String, String> headers = pendingMovieHeaders;
        String subUri = pendingMovieSubtitleUri;
        String subLang = pendingMovieSubtitleLanguage;
        cancelIntroTransition();

        try {
            String headersJson = "{}";
            if (headers != null && !headers.isEmpty()) {
                headersJson = new org.json.JSONObject(headers).toString();
            }
            replaceMedia(movieUrl, mimeType, headersJson, subUri, subLang);
            restorePlaybackProgress();
            return;
        } catch (Exception e) {
            android.util.Log.w("VodPlayerActivity", "Fallback en transición post-intro", e);
        }

        if (player != null) {
            androidx.media3.common.MediaItem.Builder itemBuilder =
                    new androidx.media3.common.MediaItem.Builder().setUri(movieUrl);
            if (mimeType != null && !mimeType.isEmpty()) {
                itemBuilder.setMimeType(mimeType);
            }
            if (subUri != null && !subUri.isEmpty()) {
                androidx.media3.common.MediaItem.SubtitleConfiguration.Builder subCfg =
                        new androidx.media3.common.MediaItem.SubtitleConfiguration.Builder(
                                android.net.Uri.parse(subUri))
                                .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP)
                                .setSelectionFlags(androidx.media3.common.C.SELECTION_FLAG_DEFAULT);
                if (subLang != null && !subLang.isEmpty()) {
                    subCfg.setLanguage(subLang);
                }
                itemBuilder.setSubtitleConfigurations(
                        java.util.Collections.singletonList(subCfg.build()));
            }
            DefaultHttpDataSource.Factory httpFactory = buildHttpDataSourceFactory(headers);
            androidx.media3.exoplayer.source.DefaultMediaSourceFactory msFactory =
                    new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(this)
                            .setDataSourceFactory(httpFactory);
            player.setMediaSource(msFactory.createMediaSource(itemBuilder.build()));
            restorePlaybackProgress();
            player.prepare();
            player.play();
        }
    }

}
