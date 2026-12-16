import urllib.request, os, time, unicodedata, ssl
from concurrent.futures import ThreadPoolExecutor

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

caidos = [
    "Televisión Pública", "Bravo TV", "La Nación +", 
    "TyC Sports 2", "Discovery Home & Health", 
    "Canal Encuentro", "Disney Junior"
]

def normalizar(texto):
    t = unicodedata.normalize("NFD", texto).encode("ascii", "ignore").decode("utf8").lower()
    t = t.replace(" ", "").replace("-", "").replace(".", "").replace("+", "plus")
    for tag in ["hd", "fhd", "tv", "latino", "argentina", "vivo", "4k", "1080p"]:
        if t.endswith(tag): t = t[:-len(tag)]
    return t

url_remota = "http://23.153.217.158:8080/get.php?username=976039225tv&password=663Dd63g9b4&type=m3u_plus"

print(f"Descargando lista externa para buscar los {len(caidos)} canales...")
try:
    req = urllib.request.Request(url_remota, headers={"User-Agent": "VLC/3.0.18"})
    resp = urllib.request.urlopen(req, context=ctx, timeout=15).read().decode("utf-8", errors="ignore").splitlines()
except Exception as e:
    print(f"Error descargando la lista: {e}")
    exit()

pool_enlaces = {}
nombre_actual = ""
for linea in resp:
    if linea.startswith("#EXTINF:"):
        nombre_actual = linea.split(",")[-1].strip()
    elif linea.startswith("http") and nombre_actual:
        n_norm = normalizar(nombre_actual)
        if n_norm not in pool_enlaces: pool_enlaces[n_norm] = set()
        pool_enlaces[n_norm].add(linea)
        nombre_actual = ""

print("Probando velocidad de los candidatos encontrados (máximo 2 segundos)...")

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
    
    # Búsqueda que contempla palabras sueltas por si el nombre está invertido o con texto extra
    palabras_clave = [p for p in c_norm.split() if len(p) > 2]
    
    for nombre_pool, urls in pool_enlaces.items():
        if c_norm in nombre_pool or (palabras_clave and all(p in nombre_pool for p in palabras_clave)):
            invalido = False
            for num in ["2", "3", "4"]:
                if num in nombre_pool and num not in c_norm: invalido = True
            if not invalido:
                candidatos.update(urls)

    candidatos = list(candidatos)[:15]
    mejor_url, mejor_lat = "", 9999
    
    if candidatos:
        with ThreadPoolExecutor(max_workers=15) as executor:
            for url, lat in executor.map(probar_enlace, candidatos):
                if lat < mejor_lat: mejor_lat, mejor_url = lat, url
                    
    if mejor_url and mejor_lat < 9999:
        nuevos_enlaces.append(f"#EXTINF:-1 tvg-logo=\"{canal}.png\",{canal}\n{mejor_url}\n")
        print(f"[RESCATADO] {mejor_lat} ms - {canal}")
    else:
        print(f"[CAÍDO] ------- ms - {canal} (Sin enlace rápido en esta lista)")

if nuevos_enlaces:
    with open(os.path.expanduser("~/myapp/lista_maestra.m3u"), "a", encoding="utf-8") as f:
        f.writelines(nuevos_enlaces)
    print(f"\nÉxito: {len(nuevos_enlaces)} canales rescatados e inyectados al final de lista_maestra.m3u")
