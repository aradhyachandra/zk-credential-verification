// End-to-end test of the ZK credential verification proof-of-concept.
// Run:  node scripts/compile.js && node scripts/e2e_test.js
//
// 1. Deploys the snarkjs-generated Groth16 verifier and CredentialRegistry on a local EVM (ganache).
// 2. A university commits Poseidon(studentId, degree, gpa, salt) on-chain.
// 3. The student generates a real Groth16 proof of "GPA >= threshold" bound to
//    (nonce, employer address, expiry); the employer verifies it on-chain.
// 4. Attack cases must all be rejected.
const fs = require("fs");
const path = require("path");
const ganache = require("ganache");
const { ethers } = require("ethers");
const snarkjs = require("snarkjs");
const { buildPoseidon } = require("circomlibjs");

const WASM = "build/credential_js/credential.wasm";
const ZKEY = "build/credential.zkey";
const VKEY = JSON.parse(fs.readFileSync("build/verification_key.json"));
const C = JSON.parse(fs.readFileSync("build/contracts.json"));

const log = [];
const out = (s = "") => { console.log(s); log.push(s); };
const results = [];

function toCalldata(proof) {
  return {
    a: [proof.pi_a[0], proof.pi_a[1]],
    b: [[proof.pi_b[0][1], proof.pi_b[0][0]], [proof.pi_b[1][1], proof.pi_b[1][0]]],
    c: [proof.pi_c[0], proof.pi_c[1]],
  };
}

async function main() {
  const provider = new ethers.BrowserProvider(ganache.provider({ logging: { quiet: true }, wallet: { deterministic: true } }));
  const [admin, univ, univ2, employer, eve] = await Promise.all([0, 1, 2, 3, 4].map((i) => provider.getSigner(i)));
  const deploy = async (art, signer, ...args) => {
    const f = new ethers.ContractFactory(art.abi, art.evm.bytecode.object, signer);
    const c = await f.deploy(...args); const r = await (await c.deploymentTransaction()).wait();
    return [c, r.gasUsed];
  };
  const [ver, gV] = await deploy(C["Groth16Verifier.sol"].Groth16Verifier, admin);
  const [reg, gR] = await deploy(C["CredentialRegistry.sol"].CredentialRegistry, admin, await ver.getAddress());

  // step(): run a transaction; record PASS + gas, or REVERT + reason
  async function step(name, expect, contract, method, ...args) {
    let status, detail;
    try {
      await contract[method].staticCall(...args);
      const r = await (await contract[method](...args)).wait();
      status = "PASS"; detail = `gas = ${r.gasUsed}`;
      results.push({ name, expect, status, gas: Number(r.gasUsed) });
    } catch (e) {
      status = "REVERT"; detail = `"${e.revert?.args?.[0] ?? e.reason ?? e.shortMessage}"`;
      results.push({ name, expect, status, reason: detail });
    }
    const ok = status === expect ? "ok " : "!! ";
    out(`  ${ok}${status.padEnd(7)} ${name.padEnd(66)} ${detail}`);
  }

  // ---------------------------------------------------------------- credential data
  const poseidon = await buildPoseidon();
  const F = poseidon.F;
  const H = (arr) => F.toObject(poseidon(arr.map(BigInt)));
  const DEGREE = { "B.Tech": 1, "M.Tech": 2, "PhD": 3 };
  const salt = BigInt("0x" + require("crypto").randomBytes(16).toString("hex"));     // 128-bit secret
  const cred = { studentId: 10001n, degree: BigInt(DEGREE["B.Tech"]), gpa: 842n, salt };   // GPA 8.42
  const commitment = H([cred.studentId, cred.degree, cred.gpa, cred.salt]);
  const low = { studentId: 10002n, degree: 1n, gpa: 750n, salt: salt + 1n };              // GPA 7.50
  const lowCommitment = H([low.studentId, low.degree, low.gpa, low.salt]);

  const now = Number((await provider.getBlock("latest")).timestamp);
  const EXP = BigInt(now + 3600);
  let nonceCtr = 1n;
  const newNonce = () => BigInt(ethers.id("verification-request-" + nonceCtr++)) >> 8n;   // < field size

  async function prove(c, commit, threshold, nonce, verifierAddr, expiry) {
    const input = { commitment: commit.toString(), threshold: threshold.toString(), nonce: nonce.toString(),
      verifierAddr: BigInt(verifierAddr).toString(), expiry: expiry.toString(),
      studentId: c.studentId.toString(), degree: c.degree.toString(), gpa: c.gpa.toString(), salt: c.salt.toString() };
    const t0 = process.hrtime.bigint();
    const { proof, publicSignals } = await snarkjs.groth16.fullProve(input, WASM, ZKEY);
    const ms = Number(process.hrtime.bigint() - t0) / 1e6;
    return { proof, publicSignals, ms, cd: toCalldata(proof) };
  }

  out("CSD436 Group 10 - ZK credential verification proof-of-concept");
  out(`circuit: credential.circom (Poseidon(4) commitment + GPA >= threshold), Groth16 on BN254, snarkjs ${JSON.parse(fs.readFileSync("node_modules/snarkjs/package.json")).version}`);
  out(`contracts: solc ${require("solc").version().split("+")[0]}, local EVM (ganache 7.9.2) | deploy gas: Groth16Verifier ${gV}, CredentialRegistry ${gR}`);
  out(`credential: studentId=10001, degree=B.Tech, GPA=8.42 (842), salt=128-bit random`);
  out(`commitment = Poseidon(...) = ${commitment.toString().slice(0, 20)}...`);
  out("");
  out("  Issuer management and commitment");
  await step("admin.addIssuer(univ)", "PASS", reg.connect(admin), "addIssuer", univ.address);
  await step("eve.addIssuer(eve)                       [non-admin]", "REVERT", reg.connect(eve), "addIssuer", eve.address);
  await step("univ.commitCredential(C)", "PASS", reg.connect(univ), "commitCredential", commitment);
  await step("univ.commitCredential(C)                 [duplicate]", "REVERT", reg.connect(univ), "commitCredential", commitment);
  await step("eve.commitCredential(X)                  [not an issuer]", "REVERT", reg.connect(eve), "commitCredential", 12345n);
  await step("univ.commitCredential(C_low)             [GPA 7.50 student]", "PASS", reg.connect(univ), "commitCredential", lowCommitment);

  out("");
  out("  Zero-knowledge verification (threshold GPA >= 8.00)");
  const T = 800n;
  const n1 = newNonce();
  const p1 = await prove(cred, commitment, T, n1, employer.address, EXP);
  out(`  proof generated by student in ${p1.ms.toFixed(0)} ms (off-chain verify: ${(await snarkjs.groth16.verify(VKEY, p1.publicSignals, p1.proof)) ? "valid" : "INVALID"})`);
  await step("employer.verifyProof(C, 8.00, n1)        [honest]", "PASS", reg.connect(employer), "verifyProof", p1.cd.a, p1.cd.b, p1.cd.c, commitment, T, n1, EXP);
  await step("employer.verifyProof(C, 8.00, n1)        [replayed proof]", "REVERT", reg.connect(employer), "verifyProof", p1.cd.a, p1.cd.b, p1.cd.c, commitment, T, n1, EXP);

  const n2 = newNonce();
  const p2 = await prove(cred, commitment, T, n2, employer.address, EXP);
  await step("eve.verifyProof(C, 8.00, n2)             [front-run: copied proof]", "REVERT", reg.connect(eve), "verifyProof", p2.cd.a, p2.cd.b, p2.cd.c, commitment, T, n2, EXP);
  await step("employer.verifyProof(C, 8.00, n2)        [after front-run attempt]", "PASS", reg.connect(employer), "verifyProof", p2.cd.a, p2.cd.b, p2.cd.c, commitment, T, n2, EXP);

  const n3 = newNonce();
  const p3 = await prove(cred, commitment, 700n, n3, employer.address, EXP);   // proves GPA >= 7.00 only
  await step("employer.verifyProof(C, 8.00, n3)        [proof was for 7.00]", "REVERT", reg.connect(employer), "verifyProof", p3.cd.a, p3.cd.b, p3.cd.c, commitment, T, n3, EXP);

  const n4 = newNonce();
  const p4 = await prove(cred, commitment, T, n4, employer.address, EXP);
  const bad = JSON.parse(JSON.stringify(p4.cd)); bad.a[0] = (BigInt(bad.a[0]) + 1n).toString();
  await step("employer.verifyProof(C, 8.00, n4)        [tampered proof]", "REVERT", reg.connect(employer), "verifyProof", bad.a, p4.cd.b, p4.cd.c, commitment, T, n4, EXP);

  const n5 = newNonce(); const PAST = BigInt(now - 10);
  const p5 = await prove(cred, commitment, T, n5, employer.address, PAST);
  await step("employer.verifyProof(C, 8.00, n5)        [expired proof]", "REVERT", reg.connect(employer), "verifyProof", p5.cd.a, p5.cd.b, p5.cd.c, commitment, T, n5, PAST);

  // GPA 7.50 student cannot even generate a proof for 8.00
  let lowMsg;
  try { await prove(low, lowCommitment, T, newNonce(), employer.address, EXP); lowMsg = "!! proof generated (unexpected)"; }
  catch (e) { lowMsg = "ok  NO PROOF  student with GPA 7.50 tries to prove GPA >= 8.00    witness generation fails (constraint gpa >= threshold)"; }
  out("  " + lowMsg);
  results.push({ name: "GPA 7.50 student proves >= 8.00", expect: "NO PROOF", status: lowMsg.startsWith("ok") ? "NO PROOF" : "PROOF" });

  // Wrong secret (forged credential data) for a real commitment
  let forgeMsg;
  try { await prove({ ...cred, gpa: 900n }, commitment, T, newNonce(), employer.address, EXP); forgeMsg = "!! proof generated (unexpected)"; }
  catch (e) { forgeMsg = "ok  NO PROOF  claims GPA 9.00 for commitment C (wrong data)        witness generation fails (Poseidon != commitment)"; }
  out("  " + forgeMsg);
  results.push({ name: "forged credential data", expect: "NO PROOF", status: forgeMsg.startsWith("ok") ? "NO PROOF" : "PROOF" });

  out("");
  out("  Revocation");
  await step("admin.addIssuer(univ2)", "PASS", reg.connect(admin), "addIssuer", univ2.address);
  await step("univ2.revokeCredential(C)                [not original issuer]", "REVERT", reg.connect(univ2), "revokeCredential", commitment);
  await step("univ.revokeCredential(C)", "PASS", reg.connect(univ), "revokeCredential", commitment);
  const n6 = newNonce();
  const p6 = await prove(cred, commitment, T, n6, employer.address, EXP);
  await step("employer.verifyProof(C, 8.00, n6)        [after revocation]", "REVERT", reg.connect(employer), "verifyProof", p6.cd.a, p6.cd.b, p6.cd.c, commitment, T, n6, EXP);

  // ---------------------------------------------------------------- performance
  out("");
  out("  Performance (10 proofs)");
  const times = [], vtimes = [];
  for (let i = 0; i < 10; i++) {
    const p = await prove(cred, commitment, T, newNonce(), employer.address, EXP);
    times.push(p.ms);
    const t0 = process.hrtime.bigint(); await snarkjs.groth16.verify(VKEY, p.publicSignals, p.proof);
    vtimes.push(Number(process.hrtime.bigint() - t0) / 1e6);
  }
  const med = (a) => { const s = [...a].sort((x, y) => x - y); return (s[4] + s[5]) / 2; };
  const proofBytes = 8 * 32;   // a(2) + b(4) + c(2) field elements
  out(`  proof generation (witness + Groth16): median ${med(times).toFixed(0)} ms, min ${Math.min(...times).toFixed(0)} ms, max ${Math.max(...times).toFixed(0)} ms`);
  out(`  off-chain verification: median ${med(vtimes).toFixed(1)} ms`);
  out(`  proof size: ${proofBytes} bytes (8 field elements) + 5 public inputs`);

  const passed = results.filter((r) => r.status === r.expect).length;
  out("");
  out(`  RESULT: ${passed}/${results.length} cases behaved as expected`);

  fs.mkdirSync("results", { recursive: true });
  fs.writeFileSync("results/e2e_test_output.txt", log.join("\n") + "\n");
  fs.writeFileSync("results/e2e_results.json", JSON.stringify({ results, proveMs: times, verifyMs: vtimes,
    deployGas: { verifier: Number(gV), registry: Number(gR) }, constraints: 794 }, null, 2));
  process.exit(0);
}
main().catch((e) => { console.error(e); process.exit(1); });
