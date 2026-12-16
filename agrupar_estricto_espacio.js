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
        
        // Limpieza para agrupar variantes que son el mismo canal
        let nombreLimpio = nombreCrudo.replace(/[^a-z0-9 ]/g, '').replace(/\s+/g, ' ').trim();

        // Agrupar variantes numéricas del mismo canal (ej: space 2, space 3 -> space)
        if (nombreLimpio.startsWith('space')) {
            nombreLimpio = 'space';
        } else if (nombreLimpio.startsWith('hbo')) {
            nombreLimpio = 'hbo';
        } else if (nombreLimpio.startsWith('tnt')) {
            nombreLimpio = 'tnt';
        } else if (nombreLimpio.startsWith('cinemax')) {
            nombreLimpio = 'cinemax';
        }

        canales.push({
            grupo: nombreLimpio,
            info: bloqueActual,
            url: linea,
            // Mantener una latencia simulada baja o conservar la ordenación
            latencia: 0 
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
console.log(`\n¡Compactación perfecta! Total de canales finales: ${totalGuardados}`);
