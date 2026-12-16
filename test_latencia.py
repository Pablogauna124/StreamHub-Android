import urllib.request, ssl, time
from concurrent.futures import ThreadPoolExecutor

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

print("Leyendo lista_maestra.m3u...")
with open("lista_maestra.m3u", "r", encoding="utf-8", errors="ignore") as f:
    lineas = f.readlines()

canales = []
nombre_actual = ""
extinf_actual = ""

for linea in lineas:
    linea = linea.strip()
    if linea.startswith("#EXTINF:"):
        extinf_actual = linea
        comma_idx = linea.rfind(",")
        if comma_idx != -1:
            nombre_actual = linea[comma_idx + 1:].strip()
    elif linea.startswith("http") and nombre_actual:
        canales.append((nombre_actual, extinf_actual, linea))
        nombre_actual = ""
        extinf_actual = ""

print(f"Probando latencia estricta (< 2.5s) en {len(canales)} canales...")

def probar_latencia(item):
    nombre, extinf, url = item
    inicio = time.time()
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
        # Forzamos que se corte la conexión si tarda más de 2.5s en responder
        with urllib.request.urlopen(req, context=ctx, timeout=2.5) as resp:
            chunk = resp.read(512)
            latencia = time.time() - inicio
            if chunk and latencia < 2.5:
                return (True, nombre, extinf, url, latencia)
    except Exception:
        pass
    return (False, None, None, None, None)

canales_ok = []
# 10 hilos simultáneos para ir rápido pero no activar el bloqueo anti-DDoS del servidor
with ThreadPoolExecutor(max_workers=10) as executor:
    resultados = executor.map(probar_latencia, canales)
    
for res in resultados:
    if res[0]:
        canales_ok.append(res)

print(f"\n[RESULTADO] Pasaron la prueba de velocidad: {len(canales_ok)} de {len(canales)}")

with open("lista_ultra_rapida.m3u", "w", encoding="utf-8") as f:
    f.write("#EXTM3U\n")
    for _, nombre, extinf, url, lat in canales_ok:
        f.write(f"{extinf}\n{url}\n")

print("Guardado en 'lista_ultra_rapida.m3u'.")
