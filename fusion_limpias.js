const fs = require('fs');

async function fusionar() {
    const lista1 = fs.readFileSync('lista_1_final.m3u', 'utf-8');
    const lista2 = fs.readFileSync('lista_2_final.m3u', 'utf-8');
    const lineas = [...lista1.split('\n'), ...lista2.split('\n')];
    
    let canales = [];
    let bloqueActual = '';

    for (let i = 0; i < lineas.length; i++) {
        let linea = lineas[i].trim();
        if (linea.startsWith('#EXTINF:')) {
            bloqueActual = linea + '\n';
        } else if (linea.startsWith('http')) {
            let nombreCrudo = bloqueActual.substring(bloqueActual.lastIndexOf(',') + 1).trim().toLowerCase();
            
            // Misma limpieza exacta que usamos en la lista limpia
            let nombreLimpio = nombreCrudo.replace(/(argentina|arg:|arg |\(argentina\)|\[argentina\]|\| sur|\| argentina)/g, '');
            nombreLimpio = nombreLimpio.replace(/[-\|:\[\]\(\)]/g, '');
            nombreLimpio = nombreLimpio.replace(/ (fhd|hd|sd|4k|1080|1080p|720|720p|op\. 2)$/g, '');
            nombreLimpio = nombreLimpio.replace(/\s+/g, ' ').trim();

            canales.push({
                grupo: nombreLimpio,
                info: bloqueActual,
                url: linea,
                latencia: 99999
            });
            bloqueActual = '';
        }
    }

    console.log(`Evaluando ${canales.length} enlaces de ambas listas limpias...`);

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

    let grupos = {};
    canales.forEach(c => {
        if (c.latencia < 99999) {
            if (!grupos[c.grupo]) grupos[c.grupo] = [];
            grupos[c.grupo].push(c);
        }
    });

    let listaFinal = '#EXTM3U\n';
    let totalGuardados = 0;
    const gruposOrdenados = Object.keys(grupos).sort();

    for (let g of gruposOrdenados) {
        grupos[g].sort((a, b) => a.latencia - b.latencia);
        const campeones = grupos[g].slice(0, 2);
        campeones.forEach(c => {
            listaFinal += c.info + c.url + '\n';
            totalGuardados++;
        });
    }

    fs.writeFileSync('lista_final_unificada.m3u', listaFinal);
    console.log(`\n\n¡Listo! Se guardaron ${totalGuardados} canales en la lista definitiva: lista_final_unificada.m3u`);
}

fusionar();
