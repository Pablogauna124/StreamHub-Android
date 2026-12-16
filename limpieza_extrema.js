const fs = require('fs');

const contenido = fs.readFileSync('lista_maestra_definitiva.m3u', 'utf-8');
const lineas = contenido.split('\n');

// Canales exactos o palabras clave completas que queremos eliminar de la lista
const excluidosExactos = [
    'directv sports cl',
    'mister rogers',
    'movistar deportes',
    'nick y aaron carter',
    'paramount movie channel',
    'paramount+ picks',
    'paramount plus picks',
    'pluto tv',
    'space & science now',
    'space force',
    'star trek',
    'cinemax action',
    'hbo signature',
    'hbo zone',
    'tnt'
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
        
        // Verificar si coincide con la lista de exclusión
        let debeExcluirse = excluidosExactos.some(ex => nombreLower.includes(ex));

        if (!debeExcluirse) {
            // Limpieza radical de prefijos y caracteres sobrantes
            let nombreLimpio = nombreCrudo
                // Quitar prefijos como C/S•, US:, VIP_BR:, etc.
                .replace(/^(c\/s•|us:|vip_br:|arg:|lat:|[a-zA-Z0-9_]+:)/gi, '')
                // Quitar paréntesis vacíos o con contenido como (lat), (ARG), etc.
                .replace(/\([^\)]*\)/g, '')
                // Quitar caracteres sueltos, tuberías y espacios múltiples
                .replace(/[»«\|\(\)]/g, '')
                .replace(/\s+/g, ' ')
                .trim();

            if (nombreLimpio.length > 1) {
                listaFinal += `${prefijoExtinf} ${nombreLimpio}\n${url}\n`;
            }
        }
        bloqueActual = '';
    }
}

fs.writeFileSync('lista_maestra_definitiva.m3u', listaFinal);
console.log('¡Limpieza extrema aplicada con éxito en lista_maestra_definitiva.m3u!');
