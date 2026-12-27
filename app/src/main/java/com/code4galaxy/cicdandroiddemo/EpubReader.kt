package com.code4galaxy.cicdandroiddemo

import android.content.Context
import android.net.Uri
import org.jsoup.Jsoup
import java.io.File
import java.util.zip.ZipInputStream

data class Chapter(val title: String, val paragraphs: List<String>)

object EpubReader {
    private val stubTitles = setOf(
        "table of contents",
        "contents",
        "toc",
        "nav",
        "navigation",
        "information",
        "info"
    )

    private fun isStubChapter(title: String, paragraphs: List<String>): Boolean {
        val normalized = title.trim().lowercase()
        val looksLikeStub = normalized in stubTitles || normalized.startsWith("table of contents")
        val totalChars = paragraphs.sumOf { it.length }
        return looksLikeStub && totalChars < 600
    }

    fun loadFromUri(context: Context, uri: Uri): List<Chapter> {
        val cacheDir = File(context.cacheDir, "current_epub").apply {
            deleteRecursively()
            mkdirs()
        }
        val canonicalRoot = cacheDir.canonicalFile

        context.contentResolver.openInputStream(uri)?.use { input ->
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val outFile = File(cacheDir, entry.name)
                    if (!outFile.canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                        zis.closeEntry()
                        entry = zis.nextEntry
                        continue
                    }
                    if (entry.isDirectory) {
                        outFile.mkdirs()
                    } else {
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().use { zis.copyTo(it) }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }

        val containerFile = File(cacheDir, "META-INF/container.xml")
        val opfPath = if (containerFile.exists()) {
            val doc = Jsoup.parse(containerFile, "UTF-8")
            doc.selectFirst("rootfile")?.attr("full-path")
        } else null

        val htmlFiles = mutableListOf<File>()
        if (opfPath != null) {
            val opfFile = File(cacheDir, opfPath)
            val opfDir = opfFile.parentFile ?: cacheDir
            val opfDoc = Jsoup.parse(opfFile, "UTF-8")
            val manifest = opfDoc.select("manifest > item")
                .associate { it.attr("id") to it.attr("href") }
            opfDoc.select("spine > itemref").forEach { itemref ->
                val href = manifest[itemref.attr("idref")] ?: return@forEach
                val file = File(opfDir, href.substringBefore("#"))
                if (file.exists()) htmlFiles.add(file)
            }
        }

        if (htmlFiles.isEmpty()) {
            cacheDir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in listOf("html", "xhtml", "htm") }
                .sortedBy { it.name }
                .forEach { htmlFiles.add(it) }
        }

        return htmlFiles.mapIndexed { idx, file ->
            val doc = Jsoup.parse(file, "UTF-8")
            val paragraphs = doc.select("p, h1, h2, h3, li")
                .map { it.text().trim() }
                .filter { it.isNotBlank() }
            val rawTitle = doc.selectFirst("h1, h2, h3, title")?.text()?.trim()
            val title = rawTitle
                ?.takeIf { it.isNotBlank() && it.lowercase() !in stubTitles }
                ?: paragraphs.firstOrNull()?.take(50)?.let { if (it.length == 50) "$it…" else it }
                ?: "Chapter ${idx + 1}"
            Chapter(title, paragraphs)
        }.filter { it.paragraphs.isNotEmpty() && !isStubChapter(it.title, it.paragraphs) }
    }
}
