import asyncio
import aiohttp

async def medir_url(session, url):
    inicio = asyncio.get_event_loop().time()
    try:
        async with session.get(url, timeout=2.0, headers={'User-Agent': 'VLC/3.0.18'}) as resp:
            if resp.status in [200, 302]:
                return (asyncio.get_event_loop().time() - inicio) * 1000
    except:
        pass
    return 99999

async def procesar():
    with open('lista_limpia_para_torneo.m3u', 'r', encoding='utf-8', errors='ignore') as f:
        lineas = f.readlines()

    canales_por_nombre = {}
    bloque_actual = ""

    for linea in lineas:
        lt = linea.strip()
        if lt.startswith('#EXTINF:'):
            bloque_actual = linea
        elif lt.startswith('http'):
            if bloque_actual:
                nombre = bloque_actual.split(',')[-1].strip().lower()
                if nombre not in canales_por_nombre:
                    canales_por_nombre[nombre] = []
                canales_por_nombre[nombre].append({'info': bloque_actual, 'url': lt})
            bloque_actual = ""

    print(f"Iniciando torneo de velocidad para {len(canales_por_nombre)} canales únicos...")

    connector = aiohttp.TCPConnector(limit=20)
    async with aiohttp.ClientSession(connector=connector) as session:
        lista_final = '#EXTM3U\n'
        total_guardados = 0

        for nombre, enlaces in sorted(canales_por_nombre.items()):
            tasks = [medir_url(session, e['url']) for e in enlaces]
            tiempos = await asyncio.gather(*tasks)

            for i, t in enumerate(tiempos):
                enlaces[i]['latencia'] = t

            enlaces_validos = [e for e in enlaces if e['latencia'] < 99999]
            enlaces_validos.sort(key=lambda x: x['latencia'])
            campeones = enlaces_validos[:2]

            for c in campeones:
                lista_final += c['info'] + c['url'] + '\n'
                total_guardados += 1

        with open('lista_vps_definitiva.m3u', 'w', encoding='utf-8') as f_out:
            f_out.write(lista_final)

        print(f"\n¡Torneo finalizado! Se guardaron exactamente {total_guardados} enlaces campeones en: lista_vps_definitiva.m3u")

asyncio.run(procesar())
