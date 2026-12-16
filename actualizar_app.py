import re

path = "app/src/main/java/com/stream/hub/MainActivity.java"
with open(path, "r", encoding="utf-8") as f:
    code = f.read()

metodo_local = """    private void downloadM3U(String dummyUrl) {
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                BufferedReader reader = new BufferedReader(new InputStreamReader(getAssets().open("lista_maestra.m3u")));
                String line;
                String currentTitle = "Canal";
                String currentLogo = "";
                ArrayList<Channel> tempChannels = new ArrayList<>();

                while ((line = reader.readLine()) != null) {
                    line = line.trim();
                    if (line.startsWith("#EXTINF:")) {
                        int commaIndex = line.lastIndexOf(',');
                        if (commaIndex != -1) currentTitle = line.substring(commaIndex + 1).trim();
                        if (line.contains("tvg-logo=\\"")) {
                            int start = line.indexOf("tvg-logo=\\"") + 10;
                            int end = line.indexOf("\\\"", start);
                            if (end != -1) currentLogo = line.substring(start, end);
                        }
                    } else if (!line.startsWith("#") && !line.isEmpty()) {
                        String logoFinal = currentLogo.startsWith("http") ? currentLogo : "http://192.168.43.243:8080/logos/" + currentLogo;
                        tempChannels.add(new Channel(currentTitle, line, logoFinal));
                        currentTitle = "Canal"; currentLogo = "";
                    }
                }
                reader.close();

                runOnUiThread(() -> {
                    channelList.clear();
                    channelList.addAll(tempChannels);
                    listViewChannels.setAdapter(new ChannelAdapter());
                });
            } catch (Exception e) {
                Log.e(TAG, "Error leyendo lista interna", e);
            }
        });
    }"""

# Reemplazar el método downloadM3U completo
code_nuevo = re.sub(r"private void downloadM3U\(String m3uUrl\)\s*\{.*?\n    \}", metodo_local, code, flags=re.DOTALL)

with open(path, "w", encoding="utf-8") as f:
    f.write(code_nuevo)

print("¡MainActivity actualizado correctamente!")
