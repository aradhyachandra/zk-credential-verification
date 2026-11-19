# Sepolia transactions (run 2026-11-19T19:07:19.586Z)

Registry: [0xf25a555423867bAcB126F0304cc946302AD30D6B](https://sepolia.etherscan.io/address/0xf25a555423867bAcB126F0304cc946302AD30D6B) · Verifier: [0x36413d9da0fBf48cb6faAF775fAD5d42B8c899BE](https://sepolia.etherscan.io/address/0x36413d9da0fBf48cb6faAF775fAD5d42B8c899BE)

| Transaction | Status | Gas used | Gas price (wei) | Fee (ETH) | Block | Confirm (s) | Etherscan |
|---|---|---:|---:|---:|---:|---:|---|
| deploy Groth16Verifier | success | 2867600 | 18 | 0.0000000000516168 | 12170316 | 18.4 | [0xdf2f2da6…](https://sepolia.etherscan.io/tx/0xdf2f2da68255ccd2ed435bc7972e3a7c2bbd2fcaf7c1a22f5a6495454d158b1c) |
| deploy CredentialRegistry | success | 3991589 | 18 | 0.000000000071848602 | 12170317 | 14.1 | [0x27c2d0bf…](https://sepolia.etherscan.io/tx/0x27c2d0bf24bc64cf619b0485efe2b21021c475279cf0328c5f4d0554203a0fe4) |
| fund university wallet | success | 204600 | 18 | 0.0000000000036828 | 12170321 | 11.0 | [0x3fb7d327…](https://sepolia.etherscan.io/tx/0x3fb7d327a50989dd2f1d104c49e90cc12e534f57f76b6d490f2802e9f933d278) |
| fund employer wallet | success | 204600 | 18 | 0.0000000000036828 | 12170322 | 11.2 | [0x3f89608d…](https://sepolia.etherscan.io/tx/0x3f89608d51f695a9ce99441ff1325c8d2994332643fe487ce53b0b15cd22169b) |
| admin.addIssuer(univ) | success | 127170 | 18 | 0.00000000000228906 | 12170325 | 35.3 | [0x83332b9d…](https://sepolia.etherscan.io/tx/0x83332b9df9cab8b1ae812c45f2a550121be0ce2defdda63342ff9dc4b00930b4) |
| univ.commitCredential(C) | success | 130018 | 18 | 0.000000000002340324 | 12170326 | 9.9 | [0xf0bb57c9…](https://sepolia.etherscan.io/tx/0xf0bb57c939c99b1d87b9f7ef20a96aea32d0f2858f8903b8aeb5ba18253a33a6) |
| univ.commitCredential(C_low) [GPA 7.50 student] | success | 130018 | 18 | 0.000000000002340324 | 12170327 | 9.6 | [0xe7e05799…](https://sepolia.etherscan.io/tx/0xe7e057997216cc99502d1c482328c692f020b2786745346ca8ce02d23ec8701c) |
| employer.verifyProof(C, 8.00, n1) [honest] | success | 357577 | 17 | 0.000000000006078809 | 12170329 | 26.4 | [0xa1375cf0…](https://sepolia.etherscan.io/tx/0xa1375cf0668baa63c9bc7e35fd59bbab2f24892a044d8c374dd526b3db81e987) |
| employer.verifyProof(C, 8.00, n1) [replayed proof] (sent on-chain) | failed | 39832 | 17 | 0.000000000000677144 | 12170330 | 9.9 | [0x4ce80c6a…](https://sepolia.etherscan.io/tx/0x4ce80c6ae676edbcc4376401bd131da92a1734167f2af479989b0c16d5ba99fb) |
| employer.verifyProof(C, 8.00, n2) [after front-run attempt] | success | 357577 | 17 | 0.000000000006078809 | 12170331 | 13.7 | [0xec26afc8…](https://sepolia.etherscan.io/tx/0xec26afc8f5faad19d92e5525c1e43d24a858d44b6554528191ce5390d0532266) |
| admin.addIssuer(univ2) | success | 127170 | 17 | 0.00000000000216189 | 12170332 | 9.6 | [0x56aa18ff…](https://sepolia.etherscan.io/tx/0x56aa18ff4a25da57b23ea37aab757e8e3736938356822f60051295bbcea0e74d) |
| univ.revokeCredential(C) | success | 130129 | 16 | 0.000000000002082064 | 12170335 | 39.0 | [0x0b08faaa…](https://sepolia.etherscan.io/tx/0x0b08faaa0632d7ac5a1dc593029e5021ef40ce2124580c8eb43c08f0c7691424) |

Revert cases other than the replay were checked with eth_call (no transaction); see sepolia_e2e_output.txt.
