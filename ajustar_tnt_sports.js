const fs = require('fs');

const contenido = fs.readFileSync('lista_vps_definitiva.m3u', 'utf-8');
const lineas = contenido.split('\n');

let canales = [];
let bloqueActual = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea + '\n';
    } else if (linea.startsWith('http')) {
        if (bloqueActual) {
            let nombreCrudo = bloqueActual.substring(bloqueActual.lastIndexOf(',') + 1).trim();
            let nombreLower = nombreCrudo.toLowerCase();

            // Si es cualquier variante de TNT Sports, unificarlo bajo un solo nombre base
            let nombreLimpio = nombreCrudo;
            if (nombreLower.includes('tnt sports')) {
                nombreLimpio = 'TNT Sports';
            } else {
                // Limpieza general para los demás canales
                nombreLimpio = nombreCrudo
                    .replace(/^(c\/s•|zcl•|dep•|fcl•|arg:|lat:|inf•|[a-zA-Z0-9_]+:)/gi, '')
                    .replace(/[»«\|\(\)]/g, '')
                    .replace(/\b(hd|fhd|sd|4k|1080p|720p)\b/gi, '')
                    .replace(/\s+/g, ' ')
                    .trim();
            }

            canales.push({
                grupo: nombreLimpio.toLowerCase(),
                info: bloqueActual.replace(nombreCrudo, nombreLimpio),
                url: linea,
                latencia: 99999
            });
        }
        bloqueActual = '';
    }
}

console.log(`Evaluando ${canales.length} canales (unificando variantes de TNT Sports)... Midiendo velocidad...`);

async function medir(canal) {
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), 2000);
    const inicio = Date.now();
    try {
        const res = await fetch(canal.url, { method: 'GET', signal: controller.signal, headers: { 'User-Agent': 'VLC/3.0.18 LibVLC/3.0.18' } });
        controller.abort();
        clearTimeout(timeoutId);
        if (res.ok || res.status === 302) canal.latencia = Date.now() - inicio;
    } catch (error) {
        clearTimeout(timeoutId);
    }
}

async function ejecutar() {
    const CONCURRENCIA = 15;
    let procesados = 0;
    for (let i = 0; i < canales.length; i += CONCURRENCIA) {
        const lote = canales.slice(i, i + CONCURRENCIA);
        await Promise.all(lote.map(medir));
        procesados += lote.length;
        process.stdout.write(`\rProgreso: ${procesados} / ${canales.length}`);
    }

    let grupos = {};
    canales.forEach(c => {
        if (c.latencia < 99999) {
            if (!grupos[c.grupo]) grupos[c.grupo] = [];
            grupos[c.grupo].push(c);
        }
    });

    let listaFinal = '#EXTM3U\n';
    let totalGuardados = 0;
    const gruposOrdenados = Object.keys(grupos).sort();

    for (let g of gruposOrdenados) {
        grupos[g].sort((a, b) => a.latencia - b.latencia);
        const campeones = grupos[g].slice(0, 2); // Estrictamente los 2 mejores
        campeones.forEach(c => {
            listaFinal += c.info + c.url + '\n';
            totalGuardados++;
        });
    }

    fs.writeFileSync('lista_vps_definitiva.m3u', listaFinal);
    console.log(`\n\n¡Listo! Se guardaron exactamente ${totalGuardados} enlaces campeones en: lista_vps_definitiva.m3u`);
}

ejecutar();
