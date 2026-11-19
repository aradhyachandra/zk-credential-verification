// Copies the browser builds used by demo/index.html into demo/vendor (versions pinned in package-lock.json).
// Run:  node scripts/vendor_demo.js
// poseidon-lite is CommonJS only, so its 4-input Poseidon (4 small files) is wrapped here with a tiny
// require() shim into one browser script exposing window.poseidon4 - no bundler needed.
const fs = require("fs");
const path = require("path");

const V = "demo/vendor";
fs.mkdirSync(V, { recursive: true });
const ver = (p) => JSON.parse(fs.readFileSync(`node_modules/${p}/package.json`)).version;

fs.copyFileSync("node_modules/ethers/dist/ethers.umd.min.js", `${V}/ethers-${ver("ethers")}.umd.min.js`);
fs.copyFileSync("node_modules/snarkjs/build/snarkjs.min.js", `${V}/snarkjs-${ver("snarkjs")}.min.js`);

const base = "node_modules/poseidon-lite";
const mods = ["poseidon4", "poseidon/index", "poseidon/unstringify", "constants/4"];
const body = mods.map((m) => {
  const src = fs.readFileSync(path.join(base, m + ".js"), "utf8");
  return `${JSON.stringify(m)}: function (module, exports, require) {\n${src}\n}`;
}).join(",\n");
const out = `// poseidon-lite ${ver("poseidon-lite")} (MIT) - poseidon4 only, wrapped for the browser by scripts/vendor_demo.js
(function () {
var defs = {
${body}
};
var cache = {};
function load(id) {
  if (cache[id]) return cache[id].exports;
  var module = (cache[id] = { exports: {} });
  var dir = id.indexOf("/") >= 0 ? id.slice(0, id.lastIndexOf("/")) : "";
  defs[id](module, module.exports, function (rel) {
    var parts = (dir ? dir + "/" + rel : rel).split("/"), res = [];
    parts.forEach(function (p) { if (p === "..") res.pop(); else if (p !== "." && p !== "") res.push(p); });
    var key = res.join("/");
    return load(defs[key] ? key : key + "/index");
  });
  return module.exports;
}
window.poseidon4 = load("poseidon4").poseidon4;
})();
`;
fs.writeFileSync(`${V}/poseidon-lite-${ver("poseidon-lite")}-poseidon4.js`, out);
for (const f of fs.readdirSync(V)) console.log(f, fs.statSync(path.join(V, f)).size, "bytes");
