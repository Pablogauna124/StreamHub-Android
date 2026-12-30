package com.stream.hub;

import android.net.Uri;
import android.content.pm.PackageManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.view.Gravity;
import android.graphics.Color;

import android.widget.LinearLayout;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.widget.VideoView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import com.squareup.picasso.Picasso;
import com.stream.hub.catalog.Channel;
import com.stream.hub.catalog.CatalogLoader;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.datasource.HttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private AppUpdater appUpdater;


    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<ChannelEntry> allChannels = new ArrayList<>();
    private final List<String> visibleNames = new ArrayList<>();

    private TextView status;
    private LinearLayout epgPanel;
    private TextView epgInfo;
    private ImageView channelHeaderLogo;
    private TextView channelHeaderTitle;
    private ProgressBar epgProgress;
    private Runnable epgTicker;
    private long lastChannelClickTime = 0;
    private String lastChannelClickName = null;
    private LinearLayout channelFilterBar;
    private android.widget.EditText channelSearchInput;
    private String channelSearchQuery = "";
    private Spinner categorySpinner;
    private ListView channelList;
    private ArrayAdapter<String> channelAdapter;
    private PlayerView playerView;
    private float swipeStartX;
    private float swipeStartY;

    private WebView youtubeWebView;
    private boolean maintenanceActive = false;
    private android.widget.VideoView maintenanceVideoView;
    private long maintenanceGeneration = 0L;
    private LinearLayout rootLayout;
    private LinearLayout contentLayout;
    private LinearLayout leftColumn;
    private LinearLayout rightColumn;
    private FrameLayout playerContainer;
    private FrameLayout introOverlay;
    private VideoView introVideo;
    private boolean introVisible = false;
    private TextView titleView;
    private TextView liveBadgeView;
    private Button fullscreenButton;
    private Button vodTestButton;
    private Button scaleButton;
    private Button qualityButton;
    private LinearLayout fullscreenChannelPanel;
    private ListView fullscreenChannelList;
    private ArrayAdapter<String> fullscreenChannelAdapter;
    private TextView fullscreenChannelTitle;
    private String fullscreenSelectedCategory;
    private final List<ChannelEntry> fullscreenVisibleChannels = new ArrayList<>();
    private boolean isFullscreen = false;
    private boolean hasMultipleQualities = false;
    private int selectedQualityMode = 0;
    private boolean isTvDevice = true;
    private ExoPlayer player;
    private FfmpegLiveProxy pakaPakaProxy;
    private String pakaPakaProxyUrl;
    private boolean updatingCategories = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ChannelEntry currentChannel;
    private int pakaRetryCount = 0;
    private int pakaLiveWindowRecoveryCount = 0;
    private Runnable pakaRetryRunnable;
    private volatile Thread pakaPlaylistWaitThread;
    private int pakaStartGeneration = 0;

    private class ChannelListAdapter extends ArrayAdapter<String> {
        private class Holder {
            ImageView logo;
            TextView name;
        }

        ChannelListAdapter() {
            super(MainActivity.this, android.R.layout.simple_list_item_1,
                    visibleNames);
        }

        @Override
        public View getView(int position, View convertView,
                            ViewGroup parent) {
            Holder holder;

            if (convertView == null) {
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(
                    isTvDevice ? dp(14) : dp(10),
                    isTvDevice ? dp(6) : dp(4),
                    isTvDevice ? dp(14) : dp(10),
                    isTvDevice ? dp(6) : dp(4)
                );
                row.setMinimumHeight(isTvDevice ? dp(58) : dp(48));
                row.setFocusable(false);
                row.setFocusableInTouchMode(false);
                row.setClickable(false);
                row.setDuplicateParentStateEnabled(false);

                row.setBackgroundColor(Color.TRANSPARENT);

                ImageView image = new ImageView(MainActivity.this);
                image.setBackgroundColor(Color.TRANSPARENT);
                image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                row.addView(image, new LinearLayout.LayoutParams(
                    isTvDevice ? dp(56) : dp(44),
                    isTvDevice ? dp(56) : dp(44)
                ));

                TextView text = new TextView(MainActivity.this);
                text.setTextSize(isTvDevice ? 17 : 15);
                text.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                text.setTextColor(Color.WHITE);
                LinearLayout.LayoutParams textParams =
                    new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                textParams.leftMargin = isTvDevice ? dp(16) : dp(10);
                row.addView(text, textParams);

                holder = new Holder();
                holder.logo = image;
                holder.name = text;
                row.setTag(holder);
                convertView = row;
            } else {
                holder = (Holder) convertView.getTag();
            }

            String name = getItem(position);
            holder.name.setText(name);

            ChannelEntry selected = null;
            for (ChannelEntry channel : allChannels) {
                if (channel.name.equals(name) &&
                        isInSelectedCategory(channel)) {
                    selected = channel;
                    break;
                }
            }

            Picasso.get().cancelRequest(holder.logo);
            holder.logo.setImageDrawable(null);

            if (selected != null && selected.logo != null &&
                    !selected.logo.trim().isEmpty()) {
                Picasso.get()
                    .load(selected.logo)
                    .fit()
                    .centerInside()
                    .into(holder.logo);
            }

            return convertView;
        }
    }

    private static class ChannelEntry {
        final String name;
        final String category;
        final String logo;
        final String streamUrl;

        ChannelEntry(String name, String category, String logo, String streamUrl) {
            this.name = name;
            this.category = category;
            this.logo = logo;
            this.streamUrl = streamUrl;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
        super.onCreate(savedInstanceState);
        appUpdater = new AppUpdater(this);
        isTvDevice = getPackageManager().hasSystemFeature(
            PackageManager.FEATURE_LEANBACK
        );

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setPadding(
            isTvDevice ? dp(16) : dp(10),
            isTvDevice ? dp(16) : dp(10),
            isTvDevice ? dp(16) : dp(10),
            isTvDevice ? dp(8) : dp(6)
        );
        rootLayout.setBackgroundColor(Color.rgb(0, 0, 0));
        rootLayout.setKeepScreenOn(true);

        titleView = new TextView(this);
        titleView.setText("StreamHub");
        titleView.setTextSize(isTvDevice ? 30 : 24);
        titleView.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleView.setLetterSpacing(0.04f);
        titleView.setTextColor(Color.rgb(229, 9, 20));
        titleView.setGravity(Gravity.CENTER_VERTICAL);
        titleView.setPadding(
            isTvDevice ? dp(18) : dp(12), 0,
            isTvDevice ? dp(14) : dp(12), 0
        );

        android.graphics.drawable.GradientDrawable titleBackground =
            new android.graphics.drawable.GradientDrawable();
        titleBackground.setColor(Color.rgb(16, 16, 16));
        titleBackground.setCornerRadius(dp(10));
        titleBackground.setStroke(dp(1), Color.rgb(38, 54, 66));
        titleView.setBackground(titleBackground);
        titleView.setElevation(dp(3));

        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            isTvDevice ? dp(52) : dp(42)
        );
        titleParams.bottomMargin = isTvDevice ? dp(8) : dp(6);
        rootLayout.addView(titleView, titleParams);

        vodTestButton = new Button(this);
        vodTestButton.setText("Pelis y Series");
        vodTestButton.setAllCaps(false);
        vodTestButton.setTextColor(Color.WHITE);
        vodTestButton.setTypeface(null, android.graphics.Typeface.BOLD);
        vodTestButton.setTextSize(isTvDevice ? 14 : 13);
        vodTestButton.setFocusable(true);
        vodTestButton.setBackgroundTintList(null);
        final Runnable applyVodBtnVisual = () -> {
            boolean focused = vodTestButton.hasFocus();
            android.graphics.drawable.GradientDrawable vodBtnBg =
                new android.graphics.drawable.GradientDrawable();
            vodBtnBg.setCornerRadius(dp(12));
            if (focused) {
                vodBtnBg.setColor(Color.rgb(18, 44, 56));
                vodBtnBg.setStroke(dp(2), Color.rgb(229, 9, 20));
                vodTestButton.setTextColor(Color.WHITE);
            } else {
                vodBtnBg.setColor(Color.rgb(229, 9, 20));
                vodBtnBg.setStroke(dp(1), Color.rgb(128, 238, 255));
                vodTestButton.setTextColor(Color.WHITE);
            }
            vodTestButton.setBackground(vodBtnBg);
            vodTestButton.setElevation(focused ? dp(8) : dp(3));
        };
        applyVodBtnVisual.run();
        LinearLayout.LayoutParams vodButtonParams =
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                isTvDevice ? dp(42) : dp(38)
            );
        vodButtonParams.bottomMargin = isTvDevice ? dp(8) : dp(6);
        rootLayout.addView(vodTestButton, vodButtonParams);
        vodTestButton.setOnFocusChangeListener((v, hasFocus) -> {
            applyVodBtnVisual.run();
            v.animate()
                .scaleX(hasFocus ? 1.04f : 1.0f)
                .scaleY(hasFocus ? 1.04f : 1.0f)
                .setDuration(140)
                .start();
        });
        final boolean[] vodLaunching = new boolean[]{false};
        vodTestButton.setOnClickListener(v -> {
            if (vodLaunching[0]) return;
            vodLaunching[0] = true;
            v.animate()
                .scaleX(0.93f)
                .scaleY(0.93f)
                .alpha(0.85f)
                .setDuration(85)
                .withEndAction(() ->
                    v.animate()
                        .scaleX(1.03f)
                        .scaleY(1.03f)
                        .alpha(1.0f)
                        .setDuration(95)
                        .withEndAction(() -> {
                            v.setScaleX(1.0f);
                            v.setScaleY(1.0f);
                            vodLaunching[0] = false;
                            startActivity(new android.content.Intent(
                                MainActivity.this, VodActivity.class
                            ));
                        })
                        .start()
                )
                .start();
        });


        playerContainer = new FrameLayout(this);
        playerContainer.setBackgroundColor(Color.BLACK);
        playerView = new PlayerView(this);
        try {
            android.view.View vid = playerView.getVideoSurfaceView();
            if (vid == null) playerView.setShutterBackgroundColor(Color.BLACK);
        } catch (Throwable ignored) {}
        playerView.setShowRewindButton(false);
        playerView.setShowFastForwardButton(false);
        playerView.setShowPreviousButton(false);
        playerView.setShowNextButton(false);
        playerView.setShowShuffleButton(false);
        playerView.setShowSubtitleButton(false);
        playerView.setControllerShowTimeoutMs(2500);
        for (int ctrlId : new int[]{
            androidx.media3.ui.R.id.exo_progress,
            androidx.media3.ui.R.id.exo_position,
            androidx.media3.ui.R.id.exo_duration
        }) {
            View v = playerView.findViewById(ctrlId);
            if (v != null) v.setVisibility(View.GONE);
        }
        playerContainer.addView(playerView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        liveBadgeView = new TextView(this);
        liveBadgeView.setText("● EN VIVO");
        liveBadgeView.setTextColor(Color.WHITE);
        liveBadgeView.setTextSize(10);
        liveBadgeView.setTypeface(null, android.graphics.Typeface.BOLD);
        liveBadgeView.setPadding(dp(8), dp(3), dp(8), dp(3));
        android.graphics.drawable.GradientDrawable liveBadgeBg =
            new android.graphics.drawable.GradientDrawable();
        liveBadgeBg.setColor(Color.argb(190, 180, 28, 36));
        liveBadgeBg.setCornerRadius(dp(6));
        liveBadgeBg.setStroke(dp(1), Color.argb(160, 255, 110, 115));
        liveBadgeView.setBackground(liveBadgeBg);
        liveBadgeView.setVisibility(View.GONE);
        FrameLayout.LayoutParams liveBadgeParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.RIGHT | Gravity.TOP
        );
        liveBadgeParams.setMargins(0, dp(8), dp(8), 0);
        // liveBadgeView desactivado

        if (!isTvDevice) {
            playerView.setOnTouchListener((view, event) -> {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        swipeStartX = event.getX();
                        swipeStartY = event.getY();
                        break;

                    case MotionEvent.ACTION_UP:
                        float dx = event.getX() - swipeStartX;
                        float dy = event.getY() - swipeStartY;
                        float threshold = dp(90);

                        // Evitar interferir con los controles inferiores.
                        boolean overControls =
                            swipeStartY > view.getHeight() - dp(75);

                        if (!overControls &&
                            Math.abs(dx) > threshold &&
                            Math.abs(dx) > Math.abs(dy) * 1.3f) {
                            changeChannel(dx < 0 ? 1 : -1);
                        }
                        break;
                }
                // No consumir eventos: los controles de Media3 siguen funcionando.
                return false;
            });
        }

        fullscreenButton = new Button(this);
        fullscreenButton.setText("Pantalla completa");
        fullscreenButton.setTextColor(Color.WHITE);
        fullscreenButton.setTypeface(null, android.graphics.Typeface.BOLD);
        fullscreenButton.setTextSize(11);
        fullscreenButton.setAllCaps(false);
        fullscreenButton.setBackgroundTintList(
            android.content.res.ColorStateList.valueOf(Color.rgb(229, 9, 20))
        );
        fullscreenButton.setFocusable(true);
        fullscreenButton.setVisibility(View.GONE);
        FrameLayout.LayoutParams buttonParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.RIGHT | Gravity.BOTTOM
        );
        buttonParams.setMargins(0, 0, dp(8), dp(8));
        playerContainer.addView(fullscreenButton, buttonParams);
        fullscreenButton.setOnClickListener(v -> setFullscreen(!isFullscreen));

        scaleButton = new Button(this);
        scaleButton.setText("Escala: Ajustar");
        scaleButton.setTextColor(Color.WHITE);
        scaleButton.setTextSize(11);
        scaleButton.setAllCaps(false);
        scaleButton.setBackgroundTintList(
            android.content.res.ColorStateList.valueOf(Color.rgb(35, 45, 55))
        );
        scaleButton.setFocusable(true);

        FrameLayout.LayoutParams scaleParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.LEFT | Gravity.TOP
        );
        scaleParams.setMargins(dp(8), dp(8), 0, 0);
        playerContainer.addView(scaleButton, scaleParams);

        scaleButton.setOnClickListener(v -> {
            android.widget.PopupMenu menu =
                new android.widget.PopupMenu(MainActivity.this, scaleButton);

            menu.getMenu().add(0, 0, 0, "Original");
            menu.getMenu().add(0, 1, 1, "Ajustar");
            menu.getMenu().add(0, 2, 2, "Rellenar");
            menu.getMenu().add(0, 3, 3, "Zoom");

            menu.setOnMenuItemClickListener(item -> {
                int mode;
                String label;

                switch (item.getItemId()) {
                    case 0:
                        mode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH;
                        label = "Escala: Original";
                        break;
                    case 1:
                        mode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT;
                        label = "Escala: Ajustar";
                        break;
                    case 2:
                        mode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL;
                        label = "Escala: Rellenar";
                        break;
                    case 3:
                        mode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM;
                        label = "Escala: Zoom";
                        break;
                    default:
                        return false;
                }

                playerView.setResizeMode(mode);
                scaleButton.setText(label);
                return true;
            });

            menu.show();
        });


        qualityButton = new Button(this);
        qualityButton.setText("Calidad fija");
        qualityButton.setTextColor(Color.WHITE);
        qualityButton.setTextSize(11);
        qualityButton.setAllCaps(false);
        qualityButton.setEnabled(false);
        qualityButton.setBackgroundTintList(
            android.content.res.ColorStateList.valueOf(Color.rgb(35, 45, 55))
        );

        FrameLayout.LayoutParams qualityParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.LEFT | Gravity.TOP
        );
        qualityParams.setMargins(dp(8), dp(54), 0, 0);
        playerContainer.addView(qualityButton, qualityParams);

        scaleButton.setVisibility(View.GONE);
        qualityButton.setVisibility(View.GONE);

        playerView.setControllerVisibilityListener(
            (PlayerView.ControllerVisibilityListener) visibility -> {
                boolean shown = visibility == View.VISIBLE && currentChannel != null;
                int controlsVisibility = shown ? View.VISIBLE : View.GONE;

                scaleButton.setVisibility(controlsVisibility);
                qualityButton.setVisibility(controlsVisibility);

                if (fullscreenButton != null && currentChannel != null && !isFullscreen) {
                    FrameLayout.LayoutParams lp =
                        (FrameLayout.LayoutParams) fullscreenButton.getLayoutParams();
                    lp.bottomMargin = shown ? dp(46) : dp(8);
                    fullscreenButton.setLayoutParams(lp);
                }
            }
        );

        qualityButton.setOnClickListener(v -> {
            if (player == null || !hasMultipleQualities) return;

            android.widget.PopupMenu menu =
                new android.widget.PopupMenu(MainActivity.this, qualityButton);

            menu.getMenu().add(0, 0, 0, "Auto");
            menu.getMenu().add(0, 1, 1, "HD (720p o superior)");
            menu.getMenu().add(0, 2, 2, "SD (hasta 576p)");

            menu.setOnMenuItemClickListener(item -> {
                int mode = item.getItemId();

                androidx.media3.common.TrackSelectionParameters.Builder
                    builder = player.getTrackSelectionParameters().buildUpon();

                if (mode == 0) {
                    builder.setMinVideoSize(0, 0);
                    builder.setMaxVideoSize(
                        Integer.MAX_VALUE, Integer.MAX_VALUE
                    );
                } else if (mode == 1) {
                    builder.setMinVideoSize(1, 720);
                    builder.setMaxVideoSize(
                        Integer.MAX_VALUE, Integer.MAX_VALUE
                    );
                } else {
                    builder.setMinVideoSize(0, 0);
                    builder.setMaxVideoSize(
                        Integer.MAX_VALUE, 576
                    );
                }

                selectedQualityMode = mode;
                player.setTrackSelectionParameters(builder.build());
                updateQualityButton();
                return true;
            });

            menu.show();
        });

        fullscreenChannelPanel = new LinearLayout(this);
        fullscreenChannelPanel.setOrientation(LinearLayout.VERTICAL);
        fullscreenChannelPanel.setBackgroundColor(Color.argb(238, 17, 21, 27));
        fullscreenChannelPanel.setElevation(dp(12));
        fullscreenChannelPanel.setVisibility(View.GONE);

        TextView channelPanelTitle = new TextView(this);
        channelPanelTitle.setText("CANALES");
        channelPanelTitle.setTextColor(Color.rgb(229, 9, 20));
        channelPanelTitle.setTextSize(18);
        channelPanelTitle.setGravity(Gravity.CENTER_VERTICAL);
        channelPanelTitle.setPadding(dp(16), dp(8), dp(12), dp(8));
        fullscreenChannelPanel.addView(channelPanelTitle,
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(52)
            )
        );

        fullscreenChannelList = new ListView(this);
        fullscreenChannelList.setBackgroundColor(Color.TRANSPARENT);
        fullscreenChannelList.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        fullscreenChannelList.setFocusable(true);
        fullscreenChannelList.setFocusableInTouchMode(true);

        fullscreenChannelTitle = channelPanelTitle;

        fullscreenChannelAdapter = new ArrayAdapter<String>(
            this, android.R.layout.simple_list_item_1, new ArrayList<>()
        ) {
            @Override
            public View getView(
                int position, View convertView, ViewGroup parent
            ) {
                TextView text = (convertView instanceof TextView)
                    ? (TextView) convertView
                    : new TextView(MainActivity.this);

                text.setText(getItem(position));
                text.setTextColor(Color.WHITE);
                text.setTextSize(16);
                text.setGravity(Gravity.CENTER_VERTICAL);
                text.setPadding(dp(16), dp(10), dp(12), dp(10));
                text.setMinHeight(dp(54));
                return text;
            }
        };

        fullscreenChannelList.setAdapter(fullscreenChannelAdapter);
        fullscreenChannelPanel.addView(fullscreenChannelList,
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        );

        fullscreenChannelList.setOnItemClickListener(
            (parent, view, position, id) -> {
                if (fullscreenSelectedCategory == null) {
                    String category = fullscreenChannelAdapter.getItem(position);
                    if (category != null) {
                        showFullscreenCategory(category);
                    }
                } else if (position >= 0
                        && position < fullscreenVisibleChannels.size()) {
                    ChannelEntry selected =
                        fullscreenVisibleChannels.get(position);
                    hideFullscreenChannelList();
                    playChannel(selected);
                }
            }
        );

        FrameLayout.LayoutParams channelPanelParams =
            new FrameLayout.LayoutParams(
                dp(360),
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.LEFT | Gravity.CENTER_VERTICAL
            );
        playerContainer.addView(fullscreenChannelPanel, channelPanelParams);

        rootLayout.addView(playerContainer, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(220)
        ));

        epgPanel = new LinearLayout(this);
        epgPanel.setOrientation(LinearLayout.VERTICAL);
        epgPanel.setPadding(
            dp(10), isTvDevice ? dp(6) : dp(4),
            dp(10), isTvDevice ? dp(6) : dp(4)
        );
        epgPanel.setBackgroundColor(Color.rgb(10, 10, 10));

        LinearLayout channelHeader = new LinearLayout(this);
        channelHeader.setOrientation(LinearLayout.HORIZONTAL);
        channelHeader.setGravity(Gravity.CENTER_VERTICAL);
        channelHeader.setPadding(0, 0, 0, dp(4));

        channelHeaderLogo = new ImageView(this);
        channelHeaderLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        channelHeader.addView(channelHeaderLogo,
            new LinearLayout.LayoutParams(
                isTvDevice ? dp(40) : dp(32),
                isTvDevice ? dp(40) : dp(32)
            ));

        channelHeaderTitle = new TextView(this);
        channelHeaderTitle.setText("Elegí un canal de la lista");
        channelHeaderTitle.setTextColor(Color.WHITE);
        channelHeaderTitle.setTextSize(isTvDevice ? 17 : 15);
        channelHeaderTitle.setTypeface(
            android.graphics.Typeface.DEFAULT_BOLD);
        channelHeaderTitle.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout.LayoutParams channelTitleParams =
            new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        channelTitleParams.leftMargin = dp(10);
        channelHeader.addView(channelHeaderTitle, channelTitleParams);

        epgPanel.addView(channelHeader,
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                isTvDevice ? dp(44) : dp(36)));

        epgInfo = new TextView(this);
        epgInfo.setText("Guía de programación disponible al sintonizar");
        epgInfo.setTextColor(Color.rgb(185, 198, 210));
        epgInfo.setTextSize(12);
        epgInfo.setMaxLines(2);
        epgPanel.addView(epgInfo, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        epgProgress = new ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal
        );
        epgProgress.setMax(100);
        epgProgress.setProgressTintList(
            android.content.res.ColorStateList.valueOf(
                Color.rgb(229, 9, 20)
            )
        );
        epgProgress.setProgressBackgroundTintList(
            android.content.res.ColorStateList.valueOf(
                Color.rgb(65, 65, 65)
            )
        );

        LinearLayout.LayoutParams epgProgressParams =
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(5)
            );
        epgProgressParams.topMargin = dp(5);
        epgPanel.addView(epgProgress, epgProgressParams);

        rootLayout.addView(epgPanel);

        status = new TextView(this);
        status.setText("Preparando reproductor...");
        status.setTextColor(Color.LTGRAY);
        status.setPadding(0, dp(8), 0, dp(8));
        rootLayout.addView(status);

        categorySpinner = new Spinner(this);

        channelFilterBar = new LinearLayout(this);
        channelFilterBar.setOrientation(LinearLayout.HORIZONTAL);
        channelFilterBar.setGravity(Gravity.CENTER_VERTICAL);

        channelSearchInput = new android.widget.EditText(this);
        channelSearchInput.setHint("Buscar canal...");
        channelSearchInput.setHintTextColor(Color.rgb(140, 155, 170));
        channelSearchInput.setTextColor(Color.WHITE);
        channelSearchInput.setTextSize(isTvDevice ? 14 : 13);
        channelSearchInput.setSingleLine(true);
        channelSearchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        channelSearchInput.setPadding(dp(10), 0, dp(10), 0);
        channelSearchInput.setFocusable(true);
        channelSearchInput.setFocusableInTouchMode(true);

        final Runnable applySearchBoxStyle = () -> {
            android.graphics.drawable.GradientDrawable searchBg =
                new android.graphics.drawable.GradientDrawable();
            searchBg.setColor(Color.rgb(22, 29, 38));
            searchBg.setCornerRadius(dp(10));
            boolean focused = channelSearchInput.hasFocus();
            searchBg.setStroke(
                focused ? dp(2) : dp(1),
                focused ? Color.rgb(229, 9, 20) : Color.rgb(46, 62, 76)
            );
            channelSearchInput.setBackground(searchBg);
        };
        applySearchBoxStyle.run();
        channelSearchInput.setOnFocusChangeListener((v, hasFocus) -> applySearchBoxStyle.run());

        channelSearchInput.setOnClickListener(v -> {
            channelSearchInput.requestFocus();
            channelSearchInput.setSelection(channelSearchInput.getText().length());
            channelSearchInput.postDelayed(() -> {
                android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                        getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(
                        channelSearchInput,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT
                    );
                }
            }, 120);
        });

        channelSearchInput.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                    && event.getAction() == android.view.KeyEvent.ACTION_UP) {
                channelSearchInput.requestFocus();
                channelSearchInput.setSelection(channelSearchInput.getText().length());
                android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager)
                        getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(
                        channelSearchInput,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT
                    );
                }
                return true;
            }
            return false;
        });

        channelSearchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(android.text.Editable s) {
                channelSearchQuery = s == null ? "" : s.toString().trim();
                filterChannels();
            }
        });

        LinearLayout.LayoutParams spinnerInBarParams =
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        spinnerInBarParams.rightMargin = dp(6);
        channelFilterBar.addView(categorySpinner, spinnerInBarParams);

        LinearLayout.LayoutParams searchInBarParams =
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.15f);
        channelFilterBar.addView(channelSearchInput, searchInBarParams);

        rootLayout.addView(channelFilterBar);

        channelList = new ListView(this);
        channelList.setBackgroundColor(Color.rgb(10, 10, 10));
        channelList.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        channelList.setFocusable(true);
        channelList.setItemsCanFocus(false);
        android.graphics.drawable.StateListDrawable channelSelector =
            new android.graphics.drawable.StateListDrawable();

        android.graphics.drawable.GradientDrawable selectedRow =
            new android.graphics.drawable.GradientDrawable();
        selectedRow.setColor(Color.rgb(65, 10, 14));
        selectedRow.setCornerRadius(dp(10));
        selectedRow.setStroke(dp(2), Color.rgb(229, 9, 20));

        channelSelector.addState(
            new int[]{android.R.attr.state_pressed}, selectedRow);
        channelSelector.addState(
            new int[]{android.R.attr.state_focused}, selectedRow);
        channelSelector.addState(
            new int[]{android.R.attr.state_selected}, selectedRow);

        channelList.setSelector(channelSelector);
        channelList.setDrawSelectorOnTop(false);
        channelAdapter = new ChannelListAdapter();
        channelList.setAdapter(channelAdapter);

        rootLayout.addView(channelList, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ));

        // Distribución independiente según el tipo de dispositivo.
        rootLayout.removeView(playerContainer);
        rootLayout.removeView(epgPanel);
        rootLayout.removeView(status);
        rootLayout.removeView(channelFilterBar);
        rootLayout.removeView(channelList);

        if (isTvDevice) {
        rootLayout.removeView(playerContainer);
        rootLayout.removeView(epgPanel);
        rootLayout.removeView(status);
        rootLayout.removeView(channelFilterBar);
        rootLayout.removeView(channelList);

        contentLayout = new LinearLayout(this);
        contentLayout.setOrientation(LinearLayout.HORIZONTAL);

        leftColumn = new LinearLayout(this);
        leftColumn.setOrientation(LinearLayout.VERTICAL);
        leftColumn.setPadding(0, 0, dp(6), 0);

        rightColumn = new LinearLayout(this);
        rightColumn.setOrientation(LinearLayout.VERTICAL);
        rightColumn.setPadding(dp(6), 0, 0, 0);

        leftColumn.addView(playerContainer,
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        );

        LinearLayout.LayoutParams epgParams =
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            );
        epgParams.topMargin = dp(10);
        leftColumn.addView(epgPanel, epgParams);
        leftColumn.addView(status,
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        );

        LinearLayout.LayoutParams tvFilterParams =
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
            );
        tvFilterParams.bottomMargin = dp(6);
        rightColumn.addView(channelFilterBar, tvFilterParams);

        rightColumn.addView(channelList,
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        );

        contentLayout.addView(leftColumn,
            new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1.6f)
        );

        LinearLayout.LayoutParams rightParams =
            new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        rightParams.leftMargin = dp(12);
        contentLayout.addView(rightColumn, rightParams);

        rootLayout.addView(contentLayout,
            new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        );
        } else {
            // Móvil: reproductor, información, categorías y canales.
            LinearLayout.LayoutParams mobilePlayerParams =
                new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(210)
                );
            rootLayout.addView(playerContainer, mobilePlayerParams);

            LinearLayout.LayoutParams mobileEpgParams =
                new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                );
            mobileEpgParams.topMargin = dp(8);
            rootLayout.addView(epgPanel, mobileEpgParams);

            rootLayout.addView(status,
                new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ));

            LinearLayout.LayoutParams mobileFilterParams =
                new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(44)
                );
            mobileFilterParams.bottomMargin = dp(6);
            rootLayout.addView(channelFilterBar, mobileFilterParams);

            rootLayout.addView(channelList,
                new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                ));
        }

        setContentView(rootLayout);
        showIntroVideo();

        createPlayer();

        categorySpinner.setOnItemSelectedListener(
            new android.widget.AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(
                    android.widget.AdapterView<?> parent,
                    View view, int position, long id
                ) {
                    if (!updatingCategories) filterChannels();
                }

                @Override
                public void onNothingSelected(
                    android.widget.AdapterView<?> parent
                ) {}
            }
        );

        channelList.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= visibleNames.size()) return;

            String selectedName = visibleNames.get(position);
            long now = SystemClock.elapsedRealtime();

            boolean doubleClick = selectedName.equals(lastChannelClickName)
                && now - lastChannelClickTime <= 500;

            lastChannelClickName = selectedName;
            lastChannelClickTime = now;

            if (doubleClick && currentChannel != null
                    && currentChannel.name.equals(selectedName)) {
                lastChannelClickName = null;
                lastChannelClickTime = 0;
                setFullscreen(true);
                return;
            }

            for (ChannelEntry channel : allChannels) {
                if (channel.name.equals(selectedName) &&
                    isInSelectedCategory(channel)) {
                    playChannel(channel);
                    break;
                }
            }
        });

        loadPlaylist();

        EpgManager.refresh(this, () ->
            mainHandler.post(this::updateEpgDisplay)
        );

        EpgUpdateWorker.schedule(this);

        epgTicker = new Runnable() {
            @Override
            public void run() {
                updateEpgDisplay();
                mainHandler.postDelayed(this, 30000);
            }
        };
        mainHandler.post(epgTicker);
    }


    private void setFullscreen(boolean fullscreen) {
        isFullscreen = fullscreen;

        if (!fullscreen && fullscreenChannelPanel != null) {
            fullscreenChannelPanel.setVisibility(View.GONE);
        }

        titleView.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        if (vodTestButton != null) vodTestButton.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        status.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        epgPanel.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        if (channelFilterBar != null) {
            channelFilterBar.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        }
        categorySpinner.setVisibility(fullscreen ? View.GONE : View.VISIBLE);
        channelList.setVisibility(fullscreen ? View.GONE : View.VISIBLE);

        rootLayout.setPadding(
            fullscreen ? 0 : dp(16),
            fullscreen ? 0 : dp(16),
            fullscreen ? 0 : dp(16),
            fullscreen ? 0 : dp(8)
        );

        LinearLayout.LayoutParams videoParams =
            (LinearLayout.LayoutParams) playerContainer.getLayoutParams();

        videoParams.height = fullscreen
            ? ViewGroup.LayoutParams.MATCH_PARENT
            : (isTvDevice ? 0 : dp(210));
        videoParams.width = ViewGroup.LayoutParams.MATCH_PARENT;
        videoParams.weight = fullscreen
            ? 0f : (isTvDevice ? 1f : 0f);
        playerContainer.setLayoutParams(videoParams);

        if (isTvDevice) {
            rightColumn.setVisibility(
                fullscreen ? View.GONE : View.VISIBLE
            );

            LinearLayout.LayoutParams leftParams =
                (LinearLayout.LayoutParams) leftColumn.getLayoutParams();
            leftParams.width = fullscreen
                ? ViewGroup.LayoutParams.MATCH_PARENT : 0;
            leftParams.weight = fullscreen ? 0f : 1.6f;
            leftColumn.setLayoutParams(leftParams);
        }

        fullscreenButton.setVisibility(
            (!fullscreen && currentChannel != null) ? View.VISIBLE : View.GONE
        );
        fullscreenButton.setText("Pantalla completa");

        int flags = fullscreen
            ? View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            : View.SYSTEM_UI_FLAG_VISIBLE;

        getWindow().getDecorView().setSystemUiVisibility(flags);
    }

    private void showFullscreenChannelList() {
        if (allChannels.isEmpty() || fullscreenChannelPanel == null) {
            return;
        }

        fullscreenChannelPanel.setVisibility(View.VISIBLE);
        showFullscreenCategories();
        fullscreenChannelList.requestFocus();
    }

    private void showFullscreenCategories() {
        fullscreenSelectedCategory = null;
        fullscreenVisibleChannels.clear();

        Set<String> categories = new LinkedHashSet<>();
        for (ChannelEntry channel : allChannels) {
            if (channel.category != null && !channel.category.trim().isEmpty()) {
                categories.add(channel.category);
            }
        }

        fullscreenChannelTitle.setText("CATEGORÍAS");
        fullscreenChannelAdapter.clear();
        fullscreenChannelAdapter.addAll(categories);
        fullscreenChannelAdapter.notifyDataSetChanged();

        int selectedIndex = 0;
        if (currentChannel != null) {
            int index = new ArrayList<>(categories).indexOf(currentChannel.category);
            if (index >= 0) selectedIndex = index;
        }

        fullscreenChannelList.setSelection(selectedIndex);
        fullscreenChannelList.requestFocus();
    }

    private void showFullscreenCategory(String category) {
        fullscreenSelectedCategory = category;
        fullscreenVisibleChannels.clear();

        for (ChannelEntry channel : allChannels) {
            if (category.equals(channel.category)) {
                fullscreenVisibleChannels.add(channel);
            }
        }

        fullscreenChannelTitle.setText(category);
        fullscreenChannelAdapter.clear();

        for (ChannelEntry channel : fullscreenVisibleChannels) {
            fullscreenChannelAdapter.add(channel.name);
        }

        fullscreenChannelAdapter.notifyDataSetChanged();
        fullscreenChannelList.setSelection(0);
        fullscreenChannelList.requestFocus();
    }

    private void hideFullscreenChannelList() {
        fullscreenSelectedCategory = null;
        fullscreenVisibleChannels.clear();

        if (fullscreenChannelPanel != null) {
            fullscreenChannelPanel.setVisibility(View.GONE);
        }
        if (playerView != null) {
            playerView.requestFocus();
        }
    }



    private void showIntroVideo() {
        introOverlay = new FrameLayout(this);
        introOverlay.setBackgroundColor(Color.BLACK);
        introOverlay.setFocusable(true);
        introOverlay.setFocusableInTouchMode(true);

        introVideo = new VideoView(this);
        introOverlay.addView(introVideo, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        introVisible = true;

        addContentView(introOverlay, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        int introFlags =
            View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;

        getWindow().getDecorView().setSystemUiVisibility(introFlags);

        introOverlay.bringToFront();
        introOverlay.requestFocus();

        // Cada dispositivo utiliza exclusivamente su presentación.
        String presentationSuffix = isTvDevice ? "tv" : "mobile";

        File remoteVideo = new File(
            getFilesDir(), "remote_presentation_" + presentationSuffix + ".mp4"
        );

        android.content.SharedPreferences presentationPreferences =
            getSharedPreferences(
                "remote_presentation_" + presentationSuffix, MODE_PRIVATE
            );

        boolean remoteWasRemoved =
            presentationPreferences.getBoolean("remote_missing", false);

        // Usa la copia remota válida salvo que GitHub haya confirmado su ausencia.
        if (!remoteWasRemoved && isValidPresentationVideo(remoteVideo)) {
            introVideo.setVideoPath(remoteVideo.getAbsolutePath());
        } else {
            int localPresentation = isTvDevice
                ? R.raw.streamhubpresentacion
                : R.raw.streamhubpresentaciontelefono;

            introVideo.setVideoURI(Uri.parse(
                "android.resource://" + getPackageName() + "/" +
                localPresentation
            ));
        }

        introVideo.setOnPreparedListener(mediaPlayer -> {
            mediaPlayer.setVolume(1f, 1f);

            // Ajusta el tamaño para cubrir toda la pantalla sin deformar.
            introVideo.post(() -> {
                int containerWidth = introOverlay.getWidth();
                int containerHeight = introOverlay.getHeight();
                int videoWidth = mediaPlayer.getVideoWidth();
                int videoHeight = mediaPlayer.getVideoHeight();

                if (containerWidth > 0 && containerHeight > 0
                        && videoWidth > 0 && videoHeight > 0) {
                    float videoAspect = (float) videoWidth / videoHeight;
                    float containerAspect =
                        (float) containerWidth / containerHeight;

                    int width;
                    int height;

                    if (videoAspect > containerAspect) {
                        height = containerHeight;
                        width = Math.round(height * videoAspect);
                    } else {
                        width = containerWidth;
                        height = Math.round(width / videoAspect);
                    }

                    FrameLayout.LayoutParams params =
                        new FrameLayout.LayoutParams(
                            width, height, android.view.Gravity.CENTER
                        );
                    introVideo.setLayoutParams(params);
                }

                introVideo.start();
            });
        });

        introVideo.setOnCompletionListener(mediaPlayer -> hideIntroVideo());
        introVideo.setOnErrorListener((mediaPlayer, what, extra) -> {
            hideIntroVideo();
            return true;
        });

        // La comprobación y descarga se realizan en segundo plano.
        checkRemotePresentationInBackground();
    }

    private void hideIntroVideo() {
        if (!introVisible) return;

        introVisible = false;

        if (introVideo != null) {
            introVideo.stopPlayback();
            introVideo = null;
        }

        if (introOverlay != null) {
            ViewGroup parent = (ViewGroup) introOverlay.getParent();
            if (parent != null) parent.removeView(introOverlay);
            introOverlay = null;
        }

        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_VISIBLE
        );

        if (channelList != null) channelList.requestFocus();
    
        if (appUpdater != null) appUpdater.checkForUpdates();
    }

    private boolean isValidPresentationVideo(File file) {
        if (file == null || !file.isFile() || file.length() < 1024) {
            return false;
        }

        // Comprueba la firma habitual de un contenedor MP4 (ftyp).
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] header = new byte[12];
            if (input.read(header) < 8) return false;

            return header[4] == 'f'
                && header[5] == 't'
                && header[6] == 'y'
                && header[7] == 'p';
        } catch (Exception e) {
            return false;
        }
    }

    private void checkRemotePresentationInBackground() {
        new Thread(() -> {
            HttpURLConnection metadataConnection = null;
            HttpURLConnection videoConnection = null;

            String suffix = isTvDevice ? "16x9" : "9x16";
            String preferenceSuffix = isTvDevice ? "tv" : "mobile";
            String remotePath = "videos/" + suffix + "/presentacion.mp4";

            String fileSuffix = preferenceSuffix;
            File remoteFile = new File(
                getFilesDir(), "remote_presentation_" + fileSuffix + ".mp4"
            );
            File temporaryFile = new File(
                getFilesDir(), "remote_presentation_" + fileSuffix + ".tmp"
            );
            File backupFile = new File(
                getFilesDir(), "remote_presentation_" + fileSuffix + ".bak"
            );

            android.content.SharedPreferences preferences =
                getSharedPreferences(
                    "remote_presentation_" + preferenceSuffix, MODE_PRIVATE
                );

            try {
                // Consulta exclusivamente la ruta correspondiente al dispositivo.
                URL metadataUrl = new URL(
                    "https://api.github.com/repos/Pablogauna124/" +
                    "StreamHub-Presentaciones/contents/" +
                    remotePath + "?ref=main"
                );

                metadataConnection =
                    (HttpURLConnection) metadataUrl.openConnection();
                metadataConnection.setRequestMethod("GET");
                metadataConnection.setConnectTimeout(8000);
                metadataConnection.setReadTimeout(10000);
                metadataConnection.setRequestProperty(
                    "Accept", "application/vnd.github+json"
                );
                metadataConnection.setRequestProperty(
                    "User-Agent", "StreamHub-Android"
                );

                int metadataCode = metadataConnection.getResponseCode();

                // Un 404 confirmado selecciona el video local,
                // pero conserva intacta la última descarga remota.
                if (metadataCode == HttpURLConnection.HTTP_NOT_FOUND) {
                    temporaryFile.delete();
                    preferences.edit()
                        .putBoolean("remote_missing", true)
                        .apply();
                    return;
                }

                // Ante errores de red o del servidor, no altera el estado anterior.
                if (metadataCode != HttpURLConnection.HTTP_OK) return;

                StringBuilder response = new StringBuilder();

                try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(
                        metadataConnection.getInputStream(),
                        StandardCharsets.UTF_8
                    )
                )) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        response.append(line);
                    }
                }

                JSONObject metadata = new JSONObject(response.toString());
                String remoteSha = metadata.optString("sha", "");

                if (remoteSha.isEmpty()) return;

                // GitHub confirma que el archivo existe.
                preferences.edit()
                    .putBoolean("remote_missing", false)
                    .apply();

                String savedSha = preferences.getString("sha", "");

                // La versión publicada ya está descargada y validada.
                if (remoteSha.equals(savedSha)
                        && isValidPresentationVideo(remoteFile)) {
                    return;
                }

                metadataConnection.disconnect();
                metadataConnection = null;

                URL videoUrl = new URL(
                    "https://raw.githubusercontent.com/Pablogauna124/" +
                    "StreamHub-Presentaciones/main/" + remotePath
                );

                videoConnection =
                    (HttpURLConnection) videoUrl.openConnection();
                videoConnection.setConnectTimeout(10000);
                videoConnection.setReadTimeout(20000);
                videoConnection.setRequestProperty(
                    "User-Agent", "StreamHub-Android"
                );

                if (videoConnection.getResponseCode()
                        != HttpURLConnection.HTTP_OK) {
                    return;
                }

                temporaryFile.delete();

                try (
                    InputStream input = videoConnection.getInputStream();
                    FileOutputStream output =
                        new FileOutputStream(temporaryFile)
                ) {
                    byte[] buffer = new byte[32768];
                    int count;

                    while ((count = input.read(buffer)) != -1) {
                        output.write(buffer, 0, count);
                    }

                    output.flush();
                    output.getFD().sync();
                }

                // Nunca reemplaza una copia válida con un archivo dañado.
                if (!isValidPresentationVideo(temporaryFile)) {
                    temporaryFile.delete();
                    return;
                }

                backupFile.delete();

                if (remoteFile.exists()
                        && !remoteFile.renameTo(backupFile)) {
                    temporaryFile.delete();
                    return;
                }

                if (!temporaryFile.renameTo(remoteFile)) {
                    if (backupFile.exists()) {
                        backupFile.renameTo(remoteFile);
                    }
                    temporaryFile.delete();
                    return;
                }

                backupFile.delete();

                // Guarda el SHA únicamente después de validar y sustituir el video.
                preferences.edit()
                    .putString("sha", remoteSha)
                    .putBoolean("remote_missing", false)
                    .apply();

            } catch (Exception e) {
                // Conserva la última descarga válida ante cualquier fallo.
                temporaryFile.delete();
            } finally {
                if (metadataConnection != null) {
                    metadataConnection.disconnect();
                }
                if (videoConnection != null) {
                    videoConnection.disconnect();
                }
            }
        }, "StreamHub-Presentation-Update").start();
    }


    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (introVisible) {
            int key = event.getKeyCode();
            if (key == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                    || key == android.view.KeyEvent.KEYCODE_ENTER
                    || key == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                    hideIntroVideo();
                }
                return true;
            }
            if (key >= android.view.KeyEvent.KEYCODE_DPAD_UP
                    && key <= android.view.KeyEvent.KEYCODE_DPAD_RIGHT) {
                return true;
            }
        }
        if (isFullscreen
                && fullscreenChannelPanel != null
                && fullscreenChannelPanel.getVisibility() != View.VISIBLE
                && event.getAction() == android.view.KeyEvent.ACTION_DOWN
                && (event.getKeyCode() == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                    || event.getKeyCode() == android.view.KeyEvent.KEYCODE_ENTER)) {
            showFullscreenChannelList();
            return true;
        }

        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
        if (keyCode == android.view.KeyEvent.KEYCODE_CHANNEL_UP) {
            changeChannel(1);
            return true;
        }
        if (keyCode == android.view.KeyEvent.KEYCODE_CHANNEL_DOWN) {
            changeChannel(-1);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void changeChannel(int direction) {
        String selectedCategory = categorySpinner.getSelectedItem() == null
            ? "Todas"
            : categorySpinner.getSelectedItem().toString();

        List<ChannelEntry> categoryChannels = new ArrayList<>();

        for (ChannelEntry channel : allChannels) {
            if (selectedCategory.equals("Todas") ||
                selectedCategory.equals(channel.category)) {
                categoryChannels.add(channel);
            }
        }

        if (categoryChannels.isEmpty()) {
            return;
        }

        int currentIndex = -1;

        for (int i = 0; i < categoryChannels.size(); i++) {
            if (categoryChannels.get(i) == currentChannel) {
                currentIndex = i;
                break;
            }
        }

        int nextIndex;

        if (currentIndex < 0) {
            nextIndex = direction > 0 ? 0 : categoryChannels.size() - 1;
        } else {
            nextIndex = (currentIndex + direction + categoryChannels.size())
                % categoryChannels.size();
        }

        channelList.setSelection(nextIndex);
        playChannel(categoryChannels.get(nextIndex));
    }

    @Override
    public void onBackPressed() {
        if (isFullscreen && fullscreenChannelPanel != null
                && fullscreenChannelPanel.getVisibility() == View.VISIBLE) {
            if (fullscreenSelectedCategory != null) {
                showFullscreenCategories();
            } else {
                hideFullscreenChannelList();
            }
        } else if (isFullscreen) {
            setFullscreen(false);
        } else {
            super.onBackPressed();
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }


    private void updateQualityButton() {
        if (qualityButton == null) return;

        if (!hasMultipleQualities) {
            qualityButton.setText("Calidad fija");
            qualityButton.setEnabled(false);
            return;
        }

        qualityButton.setEnabled(true);

        if (selectedQualityMode == 1) {
            qualityButton.setText("Calidad: HD");
        } else if (selectedQualityMode == 2) {
            qualityButton.setText("Calidad: SD");
        } else {
            qualityButton.setText("Calidad: Auto");
        }
    }

    private void createPlayer() {
        DefaultHttpDataSource.Factory httpFactory =
            new DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0")
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000)
                .setAllowCrossProtocolRedirects(true);

        DefaultMediaSourceFactory mediaSourceFactory =
            new DefaultMediaSourceFactory(this)
                .setDataSourceFactory(httpFactory);

        androidx.media3.exoplayer.DefaultLoadControl loadControl =
            new androidx.media3.exoplayer.DefaultLoadControl.Builder()
                .setBufferDurationsMs(15000, 30000, 1500, 3000)
                .build();

        player = new ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .build();

        playerView.setPlayer(player);

        player.addListener(new Player.Listener() {

            @Override
            public void onTracksChanged(
                androidx.media3.common.Tracks tracks
            ) {
                java.util.Set<Integer> videoHeights =
                    new java.util.HashSet<>();

                for (int i = 0; i < tracks.getGroups().size(); i++) {
                    androidx.media3.common.Tracks.Group group =
                        tracks.getGroups().get(i);

                    if (group.getType() ==
                        androidx.media3.common.C.TRACK_TYPE_VIDEO) {

                        for (int j = 0; j < group.length; j++) {
                            int height = group.getTrackFormat(j).height;
                            if (height > 0) videoHeights.add(height);
                        }
                    }
                }

                hasMultipleQualities = videoHeights.size() >= 2;

                if (qualityButton != null) {
                    qualityButton.setEnabled(hasMultipleQualities);
                    updateQualityButton();
                }

                android.util.Log.d(
                    "StreamHub",
                    "Resoluciones de video detectadas: " + videoHeights
                );
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Throwable cause = error;
                HttpDataSource.InvalidResponseCodeException httpError = null;

                while (cause != null) {
                    if (cause instanceof
                        HttpDataSource.InvalidResponseCodeException) {
                        httpError =
                            (HttpDataSource.InvalidResponseCodeException) cause;
                        break;
                    }
                    cause = cause.getCause();
                }

                if (httpError != null) {
                    int code = httpError.responseCode;
                    status.setText("Error HTTP " + code +
                        ": " + error.getErrorCodeName());

                    android.util.Log.e("StreamHub",
                        "Error HTTP=" + code +
                        ", tipoExoPlayer=" + error.getErrorCodeName());
                } else {
                    String causeType = error.getCause() == null
                        ? "sin causa adicional"
                        : error.getCause().getClass().getSimpleName();

                    status.setText("Error de reproducción: " +
                        error.getErrorCodeName());

                    android.util.Log.e("StreamHub",
                        "Error de reproducción; tipo=" +
                        error.getErrorCodeName() +
                        ", causa=" + causeType);
                }

                if (currentChannel == null || currentChannel.name == null || !currentChannel.name.toUpperCase(java.util.Locale.ROOT).contains("PAKA PAKA") || pakaRetryCount >= 3) {
                    playMaintenanceClip(httpError != null ? "HTTP " + httpError.responseCode : error.getErrorCodeName());
                    return;
                }
                if (error.errorCode ==
                        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW &&
                        currentChannel != null &&
                        currentChannel.name != null &&
                        currentChannel.name.toUpperCase(
                            java.util.Locale.ROOT
                        ).contains("PAKA PAKA") &&
                        player != null) {

                    if (pakaLiveWindowRecoveryCount < 3) {
                        int attempt = ++pakaLiveWindowRecoveryCount;

                        android.util.Log.w(
                            "StreamHub",
                            "Recuperación de ventana en vivo Paka Paka " +
                            attempt + "/3; conservando FFmpeg"
                        );

                        status.setText(
                            "Paka Paka: recuperando transmisión..."
                        );

                        player.seekToDefaultPosition();
                        player.prepare();
                        player.play();
                        return;
                    }
                }

                schedulePakaRetry();

            }

            @Override
            public void onMediaItemTransition(
                @androidx.annotation.Nullable MediaItem mediaItem, int reason
            ) {
                String mime = (mediaItem == null || mediaItem.localConfiguration == null)
                    ? "desconocido"
                    : mediaItem.localConfiguration.mimeType;
                android.util.Log.i("StreamHub",
                    "Cambio de medio; motivo=" + reason
                    + ", tipoMime=" + mime);
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                android.util.Log.i("StreamHub",
                    "Estado reproductor=" + state
                    + ", posicionMs=" + player.getCurrentPosition()
                    + ", duracionMs=" + player.getDuration()
                    + ", esLive=" + player.isCurrentMediaItemLive()
                    + ", esDinamico=" + player.isCurrentMediaItemDynamic()
                    + ", isPlaying=" + player.isPlaying());

                if (state == Player.STATE_BUFFERING) {
                    status.setText("Conectando con el canal...");
                } else if (state == Player.STATE_READY) {
                    status.setText("Reproduciendo");
                } else if (state == Player.STATE_ENDED) {
                    status.setText("La reproducción terminó");
                    schedulePakaRetry();
                }
            }
        });
    }



    private void hideMaintenanceVideoView() {
        if (maintenanceVideoView != null) {
            try {
                maintenanceVideoView.stopPlayback();
                maintenanceVideoView.setVisibility(View.GONE);
            } catch (Throwable ignored) {}
        }
    }

    private void playMaintenanceClip(String reason) {
        if (maintenanceActive && maintenanceVideoView != null && maintenanceVideoView.isPlaying()) {
            return;
        }
        maintenanceActive = true;
        final long gen = ++maintenanceGeneration;

        if (mainHandler != null) {
            if (pakaRetryRunnable != null) mainHandler.removeCallbacks(pakaRetryRunnable);
            mainHandler.removeCallbacksAndMessages(null);
        }

        try {
            destroyYoutubeWebView();
        } catch (Throwable ignored) {}

        if (player != null) {
            try {
                player.stop();
                player.clearMediaItems();
            } catch (Throwable ignored) {}
        }
        if (playerView != null) {
            playerView.setVisibility(View.GONE);
        }

        ViewGroup container = (playerView != null && playerView.getParent() instanceof ViewGroup)
            ? (ViewGroup) playerView.getParent()
            : null;

        if (container != null) {
            if (maintenanceVideoView == null) {
                maintenanceVideoView = new android.widget.VideoView(this);
                ViewGroup.LayoutParams lp = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                );
                container.addView(maintenanceVideoView, lp);
            }
            maintenanceVideoView.setVisibility(View.VISIBLE);
            maintenanceVideoView.bringToFront();

            android.net.Uri uri = android.net.Uri.parse(
                "android.resource://" + getPackageName() + "/" + R.raw.canalenmantenimiento);
            maintenanceVideoView.setVideoURI(uri);
            maintenanceVideoView.setOnPreparedListener(mp -> {
                mp.setLooping(true);
                mp.start();
            });
            maintenanceVideoView.setOnErrorListener((mp, what, extra) -> {
                android.util.Log.e("StreamHub", "VideoView mantenimiento error what=" + what + " extra=" + extra);
                return true;
            });
            maintenanceVideoView.start();
            android.util.Log.i("StreamHub", "playMaintenanceClip VideoView gen=" + gen + " -> " + uri + " reason=" + reason);
        }

        if (status != null) {
            String suffix = (reason == null || reason.isEmpty()) ? "" : " · " + reason;
            status.setText("Canal en mantenimiento" + suffix);
            status.bringToFront();
        }
    }
    private void schedulePakaRetry() {
        if (currentChannel == null ||
            currentChannel.name == null ||
            !currentChannel.name.toUpperCase(java.util.Locale.ROOT)
                .contains("PAKA PAKA") ||
            pakaRetryCount >= 3) {
            return;
        }

        final ChannelEntry failedChannel = currentChannel;
        final int attempt = ++pakaRetryCount;
        final int generation = pakaStartGeneration;
        long delay = attempt * 3000L;

        status.setText("Paka Paka: reconectando (" +
            attempt + "/3)...");

        android.util.Log.w("StreamHub",
            "Reinicio completo del proxy Paka Paka " +
            attempt + "/3");

        if (pakaRetryRunnable != null) {
            mainHandler.removeCallbacks(pakaRetryRunnable);
        }

        pakaRetryRunnable = () -> {
            if (player == null ||
                currentChannel != failedChannel ||
                generation != pakaStartGeneration) {
                return;
            }

            pakaRetryRunnable = null;

            if (pakaPakaProxy != null) {
                pakaPakaProxy.stop();
                pakaPakaProxy = null;
            }
            pakaPakaProxyUrl = null;

            try {
                pakaPakaProxy = new FfmpegLiveProxy(
                    MainActivity.this,
                    failedChannel.streamUrl
                );

                pakaPakaProxyUrl = pakaPakaProxy.start();

                status.setText("Reiniciando flujo Paka Paka...");

                preparePakaWhenReady(
                    failedChannel,
                    pakaPakaProxyUrl,
                    pakaPakaProxy.getPlaylistFile(),
                    generation
                );

            } catch (Exception e) {
                status.setText("Error reiniciando Paka Paka");
                android.util.Log.e(
                    "StreamHub",
                    "Error al reiniciar proxy Paka Paka",
                    e
                );
            }
        };

        mainHandler.postDelayed(pakaRetryRunnable, delay);
    }

    private boolean isInSelectedCategory(ChannelEntry channel) {
        Object selected = categorySpinner.getSelectedItem();
        return selected == null ||
            selected.toString().equals("Todas") ||
            selected.toString().equals(channel.category);
    }


    private void preparePakaWhenReady(
        ChannelEntry channel, String proxyUrl, File playlist, int generation
    ) {
        Thread previous = pakaPlaylistWaitThread;
        if (previous != null) previous.interrupt();

        pakaPlaylistWaitThread = new Thread(() -> {
            long deadline = System.currentTimeMillis() + 60000;
            boolean ready = false;

            while (!Thread.currentThread().isInterrupted()
                    && System.currentTimeMillis() < deadline) {
                try {
                    if (playlist.isFile() && playlist.length() > 0) {
                        boolean hasExtinf = false;

                        try (BufferedReader reader = new BufferedReader(
                                new InputStreamReader(
                                    new FileInputStream(playlist)))) {
                            String line;
                            while ((line = reader.readLine()) != null) {
                                line = line.trim();

                                if (line.startsWith("#EXTINF:")) {
                                    hasExtinf = true;
                                } else if (hasExtinf &&
                                        line.startsWith("seg") &&
                                        line.endsWith(".ts")) {
                                    File segment = new File(
                                        playlist.getParentFile(), line
                                    );
                                    if (segment.isFile() &&
                                            segment.length() > 0) {
                                        ready = true;
                                        break;
                                    }
                                    hasExtinf = false;
                                }
                            }
                        }
                    }

                    if (ready) break;
                    Thread.sleep(100);

                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception ignored) {
                }
            }

            final boolean playlistReady = ready;
            mainHandler.post(() -> {
                if (generation != pakaStartGeneration ||
                        currentChannel != channel ||
                        player == null ||
                        isFinishing() || isDestroyed()) {
                    return;
                }

                pakaPlaylistWaitThread = null;

                if (!playlistReady) {
                    status.setText("Paka Paka: no se generó la playlist");
                    android.util.Log.e(
                        "StreamHub",
                        "Tiempo agotado esperando playlist HLS"
                    );
                    return;
                }

                Uri uri = Uri.parse(proxyUrl);
                MediaItem item = new MediaItem.Builder()
                    .setUri(uri)
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .build();

                if (!maintenanceActive) status.setText("Reproduciendo: " + channel.name);
                player.setMediaItem(item);
                player.prepare();
                player.play();

                android.util.Log.i(
                    "StreamHub", "Playlist HLS lista; iniciando reproducción"
                );
            });
        }, "StreamHub-Paka-Playlist-Wait");

        pakaPlaylistWaitThread.start();
    }

    private void showYoutubeChannel(String channelId, String channelName) {
        if (youtubeWebView == null) {
            youtubeWebView = new WebView(this);

            WebSettings settings = youtubeWebView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setMediaPlaybackRequiresUserGesture(false);
            settings.setSupportMultipleWindows(false);

            youtubeWebView.setWebChromeClient(new WebChromeClient());
            youtubeWebView.setWebViewClient(new WebViewClient());
            youtubeWebView.setBackgroundColor(Color.BLACK);

            playerContainer.addView(youtubeWebView,
                new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            );
        }

        playerView.setVisibility(View.GONE);
        youtubeWebView.setVisibility(View.VISIBLE);

        String html =
            "<!doctype html><html><head>"
            + "<meta name='viewport' content='width=device-width,"
            + "initial-scale=1,maximum-scale=1,user-scalable=no'>"
            + "<style>html,body{margin:0;padding:0;width:100%;height:100%;"
            + "background:#000;overflow:hidden}iframe{width:100%;height:100%;"
            + "border:0}</style></head><body>"
            + "<iframe "
            + "src='https://www.youtube.com/"
            + (channelId.startsWith("VIDEO:")
                ? "embed/" + channelId.substring(6)
                : "embed/live_stream?channel=" + channelId)
            + (channelId.startsWith("VIDEO:") ? "?" : "&")
            + "autoplay=1&playsinline=1&enablejsapi=1&controls=0&fs=0"
            + "&origin=https%3A%2F%2Fstreamhub.local' "
            + "referrerpolicy='origin' "
            + "allow='autoplay; encrypted-media; picture-in-picture' "
            + "allowfullscreen></iframe></body></html>";

        status.setText("Conectando con YouTube: " + channelName);

        android.webkit.WebSettings ws = youtubeWebView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setUserAgentString("Mozilla/5.0 (Linux; Android 13; RMO-NX3) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36");
        android.webkit.CookieManager.getInstance().setAcceptCookie(true);
        android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(youtubeWebView, true);

        youtubeWebView.setWebViewClient(new android.webkit.WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(android.webkit.WebView view, android.webkit.WebResourceRequest request) {
                android.net.Uri uri = request.getUrl();
                if (uri != null && ("accounts.google.com".equals(uri.getHost()) || uri.toString().contains("consent"))) {
                    try {
                        startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, uri));
                        return true;
                    } catch (Throwable ignored) {}
                }
                return false;
            }
        });

        String watchUrl = channelId.startsWith("VIDEO:")
            ? "https://m.youtube.com/watch?v=" + channelId.substring(6)
            : "https://www.youtube.com/channel/" + channelId + "/live";
        youtubeWebView.setTag(watchUrl);

        youtubeWebView.postDelayed(() -> {
            if (youtubeWebView == null || maintenanceActive || isFinishing() || isDestroyed()) return;
            youtubeWebView.evaluateJavascript(
                "(function(){var t=(document.body&&(document.body.innerText||document.body.textContent))||'';return (t.indexOf('152')!==-1||t.indexOf('bot')!==-1||t.indexOf('Accede')!==-1||t.indexOf('no est')!==-1)?'ERR':'OK';})()",
                val -> {
                    if (youtubeWebView == null) return;
                    if (val == null || val.contains("ERR") || val.equals("null")) {
                        playMaintenanceClip("YouTube 152-4");
                    }
                }
            );
        }, 3500L);
        youtubeWebView.loadDataWithBaseURL(
            "https://www.youtube.com/",
            html.replace("https://streamhub.local", "https://www.youtube.com"),
            "text/html",
            "UTF-8",
            null
        );
    }

    private void destroyYoutubeWebView() {
        if (youtubeWebView != null) {
            youtubeWebView.stopLoading();
            youtubeWebView.loadUrl("about:blank");

            ViewGroup parent = (ViewGroup) youtubeWebView.getParent();
            if (parent != null) {
                parent.removeView(youtubeWebView);
            }

            youtubeWebView.destroy();
            youtubeWebView = null;
        }
    }

    private void updateChannelHeader() {
        if (channelHeaderLogo == null || channelHeaderTitle == null) return;

        if (currentChannel == null) {
            channelHeaderTitle.setText("Elegí un canal de la lista");
            if (fullscreenButton != null) {
                fullscreenButton.setVisibility(View.GONE);
            }
            if (liveBadgeView != null) {
                liveBadgeView.setVisibility(View.GONE);
            }
            Picasso.get().cancelRequest(channelHeaderLogo);
            channelHeaderLogo.setImageDrawable(null);
            channelHeaderTitle.setTag(null);
            return;
        }

        if (fullscreenButton != null && !isFullscreen) {
            fullscreenButton.setVisibility(View.VISIBLE);
        }
        if (liveBadgeView != null) {
            liveBadgeView.setVisibility(View.GONE);
        }
        channelHeaderTitle.setText(currentChannel.name);

        String name = currentChannel.name;
        if (name.equals(channelHeaderTitle.getTag())) return;

        channelHeaderTitle.setTag(name);
        Picasso.get().cancelRequest(channelHeaderLogo);
        channelHeaderLogo.setImageDrawable(null);

        if (currentChannel.logo != null &&
                !currentChannel.logo.trim().isEmpty()) {
            Picasso.get()
                .load(currentChannel.logo)
                .fit()
                .centerInside()
                .into(channelHeaderLogo);
        }
    }

    private void updateEpgDisplay() {
        updateChannelHeader();
        if (epgInfo == null || epgProgress == null) return;

        if (currentChannel == null) {
            epgInfo.setText("Guía de programación disponible al sintonizar");
            epgProgress.setProgress(0);
            return;
        }

        if (!EpgManager.isLoaded()) {
            String error = EpgManager.getLastError();
            epgInfo.setText(error == null
                ? "GUÍA TV · Descargando programación..."
                : "GUÍA TV · Error de descarga: " + error);
            epgProgress.setProgress(0);
            return;
        }

        EpgManager.NowNext data =
            EpgManager.getNowNext(currentChannel.name);

        if (data == null) {
            epgInfo.setText(
                "GUÍA TV · " + currentChannel.name
                + " · Sin programación disponible"
            );
            epgProgress.setProgress(0);
            return;
        }

        StringBuilder info = new StringBuilder();

        if (data.now != null) {
            info.append("AHORA  ")
                .append(EpgManager.formatTime(data.now.start))
                .append(" - ")
                .append(EpgManager.formatTime(data.now.stop))
                .append("  ")
                .append(data.now.title);

            epgProgress.setProgress(EpgManager.getProgress(data.now));
        } else {
            info.append(currentChannel.name)
                .append(" · Sin programa en emisión");
            epgProgress.setProgress(0);
        }

        if (data.next != null) {
            info.append("\nDESPUÉS  ")
                .append(EpgManager.formatTime(data.next.start))
                .append("  ")
                .append(data.next.title);
        }

        epgInfo.setText(info.toString());
    }

    private void playChannel(ChannelEntry channel) {
        int generation = ++pakaStartGeneration;

        Thread waiting = pakaPlaylistWaitThread;
        if (waiting != null) {
            waiting.interrupt();
            pakaPlaylistWaitThread = null;
        }

        if (pakaRetryRunnable != null) {
            mainHandler.removeCallbacks(pakaRetryRunnable);
            pakaRetryRunnable = null;
        }

        if (pakaPakaProxy != null) {
            pakaPakaProxy.stop();
            pakaPakaProxy = null;
        }
        pakaPakaProxyUrl = null;

        currentChannel = channel;
        updateEpgDisplay();
        pakaRetryCount = 0;
        pakaLiveWindowRecoveryCount = 0;
        maintenanceActive = false;
        maintenanceActive = false;
        hideMaintenanceVideoView();
        status.setText("Abriendo: " + channel.name);

        try {
            String channelName = channel.name == null
                ? ""
                : channel.name.trim().toUpperCase(java.util.Locale.ROOT);

            String youtubeChannelId = null;
            if (channelName.equals("TN")) {
                youtubeChannelId = "VIDEO:cb12KmMMDJA";
            } else if (channelName.equals("C5N")) {
                youtubeChannelId = "UCFgk2Q2mVO1BklRQhSv6p0w";
            } else if (channelName.equals("AMERICA TV")) {
                youtubeChannelId = null;
            } else if (channelName.equals("TV PÚBLICA") || channelName.equals("TV PUBLICA")) {
                youtubeChannelId = null;
            } else if (channelName.equals("TELEFE")) {
                youtubeChannelId = "VIDEO:3RCDaxsoR5Y";
            } else if (channelName.equals("EL TRECE") || channelName.equals("ELTRECE") || channelName.equals("CANAL 13")) {
                youtubeChannelId = null;
            } else if (channelName.equals("NET TV")) {
                youtubeChannelId = "UC8aY1r3sNj1nujEisGkxtyA";
            } else if (channelName.equals("A24")) {
                youtubeChannelId = "VIDEO:ArKbAx1K-2U";
            } else if (channelName.equals("CANAL 26")) {
                youtubeChannelId = null;
            } else if (channelName.equals("CANAL E")) {
                youtubeChannelId = "UCW53kA_WXKWVxJbpHrTOBfw";
            } else if (channelName.equals("CRONICA TV") || channelName.equals("CRÓNICA TV")) {
                youtubeChannelId = "UCT7KFGv6s2a-rh2Jq8ZdM1g";
            } else if (channelName.equals("LN+")) {
                youtubeChannelId = "VIDEO:FEWZjXJ7M0c";
            } else if (channelName.equals("EL NUEVE") || channelName.equals("CANAL 9")) {
                youtubeChannelId = "VIDEO:yGLVhAklLyM";
            }

            youtubeChannelId = null; // Desactivado: priorizar .ts/.m3u8 del M3U
            if (youtubeChannelId != null) {
                player.pause();
                player.clearMediaItems();
                showYoutubeChannel(youtubeChannelId, channel.name);
                return;
            }

            destroyYoutubeWebView();
            playerView.setVisibility(View.VISIBLE);
            if (player != null) { playerView.setPlayer(null); playerView.setPlayer(player); }

            Uri uri;

            boolean isPakaPaka = channel.name != null &&
                channel.name.toUpperCase(java.util.Locale.ROOT)
                    .contains("PAKA PAKA");

            if (isPakaPaka) {
                pakaPakaProxy = new FfmpegLiveProxy(
                    this, channel.streamUrl
                );
                pakaPakaProxyUrl = pakaPakaProxy.start();
                if (!maintenanceActive) status.setText("Esperando playlist HLS: " + channel.name);
                preparePakaWhenReady(
                    channel, pakaPakaProxyUrl,
                    pakaPakaProxy.getPlaylistFile(), generation
                );
                return;
            } else {
                uri = Uri.parse(channel.streamUrl);
            }

            MediaItem.Builder itemBuilder =
                new MediaItem.Builder().setUri(uri);

            String path = uri.getPath();
            if (path != null) {
                String lowerPath = path.toLowerCase(
                    java.util.Locale.ROOT
                );
                if (lowerPath.endsWith(".m3u8")) {
                    itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8);
                }
            }

            player.setMediaItem(itemBuilder.build());
            player.prepare();
            player.play();

        } catch (Exception e) {
            if (pakaPakaProxy != null) {
                pakaPakaProxy.stop();
                pakaPakaProxy = null;
            }
            pakaPakaProxyUrl = null;

            status.setText("No se pudo iniciar: " + e.getMessage());
            android.util.Log.e(
                "StreamHub", "No se pudo iniciar el canal", e
            );
        }
    }

    private void loadPlaylist() {
        status.setText("Cargando lista local...");

        executor.execute(() -> {
            try {
                List<Channel> loaded = CatalogLoader.loadUnifiedM3u(this);
                List<ChannelEntry> parsed = new ArrayList<>();

                for (Channel channel : loaded) {
                    parsed.add(new ChannelEntry(
                        channel.getName(),
                        channel.getCategory(),
                        channel.getLogo(),
                        channel.getStreamUrl()
                    ));
                }

                runOnUiThread(() -> {
                    allChannels.clear();
                    allChannels.addAll(parsed);
                    if (fullscreenChannelAdapter != null) {
                        fullscreenChannelAdapter.notifyDataSetChanged();
                    }
                    populateCategories();
                    filterChannels();
                    status.setText("Lista local cargada: " +
                        allChannels.size() + " canales");
                });

            } catch (Exception e) {
                android.util.Log.e("StreamHub",
                    "Error al cargar lista local", e);
                runOnUiThread(() ->
                    status.setText("Error al cargar lista local: " +
                        e.getMessage())
                );
            }
        });
    }

    private String attribute(String line, String key) {
        String marker = key + "=\"";
        int start = line.indexOf(marker);
        if (start < 0) return "";

        start += marker.length();
        int end = line.indexOf('"', start);
        if (end < 0) return "";

        return line.substring(start, end);
    }

    private void populateCategories() {
        Set<String> categories = new LinkedHashSet<>();
        categories.add("Todas");

        for (ChannelEntry channel : allChannels) {
            categories.add(channel.category);
        }

        updatingCategories = true;

        ArrayAdapter<String> adapter = new ArrayAdapter<String>(
            this, android.R.layout.simple_spinner_item,
            new ArrayList<>(categories)
        ) {
            private TextView createCategoryView(String value,
                                                boolean dropdown) {
                TextView text = new TextView(MainActivity.this);
                text.setText(value);
                text.setTextColor(Color.WHITE);
                text.setTextSize(dropdown ? 16 : 17);
                text.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                text.setGravity(Gravity.CENTER_VERTICAL);
                text.setSingleLine(true);
                text.setPadding(dp(16), dp(10), dp(16), dp(10));
                text.setMinHeight(dp(dropdown ? 54 : 58));
                text.setBackgroundColor(Color.TRANSPARENT);
                return text;
            }

            @Override
            public View getView(int position, View convertView,
                                ViewGroup parent) {
                return createCategoryView(getItem(position), false);
            }

            @Override
            public View getDropDownView(int position, View convertView,
                                        ViewGroup parent) {
                return createCategoryView(getItem(position), true);
            }
        };

        android.graphics.drawable.GradientDrawable popupBackground =
            new android.graphics.drawable.GradientDrawable();
        popupBackground.setColor(Color.rgb(16, 16, 16));
        popupBackground.setCornerRadius(dp(10));
        popupBackground.setStroke(dp(1), Color.rgb(55, 55, 55));

        categorySpinner.setPopupBackgroundDrawable(popupBackground);
        categorySpinner.setDropDownVerticalOffset(dp(4));
        categorySpinner.setAdapter(adapter);

        updatingCategories = false;
    }

    private String normalizeChannelSearch(String text) {
        if (text == null) return "";
        String normalized = java.text.Normalizer.normalize(
            text.trim().toLowerCase(java.util.Locale.ROOT),
            java.text.Normalizer.Form.NFD
        );
        return normalized.replaceAll("\\p{M}", "");
    }

    private void filterChannels() {
        String selected = categorySpinner.getSelectedItem() == null
            ? "Todas"
            : categorySpinner.getSelectedItem().toString();
        String needle = normalizeChannelSearch(channelSearchQuery);

        visibleNames.clear();

        for (ChannelEntry channel : allChannels) {
            boolean matchesCategory = selected.equals("Todas")
                || selected.equals(channel.category);
            if (!matchesCategory) continue;

            if (needle.isEmpty()
                    || normalizeChannelSearch(channel.name).contains(needle)) {
                visibleNames.add(channel.name);
            }
        }

        channelAdapter.notifyDataSetChanged();
    }

        @Override
    protected void onResume() {
        super.onResume();
        if (appUpdater != null) appUpdater.onResume();
    }

    @Override
    protected void onDestroy()
{
        if (appUpdater != null) appUpdater.destroy();

        if (introVideo != null) {
            introVideo.stopPlayback();
            introVideo = null;
        }
        introVisible = false;
        pakaStartGeneration++;

        Thread waiting = pakaPlaylistWaitThread;
        if (waiting != null) {
            waiting.interrupt();
            pakaPlaylistWaitThread = null;
        }

        if (pakaRetryRunnable != null) {
            mainHandler.removeCallbacks(pakaRetryRunnable);
            pakaRetryRunnable = null;
        }
        mainHandler.removeCallbacksAndMessages(null);

        if (pakaPakaProxy != null) {
            pakaPakaProxy.stop();
            pakaPakaProxy = null;
        }
        destroyYoutubeWebView();
        if (playerView != null) playerView.setPlayer(null);
        if (player != null) {
            player.release();
            player = null;
        }
        executor.shutdownNow();
        super.onDestroy();
    }
}
