import urllib.request, ssl, time
from concurrent.futures import ThreadPoolExecutor

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

print("Leyendo lista maestra local...")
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

total = len(canales)
print(f"Analizando {total} canales en paralelo (esto tomará unos segundos)...")

def probar_canal(item):
    nombre, extinf, url = item
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
        with urllib.request.urlopen(req, context=ctx, timeout=3) as resp:
            chunk = resp.read(512)
            if chunk:
                return (True, nombre, extinf, url)
    except:
        pass
    return (False, nombre, extinf, url)

working = []
with ThreadPoolExecutor(max_workers=50) as executor:
    resultados = list(executor.map(probar_canal, canales))

for exito, nombre, extinf, url in resultados:
    if exito:
        working.append((extinf, url))

print(f"\n[RESULTADO] Canales operativos: {len(working)} de {total}")

# Guardar la lista limpia localmente
with open("lista_maestra.m3u", "w", encoding="utf-8") as f:
    f.write("#EXTM3U\n")
    for extinf, url in working:
        f.write(f"{extinf}\n{url}\n")
print("¡Archivo 'lista_maestra.m3u' depurado con éxito!")
