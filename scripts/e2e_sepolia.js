// End-to-end test against the contracts deployed on Sepolia (deployments/sepolia.json).
// Run:  node scripts/e2e_sepolia.js
//
// Same cases as scripts/e2e_test.js (ganache), on a public testnet:
//  - expected-PASS cases are mined transactions: gas, fee, block, tx hash and confirmation time are recorded;
//  - expected-REVERT cases are checked with eth_call from the attacker's address (no gas spent), except the
//    replayed proof, which is ALSO sent as a real transaction so a rejected tx is visible on Etherscan.
// Roles: admin = deployer; university and employer are test wallets derived from the deployer key and
// topped up with a small amount of Sepolia ETH; univ2 and eve only appear in eth_calls (no funds needed).
const fs = require("fs");
const crypto = require("crypto");
const { ethers } = require("ethers");
const snarkjs = require("snarkjs");
const { buildPoseidon } = require("circomlibjs");
const { connect, addrLink, retry, sendAndTime } = require("./sepolia_common");

const WASM = "build/credential_js/credential.wasm";
const ZKEY = "build/credential.zkey";
const VKEY = JSON.parse(fs.readFileSync("build/verification_key.json"));
const C = JSON.parse(fs.readFileSync("build/contracts.json"));
const D = JSON.parse(fs.readFileSync("deployments/sepolia.json"));

// Fixed gas limits (generous: Sepolia runs Glamsterdam, where new storage slots and code cost extra
// "state gas"); only gas actually used is paid. Fixed limits also let the replay be sent on-chain.
const GAS = { addIssuer: 500000n, commitCredential: 500000n, revokeCredential: 500000n, verifyProof: 1000000n };
const TOPUP_MIN = ethers.parseEther("0.002"), TOPUP_TO = ethers.parseEther("0.003");

const log = [];
const out = (s = "") => { console.log(s); log.push(s); };
const results = [];
const txs = [];

const toCalldata = (p) => ({
  a: [p.pi_a[0], p.pi_a[1]],
  b: [[p.pi_b[0][1], p.pi_b[0][0]], [p.pi_b[1][1], p.pi_b[1][0]]],
  c: [p.pi_c[0], p.pi_c[1]],
});
const reasonOf = (e) => e.revert?.args?.[0] ?? e.reason ?? e.shortMessage ?? e.message;

async function main() {
  const { provider, deployer, derive } = connect();
  const admin = new ethers.NonceManager(deployer);
  const univW = derive("university"), employerW = derive("employer");
  const univ = new ethers.NonceManager(univW), employer = new ethers.NonceManager(employerW);
  const univ2 = ethers.Wallet.createRandom().address, eve = ethers.Wallet.createRandom().address;
  const abi = C["CredentialRegistry.sol"].CredentialRegistry.abi;
  const regAddr = D.contracts.CredentialRegistry.address;
  const reg = (signerOrAddr) => new ethers.Contract(regAddr, abi,
    typeof signerOrAddr === "string" ? new ethers.VoidSigner(signerOrAddr, provider) : signerOrAddr);

  let lastBlock = await retry(() => provider.getBlockNumber());
  const record = (name, rec) => { txs.push({ name, ...rec }); lastBlock = Math.max(lastBlock, rec.block); return rec; };

  // ------------------------------------------------------------ fund the role wallets (test ETH)
  out("CSD436 Group 10 - ZK credential verification, end-to-end on Sepolia");
  out(`registry ${regAddr}  ${addrLink(regAddr)}`);
  out(`verifier ${D.contracts.Groth16Verifier.address}  ${addrLink(D.contracts.Groth16Verifier.address)}`);
  out(`admin ${deployer.address} | university ${univW.address} | employer ${employerW.address}`);
  for (const [name, w] of [["university", univW], ["employer", employerW]]) {
    const bal = await retry(() => provider.getBalance(w.address));
    if (bal < TOPUP_MIN) {
      const value = TOPUP_TO - bal;
      const rec = record(`fund ${name} wallet`, await sendAndTime(() => admin.sendTransaction({ to: w.address, value }), provider));
      out(`  funded ${name} with ${ethers.formatEther(value)} ETH  ${rec.etherscan}`);
    }
  }

  // step(): eth_call first (at the latest block we know is mined); expected PASS -> send and mine it
  async function step(name, expect, who, method, args, { alsoSend = false } = {}) {
    const c = reg(who);
    let status, detail, rec;
    try {
      await retry(() => c[method].staticCall(...args, { blockTag: lastBlock }));
      status = "PASS";
    } catch (e) {
      if (!(e.code === "CALL_EXCEPTION" || e.revert || e.reason)) throw e;
      status = "REVERT"; detail = `"${reasonOf(e)}"`;
    }
    if (status === "PASS" && expect === "PASS") {
      rec = record(name, await sendAndTime(() => c[method](...args, { gasLimit: GAS[method] }), provider));
      if (rec.status !== 1) { status = "REVERT"; detail = "mined but reverted"; }
      else detail = `gas = ${rec.gasUsed}, confirmed in ${(rec.confirmMs / 1000).toFixed(1)} s`;
    }
    if (status === "REVERT" && alsoSend) {
      // send the rejected call anyway (fixed gas limit skips estimation) to get an on-chain failed tx
      const t0 = Date.now();
      const tx = await c[method](...args, { gasLimit: GAS[method] });
      let r;
      try { r = await tx.wait(1); } catch (e) { r = e.receipt; }
      const fr = { hash: r.hash, block: r.blockNumber, status: r.status, gasUsed: Number(r.gasUsed),
        gasPriceGwei: Number(ethers.formatUnits(r.gasPrice, "gwei")), feeEth: ethers.formatEther(r.gasUsed * r.gasPrice),
        confirmMs: Date.now() - t0, etherscan: `https://sepolia.etherscan.io/tx/${r.hash}` };
      rec = record(name + " (sent on-chain)", fr);
      detail += `; sent anyway -> mined with status ${fr.status} (failed), gas ${fr.gasUsed}`;
    }
    results.push({ name, expect, status, detail, tx: rec?.hash, etherscan: rec?.etherscan });
    out(`  ${status === expect ? "ok " : "!! "}${status.padEnd(7)} ${name.padEnd(62)} ${detail}`);
    if (rec) out(`             ${rec.etherscan}`);
  }

  // ------------------------------------------------------------ credential data (fresh each run)
  const poseidon = await buildPoseidon();
  const H = (arr) => poseidon.F.toObject(poseidon(arr.map(BigInt)));
  const salt = BigInt("0x" + crypto.randomBytes(16).toString("hex"));
  const cred = { studentId: 10001n, degree: 1n, gpa: 842n, salt };                 // B.Tech, GPA 8.42
  const commitment = H([cred.studentId, cred.degree, cred.gpa, cred.salt]);
  const low = { studentId: 10002n, degree: 1n, gpa: 750n, salt: salt + 1n };        // GPA 7.50
  const lowCommitment = H([low.studentId, low.degree, low.gpa, low.salt]);

  const now = Number((await retry(() => provider.getBlock("latest"))).timestamp);
  const EXP = BigInt(now + 3600);
  const runId = Date.now();
  let ctr = 1;
  const newNonce = () => BigInt(ethers.id(`sepolia-run-${runId}-request-${ctr++}`)) >> 8n;   // unique, < field size

  async function prove(c, commit, threshold, nonce, verifierAddr, expiry) {
    const input = { commitment: commit.toString(), threshold: threshold.toString(), nonce: nonce.toString(),
      verifierAddr: BigInt(verifierAddr).toString(), expiry: expiry.toString(),
      studentId: c.studentId.toString(), degree: c.degree.toString(), gpa: c.gpa.toString(), salt: c.salt.toString() };
    const t0 = process.hrtime.bigint();
    const { proof, publicSignals } = await snarkjs.groth16.fullProve(input, WASM, ZKEY);
    return { proof, publicSignals, ms: Number(process.hrtime.bigint() - t0) / 1e6, cd: toCalldata(proof) };
  }
  const vp = (p, thr, n, exp) => [p.cd.a, p.cd.b, p.cd.c, commitment, thr, n, exp];

  out(`commitment = Poseidon(10001, B.Tech, 842, salt) = ${commitment.toString().slice(0, 20)}...`);
  out("");
  out("  Issuer management and commitment");
  await step("admin.addIssuer(univ)", "PASS", admin, "addIssuer", [univW.address]);
  await step("eve.addIssuer(eve)                       [non-admin]", "REVERT", eve, "addIssuer", [eve]);
  await step("univ.commitCredential(C)", "PASS", univ, "commitCredential", [commitment]);
  await step("univ.commitCredential(C)                 [duplicate]", "REVERT", univW.address, "commitCredential", [commitment]);
  await step("eve.commitCredential(X)                  [not an issuer]", "REVERT", eve, "commitCredential", [12345n]);
  await step("univ.commitCredential(C_low)             [GPA 7.50 student]", "PASS", univ, "commitCredential", [lowCommitment]);

  out("");
  out("  Zero-knowledge verification (threshold GPA >= 8.00)");
  const T = 800n;
  const n1 = newNonce();
  const p1 = await prove(cred, commitment, T, n1, employerW.address, EXP);
  out(`  proof generated by student in ${p1.ms.toFixed(0)} ms (off-chain verify: ${(await snarkjs.groth16.verify(VKEY, p1.publicSignals, p1.proof)) ? "valid" : "INVALID"})`);
  await step("employer.verifyProof(C, 8.00, n1)        [honest]", "PASS", employer, "verifyProof", vp(p1, T, n1, EXP));
  await step("employer.verifyProof(C, 8.00, n1)        [replayed proof]", "REVERT", employer, "verifyProof", vp(p1, T, n1, EXP), { alsoSend: true });

  const n2 = newNonce();
  const p2 = await prove(cred, commitment, T, n2, employerW.address, EXP);
  await step("eve.verifyProof(C, 8.00, n2)             [front-run: copied proof]", "REVERT", eve, "verifyProof", vp(p2, T, n2, EXP));
  await step("employer.verifyProof(C, 8.00, n2)        [after front-run attempt]", "PASS", employer, "verifyProof", vp(p2, T, n2, EXP));

  const n3 = newNonce();
  const p3 = await prove(cred, commitment, 700n, n3, employerW.address, EXP);
  await step("employer.verifyProof(C, 8.00, n3)        [proof was for 7.00]", "REVERT", employerW.address, "verifyProof", vp(p3, T, n3, EXP));

  const n4 = newNonce();
  const p4 = await prove(cred, commitment, T, n4, employerW.address, EXP);
  const bad = JSON.parse(JSON.stringify(p4.cd)); bad.a[0] = (BigInt(bad.a[0]) + 1n).toString();
  await step("employer.verifyProof(C, 8.00, n4)        [tampered proof]", "REVERT", employerW.address, "verifyProof", [bad.a, p4.cd.b, p4.cd.c, commitment, T, n4, EXP]);

  const n5 = newNonce(); const PAST = BigInt(now - 10);
  const p5 = await prove(cred, commitment, T, n5, employerW.address, PAST);
  await step("employer.verifyProof(C, 8.00, n5)        [expired proof]", "REVERT", employerW.address, "verifyProof", vp(p5, T, n5, PAST));

  for (const [label, c, commit] of [
    ["student with GPA 7.50 tries to prove GPA >= 8.00", low, lowCommitment],
    ["claims GPA 9.00 for commitment C (wrong data)", { ...cred, gpa: 900n }, commitment]]) {
    let status;
    try { await prove(c, commit, T, newNonce(), employerW.address, EXP); status = "PROOF"; } catch { status = "NO PROOF"; }
    out(`  ${status === "NO PROOF" ? "ok " : "!! "}${status.padEnd(9)}${label.padEnd(60)} witness generation fails`);
    results.push({ name: label, expect: "NO PROOF", status });
  }

  out("");
  out("  Revocation");
  await step("admin.addIssuer(univ2)", "PASS", admin, "addIssuer", [univ2]);
  await step("univ2.revokeCredential(C)                [not original issuer]", "REVERT", univ2, "revokeCredential", [commitment]);
  await step("univ.revokeCredential(C)", "PASS", univ, "revokeCredential", [commitment]);
  const n6 = newNonce();
  const p6 = await prove(cred, commitment, T, n6, employerW.address, EXP);
  await step("employer.verifyProof(C, 8.00, n6)        [after revocation]", "REVERT", employerW.address, "verifyProof", vp(p6, T, n6, EXP));

  // ------------------------------------------------------------ summary
  const mined = txs.filter((t) => t.status === 1 && !t.name.startsWith("fund"));
  const conf = mined.map((t) => t.confirmMs / 1000).sort((a, b) => a - b);
  const median = conf.length % 2 ? conf[(conf.length - 1) / 2] : (conf[conf.length / 2 - 1] + conf[conf.length / 2]) / 2;
  const passed = results.filter((r) => r.status === r.expect).length;
  out("");
  out(`  Confirmation time (submit -> 1 confirmation, ${conf.length} successful registry txs): median ${median.toFixed(1)} s, min ${conf[0].toFixed(1)} s, max ${conf[conf.length - 1].toFixed(1)} s`);
  out(`  RESULT: ${passed}/${results.length} cases behaved as expected`);

  const stamp = new Date().toISOString();
  fs.writeFileSync("results/sepolia_e2e_output.txt", log.join("\n") + "\n");
  fs.writeFileSync("results/sepolia_results.json", JSON.stringify({ network: "sepolia", ranAt: stamp, deployment: D,
    roles: { admin: deployer.address, university: univW.address, employer: employerW.address, univ2, eve },
    results, transactions: txs, confirmationSeconds: { median, min: conf[0], max: conf[conf.length - 1] } }, null, 2) + "\n");

  // human-readable table of every transaction (deployment + this run)
  const rows = [
    ["deploy Groth16Verifier", D.contracts.Groth16Verifier], ["deploy CredentialRegistry", D.contracts.CredentialRegistry], ...txs.map((t) => [t.name, t])];
  const md = [`# Sepolia transactions (run ${stamp})`, "",
    `Registry: [${regAddr}](${addrLink(regAddr)}) · Verifier: [${D.contracts.Groth16Verifier.address}](${addrLink(D.contracts.Groth16Verifier.address)})`, "",
    "| Transaction | Status | Gas used | Gas price (wei) | Fee (ETH) | Block | Confirm (s) | Etherscan |",
    "|---|---|---:|---:|---:|---:|---:|---|",
    ...rows.map(([n, t]) => `| ${n.replace(/\s{2,}/g, " ")} | ${t.status === 1 ? "success" : "failed"} | ${t.gasUsed} | ${Math.round(t.gasPriceGwei * 1e9)} | ${t.feeEth} | ${t.block} | ${(t.confirmMs / 1000).toFixed(1)} | [${t.hash.slice(0, 10)}…](${t.etherscan}) |`),
    "", `Revert cases other than the replay were checked with eth_call (no transaction); see sepolia_e2e_output.txt.`, ""];
  fs.writeFileSync("results/sepolia_transactions.md", md.join("\n"));
  process.exit(passed === results.length ? 0 : 1);
}
main().catch((e) => { console.error(e.shortMessage || e.message); process.exit(1); });
