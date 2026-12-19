const http = require('http');
const fs = require('fs');
const path = require('path');
const zlib = require('zlib');

const PORT = Number(process.env.FRONTEND_PORT || 3000);
const API_HOST = process.env.API_HOST || '127.0.0.1';
const API_PORT = Number(process.env.API_PORT || 8080);
const ROOT = __dirname;

const MIME_TYPES = {
    '.html': 'text/html; charset=utf-8',
    '.css': 'text/css; charset=utf-8',
    '.js': 'application/javascript; charset=utf-8',
    '.json': 'application/json; charset=utf-8',
    '.svg': 'image/svg+xml',
    '.png': 'image/png',
    '.ico': 'image/x-icon'
};

const COMPRESSIBLE = new Set(['.html', '.css', '.js', '.json', '.svg']);

const CSP_HEADER = [
    "default-src 'self'",
    "script-src 'self'",
    "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com",
    "font-src 'self' https://fonts.gstatic.com",
    "img-src 'self' data: blob:",
    "connect-src 'self'",
    "frame-src 'self' blob:",
    "object-src 'self' blob:",
    "base-uri 'self'",
    "form-action 'self'",
    "frame-ancestors 'self'"
].join('; ');

function applySecurityHeaders(headers) {
    headers['Content-Security-Policy'] = CSP_HEADER;
    headers['X-Content-Type-Options'] = 'nosniff';
    headers['X-Frame-Options'] = 'SAMEORIGIN';
    headers['Referrer-Policy'] = 'strict-origin-when-cross-origin';
    headers['Permissions-Policy'] = 'camera=(), microphone=(), geolocation=()';
    return headers;
}

const server = http.createServer((req, res) => {
    const reqUrl = new URL(req.url, `http://localhost:${PORT}`);

    // Proxy /api requests to Spring Boot backend
    if (reqUrl.pathname.startsWith('/api/')) {
        const proxyReq = http.request({
            hostname: API_HOST,
            port: API_PORT,
            path: reqUrl.pathname + reqUrl.search,
            method: req.method,
            headers: { ...req.headers, host: `${API_HOST}:${API_PORT}` }
        }, (proxyRes) => {
            res.writeHead(proxyRes.statusCode || 502, proxyRes.headers);
            proxyRes.pipe(res, { end: true });
        });

        proxyReq.on('error', () => {
            res.writeHead(502, applySecurityHeaders({ 'Content-Type': 'application/json' }));
            res.end(JSON.stringify({ success: false, message: 'Backend API is currently unavailable.' }));
        });
        req.pipe(proxyReq, { end: true });
        return;
    }

    let relPath = decodeURIComponent(reqUrl.pathname);
    if (relPath === '/') relPath = '/index.html';

    const filePath = path.normalize(path.join(ROOT, relPath));
    if (!filePath.startsWith(ROOT)) {
        res.writeHead(403, applySecurityHeaders({ 'Content-Type': 'text/plain' }));
        res.end('Forbidden');
        return;
    }

    fs.stat(filePath, (err, stats) => {
        const target = (!err && stats.isFile()) ? filePath : path.join(ROOT, 'index.html');
        const ext = path.extname(target).toLowerCase();
        const headers = applySecurityHeaders({
            'Content-Type': MIME_TYPES[ext] || 'application/octet-stream',
            'Cache-Control': ext === '.html' ? 'no-cache' : 'public, max-age=3600',
            'Vary': 'Accept-Encoding'
        });

        const acceptEncoding = String(req.headers['accept-encoding'] || '');
        const useGzip = COMPRESSIBLE.has(ext) && acceptEncoding.includes('gzip');
        if (useGzip) {
            headers['Content-Encoding'] = 'gzip';
            res.writeHead(200, headers);
            fs.createReadStream(target).pipe(zlib.createGzip()).pipe(res);
        } else {
            res.writeHead(200, headers);
            fs.createReadStream(target).pipe(res);
        }
    });
});

server.listen(PORT, '127.0.0.1', () => {
    console.log(`Signatory frontend running at http://localhost:${PORT}`);
});
