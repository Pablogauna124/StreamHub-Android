import urllib.request, ssl

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

url = "http://23.153.217.158:8080/get.php?username=976039225tv&password=663Dd63g9b4&type=m3u_plus"
print("Descargando y filtrando la lista principal...")

try:
    req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
    with urllib.request.urlopen(req, context=ctx, timeout=20) as resp:
        lineas = resp.read().decode("utf-8", errors="ignore").splitlines()
except Exception as e:
    print(f"Error: {e}")
    exit()

# Categorías que queremos conservar para una experiencia de TV limpia y fluida
categorias_permitidas = [
    "→ ARGENTINA ←",
    "→ URUGUAY ←",
    "→ CHILE ←",
    "→ DEPORTES LATINOS ←",
    "→ NOTICIAS ←",
    "→ INFANTILES ←",
    "→ ENTRETENIMIENTO ←",
    "→ ESPAÑA DEPORTES ←",
    "→ ESPAÑA LA LIGA ←",
    "→ EVENTOS DISNEY+ ←"
]

nueva_lista = ["#EXTM3U\n"]
guardar_canal = False
contador = 0

for linea in lineas:
    if linea.startswith("#EXTINF:"):
        guardar_canal = False
        # Revisar si pertenece a una de nuestras categorías permitidas
        if any(cat in linea for cat in categorias_permitidas):
            guardar_canal = True
            extinf_actual = linea
    elif linea.startswith("http") and guardar_canal:
        nueva_lista.append(f"{extinf_actual}\n{linea}\n")
        contador += 1
        guardar_canal = False

with open("lista_maestra_optimizada.m3u", "w", encoding="utf-8") as f:
    f.writelines(nueva_lista)

print(f"\n¡Listo! Se filtraron {contador} canales esenciales.")
