package com.stream.hub;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.util.Log;
import android.view.ViewGroup;
import android.view.Gravity;
import android.view.View;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.media3.ui.DefaultTimeBar;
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
    private ExoPlayer player;
    private PlayerView playerView;
    private DefaultTrackSelector trackSelector;
    private Button nextEpisodeButton;
    private final List<VodActivity.EpisodeQueueItem> episodeQueue =
        new ArrayList<>();
    private int currentQueueIndex = -1;
    private boolean isRequestingNextEpisode = false;

    private void aplicarTemaVerde(PlayerView view) {
        View controller = view.findViewById(
            androidx.media3.ui.R.id.exo_controller
        );

        if (controller != null) {
            colorearControles(controller);
        }

        View progress = view.findViewById(
            androidx.media3.ui.R.id.exo_progress
        );

        if (progress instanceof DefaultTimeBar) {
            DefaultTimeBar bar = (DefaultTimeBar) progress;
            bar.setPlayedColor(Color.rgb(25, 184, 90));
            bar.setScrubberColor(Color.rgb(25, 184, 90));
            bar.setBufferedColor(Color.rgb(8, 122, 59));
            bar.setUnplayedColor(Color.rgb(8, 122, 59));
            bar.setAdMarkerColor(Color.WHITE);
            bar.setPlayedAdMarkerColor(Color.WHITE);
        }
    }

    private void colorearControles(View view) {
        if (view instanceof ImageView) {
            ((ImageView) view).setColorFilter(
                Color.WHITE, PorterDuff.Mode.SRC_IN
            );
        } else if (view instanceof TextView) {
            ((TextView) view).setTextColor(Color.WHITE);
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                colorearControles(group.getChildAt(i));
            }
        }
    }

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
        aplicarTemaVerde(playerView);
        FrameLayout root = new FrameLayout(this);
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

        Button subtitlesButton = new Button(this);
        subtitlesButton.setText("Subtítulos");
        subtitlesButton.setAllCaps(false);
        stylePlayerButton(subtitlesButton);
        subtitlesButton.setContentDescription("Seleccionar pista de subtítulos");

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
        stylePlayerButton(skipButton);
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

        // Sincronizar los botones adicionales con los controles nativos.
        subtitlesButton.setVisibility(View.GONE);
        skipButton.setVisibility(View.GONE);
        nextEpisodeButton.setVisibility(View.GONE);

        playerView.setControllerVisibilityListener(
            (PlayerView.ControllerVisibilityListener) visibility -> {
                subtitlesButton.setVisibility(visibility);
                skipButton.setVisibility(visibility);
                nextEpisodeButton.setVisibility(
                    episodeQueue.isEmpty() ? View.GONE : visibility
                );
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
                    if (!episodeQueue.isEmpty()) {
                        requestNextEpisode(true);
                    }
                }
            }
        });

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

        player.setMediaItem(mediaItem.build());
        player.prepare();
        player.play();

        applyNextButtonStyle(root);
    }


    public void replaceMedia(
        String videoUrl,
        String mimeType,
        String headerJson,
        String subtitleUri,
        String subtitleLanguage
    ) {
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
                    .setDataSourceFactory(httpFactory);

            player.setMediaSource(
                mediaSourceFactory.createMediaSource(mediaItem.build())
            );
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



    private void applyNextButtonStyle(ViewGroup parent) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            android.view.View child = parent.getChildAt(i);

            if (child instanceof Button) {
                Button button = (Button) child;
                String label = button.getText().toString()
                    .toLowerCase(java.util.Locale.ROOT);

                if (label.contains("siguiente")) {
                    stylePlayerButton(button);
                    button.setTextColor(0xFFFFFFFF);
                    button.setTextSize(15);
                    button.setTypeface(
                        android.graphics.Typeface.create(
                            "sans-serif-black",
                            android.graphics.Typeface.NORMAL
                        )
                    );
                    button.setPadding(
                        buttonDp(22), buttonDp(10),
                        buttonDp(22), buttonDp(10)
                    );
                    button.setMinHeight(buttonDp(50));
                    button.setElevation(buttonDp(8));
                }
            } else if (child instanceof ViewGroup) {
                applyNextButtonStyle((ViewGroup) child);
            }
        }
    }

    private int buttonDp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void stylePlayerButton(Button button) {
        String label = button.getText().toString().toLowerCase(java.util.Locale.ROOT);

        int[] colors;
        int border;

        if (label.contains("siguiente")) {
            colors = new int[]{0xFF168C78, 0xFF20B99A};
            border = 0xFF62D9BD;
        } else if (label.contains("omitir")) {
            colors = new int[]{0xFF5945A8, 0xFF8563D9};
            border = 0xFFB49AFF;
        } else {
            colors = new int[]{0xFF245A83, 0xFF347FB0};
            border = 0xFF80C5F0;
        }

        android.graphics.drawable.GradientDrawable shape =
            new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                colors
            );

        shape.setCornerRadius(buttonDp(18));
        shape.setStroke(buttonDp(1), border);

        android.content.res.ColorStateList rippleColor =
            android.content.res.ColorStateList.valueOf(0x55FFFFFF);

        button.setBackground(new android.graphics.drawable.RippleDrawable(
            rippleColor, shape, null
        ));

        button.setTextColor(0xFFFFFFFF);
        button.setTextSize(13);
        button.setTypeface(
            android.graphics.Typeface.create(
                "sans-serif-medium",
                android.graphics.Typeface.NORMAL
            )
        );
        button.setPadding(
            buttonDp(18), buttonDp(8),
            buttonDp(18), buttonDp(8)
        );
        button.setMinHeight(buttonDp(44));
        button.setElevation(buttonDp(5));
        button.setStateListAnimator(null);

        // Animación suave al aparecer.
        button.setAlpha(0f);
        button.setScaleX(0.92f);
        button.setScaleY(0.92f);
        button.post(() -> button.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(280)
            .setInterpolator(new android.view.animation.OvershootInterpolator(1.15f))
            .start()
        );

        // Animación al pulsar y soltar.
        button.setOnTouchListener((view, event) -> {
            if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
                view.animate()
                    .scaleX(0.94f)
                    .scaleY(0.94f)
                    .setDuration(90)
                    .start();
            } else if (event.getAction() == android.view.MotionEvent.ACTION_UP
                    || event.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
                view.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(180)
                    .setInterpolator(new android.view.animation.OvershootInterpolator())
                    .start();
            }
            return false;
        });
    }

    @Override
    protected void onDestroy() {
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
