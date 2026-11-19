// Shared helpers for the Sepolia scripts: reads .env (never logs secrets), builds the provider,
// the deployer wallet and the role wallets used by the end-to-end run.
const fs = require("fs");
const { ethers } = require("ethers");

function loadEnv(file = ".env") {
  if (!fs.existsSync(file)) throw new Error(".env not found - run `npm run wallet` first");
  const env = {};
  for (const line of fs.readFileSync(file, "utf8").split("\n")) {
    const m = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*)\s*$/);
    if (m) env[m[1]] = m[2];
  }
  for (const k of ["SEPOLIA_RPC_URL", "DEPLOYER_PRIVATE_KEY"])
    if (!env[k]) throw new Error(`${k} missing in .env`);
  return env;
}

function connect() {
  const env = loadEnv();
  const provider = new ethers.JsonRpcProvider(env.SEPOLIA_RPC_URL, 11155111, { staticNetwork: true });
  const deployer = new ethers.Wallet(env.DEPLOYER_PRIVATE_KEY, provider);
  // Role wallets are derived deterministically from the deployer key (test-only), so no extra
  // secrets need storing and the same addresses are reused on every run.
  const derive = (role) =>
    new ethers.Wallet(ethers.keccak256(ethers.concat([env.DEPLOYER_PRIVATE_KEY, ethers.toUtf8Bytes(role)])), provider);
  return { provider, deployer, derive };
}

const ETHERSCAN = "https://sepolia.etherscan.io";
const txLink = (h) => `${ETHERSCAN}/tx/${h}`;
const addrLink = (a) => `${ETHERSCAN}/address/${a}`;

// Retry transient RPC failures (public endpoint, load-balanced); never retry real reverts.
async function retry(fn, tries = 6) {
  for (let i = 1; ; i++) {
    try { return await fn(); }
    catch (e) {
      const revert = e.code === "CALL_EXCEPTION" || e.revert || e.reason;
      if (revert || i >= tries) throw e;
      await new Promise((r) => setTimeout(r, 2000 * i));
    }
  }
}

// Send a transaction and measure confirmation time (submit -> receipt with 1 confirmation).
async function sendAndTime(sendFn, provider) {
  const t0 = Date.now();
  const tx = await sendFn();
  const tSent = Date.now();
  const r = await tx.wait(1);
  const t1 = Date.now();
  // wait until the RPC's "latest" includes this block, so the next eth_call sees the new state
  while ((await retry(() => provider.getBlockNumber())) < r.blockNumber) await new Promise((x) => setTimeout(x, 1000));
  return {
    hash: r.hash, block: r.blockNumber, status: r.status, gasUsed: Number(r.gasUsed),
    gasPriceGwei: Number(ethers.formatUnits(r.gasPrice, "gwei")),
    feeEth: ethers.formatEther(r.gasUsed * r.gasPrice),
    submitMs: tSent - t0, confirmMs: t1 - t0, etherscan: txLink(r.hash),
  };
}

module.exports = { loadEnv, connect, txLink, addrLink, retry, sendAndTime, ETHERSCAN };
