const fs = require('fs');

const urlLista = 'http://201.79.43.227:8085/lista.m3u';
const archivoSalida = 'lista_2_final.m3u';

// 1. Filtros positivos (qué queremos)
const deseadas = ['telefe', 'trece', 'america', 'c5n', 'a24', 'elnueve', 'tv publica', 'encuentro', 'ar ', 'argentina', 'directv', 'dsports', 'tyc', 'espn', 'history', 'discovery', 'nat geo', 'animal planet', 'cultura', 'documental'];

// 2. Filtros negativos (qué NO queremos)
const excluidas = ['24/7', '24 / 7', '24/ 7', '24 /7', '24 hrs', '24hrs', '24 hs', '24hs', '[es]', '(es)', '[mx]', '(mx)', '[usa]', '(usa)', ' usa ', 'usa -', ' mx ', 'mx -', 'marimar', 'radiocanal', 'be mad', 'canal 4 posadas', 'rtn neuquen', 'maroc', 'arryadia', 'assadissa', 'tamazight', '.mp4', '.mkv', '.avi', 'serie', 'vod', 'season'];
const regexPaises = /\b(pe|mx|ecu|es)\b/;

async function procesar() {
    try {
        console.log('Descargando lista 2...');
        const respuesta = await fetch(urlLista);
        if (!respuesta.ok) throw new Error('Error al conectar con el servidor IPTV');
        
        const contenido = await respuesta.text();
        const lineas = contenido.split('\n');

        let canales = [];
        let bloqueActual = '';
        let nombreCrudo = '';

        console.log('Aplicando filtros de limpieza...');
        for (let i = 0; i < lineas.length; i++) {
            let linea = lineas[i].trim();
            if (linea.startsWith('#EXTINF:')) {
                bloqueActual = linea + '\n';
                nombreCrudo = linea.substring(linea.lastIndexOf(',') + 1).trim().toLowerCase();
            } 
            else if (linea.startsWith('http')) {
                const urlLower = linea.toLowerCase();
                // Verificaciones
                const esVOD = excluidas.some(kw => urlLower.includes(kw) || nombreCrudo.includes(kw));
                const esDeseado = deseadas.some(kw => nombreCrudo.includes(kw));
                const tienePaisProhibido = regexPaises.test(nombreCrudo);

                if (esDeseado && !esVOD && !tienePaisProhibido) {
                    // Limpieza del nombre para agrupar (igual que en la lista 1)
                    let nombreLimpio = nombreCrudo.replace(/(argentina|arg:|arg |\(argentina\)|\[argentina\])/g, '');
                    nombreLimpio = nombreLimpio.replace(/[-\|:\[\]\(\)]/g, '');
                    nombreLimpio = nombreLimpio.replace(/ (fhd|hd|sd|4k|1080|1080p|720|720p)$/g, '');
                    nombreLimpio = nombreLimpio.replace(/\s+/g, ' ').trim();

                    canales.push({
                        grupo: nombreLimpio,
                        info: bloqueActual,
                        url: linea,
                        latencia: 99999
                    });
                }
                bloqueActual = '';
            }
        }

        console.log(`Sobrevivieron ${canales.length} canales al filtro de texto. Iniciando torneo de velocidad...`);

        // 3. Torneo de velocidad
        async function medir(canal) {
            const controller = new AbortController();
            const timeoutId = setTimeout(() => controller.abort(), 2000);
            const inicio = Date.now();
            try {
                const res = await fetch(canal.url, { method: 'GET', signal: controller.signal, headers: { 'User-Agent': 'VLC/3.0.18 LibVLC/3.0.18' } });
                controller.abort();
                clearTimeout(timeoutId);
                if (res.ok || res.status === 302) canal.latencia = Date.now() - inicio;
            } catch (error) {
                clearTimeout(timeoutId);
            }
        }

        const CONCURRENCIA = 15;
        let procesados = 0;
        for (let i = 0; i < canales.length; i += CONCURRENCIA) {
            const lote = canales.slice(i, i + CONCURRENCIA);
            await Promise.all(lote.map(medir));
            procesados += lote.length;
            process.stdout.write(`\rLatencia: ${procesados} / ${canales.length}`);
        }

        // 4. Agrupar y guardar los 2 mejores
        let grupos = {};
        canales.forEach(c => {
            if (c.latencia < 99999) {
                if (!grupos[c.grupo]) grupos[c.grupo] = [];
                grupos[c.grupo].push(c);
            }
        });

        let listaFinal = '#EXTM3U\n';
        let totalGuardados = 0;
        for (let g in grupos) {
            grupos[g].sort((a, b) => a.latencia - b.latencia);
            const campeones = grupos[g].slice(0, 2);
            campeones.forEach(c => {
                listaFinal += c.info + c.url + '\n';
                totalGuardados++;
            });
        }

        fs.writeFileSync(archivoSalida, listaFinal);
        console.log(`\n\n¡Listo! Se guardaron ${totalGuardados} enlaces súper rápidos en: ${archivoSalida}`);
    } catch (error) {
        console.error('Error:', error.message);
    }
}

procesar();
