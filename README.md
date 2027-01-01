# PDF Privacy Protector

**100% offline** privacy toolkit available in **two ready-to-use editions** inside this repository:

1. **PC Desktop Edition (`pc_app/`) — Recommended for Windows / macOS / Linux**:
   Standalone offline desktop app (Python Tkinter GUI + PyMuPDF + Pillow, optional Tesseract OCR & PyInstaller `.exe` builder). See [`pc_app/PC_SETUP_GUIDE.md`](pc_app/PC_SETUP_GUIDE.md).
2. **Android & Adaptive Wide-Screen Edition (`app/`)**:
   Native Kotlin, Jetpack Compose, and Material 3 app with **Split-Pane Redaction Studio** on PC/ChromeOS/tablets (`>= 840dp`) and tabbed review on phones.

## Privacy & Security Guarantees

- **Zero Network Access**: `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are explicitly removed in `AndroidManifest.xml` using `tools:node="remove"`.
- **Zero Cloud / Zero Tracking**: Firebase, analytics, ads, OkHttp, Retrofit, and telemetry SDKs are disabled/excluded.
- **Zero-Permission File Access**: Uses Android Storage Access Framework (`OpenDocument` / `CreateDocument`). No broad storage permissions requested.
- **Bundled Offline ML Models**: Uses bundled on-device ML Kit artifacts (`text-recognition:16.0.1`, `barcode-scanning:17.3.0`, `face-detection:16.1.7`) — no runtime downloads needed.
- **Irreversible Redaction Engine**: Pages are rasterized, redaction boxes are permanently burned into bitmap pixels (`isAntiAlias = false`, opaque fill), and a **brand-new `PDDocument`** is generated containing only the flattened page images. Original text streams, hidden OCR layers, annotations, AcroForms, outlines, thumbnails, attachments, and metadata/XMP are discarded.
- **6-Point Post-Redaction Audit**: Re-opens the output PDF to verify:
  1. Document integrity & page count
  2. Copy/search/text layer emptiness & zero leaked strings
  3. Raw decompressed content stream scan
  4. Metadata & XMP sanitization audit
  5. Zero annotations & AcroForm fields
  6. Zero embedded files/attachments
- **Secure Temporary Hygiene**: Confidential working files stay in app-private `cacheDir/vault_tmp` and are overwritten with zeros before deletion. Cloud backup is completely disabled (`allowBackup="false"`).
- **Zero PII Logging**: Extracted document text and personal values are never logged or stored in history (Room stores metadata counts only).

## Supported PII Detection Categories

- **Personal Identity**: Name, Father's/Mother's/Spouse/Family member names, DOB, Age, Gender, Initials/Signatory, Face/Photograph regions, Signature/Ink clusters.
- **Government IDs**: Aadhaar (with Verhoeff checksum bonus), Masked Aadhaar, PAN (entity character validation), Passport, Voter ID / EPIC, Driving Licence, Ration Card, Govt Employee IDs (PRAN/UAN/GPF/ESI/EPFO).
- **Financial**: Bank Account Numbers (context-aware), IFSC codes, Bank/Branch details, Credit/Debit Card numbers (Luhn validated), UPI IDs, UTR/Transaction references, Salary/Income/Refund amounts.
- **Contact Details**: Mobile numbers, WhatsApp numbers, Telephone/Emergency numbers, Email addresses, Residential & Office addresses, PIN codes.
- **Employment**: Employee ID/Code, Employer, Designation, Department, Service Record references.
- **Tax & Indian ITR**: GSTIN (mod-36 checksum), TAN, PAN, Assessment Year, ITR Acknowledgement numbers, DIN, Notice References, Challan/BSR/CIN, Taxpayer/Assessee names, Ward/Circle/AO Code.
- **Visual & Other**: QR codes, Barcodes, Headers/Footers, Annotations/Comments, Confidential Reference numbers, plus manual drag-to-draw boxes and cross-page term search.

## Honest Limitations

Automated offline OCR and pattern matching cannot guarantee 100% detection accuracy on every document. Handwritten notes, faint scans, skewed photos, stylized signatures, non-Latin scripts, and unlabeled names may be missed. Always visually review every page and use **Draw Box** or **Add Term Search** before exporting.

## Build & Test

```bash
# Run unit & Robolectric tests
./gradlew :app:testDebugUnitTest

# Build Debug APK
./gradlew :app:assembleDebug
```
