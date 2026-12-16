package com.stream.hub;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.util.Log;
import android.view.ViewGroup;
import android.view.Gravity;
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

import org.json.JSONObject;

import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

public class VodPlayerActivity extends Activity {
    private ExoPlayer player;
    private PlayerView playerView;
    private DefaultTrackSelector trackSelector;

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
        subtitlesButton.setContentDescription("Seleccionar pista de subtítulos");

        FrameLayout.LayoutParams subtitlesParams =
            new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END
            );

        int margin = (int) (12 * getResources().getDisplayMetrics().density);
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
