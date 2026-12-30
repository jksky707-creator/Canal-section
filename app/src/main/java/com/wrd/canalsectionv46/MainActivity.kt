package com.wrd.canalsectionv46

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.print.PrintAttributes
import android.print.PrintManager
import android.provider.MediaStore
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.FileOutputStream
import org.json.JSONArray
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        val data = result.data
        val uris = if (result.resultCode == RESULT_OK && data != null) {
            data.data?.let { arrayOf(it) }
                ?: WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
        } else null
        callback.onReceiveValue(uris)
        filePathCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this)
        setContentView(webView)

        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.builtInZoomControls = false
        settings.displayZoomControls = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true

        webView.addJavascriptInterface(AndroidBridge(this, webView), "AndroidBridge")

        webView.webViewClient = WebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.filePathCallback?.onReceiveValue(null)
                this@MainActivity.filePathCallback = filePathCallback
                return try {
                    // Use */* so .xlsx, .csv, .cfg files are NEVER greyed out on Android file pickers
                    val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                    }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (e: Exception) {
                    this@MainActivity.filePathCallback = null
                    Toast.makeText(this@MainActivity, "File picker error: ${e.message}", Toast.LENGTH_SHORT).show()
                    false
                }
            }
        }

        webView.loadUrl("file:///android_asset/index.html")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    inner class AndroidBridge(private val context: Context, private val wv: WebView) {

        @JavascriptInterface
        fun saveTextFile(filename: String, mimeType: String, content: String): Boolean {
            return try {
                val bytes = content.toByteArray(Charsets.UTF_8)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CanalSectionV46")
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Could not create file in Downloads")
                    resolver.openOutputStream(uri)?.use { it.write(bytes) }
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "CanalSectionV46"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    FileOutputStream(File(dir, filename)).use { it.write(bytes) }
                }
                runOnUiThread {
                    Toast.makeText(context, "Saved: Downloads/CanalSectionV46/$filename", Toast.LENGTH_LONG).show()
                }
                true
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
                false
            }
        }

        @JavascriptInterface
        fun saveBase64File(filename: String, mimeType: String, base64Data: String): Boolean {
            return try {
                val rawBytes = Base64.decode(base64Data, Base64.DEFAULT)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CanalSectionV46")
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Cannot create file")
                    resolver.openOutputStream(uri)?.use { it.write(rawBytes) }
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "CanalSectionV46"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    FileOutputStream(File(dir, filename)).use { it.write(rawBytes) }
                }
                runOnUiThread {
                    Toast.makeText(context, "Excel Saved: Downloads/CanalSectionV46/$filename", Toast.LENGTH_LONG).show()
                }
                true
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
                false
            }
        }

        @JavascriptInterface
        fun saveXlsxFile(filename: String, sheetName: String, rowsJson: String): Boolean {
            return try {
                val safeName = if (filename.lowercase().endsWith(".xlsx")) filename else "$filename.xlsx"
                val rows = JSONArray(rowsJson)
                val xlsxBytes = buildSimpleXlsx(sheetName.ifBlank { "Sheet1" }, rows)
                val mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mime)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CanalSectionV46")
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw IllegalStateException("Could not create .xlsx in Downloads")
                    resolver.openOutputStream(uri)?.use { it.write(xlsxBytes) }
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "CanalSectionV46"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    FileOutputStream(File(dir, safeName)).use { it.write(xlsxBytes) }
                }
                runOnUiThread {
                    Toast.makeText(context, "Excel Saved: Downloads/CanalSectionV46/$safeName", Toast.LENGTH_LONG).show()
                }
                true
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(context, "Excel save failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
                false
            }
        }

        private fun xmlEsc(s: String): String = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

        private fun colLet(idx: Int): String {
            var n = idx + 1
            val sb = StringBuilder()
            while (n > 0) {
                val rem = (n - 1) % 26
                sb.append(('A'.code + rem).toChar())
                n = (n - 1) / 26
            }
            return sb.reverse().toString()
        }

        private fun buildSimpleXlsx(sheetName: String, rows: JSONArray): ByteArray {
            val q = '"'
            val shXml = StringBuilder()
            shXml.append("<?xml version=${q}1.0${q} encoding=${q}UTF-8${q} standalone=${q}yes${q}?>")
            shXml.append("<worksheet xmlns=${q}http://schemas.openxmlformats.org/spreadsheetml/2006/main${q}><sheetData>")
            for (r in 0 until rows.length()) {
                val rowArr = rows.getJSONArray(r)
                shXml.append("<row r=${q}${r + 1}${q}>")
                for (c in 0 until rowArr.length()) {
                    if (rowArr.isNull(c)) continue
                    val raw = rowArr.get(c)
                    val ref = "${colLet(c)}${r + 1}"
                    if (raw is Number) {
                        shXml.append("<c r=${q}$ref${q}><v>$raw</v></c>")
                    } else {
                        val str = raw.toString()
                        if (str.isNotEmpty()) {
                            shXml.append("<c r=${q}$ref${q} t=${q}inlineStr${q}><is><t>${xmlEsc(str)}</t></is></c>")
                        }
                    }
                }
                shXml.append("</row>")
            }
            shXml.append("</sheetData></worksheet>")

            val contentTypes = "<?xml version=${q}1.0${q} encoding=${q}UTF-8${q} standalone=${q}yes${q}?>" +
                "<Types xmlns=${q}http://schemas.openxmlformats.org/package/2006/content-types${q}>" +
                "<Default Extension=${q}rels${q} ContentType=${q}application/vnd.openxmlformats-package.relationships+xml${q}/>" +
                "<Default Extension=${q}xml${q} ContentType=${q}application/xml${q}/>" +
                "<Override PartName=${q}/xl/workbook.xml${q} ContentType=${q}application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml${q}/>" +
                "<Override PartName=${q}/xl/worksheets/sheet1.xml${q} ContentType=${q}application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml${q}/>" +
                "</Types>"

            val rootRels = "<?xml version=${q}1.0${q} encoding=${q}UTF-8${q} standalone=${q}yes${q}?>" +
                "<Relationships xmlns=${q}http://schemas.openxmlformats.org/package/2006/relationships${q}>" +
                "<Relationship Id=${q}rId1${q} Type=${q}http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument${q} Target=${q}xl/workbook.xml${q}/>" +
                "</Relationships>"

            val wbXml = "<?xml version=${q}1.0${q} encoding=${q}UTF-8${q} standalone=${q}yes${q}?>" +
                "<workbook xmlns=${q}http://schemas.openxmlformats.org/spreadsheetml/2006/main${q} xmlns:r=${q}http://schemas.openxmlformats.org/officeDocument/2006/relationships${q}>" +
                "<sheets><sheet name=${q}${xmlEsc(sheetName.take(31))}${q} sheetId=${q}1${q} r:id=${q}rId1${q}/></sheets></workbook>"

            val wbRels = "<?xml version=${q}1.0${q} encoding=${q}UTF-8${q} standalone=${q}yes${q}?>" +
                "<Relationships xmlns=${q}http://schemas.openxmlformats.org/package/2006/relationships${q}>" +
                "<Relationship Id=${q}rId1${q} Type=${q}http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet${q} Target=${q}worksheets/sheet1.xml${q}/>" +
                "</Relationships>"

            val bos = ByteArrayOutputStream()
            ZipOutputStream(bos).use { zos ->
                fun put(name: String, data: String) {
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(data.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
                put("[Content_Types].xml", contentTypes)
                put("_rels/.rels", rootRels)
                put("xl/workbook.xml", wbXml)
                put("xl/_rels/workbook.xml.rels", wbRels)
                put("xl/worksheets/sheet1.xml", shXml.toString())
            }
            return bos.toByteArray()
        }

        @JavascriptInterface
        fun unzipXlsxBase64(b64: String): String {
            return try {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                val out = JSONObject()
                ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        val nl = name.lowercase().trimStart('/')
                        if (nl == "xl/sharedstrings.xml" || nl == "xl/workbook.xml" || nl == "xl/_rels/workbook.xml.rels" || nl.startsWith("xl/worksheets/sheet")) {
                            out.put(name, zis.readBytes().toString(Charsets.UTF_8))
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
                out.toString()
            } catch (e: Exception) {
                JSONObject().put("error", e.message ?: "Unzip failed").toString()
            }
        }


        @JavascriptInterface
        fun setOrientation(mode: String) {
            runOnUiThread {
                requestedOrientation = when (mode.uppercase()) {
                    "LANDSCAPE" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    "PORTRAIT" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }

        @JavascriptInterface
        fun printPdf(jobName: String, landscape: Boolean) {
            runOnUiThread {
                val printManager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
                val printAdapter = wv.createPrintDocumentAdapter(jobName)
                val media = if (landscape) PrintAttributes.MediaSize.ISO_A4.asLandscape()
                            else PrintAttributes.MediaSize.ISO_A4.asPortrait()
                val attrs = PrintAttributes.Builder()
                    .setMediaSize(media)
                    .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                    .build()
                printManager.print(jobName, printAdapter, attrs)
            }
        }
    }
}
