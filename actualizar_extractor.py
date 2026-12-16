import re

path = "app/src/main/java/com/stream/hub/MainActivity.java"
with open(path, "r", encoding="utf-8") as f:
    code = f.read()

# Buscamos el bloque donde se crea el MediaItem y aseguramos que use el MimeType HLS explícito
viejo_media_item = """                runOnUiThread(() -> {
                    MediaItem mediaItem = new MediaItem.Builder()
                            .setUri(channel.url)
                            .setMediaId(channel.name)
                            .setMimeType(mimeType)
                            .build();
                    player.setMediaItem(mediaItem);
                    player.prepare();
                    player.play();
                });"""

nuevo_media_item = """                runOnUiThread(() -> {
                    // Forzar el tipo HLS para evitar errores de extractores en transmisiones en vivo
                    MediaItem mediaItem = new MediaItem.Builder()
                            .setUri(android.net.Uri.parse(channel.url))
                            .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
                            .build();
                    player.setMediaItem(mediaItem);
                    player.prepare();
                    player.play();
                });"""

if viejo_media_item in code:
    code = code.replace(viejo_media_item, nuevo_media_item)
else:
    # Si hay ligeras variaciones, reemplazamos por expresión regular el bloque de MediaItem
    code = re.sub(r"MediaItem mediaItem = new MediaItem\.Builder\(\).*?player\.play\(\);\s*\}\);", nuevo_media_item, code, flags=re.DOTALL)

with open(path, "w", encoding="utf-8") as f:
    f.write(code)

print("¡Extractor HLS forzado correctamente en MainActivity.java!")
