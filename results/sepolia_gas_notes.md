# Why gas on Sepolia is higher than on the local chain (notes, not for the report)

**Report wording (agreed):** "Gas on Sepolia was higher than on the local chain because Sepolia runs a newer protocol
upgrade that charges more for new storage; we use the local figures as the mainnet-equivalent comparison."

## Background (read 2026-11-20)
- Sepolia activated the Glamsterdam upgrade on 2026-10-06 (EIP-7773 activation table; EF blog 2026-09-17 and 2026-10-16).
  Hoodi and mainnet dates are not set. Hoodi was postponed, and EIP-8037/8038 were still under discussion (EF blog 2026-11-06).
- EIP-8037 "State Creation Gas Cost Increase" was in Last Call (deadline 2026-11-01), not Final. Its parameters:
  - CPSB (cost per state byte) = 1530.
  - New account = 120 state bytes, which is 183,600 gas.
  - New storage slot = 64 state bytes, which is 97,920 gas. This replaces the 20,000 SSTORE set cost.
  - Code deposit = 1530 per byte, which replaces 200 per byte.

## Measured vs spec

| Case | Measured extra gas | EIP-8037 alone | Residual |
|---|---:|---:|---:|
| ETH transfer to a fresh address (204,600 vs 21,000) | 183,600 | 183,600 | 0 |
| Deploy Groth16Verifier (1,720 B runtime; 2,867,600 vs 425,076) | 2,442,524 | 2,439,524 | 3,000 |
| Deploy CredentialRegistry (2,446 B runtime; 3,991,589 vs 583,347) | 3,408,242 | 3,405,242 | 3,000 |
| One zero→nonzero SSTORE (e.g. addIssuer 127,170 vs 45,150) | 82,020 | 77,920 | 4,100 |

The residuals are probably EIP-8038 execution charges, but EIP-8038 was not read, so this is unconfirmed.

Sources: https://eips.ethereum.org/EIPS/eip-8037 · https://eips.ethereum.org/EIPS/eip-7773 ·
https://blog.ethereum.org/2026/09/17/glamsterdam-testnet-announcement · https://blog.ethereum.org/2026/11/06/glamsterdam-8037-8038
