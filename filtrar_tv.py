import urllib.request, ssl

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

url = "http://23.153.217.158:8080/get.php?username=976039225tv&password=663Dd63g9b4&type=m3u_plus"
print("Descargando lista completa del proveedor...")

try:
    req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
    with urllib.request.urlopen(req, context=ctx, timeout=15) as response:
        lineas = response.read().decode("utf-8", errors="ignore").splitlines()
except Exception as e:
    print(f"Error al descargar: {e}")
    exit()

canales_tv = []
nombre_actual = ""
extinf_actual = ""

for linea in lineas:
    if linea.startswith("#EXTINF:"):
        extinf_actual = linea
        comma_idx = linea.rfind(",")
        if comma_idx != -1:
            nombre_actual = linea[comma_idx + 1:].strip()
    elif linea.startswith("http") and nombre_actual:
        # Solo nos interesan los enlaces de TV en vivo (que NO contengan /movie/ ni /series/)
        if "/movie/" not in linea and "/series/" not in linea:
            canales_tv.append((nombre_actual, extinf_actual, linea))
        nombre_actual = ""
        extinf_actual = ""

print(f"\nCanales de TV en vivo encontrados: {len(canales_tv)}")
print("\nPrimeros 30 canales disponibles en el proveedor:")
for nom, ext, link in canales_tv[:30]:
    print(f" - {nom}")

# Guardamos todos los canales de TV en vivo en un archivo temporal por si quieres usarlos
with open("canales_proveedor_crudos.m3u", "w", encoding="utf-8") as f:
    f.write("#EXTM3U\n")
    for nom, ext, link in canales_tv:
        f.write(f"{ext}\n{link}\n")

print("\n¡Se guardó 'canales_proveedor_crudos.m3u' con todos los canales de TV en vivo del proveedor!")
