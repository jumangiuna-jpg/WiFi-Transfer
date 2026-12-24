package com.wifitransfer.local

import android.app.Activity
import android.os.Bundle
import android.os.PowerManager
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.io.*
import java.net.ServerSocket
import java.net.Socket
import java.net.NetworkInterface
import java.net.Inet4Address
import java.net.URLEncoder
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val pool = Executors.newCachedThreadPool()
    @Volatile private var running = false
    private var server: ServerSocket? = null
    private var lock: PowerManager.WakeLock? = null
    private val selected = mutableListOf<Uri>()
    private lateinit var status: TextView
    private lateinit var address: TextView
    private lateinit var list: TextView
    private lateinit var count: TextView
    private lateinit var toggle: Button
    private lateinit var addressCard: LinearLayout

    private val navy = Color.rgb(17, 30, 54)
    private val blue = Color.rgb(35, 112, 245)
    private val muted = Color.rgb(104, 120, 145)
    private val pale = Color.rgb(241, 246, 253)
    private val green = Color.rgb(18, 160, 112)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(14, 37, 78)
        window.navigationBarColor = Color.rgb(241, 246, 253)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(24))
            background = solid(pale, 0)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true; addView(page) }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = TextView(this).apply {
            text = "⇄"; textSize = 28f; gravity = Gravity.CENTER
            setTextColor(Color.WHITE); background = rounded(blue, 18)
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
        }
        top.addView(logo)
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(13), 0, 0, 0)
        }
        brand.addView(text("WiFi Transfer", 23f, navy, true))
        brand.addView(text("COMPARTIR SIN INTERNET", 10f, muted, true))
        top.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(top)
        page.addView(space(22))

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(21), dp(20), dp(20))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(20, 75, 164), Color.rgb(47, 130, 250))
            ).apply { cornerRadius = dp(24).toFloat() }
        }
        hero.addView(text("Tus archivos,\na un toque de distancia.", 24f, Color.WHITE, true))
        hero.addView(text("Conecta tu iPad al punto de acceso de este teléfono y transfiere por Safari.", 14f, Color.rgb(225, 237, 255), false).apply {
            setPadding(0, dp(10), 0, dp(16))
        })
        val stateRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val dot = TextView(this).apply {
            text = "●"; textSize = 12f; setTextColor(Color.rgb(255, 220, 120))
        }
        stateRow.addView(dot)
        status = text("  Servidor detenido", 14f, Color.WHITE, true)
        stateRow.addView(status)
        hero.addView(stateRow)
        page.addView(hero)
        page.addView(space(17))

        val serverTitle = text("CONEXIÓN", 12f, muted, true)
        page.addView(serverTitle)
        page.addView(space(8))
        addressCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(17), dp(15), dp(17), dp(15))
            background = rounded(Color.WHITE, 18)
        }
        addressCard.addView(text("Dirección para tu iPad", 13f, muted, true))
        address = text("Activa el anclaje Wi-Fi y pulsa Iniciar servidor.", 16f, navy, true).apply {
            setPadding(0, dp(8), 0, dp(4)); setTextIsSelectable(true)
        }
        addressCard.addView(address)
        addressCard.addView(text("Cuando el servidor esté activo, toca la dirección para copiarla.", 12f, muted, false))
        addressCard.setOnClickListener {
            val value = address.text.toString()
            if (value.startsWith("http")) {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Dirección WiFi Transfer", value))
                Toast.makeText(this, "Dirección copiada", Toast.LENGTH_SHORT).show()
            }
        }
        page.addView(addressCard)
        page.addView(space(13))

        toggle = Button(this).apply {
            text = "▶   INICIAR SERVIDOR"
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            background = rounded(blue, 16)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener { if (running) stopServer() else startServer() }
        }
        page.addView(toggle, LinearLayout.LayoutParams(-1, dp(56)))
        page.addView(space(22))

        val filesHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        filesHeader.addView(text("TUS ARCHIVOS", 12f, muted, true), LinearLayout.LayoutParams(0, -2, 1f))
        count = text("0 seleccionados", 12f, blue, true)
        filesHeader.addView(count)
        page.addView(filesHeader)
        page.addView(space(8))

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val choose = Button(this).apply {
            text = "＋  Añadir archivos"; isAllCaps = false; textSize = 14f
            setTextColor(Color.WHITE); background = rounded(navy, 15)
            setOnClickListener { pick() }
        }
        actions.addView(choose, LinearLayout.LayoutParams(0, dp(50), 1f))
        val clear = Button(this).apply {
            text = "Vaciar"; isAllCaps = false; textSize = 13f
            setTextColor(navy); background = rounded(Color.WHITE, 15)
            setOnClickListener { selected.clear(); refreshList() }
        }
        val clearParams = LinearLayout.LayoutParams(dp(94), dp(50)); clearParams.leftMargin = dp(8)
        actions.addView(clear, clearParams)
        page.addView(actions)
        page.addView(space(9))

        val fileCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(15), dp(13), dp(15), dp(13))
            background = rounded(Color.WHITE, 16)
        }
        list = text("Todavía no has añadido archivos.", 14f, muted, false)
        fileCard.addView(list)
        page.addView(fileCard)
        page.addView(space(18))

        val how = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(17), dp(16), dp(17), dp(16))
            background = rounded(Color.rgb(229, 239, 255), 17)
        }
        how.addView(text("CÓMO CONECTAR", 12f, blue, true))
        how.addView(text("1. Activa el anclaje o punto de acceso Wi-Fi del POCO.\n2. Conecta el iPad a esa red.\n3. Inicia el servidor y añade tus archivos.\n4. Abre Safari en el iPad y escribe la dirección mostrada.", 13f, navy, false).apply {
            setPadding(0, dp(9), 0, 0)
        })
        page.addView(how)
        page.addView(space(14))
        page.addView(text("Consejo: mantén esta aplicación abierta durante la transferencia. No necesitas Internet; ambos dispositivos deben estar en la misma red.", 12f, muted, false))
        setContentView(scroll)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun space(h: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }
    private fun text(s: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }
    private fun solid(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }
    private fun rounded(color: Int, radius: Int) = solid(color, radius)

    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(i, 7)
    }

    @Deprecated("legacy callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 7 || resultCode != RESULT_OK || data == null) return
        data.clipData?.let { c -> for (n in 0 until c.itemCount) add(c.getItemAt(n).uri) }
            ?: data.data?.let { add(it) }
        refreshList()
    }

    private fun add(uri: Uri) {
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
        if (!selected.contains(uri)) selected.add(uri)
    }

    private fun name(uri: Uri): String {
        var n = "archivo"
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) n = it.getString(0) ?: n
        }
        return n.replace(Regex("[\\r\\n]"), "_")
    }

    private fun refreshList() {
        count.text = "${selected.size} seleccionados"
        list.text = if (selected.isEmpty()) "Todavía no has añadido archivos."
        else selected.mapIndexed { i, u -> "${i + 1}.  ${name(u)}" }.joinToString("\n")
    }

    private fun startServer() {
        pool.execute {
            try {
                server = ServerSocket(8787, 20, java.net.InetAddress.getByName("0.0.0.0"))
                running = true
                val pm = getSystemService(POWER_SERVICE) as PowerManager
                lock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WiFiTransfer:Server").also { it.acquire() }
                runOnUiThread {
                    status.text = "  ●  Servidor activo"
                    toggle.text = "■   DETENER SERVIDOR"
                    toggle.background = rounded(green, 16)
                    address.text = "http://${hotspotIp()}:8787"
                }
                while (running) {
                    val s = server?.accept() ?: break
                    pool.execute { handle(s) }
                }
            } catch (e: Exception) {
                if (running) runOnUiThread { Toast.makeText(this, "No se pudo iniciar: ${e.message}", Toast.LENGTH_LONG).show() }
                stopServer()
            }
        }
    }

    private fun stopServer() {
        running = false
        try { server?.close() } catch (_: Exception) {}
        server = null
        try { lock?.release() } catch (_: Exception) {}
        lock = null
        runOnUiThread {
            status.text = "  ●  Servidor detenido"
            toggle.text = "▶   INICIAR SERVIDOR"
            toggle.background = rounded(blue, 16)
            address.text = "Activa el anclaje Wi-Fi y pulsa Iniciar servidor."
        }
    }

    private fun hotspotIp(): String {
        try {
            val en = NetworkInterface.getNetworkInterfaces()
            while (en.hasMoreElements()) {
                val ni = en.nextElement()
                val a = ni.inetAddresses
                while (a.hasMoreElements()) {
                    val ip = a.nextElement()
                    if (ip is Inet4Address && !ip.isLoopbackAddress &&
                        (ip.hostAddress.startsWith("192.168.") || ip.hostAddress.startsWith("172.") || ip.hostAddress.startsWith("10."))) {
                        return ip.hostAddress
                    }
                }
            }
        } catch (_: Exception) {}
        return "IP-DEL-TELEFONO"
    }

    private fun handle(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 15000
            val input = BufferedInputStream(s.getInputStream())
            val out = BufferedOutputStream(s.getOutputStream())
            val line = readLine(input) ?: return
            val path = line.split(" ").getOrNull(1) ?: "/"
            while (true) { val h = readLine(input) ?: break; if (h.isEmpty()) break }
            if (path.startsWith("/get/")) {
                val idx = path.removePrefix("/get/").substringBefore("?").toIntOrNull()
                if (idx == null || idx !in selected.indices) { respond(out, "404 Not Found", "text/plain", "Archivo no encontrado"); return }
                val uri = selected[idx]
                val stream = contentResolver.openInputStream(uri)
                if (stream == null) { respond(out, "404 Not Found", "text/plain", "No se pudo leer el archivo"); return }
                val bytes = stream.use { it.readBytes() }
                val safe = URLEncoder.encode(name(uri), "UTF-8").replace("+", "%20")
                    val fallback = name(uri).replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val header = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: application/octet-stream\r\n" +
                            "Content-Length: ${bytes.size}\r\n" +
                            "Content-Disposition: attachment; filename=\"$fallback\"; filename*=UTF-8''$safe\r\n" +
                            "Cache-Control: no-store\r\n" +
                            "Connection: close\r\n\r\n"
                    out.write(header.toByteArray(Charsets.UTF_8))
                    out.write(bytes)
                    out.flush()
            } else {
                val html = buildString {
                    append("""<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="theme-color" content="#174da5"><title>WiFi Transfer</title><style>
                    *{box-sizing:border-box}body{margin:0;padding:24px 16px 40px;background:#f1f6fd;color:#17243a;font:16px -apple-system,BlinkMacSystemFont,Arial,sans-serif}
                    .wrap{max-width:620px;margin:auto}.hero{padding:25px 22px;border-radius:23px;color:white;background:linear-gradient(135deg,#164b9d,#3787fa);box-shadow:0 12px 30px #174da533}
                    .brand{font-size:13px;letter-spacing:2px;opacity:.85}.hero h1{font-size:28px;margin:12px 0 8px}.hero p{line-height:1.5;margin:0;color:#e2edff}
                    .section{margin:24px 2px 12px;font-size:12px;font-weight:800;letter-spacing:1.4px;color:#71809a}
                    .file{display:flex;align-items:center;gap:13px;padding:16px;margin:10px 0;background:white;border-radius:17px;text-decoration:none;color:#17243a;box-shadow:0 4px 15px #1b35500c}
                    .ico{width:43px;height:43px;border-radius:13px;background:#e8f1ff;display:grid;place-items:center;font-size:21px}
                    .name{font-weight:700;overflow-wrap:anywhere;flex:1}.down{color:#2672ed;font-size:13px;font-weight:800}
                    .empty{padding:22px;background:white;border-radius:16px;color:#71809a;line-height:1.5}
                    footer{text-align:center;color:#8794a8;font-size:12px;margin-top:25px}
                    </style></head><body><main class="wrap"><header class="hero"><div class="brand">⇄　WIFI TRANSFER</div><h1>Tus archivos están aquí.</h1><p>Selecciona un archivo para descargarlo en tu iPad. No necesitas Internet.</p></header><div class="section">ARCHIVOS DISPONIBLES</div>""")
                    if (selected.isEmpty()) append("<div class='empty'>Todavía no hay archivos compartidos. Vuelve al teléfono y toca <b>Añadir archivos</b>.</div>")
                    selected.forEachIndexed { i, u ->
                        val nm = escape(name(u))
                        append("<a class='file' href='/get/$i'><span class='ico'>📄</span><span class='name'>$nm</span><span class='down'>DESCARGAR ↓</span></a>")
                    }
                    append("<footer>Conexión local y privada · WiFi Transfer</footer></main></body></html>")
                }
                respond(out, "200 OK", "text/html; charset=utf-8", html)
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val b = ByteArrayOutputStream(); var prev = -1
        while (true) {
            val c = input.read()
            if (c == -1) return if (b.size() == 0) null else b.toString("UTF-8")
            if (prev == 13 && c == 10) break
            if (prev != -1) b.write(prev)
            prev = c
        }
        return b.toString("UTF-8")
    }

    private fun respond(out: OutputStream, status: String, type: String, body: String) {
        val b = body.toByteArray(Charsets.UTF_8)
        out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(b); out.flush()
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    override fun onDestroy() { stopServer(); pool.shutdownNow(); super.onDestroy() }
}
