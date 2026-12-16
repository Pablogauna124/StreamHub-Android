const fs = require('fs');

const contenido = fs.readFileSync('lista_ultra_rapida.m3u', 'utf-8');
const lineas = contenido.split('\n');

const palabrasExcluidas = ['cine', 'pelicula', 'movie', 'serie', 'hbo', 'tnt', 'space', 'star', 'paramount', 'vod', 'season'];

let listaFinal = '#EXTM3U\n';
let bloqueActual = '';
let nombreCanal = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea + '\n';
        nombreCanal = linea.toLowerCase();
    } else if (linea.startsWith('http')) {
        const esPelicula = palabrasExcluidas.some(kw => nombreCanal.includes(kw));
        // Guardar solo si no coincide con las palabras excluidas
        if (!esPelicula) {
            listaFinal += bloqueActual + linea + '\n';
        }
    }
}

fs.writeFileSync('lista_solo_tv.m3u', listaFinal);
