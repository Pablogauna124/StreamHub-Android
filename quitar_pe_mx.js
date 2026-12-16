const fs = require('fs');

const contenido = fs.readFileSync('lista_argentina_pura.m3u', 'utf-8');
const lineas = contenido.split('\n');

// \b busca la palabra exacta, evitando falsos positivos
const regexFiltro = /\b(pe|mx)\b/;

let listaFinal = '#EXTM3U\n';
let bloqueActual = '';
let nombreCanal = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea + '\n';
        nombreCanal = linea.toLowerCase();
    } else if (linea.startsWith('http')) {
        if (!regexFiltro.test(nombreCanal)) {
            listaFinal += bloqueActual + linea + '\n';
        }
    }
}

fs.writeFileSync('lista_definitiva.m3u', listaFinal);
