const fs = require('fs');

const contenido = fs.readFileSync('lista_final_unificada.m3u', 'utf-8');
const lineas = contenido.split('\n');

let canales = [];
let bloqueActual = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea + '\n';
    } else if (linea.startsWith('http')) {
        let nombreCrudo = bloqueActual.substring(bloqueActual.lastIndexOf(',') + 1).trim().toLowerCase();
        
        // Normalización ultra estricta para unificar variantes del mismo canal
        let nombreLimpio = nombreCrudo
            .replace(/^(cul•|zcl•|arg:|argentina -|argentina\|\|)/g, '')
            .replace(/(\| argentina|\| sur|\| mexico|\(argentina\)|\[argentina\])/g, '')
            .replace(/[-\|:\[\]\(\)]/g, ' ')
            .replace(/\b(fhd|hd|sd|4k|1080|1080p|720|720p|op\. 2)\b/g, '')
            .replace(/\s+/g, ' ')
            .trim();

        // Estandarizar nombres comunes duplicados
        if (nombreLimpio.includes('espn 1') || nombreLimpio === 'espn' || nombreLimpio === 'espn hd') {
            nombreLimpio = 'espn';
        } else if (nombreLimpio.includes('tyc sports')) {
            nombreLimpio = 'tyc sports';
        } else if (nombreLimpio.includes('telefe')) {
            nombreLimpio = 'telefe';
        } else if (nombreLimpio.includes('trece') || nombreLimpio.includes('el trece')) {
            nombreLimpio = 'el trece';
        } else if (nombreLimpio.includes('c5n')) {
            nombreLimpio = 'c5n';
        } else if (nombreLimpio.includes('america')) {
            nombreLimpio = 'america';
        } else if (nombreLimpio.includes('a24')) {
            nombreLimpio = 'a24';
        }

        canales.push({
            grupo: nombreLimpio,
            info: bloqueActual,
            url: linea
        });
        bloqueActual = '';
    }
}

let grupos = {};
canales.forEach(c => {
    if (!grupos[c.grupo]) grupos[c.grupo] = [];
    // Máximo 2 enlaces por cada canal unificado
    if (grupos[c.grupo].length < 2) {
        grupos[c.grupo].push(c.info + c.url + '\n');
    }
});

let listaFinal = '#EXTM3U\n';
let totalGuardados = 0;
const gruposOrdenados = Object.keys(grupos).sort();

for (let g of gruposOrdenados) {
    grupos[g].forEach(item => {
        listaFinal += item;
        totalGuardados++;
    });
}

fs.writeFileSync('lista_maestra_compacta.m3u', listaFinal);
console.log(`\n¡Lista compacta generada con éxito! Total de canales/enlaces: ${totalGuardados}`);
