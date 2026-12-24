package com.wifitransfer.local

import android.app.Activity
import android.os.Bundle
import android.os.PowerManager
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.widget.*
import java.io.*
import java.net.ServerSocket
import java.net.Socket
import java.net.NetworkInterface
import java.net.Inet4Address
import java.net.URLDecoder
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
    private lateinit var toggle: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this).apply { orientation = 1; setPadding(24, 28, 24, 24) }
        fun label(s: String, size: Float) = TextView(this).apply { text=s; textSize=size; setPadding(0, 10, 0, 10) }
        box.addView(label("WiFi Transfer", 27f))
        box.addView(label("Envía archivos al iPad por la red Wi-Fi local, sin Internet.", 15f))
        status = label("Servidor detenido", 18f); box.addView(status)
        address = label("Activa el punto de acceso del teléfono y pulsa Iniciar.", 15f).apply { setTextIsSelectable(true) }; box.addView(address)
        toggle = Button(this).apply { text="Iniciar servidor"; setOnClickListener { if (running) stopServer() else startServer() } }; box.addView(toggle)
        box.addView(Button(this).apply { text="Elegir archivos"; setOnClickListener { pick() } })
        box.addView(Button(this).apply { text="Vaciar selección"; setOnClickListener { selected.clear(); refreshList() } })
        list = label("Todavía no has elegido archivos.", 14f); box.addView(list)
        box.addView(label("En el iPad, conéctate al punto de acceso de este Android y abre en Safari la dirección que aparece arriba. Mantén esta app abierta durante la transferencia.", 13f))
        setContentView(ScrollView(this).apply { addView(box) })
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { type="*/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true); addCategory(Intent.CATEGORY_OPENABLE) }
        startActivityForResult(i, 7)
    }
    @Deprecated("legacy callback")
    override fun onActivityResult(requestCode:Int, resultCode:Int, data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=7 || resultCode!=RESULT_OK || data==null) return
        data.clipData?.let { c -> for(n in 0 until c.itemCount) add(c.getItemAt(n).uri) } ?: data.data?.let { add(it) }
        refreshList()
    }
    private fun add(uri:Uri) { if(!selected.contains(uri)) selected.add(uri) }
    private fun name(uri:Uri):String {
        var n="archivo"
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null,null,null)?.use { if(it.moveToFirst()) n=it.getString(0) ?: n }
        return n.replace(Regex("[\\r\\n]"), "_")
    }
    private fun refreshList() { list.text=if(selected.isEmpty()) "Todavía no has elegido archivos." else selected.joinToString("\n") { "• ${name(it)}" } }
    private fun startServer() {
        pool.execute {
            try {
                server=ServerSocket(8787, 20, java.net.InetAddress.getByName("0.0.0.0")); running=true
                val pm=getSystemService(POWER_SERVICE) as PowerManager
                lock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"WiFiTransfer:Server").also { it.acquire() }
                runOnUiThread { toggle.text="Detener servidor"; status.text="Servidor activo"; address.text="En Safari abre:\nhttp://${hotspotIp()}:8787" }
                while(running) { val s=server?.accept() ?: break; pool.execute { handle(s) } }
            } catch(e:Exception) { runOnUiThread { status.text="No se pudo iniciar: ${e.message}"; toggle.text="Iniciar servidor" } ; stopServer() }
        }
    }
    private fun stopServer() { running=false; try { server?.close() } catch(_:Exception) {}; server=null; try { lock?.release() } catch(_:Exception) {}; lock=null; runOnUiThread { status.text="Servidor detenido"; toggle.text="Iniciar servidor"; address.text="Activa el punto de acceso y pulsa Iniciar." } }
    private fun hotspotIp():String {
        try { val en=NetworkInterface.getNetworkInterfaces(); while(en.hasMoreElements()) { val ni=en.nextElement(); val a=ni.inetAddresses; while(a.hasMoreElements()) { val ip=a.nextElement(); if(ip is Inet4Address && !ip.isLoopbackAddress && ip.hostAddress.startsWith("192.168.")) return ip.hostAddress } } } catch(_:Exception) {}
        return "IP-DEL-TELEFONO"
    }
    private fun handle(socket:Socket) {
        socket.use { s ->
            s.soTimeout=15000
            val input=BufferedInputStream(s.getInputStream()); val out=BufferedOutputStream(s.getOutputStream())
            val line=readLine(input) ?: return
            val parts=line.split(" "); val path=parts.getOrNull(1) ?: "/"
            while(true) { val h=readLine(input) ?: break; if(h.isEmpty()) break }
            if(path.startsWith("/get/")) {
                val idx=path.removePrefix("/get/").substringBefore("?").toIntOrNull()
                if(idx==null || idx !in selected.indices) { respond(out,"404 Not Found","text/plain","Archivo no encontrado"); return }
                val uri=selected[idx]; val filename=name(uri)
                val stream=contentResolver.openInputStream(uri)
                if(stream==null) { respond(out,"404 Not Found","text/plain","No se pudo leer el archivo"); return }
                val bytes=stream.use { it.readBytes() }
                val safe=URLEncoder.encode(filename,"UTF-8").replace("+","%20")
                val header="HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: ${bytes.size}\r\nContent-Disposition: attachment; filename*=UTF-8''$safe\r\nConnection: close\r\n\r\n"
                out.write(header.toByteArray(Charsets.UTF_8)); out.write(bytes); out.flush()
            } else {
                val html=buildString {
                    append("<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><meta charset='utf-8'><title>WiFi Transfer</title><style>body{font:17px Arial;margin:24px;background:#f4f7fb;color:#17243a}a{display:block;padding:16px;margin:10px 0;background:white;border-radius:10px;color:#1457a6;text-decoration:none;overflow-wrap:anywhere}</style></head><body><h2>WiFi Transfer</h2><p>Archivos compartidos desde Android</p>")
                    if(selected.isEmpty()) append("<p>Aún no hay archivos. Vuelve a Android y pulsa Elegir archivos.</p>")
                    selected.forEachIndexed { i,u -> append("<a href='/get/$i'>Descargar: ${escape(name(u))}</a>") }
                    append("</body></html>")
                }
                respond(out,"200 OK","text/html; charset=utf-8",html)
            }
        }
    }
    private fun readLine(input:InputStream):String? { val b=ByteArrayOutputStream(); var prev=-1; while(true) { val c=input.read(); if(c==-1) return if(b.size()==0) null else b.toString("UTF-8"); if(prev==13 && c==10) break; if(prev!=-1) b.write(prev); prev=c }; return b.toString("UTF-8") }
    private fun respond(out:OutputStream,status:String,type:String,body:String) { val b=body.toByteArray(Charsets.UTF_8); out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray()); out.write(b); out.flush() }
    private fun escape(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;")
    private fun toast(s:String)=runOnUiThread { Toast.makeText(this,s,Toast.LENGTH_LONG).show() }
    override fun onDestroy() { stopServer(); pool.shutdownNow(); super.onDestroy() }
}
