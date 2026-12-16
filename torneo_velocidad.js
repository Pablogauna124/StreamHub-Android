const fs = require('fs');

async function iniciarTorneo() {
    const contenido = fs.readFileSync('lista_pulida.m3u', 'utf-8');
    const lineas = contenido.split('\n');
    
    let canales = [];
    let bloqueActual = '';
    let nombreCanal = '';

    // 1. Leer y agrupar
    for (let i = 0; i < lineas.length; i++) {
        let linea = lineas[i].trim();
        if (linea.startsWith('#EXTINF:')) {
            bloqueActual = linea + '\n';
            let nombreCrudo = linea.substring(linea.lastIndexOf(',') + 1).trim().toLowerCase();
            // Quitamos el sufijo solo para agruparlos bajo el mismo nombre base y hacerlos competir
            nombreCanal = nombreCrudo.replace(/ (hd|fhd|4k|1080|720|1080p|720p)$/g, '').trim();
        } else if (linea.startsWith('http')) {
            canales.push({
                grupo: nombreCanal,
                info: bloqueActual,
                url: linea,
                latencia: 99999 // Valor alto por defecto
            });
        }
    }

    console.log(`Midiendo el tiempo de respuesta en milisegundos para ${canales.length} enlaces...`);

    // 2. Función para medir latencia
    async function medir(canal) {
        const controller = new AbortController();
        const timeoutId = setTimeout(() => controller.abort(), 2500);
        const inicio = Date.now();
        try {
            const res = await fetch(canal.url, { 
                method: 'GET', 
                signal: controller.signal, 
                headers: { 'User-Agent': 'VLC/3.0.18 LibVLC/3.0.18' } 
            });
            controller.abort(); // Cortar conexión al recibir respuesta
            clearTimeout(timeoutId);
            
            if (res.ok || res.status === 302) {
                canal.latencia = Date.now() - inicio; // Guardar tiempo exacto
            }
        } catch (error) {
            clearTimeout(timeoutId);
        }
    }

    // 3. Ejecutar pruebas de a 10 para no saturar la red
    const CONCURRENCIA = 10;
    let procesados = 0;
    for (let i = 0; i < canales.length; i += CONCURRENCIA) {
        const lote = canales.slice(i, i + CONCURRENCIA);
        await Promise.all(lote.map(medir));
        procesados += lote.length;
        process.stdout.write(`\rTesteando latencia: ${procesados} / ${canales.length}`);
    }

    console.log('\n\n¡Torneo finalizado! Seleccionando a los más rápidos...');

    // 4. Seleccionar ganadores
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
        // Ordenar el grupo de menor a mayor latencia (más rápido primero)
        grupos[g].sort((a, b) => a.latencia - b.latencia);
        
        // Quedarnos estrictamente con los 2 mejores tiempos
        const campeones = grupos[g].slice(0, 2);
        campeones.forEach(c => {
            listaFinal += c.info + c.url + '\n';
            totalGuardados++;
        });
    }

    fs.writeFileSync('lista_campeones.m3u', listaFinal);
    console.log(`Se han guardado los ${totalGuardados} enlaces más rápidos en: lista_campeones.m3u`);
}

iniciarTorneo();
