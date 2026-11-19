// Minimal static file server for the demo page (no backend logic). Binds to 127.0.0.1 only and serves
// an allow-list of public files, so .env and everything else in the repo can never be fetched.
// Run:  npm run demo   ->  http://localhost:8080/demo/
const http = require("http");
const fs = require("fs");
const path = require("path");

const PORT = Number(process.env.PORT || 8080);
const ROOT = path.resolve(__dirname, "..");
const ALLOW = [
  /^\/demo\/(index\.html)?$/,
  /^\/demo\/vendor\/[\w.-]+\.js$/,
  /^\/build\/credential_js\/credential\.wasm$/,
  /^\/build\/credential\.zkey$/,
  /^\/build\/verification_key\.json$/,
  /^\/deployments\/sepolia\.json$/,
];
const TYPES = { ".html": "text/html; charset=utf-8", ".js": "text/javascript", ".json": "application/json",
  ".wasm": "application/wasm", ".zkey": "application/octet-stream" };

http.createServer((req, res) => {
  const url = decodeURIComponent(new URL(req.url, "http://x").pathname);
  if (url === "/") { res.writeHead(302, { Location: "/demo/" }); return res.end(); }
  if (req.method !== "GET" || !ALLOW.some((r) => r.test(url))) { res.writeHead(404); return res.end("not found"); }
  const file = path.join(ROOT, url.endsWith("/") ? url + "index.html" : url);
  fs.readFile(file, (err, data) => {
    if (err) { res.writeHead(404); return res.end("not found"); }
    res.writeHead(200, { "Content-Type": TYPES[path.extname(file)] || "application/octet-stream", "Cache-Control": "no-store" });
    res.end(data);
  });
}).listen(PORT, "127.0.0.1", () => console.log(`demo at http://localhost:${PORT}/demo/`));
