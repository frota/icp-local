# PKI Local

[Português (Brasil)](README.md) · **English**

Build your certificate chain, issue test identities, and sign PDFs in a desktop application.

**Java 17 · Swing · Maven.** Certificate authorities, certificates, and tools in one window. The application appears as **ICP Local**, with a Portuguese interface. UI labels below match the application.

[Highlights](#highlights) · [Run](#run) · [First steps](#first-steps) · [Certificates](#certificates) · [Sign PDFs](#sign-pdfs) · [Data and care](#data-and-care) · [Development](#development)

> [!IMPORTANT]
> Generated certificates are local certificates for development and testing. They have no official ICP-Brasil trust or accreditation.

---

<a id="highlights"></a>
## ✨ Highlights

### 🔗 From root to end-entity certificate

Create self-signed root authorities and intermediate authorities. Use either to issue website certificates, CPF and CNPJ identities, and electronic seals.

### 🌐 TLS for your development environment

Issue certificates for `localhost`, domains, wildcards, and IPv4/IPv6 addresses. Export the certificate, key, and chain in the formats your server uses.

### 🪪 Brazilian identities for testing

Try CPF and CNPJ A1/A3 profiles and SE-S/SE-H seals. Input validation covers CPF (individual taxpayer IDs) and CNPJ (legal entity IDs), including alphanumeric CNPJ.

### 🖊️ Sign PDFs in the same window

Open a P12/PFX, preview your PDF, and sign it with or without a visible stamp. Position the stamp in the preview and customize its image and text.

### 💾 Your files, on your computer

Records live in your user folder, with password-protected private keys in PKCS#12 files. Search by name, inspect details, rename, and export through the interface.

### 🎨 Light or dark

Change the theme through **Exibir → Tema** (View → Theme) or **Configurações** (Settings). The application remembers the theme, window size, and position between sessions.

---

<a id="run"></a>
## 📦 Run

You need **JDK 17 or later**, a graphical environment, and internet access for the first build to download Maven and dependencies. The included Maven Wrapper pins the Maven version; you must install and select the JDK in your environment.

From the project folder, build, verify, and open the application:

**Windows — PowerShell**

```powershell
java -version
.\mvnw.cmd clean verify
.\mvnw.cmd compile exec:java
```

**Linux / macOS**

```sh
java -version
sh mvnw clean verify
sh mvnw compile exec:java
```

### Run or share the JAR

The build produces a JAR with dependencies included:

```sh
java -jar target/pki-local-1.0.0-SNAPSHOT.jar
```

Share this JAR to distribute the application. Recipients need **Java 17 or later** and a graphical environment. This version has no installer.

<a id="first-steps"></a>
## 🚀 First steps

1. Open **Autoridades Raiz → Criar raiz** (Root Authorities → Create root). Enter a record name, common name (CN), validity period, and key profile. Set and confirm the new PKCS#12 password.
2. To build a chain with an intermediate, use **Autoridades Intermediárias** (Intermediate Authorities) and select your root. Issuance requires the root's password; the new PKCS#12 has an independent password.
3. In **Certificados de Websites** (Website Certificates), **Certificados CPF** (CPF Certificates), or **Certificados CNPJ e selos eletrônicos** (CNPJ Certificates and Electronic Seals), choose a valid issuer and fill in the holder's details. Enter the issuer's password and set a password for the new certificate.
4. Select the record and use **Exportar** (Export) to obtain the files you need. **Detalhes** (Details) lets you inspect the certificate.

To sign a PDF with a P12/PFX you already have, go straight to **Ferramentas → Assinar PDF** (Tools → Sign PDF).

> [!TIP]
> Keep your passwords and back up your files. Record passwords are not saved in preferences or metadata; without them, protected private keys cannot be recovered.

<a id="certificates"></a>
## 🔐 Certificates

### Root and intermediate authorities

Roots offer **RSA 4096**, **EC Brainpool P512r1**, or **ML-DSA-87** (post-quantum), with a default validity of 20 years. RSA and EC use SHA-512 signatures; ML-DSA-87 uses its own signature algorithm. Each creation generates a new private key.

Intermediates offer **RSA 2048**, **EC P-384**, or **ML-DSA-65** (post-quantum) and are signed by a local root. Their validity is limited to ten years and the root's expiration date. They issue end-entity certificates, with no further intermediates below them.

All root and intermediate profile combinations are supported. The profile defines the new CA's key; the certificate signature depends on the issuer's key. For example: **ML-DSA-87** root → intermediate with an **ML-DSA-65** key and certificate signed with **ML-DSA-87** → RSA/EC end-entity certificate signed with **ML-DSA-65**. The new CAs can issue the existing website and local ICP-Brasil certificate profiles. Existing options and default selections are preserved.

The new identities retain the PEM, DER, and PKCS#12 formats. Acceptance by external applications depends on their support for ML-DSA and the chosen chain. End-entity keys and PDF signing algorithms remain RSA/EC.

### Websites

Use **EC P-256** (default) or **RSA 2048** for TLS server certificates. The CN is automatically included in the SAN; additional DNS names and IPs can be entered one per line. Wildcards such as `*.example.com`, internationalized domains, and local names are supported. Enter names or IPs without a protocol or port.

The default validity is five years, bounded by the issuing chain. The signature depends on the issuer's key, independently of the key chosen for the website.

### CPF, CNPJ, and electronic seals

| Holder | Available profiles | Maximum validity in the application |
| --- | --- | --- |
| CPF | Legacy A1 and A3 | A1: 1 year; A3: 5 years |
| CNPJ | Legacy A1 and A3, SE-S and SE-H | A1/SE-S: 1 year; A3/SE-H: 5 years |

These profiles use **RSA 2048** or **EC Brainpool P256r1**, with validity also bounded by the chain. CPF requires a name, taxpayer ID, and birth date. Legacy CNPJ includes the representative's details; seals use the legal entity's details without requiring a representative.

**A3 and SE-H are software simulations**, with exportable keys. There is no token, HSM, or PKCS#11 integration. The eleven-year SE-H profile is not implemented. Default policy OIDs are local test placeholders with no official assignment.

### Exports

| Format | Contents and purpose | Available for |
| --- | --- | --- |
| PEM / DER certificate | Public certificate, without a private key | All records |
| PKCS#12 — P12/PFX | Password-protected private key, certificate, and available chain | All records |
| PEM / PKCS#8 private key | Key with its own password or without a password, as required by the destination | Websites, CPF, and CNPJ/seals |
| PEM issuer chain | Intermediate, when present, followed by the root | Websites, CPF, and CNPJ/seals |
| PEM fullchain | End-entity certificate and intermediate, when present, without the root | Websites, CPF, and CNPJ/seals |

Exporting a key requires the record password. **Renomear** (Rename) changes only the display name; create another certificate to change its CN, validity, or other signed data.

<a id="sign-pdfs"></a>
## 🖊️ Sign PDFs

1. In **Ferramentas → Assinar PDF** (Tools → Sign PDF), select the PDF and **P12/PFX** file, enter the password, and click **Carregar certificados** (Load certificates).
2. Select a certificate with a private key. Use **Carregar prévia** (Load preview) to view the document, browse pages, and adjust zoom; selecting the PDF through **Procurar** (Browse) loads the preview automatically.
3. Optionally, enable **Incluir estampa visual** (Include visible stamp). Drag to position it and use the bottom-right corner to resize it. Customize the image, additional text, and CPF/CNPJ display.
4. Click **Assinar e salvar** (Sign and save) and choose a destination. The suggested name ends in `-assinado.pdf`; the original is preserved. When finished, open the PDF or its folder from the window.

Signing uses SHA-256 with RSA or EC, including Brainpool, and embeds the chain available in the P12. Additional signatures can be added through incremental saving. The stamp is optional: without it, the cryptographic signature remains in the document.

The certificate must be valid and allow digital signatures when a key usage extension is present. Encrypted or certified PDFs and PDFs with locked fields are rejected. This version does not check chain trust or revocation and does not include timestamping, ICP-Brasil policies, or long-term validation. Signing with a local certificate does not grant it official trust.

<a id="data-and-care"></a>
## 💾 Data and care

Records live in **`${user.home}/.icp-local/`** — typically `%USERPROFILE%\.icp-local\` on Windows and `~/.icp-local/` on Linux/macOS:

```text
.icp-local/
├── roots/           Root authorities
├── intermediates/   Intermediate authorities
├── websites/        TLS certificates
├── cpf/             Individual certificates
└── cnpj/            Legal entity certificates and seals
```

Each record has its own folder with `identity.p12`, `certificate.pem`, and `metadata.properties`. Intermediates store the root in `issuer.pem`; websites, CPF, and CNPJ/seals store the chain in `issuers.pem`. These copies allow chain exports even after the issuer's record is deleted.

- **Backup:** copy the `.icp-local` folder while no operations are running, and keep passwords separately in a safe place.
- **Deletion:** removes that record's files, including its private key, after confirmation. It does not revoke certificates, remove previous exports, or delete records issued by it.
- **Preferences:** the theme and window geometry use Java's preference storage, separate from the certificate folder.
- **Cancellation:** an ongoing cryptographic operation may need to finish before cancellation or application shutdown completes.

The application does not import CSRs, install certificates into system trust stores, or publish CRLs, OCSP, or certificate transparency records. URLs configured in certificate extensions are only recorded; the application does not publish or query them.

---

<a id="development"></a>
## 🛠️ Development and verification

| Component | Purpose |
| --- | --- |
| Java 17 / Swing | Desktop application and background tasks |
| FlatLaf 3.7 / MigLayout 11.4.2 | Themes, scaling, and forms |
| Bouncy Castle 1.86 | X.509 certificates, keys, and PKCS#12 |
| Apache PDFBox 3.0.8 | PDF preview and signing |
| JUnit Jupiter 5.14.1 | Automated tests |
| Maven Shade | JAR with dependencies included |

Code lives under `io.github.frota.pkilocal`: `app` initializes and connects services, `ui` contains the window and themes, `feature` groups functionality, and `settings` handles preferences. Interface text lives in the `messages.properties` bundle.

Run the full verification with:

```powershell
.\mvnw.cmd clean verify
```

Tests cover input validation, certificates and chains, persistence, exports, passwords, cancellation, preferences, and PDF signatures. They use temporary directories and in-memory preferences.

Optional graphical tests require a desktop session and open temporary windows:

```powershell
.\mvnw.cmd '-Ddesktop.smoke=true' '-Dtest=DesktopSmokeTest,RootDesktopSmokeTest,IntermediateDesktopSmokeTest,WebsiteDesktopSmokeTest,IcpDesktopSmokeTest,DateTimeDesktopTest,PdfSignDesktopSmokeTest' test
```

On Linux/macOS, replace `.\mvnw.cmd` with `sh mvnw`. For a manual review, open the JAR, create and export a certificate, sign a PDF, check both themes, and reopen the application to verify preferences.

## License and credits

This project's code is licensed under the [MIT license](LICENSE). Icons and other third-party materials retain their respective licenses; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
