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
        
        // 1. Limpieza radical de prefijos, sufijos, símbolos y números de clonación (»1«, CUL•, DEP•, etc.)
        let nombreLimpio = nombreCrudo
            .replace(/^(cul•|zcl•|dep•|arg:|argentina -|argentina\|\|)/g, '')
            .replace(/(»\d+«|«\d+»|\b\d+\b)/g, '') // Borra números aislados como »1« o »2«
            .replace(/(\| argentina|\| sur|\| mexico|\(argentina\)|\[argentina\])/g, '')
            .replace(/[-\|:\[\]\(\)\»\«]/g, ' ')
            .replace(/\b(fhd|hd|sd|4k|1080|1080p|720|720p|op\. 2)\b/g, '')
            .replace(/\s+/g, ' ')
            .trim();

        // 2. Normalización de nombres populares para fusionar variantes idénticas
        if (nombreLimpio.includes('espn')) {
            if (nombreLimpio.includes('1') || nombreLimpio === 'espn' || nombreLimpio === 'espn hd') nombreLimpio = 'espn';
            else if (nombreLimpio.includes('2')) nombreLimpio = 'espn 2';
            else if (nombreLimpio.includes('3')) nombreLimpio = 'espn 3';
            else if (nombreLimpio.includes('4')) nombreLimpio = 'espn 4';
            else if (nombreLimpio.includes('5')) nombreLimpio = 'espn 5';
            else if (nombreLimpio.includes('6')) nombreLimpio = 'espn 6';
            else if (nombreLimpio.includes('7')) nombreLimpio = 'espn 7';
            else if (nombreLimpio.includes('premium')) nombreLimpio = 'espn premium';
            else if (nombreLimpio.includes('extra')) nombreLimpio = 'espn extra';
        } else if (nombreLimpio.includes('discovery home') || nombreLimpio.includes('discovery h&h')) {
            nombreLimpio = 'discovery home & health';
        } else if (nombreLimpio.includes('discovery science') || nombreLimpio.includes('discovery sci')) {
            nombreLimpio = 'discovery science';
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
    // Guardar estrictamente hasta 2 enlaces por canal unificado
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
console.log(`\n¡Lista perfectamente compactada! Total de canales/enlaces finales: ${totalGuardados}`);
