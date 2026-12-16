import urllib.request, ssl

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

url = "http://23.153.217.158:8080/get.php?username=976039225tv&password=663Dd63g9b4&type=m3u_plus"
print("Descargando lista del proveedor...")

try:
    req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
    with urllib.request.urlopen(req, context=ctx, timeout=15) as response:
        lineas = response.read().decode("utf-8", errors="ignore").splitlines()
except Exception as e:
    print(f"Error al descargar: {e}")
    exit()

print(f"Total de líneas descargadas: {len(lineas)}")

# Buscamos canales con nombres raros, símbolos o variantes especiales
candidatos = []
nombre_actual = ""
extinf_actual = ""

for linea in lineas:
    if linea.startswith("#EXTINF:"):
        extinf_actual = linea
        comma_idx = linea.rfind(",")
        if comma_idx != -1:
            nombre_actual = linea[comma_idx + 1:].strip()
    elif linea.startswith("http") and nombre_actual:
        # Usamos 'symbol' correctamente para evitar el error
        if any(symbol in nombre_actual for symbol in ["•", "»", "«", "|", "2", "FHD", "HD"]):
            candidatos.append((nombre_actual, extinf_actual, linea))
        nombre_actual = ""
        extinf_actual = ""

print(f"\nCanales con formato especial encontrados: {len(candidatos)}")
for nom, ext, link in candidatos[:20]:  # Muestra los primeros 20
    print(f" - {nom}\n   {link}")

