// Deploys Groth16Verifier and CredentialRegistry to Sepolia with the deployer wallet from .env.
// Run:  npm run compile && node scripts/deploy_sepolia.js
// Writes deployments/sepolia.json (addresses, tx hashes, gas, confirmation times).
const fs = require("fs");
const { ethers } = require("ethers");
const { connect, addrLink, sendAndTime, retry } = require("./sepolia_common");

async function main() {
  const { provider, deployer } = connect();
  const C = JSON.parse(fs.readFileSync("build/contracts.json"));
  const net = await retry(() => provider.getNetwork());
  const bal = await retry(() => provider.getBalance(deployer.address));
  console.log(`network chainId ${net.chainId} | deployer ${deployer.address} | balance ${ethers.formatEther(bal)} ETH`);

  async function deploy(name, art, ...args) {
    const f = new ethers.ContractFactory(art.abi, art.evm.bytecode.object, deployer);
    let contract;
    const rec = await sendAndTime(async () => { contract = await f.deploy(...args); return contract.deploymentTransaction(); }, provider);
    const address = await contract.getAddress();
    console.log(`${name.padEnd(18)} ${address}  gas ${rec.gasUsed}  confirmed in ${(rec.confirmMs / 1000).toFixed(1)} s  ${rec.etherscan}`);
    return { address, addressLink: addrLink(address), ...rec };
  }

  const verifier = await deploy("Groth16Verifier", C["Groth16Verifier.sol"].Groth16Verifier);
  const registry = await deploy("CredentialRegistry", C["CredentialRegistry.sol"].CredentialRegistry, verifier.address);

  const out = {
    network: "sepolia", chainId: Number(net.chainId), deployedAt: new Date().toISOString(),
    deployer: deployer.address, solc: require("solc").version(),
    contracts: { Groth16Verifier: verifier, CredentialRegistry: registry },
  };
  fs.mkdirSync("deployments", { recursive: true });
  fs.writeFileSync("deployments/sepolia.json", JSON.stringify(out, null, 2) + "\n");
  console.log("written deployments/sepolia.json");
}
main().then(() => process.exit(0)).catch((e) => { console.error(e.shortMessage || e.message); process.exit(1); });
