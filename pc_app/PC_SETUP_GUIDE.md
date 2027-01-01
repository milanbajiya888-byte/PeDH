# PC Desktop Setup Guide — PDF Privacy Protector (100% Offline)

Aapka main kaam PC par hai, isliye is folder (`pc_app/`) mein ek **poora standalone 100% offline Windows / Mac / Linux Desktop App** ready hai — iske liye Android Studio ya emulator ki koi zaroorat nahi hai!

## Windows PC Par Chalane Ke Exact Steps

1. **Python install karein (sirf ek baar)**:
   - **https://www.python.org/downloads/** se latest Python 3.11+ download karein.
   - Installer mein **"Add python.exe to PATH"** par **tick zaroor lagayein**.
2. **Project ZIP extract karein** aur `pc_app` folder kholein.
3. **`run_pc_app.bat` par double-click karein**:
   - First time local packages (`PyMuPDF`, `Pillow`) install honge (uske baad **100% offline** Airplane mode mein bhi chalega).
   - Desktop app seedha open ho jayega!
4. **Optional: Standalone `.exe` banana**:
   - `build_windows_exe.bat` par double-click karein → `dist\PDFPrivacyProtector.exe` ban jayega (bina terminal ke chalega).

## Mac / Linux Par

```bash
cd pc_app
chmod +x run_pc_app.sh
./run_pc_app.sh
```

## Optional Offline OCR (Scanned PDFs ke liye)

- System par **Tesseract OCR** install karein aur `requirements.txt` mein `# pytesseract>=0.3.10` uncomment karke dobara `run_pc_app.bat` chalayein.

## PC App Ke Features

- **Side-by-side Split-Pane Workspace**: Left mein zoomable PDF preview + mouse se **Draw Manual Box**, Right mein Detected PII Inspector.
- **Complete Indian ITR / KYC / Financial / Contact / Employment Detection** (PAN, Aadhaar + Verhoeff, GSTIN + mod-36, TAN, DIN, Notice Ref, Ack No, IFSC, UPI, Bank A/C, Luhn Cards, Mobile, Email, Address, Names, Salary).
- **Maximum Security Raster-Burn Mode (Default)**: Pages fresh pixels mein flatten hote hain aur original text streams, hidden OCR layers, annotations, forms, attachments, thumbnails, aur metadata/XMP completely remove ho jate hain.
- **6-Point Post-Redaction Audit**: Saved PDF ko dobara open karke zero leaks verify karta hai.
- **Zero Network / Zero PII Logging**: Koi data kisi server par nahi jata.

## Automated Tests Chalana

```bash
cd pc_app
python3 -m unittest test_pii_engine.py -v
```
