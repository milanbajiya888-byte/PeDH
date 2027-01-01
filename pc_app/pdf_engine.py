"""
100% Offline PDF Import, Text/OCR Extraction, Irreversible Redaction,
Metadata Sanitization, 6-Point Post-Redaction Verification & Synthetic Sample Generator
for PDF Privacy Protector (PC Desktop).

Uses PyMuPDF (fitz) + Pillow locally on the computer. Zero internet, zero uploads, zero PII logging.
Optional local OCR: if `pytesseract` and system Tesseract are installed, scanned pages
are automatically OCR'd 100% offline.
"""
from __future__ import annotations

from dataclasses import dataclass, field
import io
import os
from pathlib import Path
import tempfile
from typing import Callable, Dict, List, Optional, Sequence, Tuple

try:
    import fitz  # PyMuPDF
except ImportError as exc:  # pragma: no cover - runtime dependency check
    fitz = None
    _FITZ_IMPORT_ERROR = exc
else:
    _FITZ_IMPORT_ERROR = None

try:
    from PIL import Image, ImageDraw
except ImportError:  # pragma: no cover
    Image = None
    ImageDraw = None

try:
    import pytesseract
except ImportError:
    pytesseract = None

from pii_engine import NormalizedRect, PiiCategory, PiiDetection, PiiDetectionEngine, TextLineBlock, TextToken


@dataclass
class PdfDocumentInfo:
    file_path: str
    display_name: str
    file_size_bytes: int
    page_count: int
    is_encrypted: bool
    attachment_count: int = 0
    annotation_count: int = 0
    form_field_count: int = 0
    metadata_keys: List[str] = field(default_factory=list)
    has_xmp: bool = False


@dataclass
class VerificationCheck:
    title: str
    status: str  # "VERIFIED" | "WARNING" | "FAILED"
    detail: str


@dataclass
class VerificationReport:
    overall_status: str  # "VERIFIED" | "WARNING" | "FAILED"
    checks: List[VerificationCheck]
    extracted_chars: int
    leaked_count: int
    remaining_metadata_keys: List[str]
    remaining_attachments: int
    remaining_annotations: int
    remaining_form_fields: int
    notes: List[str] = field(default_factory=list)


@dataclass
class AnalysisResult:
    info: PdfDocumentInfo
    detections: List[PiiDetection]
    page_lines: Dict[int, List[TextLineBlock]]
    warnings: List[str]


def _require_fitz() -> None:
    if fitz is None:
        raise RuntimeError(
            "PyMuPDF (fitz) is not installed. Run run_pc_app.bat or: pip install -r requirements.txt"
        ) from _FITZ_IMPORT_ERROR


def secure_delete(path: Optional[str]) -> None:
    """Overwrite small/medium temporary files with zeros before unlinking."""
    if not path or not os.path.exists(path):
        return
    try:
        size = os.path.getsize(path)
        if 0 < size <= 128 * 1024 * 1024:
            with open(path, "r+b") as fh:
                chunk = b"\x00" * min(size, 65536)
                left = size
                while left > 0:
                    n = min(left, len(chunk))
                    fh.write(chunk[:n])
                    left -= n
                fh.flush()
                os.fsync(fh.fileno())
    except OSError:
        pass
    try:
        os.remove(path)
    except OSError:
        pass


class PcPdfEngine:
    """Offline PDF engine handling inspection, extraction, redaction, and verification."""

    def __init__(self) -> None:
        self.pii_engine = PiiDetectionEngine()

    def inspect_pdf(self, path: str, password: Optional[str] = None) -> PdfDocumentInfo:
        _require_fitz()
        if not os.path.isfile(path):
            raise FileNotFoundError("Selected PDF file does not exist.")
        doc = fitz.open(path)
        try:
            was_encrypted = bool(doc.is_encrypted)
            if was_encrypted:
                if not password:
                    raise PermissionError("PASSWORD_REQUIRED")
                if not doc.authenticate(password):
                    raise PermissionError("WRONG_PASSWORD")
            if doc.page_count <= 0:
                raise ValueError("PDF contains zero pages.")

            meta = doc.metadata or {}
            meta_keys = [k for k, v in meta.items() if v and str(v).strip()]
            has_xmp = bool(doc.get_xml_metadata())
            attachments = doc.embfile_count()
            annots = 0
            widgets = 0
            for page in doc:
                annots += len(list(page.annots() or []))
                widgets += len(list(page.widgets() or []))

            return PdfDocumentInfo(
                file_path=path,
                display_name=os.path.basename(path),
                file_size_bytes=os.path.getsize(path),
                page_count=doc.page_count,
                is_encrypted=was_encrypted,
                attachment_count=attachments,
                annotation_count=annots,
                form_field_count=widgets,
                metadata_keys=meta_keys,
                has_xmp=has_xmp,
            )
        finally:
            doc.close()

    def analyze_pdf(
        self,
        info: PdfDocumentInfo,
        password: Optional[str] = None,
        min_confidence: float = 0.55,
        on_progress: Optional[Callable[[float, str], None]] = None,
    ) -> AnalysisResult:
        _require_fitz()
        doc = fitz.open(info.file_path)
        warnings: List[str] = []
        all_detections: List[PiiDetection] = []
        page_lines_map: Dict[int, List[TextLineBlock]] = {}
        try:
            if doc.is_encrypted and (not password or not doc.authenticate(password)):
                raise PermissionError("WRONG_PASSWORD")

            if info.attachment_count > 0:
                warnings.append(f"{info.attachment_count} embedded attachment(s) will be removed.")
            if info.form_field_count > 0:
                warnings.append(f"{info.form_field_count} form field(s) will be flattened/removed.")
            if info.annotation_count > 0:
                warnings.append(f"{info.annotation_count} annotation(s)/comment(s) will be stripped.")

            total = doc.page_count
            for page_index in range(total):
                if on_progress:
                    on_progress(page_index / max(1, total), f"Scanning page {page_index + 1} of {total}…")
                page = doc[page_index]
                lines, char_count, extra_hits = self._extract_page_lines(page, page_index)

                # Optional offline OCR if scanned / very low text
                if char_count < 60:
                    if pytesseract is not None and Image is not None:
                        ocr_lines, ocr_warn = self._run_local_ocr(page, page_index)
                        if ocr_warn:
                            warnings.append(ocr_warn)
                        lines.extend(ocr_lines)
                    else:
                        warnings.append(
                            f"Page {page_index + 1} appears scanned (very little digital text). "
                            "Install Tesseract + pytesseract for offline OCR, or use Draw Box manually."
                        )

                page_lines_map[page_index] = lines
                hits = self.pii_engine.detect_on_page(page_index, lines, min_confidence=min_confidence)
                all_detections.extend(self.pii_engine.deduplicate(hits + extra_hits))

            if on_progress:
                on_progress(1.0, f"Scan complete — {len(all_detections)} item(s) detected.")
            return AnalysisResult(
                info=info,
                detections=all_detections,
                page_lines=page_lines_map,
                warnings=warnings,
            )
        finally:
            doc.close()

    def render_page_png_bytes(
        self,
        pdf_path: str,
        page_index: int,
        dpi: int = 135,
        password: Optional[str] = None,
    ) -> Tuple[bytes, int, int]:
        """Render a single page to PNG bytes for the desktop preview canvas."""
        _require_fitz()
        doc = fitz.open(pdf_path)
        try:
            if doc.is_encrypted and password:
                doc.authenticate(password)
            page = doc[page_index]
            zoom = max(0.5, min(3.5, dpi / 72.0))
            pix = page.get_pixmap(matrix=fitz.Matrix(zoom, zoom), alpha=False)
            return pix.tobytes("png"), pix.width, pix.height
        finally:
            doc.close()

    def redact_to_new_pdf(
        self,
        source_path: str,
        output_path: str,
        selected_detections: Sequence[PiiDetection],
        dpi: int = 200,
        raster_burn: bool = True,
        fill_rgb: Tuple[int, int, int] = (0, 0, 0),
        password: Optional[str] = None,
        on_progress: Optional[Callable[[float, str], None]] = None,
    ) -> None:
        """
        Permanently redact selected detections into a brand-new PDF file.
        Never modifies the source PDF in place.

        raster_burn=True (default, maximum security):
          Renders each page to a pixel buffer, burns solid opaque rectangles directly
          into pixels, and rebuilds a fresh PDF containing ONLY the sanitized images
          (destroying all text streams, OCR layers, vectors, annotations, forms,
          attachments, thumbnails, outlines, metadata & XMP).
        """
        _require_fitz()
        if os.path.abspath(source_path) == os.path.abspath(output_path):
            raise ValueError("Output file must be different from the original PDF.")

        by_page: Dict[int, List[PiiDetection]] = {}
        for det in selected_detections:
            by_page.setdefault(det.page_index, []).append(det)

        src = fitz.open(source_path)
        new_doc = fitz.open()
        try:
            if src.is_encrypted and (not password or not src.authenticate(password)):
                raise PermissionError("WRONG_PASSWORD")

            total = src.page_count
            if raster_burn:
                if Image is None or ImageDraw is None:
                    raise RuntimeError("Pillow is required for raster-burn mode. Install via requirements.txt.")
                zoom = max(1.0, min(4.2, dpi / 72.0))
                mat = fitz.Matrix(zoom, zoom)
                for p_idx in range(total):
                    if on_progress:
                        on_progress((p_idx / max(1, total)) * 0.85, f"Burning pixel redactions on page {p_idx + 1}/{total}…")
                    page = src[p_idx]
                    rect_pt = page.rect
                    pix = page.get_pixmap(matrix=mat, alpha=False)
                    img = Image.frombytes("RGB", [pix.width, pix.height], pix.samples)
                    draw = ImageDraw.Draw(img)
                    w, h = img.size
                    for det in by_page.get(p_idx, []):
                        r = det.rect.clamped()
                        x1 = max(0, int(r.left * w) - 2)
                        y1 = max(0, int(r.top * h) - 2)
                        x2 = min(w, int(r.right * w) + 2)
                        y2 = min(h, int(r.bottom * h) + 2)
                        draw.rectangle([x1, y1, x2, y2], fill=fill_rgb)

                    buf = io.BytesIO()
                    img.save(buf, format="JPEG", quality=88 if dpi >= 200 else 84, optimize=True)
                    new_page = new_doc.new_page(width=rect_pt.width, height=rect_pt.height)
                    new_page.insert_image(rect_pt, stream=buf.getvalue())
                    img.close()
            else:
                # Structural PyMuPDF redaction removing underlying text/images/graphics
                fill_f = (fill_rgb[0] / 255.0, fill_rgb[1] / 255.0, fill_rgb[2] / 255.0)
                for p_idx in range(total):
                    if on_progress:
                        on_progress((p_idx / max(1, total)) * 0.85, f"Structurally redacting page {p_idx + 1}/{total}…")
                    new_doc.insert_pdf(src, from_page=p_idx, to_page=p_idx)
                    page = new_doc[-1]
                    pr = page.rect
                    for det in by_page.get(p_idx, []):
                        r = det.rect.clamped()
                        target = fitz.Rect(r.left * pr.width, r.top * pr.height, r.right * pr.width, r.bottom * pr.height)
                        page.add_redact_annot(target, fill=fill_f)
                    page.apply_redactions(
                        images=fitz.PDF_REDACT_IMAGE_REMOVE,
                        graphics=fitz.PDF_REDACT_LINE_ART_REMOVE_IF_TOUCHED,
                        text=fitz.PDF_REDACT_TEXT_REMOVE,
                    )
                    # Strip annotations & widgets on page
                    for annot in list(page.annots() or []):
                        page.delete_annot(annot)
                    for widget in list(page.widgets() or []):
                        page.delete_widget(widget)

            if on_progress:
                on_progress(0.92, "Sanitizing metadata, XMP, outlines, and attachments…")
            self._sanitize_metadata(new_doc)
            new_doc.save(output_path, garbage=4, deflate=True, clean=True)
        finally:
            new_doc.close()
            src.close()

    def verify_sanitized_pdf(
        self,
        output_path: str,
        expected_pages: int,
        redacted_detections: Sequence[PiiDetection],
    ) -> VerificationReport:
        """Independently reopen the saved PDF and run a 6-point security audit."""
        _require_fitz()
        checks: List[VerificationCheck] = []
        notes: List[str] = []
        needles = sorted({
            d.text.strip()
            for d in redacted_detections
            if len(d.text.strip()) >= 4 and not (d.text.strip().startswith("[") and d.text.strip().endswith("]"))
        })

        doc = fitz.open(output_path)
        try:
            # 1. Integrity
            integrity_ok = (doc.page_count == expected_pages and doc.page_count > 0)
            checks.append(VerificationCheck(
                "Document Integrity",
                "VERIFIED" if integrity_ok else "FAILED",
                f"{doc.page_count} / {expected_pages} pages verified" if integrity_ok else f"Expected {expected_pages}, got {doc.page_count}",
            ))

            # 2. Text extraction / copy / search
            full_text = "\n".join(page.get_text("text") for page in doc)
            extracted_chars = len("".join(full_text.split()))
            low_text = full_text.lower()
            text_leaks = sum(1 for n in needles if n.lower() in low_text)
            if text_leaks > 0:
                status = "FAILED"
                detail = f"{text_leaks} redacted string(s) still found in extracted text!"
            elif extracted_chars > 0:
                status = "WARNING"
                detail = f"{extracted_chars} non-redacted character(s) remain (normal only in Structural mode)."
            else:
                status = "VERIFIED"
                detail = "0 extractable characters — copy & search blocked."
            checks.append(VerificationCheck("Copy / Search / Text Layer", status, detail))

            # 3. Raw decompressed content stream scan
            stream_leaks = 0
            for page in doc:
                for xref in page.get_contents():
                    raw = doc.xref_stream(xref) or b""
                    decoded = raw.decode("latin-1", errors="ignore").lower()
                    for n in needles:
                        if n.lower() in decoded:
                            stream_leaks += 1
            checks.append(VerificationCheck(
                "Raw Content Stream Audit",
                "VERIFIED" if stream_leaks == 0 else "FAILED",
                "Zero redacted strings in decompressed PDF streams." if stream_leaks == 0 else f"{stream_leaks} raw stream match(es) detected!",
            ))

            # 4. Metadata & XMP
            meta = doc.metadata or {}
            rem_meta = [k for k, v in meta.items() if v and str(v).strip()]
            if doc.get_xml_metadata():
                rem_meta.append("XMP Metadata")
            checks.append(VerificationCheck(
                "Metadata & XMP Audit",
                "VERIFIED" if not rem_meta else "WARNING",
                "All inspected metadata fields and XMP are cleared." if not rem_meta else f"Remaining: {', '.join(rem_meta)}",
            ))

            # 5. Annotations & Form fields
            rem_annots = sum(len(list(p.annots() or [])) for p in doc)
            rem_forms = sum(len(list(p.widgets() or [])) for p in doc)
            checks.append(VerificationCheck(
                "Annotations & Form Fields",
                "VERIFIED" if (rem_annots == 0 and rem_forms == 0) else "FAILED",
                "0 annotations, 0 form fields remaining." if (rem_annots == 0 and rem_forms == 0) else f"{rem_annots} annot(s), {rem_forms} form field(s) remain!",
            ))

            # 6. Embedded attachments
            rem_att = doc.embfile_count()
            checks.append(VerificationCheck(
                "Embedded Attachments",
                "VERIFIED" if rem_att == 0 else "FAILED",
                "0 embedded files remaining." if rem_att == 0 else f"{rem_att} embedded file(s) remain!",
            ))

            if any(d.source in ("Signature / Stamp", "Face / Photo", "QR / Barcode") for d in redacted_detections):
                notes.append("Visual regions (signature/photo/QR) should be visually double-checked before sharing.")

            overall = "FAILED" if any(c.status == "FAILED" for c in checks) else (
                "WARNING" if any(c.status == "WARNING" for c in checks) else "VERIFIED"
            )
            return VerificationReport(
                overall_status=overall,
                checks=checks,
                extracted_chars=extracted_chars,
                leaked_count=text_leaks + stream_leaks,
                remaining_metadata_keys=rem_meta,
                remaining_attachments=rem_att,
                remaining_annotations=rem_annots,
                remaining_form_fields=rem_forms,
                notes=notes,
            )
        finally:
            doc.close()

    def generate_synthetic_sample_pdf(self, target_dir: Optional[str] = None) -> str:
        """Create a realistic 2-page synthetic Indian ITR & KYC PDF (100% FAKE data)."""
        _require_fitz()
        if target_dir is None:
            target_dir = tempfile.gettempdir()
        out_path = os.path.join(target_dir, "Synthetic_ITR_Sample.pdf")
        doc = fitz.open()
        try:
            doc.set_metadata({
                "title": "SYNTHETIC ITR-1 Sample Filing",
                "author": "Arjun Sample Sharma",
                "subject": "Fake Test Document",
                "keywords": "PAN, Aadhaar, Tax, Synthetic",
                "creator": "Demo Tax Utility",
            })

            p1 = doc.new_page(width=595, height=842)
            lines_p1 = [
                "SYNTHETIC SAMPLE (FAKE TEST DATA) - Ref No: ITR-DEMO-908172",
                "INCOME TAX ACKNOWLEDGEMENT - SAMPLE",
                "Assessment Year: 2025-26    Ack No: 987654321012345",
                "Assessee Name: Arjun Sample Sharma",
                "Father's Name: Rajesh Sample Sharma",
                "Mother's Name: Kavita Sample Sharma",
                "Spouse Name: Meera Sample Sharma",
                "DOB: 14/08/1989    Age: 36    Gender: Male",
                "PAN: ABCPE1234F",
                "Aadhaar: 4923 8124 9123",
                "Voter ID: XYP7654321",
                "Mobile: +91 98765 43210",
                "WhatsApp: 9876543210",
                "Email: arjun.sample@example.in",
                "Address: 42 Sample Enclave, MG Road, Jaipur, PIN 302001",
                "Emergency Contact: Vikram Sample - 9123456789",
                "TAN: DELA12345B",
                "DIN: ITBA/AST/2025-26/9988776655",
                "Notice Ref: CPC/2025/44556677",
                "Challan No: CHL-78291044",
                "Gross Total Income: Rs. 14,50,000.00",
                "Tax Refund: Rs. 18,450.00",
            ]
            y = 44
            for idx, text in enumerate(lines_p1):
                p1.insert_text((44, y), text, fontsize=14 if idx == 1 else 10.5)
                y += 30 if idx == 1 else 26
            p1.insert_text((44, 805), "Confidential Taxpayer Copy - PAN ABCPE1234F - Do Not Share", fontsize=9)
            p1.add_text_annot((460, 120), "Review note: Call arjun.sample@example.in regarding refund.")

            p2 = doc.new_page(width=595, height=842)
            lines_p2 = [
                "BANKING & EMPLOYMENT RECORD - SAMPLE",
                "Employer Name: Sample Tech Solutions Pvt Ltd",
                "Employee ID: EMP-20489",
                "Designation: Senior Analyst",
                "Department: Finance Operations",
                "Office Address: Plot 19 Tech Park, Sector 5, Pune, 411001",
                "Bank Name: State Sample Bank, Main Branch Jaipur",
                "Account Number: 10293847561029",
                "IFSC: SBIN0001234",
                "UPI ID: arjunsample@okaxis",
                "TXN Ref: UTR998877665544",
                "Net Salary: Rs. 1,10,000.00",
            ]
            y = 60
            for idx, text in enumerate(lines_p2):
                p2.insert_text((44, y), text, fontsize=14 if idx == 0 else 10.5)
                y += 32 if idx == 0 else 28
            p2.insert_text((44, 700), "Authorised Signatory / Applicant Signature", fontsize=10)
            doc.save(out_path)
        finally:
            doc.close()
        return out_path

    def _extract_page_lines(self, page, page_index: int) -> Tuple[List[TextLineBlock], int, List[PiiDetection]]:
        pw = max(1.0, float(page.rect.width))
        ph = max(1.0, float(page.rect.height))
        words = page.get_text("words")  # (x0, y0, x1, y1, word, block_no, line_no, word_no)
        grouped: Dict[Tuple[int, int], List[tuple]] = {}
        for w in words:
            grouped.setdefault((w[5], w[6]), []).append(w)

        lines: List[TextLineBlock] = []
        char_count = 0
        for key in sorted(grouped.keys()):
            row = sorted(grouped[key], key=lambda item: item[0])
            tokens: List[TextToken] = []
            text_parts: List[str] = []
            for x0, y0, x1, y1, word, *_ in row:
                rect = NormalizedRect(x0 / pw, y0 / ph, x1 / pw, y1 / ph).clamped()
                tokens.append(TextToken(word, rect, "Digital Text"))
                text_parts.append(word)
            line_text = " ".join(text_parts)
            char_count += len(line_text)
            rect = NormalizedRect(
                left=min(t.rect.left for t in tokens),
                top=min(t.rect.top for t in tokens),
                right=max(t.rect.right for t in tokens),
                bottom=max(t.rect.bottom for t in tokens),
            ).clamped()
            is_hf = rect.top < 0.08 or rect.bottom > 0.92
            lines.append(TextLineBlock(line_text, tokens, rect, "Header / Footer" if is_hf else "Digital Text", is_hf))

        extra: List[PiiDetection] = []
        for annot in list(page.annots() or []):
            content = (annot.info or {}).get("content", "").strip()
            if content:
                ar = annot.rect
                nrect = NormalizedRect(ar.x0 / pw, ar.y0 / ph, ar.x1 / pw, ar.y1 / ph).clamped()
                if nrect.is_valid():
                    extra.append(PiiDetection(
                        page_index=page_index,
                        text=content[:80],
                        label="Annotation / Comment",
                        category=PiiCategory.OTHER,
                        confidence=0.88,
                        source="Annotation / Form",
                        rect=nrect.expand(0.005, 0.005),
                    ))
        return lines, char_count, extra

    def _run_local_ocr(self, page, page_index: int) -> Tuple[List[TextLineBlock], Optional[str]]:
        try:
            pix = page.get_pixmap(matrix=fitz.Matrix(200 / 72.0, 200 / 72.0), alpha=False)
            img = Image.frombytes("RGB", [pix.width, pix.height], pix.samples)
            data = pytesseract.image_to_data(img, output_type=pytesseract.Output.DICT)
            w, h = float(pix.width), float(pix.height)
            grouped: Dict[Tuple[int, int, int], List[TextToken]] = {}
            for i in range(len(data["text"])):
                word = (data["text"][i] or "").strip()
                if not word:
                    continue
                x, y, bw, bh = data["left"][i], data["top"][i], data["width"][i], data["height"][i]
                key = (data["block_num"][i], data["par_num"][i], data["line_num"][i])
                grouped.setdefault(key, []).append(
                    TextToken(word, NormalizedRect(x / w, y / h, (x + bw) / w, (y + bh) / h).clamped(), "Offline OCR")
                )
            lines = []
            for tokens in grouped.values():
                text = " ".join(t.text for t in tokens)
                rect = NormalizedRect(
                    min(t.rect.left for t in tokens),
                    min(t.rect.top for t in tokens),
                    max(t.rect.right for t in tokens),
                    max(t.rect.bottom for t in tokens),
                ).clamped()
                lines.append(TextLineBlock(text, tokens, rect, "Offline OCR", rect.top < 0.08 or rect.bottom > 0.92))
            return lines, None
        except Exception as exc:
            return [], f"Page {page_index + 1}: Offline OCR failed ({type(exc).__name__})."

    @staticmethod
    def _sanitize_metadata(doc) -> None:
        doc.set_metadata({})
        try:
            doc.del_xml_metadata()
        except Exception:
            pass
        try:
            doc.set_toc([])
        except Exception:
            pass
        try:
            for name in list(doc.embfile_names()):
                doc.embfile_del(name)
        except Exception:
            pass
        try:
            doc.scrub(
                attached_files=True,
                clean_pages=True,
                embedded_files=True,
                hidden_text=True,
                javascript=True,
                metadata=True,
                redactions=False,
                redact_images=0,
                remove_links=True,
                reset_fields=True,
                reset_responses=True,
                thumbnails=True,
                xml_metadata=True,
            )
        except Exception:
            pass
