import urllib.request, ssl, time

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE

entrada = "/home/pablo/myapp/lista_maestra.m3u"
salida = "/home/pablo/myapp/lista_ultra_rapida.m3u"

print(f"Leyendo {entrada}...")
with open(entrada, "r", encoding="utf-8", errors="ignore") as f:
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

print(f"Probando {len(canales)} canales de a uno (Límite: 2.5s)...\n")

canales_ok = []

with open(salida, "w", encoding="utf-8") as f_out:
    f_out.write("#EXTM3U\n")
    
    for i, (nombre, extinf, url) in enumerate(canales, 1):
        print(f"[{i}/{len(canales)}] {nombre[:40]:<40} -> ", end="", flush=True) 
        inicio = time.time()
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "VLC/3.0.18"})
            with urllib.request.urlopen(req, context=ctx, timeout=2.5) as resp:
                chunk = resp.read(512)
                latencia = time.time() - inicio
                if chunk and latencia < 2.5:
                    print(f"OK ({latencia:.2f} s)")
                    canales_ok.append((nombre, extinf, url, latencia))
                    f_out.write(f"{extinf}\n{url}\n")
                    f_out.flush()
                else:
                    print(f"Lento ({latencia:.2f} s)")
        except Exception:
            print("Falló o Descartado (> 2.5 s)")
        
        time.sleep(0.5)

print(f"\n[RESULTADO] Pasaron la prueba de velocidad: {len(canales_ok)} de {len(canales)}")
print(f"Guardado en '{salida}'.")
