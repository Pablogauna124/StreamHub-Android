package com.stream.hub;

import android.content.Context;
import android.util.Log;

import java.io.*;
import java.net.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class FfmpegLiveProxy {
    private static final String TAG = "StreamHub-FFmpeg";

    private final Context context;
    private final String sourceUrl;
    private final AtomicBoolean stopped = new AtomicBoolean(false);
    private final AtomicInteger sessionNumber = new AtomicInteger(0);

    private File outputDir;
    private ServerSocket server;
    private volatile Process process;
    private volatile HttpURLConnection connection;
    private Thread pipelineThread;
    private Thread serverThread;

    public FfmpegLiveProxy(Context context, String sourceUrl) {
        this.context = context.getApplicationContext();
        this.sourceUrl = sourceUrl;
    }

    public String start() throws Exception {
        File executable = new File(
            context.getApplicationInfo().nativeLibraryDir,
            "libstreamhubffmpeg.so"
        );

        if (!executable.exists() || !executable.canExecute()) {
            throw new IOException("No se encuentra el ejecutable FFmpeg");
        }

        outputDir = new File(
            context.getCacheDir(),
            "paka_paka_hls_" + java.util.UUID.randomUUID()
        );
        deleteContents(outputDir);
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            throw new IOException("No se pudo crear la carpeta HLS");
        }

        server = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"));

        serverThread = new Thread(this::serveRequests, "StreamHub-HLS-Server");
        serverThread.start();

        pipelineThread = new Thread(
            () -> runPipeline(executable),
            "StreamHub-HLS-Pipeline"
        );
        pipelineThread.start();

        return "http://127.0.0.1:" + server.getLocalPort() + "/index.m3u8";
    }

    public File getPlaylistFile() {
        return new File(outputDir, "index.m3u8");
    }

    private void runPipeline(File executable) {
        Process current = null;
        OutputStream ffmpegInput = null;

        try {
            File playlist = new File(outputDir, "index.m3u8");
            File segments = new File(outputDir, "seg%09d.ts");

            ProcessBuilder builder = new ProcessBuilder(
                executable.getAbsolutePath(),
                "-hide_banner", "-loglevel", "warning",
                "-fflags", "+genpts+discardcorrupt",
                "-i", "pipe:0",
                "-map", "0:v:0",
                "-map", "0:a:0?",
                "-c:v", "copy",
                "-c:a", "aac",
                "-b:a", "128k",
                "-f", "hls",
                "-hls_time", "4",
                "-hls_list_size", "8",
                "-hls_flags",
                "omit_endlist+temp_file+discont_start",
                "-hls_segment_filename", segments.getAbsolutePath(),
                playlist.getAbsolutePath()
            );

            builder.redirectOutput(new File("/dev/null"));
            current = builder.start();
            process = current;
            ffmpegInput = current.getOutputStream();

            final Process logProcess = current;
            Thread errorThread = new Thread(() -> {
                try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(logProcess.getErrorStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        Log.w(TAG, line);
                    }
                } catch (Exception ignored) {}
            }, "StreamHub-FFmpeg-Log");
            errorThread.start();

            Log.i(TAG, "Proceso FFmpeg único iniciado");

            byte[] buffer = new byte[65536];

            while (!stopped.get()) {
                HttpURLConnection conn = null;

                try {
                    // Volver siempre a la URL original para obtener
                    // una redirección y un posible token de reproducción nuevo.
                    URL requestUrl = new URL(sourceUrl);

                    for (int redirects = 0; redirects <= 5; redirects++) {
                        conn = (HttpURLConnection) requestUrl.openConnection();
                        connection = conn;

                        conn.setRequestProperty("User-Agent", "Mozilla/5.0");
                        conn.setRequestProperty("Accept", "*/*");
                        conn.setConnectTimeout(15000);
                        conn.setReadTimeout(20000);
                        conn.setInstanceFollowRedirects(false);

                        int response = conn.getResponseCode();

                        if (response == 301 || response == 302 ||
                            response == 303 || response == 307 ||
                            response == 308) {

                            String location = conn.getHeaderField("Location");
                            if (location == null || location.trim().isEmpty()) {
                                throw new IOException("Redirección sin Location");
                            }

                            if (redirects == 5) {
                                throw new IOException("Demasiadas redirecciones");
                            }

                            URL nextUrl = new URL(requestUrl, location);
                            Log.i(TAG, "Redirección HTTP " + response +
                                " hacia " + nextUrl.getHost());

                            conn.disconnect();
                            connection = null;
                            conn = null;
                            requestUrl = nextUrl;
                            continue;
                        }

                        if (response < 200 || response >= 300) {
                            throw new IOException("HTTP " + response);
                        }

                        break;
                    }

                    if (conn == null) {
                        throw new IOException("No se pudo establecer conexión");
                    }

                    Log.i(TAG, "Origen conectado; alimentando FFmpeg existente");

                    try (InputStream input = conn.getInputStream()) {
                        int count;
                        while (!stopped.get() &&
                               (count = input.read(buffer)) != -1) {
                            ffmpegInput.write(buffer, 0, count);
                        }
                    }

                    if (!stopped.get()) {
                        Log.w(TAG, "Descarga finalizada; se reconectará sin reiniciar FFmpeg");
                    }

                } catch (Exception e) {
                    if (!stopped.get()) {
                        Log.w(TAG, "Conexión interrumpida: " + e.getMessage());
                    }
                } finally {
                    if (conn != null) conn.disconnect();
                    connection = null;
                }

                if (stopped.get()) break;

                // Comprobar si FFmpeg terminó inesperadamente.
                try {
                    current.exitValue();
                    Log.e(TAG, "FFmpeg terminó; no se puede continuar la sesión");
                    break;
                } catch (IllegalThreadStateException stillRunning) {
                    // El mismo proceso sigue activo.
                }

                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }

        } catch (Exception e) {
            if (!stopped.get()) {
                Log.e(TAG, "Error en el proceso FFmpeg", e);
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
                connection = null;
            }

            if (ffmpegInput != null) {
                try {
                    ffmpegInput.close();
                } catch (Exception ignored) {}
            }

            if (current != null) {
                try {
                    if (!current.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) {
                        current.destroyForcibly();
                    }
                } catch (Exception ignored) {}

                if (process == current) process = null;
            }
        }
    }

    private void serveRequests() {
        while (!stopped.get()) {
            try {
                Socket client = server.accept();
                Thread worker = new Thread(
                    () -> handleRequest(client),
                    "StreamHub-HLS-Client"
                );
                worker.start();
            } catch (Exception e) {
                if (!stopped.get()) Log.e(TAG, "Error del servidor local", e);
            }
        }
    }

    private void handleRequest(Socket client) {
        try (Socket socket = client) {
            socket.setSoTimeout(5000);

            BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), "US-ASCII")
            );
            String request = reader.readLine();
            if (request == null) return;

            String[] parts = request.split(" ");
            if (parts.length < 2 || !parts[0].equals("GET")) {
                writeResponse(socket, "405 Method Not Allowed",
                    "text/plain", new byte[0]);
                return;
            }

            String path = parts[1];
            String name;

            if (path.equals("/index.m3u8")) {
                name = "index.m3u8";
            } else if (path.matches("/seg[0-9]+\\.ts")) {
                name = path.substring(1);
            } else {
                writeResponse(socket, "404 Not Found",
                    "text/plain", new byte[0]);
                return;
            }

            File file = new File(outputDir, name);

            if (!file.isFile()) {
                File playlist = new File(outputDir, "index.m3u8");

                Log.e(TAG, "HLS 503"
                    + " | solicitado=" + name
                    + " | ruta=" + file.getAbsolutePath()
                    + " | existe=" + file.exists()
                    + " | playlistExiste=" + playlist.exists()
                    + " | archivos="
                    + java.util.Arrays.toString(outputDir.list()));

                if (playlist.isFile()) {
                    try {
                        Log.e(TAG, "Playlist actual:\\n"
                            + new String(
                                java.nio.file.Files.readAllBytes(playlist.toPath()),
                                java.nio.charset.StandardCharsets.UTF_8
                            ));
                    } catch (Exception e) {
                        Log.e(TAG, "No se pudo leer playlist", e);
                    }
                }

                writeResponse(socket, "503 Service Unavailable",
                    "text/plain", new byte[0]);
                return;
            }

            String type = name.endsWith(".m3u8")
                ? "application/vnd.apple.mpegurl"
                : "video/mp2t";

            OutputStream out = new BufferedOutputStream(
                socket.getOutputStream()
            );

            String headers =
                "HTTP/1.1 200 OK\r\n" +
                "Content-Type: " + type + "\r\n" +
                "Content-Length: " + file.length() + "\r\n" +
                "Cache-Control: no-cache\r\n" +
                "Connection: close\r\n\r\n";

            out.write(headers.getBytes("US-ASCII"));

            try (InputStream in = new BufferedInputStream(
                new FileInputStream(file))) {
                byte[] buffer = new byte[32768];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                }
            }
            out.flush();

        } catch (Exception e) {
            if (!stopped.get()) Log.w(TAG, "Solicitud HLS: " + e.getMessage());
        }
    }

    private void writeResponse(
        Socket socket, String status, String type, byte[] body
    ) throws IOException {
        OutputStream out = socket.getOutputStream();
        String headers =
            "HTTP/1.1 " + status + "\r\n" +
            "Content-Type: " + type + "\r\n" +
            "Content-Length: " + body.length + "\r\n" +
            "Connection: close\r\n\r\n";
        out.write(headers.getBytes("US-ASCII"));
        out.write(body);
        out.flush();
    }

    private void deleteContents(File directory) {
        if (!directory.exists()) return;
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) deleteContents(file);
            file.delete();
        }
    }

    public void stop() {
        if (!stopped.compareAndSet(false, true)) return;

        if (connection != null) connection.disconnect();

        try {
            if (server != null) server.close();
        } catch (Exception ignored) {}

        Process running = process;
        if (running != null) running.destroyForcibly();
    }
}
