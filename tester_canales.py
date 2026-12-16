import urllib.request
import time
import os
import ssl

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

ruta = os.path.expanduser("~/myapp/lista_maestra.m3u")
with open(ruta, "r", encoding="utf-8", errors="ignore") as f:
    lineas = f.read().splitlines()

canales = []
nombre = ""
for linea in lineas:
    if linea.startswith("#EXTINF"):
        nombre = linea.split(",")[-1].strip()
    elif linea.startswith("http"):
        canales.append((nombre, linea))

print(f"Iniciando test de latencia para {len(canales)} canales...\n")
activos, caidos = 0, 0

for nom, url in canales:
    inicio = time.time()
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
        # Solo abrimos la conexión para comprobar latencia, sin descargar el video entero
        resp = urllib.request.urlopen(req, context=ctx, timeout=4)
        latencia = int((time.time() - inicio) * 1000)
        print(f"[OK] {latencia} ms - {nom}")
        activos += 1
        resp.close()
    except Exception:
        print(f"[CAÍDO] ------- ms - {nom}")
        caidos += 1

print("\n--- RESULTADO DEL TEST ---")
print(f"Canales online: {activos}")
print(f"Canales offline/lentos: {caidos}")
