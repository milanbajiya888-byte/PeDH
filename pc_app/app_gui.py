"""
PDF Privacy Protector — 100% Offline PC Desktop Edition (Windows / macOS / Linux).
Built with Python standard-library Tkinter + local PyMuPDF (fitz) + Pillow.
Zero internet, zero cloud OCR, zero uploads, zero telemetry, zero PII logging.
"""
from __future__ import annotations

import io
import os
import threading
import tkinter as tk
from tkinter import filedialog, messagebox, simpledialog, ttk
from typing import Dict, List, Optional

try:
    from PIL import Image, ImageTk
except ImportError:
    Image = None
    ImageTk = None

from pdf_engine import AnalysisResult, PcPdfEngine, VerificationReport, secure_delete
from pii_engine import NormalizedRect, PiiCategory, PiiDetection


BG_DARK = "#0F172A"
PANEL_BG = "#1E293B"
CARD_BG = "#F8FAFC"
TEAL = "#0F766E"
TEAL_LIGHT = "#CCFBF1"
TEXT_MUTED = "#475569"


class PdfPrivacyDesktopApp:
    def __init__(self, root: tk.Tk) -> None:
        self.root = root
        self.root.title("PDF Privacy Protector — 100% Offline PC Vault")
        self.root.geometry("1320x860")
        self.root.minsize(980, 660)

        self.engine = PcPdfEngine()
        self.analysis: Optional[AnalysisResult] = None
        self.detections: List[PiiDetection] = []
        self.active_password: Optional[str] = None
        self.sample_temp_path: Optional[str] = None

        self.current_page = 0
        self.zoom_dpi = 140
        self.draw_mode = tk.BooleanVar(value=False)
        self.mask_text = tk.BooleanVar(value=False)
        self.raster_burn = tk.BooleanVar(value=True)
        self.redaction_dpi = tk.IntVar(value=200)
        self.sensitivity_strict = tk.BooleanVar(value=False)
        self.category_filter = tk.StringVar(value="ALL")

        self._photo_ref = None
        self._page_img_w = 1
        self._page_img_h = 1
        self._canvas_img_origin = (0, 0)
        self._canvas_img_size = (1, 1)
        self._drag_start = None
        self._drag_rect_id = None
        self._item_widgets: Dict[str, tk.BooleanVar] = {}

        self._build_styles()
        self._build_layout()
        self.root.protocol("WM_DELETE_WINDOW", self._on_close)

    def _build_styles(self) -> None:
        style = ttk.Style()
        try:
            style.theme_use("clam")
        except tk.TclError:
            pass
        style.configure("Header.TFrame", background=BG_DARK)
        style.configure("Header.TLabel", background=BG_DARK, foreground="#F8FAFC", font=("Segoe UI", 13, "bold"))
        style.configure("Badge.TLabel", background=TEAL, foreground="#FFFFFF", font=("Segoe UI", 9, "bold"), padding=(8, 3))
        style.configure("Primary.TButton", font=("Segoe UI", 10, "bold"), padding=(12, 7))
        style.configure("Action.TButton", font=("Segoe UI", 10), padding=(10, 6))

    def _build_layout(self) -> None:
        # Top Header Bar
        header = ttk.Frame(self.root, style="Header.TFrame", padding=(14, 10))
        header.pack(fill=tk.X)

        ttk.Label(header, text="PDF Privacy Protector", style="Header.TLabel").pack(side=tk.LEFT)
        ttk.Label(header, text="  100% OFFLINE • PC VAULT  ", style="Badge.TLabel").pack(side=tk.LEFT, padx=12)

        ttk.Button(header, text="Open PDF…", style="Primary.TButton", command=self._open_pdf_dialog).pack(side=tk.LEFT, padx=(16, 6))
        ttk.Button(header, text="Try Synthetic ITR Sample", style="Action.TButton", command=self._open_sample_pdf).pack(side=tk.LEFT, padx=4)
        ttk.Button(header, text="Save Redacted PDF…", style="Primary.TButton", command=self._export_redacted_pdf).pack(side=tk.RIGHT, padx=4)
        ttk.Button(header, text="Honest Limits", style="Action.TButton", command=self._show_limits).pack(side=tk.RIGHT, padx=6)

        # Status & Progress Bar
        status_bar = ttk.Frame(self.root, padding=(14, 6))
        status_bar.pack(fill=tk.X)
        self.status_var = tk.StringVar(value="Ready — open a confidential PDF or test with the synthetic Indian ITR sample.")
        ttk.Label(status_bar, textvariable=self.status_var, foreground=TEXT_MUTED).pack(side=tk.LEFT)
        self.progress = ttk.Progressbar(status_bar, length=240, mode="determinate")
        self.progress.pack(side=tk.RIGHT)

        # Main Split-Pane Workspace (Left: PDF Preview | Right: Detected PII Inspector)
        paned = ttk.PanedWindow(self.root, orient=tk.HORIZONTAL)
        paned.pack(fill=tk.BOTH, expand=True, padx=10, pady=(2, 10))

        # ---- LEFT PANE: PDF Preview ----
        left_frame = ttk.Frame(paned)
        paned.add(left_frame, weight=3)

        toolbar = ttk.Frame(left_frame, padding=(6, 4))
        toolbar.pack(fill=tk.X)
        ttk.Button(toolbar, text="◀ Prev", command=lambda: self._change_page(-1)).pack(side=tk.LEFT, padx=2)
        self.page_label_var = tk.StringVar(value="Page 0 / 0")
        ttk.Label(toolbar, textvariable=self.page_label_var, width=14, anchor=tk.CENTER).pack(side=tk.LEFT, padx=4)
        ttk.Button(toolbar, text="Next ▶", command=lambda: self._change_page(1)).pack(side=tk.LEFT, padx=2)
        ttk.Separator(toolbar, orient=tk.VERTICAL).pack(side=tk.LEFT, fill=tk.Y, padx=10)
        ttk.Button(toolbar, text="Zoom −", command=lambda: self._change_zoom(-25)).pack(side=tk.LEFT, padx=2)
        ttk.Button(toolbar, text="Zoom +", command=lambda: self._change_zoom(25)).pack(side=tk.LEFT, padx=2)
        ttk.Checkbutton(toolbar, text="Draw Manual Box (Drag Mouse)", variable=self.draw_mode).pack(side=tk.RIGHT, padx=6)

        canvas_wrap = ttk.Frame(left_frame)
        canvas_wrap.pack(fill=tk.BOTH, expand=True)
        self.canvas = tk.Canvas(canvas_wrap, bg="#CBD5E1", highlightthickness=0, cursor="crosshair")
        vbar = ttk.Scrollbar(canvas_wrap, orient=tk.VERTICAL, command=self.canvas.yview)
        hbar = ttk.Scrollbar(canvas_wrap, orient=tk.HORIZONTAL, command=self.canvas.xview)
        self.canvas.configure(yscrollcommand=vbar.set, xscrollcommand=hbar.set)
        vbar.pack(side=tk.RIGHT, fill=tk.Y)
        hbar.pack(side=tk.BOTTOM, fill=tk.X)
        self.canvas.pack(side=tk.LEFT, fill=tk.BOTH, expand=True)

        self.canvas.bind("<ButtonPress-1>", self._on_canvas_down)
        self.canvas.bind("<B1-Motion>", self._on_canvas_drag)
        self.canvas.bind("<ButtonRelease-1>", self._on_canvas_up)

        # ---- RIGHT PANE: PII Inspector & Redaction Controls ----
        right_frame = ttk.Frame(paned, padding=(8, 4))
        paned.add(right_frame, weight=2)

        options_box = ttk.LabelFrame(right_frame, text="Redaction Security Mode", padding=8)
        options_box.pack(fill=tk.X, pady=(0, 8))
        ttk.Checkbutton(
            options_box,
            text="Maximum Security Raster-Burn (recommended: zero hidden text/OCR)",
            variable=self.raster_burn,
        ).pack(anchor=tk.W)
        dpi_row = ttk.Frame(options_box)
        dpi_row.pack(fill=tk.X, pady=(4, 0))
        ttk.Label(dpi_row, text="DPI:").pack(side=tk.LEFT)
        for dpi_val in (150, 200, 300):
            ttk.Radiobutton(dpi_row, text=f"{dpi_val}", variable=self.redaction_dpi, value=dpi_val).pack(side=tk.LEFT, padx=6)
        ttk.Checkbutton(dpi_row, text="Mask text", variable=self.mask_text, command=self._refresh_detection_list).pack(side=tk.RIGHT)

        # Filter + Bulk Controls
        filter_row = ttk.Frame(right_frame)
        filter_row.pack(fill=tk.X, pady=(0, 6))
        ttk.Label(filter_row, text="Category:").pack(side=tk.LEFT)
        cats = ["ALL"] + [c.name for c in PiiCategory]
        self.cat_combo = ttk.Combobox(filter_row, textvariable=self.category_filter, values=cats, state="readonly", width=14)
        self.cat_combo.pack(side=tk.LEFT, padx=6)
        self.cat_combo.bind("<<ComboboxSelected>>", lambda _: self._refresh_detection_list())
        ttk.Button(filter_row, text="Select All", command=lambda: self._bulk_select(True)).pack(side=tk.LEFT, padx=2)
        ttk.Button(filter_row, text="Clear", command=lambda: self._bulk_select(False)).pack(side=tk.LEFT, padx=2)

        # Manual term search across all pages
        term_row = ttk.Frame(right_frame)
        term_row.pack(fill=tk.X, pady=(0, 8))
        self.term_entry = ttk.Entry(term_row)
        self.term_entry.pack(side=tk.LEFT, fill=tk.X, expand=True, padx=(0, 6))
        ttk.Button(term_row, text="Add Term (All Pages)", command=self._add_manual_term).pack(side=tk.RIGHT)

        # Scrollable Detections List
        list_box = ttk.LabelFrame(right_frame, text="Detected Sensitive Items", padding=4)
        list_box.pack(fill=tk.BOTH, expand=True)
        self.list_canvas = tk.Canvas(list_box, highlightthickness=0, bg=CARD_BG)
        list_scroll = ttk.Scrollbar(list_box, orient=tk.VERTICAL, command=self.list_canvas.yview)
        self.list_inner = ttk.Frame(self.list_canvas)
        self.list_inner.bind("<Configure>", lambda _: self.list_canvas.configure(scrollregion=self.list_canvas.bbox("all")))
        self.list_canvas.create_window((0, 0), window=self.list_inner, anchor="nw")
        self.list_canvas.configure(yscrollcommand=list_scroll.set)
        list_scroll.pack(side=tk.RIGHT, fill=tk.Y)
        self.list_canvas.pack(side=tk.LEFT, fill=tk.BOTH, expand=True)

        self.summary_var = tk.StringVar(value="0 selected of 0 detected")
        ttk.Label(right_frame, textvariable=self.summary_var, font=("Segoe UI", 9, "bold")).pack(anchor=tk.W, pady=(6, 0))

    # ---- File Import & Analysis ----

    def _open_pdf_dialog(self) -> None:
        path = filedialog.askopenfilename(title="Select Confidential PDF", filetypes=[("PDF Files", "*.pdf")])
        if path:
            self._load_pdf_file(path)

    def _open_sample_pdf(self) -> None:
        try:
            if self.sample_temp_path:
                secure_delete(self.sample_temp_path)
            self.sample_temp_path = self.engine.generate_synthetic_sample_pdf()
            self._load_pdf_file(self.sample_temp_path)
        except Exception as exc:
            messagebox.showerror("Sample Error", f"Could not generate synthetic sample PDF:\n{exc}")

    def _load_pdf_file(self, path: str, password: Optional[str] = None) -> None:
        try:
            info = self.engine.inspect_pdf(path, password=password)
        except PermissionError as exc:
            code = str(exc)
            prompt = "Incorrect password. Try again:" if code == "WRONG_PASSWORD" else "Enter PDF password to unlock locally:"
            pwd = simpledialog.askstring("Password-Protected PDF", prompt, show="*")
            if pwd:
                self._load_pdf_file(path, password=pwd)
            return
        except Exception as exc:
            messagebox.showerror("Import Failed", f"Could not open PDF:\n{exc}")
            return

        self.active_password = password
        self.progress["value"] = 5
        self.status_var.set(f"Analyzing {info.display_name} ({info.page_count} pages)…")

        def worker() -> None:
            try:
                min_conf = 0.35 if self.sensitivity_strict.get() else 0.55
                result = self.engine.analyze_pdf(
                    info,
                    password=password,
                    min_confidence=min_conf,
                    on_progress=lambda frac, msg: self.root.after(0, lambda: self._set_progress(frac * 100, msg)),
                )
                self.root.after(0, lambda: self._on_analysis_ready(result))
            except Exception as exc:
                self.root.after(0, lambda: messagebox.showerror("Scan Error", str(exc)))

        threading.Thread(target=worker, daemon=True).start()

    def _on_analysis_ready(self, result: AnalysisResult) -> None:
        self.analysis = result
        self.detections = list(result.detections)
        self.current_page = 0
        self.progress["value"] = 100
        warn_suffix = f" ({len(result.warnings)} warning(s))" if result.warnings else ""
        self.status_var.set(f"Loaded {result.info.display_name} — {len(self.detections)} sensitive items found{warn_suffix}.")
        self._render_current_page()
        self._refresh_detection_list()

    def _set_progress(self, value: float, message: str) -> None:
        self.progress["value"] = max(0.0, min(100.0, value))
        self.status_var.set(message)

    # ---- Preview Rendering & Manual Draw ----

    def _render_current_page(self) -> None:
        if not self.analysis or Image is None or ImageTk is None:
            return
        total = self.analysis.info.page_count
        self.current_page = max(0, min(total - 1, self.current_page))
        self.page_label_var.set(f"Page {self.current_page + 1} / {total}")

        png_bytes, w, h = self.engine.render_page_png_bytes(
            self.analysis.info.file_path,
            self.current_page,
            dpi=self.zoom_dpi,
            password=self.active_password,
        )
        img = Image.open(io.BytesIO(png_bytes))
        self._photo_ref = ImageTk.PhotoImage(img)
        self._page_img_w, self._page_img_h = w, h

        pad = 16
        self._canvas_img_origin = (pad, pad)
        self._canvas_img_size = (w, h)
        self.canvas.delete("all")
        self.canvas.create_image(pad, pad, anchor=tk.NW, image=self._photo_ref)
        self.canvas.configure(scrollregion=(0, 0, w + pad * 2, h + pad * 2))

        for det in self.detections:
            if det.page_index != self.current_page:
                continue
            r = det.rect.clamped()
            x1 = pad + r.left * w
            y1 = pad + r.top * h
            x2 = pad + r.right * w
            y2 = pad + r.bottom * h
            if det.selected:
                self.canvas.create_rectangle(x1, y1, x2, y2, outline=det.category.color_hex, width=2, fill=det.category.color_hex, stipple="gray25")
            else:
                self.canvas.create_rectangle(x1, y1, x2, y2, outline="#64748B", width=1, dash=(4, 2))

    def _change_page(self, delta: int) -> None:
        if not self.analysis:
            return
        target = self.current_page + delta
        if 0 <= target < self.analysis.info.page_count:
            self.current_page = target
            self._render_current_page()

    def _change_zoom(self, delta_dpi: int) -> None:
        self.zoom_dpi = max(80, min(260, self.zoom_dpi + delta_dpi))
        self._render_current_page()

    def _on_canvas_down(self, event) -> None:
        if not self.analysis:
            return
        cx = self.canvas.canvasx(event.x)
        cy = self.canvas.canvasy(event.y)
        if self.draw_mode.get():
            self._drag_start = (cx, cy)
            self._drag_rect_id = self.canvas.create_rectangle(cx, cy, cx, cy, outline=TEAL, width=2, fill="#000000", stipple="gray50")
            return
        # Click inside existing detection box to toggle
        ox, oy = self._canvas_img_origin
        iw, ih = self._canvas_img_size
        nx, ny = (cx - ox) / max(1, iw), (cy - oy) / max(1, ih)
        matches = [d for d in self.detections if d.page_index == self.current_page and d.rect.left - 0.008 <= nx <= d.rect.right + 0.008 and d.rect.top - 0.008 <= ny <= d.rect.bottom + 0.008]
        if matches:
            target = min(matches, key=lambda d: d.rect.area())
            target.selected = not target.selected
            self._render_current_page()
            self._refresh_detection_list()

    def _on_canvas_drag(self, event) -> None:
        if self._drag_start and self._drag_rect_id:
            sx, sy = self._drag_start
            self.canvas.coords(self._drag_rect_id, sx, sy, self.canvas.canvasx(event.x), self.canvas.canvasy(event.y))

    def _on_canvas_up(self, event) -> None:
        if not self._drag_start or not self._drag_rect_id:
            return
        sx, sy = self._drag_start
        ex, ey = self.canvas.canvasx(event.x), self.canvas.canvasy(event.y)
        self.canvas.delete(self._drag_rect_id)
        self._drag_start = None
        self._drag_rect_id = None
        ox, oy = self._canvas_img_origin
        iw, ih = self._canvas_img_size
        rect = NormalizedRect(
            (min(sx, ex) - ox) / max(1, iw),
            (min(sy, ey) - oy) / max(1, ih),
            (max(sx, ex) - ox) / max(1, iw),
            (max(sy, ey) - oy) / max(1, ih),
        ).clamped()
        if rect.width > 0.015 and rect.height > 0.01:
            self.detections.append(PiiDetection(
                page_index=self.current_page,
                text="[Manual Region]",
                label="Manual Box",
                category=PiiCategory.OTHER,
                confidence=1.0,
                source="Manual Box",
                rect=rect,
                selected=True,
            ))
            self._render_current_page()
            self._refresh_detection_list()

    # ---- Inspector List ----

    def _refresh_detection_list(self) -> None:
        for child in self.list_inner.winfo_children():
            child.destroy()
        self._item_widgets.clear()

        cat_name = self.category_filter.get()
        shown = [d for d in self.detections if cat_name == "ALL" or d.category.name == cat_name]
        mask = self.mask_text.get()
        for det in shown:
            row = tk.Frame(self.list_inner, bg="#FFFFFF", bd=1, relief=tk.SOLID, padx=6, pady=4)
            row.pack(fill=tk.X, padx=4, pady=3)
            var = tk.BooleanVar(value=det.selected)
            self._item_widgets[det.det_id] = var

            def _toggle(d=det, v=var) -> None:
                d.selected = v.get()
                self._update_summary()
                self._render_current_page()

            cb = tk.Checkbutton(row, variable=var, command=_toggle, bg="#FFFFFF")
            cb.pack(side=tk.LEFT)
            meta_txt = f"Pg {det.page_index + 1} • {det.category.short_name} • {det.label} ({int(det.confidence * 100)}%)"
            if det.checksum_verified:
                meta_txt += " ✓"
            info_frame = tk.Frame(row, bg="#FFFFFF")
            info_frame.pack(side=tk.LEFT, fill=tk.X, expand=True)
            tk.Label(info_frame, text=meta_txt, fg=det.category.color_hex, bg="#FFFFFF", font=("Segoe UI", 8, "bold"), anchor="w").pack(fill=tk.X)
            val_txt = det.masked_text() if mask else det.text
            val_lbl = tk.Label(info_frame, text=val_txt, fg="#0F172A", bg="#FFFFFF", font=("Consolas", 9), anchor="w", cursor="hand2")
            val_lbl.pack(fill=tk.X)
            val_lbl.bind("<Button-1>", lambda _e, p=det.page_index: self._jump_to_page(p))
        self._update_summary()

    def _jump_to_page(self, page_index: int) -> None:
        self.current_page = page_index
        self._render_current_page()

    def _bulk_select(self, select: bool) -> None:
        cat_name = self.category_filter.get()
        for d in self.detections:
            if cat_name == "ALL" or d.category.name == cat_name:
                d.selected = select
        self._refresh_detection_list()
        self._render_current_page()

    def _add_manual_term(self) -> None:
        if not self.analysis:
            return
        term = self.term_entry.get().strip()
        if len(term) < 2:
            return
        matches = self.engine.pii_engine.find_manual_term(term, self.analysis.page_lines)
        if not matches:
            messagebox.showinfo("No Matches", "No occurrences of that term were found in extracted text.")
            return
        self.detections.extend(matches)
        self.term_entry.delete(0, tk.END)
        self._refresh_detection_list()
        self._render_current_page()
        self.status_var.set(f"Added {len(matches)} manual match(es) across document.")

    def _update_summary(self) -> None:
        sel = sum(1 for d in self.detections if d.selected)
        self.summary_var.set(f"{sel} selected of {len(self.detections)} detected")

    # ---- Permanent Redaction & 6-Point Verification ----

    def _export_redacted_pdf(self) -> None:
        if not self.analysis:
            messagebox.showwarning("No PDF", "Open a PDF first.")
            return
        selected = [d for d in self.detections if d.selected]
        base = os.path.splitext(self.analysis.info.display_name)[0]
        save_path = filedialog.asksaveasfilename(
            title="Save Permanently Redacted PDF",
            defaultextension=".pdf",
            initialfile=f"{base}_REDACTED.pdf",
            filetypes=[("PDF Files", "*.pdf")],
        )
        if not save_path:
            return
        if os.path.abspath(save_path) == os.path.abspath(self.analysis.info.file_path):
            messagebox.showerror("Safety Block", "Choose a new filename. The original PDF must never be overwritten.")
            return

        proceed = messagebox.askyesno(
            "Confirm Permanent Redaction",
            f"Permanently burn {len(selected)} item(s), strip metadata/XMP/attachments/forms, and run the 6-point audit?\n\nOriginal file remains untouched.",
        )
        if not proceed:
            return

        mode_raster = self.raster_burn.get()
        dpi = self.redaction_dpi.get()
        src_path = self.analysis.info.file_path
        expected_pages = self.analysis.info.page_count
        pwd = self.active_password

        def worker() -> None:
            try:
                self.engine.redact_to_new_pdf(
                    source_path=src_path,
                    output_path=save_path,
                    selected_detections=selected,
                    dpi=dpi,
                    raster_burn=mode_raster,
                    password=pwd,
                    on_progress=lambda f, msg: self.root.after(0, lambda: self._set_progress(f * 100, msg)),
                )
                report = self.engine.verify_sanitized_pdf(save_path, expected_pages, selected)
                self.root.after(0, lambda: self._show_verification_dialog(report, save_path, len(selected)))
            except Exception as exc:
                self.root.after(0, lambda: messagebox.showerror("Redaction Failed", str(exc)))

        threading.Thread(target=worker, daemon=True).start()

    def _show_verification_dialog(self, report: VerificationReport, save_path: str, count: int) -> None:
        self.progress["value"] = 100
        self.status_var.set(f"Saved: {os.path.basename(save_path)} — Audit: {report.overall_status}")
        lines = [
            f"Overall Status: {report.overall_status}",
            f"Redacted Items: {count}",
            f"Saved File: {save_path}",
            "",
            "6-Point Post-Redaction Audit:",
        ]
        for chk in report.checks:
            lines.append(f"• [{chk.status}] {chk.title}: {chk.detail}")
        for note in report.notes:
            lines.append(f"\nReminder: {note}")
        title = "Verified Sanitized PDF" if report.overall_status == "VERIFIED" else f"Audit Result: {report.overall_status}"
        if report.overall_status == "FAILED":
            messagebox.showerror(title, "\n".join(lines))
        elif report.overall_status == "WARNING":
            messagebox.showwarning(title, "\n".join(lines))
        else:
            messagebox.showinfo(title, "\n".join(lines))

    def _show_limits(self) -> None:
        messagebox.showinfo(
            "Security Guarantee & Honest Limitations",
            "GUARANTEED OFFLINE:\n"
            "• Zero internet, zero uploads, zero telemetry, zero PII logging.\n"
            "• Raster-Burn mode flattens pages into fresh pixels and strips all text streams, "
            "OCR layers, annotations, form fields, attachments, thumbnails, and metadata/XMP.\n"
            "• 6-point audit re-opens the saved PDF from disk to verify zero leaks.\n\n"
            "LIMITATIONS:\n"
            "• Automated regex/OCR cannot guarantee 100% accuracy.\n"
            "• Handwritten text, blurry scans, artistic signatures & unlabeled names may be missed.\n"
            "• Always visually inspect every page and use 'Draw Manual Box' or 'Add Term' before saving.",
        )

    def _on_close(self) -> None:
        if self.sample_temp_path:
            secure_delete(self.sample_temp_path)
        self.root.destroy()


def main() -> None:
    if Image is None or ImageTk is None:
        print("Pillow is required. Install dependencies with: pip install -r requirements.txt")
    root = tk.Tk()
    PdfPrivacyDesktopApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
