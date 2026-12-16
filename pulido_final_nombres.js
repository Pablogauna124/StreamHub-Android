const fs = require('fs');

const contenido = fs.readFileSync('lista_oficial_limpia.m3u', 'utf-8');
const lineas = contenido.split('\n');

const excluidosExactos = [
    'movistar cine ñ',
    'radiocanal san francisco',
    'star channel',
    'star fun',
    'star hits'
];

let listaFinal = '#EXTM3U\n';
let bloqueActual = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea;
    } else if (linea.startsWith('http')) {
        let url = linea;
        
        let indiceComa = bloqueActual.lastIndexOf(',');
        let prefijoExtinf = bloqueActual.substring(0, indiceComa + 1);
        let nombreCrudo = bloqueActual.substring(indiceComa + 1).trim();

        let nombreLower = nombreCrudo.toLowerCase();
        let esExcluido = excluidosExactos.some(ex => nombreLower.includes(ex));

        if (!esExcluido) {
            // Quitar siglas de calidad HD, FHD, SD, 4K, 1080p, etc.
            let nombreLimpio = nombreCrudo
                .replace(/\b(fhd|hd|sd|4k|1080p|720p|1080|720)\b/gi, '')
                .replace(/\s+/g, ' ')
                .trim();

            listaFinal += `${prefijoExtinf} ${nombreLimpio}\n${url}\n`;
        }
        bloqueActual = '';
    }
}

fs.writeFileSync('lista_maestra_definitiva.m3u', listaFinal);
console.log('¡Lista final generada en: lista_maestra_definitiva.m3u!');
