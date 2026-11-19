// Creates a fresh random TEST-ONLY deployer wallet for Sepolia and writes it to .env.
// The private key goes straight into .env (gitignored, file mode 600) and is never printed;
// only the address is shown, so it can be funded from a faucet.
// Run:  node scripts/new_wallet.js
// Refuses to run if .env already holds a key, so an existing (possibly funded) wallet is never overwritten.
const fs = require("fs");
const { ethers } = require("ethers");

const ENV = ".env";
const RPC = "https://ethereum-sepolia-rpc.publicnode.com";

if (fs.existsSync(ENV) && /^DEPLOYER_PRIVATE_KEY=/m.test(fs.readFileSync(ENV, "utf8"))) {
  console.error(".env already contains DEPLOYER_PRIVATE_KEY - not overwriting it.");
  process.exit(1);
}

const wallet = ethers.Wallet.createRandom();
const lines = [
  "# Sepolia deployment settings - TEST-ONLY wallet, never use it on mainnet. Do not commit.",
  `SEPOLIA_RPC_URL=${RPC}`,
  `DEPLOYER_PRIVATE_KEY=${wallet.privateKey}`,
  `DEPLOYER_ADDRESS=${wallet.address}`,
  "",
];
fs.writeFileSync(ENV, lines.join("\n"), { mode: 0o600 });
fs.chmodSync(ENV, 0o600);

console.log("New test deployer wallet written to .env (key not shown).");
console.log("Address:", wallet.address);
console.log(`Fund it with Sepolia ETH, then check: https://sepolia.etherscan.io/address/${wallet.address}`);
