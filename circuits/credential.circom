pragma circom 2.1.6;

include "circomlib/circuits/poseidon.circom";
include "circomlib/circuits/comparators.circom";
include "circomlib/circuits/bitify.circom";

// Proves: "I know (studentId, degree, gpa, salt) such that
//          Poseidon(studentId, degree, gpa, salt) == commitment  AND  gpa >= threshold"
// without revealing studentId, degree, gpa or salt.
// GPA is an integer scaled by 100 (8.42 -> 842).
// nonce, verifierAddr and expiry are public inputs that bind the proof to one
// verification request, one caller and one time window (replay / front-running protection).
template CredentialThreshold() {
    // ---- public inputs (order = order of public signals) ----
    signal input commitment;
    signal input threshold;
    signal input nonce;
    signal input verifierAddr;
    signal input expiry;

    // ---- private inputs (known only to the student) ----
    signal input studentId;
    signal input degree;
    signal input gpa;
    signal input salt;

    // 1. The hidden credential matches the on-chain commitment
    component h = Poseidon(4);
    h.inputs[0] <== studentId;
    h.inputs[1] <== degree;
    h.inputs[2] <== gpa;
    h.inputs[3] <== salt;
    h.out === commitment;

    // 2. Range checks (needed for a sound comparison), then gpa >= threshold
    component gpaBits = Num2Bits(16);
    gpaBits.in <== gpa;
    component thrBits = Num2Bits(16);
    thrBits.in <== threshold;
    component ge = GreaterEqThan(16);
    ge.in[0] <== gpa;
    ge.in[1] <== threshold;
    ge.out === 1;

    // 3. Bind the public context into the proof (constraints so they cannot be swapped)
    signal nonceSq;
    nonceSq <== nonce * nonce;
    signal addrSq;
    addrSq <== verifierAddr * verifierAddr;
    signal expSq;
    expSq <== expiry * expiry;
}

component main {public [commitment, threshold, nonce, verifierAddr, expiry]} = CredentialThreshold();
