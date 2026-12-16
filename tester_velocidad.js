const fs = require('fs');

const archivoEntrada = 'lista_espectacular.m3u';
const archivoSalida = 'lista_ultra_rapida.m3u';
const TIEMPO_MAXIMO_MS = 2000; // 2 segundos de paciencia máxima por canal
const CONCURRENCIA = 15; // Cuántos probar al mismo tiempo

async function procesar() {
    console.log("Leyendo lista...");
    const contenido = fs.readFileSync(archivoEntrada, 'utf-8');
    const lineas = contenido.split('\n');

    let canales = [];
    let bloqueActual = '';

    for (let i = 0; i < lineas.length; i++) {
        let linea = lineas[i].trim();
        if (linea.startsWith('#EXTINF:')) {
            bloqueActual = linea + '\n';
        } else if (linea.startsWith('http')) {
            canales.push({ info: bloqueActual, url: linea });
            bloqueActual = '';
        }
    }

    console.log(`Iniciando prueba de velocidad extrema para ${canales.length} canales... (Esto puede tomar unos minutos)`);
    let canalesAprobados = [];
    let procesados = 0;

    async function probarCanal(canal) {
        const controller = new AbortController();
        const timeoutId = setTimeout(() => controller.abort(), TIEMPO_MAXIMO_MS);
        
        try {
            const res = await fetch(canal.url, {
                method: 'GET',
                signal: controller.signal,
                headers: { 'User-Agent': 'VLC/3.0.18 LibVLC/3.0.18' }
            });

            // En cuanto recibimos respuesta (cabeceras), abortamos para NO descargar el video
            controller.abort();
            clearTimeout(timeoutId);

            if (res.ok || res.status === 302) {
                return true;
            }
        } catch (error) {
            // Falló por error de red o tardó más de 2 segundos (timeout)
        }
        clearTimeout(timeoutId);
        return false;
    }

    for (let i = 0; i < canales.length; i += CONCURRENCIA) {
        const lote = canales.slice(i, i + CONCURRENCIA);
        const promesas = lote.map(async (canal) => {
            const esRapido = await probarCanal(canal);
            if (esRapido) {
                canalesAprobados.push(canal);
            }
        });

        await Promise.all(promesas);
        procesados += lote.length;
        process.stdout.write(`\rProgreso: ${procesados} / ${canales.length} | Canales súper rápidos encontrados: ${canalesAprobados.length}`);
    }

    console.log('\n\n¡Prueba terminada!');
    let listaFinal = '#EXTM3U\n' + canalesAprobados.map(c => c.info + c.url).join('\n');
    fs.writeFileSync(archivoSalida, listaFinal);
    console.log(`Se guardaron ${canalesAprobados.length} canales ultra rápidos en el archivo: ${archivoSalida}`);
}

procesar();
