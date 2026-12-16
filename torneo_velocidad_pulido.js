const fs = require('fs');

async function iniciarTorneo() {
    const contenido = fs.readFileSync('lista_pulida.m3u', 'utf-8');
    const lineas = contenido.split('\n');
    
    let canales = [];
    let bloqueActual = '';

    for (let i = 0; i < lineas.length; i++) {
        let linea = lineas[i].trim();
        if (linea.startsWith('#EXTINF:')) {
            bloqueActual = linea + '\n';
        } else if (linea.startsWith('http')) {
            // Extraer el nombre de la última coma
            let nombreCrudo = bloqueActual.substring(bloqueActual.lastIndexOf(',') + 1).trim().toLowerCase();
            
            // 1. Quitar todas las formas de "Argentina"
            nombreCrudo = nombreCrudo.replace(/(argentina|arg:|arg |\(argentina\)|\[argentina\])/g, '');
            // 2. Quitar rayas, barras y dos puntos sueltos
            nombreCrudo = nombreCrudo.replace(/[-\|:\[\]\(\)]/g, '');
            // 3. Quitar calidades de video (fhd, hd, sd, 4k)
            nombreCrudo = nombreCrudo.replace(/ (fhd|hd|sd|4k|1080|1080p|720|720p)$/g, '');
            // 4. Limpiar espacios extra
            let nombreLimpio = nombreCrudo.replace(/\s+/g, ' ').trim();

            canales.push({
                grupo: nombreLimpio,
                info: bloqueActual,
                url: linea,
                latencia: 99999
            });
            bloqueActual = '';
        }
    }

    console.log(`Testeando y agrupando...`);

    async function medir(canal) {
        const controller = new AbortController();
        const timeoutId = setTimeout(() => controller.abort(), 2000);
        const inicio = Date.now();
        try {
            const res = await fetch(canal.url, { method: 'GET', signal: controller.signal, headers: { 'User-Agent': 'VLC/3.0.18 LibVLC/3.0.18' } });
            controller.abort();
            clearTimeout(timeoutId);
            if (res.ok || res.status === 302) {
                canal.latencia = Date.now() - inicio;
            }
        } catch (error) {
            clearTimeout(timeoutId);
        }
    }

    const CONCURRENCIA = 15;
    let procesados = 0;
    for (let i = 0; i < canales.length; i += CONCURRENCIA) {
        const lote = canales.slice(i, i + CONCURRENCIA);
        await Promise.all(lote.map(medir));
        procesados += lote.length;
        process.stdout.write(`\rLatencia: ${procesados} / ${canales.length}`);
    }

    let grupos = {};
    canales.forEach(c => {
        if (c.latencia < 99999) {
            if (!grupos[c.grupo]) grupos[c.grupo] = [];
            grupos[c.grupo].push(c);
        }
    });

    let listaFinal = '#EXTM3U\n';
    for (let g in grupos) {
        grupos[g].sort((a, b) => a.latencia - b.latencia);
        const campeones = grupos[g].slice(0, 2);
        campeones.forEach(c => listaFinal += c.info + c.url + '\n');
    }

    fs.writeFileSync('lista_campeones_limpia.m3u', listaFinal);
    console.log(`\nLista final generada en: lista_campeones_limpia.m3u`);
}

iniciarTorneo();
