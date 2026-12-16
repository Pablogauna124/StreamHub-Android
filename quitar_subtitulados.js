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

            // Descartar si incluye la palabra subtitulado
            let esSubtitulado = nombreLower.includes('subtitulado') || nombreLower.includes('sub');

            if (!esSubtitulado) {
                // Normalización de nombres (sin números ni sufijos)
                let nombreLimpio = nombreLower
                    .replace(/\b(1|2|3|4|5|6|7|8|9|10)\b/g, '')
                    .replace(/\b(east|west|lat|latino|este|oeste)\b/g, '')
                    .replace(/[^a-z0-9 ]/g, ' ')
                    .replace(/\s+/g, ' ')
                    .trim();

                // Mapeo maestro de unificación
                if (nombreLimpio.startsWith('space')) nombreLimpio = 'Space';
                else if (nombreLimpio.startsWith('hbo')) {
                    if (nombreLimpio.includes('family')) nombreLimpio = 'HBO Family';
                    else if (nombreLimpio.includes('signature')) nombreLimpio = 'HBO Signature';
                    else if (nombreLimpio.includes('pop')) nombreLimpio = 'HBO Pop';
                    else if (nombreLimpio.includes('xtreme')) nombreLimpio = 'HBO Xtreme';
                    else if (nombreLimpio.includes('plus')) nombreLimpio = 'HBO Plus';
                    else nombreLimpio = 'HBO';
                }
                else if (nombreLimpio.startsWith('tnt sports')) nombreLimpio = 'TNT Sports';
                else if (nombreLimpio.startsWith('tnt series')) nombreLimpio = 'TNT Series';
                else if (nombreLimpio.startsWith('tnt')) nombreLimpio = 'TNT';
                else if (nombreLimpio.startsWith('discovery kids')) nombreLimpio = 'Discovery Kids';
                else if (nombreLimpio.includes('discovery h&h') || nombreLimpio.includes('discovery home')) nombreLimpio = 'Discovery Home & Health';
                else if (nombreLimpio.startsWith('discovery')) nombreLimpio = 'Discovery Channel';
                else if (nombreLimpio.startsWith('axn')) nombreLimpio = 'AXN';
                else if (nombreLimpio.startsWith('cinemax')) nombreLimpio = 'Cinemax';
                else if (nombreLimpio.startsWith('universal')) nombreLimpio = 'Universal Channel';
                else if (nombreLimpio.startsWith('warner')) nombreLimpio = 'Warner Channel';
                else if (nombreLimpio.startsWith('syfy')) nombreLimpio = 'Syfy';
                else if (nombreLimpio.startsWith('golden')) nombreLimpio = 'Golden';
                else if (nombreLimpio.startsWith('fx')) nombreLimpio = 'FX';
                else if (nombreLimpio.startsWith('espn')) {
                    if (nombreLimpio.includes('premium')) nombreLimpio = 'ESPN Premium';
                    else if (nombreLimpio.includes('extra')) nombreLimpio = 'ESPN Extra';
                    else if (nombreLimpio.includes('deportes')) nombreLimpio = 'ESPN Deportes';
                    else nombreLimpio = 'ESPN';
                } else {
                    nombreLimpio = nombreCrudo.replace(/\b(1|2|3|4)\b/g, '').replace(/\s+/g, ' ').trim();
                }

                canales.push({
                    grupo: nombreLimpio.toLowerCase(),
                    info: `#EXTINF:-1,${nombreLimpio}\n`,
                    url: linea,
                    latencia: 99999
                });
            }
        }
        bloqueActual = '';
    }
}

console.log(`Evaluando canales sin subtitulados... Midiendo velocidad...`);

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
        const campeones = grupos[g].slice(0, 2); // 2 mejores enlaces
        campeones.forEach(c => {
            listaFinal += c.info + c.url + '\n';
            totalGuardados++;
        });
    }

    fs.writeFileSync('lista_vps_definitiva.m3u', listaFinal);
    console.log(`\n\n¡Listo! Canales subtitulados eliminados. Total de enlaces guardados: ${totalGuardados}`);
}

ejecutar();
