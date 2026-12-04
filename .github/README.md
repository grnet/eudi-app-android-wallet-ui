# EUDI Wallet, GRNET fork

A fork of the [EUDI Wallet reference app](https://github.com/eu-digital-identity-wallet/eudi-app-android-wallet-ui)
for GRNET's demo deployment at [demo.eudiw.grnet.gr](https://demo.eudiw.grnet.gr/).
Upstream's own README is [at the root](../README.md).

## Branches

| Branch | What |
| --- | --- |
| `grnet` | default: upstream `main` plus the changes below |
| `main` | tracks upstream `main`, unchanged |
| `deploy-okeanos-*`, `local-deploy*` | earlier builds for the okeanos VM deployment, kept for reference |

## What differs from upstream

**Its own package.** `applicationId` is `eu.europa.ec.euidi.grnet`, so the build
installs beside the official app. The `dev` flavour adds `.dev`, making it
`eu.europa.ec.euidi.grnet.dev`. The app is named "EUDI Wallet GR", short
enough to fit under a launcher icon. The code namespace is unchanged.

**The `dev` flavour's backend comes from build arguments** rather than being
hardcoded:

| Property | What | Default |
| --- | --- | --- |
| `issuerUrls` | issuers to offer, comma-separated, one entry per issuer | upstream's two dev issuers |
| `walletProviderUrl` | the wallet provider | upstream's dev wallet provider |

The defaults are upstream's own `dev` values, so a build without the properties
behaves exactly like upstream's. The `demo` flavour is untouched.

**gov.gr branding, beside the EUDI Wallet logo**, as in the verifier UI at
[demo.eudiw.grnet.gr/verifier-ui](https://demo.eudiw.grnet.gr/verifier-ui/home),
so the build is easy to tell apart from the reference app. Nothing replaces
the EUDI logo:

- the home header shows the EUDI logo at 36dp and the gov.gr BETA logo beside
  it at 44dp, the larger of the two (`AppIconAndText`)
- the splash shows it beneath the EUDI mark (`SplashScreen`)
- the `dev` launcher icon follows the official Gov.gr Wallet icon's layout:
  the same steep diagonal, the EUDI mark on white where that icon shows ID
  cards, and the emblem of the Hellenic Republic, in white, on gov.gr blue in
  the same position
  (`resources-logic/src/dev/res/drawable/ic_launcher_*_grnet.xml`)

The drawables are converted from the verifier UI's `assets/logo_govgr_pos.svg`
with the paths, colours and fill rules unchanged, per the
[gov.gr brand guide](https://guide.services.gov.gr/docs/brand): no distortion,
cropping or recolouring.

The launcher's emblem is taken unmodified from the gov.gr design system's logo
for dark backgrounds,
[govgr-logo.svg](https://guide.services.gov.gr/assets/files/govgr-logo-fa78bc13be038eeb3bf10456fd8ece3b.svg):
white, with the cross painted solid. The logo for light backgrounds leaves the
cross unpainted, which on blue shows as a blue hole. It sits on gov.gr blue,
`#003476`. The icon's layers, bottom to top: white, the EUDI mark, the blue,
the emblem. At the official icon's position the emblem reaches slightly past
the adaptive icon's 66dp safe zone, though still inside a full circle mask.

The properties become `BuildConfig.ISSUER_URLS` and
`BuildConfig.WALLET_PROVIDER_URL`, set in
`build-logic/convention/src/main/kotlin/AndroidLibraryConventionPlugin.kt` and
read by `core-logic/src/dev/.../WalletCoreConfigImpl.kt`.

**TS12 card payments are accepted as transaction data**, for the WE BUILD PA2
payment demo: a relying party sends `transaction_data` of type
`urn:eudi:sca:payment:1` with the payment credential's query, the wallet shows
the payment before Share, and wallet-core binds its hash into the key binding
JWT. wallet-core declares only the QES types, so the app declares this one
(`core-logic/.../transactiondata/ScaPayment.kt`) and registers it in the `dev`
flavour beside them, which also lets the transaction log read payments back.

- The payload is read leniently: TS12's members this wallet does not show are
  ignored, but payee name, a numeric amount and currency are required, and a
  request without them is rejected as `invalid_transaction_data`.
- The request screen shows "Payment to approve" expanded, payee and amount
  first, with no eIDAS trust framework row (`TransactionDataTransformer`).
- The amount is shown with its ISO 4217 code in the currency's minor units,
  e.g. `38.00 EUR`, whatever the device's locale, and is never rounded.
- No `amr` claim yet: it has to report the factors actually used at unlock.

**Payment cards are shown as cards**, a WE BUILD SCA-Card (DPC) as its
issuer's display meta-data describes it (rb-sca-card-dpc §2.9 and §4), read
through wallet-core's `CardDisplay` and drawn by `PaymentCardFace`
(`ui-logic/.../component/PaymentCard.kt`): the card art for the active theme,
with "•••• •••• •••• 1234" and the expiry date over it, at the positions and
sizes the issuer uses on its card choice page. The expiry is the credential's
validity, as there too, since the display meta-data has none. The art is the
copy wallet-core keeps on the device (`CardArtStore`), the one the credential
selector shows. A credential without display meta-data is shown as before.

- Documents: listed under Finance, whatever the card issuer's type of
  credential, with the art as a thumbnail, the card's name, its network and
  last four digits, and no count of instances, as a card is reused, not used up.
- Document details and "Card added" after issuance: the card itself, above its
  data.
- Confirm payment: the screen is titled as a payment, not as data sharing; the
  relying party is labelled "Requested by", told apart from the payee; the
  payment comes first, with its amount, its payee and the card it is bound
  to, then the data shared with it; the button reads "Pay 38.00 EUR"; the date
  is shown in the device's time zone, and the card's DCQL query id is no
  longer listed.
- After the payment: "Payment approved" and what was approved, to whom; never
  "paid", as the wallet does not learn whether the payment went through.
- In the lists of data requested and shared, a card is named only, without
  its art or last four digits: those are display meta-data, never presented
  to the verifier (rb-sca-card-dpc §2.9), and showing them there would
  suggest the merchant receives them.

**A request from a browser opens as a sheet over the page**, not the whole
wallet. Credential Manager starts `DcApiActivity`
(`assembly-logic/.../ui/DcApiActivity.kt`), which now holds the Digital
Credentials API intent filter instead of `MainActivity`: a translucent window
with a panel along the bottom, 70% of the screen's height, over the page. It
draws no scrim: Android's credential selector leaves its dim under the window,
and a scrim of its own dimmed the page a second time. The panel runs the wallet's own request, authentication, loading and
result screens, which return the response and finish it, so the browser stays
where it was. There is no unlock first, as before: the requested values stay
hidden until the user authenticates to approve.

- In the sheet the request screen has a close button instead of back. A tap on
  the page cancels the request while it is shown; once approved, only the
  result screen's Close finishes, so the response is not lost.
- A payment whose card key requires the user says above Pay how it will be
  approved: "You will confirm with your fingerprint or screen lock." This is
  in the wallet's own window too.
- The close button stays in place while the payment is approved, and cancels
  the request as on the confirmation, until the user has authenticated: then
  it goes, while the response is sent, its room kept so that nothing moves.
  Outside the sheet, the loading screen keeps upstream's five seconds before
  it can be cancelled.
- The sheet is drawn in the activity's window, not as a Material
  `ModalBottomSheet`, which opens a dialog window whose context is not the
  activity: the screens finish the activity and show the device's prompt
  through that context.

An SD-JWT VC's `iat`, `exp` and `nbf` are shown as dates, titled Issued,
Expires and Valid from, instead of seconds since 1970, for every credential
(`DocumentHelper`).

## Building for the demo

    ./gradlew assembleDevRelease \
        -PissuerUrls=https://demo.eudiw.grnet.gr/frontend \
        -PwalletProviderUrl=https://demo.eudiw.grnet.gr/wallet-provider

The issuer URL is the issuer's **frontend**, not the backend at `/issuer`. As
upstream designed it, the frontend is the credential issuer a wallet talks to:
it serves the signed metadata this app requires, and its metadata sends the
credential requests on to the backend. The backend's own metadata is unsigned,
so pointed there the app shows "Issuance blocked".

Release signing reads a keystore from `sign` at the repository root, and its
alias and password from `androidKeyAlias` and `androidKeyPassword` in
`local.properties`, or else from `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`,
as upstream's does. Both files are git-ignored. Keep one keystore for every
build: an APK signed with a different key cannot be installed over the previous
one.

The keystore is GRNET's, generated 2026-09-28: alias `grnet-eudi-wallet`, RSA
4096, valid to 2056, certificate SHA-256
`03:BC:66:5B:AC:9C:9F:24:BE:95:93:81:AC:24:2D:8A:47:EC:05:30:35:8D:53:AE:D4:EC:89:72:7D:23:AB:12`.
GitHub secrets cannot be read back, so the copy in the repository's secrets is
not a backup; keep the file and its password safe elsewhere.

`-PversionCode` sets the version code, 1 if not given. An APK installs over
another only if its version code is not lower.

## Releases

`.github/workflows/apk-build.yml` builds the `devDebug` APK, debuggable and not
minified, so stack traces from users' phones are readable. With
`-PsignDebugWithReleaseKey=true` it is signed with GRNET's keystore, like a
release. It publishes two kinds of release:

- `latest`, "EUDI Wallet GR, latest": the HEAD of `grnet`, rebuilt when a
  pull request is merged into `grnet`, not on every push. Always the release
  marked Latest, so this link is always the build to install:
  `https://github.com/grnet/eudi-app-android-wallet-ui/releases/latest/download/eudi-wallet-gr.apk`
- `preview-<branch>`, "EUDI Wallet GR, preview of <branch>": the HEAD of any
  other branch, built on demand, for partners to try a branch that is not
  merged. A pre-release, never Latest; a new run on the same branch replaces
  it, so its link stays the same, e.g.
  `https://github.com/grnet/eudi-app-android-wallet-ui/releases/download/preview-feat-direct-to-fingerprint/eudi-wallet-gr.apk`.
  Its version name ends in `-preview`.

Both are built by hand from Actions → APK build → Run workflow, keeping "Use
workflow from" on `grnet` and naming the branch to build: `grnet` rebuilds
`latest`, any other publishes its preview. Or:

    gh -R grnet/eudi-app-android-wallet-ui workflow run apk-build.yml -f branch=feat/direct-to-fingerprint

A `v*` tag still makes a permanent release, but not the Latest one.

Each release carries `eudi-wallet-gr.apk`, its SHA-256, and in its notes the
commit and branch it was built from, the endpoints it was built for, the
wallet-core version and where it came from, and the signing certificate. The
version code is the workflow's run number, and the version name is
`<year>.<month>.<run>-<commit>`. All of them come from the one workflow, so
the version code rises across them and each APK installs over the one before,
whichever it was, keeping the wallet's documents; but not over a newer one,
so a preview built before the latest `latest` is built again to install over
it.

The workflow needs these repository settings:

| Name | Kind | What |
| --- | --- | --- |
| `ANDROID_KEYSTORE_B64` | secret | the keystore `sign`, base64 |
| `ANDROID_KEY_ALIAS` | variable | its alias, `grnet-eudi-wallet`; not secret |
| `ANDROID_KEY_PASSWORD` | secret | its password, for the store and the key |

The endpoints are not repository settings: `ISSUER_URLS` and
`WALLET_PROVIDER_URL`, the `issuerUrls` and `walletProviderUrl` build
arguments, are set in the workflow's `env`, so a change to them is a commit. The
wallet accepts credential offers only from the issuers in `ISSUER_URLS`, so an
issuer it must work with, such as a testbed's, is added there. A run started by
hand reads the workflow, and so these values, from the branch it is run from
(usually `grnet`), not from the branch it builds.

The published APK is signed with a different key from the debug builds of
`install-debug.sh`, which use the default debug key, under the same package
name, so a phone holds one or the other: uninstall the one to install the other.

## Worth knowing

**The issuance redirect is shared with the official app.** Both register
`eu.europa.ec.euidi://authorization`, the redirect the authorization server
sends the browser back to, so with both installed Android may ask which app
should handle it. The scheme is left as is because the authorization server
must accept that redirect exactly.

**Issuers are trusted through the EU Trusted Lists, then GRNET's own CAs.**
Upstream's `dev` flavour trusts only the EU test lists at
`trustedlist.serviceproviders.eudiw.dev`, and requires an issuer's metadata to be
signed by a certificate on them. GRNET's CAs are not, so upstream's app blocks
our issuer with "Issuance blocked" before sending it anything. This flavour
tries the EU lists first and falls back to four anchors bundled in
`resources-logic/src/dev/res/raw/`:

| Anchor | Trusted for |
| --- | --- |
| `grnet_iaca.pem`, the IACA in `WEBUILD/pki` | PIDs, the issuer's signed metadata, and relying parties' access certificates |
| `webuild_trust_registry.pem`, the WE BUILD Trust Registry root (WP4 Group 5) | PIDs, the issuer's signed metadata, and relying parties' access certificates |
| `grnet_pid_provider.pem`, GRNET's PID provider certificate in the ETSI TS 119 412-6 profile (`WEBUILD/pki/etsi-profile`), self-signed | PIDs |
| `webuild_wrpac_ca.pem`, the CA of WE BUILD's WRPAC providers list | relying parties' access certificates, and the issuer's signed metadata when an access certificate under it signs it, as the WE BUILD ITB's issuer does |

The issuer signs both its PIDs and its metadata with a document signer under
the IACA. The WE BUILD root covers access certificates issued by the Trust
Registry, such as the one onboarded for GRNET. The WRPAC providers list has a
CA of its own under the same subject, which the root does not cover, hence
`webuild_wrpac_ca.pem`.

**Relying parties are trusted the same way**: a request signed with an access
certificate is accepted if the EU lists or one of the anchors above trust
its chain. Left to itself, `configureReaderAuthentication` uses the EU lists
alone, and blocks any GRNET relying party ("Presentation blocked"). Unknown
relying parties are still blocked.

The status list's signature still goes through wallet-core's own trust, the EU
lists alone; it is `INFORM`, so it does not block.

wallet-core builds its trusted-list source internally and does not expose it, so
`core-logic/src/dev/.../GrnetTrust.kt` rebuilds the same pipeline from the same
ETSI library and hands the combined source to `configureIssuerTrust` and
`configureReaderAuthentication`. The EU lists are downloaded twice as a result,
once by wallet-core and once by `GrnetTrust`.

**When the IACA is reissued**, replace `grnet_iaca.pem` with the new
`ca/root-ca-grnet.pem` and release a new build: until then the app rejects
everything under the new root.

**The wallet provider does not check the app's identity yet.** Its platform
key attestation validation is disabled. If it is enabled, it must list this
build's package, `eu.europa.ec.euidi.grnet.dev`, and the SHA-256 digest of
**our** signing certificate, not upstream's.

**The wallet-core library is GRNET's release of it**, `0.33.0-grnet.1`, from
the Maven repository of
[grnet/eudi-lib-android-wallet-core](https://github.com/grnet/eudi-lib-android-wallet-core)
on GitHub Pages. Its changes from upstream `0.33.0` are to the Android
credential selector: sharp 144 px credential icons, where upstream's 48 px
ones come out speckled, and a TS12 payment shown as a payment, with the payee,
the amount and the card, rather than the DPC as an identity document. The card
is shown by its own name, last four digits and card art, which its issuer
delivers with it as the WE BUILD DPC rulebook specifies, and the app reads the
same card display and card art for its own screens. The selector also offers
a credential when a verifier asks for an array claim by element, as the
reference verifier asks for a PID's `["nationalities", null]`. An app can also
set the title the selector shows for a credential type, and a failure of the
card art store can no longer stop the Digital Credentials API registration. The
fork's README lists them, and the fork exists so GRNET changes can ship as
releases. `settings.gradle.kts` takes
its three artifacts, in `*-grnet.N` versions, from that repository only, and
`eudiWalletCore` in `gradle/libs.versions.toml` pins the version. To build
against a local build of the library, pass `-PgrnetMavenUrl=file:///path/to/repo`;
the library's own README says how to produce one.

wallet-core in turn takes GRNET's release of the OpenID4VCI library,
`0.16.1-grnet.1`, which keeps the card display the issuer sends. It comes from
[grnet/eudi-lib-jvm-openid4vci-kt](https://github.com/grnet/eudi-lib-jvm-openid4vci-kt)'s
own Maven repository, which `settings.gradle.kts` also lists;
`-PgrnetOpenId4VciMavenUrl=file:///path/to/repo` points it at a local build.
