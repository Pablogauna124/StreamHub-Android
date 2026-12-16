import urllib.request, ssl, time
from concurrent.futures import ThreadPoolExecutor

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

url_lista = "http://201.79.43.227/lista_maestra.m3u"
print(f"Descargando lista maestra desde el VPS...")

try:
    req = urllib.request.Request(url_lista, headers={"User-Agent": "VLC/3.0.18"})
    with urllib.request.urlopen(req, context=ctx, timeout=5) as response:
        lineas = response.read().decode("utf-8", errors="ignore").splitlines()
except Exception as e:
    print(f"Error al descargar la lista: {e}")
    exit()

canales = []
nombre_actual = ""
extinf_actual = ""
for linea in lineas:
    if linea.startswith("#EXTINF:"):
        extinf_actual = linea
        comma_idx = linea.rfind(",")
        if comma_idx != -1:
            nombre_actual = linea[comma_idx + 1:].strip()
    elif linea.startswith("http") and nombre_actual:
        canales.append((nombre_actual, extinf_actual, linea))
        nombre_actual = ""
        extinf_actual = ""

print(f"Analizando {len(canales)} canales en paralelo...\n")

def probar_canal(item):
    nombre, extinf, url = item
    inicio = time.time()
    try:
        req_c = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
        with urllib.request.urlopen(req_c, context=ctx, timeout=3.5) as resp:
            chunk = resp.read(512)
            if chunk:
                latencia = int((time.time() - inicio) * 1000)
                return (True, nombre, extinf, url, latencia)
    except:
        pass
    return (False, nombre, extinf, url, 0)

working = []
failed = []

with ThreadPoolExecutor(max_workers=20) as executor:
    resultados = list(executor.map(probar_canal, canales))

for exito, nombre, extinf, url, latencia in resultados:
    if exito:
        print(f"[FUNCIONA] {latencia} ms -> {nombre}")
        working.append((extinf, url))
    else:
        print(f"[FALLA] ❌ -> {nombre}")
        failed.append(nombre)

print("\n" + "="*40)
print(f"📊 RESUMEN DE LA PRUEBA:")
print(f"✅ Canales operativos: {len(working)}")
print(f"❌ Canales caídos/fallidos: {len(failed)}")
print("="*40)

if working:
    with open("lista_activa.m3u", "w", encoding="utf-8") as f:
        f.write("#EXTM3U\n")
        for extinf, url in working:
            f.write(f"{extinf}\n{url}\n")
    print("\n¡Se ha guardado un archivo limpio 'lista_activa.m3u' con solo los canales que funcionan!")
