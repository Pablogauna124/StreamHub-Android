const fs = require('fs');

const contenido = fs.readFileSync('lista_maestra_compacta.m3u', 'utf-8');
const lineas = contenido.split('\n');

let listaFinal = '#EXTM3U\n';
let bloqueActual = '';

for (let i = 0; i < lineas.length; i++) {
    let linea = lineas[i].trim();
    if (linea.startsWith('#EXTINF:')) {
        bloqueActual = linea;
    } else if (linea.startsWith('http')) {
        let url = linea;
        
        // Extraer el nombre actual del canal (después de la última coma)
        let indiceComa = bloqueActual.lastIndexOf(',');
        let prefijoExtinf = bloqueActual.substring(0, indiceComa + 1);
        let nombreCrudo = bloqueActual.substring(indiceComa + 1).trim();

        // Limpieza profunda de caracteres basura, códigos y sufijos
        let nombreLimpio = nombreCrudo
            // Quitar prefijos técnicos como LA_SD_MEX2:, CUL•, ZCL•, DEP•
            .replace(/^[a-zA-Z0-9_]+:/, '')
            .replace(/^(cul•|zcl•|dep•|arg:|argentina -|argentina\|\|)/gi, '')
            // Quitar números de clonación y flechas/símbolos raros como »1«, «, »
            .replace(/[»«]/g, '')
            .replace(/\b\d+\b/g, (match) => {
                // Dejar números si son parte del nombre del canal (ej: ESPN 2, C5N), borrar si son índices sueltos
                return '';
            })
            // Quitar paréntesis y corchetes con su contenido geográfico o de resolución (ej: (CORRIENTES) (480P), (Argentina), [ES])
            .replace(/\((corrientes|argentina|mexico|espana|sur|fhd|hd|sd|4k|\d+p)\)/gi, '')
            .replace(/\[.*?\]/g, '')
            // Quitar tuberías (|) y textos sueltos asociados
            .replace(/\|.*$/, '')
            .replace(/\|/g, '')
            // Limpiar espacios múltiples y finales
            .replace(/\s+/g, ' ')
            .trim();

        // Si por alguna razón quedó vacío, mantener una versión limpia del original
        if (!nombreLimpio) {
            nombreLimpio = nombreCrudo.replace(/[^a-zA-Z0-9 ]/g, '').trim();
        }

        // Reconstruir la línea EXTINF con el nombre limpio
        listaFinal += `${prefijoExtinf} ${nombreLimpio}\n${url}\n`;
        bloqueActual = '';
    }
}

fs.writeFileSync('lista_oficial_limpia.m3u', listaFinal);
console.log('¡Nombres limpiados con éxito en: lista_oficial_limpia.m3u!');
