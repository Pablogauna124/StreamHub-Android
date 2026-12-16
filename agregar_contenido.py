import re

# 1. Cargar la lista limpia actual
with open('lista_oficial_limpia.m3u', 'r', encoding='utf-8', errors='ignore') as f:
    lineas_limpias = f.readlines()

canales = {}
bloque_actual = ""

for linea in lineas_limpias:
    lt = linea.strip()
    if lt.startswith('#EXTINF:'):
        bloque_actual = linea
    elif lt.startswith('http'):
        if bloque_actual:
            nombre = bloque_actual.split(',')[-1].strip().lower()
            if nombre not in canales:
                canales[nombre] = bloque_actual + linea + ('\n' if not linea.endswith('\n') else '')
        bloque_actual = ""

# 2. Palabras clave de cine, series e infantiles que queremos sumar
palabras_clave = [
    'cartoon', 'disney', 'nickelodeon', 'nick', 'boomerang', 'tooncast', 'discovery kids', 'cartoonito',
    'cinemax', 'hbo', 'universal', 'tnt', 'space', 'axn', 'warner', 'sony', 'paramount', 'fx', 'amc', 'studio universal', 'syfy', 'golden'
]

# 3. Leer la lista gigante original para rescatar estos canales
with open('lista_espectacular.m3u', 'r', encoding='utf-8', errors='ignore') as f:
    lineas_gigantes = f.readlines()

bloque_actual = ""
agregados = 0

for linea in lineas_gigantes:
    lt = linea.strip()
    if lt.startswith('#EXTINF:'):
        bloque_actual = linea
    elif lt.startswith('http'):
        if bloque_actual:
            nombre_crudo = bloque_actual.split(',')[-1].strip()
            nombre_lower = nombre_crudo.lower()
            
            # Verificar si es un canal buscado y no es de un país prohibido
            es_interes = any(kw in nombre_lower for kw in palabras_clave)
            pais_prohibido = any(p in nombre_lower for p in ['(pe)', '(mx)', '(es)', '(ecu)'])
            
            if es_interes and not pais_prohibido:
                clave = re.sub(r'\b(hd|fhd|sd|4k|1080p|720p)\b', '', nombre_crudo, flags=re.IGNORECASE)
                clave = ' '.join(clave.lower().split())
                
                if clave not in canales:
                    # Limpiar un poco el nombre al agregarlo
                    nombre_limpio = re.sub(r'\b(hd|fhd|sd|4k|1080p|720p)\b', '', nombre_crudo, flags=re.IGNORECASE).strip()
                    extinf_limpio = bloque_actual.rsplit(',', 1)[0] + ', ' + nombre_limpio + '\n'
                    canales[clave] = extinf_limpio + linea + ('\n' if not linea.endswith('\n') else '')
                    agregados += 1
        bloque_actual = ""

keys_ordenadas = sorted(canales.keys())
with open('lista_vps_definitiva.m3u', 'w', encoding='utf-8') as f_out:
    f_out.write('#EXTM3U\n')
    for k in keys_ordenadas:
        f_out.write(canales[k])

print(f"¡Listo! Se sumaron {agregados} canales nuevos. Total en la lista definitiva: {len(keys_ordenadas)}")
