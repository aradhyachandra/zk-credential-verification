# Demo page test (browser, Sepolia) — 2026-11-20

Page: `demo/index.html` served by `npm run demo`, opened in a Chromium-based browser without MetaMask.
The two transactions were sent from Node with the test wallets, because no wallet extension was available.
The proof itself was generated in the browser.

| Check | Result |
|---|---|
| Page loads deployment, reads Sepolia via public RPC | ok (block 12170376) |
| Commitment computed in browser (poseidon-lite) equals circomlibjs | match: `2154411861…4107333` |
| University test wallet commits that commitment (Node) | gas 130006, block 12170380, 14.2 s — [0xe096ad94…](https://sepolia.etherscan.io/tx/0xe096ad94d92b7a992089920b9081b4fda5da107bd59ebfbcbd8113302437da34) |
| Page detects the commitment is on-chain | "Already on-chain, committed by 0xe611d1f8…" |
| Proof generated in browser (snarkjs 0.7.5) | 248 ms, off-chain check valid |
| "Simulate only" (eth_call as employer) | accepted |
| Browser proof submitted by employer test wallet (Node) | gas 357553, block 12170387, 14.0 s — [0x971eaa11…](https://sepolia.etherscan.io/tx/0x971eaa11d76f41c52efb7f4d7d6c23b5a8eec02b03ea4db655b3db3a279def2b) |
| "Replay proof" button | rejected: "nonce used (replay)" |
| New proof (132 ms), simulated from a different address | rejected: "invalid proof" |
| Same new proof, simulated as the employer | accepted |
| GPA 7.50 vs threshold 8.00 | no proof: "GPA 7.50 is below 8.00 (circuit constraint fails)" |
| Phone width (375 px) | no horizontal scroll |

Not tested here: signing through MetaMask ("Connect MetaMask", "Commit on-chain", "Verify on-chain").

## Wallet path test (stand-in wallet) — 2026-11-28

`scripts/wallet_harness.js` serves the same page on http://localhost:8081/demo/ and injects a stand-in
EIP-1193 provider as `window.ethereum`. The page's own wallet code runs unchanged: `eth_requestAccounts`,
`wallet_switchEthereumChain`, ethers `BrowserProvider.getSigner()`, `eth_estimateGas`, `eth_sendTransaction`.
The transactions are signed in Node by the university test wallet `0xe611d1f8…` (an authorised issuer);
the key never reaches the browser. The same account was used as issuer and as employer, as one MetaMask
account would be.

| Step (clicked in the page) | Result |
|---|---|
| Connect MetaMask | "Connected 0xe611d1f804…7e28bC81 · 0.0030 ETH · authorised issuer" |
| New random salt → Commit on-chain | gas 130018, block 12230484, 23.7 s on the page — [0x147460ab…](https://sepolia.etherscan.io/tx/0x147460ab4a263738f9d25dba6d5b0c20372fcd5b59f6eff9f1ac4042206137c3) |
| New nonce → Generate proof | 215 ms, off-chain check valid, 256 bytes |
| Verify on-chain | ProofVerified, threshold 800, gas 357577, block 12230488, 70.0 s on the page — [0x829d9e64…](https://sepolia.etherscan.io/tx/0x829d9e64b15d7630b8cbe0e72c70953f9b34a93c5bb17692008e973694194521) |
| Replay proof | rejected: "nonce used (replay)" |

The page's times run from the click to the moment the public RPC returns the receipt, so they include the
eth_call pre-check and receipt polling. Inclusion itself, from the harness send time to the block timestamp,
took 16 s (commit) and 30 s (verify).

Still not tested: the MetaMask extension's own UI (unlock, account picker, confirm pop-ups). Those need the
user's password and clicks in the extension, which this setup cannot do.
