const http = require('http');
const fs = require('fs');
const path = require('path');

const PORT = 8080;

const server = http.createServer((req, res) => {
    if (req.url === '/lista.m3u' || req.url === '/') {
        const filePath = path.join(__dirname, 'lista_vps_definitiva.m3u');
        fs.readFile(filePath, (err, data) => {
            if (err) {
                res.writeHead(500, { 'Content-Type': 'text/plain' });
                res.end('Error al leer la lista');
            } else {
                res.writeHead(200, {
                    'Content-Type': 'audio/x-mpegurl',
                    'Content-Disposition': 'inline; filename="lista.m3u"'
                });
                res.end(data);
            }
        });
    } else {
        res.writeHead(404, { 'Content-Type': 'text/plain' });
        res.end('No encontrado');
    }
});

server.listen(PORT, '0.0.0.0', () => {
    console.log(`Servidor IPTV escuchando en el puerto ${PORT}`);
});
