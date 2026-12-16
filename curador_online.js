const fs = require('fs');

const urlLista = 'http://23.153.217.158:8080/get.php?username=976039225tv&password=663Dd63g9b4&type=m3u_plus';
const archivoSalida = 'lista_espectacular.m3u';

// Palabras clave ampliadas para cubrir tus categorías
const palabrasClave = [
    // Argentina
    'telefe', 'trece', 'america tv', 'c5n', 'a24', 'elnueve', 'tv publica', 'encuentro', 'ar ', 'argentina',
    // Deportes
    'directv', 'dsports', 'tyc', 'espn',
    // Cine / Películas
    'cine', 'hbo', 'tnt', 'space', 'star', 'paramount', 'pelicula', 'movies',
    // Cultura
    'history', 'discovery', 'nat geo', 'animal planet', 'cultura', 'documental'
];

async function filtrarLista() {
    try {
        console.log('Descargando y analizando miles de canales...');
        const respuesta = await fetch(urlLista);
        if (!respuesta.ok) throw new Error('Error al conectar con el servidor IPTV');
        
        const contenido = await respuesta.text();
        const lineas = contenido.split('\n');

        let listaFinal = '#EXTM3U\n';
        let canalesGuardados = new Set();
        let bloqueActual = '';
        let nombreCanal = '';
        let grupoCanal = '';

        for (let i = 0; i < lineas.length; i++) {
            let linea = lineas[i].trim();

            if (linea.startsWith('#EXTINF:')) {
                bloqueActual = linea + '\n';
                nombreCanal = linea.substring(linea.lastIndexOf(',') + 1).toLowerCase();
                
                // Extraer la categoría/grupo para filtrar mejor
                const matchGrupo = linea.match(/group-title="([^"]+)"/);
                grupoCanal = matchGrupo ? matchGrupo[1].toLowerCase() : '';
            } 
            else if (linea.startsWith('http')) {
                const textoAnalisis = nombreCanal + ' ' + grupoCanal;
                
                // Verificar si coincide con alguna de nuestras palabras clave
                const esCanalDeseado = palabrasClave.some(kw => textoAnalisis.includes(kw));

                if (esCanalDeseado && !canalesGuardados.has(nombreCanal)) {
                    listaFinal += bloqueActual + linea + '\n';
                    canalesGuardados.add(nombreCanal);
                }
            }
        }

        fs.writeFileSync(archivoSalida, listaFinal);
        console.log(`¡Lista espectacular creada! Se guardaron ${canalesGuardados.size} canales/películas en ${archivoSalida}`);
    } catch (error) {
        console.error('Error:', error.message);
    }
}

filtrarLista();
