const fs = require('fs');

const contenido = fs.readFileSync('lista_definitiva.m3u', 'utf-8');
const lineas = contenido.split('\n');

const excluidasExactas = [
    'marimar s01 e29',
    'radiocanal san francisco | ar',
    'radiocanal san fransisco (1080)',
    'be mad',
    'canal 4 posadas',
    'rtn neuquen',
    'maroc| al-maghribia 4k',
    'ar : maroc| arryadia fhd',
    'ar : maroc| assadissa fhd',
    'ar : maroc| tamazight'
];

// \b busca la palabra exacta para ECU y ES
const regexFiltro = /\b(ecu|es)\b/;

let listaFinal = '#EXTM3U\n';
let bloqueActual = '';
let nombreCanal = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea + '\n';
        nombreCanal = linea.toLowerCase();
    } else if (linea.startsWith('http')) {
        const tieneTexto = excluidasExactas.some(kw => nombreCanal.includes(kw));
        const tienePais = regexFiltro.test(nombreCanal);
        
        if (!tieneTexto && !tienePais) {
            listaFinal += bloqueActual + linea + '\n';
        }
    }
}

fs.writeFileSync('lista_pulida.m3u', listaFinal);
