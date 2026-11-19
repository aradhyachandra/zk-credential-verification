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
