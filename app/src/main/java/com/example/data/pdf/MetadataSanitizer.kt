package com.example.data.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation

/**
 * Strips all standard & custom PDF metadata, XMP XML streams, document identifiers,
 * outlines/bookmarks, embedded file trees, AcroForms, JavaScript actions,
 * annotations, and page thumbnails from a PDDocument.
 */
object MetadataSanitizer {

    fun sanitize(document: PDDocument) {
        // 1. Replace Document Information dictionary with an empty clean dictionary
        val cleanInfo = PDDocumentInformation()
        cleanInfo.author = ""
        cleanInfo.creator = ""
        cleanInfo.producer = ""
        cleanInfo.subject = ""
        cleanInfo.keywords = ""
        cleanInfo.title = ""
        val cosDict = cleanInfo.cosObject
        val existingKeys = cosDict.keySet().toList()
        for (key in existingKeys) {
            cosDict.removeItem(key)
        }
        document.documentInformation = cleanInfo

        // 2. Strip Trailer /ID and /Info remnants
        val trailer = document.document?.trailer
        trailer?.removeItem(COSName.ID)
        trailer?.setItem(COSName.INFO, cleanInfo.cosObject)

        // 3. Strip Document Catalog extras: XMP metadata, outlines, names/attachments,
        //    AcroForm, open actions, threads, viewer preferences, mark info
        val catalog = document.documentCatalog
        if (catalog != null) {
            catalog.metadata = null
            catalog.documentOutline = null
            catalog.acroForm = null
            catalog.openAction = null
            val catDict = catalog.cosObject
            catDict.removeItem(COSName.METADATA)
            catDict.removeItem(COSName.NAMES)
            catDict.removeItem(COSName.OUTLINES)
            catDict.removeItem(COSName.ACRO_FORM)
            catDict.removeItem(COSName.OPEN_ACTION)
            catDict.removeItem(COSName.AA)
            catDict.removeItem(COSName.THREADS)
            catDict.removeItem(COSName.STRUCT_TREE_ROOT)
            catDict.removeItem(COSName.MARK_INFO)
            catDict.removeItem(COSName.OCPROPERTIES)
            catDict.removeItem(COSName.PAGE_LABELS)
            catDict.removeItem(COSName.LANG)
            catDict.removeItem(COSName.OUTPUT_INTENTS)
        }

        // 4. Strip per-page annotations, thumbnails, and additional actions
        for (i in 0 until document.numberOfPages) {
            val page = document.getPage(i)
            page.annotations = emptyList()
            val pageDict = page.cosObject
            pageDict.removeItem(COSName.ANNOTS)
            pageDict.removeItem(COSName.THUMB)
            pageDict.removeItem(COSName.METADATA)
            pageDict.removeItem(COSName.AA)
            pageDict.removeItem(COSName.PIECE_INFO)
            pageDict.removeItem(COSName.STRUCT_PARENTS)
        }

        // Ensure no empty dangling arrays remain in ID
        document.documentId = null
        val checkTrailer = document.document?.trailer
        if (checkTrailer?.getItem(COSName.ID) is COSArray) {
            checkTrailer.removeItem(COSName.ID)
        }
    }

    /**
     * Audits a loaded PDDocument and returns any remaining non-empty metadata keys.
     */
    fun auditRemainingMetadata(document: PDDocument): List<String> {
        val remaining = mutableListOf<String>()
        val info = document.documentInformation
        if (info != null) {
            if (!info.author.isNullOrBlank()) remaining += "Author"
            if (!info.creator.isNullOrBlank()) remaining += "Creator"
            if (!info.producer.isNullOrBlank()) remaining += "Producer"
            if (!info.title.isNullOrBlank()) remaining += "Title"
            if (!info.subject.isNullOrBlank()) remaining += "Subject"
            if (!info.keywords.isNullOrBlank()) remaining += "Keywords"
            if (info.creationDate != null) remaining += "CreationDate"
            if (info.modificationDate != null) remaining += "ModDate"
            info.metadataKeys?.forEach { k ->
                val v = runCatching { info.getCustomMetadataValue(k) }.getOrNull()
                if (!v.isNullOrBlank() && k !in remaining) remaining += k
            }
        }
        val catalog = document.documentCatalog
        if (catalog?.metadata != null || catalog?.cosObject?.containsKey(COSName.METADATA) == true) {
            remaining += "XMP Metadata Stream"
        }
        // Note: PDFBox COSWriter always emits a brand-new random trailer /ID on save()
        // for PDF spec compliance; because we build a fresh PDDocument, it is unrelated
        // to the original document's identifier and contains no personal metadata.
        return remaining
    }
}
