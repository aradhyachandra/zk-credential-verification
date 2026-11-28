// Test harness for the demo page's wallet path, for browsers without MetaMask.
//
// It serves the demo page (proxied from `npm run demo` on :8080) on http://localhost:8081/demo/ and injects a
// stand-in EIP-1193 provider as window.ethereum, so "Connect MetaMask", "Commit on-chain" and "Verify on-chain"
// run the page's real wallet code (eth_requestAccounts, wallet_switchEthereumChain, ethers BrowserProvider,
// eth_sendTransaction). The transactions are signed here in Node by the university test wallet (derived from
// the deployer key in .env, as in the Sepolia end-to-end run); the key never reaches the browser and is never
// printed. It does not test the MetaMask extension's own UI (account picker, confirm pop-ups).
//
// Run:  npm run demo   (terminal 1)     node scripts/wallet_harness.js   (terminal 2)
const http = require("http");
const { connect } = require("./sepolia_common");

const PORT = 8081;
const UPSTREAM = "http://127.0.0.1:8080";
const ORIGINS = new Set([`http://localhost:${PORT}`, `http://127.0.0.1:${PORT}`]);
const { provider, derive } = connect();
const wallet = derive("university");
const SEPOLIA = "0xaa36a7";
const log = [];

const SHIM = `
(() => {
  const listeners = {};
  window.ethereum = {
    isTestWallet: true,
    async request({ method, params = [] }) {
      const r = await fetch("/harness/rpc", { method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ method, params }) });
      const j = await r.json();
      if (j.error) { const e = new Error(j.error.message); e.code = j.error.code; e.data = j.error.data; throw e; }
      return j.result;
    },
    on(ev, fn) { (listeners[ev] ||= []).push(fn); return this; },
    removeListener(ev, fn) { listeners[ev] = (listeners[ev] || []).filter((f) => f !== fn); return this; },
  };
})();`;

async function handle(method, params) {
  switch (method) {
    case "eth_requestAccounts":
    case "eth_accounts":
      return [wallet.address];
    case "eth_chainId":
      return SEPOLIA;
    case "net_version":
      return "11155111";
    case "wallet_switchEthereumChain":
      if ((params[0]?.chainId || "").toLowerCase() === SEPOLIA) return null;
      throw Object.assign(new Error("only Sepolia is available in the test wallet"), { code: 4902 });
    case "eth_sendTransaction": {
      const p = params[0] || {};
      if (p.from && p.from.toLowerCase() !== wallet.address.toLowerCase())
        throw Object.assign(new Error("unknown from address"), { code: 4100 });
      const tx = await wallet.sendTransaction({ to: p.to, data: p.data, value: p.value || 0,
        ...(p.gas ? { gasLimit: p.gas } : {}) });
      log.push({ time: new Date().toISOString(), hash: tx.hash, to: p.to, selector: (p.data || "").slice(0, 10) });
      console.log(`sent ${tx.hash}`);
      return tx.hash;
    }
    case "personal_sign":
    case "eth_sign":
    case "eth_signTypedData_v4":
      throw Object.assign(new Error(`${method} is not supported by the test wallet`), { code: 4200 });
    default:
      return provider.send(method, params);
  }
}

http.createServer(async (req, res) => {
  const url = new URL(req.url, "http://x").pathname;
  try {
    if (req.method === "POST" && url === "/harness/rpc") {
      if (!ORIGINS.has(req.headers.origin)) { res.writeHead(403); return res.end("forbidden"); }
      let body = "";
      for await (const chunk of req) body += chunk;
      const { method, params } = JSON.parse(body);
      console.log(`rpc ${method}`);
      let out;
      try { out = { result: await handle(method, params) }; }
      catch (e) { out = { error: { code: e.code ?? -32000, message: e.shortMessage || e.message, data: e.data } }; }
      res.writeHead(200, { "Content-Type": "application/json" });
      return res.end(JSON.stringify(out));
    }
    if (req.method === "GET" && url === "/harness/ethereum.js") {
      res.writeHead(200, { "Content-Type": "text/javascript", "Cache-Control": "no-store" });
      return res.end(SHIM);
    }
    if (req.method === "GET" && url === "/harness/log") {
      res.writeHead(200, { "Content-Type": "application/json" });
      return res.end(JSON.stringify(log, null, 2));
    }
    if (req.method !== "GET") { res.writeHead(404); return res.end("not found"); }
    const up = await fetch(UPSTREAM + req.url, { redirect: "manual" });
    const type = up.headers.get("content-type") || "application/octet-stream";
    if (up.status === 302) { res.writeHead(302, { Location: up.headers.get("location") }); return res.end(); }
    let data = Buffer.from(await up.arrayBuffer());
    if (type.startsWith("text/html"))
      data = Buffer.from(data.toString("utf8").replace("<head>", '<head>\n<script src="/harness/ethereum.js"></script>'));
    res.writeHead(up.status, { "Content-Type": type, "Cache-Control": "no-store" });
    res.end(data);
  } catch (e) {
    res.writeHead(502); res.end("harness error: " + (e.message || e));
  }
}).listen(PORT, "127.0.0.1", () =>
  console.log(`wallet test harness at http://localhost:${PORT}/demo/  (test wallet ${wallet.address})`));
