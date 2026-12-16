import urllib.request
import os
import unicodedata
import ssl

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

def normalizar(texto):
    texto = unicodedata.normalize("NFD", texto).encode("ascii", "ignore").decode("utf8")
    texto = texto.lower().replace(" ", "").replace("-", "")
    for tag in ["hd", "fhd", "tv", "latino", "argentina", "vivo", "4k"]:
        if texto.endswith(tag): texto = texto[:-len(tag)]
    return texto

plantilla = [
    "Telefe", "El Trece", "América TV", "El Nueve", "Televisión Pública", "Net TV", "Bravo TV", "Canal de la Ciudad", "KZO",
    "TN", "C5N", "La Nación +", "A24", "Crónica TV", "Canal 26", "CNN en Español",
    "ESPN", "ESPN 2", "ESPN 3", "ESPN 4", "TyC Sports", "TyC Sports 2", "Fox Sports", "Fox Sports 2", "Fox Sports 3", "DeporTV", "El Garage TV", "Golf Channel", "ESPN Premium", "TNT Sports",
    "Star Channel", "TNT", "TNT Series", "Space", "Cinemax", "Cinecanal", "Warner Channel", "Universal TV", "Studio Universal", "Sony Channel", "AXN", "AMC", "FX", "Comedy Central", "TCM", "Europa Europa", "Volver", "Cine.ar", "DHE",
    "HBO", "HBO 2", "HBO Plus", "HBO Family", "HBO Signature", "HBO Mundi", "HBO Pop", "HBO Xtreme",
    "Universal Premiere", "Universal Cinema", "Universal Comedy", "Universal Crime", "Universal Reality",
    "Discovery Channel", "Discovery Science", "National Geographic", "History", "History 2", "Animal Planet", "Discovery Home & Health", "TLC", "Food Network", "El Gourmet", "Film & Arts", "Canal Encuentro", "Canal Rural",
    "Cartoon Network", "Discovery Kids", "Disney Channel", "Disney Junior", "Nickelodeon", "Nick Jr.", "Cartoonito", "Paka Paka", "Baby TV",
    "Quiero Música", "MTV", "HTV", "TVE", "RAI"
]

fuentes = [
    "http://201.79.43.227:8085/lista.m3u",
    "http://23.153.217.158:8080/get.php?username=976039225tv&password=663Dd63g9b4&type=m3u_plus"
]

print("Descargando listas fuente...")
base_datos = []
for url in fuentes:
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
        resp = urllib.request.urlopen(req, context=ctx, timeout=10).read().decode("utf-8", errors="ignore").splitlines()
        nombre_actual = ""
        for linea in resp:
            linea = linea.strip()
            if linea.startswith("#EXTINF:"):
                nombre_actual = linea.split(",")[-1].strip()
            elif linea.startswith("http"):
                base_datos.append((nombre_actual, linea))
    except Exception as e:
        print(f"Error descargando {url}: {e}")

salida = ["#EXTM3U\n"]
encontrados = 0
faltantes = []

for canal in plantilla:
    canal_norm = normalizar(canal)
    enlace_elegido = ""
    
    for nom, link in base_datos:
        if normalizar(nom) == canal_norm:
            enlace_elegido = link
            break
            
    if not enlace_elegido:
        for nom, link in base_datos:
            nom_norm = normalizar(nom)
            if canal_norm in nom_norm and not any(num in nom_norm and num not in canal_norm for num in ["2","3","4","plus","premium"]):
                enlace_elegido = link
                break

    if enlace_elegido:
        salida.append(f"#EXTINF:-1 tvg-logo=\"{canal}.png\",{canal}\n{enlace_elegido}\n")
        encontrados += 1
    else:
        faltantes.append(canal)

ruta_archivo = os.path.expanduser("~/myapp/lista_maestra.m3u")
with open(ruta_archivo, "w", encoding="utf-8") as f:
    f.writelines(salida)

print("\n--- RESUMEN ---")
print(f"Archivo creado en: {ruta_archivo}")
print(f"Canales encontrados: {encontrados}/{len(plantilla)}")
if faltantes:
    print(f"No se encontró enlace para: {', '.join(faltantes)}")
