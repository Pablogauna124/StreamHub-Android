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
        let nombreCrudo = bloqueActual.substring(bloqueActual.lastIndexOf(',') + 1).trim().toLowerCase();
        
        // Limpieza profunda para extraer la base real del canal
        let nombreLimpio = nombreCrudo
            // Quitar caracteres especiales y letras extrañas al final (como ᶜˡᵃᵉˢᵛ)
            .replace(/[^\w\s]/g, ' ')
            // Quitar números aislados al final (ej: channel 1, channel 2 -> channel)
            .replace(/\b(1|2|3|4|5|6|7|8|9|10)\b/g, '')
            .replace(/\s+/g, ' ')
            .trim();

        // Normalizaciones clave para agrupar variantes del mismo canal
        if (nombreLimpio.includes('universal')) {
            nombreLimpio = 'universal channel';
        } else if (nombreLimpio.includes('space')) {
            nombreLimpio = 'space';
        } else if (nombreLimpio.includes('hbo')) {
            nombreLimpio = 'hbo';
        } else if (nombreLimpio.includes('tnt')) {
            nombreLimpio = 'tnt';
        } else if (nombreLimpio.includes('cinemax')) {
            nombreLimpio = 'cinemax';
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
    // Estrictamente máximo 2 enlaces por canal unificado
    if (grupos[c.grupo].length < 2) {
        grupos[c.grupo].push(c);
    }
});

let listaFinal = '#EXTM3U\n';
let totalGuardados = 0;
const gruposOrdenados = Object.keys(grupos).sort();

for (let g of gruposOrdenados) {
    grupos[g].forEach(c => {
        listaFinal += c.info + c.url + '\n';
        totalGuardados++;
    });
}

fs.writeFileSync('lista_vps_definitiva.m3u', listaFinal);
console.log(`\n¡Compactación inteligente lista! Total de canales finales: ${totalGuardados}`);
