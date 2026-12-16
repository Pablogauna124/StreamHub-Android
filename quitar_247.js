const fs = require('fs');

const contenido = fs.readFileSync('lista_solo_tv.m3u', 'utf-8');
const lineas = contenido.split('\n');

// Filtramos las formas más comunes de escribir 24/7 en las listas IPTV
const palabrasExcluidas = ['24/7', '24 / 7', '24/ 7', '24 /7', '24 hrs', '24hrs', '24 hs', '24hs'];

let listaFinal = '#EXTM3U\n';
let bloqueActual = '';
let nombreCanal = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea + '\n';
        nombreCanal = linea.toLowerCase();
    } else if (linea.startsWith('http')) {
        const es247 = palabrasExcluidas.some(kw => nombreCanal.includes(kw));
        if (!es247) {
            listaFinal += bloqueActual + linea + '\n';
        }
    }
}

fs.writeFileSync('lista_tv_final.m3u', listaFinal);
