# EMV research and Ghost Tap integration boundary

## Research source

Repository reviewed: https://github.com/AdamLaurie/RFIDIOt

The repository's `ChAP.py` implements a substantial EMV contact/contactless diagnostic flow: PPSE and AID selection, GPO, AFL-driven READ RECORD, BER-TLV decoding, AIP capability interpretation, transaction-data collection, and offline-authentication work. Its offline-authentication path follows the CA public key → issuer public key certificate → ICC public key certificate chain and includes SDA, DDA, contactless fast-DDA, and CDA handling.

Important operational distinction: the source explicitly marks its `GENERATE AC` CDA path as intrusive because it changes the card's ATC. Its offline-PIN path also performs a card verification command. Neither behavior is part of Ghost Tap's automatic read flow.

The repository is not an Android library or a drop-in Android reader backend. Its older Android socket integration is not a modern Android NFC implementation. The repository's licensing signals also need file-by-file review: the README describes GPL terms while source headers include additional non-commercial/all-rights-reserved notices. Ghost Tap has therefore not copied or vendored RFIDIOt source code.

## Ghost Tap implementation

Ghost Tap's current live path uses Android `IsoDep` and performs:

- PPSE selection and payment-application discovery
- AID selection and PDOL parsing
- GPO and AIP/AFL parsing
- AFL-directed READ RECORD
- PAN/expiry extraction from permitted EMV records
- ARQC/ATC/CID/IAD observation where returned
- Local ISO 8583 0200 construction for inspection only; it is not transmitted to an issuer
- A recorded, synthetic demo-card transport for regression testing

The new diagnostic layer adds:

- Strict AFL entry validation, including SFI, record range, and offline-authentication record count
- A bounded live record-read budget to prevent a malformed AFL from causing an unbounded APDU loop
- AIP flag interpretation for SDA, DDA, cardholder verification, terminal risk management, issuer authentication, and CDA
- Inventory of observed EMV data objects and human-readable tag names
- Presence checks for CA key index, issuer/ICC certificate components, static authentication data, signed dynamic data, CVM list, CDOL1, and DDOL
- Explicit reporting that object presence is not cryptographic verification
- Default masking of live PANs and suppression of cardholder-name values in reports

## What Ghost Tap does not claim

- It does not currently validate the CA → issuer → ICC RSA certificate chain.
- It does not claim SDA, DDA, fast-DDA, or CDA has passed cryptographic verification merely because the relevant tags exist.
- It does not send `INTERNAL AUTHENTICATE` or `GENERATE AC` during the diagnostic read.
- It does not perform offline PIN verification.
- It does not send the constructed 0200 message to a bank, issuer, acquirer, or payment network.
- The demo's test master key and 0210 response are synthetic fixtures, not issuer keys or live authorization.

Any future cryptographic verifier must use an independently sourced, license-cleared CAPK set, validate key checksums and certificate lengths, and have tests for valid, invalid, expired, and malformed chains. Any card-state-changing command must remain a separate, explicit, user-approved operation and must never be part of automatic discovery.
