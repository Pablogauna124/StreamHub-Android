const fs = require('fs');

async function probarCanales() {
    const contenido = fs.readFileSync('lista_vps_definitiva.m3u', 'utf-8');
    const lineas = contenido.split('\n');

    let canales = [];
    let bloqueActual = '';

    for (let i = 0; i < lineas.length; i++) {
        let linea = lineas[i].trim();
        if (linea.startsWith('#EXTINF:')) {
            bloqueActual = linea;
        } else if (linea.startsWith('http')) {
            if (bloqueActual) {
                let nombre = bloqueActual.split(',')[1] || 'Desconocido';
                canales.push({ nombre, url: linea });
            }
            bloqueActual = '';
        }
    }

    console.log(`Probando estado de ${canales.length} enlaces en la VPS...\n`);

    let funcionando = 0;
    let caidos = 0;

    async function verificar(canal) {
        const controller = new AbortController();
        const timeoutId = setTimeout(() => controller.abort(), 3000); // 3 segundos de margen
        try {
            const res = await fetch(canal.url, { 
                method: 'GET', 
                signal: controller.signal, 
                headers: { 'User-Agent': 'VLC/3.0.18 LibVLC/3.0.18' } 
            });
            controller.abort();
            clearTimeout(timeoutId);
            
            if (res.ok || res.status === 302) {
                console.log(`[✔ OK] ${canal.nombre}`);
                funcionando++;
            } else {
                console.log(`[✖ CAÍDO - HTTP ${res.status}] ${canal.nombre}`);
                caidos++;
            }
        } catch (error) {
            clearTimeout(timeoutId);
            console.log(`[✖ ERROR/TIMEOUT] ${canal.nombre}`);
            caidos++;
        }
    }

    // Probar en lotes de 10 para no saturar la red de la VPS
    const LOTE = 10;
    for (let i = 0; i < canales.length; i += LOTE) {
        const lote = canales.slice(i, i + LOTE);
        await Promise.all(lote.map(verificar));
    }

    console.log(`\n----------------------------------------`);
    console.log(`Resumen de la prueba en la VPS:`);
    console.log(`- Canales funcionando: ${funcionando}`);
    console.log(`- Canales con problemas/caídos: ${caidos}`);
    console.log(`----------------------------------------`);
}

probarCanales();
