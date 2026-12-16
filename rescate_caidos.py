import urllib.request, os, time, unicodedata, ssl
from concurrent.futures import ThreadPoolExecutor

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

# Solo los 7 caídos
caidos = [
    "Televisión Pública", "Bravo TV", "La Nación +", 
    "TyC Sports 2", "Discovery Home & Health", 
    "Canal Encuentro", "Disney Junior"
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

print("Buscando con red más amplia para los 7 canales caídos...")
pool_enlaces = {}
for c in carpetas:
    if not os.path.exists(c): continue
    for f in os.listdir(c):
        if f.endswith(".m3u"):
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

def probar_enlace(url):
    inicio = time.time()
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
        urllib.request.urlopen(req, context=ctx, timeout=2.0).close()
        return (url, int((time.time() - inicio) * 1000))
    except: return (url, 9999)

nuevos_enlaces = []

for canal in caidos:
    c_norm = normalizar(canal)
    candidatos = set()
    
    # Búsqueda más agresiva (busca palabras sueltas)
    palabras_clave = [p for p in c_norm.replace("+", "plus").split() if len(p) > 2]
    
    for nombre_pool, urls in pool_enlaces.items():
        if c_norm in nombre_pool or (palabras_clave and all(p in nombre_pool for p in palabras_clave)):
            # Proteger canales hermanos (ej. TyC Sports 2 vs TyC Sports 3)
            invalido = False
            for num in ["2", "3", "4"]:
                if num in nombre_pool and num not in c_norm: invalido = True
            if not invalido:
                candidatos.update(urls)

    candidatos = list(candidatos)[:20]
    mejor_url, mejor_lat = "", 9999
    
    if candidatos:
        with ThreadPoolExecutor(max_workers=20) as executor:
            for url, lat in executor.map(probar_enlace, candidatos):
                if lat < mejor_lat: mejor_lat, mejor_url = lat, url
                    
    if mejor_url and mejor_lat < 9999:
        nuevos_enlaces.append(f"#EXTINF:-1 tvg-logo=\"{canal}.png\",{canal}\n{mejor_url}\n")
        print(f"[RESCATADO] {mejor_lat} ms - {canal}")
    else:
        print(f"[AÚN CAÍDO] - {canal}")

if nuevos_enlaces:
    with open(os.path.expanduser("~/myapp/lista_maestra.m3u"), "a", encoding="utf-8") as f:
        f.writelines(nuevos_enlaces)
    print("\nCanales rescatados añadidos a lista_maestra.m3u")
