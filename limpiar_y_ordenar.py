import re

with open('lista_vps_definitiva.m3u', 'r', encoding='utf-8', errors='ignore') as f:
    lineas = f.readlines()

canales = {}
bloque_actual = ""

for linea in lineas:
    lt = linea.strip()
    if lt.startswith('#EXTINF:'):
        bloque_actual = linea
    elif lt.startswith('http'):
        if bloque_actual:
            # Extraer nombre actual
            nombre_crudo = bloque_actual.split(',')[-1].strip()
            
            # Limpieza profunda de prefijos, sufijos y basura
            nombre_limpio = re.sub(r'^(us:|usa\*\*?:|vip_br:|zcl•|dep•|arg:|lat:)', '', nombre_crudo, flags=re.IGNORECASE)
            nombre_limpio = re.sub(r'\s*\(\s*\)', '', nombre_limpio) # Quitar () vacíos
            nombre_limpio = re.sub(r'[»«\|\(\)]', '', nombre_limpio)
            nombre_limpio = re.sub(r'\b(hd|fhd|sd|4k|1080p|720p)\b', '', nombre_limpio, flags=re.IGNORECASE)
            nombre_limpio = ' '.join(nombre_limpio.split()).title() # Formato Prolijo

            if not nombre_limpio:
                nombre_limpio = "Canal Desconocido"

            # Reconstruir bloque EXTINF limpio
            extinf_limpio = bloque_actual.rsplit(',', 1)[0] + ', ' + nombre_limpio + '\n'
            
            # Clave única para evitar duplicados exactos
            clave = nombre_limpio.lower()
            if clave not in canales:
                canales[clave] = []
            canales[clave].append(extinf_limpio + linea + ('\n' if not linea.endswith('\n') else ''))
            
        bloque_actual = ""

# Guardar la lista limpia agrupada
with open('lista_limpia_para_torneo.m3u', 'w', encoding='utf-8') as f_out:
    f_out.write('#EXTM3U\n')
    for k in sorted(canales.keys()):
        for item in canales[k]:
            f_out.write(item)

print("¡Limpieza de nombres completada con éxito!")
