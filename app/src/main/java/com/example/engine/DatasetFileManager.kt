package com.example.engine

import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.example.model.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.max

object DatasetFileManager {

    fun importStream(inputStream: InputStream, fileName: String): Dataset? {
        val bytes = inputStream.readBytes()
        val isZip = bytes.size > 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte() && bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()
        if (isZip || fileName.endsWith(".xlsx", ignoreCase = true)) {
            try {
                val parsed = parseXlsx(ByteArrayInputStream(bytes), fileName)
                if (parsed != null && parsed.rowCount > 0) return parsed
            } catch (e: Exception) {
                e.printStackTrace()
            }
            if (isZip) return null
        }
        val text = String(bytes, Charsets.UTF_8)
        if (text.contains('\u0000') || text.startsWith("PK")) return null
        return parseDelimitedText(text, fileName)
    }

    fun parseXlsx(inputStream: InputStream, fileName: String = "Imported_Data.xlsx"): Dataset? {
        val zip = ZipInputStream(inputStream)
        var entry = zip.nextEntry
        val entries = mutableMapOf<String, ByteArray>()

        while (entry != null) {
            val name = entry.name.replace('\\', '/').trimStart('/').lowercase()
            if (name.contains("sharedstrings.xml") || (name.contains("sheet") && name.endsWith(".xml"))) {
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                var len = zip.read(buf)
                while (len > 0) {
                    out.write(buf, 0, len)
                    len = zip.read(buf)
                }
                entries[name] = out.toByteArray()
            }
            zip.closeEntry()
            entry = zip.nextEntry
        }

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            try { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) } catch (_: Exception) {}
            try { setFeature("http://xml.org/sax/features/external-general-entities", false) } catch (_: Exception) {}
            try { setFeature("http://xml.org/sax/features/external-parameter-entities", false) } catch (_: Exception) {}
        }
        val docBuilder = factory.newDocumentBuilder()

        // 1. Parse sharedStrings.xml
        val sharedStrings = mutableListOf<String>()
        val ssKey = entries.keys.firstOrNull { it.contains("sharedstrings.xml") }
        val ssBytes = if (ssKey != null) entries[ssKey] else null

        if (ssBytes != null) {
            try {
                val doc = docBuilder.parse(ByteArrayInputStream(ssBytes))
                val siList = doc.getElementsByTagName("si")
                for (i in 0 until siList.length) {
                    val item = siList.item(i)
                    val tList = (item as? org.w3c.dom.Element)?.getElementsByTagName("t")
                    val textVal = if (tList != null && tList.length > 0) {
                        (0 until tList.length).joinToString("") { tList.item(it).textContent ?: "" }
                    } else {
                        item.textContent ?: ""
                    }
                    sharedStrings.add(textVal)
                }
            } catch (_: Exception) {}
        }

        // 2. Find first worksheet (e.g. xl/worksheets/sheet1.xml)
        val sheetKey = entries.keys.firstOrNull { it.contains("worksheets/sheet1") }
            ?: entries.keys.firstOrNull { it.contains("worksheets/sheet") }
            ?: entries.keys.firstOrNull { it.contains("sheet") && it.endsWith(".xml") }
            ?: return null
        val sheetBytes = entries[sheetKey] ?: return null

        val rowsMap = sortedMapOf<Int, MutableMap<Int, String>>()

        try {
            val sheetDoc = docBuilder.parse(ByteArrayInputStream(sheetBytes))
            val rowList = sheetDoc.getElementsByTagName("row")

            for (r in 0 until rowList.length) {
                val rowElem = rowList.item(r) as? org.w3c.dom.Element ?: continue
                val rAttr = rowElem.getAttribute("r")
                val rowIdx = (rAttr.toIntOrNull()?.minus(1)) ?: (if (rowsMap.isEmpty()) 0 else rowsMap.lastKey() + 1)
                val rowMap = rowsMap.getOrPut(rowIdx) { mutableMapOf() }

                val cList = rowElem.getElementsByTagName("c")
                for (c in 0 until cList.length) {
                    val cElem = cList.item(c) as? org.w3c.dom.Element ?: continue
                    val rRef = cElem.getAttribute("r")
                    val cellType = cElem.getAttribute("t")

                    val colIdx = if (rRef.isNotBlank()) {
                        val colLetters = rRef.takeWhile { it.isLetter() }
                        colLettersToIndex(colLetters)
                    } else {
                        (rowMap.keys.maxOrNull() ?: -1) + 1
                    }

                    val vList = cElem.getElementsByTagName("v")
                    val rawVal = if (vList.length > 0) {
                        vList.item(0).textContent ?: ""
                    } else {
                        val tList = cElem.getElementsByTagName("t")
                        if (tList.length > 0) {
                            (0 until tList.length).joinToString("") { tList.item(it).textContent ?: "" }
                        } else {
                            val isList = cElem.getElementsByTagName("is")
                            if (isList.length > 0) isList.item(0).textContent ?: "" else ""
                        }
                    }

                    val resolved = when (cellType) {
                        "s" -> {
                            val idx = rawVal.toIntOrNull()
                            if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else rawVal
                        }
                        "b" -> if (rawVal == "1") "True" else "False"
                        else -> rawVal
                    }

                    if (colIdx >= 0) {
                        rowMap[colIdx] = resolved
                    }
                }
            }
        } catch (_: Exception) {
            return null
        }

        if (rowsMap.isEmpty()) return null
        val minRowIdx = rowsMap.firstKey()
        val maxRowIdx = rowsMap.lastKey()
        val maxColCount = maxOf(
            rowsMap[minRowIdx]?.keys?.maxOrNull()?.plus(1) ?: 0,
            rowsMap.values.maxOfOrNull { (it.keys.maxOrNull() ?: -1) + 1 } ?: 0
        )
        if (maxColCount == 0) return null

        val headerRowMap = rowsMap[minRowIdx] ?: emptyMap()
        val dataRows = mutableListOf<List<String>>()

        for (r in (minRowIdx + 1)..maxRowIdx) {
            val rMap = rowsMap[r] ?: emptyMap()
            if (rMap.values.any { it.isNotBlank() }) {
                val rowCells = (0 until maxColCount).map { c -> rMap[c] ?: "" }
                dataRows.add(rowCells)
            }
        }

        val variables = (0 until maxColCount).map { c ->
            val rawName = headerRowMap[c]?.trim() ?: ""
            val cleanName = rawName.replace(" ", "_").ifBlank { "VAR${c + 1}" }
            val colVals = dataRows.mapNotNull { if (c < it.size) it[c].trim() else null }.filter { it.isNotBlank() }
            val isNumeric = colVals.isNotEmpty() && colVals.all { it.toDoubleOrNull() != null }

            VariableDefinition(
                id = "v_${c}_${System.currentTimeMillis()}",
                name = cleanName,
                type = if (isNumeric) VariableType.NUMERIC else VariableType.STRING,
                decimals = if (isNumeric) 2 else 0,
                align = if (isNumeric) AlignmentType.RIGHT else AlignmentType.LEFT,
                measure = if (isNumeric) MeasureType.SCALE else MeasureType.NOMINAL
            )
        }

        return Dataset(
            name = fileName,
            variables = variables,
            rows = dataRows
        )
    }

    private fun colLettersToIndex(letters: String): Int {
        var result = 0
        for (ch in letters.uppercase()) {
            if (ch in 'A'..'Z') {
                result = result * 26 + (ch - 'A' + 1)
            }
        }
        return result - 1
    }

    private fun indexToColLetters(index: Int): String {
        var temp = index + 1
        val sb = StringBuilder()
        while (temp > 0) {
            val rem = (temp - 1) % 26
            sb.append(('A'.code + rem).toChar())
            temp = (temp - 1) / 26
        }
        return sb.reverse().toString()
    }

    fun parseDelimitedText(text: String, fileName: String = "Imported_Data.csv"): Dataset? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return null

        // Detect delimiter: comma, tab, or semicolon
        val firstLine = lines[0]
        val delimiter = when {
            firstLine.count { it == '\t' } >= firstLine.count { it == ',' } && firstLine.count { it == '\t' } > 0 -> '\t'
            firstLine.count { it == ';' } > firstLine.count { it == ',' } -> ';'
            else -> ','
        }

        val parsedLines = lines.map { parseLine(it, delimiter) }
        if (parsedLines.isEmpty()) return null

        val headerRow = parsedLines[0]
        val rawDataRows = parsedLines.drop(1)

        val maxColCount = maxOf(headerRow.size, rawDataRows.maxOfOrNull { it.size } ?: 0)
        if (maxColCount == 0) return null

        val paddedRows = rawDataRows.map { row ->
            (0 until maxColCount).map { c -> if (c < row.size) row[c] else "" }
        }

        val variables = (0 until maxColCount).map { colIdx ->
            val rawColName = headerRow.getOrNull(colIdx)?.trim()?.removeSurrounding("\"", "'") ?: ""
            val colName = rawColName.ifBlank { "VAR${colIdx + 1}" }
            val colValues = paddedRows.mapNotNull { it.getOrNull(colIdx)?.trim() }.filter { it.isNotBlank() }
            val isNumeric = colValues.isNotEmpty() && colValues.all { it.toDoubleOrNull() != null }

            VariableDefinition(
                id = "v_${colIdx}_${System.currentTimeMillis()}",
                name = colName,
                type = if (isNumeric) VariableType.NUMERIC else VariableType.STRING,
                decimals = if (isNumeric) 2 else 0,
                align = if (isNumeric) AlignmentType.RIGHT else AlignmentType.LEFT,
                measure = if (isNumeric) MeasureType.SCALE else MeasureType.NOMINAL
            )
        }

        return Dataset(
            name = fileName,
            variables = variables,
            rows = paddedRows
        )
    }

    private fun parseLine(line: String, delimiter: Char): List<String> {
        val tokens = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false

        for (char in line) {
            when {
                char == '\"' || char == '\'' -> inQuotes = !inQuotes
                char == delimiter && !inQuotes -> {
                    tokens.add(sb.toString().trim().removeSurrounding("\"", "'"))
                    sb.clear()
                }
                else -> sb.append(char)
            }
        }
        tokens.add(sb.toString().trim().removeSurrounding("\"", "'"))
        return tokens
    }

    fun exportToCsv(dataset: Dataset): String {
        val sb = StringBuilder()
        sb.append(dataset.variables.joinToString(",") { escapeCsv(it.name) })
        sb.append("\n")

        for (row in dataset.rows) {
            val formattedRow = dataset.variables.indices.map { colIdx ->
                val cell = if (colIdx < row.size) row[colIdx] else ""
                escapeCsv(cell)
            }
            sb.append(formattedRow.joinToString(","))
            sb.append("\n")
        }
        return sb.toString()
    }

    fun exportToTsv(dataset: Dataset): String {
        val sb = StringBuilder()
        sb.append(dataset.variables.joinToString("\t") { it.name.replace("\t", " ") })
        sb.append("\n")

        for (row in dataset.rows) {
            val formattedRow = dataset.variables.indices.map { colIdx ->
                val cell = if (colIdx < row.size) row[colIdx] else ""
                cell.replace("\t", " ").replace("\n", " ")
            }
            sb.append(formattedRow.joinToString("\t"))
            sb.append("\n")
        }
        return sb.toString()
    }

    fun exportToSps(dataset: Dataset, syntaxCode: String): String {
        val sb = StringBuilder()
        sb.append("* Statsys / IBM SPSS Statistics Compatible Syntax File.\n")
        sb.append("* Dataset: ${dataset.name}.\n")
        sb.append("* Total Cases: ${dataset.rowCount}, Variables: ${dataset.variables.size}.\n\n")
        sb.append("DATA LIST FREE /\n")
        sb.append("  ").append(dataset.variables.joinToString(" ") { it.name }).append(".\n\n")
        sb.append(syntaxCode)
        if (!syntaxCode.trimEnd().endsWith(".")) sb.append(".")
        sb.append("\nEXECUTE.\n")
        return sb.toString()
    }

    fun exportToSpv(outputs: List<OutputItem>): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"spvHeader\": {\n")
        sb.append("    \"version\": \"SPSS Output Viewer 28.0\",\n")
        sb.append("    \"appName\": \"Statsys Statistical Suite\",\n")
        sb.append("    \"timestamp\": \"${System.currentTimeMillis()}\",\n")
        sb.append("    \"totalOutputs\": ${outputs.size}\n")
        sb.append("  },\n")
        sb.append("  \"outputItems\": [\n")
        outputs.forEachIndexed { idx, item ->
            sb.append("    {\n")
            sb.append("      \"id\": \"${item.id}\",\n")
            sb.append("      \"title\": \"${escapeJson(item.title)}\",\n")
            sb.append("      \"commandSyntax\": \"${escapeJson(item.commandSyntax)}\",\n")
            when (item) {
                is DescriptivesOutput -> {
                    sb.append("      \"type\": \"DESCRIPTIVES\",\n")
                    sb.append("      \"variables\": [${item.statsList.joinToString { "\"${it.variableName}\"" }}]\n")
                }
                is FrequenciesOutput -> {
                    sb.append("      \"type\": \"FREQUENCIES\",\n")
                    sb.append("      \"variable\": \"${item.tables.firstOrNull()?.variableName ?: ""}\"\n")
                }
                is ChartOutput -> {
                    sb.append("      \"type\": \"CHART\",\n")
                    sb.append("      \"chartType\": \"${item.chartType.name}\",\n")
                    sb.append("      \"statsSummary\": \"${escapeJson(item.statsSummary)}\"\n")
                }
                is CustomAnalysisOutput -> {
                    sb.append("      \"type\": \"CUSTOM_ANALYSIS\",\n")
                    sb.append("      \"tableCount\": ${item.tables.size},\n")
                    sb.append("      \"notes\": \"${escapeJson(item.notes)}\"\n")
                }
                else -> {
                    sb.append("      \"type\": \"GENERIC_OUTPUT\"\n")
                }
            }
            sb.append(if (idx < outputs.size - 1) "    },\n" else "    }\n")
        }
        sb.append("  ]\n}\n")
        return sb.toString()
    }

    fun exportToSav(dataset: Dataset): ByteArray {
        val sb = StringBuilder()
        sb.append("\$FL2@(#) SPSS DATA FILE Statsys Mobile Suite\n")
        sb.append("/VARIABLES=")
        sb.append(dataset.variables.joinToString(" ") { v ->
            "${v.name} (${if (v.type == VariableType.NUMERIC) "F8.${v.decimals}" else "A${v.width}"})"
        })
        sb.append("\n/VARIABLE LABELS\n")
        dataset.variables.filter { it.label.isNotBlank() }.forEach { v ->
            sb.append("  ${v.name} \"${v.label.replace("\"", "'")}\"\n")
        }
        sb.append("/VALUE LABELS\n")
        dataset.variables.filter { it.valueLabels.isNotEmpty() }.forEach { v ->
            sb.append("  ${v.name}\n")
            v.valueLabels.forEach { (k, lbl) ->
                sb.append("    $k \"${lbl.replace("\"", "'")}\"\n")
            }
        }
        sb.append("/BEGIN DATA\n")
        for (row in dataset.rows) {
            val line = dataset.variables.indices.map { c -> if (c < row.size) row[c] else "" }
            sb.append(line.joinToString("\t"))
            sb.append("\n")
        }
        sb.append("/END DATA.\n")
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    fun exportToXlsx(dataset: Dataset): ByteArray {
        val out = ByteArrayOutputStream()
        val zip = ZipOutputStream(out)

        // 1. [Content_Types].xml
        zip.putNextEntry(ZipEntry("[Content_Types].xml"))
        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""
        zip.write(contentTypes.toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        // 2. _rels/.rels
        zip.putNextEntry(ZipEntry("_rels/.rels"))
        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
        zip.write(rels.toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        // 3. xl/_rels/workbook.xml.rels
        zip.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
        val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
        zip.write(wbRels.toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        // 4. xl/workbook.xml
        zip.putNextEntry(ZipEntry("xl/workbook.xml"))
        val wb = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Data" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""
        zip.write(wb.toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        // 5. xl/worksheets/sheet1.xml
        zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
        val sheetBuilder = StringBuilder()
        sheetBuilder.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>
""")

        // Header row (row 1)
        sheetBuilder.append("    <row r=\"1\">\n")
        dataset.variables.forEachIndexed { colIdx, variable ->
            val ref = "${indexToColLetters(colIdx)}1"
            sheetBuilder.append("      <c r=\"$ref\" t=\"inlineStr\"><is><t>${escapeXml(variable.name)}</t></is></c>\n")
        }
        sheetBuilder.append("    </row>\n")

        // Data rows (row 2..N+1)
        dataset.rows.forEachIndexed { rowIdx, rowData ->
            val rNum = rowIdx + 2
            sheetBuilder.append("    <row r=\"$rNum\">\n")
            dataset.variables.forEachIndexed { colIdx, variable ->
                val cellVal = if (colIdx < rowData.size) rowData[colIdx] else ""
                if (cellVal.isNotBlank()) {
                    val ref = "${indexToColLetters(colIdx)}$rNum"
                    val num = cellVal.toDoubleOrNull()
                    if (variable.type == VariableType.NUMERIC && num != null) {
                        sheetBuilder.append("      <c r=\"$ref\"><v>$num</v></c>\n")
                    } else {
                        sheetBuilder.append("      <c r=\"$ref\" t=\"inlineStr\"><is><t>${escapeXml(cellVal)}</t></is></c>\n")
                    }
                }
            }
            sheetBuilder.append("    </row>\n")
        }

        sheetBuilder.append("""  </sheetData>
</worksheet>""")
        zip.write(sheetBuilder.toString().toByteArray(Charsets.UTF_8))
        zip.closeEntry()

        zip.finish()
        return out.toByteArray()
    }

    fun exportToPdf(dataset: Dataset, outputs: List<OutputItem>): ByteArray {
        val pdfDoc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4 portrait in points
        val page = pdfDoc.startPage(pageInfo)
        val canvas = page.canvas

        val paintTitle = Paint().apply {
            color = AndroidColor.rgb(15, 23, 42)
            textSize = 18f
            isFakeBoldText = true
        }
        val paintSubtitle = Paint().apply {
            color = AndroidColor.rgb(100, 116, 139)
            textSize = 11f
        }
        val paintHeader = Paint().apply {
            color = AndroidColor.rgb(30, 41, 59)
            textSize = 10f
            isFakeBoldText = true
        }
        val paintText = Paint().apply {
            color = AndroidColor.rgb(51, 65, 85)
            textSize = 9.5f
        }
        val paintBorder = Paint().apply {
            color = AndroidColor.rgb(226, 232, 240)
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }
        val paintHeaderBg = Paint().apply {
            color = AndroidColor.rgb(241, 245, 249)
            style = Paint.Style.FILL
        }

        var y = 40f
        canvas.drawText("Statsys Statistical Analysis Report", 40f, y, paintTitle)
        y += 18f
        canvas.drawText("Dataset: ${dataset.name} | Cases: ${dataset.rowCount} | Variables: ${dataset.variables.size}", 40f, y, paintSubtitle)
        y += 14f
        canvas.drawText("Generated: ${java.util.Date()}", 40f, y, paintSubtitle)
        y += 24f

        // Variable Dictionary Table Header
        canvas.drawRect(40f, y, 555f, y + 20f, paintHeaderBg)
        canvas.drawRect(40f, y, 555f, y + 20f, paintBorder)
        canvas.drawText("Variable", 46f, y + 14f, paintHeader)
        canvas.drawText("Type", 180f, y + 14f, paintHeader)
        canvas.drawText("Measure", 260f, y + 14f, paintHeader)
        canvas.drawText("Decimals", 350f, y + 14f, paintHeader)
        canvas.drawText("Label / Description", 420f, y + 14f, paintHeader)
        y += 20f

        val varsToShow = dataset.variables.take(15)
        for (v in varsToShow) {
            canvas.drawRect(40f, y, 555f, y + 18f, paintBorder)
            canvas.drawText(v.name.take(18), 46f, y + 13f, paintText)
            canvas.drawText(v.type.name, 180f, y + 13f, paintText)
            canvas.drawText(v.measure.name, 260f, y + 13f, paintText)
            canvas.drawText("${v.decimals}", 350f, y + 13f, paintText)
            canvas.drawText(v.label.ifBlank { "-" }.take(22), 420f, y + 13f, paintText)
            y += 18f
        }

        y += 24f
        canvas.drawText("Recent Analysis Outputs (${outputs.size} total)", 40f, y, paintHeader)
        y += 16f

        for (item in outputs.take(8)) {
            canvas.drawText("• [${item.commandSyntax.take(35)}] ${item.title.take(45)}", 46f, y, paintText)
            y += 15f
        }

        // Footer
        paintSubtitle.textSize = 8.5f
        canvas.drawText("Page 1 of 1 — Generated by Statsys Mobile Suite for Android", 40f, 810f, paintSubtitle)

        pdfDoc.finishPage(page)
        val byteOut = ByteArrayOutputStream()
        pdfDoc.writeTo(byteOut)
        pdfDoc.close()
        return byteOut.toByteArray()
    }

    private fun escapeXml(str: String): String {
        return str.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
    }

    private fun escapeJson(str: String): String {
        return str.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }

    fun exportReportText(outputs: List<OutputItem>): String {
        val sb = StringBuilder()
        sb.append("======================================================================\n")
        sb.append("STATSYS - STATISTICAL ANALYSIS REPORT\n")
        sb.append("Compatible with IBM SPSS Statistics Standard Output\n")
        sb.append("Generated on: ").append(java.util.Date().toString()).append("\n")
        sb.append("======================================================================\n\n")

        for (item in outputs) {
            sb.append("Command: ").append(item.commandSyntax).append("\n")
            sb.append("Title:   ").append(item.title).append("\n")
            sb.append("----------------------------------------------------------------------\n")
            when (item) {
                is DescriptivesOutput -> {
                    sb.append(String.format("%-20s %-8s %-12s %-12s %-12s %-12s\n", "Variable", "N", "Min", "Max", "Mean", "Std.Dev"))
                    for (s in item.statsList) {
                        sb.append(String.format("%-20s %-8d %-12.2f %-12.2f %-12.2f %-12.2f\n", s.variableName, s.n, s.min, s.max, s.mean, s.stdDev))
                    }
                }
                is FrequenciesOutput -> {
                    for (table in item.tables) {
                        sb.append("Variable: ").append(table.variableName).append("\n")
                        sb.append(String.format("%-20s %-10s %-10s %-12s\n", "Value", "Frequency", "Percent", "Cumulative %"))
                        for (e in table.entries) {
                            sb.append(String.format("%-20s %-10d %-9.1f%% %-11.1f%%\n", e.value, e.frequency, e.percent, e.cumulativePercent))
                        }
                    }
                }
                is IndependentTTestOutput -> {
                    for (res in item.results) {
                        sb.append("Test Variable: ").append(res.testVariable).append(" by ").append(res.groupingVariable).append("\n")
                        sb.append(String.format("t = %.3f, df = %.2f, Sig. (2-tailed) = %.4f\n", res.tStatistic, res.df, res.pValueTwoTailed))
                        sb.append(String.format("Mean Diff = %.2f, Std Error Diff = %.3f, 95%% CI: [%.2f, %.2f]\n", res.meanDifference, res.stdErrorDifference, res.confidenceInterval95.first, res.confidenceInterval95.second))
                    }
                }
                is AnovaOutput -> {
                    for (res in item.results) {
                        sb.append("ANOVA: ").append(res.dependentVariable).append(" by ").append(res.factorVariable).append("\n")
                        for (r in res.anovaRows) {
                            sb.append(String.format("%-18s SS: %-10.2f df: %-4d MS: %-10.2f F: %s Sig: %s\n", r.source, r.sumOfSquares, r.df, r.meanSquare, r.fStatistic?.let { String.format("%.3f", it) } ?: "", r.pValue?.let { String.format("%.4f", it) } ?: ""))
                        }
                    }
                }
                is CorrelationOutput -> {
                    sb.append("Correlations Matrix (Pearson r / Sig):\n")
                    for (v1 in item.variables) {
                        for (v2 in item.variables) {
                            val pair = item.pairs.firstOrNull { (it.var1 == v1 && it.var2 == v2) || (it.var1 == v2 && it.var2 == v1) }
                            if (pair != null) {
                                sb.append(String.format("%s <-> %s: r = %.3f, p = %.4f (N=%d)\n", v1, v2, pair.pearsonR, pair.pValue, pair.n))
                            }
                        }
                    }
                }
                is RegressionOutput -> {
                    for (res in item.results) {
                        sb.append("Model: Dependent = ").append(res.dependentVar).append("\n")
                        sb.append(String.format("R = %.3f, R2 = %.3f, Adj R2 = %.3f, SE = %.3f\n", res.r, res.rSquare, res.adjustedRSquare, res.stdErrorEstimate))
                        for (c in res.coefficients) {
                            sb.append(String.format("  %-16s B = %-8.3f SE = %-8.3f t = %-8.3f Sig = %.4f\n", c.term, c.b, c.stdError, c.t, c.sig))
                        }
                    }
                }
                is ChartOutput -> {
                    sb.append("Chart Type: ").append(item.chartType.name).append(" - ").append(item.statsSummary).append("\n")
                }
                is CustomAnalysisOutput -> {
                    for (t in item.tables) {
                        sb.append(t.title).append("\n")
                        sb.append(t.headers.joinToString(" | ")).append("\n")
                        for (r in t.rows) {
                            sb.append(r.joinToString(" | ")).append("\n")
                        }
                        sb.append("\n")
                    }
                    if (item.notes.isNotBlank()) sb.append("Notes: ").append(item.notes).append("\n")
                }
                is LogOutput -> {
                    sb.append(item.message).append("\n")
                }
            }
            sb.append("\n")
        }
        return sb.toString()
    }

    private fun escapeCsv(text: String): String {
        return if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
            "\"" + text.replace("\"", "\"\"") + "\""
        } else {
            text
        }
    }

    fun createIrisDataset(): Dataset {
        val vars = listOf(
            VariableDefinition("v1", "Sepal_Length", VariableType.NUMERIC, 8, 2, "Sepal Length in cm", emptyMap(), "None", 8, AlignmentType.RIGHT, MeasureType.SCALE),
            VariableDefinition("v2", "Sepal_Width", VariableType.NUMERIC, 8, 2, "Sepal Width in cm", emptyMap(), "None", 8, AlignmentType.RIGHT, MeasureType.SCALE),
            VariableDefinition("v3", "Petal_Length", VariableType.NUMERIC, 8, 2, "Petal Length in cm", emptyMap(), "None", 8, AlignmentType.RIGHT, MeasureType.SCALE),
            VariableDefinition("v4", "Petal_Width", VariableType.NUMERIC, 8, 2, "Petal Width in cm", emptyMap(), "None", 8, AlignmentType.RIGHT, MeasureType.SCALE),
            VariableDefinition("v5", "Species", VariableType.STRING, 16, 0, "Iris Species", mapOf("Setosa" to "Iris Setosa", "Versicolor" to "Iris Versicolor", "Virginica" to "Iris Virginica"), "None", 8, AlignmentType.LEFT, MeasureType.NOMINAL)
        )
        val rows = mutableListOf<List<String>>()
        for (i in 1..50) rows.add(listOf("5.1", "3.5", "1.4", "0.2", "Setosa"))
        for (i in 1..50) rows.add(listOf("6.2", "2.9", "4.3", "1.3", "Versicolor"))
        for (i in 1..50) rows.add(listOf("6.7", "3.1", "5.6", "2.1", "Virginica"))

        return Dataset(name = "Iris_Flower_Dataset.csv", variables = vars, rows = rows)
    }

    fun createStudentScoresDataset(): Dataset {
        val vars = listOf(
            VariableDefinition("v1", "StudentID", VariableType.STRING, 8, 0, "Student Identifier", emptyMap(), "None", 8, AlignmentType.LEFT, MeasureType.NOMINAL),
            VariableDefinition("v2", "Gender", VariableType.STRING, 8, 0, "Gender", mapOf("M" to "Male", "F" to "Female"), "None", 8, AlignmentType.CENTER, MeasureType.NOMINAL),
            VariableDefinition("v3", "Test_Prep", VariableType.STRING, 12, 0, "Test Preparation Course", mapOf("Completed" to "Completed", "None" to "None"), "None", 8, AlignmentType.LEFT, MeasureType.NOMINAL),
            VariableDefinition("v4", "Math_Score", VariableType.NUMERIC, 8, 0, "Mathematics Score (0-100)", emptyMap(), "None", 8, AlignmentType.RIGHT, MeasureType.SCALE),
            VariableDefinition("v5", "Reading_Score", VariableType.NUMERIC, 8, 0, "Reading Score (0-100)", emptyMap(), "None", 8, AlignmentType.RIGHT, MeasureType.SCALE),
            VariableDefinition("v6", "Writing_Score", VariableType.NUMERIC, 8, 0, "Writing Score (0-100)", emptyMap(), "None", 8, AlignmentType.RIGHT, MeasureType.SCALE)
        )
        val rows = mutableListOf<List<String>>()
        for (i in 1..80) {
            val prep = if (i % 2 == 0) "Completed" else "None"
            val gender = if (i % 3 == 0) "F" else "M"
            val base = if (prep == "Completed") 78 else 64
            val math = (base + (i % 17) - 8).coerceIn(40, 99)
            val reading = (base + 3 + (i % 13) - 6).coerceIn(45, 100)
            val writing = (base + 2 + (i % 15) - 7).coerceIn(42, 98)
            rows.add(listOf("STU" + i.toString().padStart(3, '0'), gender, prep, "$math", "$reading", "$writing"))
        }
        return Dataset(name = "Students_Academic_Performance.csv", variables = vars, rows = rows)
    }
}
