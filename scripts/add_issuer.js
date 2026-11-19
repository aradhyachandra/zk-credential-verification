// Admin action for the demo: authorise an address (e.g. your MetaMask account) as a university issuer
// on the Sepolia CredentialRegistry, using the admin (deployer) wallet from .env.
// Run:  node scripts/add_issuer.js 0xYourAddress
const fs = require("fs");
const { ethers } = require("ethers");
const { connect, sendAndTime, retry } = require("./sepolia_common");

async function main() {
  const addr = process.argv[2];
  if (!addr || !ethers.isAddress(addr)) throw new Error("usage: node scripts/add_issuer.js <address>");
  const { provider, deployer } = connect();
  const D = JSON.parse(fs.readFileSync("deployments/sepolia.json"));
  const reg = new ethers.Contract(D.contracts.CredentialRegistry.address,
    ["function addIssuer(address)", "function isIssuer(address) view returns (bool)"], deployer);
  if (await retry(() => reg.isIssuer(addr))) return console.log(`${addr} is already an issuer`);
  const r = await sendAndTime(() => reg.addIssuer(addr, { gasLimit: 500000n }), provider);
  console.log(`addIssuer(${addr}) status ${r.status}, gas ${r.gasUsed}, confirmed in ${(r.confirmMs / 1000).toFixed(1)} s`);
  console.log(r.etherscan);
}
main().then(() => process.exit(0)).catch((e) => { console.error(e.shortMessage || e.message); process.exit(1); });
