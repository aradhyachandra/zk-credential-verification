#!/bin/sh
# Compile the circuit and run the Groth16 trusted setup (local, for the proof-of-concept).
set -e
npx circom2 circuits/credential.circom --r1cs --wasm --sym -o build -l node_modules
cd build
npx snarkjs powersoftau new bn128 11 pot11_0.ptau
npx snarkjs powersoftau contribute pot11_0.ptau pot11_1.ptau --name="Group10" -e="$(date +%s%N)"
npx snarkjs powersoftau prepare phase2 pot11_1.ptau pot11_final.ptau
npx snarkjs groth16 setup credential.r1cs pot11_final.ptau cred_0.zkey
npx snarkjs zkey contribute cred_0.zkey credential.zkey --name="Group10 phase2" -e="$(date +%s%N)"
npx snarkjs zkey export verificationkey credential.zkey verification_key.json
npx snarkjs zkey export solidityverifier credential.zkey ../contracts/Groth16Verifier.sol
