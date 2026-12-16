import urllib.request, os, time, unicodedata, ssl
from concurrent.futures import ThreadPoolExecutor

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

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

def normalizar(texto):
    t = unicodedata.normalize("NFD", texto).encode("ascii", "ignore").decode("utf8").lower()
    t = t.replace(" ", "").replace("-", "").replace(".", "")
    for tag in ["hd", "fhd", "tv", "latino", "argentina", "vivo", "4k", "1080p"]:
        if t.endswith(tag): t = t[:-len(tag)]
    return t

carpetas = [
    os.path.expanduser("~"), os.path.expanduser("~/myapp"),
    os.path.expanduser("~/Descargas"), os.path.expanduser("~/OwnTV"),
    os.path.expanduser("~/heartfelt-helpers")
]

print("1. Extrayendo enlaces de tus carpetas al instante...")
pool_enlaces = {}
for c in carpetas:
    if not os.path.exists(c): continue
    for f in os.listdir(c):
        if f.endswith(".m3u") and f != "lista_maestra.m3u":
            try:
                with open(os.path.join(c, f), "r", encoding="utf-8", errors="ignore") as file:
                    lines = file.read().splitlines()
                    nombre_actual = ""
                    for linea in lines:
                        if linea.startswith("#EXTINF:"):
                            nombre_actual = linea.split(",")[-1].strip()
                        elif linea.startswith("http") and nombre_actual:
                            n_norm = normalizar(nombre_actual)
                            if n_norm not in pool_enlaces: pool_enlaces[n_norm] = set()
                            pool_enlaces[n_norm].add(linea)
                            nombre_actual = ""
            except: pass

print("2. Probando velocidad de transmisión (máximo 2 segundos de espera)...")
def probar_enlace(url):
    inicio = time.time()
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
        urllib.request.urlopen(req, context=ctx, timeout=2.0).close()
        return (url, int((time.time() - inicio) * 1000))
    except: return (url, 9999)

salida = ["#EXTM3U\n"]
activos, caidos = 0, 0

for canal in plantilla:
    c_norm = normalizar(canal)
    candidatos = set()
    for nombre_pool, urls in pool_enlaces.items():
        if c_norm in nombre_pool:
            if not any(num in nombre_pool and num not in c_norm for num in ["2", "3", "4", "plus", "premium", "extra", "max"]):
                candidatos.update(urls)
    
    candidatos = list(candidatos)[:15] # Prueba hasta 15 enlaces distintos por canal
    mejor_url, mejor_lat = "", 9999
    
    if candidatos:
        with ThreadPoolExecutor(max_workers=15) as executor:
            for url, lat in executor.map(probar_enlace, candidatos):
                if lat < mejor_lat: mejor_lat, mejor_url = lat, url
                    
    if mejor_url and mejor_lat < 9999:
        salida.append(f"#EXTINF:-1 tvg-logo=\"{canal}.png\",{canal}\n{mejor_url}\n")
        print(f"[RÁPIDO] {mejor_lat} ms - {canal}")
        activos += 1
    else:
        print(f"[CAÍDO] ------- ms - {canal}")
        caidos += 1

with open(os.path.expanduser("~/myapp/lista_maestra.m3u"), "w", encoding="utf-8") as f:
    f.writelines(salida)

print(f"\n--- RESULTADO --- \nCanales veloces: {activos} \nSin enlaces sanos: {caidos}")
