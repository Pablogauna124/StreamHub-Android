const fs = require('fs');

const lista1 = fs.readFileSync('lista_oficial_limpia.m3u', 'utf-8');
const lista2 = fs.readFileSync('lista_vps_definitiva.m3u', 'utf-8');

const lineas = [...lista1.split('\n'), ...lista2.split('\n')];
let canales = {};
let bloqueActual = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea + '\n';
    } else if (linea.startsWith('http')) {
        let nombreCrudo = bloqueActual.substring(bloqueActual.lastIndexOf(',') + 1).trim();
        
        let clave = nombreCrudo.toLowerCase()
            .replace(/\b(hd|fhd|sd|4k|1080p|720p)\b/gi, '')
            .replace(/[»«\|\(\)]/g, '')
            .replace(/\s+/g, ' ')
            .trim();

        if (clave && !canales[clave]) {
            canales[clave] = bloqueActual + linea + '\n';
        }
        bloqueActual = '';
    }
}

let listaFinal = '#EXTM3U\n';
const clavesOrdenadas = Object.keys(canales).sort();

clavesOrdenadas.forEach(k => {
    listaFinal += canales[k];
});

fs.writeFileSync('lista_vps_definitiva.m3u', listaFinal);
console.log(`¡Fusión segura completada! Total de canales únicos: ${clavesOrdenadas.length}`);
