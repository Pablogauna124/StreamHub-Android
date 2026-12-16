import re

with open('lista_oficial_limpia.m3u', 'r', encoding='utf-8', errors='ignore') as f1:
    l1 = f1.readlines()

with open('lista_vps_definitiva.m3u', 'r', encoding='utf-8', errors='ignore') as f2:
    l2 = f2.readlines()

canales = {}
bloque_actual = ""

for linea in l1 + l2:
    linea_t = linea.strip()
    if linea_t.startswith('#EXTINF:'):
        bloque_actual = linea
    elif linea_t.startswith('http'):
        if bloque_actual:
            nombre_crudo = bloque_actual.split(',')[-1].strip()
            clave = re.sub(r'\b(hd|fhd|sd|4k|1080p|720p)\b', '', nombre_crudo, flags=re.IGNORECASE)
            clave = re.sub(r'[»«\|\(\)]', '', clave)
            clave = ' '.join(clave.lower().split())
            
            if clave and clave not in canales:
                canales[clave] = bloque_actual + linea + ('\n' if not linea.endswith('\n') else '')
        bloque_actual = ""

keys_ordenadas = sorted(canales.keys())
with open('lista_vps_definitiva.m3u', 'w', encoding='utf-8') as f_out:
    f_out.write('#EXTM3U\n')
    for k in keys_ordenadas:
        f_out.write(canales[k])

print(f"¡Fusión completada con Python! Total de canales: {len(keys_ordenadas)}")
