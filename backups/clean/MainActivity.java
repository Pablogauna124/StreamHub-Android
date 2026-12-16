package com.stream.hub;

import android.content.pm.ActivityInfo;
import android.app.AlertDialog;
import android.text.InputType;
import android.widget.Button;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.PlayerView;

import com.stream.hub.catalog.Channel;
import com.stream.hub.catalog.LocalJsonChannelProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.stream.hub.catalog.XtreamChannelProvider;

public class MainActivity extends AppCompatActivity {

    private ExoPlayer player;
    private PlayerView playerView;
    private TextView titleText;
    private TextView emptyState;
    private ListView channelList;
    private EditText searchInput;
    private Spinner categoryFilter;
    private Button xtreamButton;
    private final ExecutorService catalogExecutor =
            Executors.newSingleThreadExecutor();

    private final List<Channel> allChannels = new ArrayList<>();
    private final List<Channel> filteredChannels = new ArrayList<>();
    private ArrayAdapter<String> channelAdapter;
    private boolean isFullscreen = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        playerView = findViewById(R.id.playerView);
        titleText = findViewById(R.id.titleText);
        emptyState = findViewById(R.id.emptyState);
        channelList = findViewById(R.id.channelList);
        searchInput = findViewById(R.id.searchInput);
        categoryFilter = findViewById(R.id.categoryFilter);
        xtreamButton = findViewById(R.id.xtreamButton);

        DefaultHttpDataSource.Factory httpFactory =
                new DefaultHttpDataSource.Factory()
                        .setUserAgent("StreamHub/1.0")
                        .setAllowCrossProtocolRedirects(true);

        DefaultMediaSourceFactory mediaSourceFactory =
                new DefaultMediaSourceFactory(this)
                        .setDataSourceFactory(httpFactory);

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(mediaSourceFactory)
                .build();

        playerView.setPlayer(player);
        playerView.setFullscreenButtonClickListener(
                this::toggleFullscreen
        );

        player.addListener(new Player.Listener() {
            @Override
            public void onPlayerError(PlaybackException error) {
                Toast.makeText(
                        MainActivity.this,
                        "No se pudo reproducir el contenido.",
                        Toast.LENGTH_LONG
                ).show();
            }
        });

        channelAdapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_list_item_1,
                new ArrayList<>()
        );
        channelList.setAdapter(channelAdapter);

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(
                    CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(
                    CharSequence s, int start, int before, int count) {
                applyFilters();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        categoryFilter.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(
                            AdapterView<?> parent, View view,
                            int position, long id) {
                        applyFilters();
                    }

                    @Override
                    public void onNothingSelected(AdapterView<?> parent) {}
                }
        );

        channelList.setOnItemClickListener(
                (parent, view, position, id) -> {
                    if (position < 0 || position >= filteredChannels.size()) {
                        return;
                    }

                    Channel selected = filteredChannels.get(position);
                    titleText.setText(selected.getName());

                    Toast.makeText(
                            MainActivity.this,
                            "Canal seleccionado. Falta configurar "
                                    + "una fuente de reproducción autorizada.",
                            Toast.LENGTH_LONG
                    ).show();
                }
        );

        xtreamButton.setOnClickListener(v -> showXtreamDialog());
        titleText.setText("StreamHub");
        loadCatalog();
    }

    private void loadCatalog() {
        try {
            List<Channel> loaded =
                    new LocalJsonChannelProvider().load(this);

            allChannels.clear();

            for (Channel channel : loaded) {
                String category = channel.getCategory();
                if (category == null) {
                    category = "";
                }

                String normalized = category.trim()
                        .toLowerCase(Locale.ROOT);

                // Se ocultan estas categorías sin borrar el JSON original.
                if (normalized.equals("deportes")
                        || normalized.equals("eventos")) {
                    continue;
                }

                allChannels.add(channel);
            }

            TreeSet<String> categories = new TreeSet<>(
                    String.CASE_INSENSITIVE_ORDER
            );

            for (Channel channel : allChannels) {
                String category = channel.getCategory();
                categories.add(
                        category == null || category.trim().isEmpty()
                                ? "General" : category.trim()
                );
            }

            List<String> options = new ArrayList<>();
            options.add("Todas las categorías");
            options.addAll(categories);

            ArrayAdapter<String> categoryAdapter =
                    new ArrayAdapter<>(
                            this,
                            android.R.layout.simple_spinner_item,
                            options
                    );
            categoryAdapter.setDropDownViewResource(
                    android.R.layout.simple_spinner_dropdown_item
            );

            categoryFilter.setAdapter(categoryAdapter);
            categoryFilter.setSelection(0);

            applyFilters();

        } catch (Exception error) {
            channelList.setVisibility(View.GONE);
            emptyState.setVisibility(View.VISIBLE);
            emptyState.setText(
                    "No se pudo cargar el catálogo.\n\n"
                            + "Revisá catalogo_canales.json."
            );

            android.util.Log.e(
                    "StreamHub",
                    "Error al cargar el catálogo",
                    error
            );
        }
    }

    private void showXtreamDialog() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (20 * getResources()
                .getDisplayMetrics().density);
        form.setPadding(padding, padding, padding, 0);

        EditText serverInput = new EditText(this);
        serverInput.setSingleLine(true);
        serverInput.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_URI);
        serverInput.setHint("Servidor (http://... o https://...)");
        form.addView(serverInput);

        EditText usernameInput = new EditText(this);
        usernameInput.setSingleLine(true);
        usernameInput.setHint("Usuario");
        form.addView(usernameInput);

        EditText passwordInput = new EditText(this);
        passwordInput.setSingleLine(true);
        passwordInput.setHint("Contraseña");
        passwordInput.setInputType(
                InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(passwordInput);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Conectar proveedor Xtream")
                .setView(form)
                .setNegativeButton("Cancelar", null)
                .setPositiveButton("Cargar canales", null)
                .create();

        dialog.setOnShowListener(ignored ->
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                        .setOnClickListener(v -> {
            String server = serverInput.getText().toString().trim();
            String username = usernameInput.getText().toString().trim();
            String password = passwordInput.getText().toString();

            if (!server.startsWith("https://")
                    && !server.startsWith("http://")) {
                serverInput.setError(
                        "Ingresá una dirección que comience con http:// o https://.");
                return;
            }

            if (username.isEmpty()) {
                usernameInput.setError("Ingresá el usuario.");
                return;
            }

            if (password.isEmpty()) {
                passwordInput.setError("Ingresá la contraseña.");
                return;
            }

            dialog.dismiss();
            loadXtreamCatalog(server, username, password);
        }));

        dialog.show();
    }

    private void loadXtreamCatalog(
            String server, String username, String password) {
        xtreamButton.setEnabled(false);
        emptyState.setVisibility(View.VISIBLE);
        emptyState.setText("Conectando y cargando canales...");
        channelList.setVisibility(View.GONE);

        catalogExecutor.execute(() -> {
            try {
                List<Channel> loaded =
                        new XtreamChannelProvider(
                                server, username, password).load(this);

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;

                    xtreamButton.setEnabled(true);
                    allChannels.clear();

                    for (Channel channel : loaded) {
                        String category = channel.getCategory() == null
                                ? "" : channel.getCategory().trim();
                        String normalized =
                                category.toLowerCase(Locale.ROOT);

                        if (normalized.equals("deportes")
                                || normalized.equals("eventos")) {
                            continue;
                        }
                        allChannels.add(channel);
                    }

                    TreeSet<String> categories = new TreeSet<>(
                            String.CASE_INSENSITIVE_ORDER);

                    for (Channel channel : allChannels) {
                        String category = channel.getCategory();
                        categories.add(category == null
                                || category.trim().isEmpty()
                                ? "General" : category.trim());
                    }

                    List<String> options = new ArrayList<>();
                    options.add("Todas las categorías");
                    options.addAll(categories);

                    ArrayAdapter<String> adapter =
                            new ArrayAdapter<>(this,
                                    android.R.layout.simple_spinner_item,
                                    options);
                    adapter.setDropDownViewResource(
                            android.R.layout.simple_spinner_dropdown_item);
                    categoryFilter.setAdapter(adapter);
                    categoryFilter.setSelection(0);
                    applyFilters();

                    Toast.makeText(this,
                            "Catálogo cargado: " + allChannels.size()
                                    + " canales",
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                android.util.Log.e("StreamHub",
                        "No se pudo cargar el catálogo Xtream", error);

                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;

                    xtreamButton.setEnabled(true);
                    emptyState.setVisibility(View.VISIBLE);
                    channelList.setVisibility(View.GONE);
                    emptyState.setText(
                            "No se pudo cargar el catálogo Xtream. "
                            + "Revisá el servidor y la conexión.");
                    Toast.makeText(this,
                            "Falló la carga del catálogo Xtream.",
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void applyFilters() {
        if (channelAdapter == null || searchInput == null
                || categoryFilter == null) {
            return;
        }

        String query = searchInput.getText().toString()
                .trim().toLowerCase(Locale.ROOT);

        Object selectedItem = categoryFilter.getSelectedItem();
        String selectedCategory = selectedItem == null
                ? "Todas las categorías" : selectedItem.toString();

        filteredChannels.clear();
        channelAdapter.clear();

        for (Channel channel : allChannels) {
            String name = channel.getName() == null
                    ? "" : channel.getName();
            String category = channel.getCategory() == null
                    || channel.getCategory().trim().isEmpty()
                    ? "General" : channel.getCategory().trim();

            boolean matchesName = name.toLowerCase(Locale.ROOT)
                    .contains(query);

            boolean matchesCategory =
                    selectedCategory.equals("Todas las categorías")
                    || category.equalsIgnoreCase(selectedCategory);

            if (matchesName && matchesCategory) {
                filteredChannels.add(channel);
                channelAdapter.add(name + "\n" + category);
            }
        }

        channelAdapter.notifyDataSetChanged();

        boolean hasResults = !filteredChannels.isEmpty();
        channelList.setVisibility(hasResults ? View.VISIBLE : View.GONE);
        emptyState.setVisibility(hasResults ? View.GONE : View.VISIBLE);

        if (!hasResults) {
            emptyState.setText(
                    "No hay canales que coincidan con la búsqueda."
            );
        }
    }

    private void toggleFullscreen(boolean enterFullscreen) {
        isFullscreen = enterFullscreen;

        if (enterFullscreen) {
            setRequestedOrientation(
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            );

            titleText.setVisibility(View.GONE);
            searchInput.setVisibility(View.GONE);
            categoryFilter.setVisibility(View.GONE);
            emptyState.setVisibility(View.GONE);
            channelList.setVisibility(View.GONE);

            LinearLayout.LayoutParams params =
                    (LinearLayout.LayoutParams)
                            playerView.getLayoutParams();

            params.width = ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = ViewGroup.LayoutParams.MATCH_PARENT;
            playerView.setLayoutParams(params);

            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            );
        } else {
            setRequestedOrientation(
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            );

            titleText.setVisibility(View.VISIBLE);
            searchInput.setVisibility(View.VISIBLE);
            categoryFilter.setVisibility(View.VISIBLE);

            LinearLayout.LayoutParams params =
                    (LinearLayout.LayoutParams)
                            playerView.getLayoutParams();

            params.width = ViewGroup.LayoutParams.MATCH_PARENT;
            params.height = (int) (
                    240 * getResources()
                            .getDisplayMetrics().density
            );

            playerView.setLayoutParams(params);

            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_VISIBLE
            );

            applyFilters();
        }
    }

    @Override
    public void onBackPressed() {
        if (isFullscreen) {
            toggleFullscreen(false);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        catalogExecutor.shutdownNow();
        if (player != null) {
            player.release();
            player = null;
        }

        super.onDestroy();
    }
}
