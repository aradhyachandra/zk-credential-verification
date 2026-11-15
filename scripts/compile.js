// Compiles both contracts with solc 0.8.24 -> build/contracts.json
const solc = require("solc"), fs = require("fs");
const src = (f) => ({ content: fs.readFileSync("contracts/" + f, "utf8") });
const input = { language: "Solidity",
  sources: { "Groth16Verifier.sol": src("Groth16Verifier.sol"), "CredentialRegistry.sol": src("CredentialRegistry.sol") },
  settings: { optimizer: { enabled: true, runs: 200 }, outputSelection: { "*": { "*": ["abi", "evm.bytecode.object"] } } } };
const out = JSON.parse(solc.compile(JSON.stringify(input)));
(out.errors || []).forEach((e) => console.log(e.severity, e.formattedMessage));
fs.writeFileSync("build/contracts.json", JSON.stringify(out.contracts));
console.log("solc", solc.version(), "compiled:", Object.keys(out.contracts).join(", "));
