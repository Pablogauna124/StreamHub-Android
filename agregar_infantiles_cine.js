const fs = require('fs');

async function recuperarCanales() {
    // 1. Cargar la lista original gigante y la lista maestra actual
    const original = fs.readFileSync('lista_espectacular.m3u', 'utf-8');
    const maestraActual = fs.readFileSync('lista_maestra_definitiva.m3u', 'utf-8');
    
    const lineasOriginales = original.split('\n');
    
    // Palabras clave que SÍ queremos rescatar ahora
    const palabrasRescate = [
        // Infantiles
        'cartoon', 'disney', 'nickelodeon', 'nick', 'boomerang', 'tooncast', 'disney junior', 'disney XD', 'discovery kids', 'dreamworks', 'baby tv', 'cartoonito',
        // Cine y Variedades (las que pediste y clásicas)
        'cinemax', 'hbo', 'universal', 'tnt', 'space', 'axn', 'warner', 'sony', 'paramount', 'fx ', 'fxm', 'amc', 'studio universal', 'syfy', 'star channel', 'golden', 'filmarts', 'tlc'
    ];

    let canalesNuevos = [];
    let bloqueActual = '';

    for (let i = 0; i < lineasOriginales.length; i++) {
        let linea = lineasOriginales[i].trim();
        if (linea.startsWith('#EXTINF:')) {
            bloqueActual = linea + '\n';
        } else if (linea.startsWith('http')) {
            let nombreCrudo = bloqueActual.substring(bloqueActual.lastIndexOf(',') + 1).trim().toLowerCase();
            
            // Verificar si coincide con infantiles o cine
            let esDeInteres = palabrasRescate.some(kw => nombreCrudo.includes(kw));
            // Asegurarnos de que no sean países prohibidos (MX, PE, ES, ECU)
            let tienePaisProhibido = /\b(pe|mx|ecu|es)\b/.test(nombreCrudo);

            if (esDeInteres && !tienePaisProhibido) {
                // Limpieza de nombre
                let nombreLimpio = nombreCrudo
                    .replace(/^(cul•|zcl•|dep•|arg:|argentina -|argentina\|\|)/gi, '')
                    .replace(/[»«]/g, '')
                    .replace(/\b(fhd|hd|sd|4k|1080p|720p|1080|720)\b/gi, '')
                    .replace(/\((corrientes|argentina|mexico|espana|sur|fhd|hd|sd|4k|\d+p)\)/gi, '')
                    .replace(/\[.*?\]/g, '')
                    .replace(/\|.*$/, '')
                    .replace(/\|/g, '')
                    .replace(/\s+/g, ' ')
                    .trim();

                canalesNuevos.push({
                    grupo: nombreLimpio,
                    info: bloqueActual,
                    url: linea,
                    latencia: 99999
                });
            }
            bloqueActual = '';
        }
    }

    console.log(`Encontrados ${canalesNuevos.length} canales infantiles y de cine/variedades. Midiendo velocidad...`);

    // Probar velocidad de estos nuevos canales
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
    for (let i = 0; i < canalesNuevos.length; i += CONCURRENCIA) {
        const lote = canalesNuevos.slice(i, i + CONCURRENCIA);
        await Promise.all(lote.map(medir));
        procesados += lote.length;
        process.stdout.write(`\rLatencia: ${procesados} / ${canalesNuevos.length}`);
    }

    // Filtrar los que respondieron y agrupar (máximo 2 por canal)
    let gruposNuevos = {};
    canalesNuevos.forEach(c => {
        if (c.latencia < 99999) {
            if (!gruposNuevos[c.grupo]) gruposNuevos[c.grupo] = [];
            gruposNuevos[c.grupo].push(c);
        }
    });

    let fragmentoNuevo = '';
    for (let g in gruposNuevos) {
        gruposNuevos[g].sort((a, b) => a.latencia - b.latencia);
        const campeones = gruposNuevos[g].slice(0, 2);
        campeones.forEach(c => {
            // Reconstruir con el nombre limpio
            let indiceComa = c.info.lastIndexOf(',');
            let prefijo = c.info.substring(0, indiceComa + 1);
            fragmentoNuevo += `${prefijo} ${c.grupo.toUpperCase()}\n${c.url}\n`;
        });
    }

    // Unir la lista maestra anterior con estos nuevos canales recuperados
    let listaTotalFinal = maestraActual.trim() + '\n' + fragmentoNuevo;
    fs.writeFileSync('lista_maestra_definitiva.m3u', listaTotalFinal);
    console.log('\n\n¡Canales infantiles y de cine recuperados e integrados con éxito en lista_maestra_definitiva.m3u!');
}

recuperarCanales();
