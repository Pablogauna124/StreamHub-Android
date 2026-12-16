const fs = require('fs');

const contenido = fs.readFileSync('lista_tv_final.m3u', 'utf-8');
const lineas = contenido.split('\n');

// Etiquetas comunes de países para excluir
const excluidas = ['[es]', '(es)', '[mx]', '(mx)', '[usa]', '(usa)', ' usa ', 'usa -', ' mx ', 'mx -'];

let listaFinal = '#EXTM3U\n';
let bloqueActual = '';
let nombreCanal = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea + '\n';
        nombreCanal = linea.toLowerCase();
    } else if (linea.startsWith('http')) {
        const esExcluido = excluidas.some(kw => nombreCanal.includes(kw));
        if (!esExcluido) {
            listaFinal += bloqueActual + linea + '\n';
        }
    }
}

fs.writeFileSync('lista_argentina_pura.m3u', listaFinal);
