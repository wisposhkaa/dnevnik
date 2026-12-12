package ru.school93.diary.sync

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import org.json.JSONArray
import org.json.JSONObject
import ru.school93.diary.BuildConfig
import ru.school93.diary.data.DiaryDatabase
import ru.school93.diary.data.HomeworkEntryEntity
import ru.school93.diary.data.PhotoStorage
import ru.school93.diary.data.ScheduleSeed
import ru.school93.diary.data.SubjectEntity
import ru.school93.diary.notifications.SubjectNormalizer
import ru.school93.diary.widgets.WidgetUpdateHelper
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.time.DayOfWeek
import java.time.LocalDate

class WifiSyncServer(private val context: Context) {
    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private var serverSocket: ServerSocket? = null
    private var discoverySocket: DatagramSocket? = null

    @Volatile
    private var running = false

    fun start() {
        if (running) return
        running = true

        scope.launch { runDiscoveryLoop() }
        scope.launch { runHttpAcceptLoop() }
    }

    fun stop() {
        running = false
        runCatching { serverSocket?.close() }
        runCatching { discoverySocket?.close() }
        serverSocket = null
        discoverySocket = null
        scope.cancel()
    }

    private fun runDiscoveryLoop() {
        runCatching {
            val socket = DatagramSocket(DISCOVERY_PORT).apply { broadcast = true }
            discoverySocket = socket
            val buf = ByteArray(256)
            while (running) {
                val packet = DatagramPacket(buf, buf.size)
                socket.receive(packet)
                val msg = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                if (msg == "DNEVNIK_DISCOVER") {
                    val lanIp = WifiSyncPrefs.getLocalWifiIpv4Addresses().firstOrNull().orEmpty()
                    val reply = "DNEVNIK_HERE|$HTTP_PORT|${Build.MODEL}|$lanIp".toByteArray(Charsets.UTF_8)
                    val resp = DatagramPacket(reply, reply.size, packet.address, packet.port)
                    socket.send(resp)
                }
            }
        }
    }

    private fun runHttpAcceptLoop() {
        runCatching {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(HTTP_PORT))
            }
            serverSocket = server
            while (running) {
                val client = server.accept()
                scope.launch {
                    runCatching {
                        client.use { handleClient(it) }
                    }
                }
            }
        }
    }

    private suspend fun handleClient(socket: Socket) {
        socket.soTimeout = 30_000
        val input = BufferedInputStream(socket.getInputStream())
        val output = socket.getOutputStream()

        val headerBytes = ByteArrayOutputStream()
        var matched = 0
        while (true) {
            val b = input.read()
            if (b == -1) return
            headerBytes.write(b)
            matched = when {
                b == '\r'.code && (matched == 0 || matched == 2) -> matched + 1
                b == '\n'.code && (matched == 1 || matched == 3) -> matched + 1
                else -> 0
            }
            if (matched == 4) break
            if (headerBytes.size() > 32_768) return
        }

        val headerText = headerBytes.toString(Charsets.UTF_8.name())
        val lines = headerText.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return

        val requestLine = lines.first().split(' ')
        if (requestLine.size < 2) return
        val method = requestLine[0].uppercase()
        val rawTarget = requestLine[1]
        val path = rawTarget.substringBefore('?')
        val query = parseQuery(rawTarget.substringAfter('?', ""))

        val headers = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                headers[lines[i].substring(0, idx).trim().lowercase()] =
                    lines[i].substring(idx + 1).trim()
            }
        }

        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 1_048_576) ?: 0
        val bodyBytes = ByteArray(contentLength)
        var readTotal = 0
        while (readTotal < contentLength) {
            val n = input.read(bodyBytes, readTotal, contentLength - readTotal)
            if (n <= 0) break
            readTotal += n
        }
        val bodyText = String(bodyBytes, 0, readTotal, Charsets.UTF_8)

        if (method == "GET" && path == "/api/ping") {
            val ping = JSONObject().apply {
                put("app", "dnevnik")
                put("device", Build.MODEL)
                put("version", BuildConfig.VERSION_NAME)
            }
            writeJson(output, 200, "OK", ping)
            return
        }

        val expectedPin = WifiSyncPrefs.getOrCreatePin(context)
        val providedPin = headers["x-sync-pin"].orEmpty()
        if (providedPin != expectedPin) {
            writeJson(output, 401, "Unauthorized", JSONObject().put("error", "invalid_pin"))
            return
        }

        val db = DiaryDatabase.getInstance(context)
        db.ensureSeeded()
        val dao = db.diaryDao()

        when {
            method == "GET" && path == "/api/wait" -> {
                socket.inetAddress?.hostAddress?.let { pcIp ->
                    WifiSyncPrefs.setLastPcIp(context, pcIp)
                    WifiSyncService.onPcConnected(context, pcIp)
                }
                val since = query["since"]?.toLongOrNull() ?: 0L
                val cur = changeSeq.get()
                if (cur > since) {
                    writeJson(output, 200, "OK", JSONObject().put("version", cur).put("changed", true))
                    return
                }
                val waiter = CompletableDeferred<Long>()
                waiters.add(waiter)
                try {
                    val updated = withTimeoutOrNull(20_000L) { waiter.await() }
                    val finalVer = updated ?: changeSeq.get()
                    writeJson(
                        output,
                        200,
                        "OK",
                        JSONObject().put("version", finalVer).put("changed", updated != null || finalVer > since)
                    )
                } finally {
                    waiters.remove(waiter)
                }
            }

            method == "GET" && path == "/api/state" -> {
                socket.inetAddress?.hostAddress?.let { pcIp ->
                    WifiSyncPrefs.setLastPcIp(context, pcIp)
                    WifiSyncService.onPcConnected(context, pcIp)
                }
                val today = LocalDate.now()
                val from = runCatching { LocalDate.parse(query["from"]) }.getOrNull() ?: today.minusDays(7)
                val to = runCatching { LocalDate.parse(query["to"]) }.getOrNull() ?: today.plusDays(21)
                val fromStr = from.toString()
                val toStr = to.toString()

                val slots = dao.getAllScheduleSlotsSync()
                val overrides = dao.getHomeworkInRangeSync(fromStr, toStr) // wait, let's get overrides properly below
                val futureOverrides = dao.getOverridesFromDateSync(today.toString())
                val subjects = (slots.map { it.subjectName } + futureOverrides.map { it.subjectName })
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .sortedBy { it.lowercase() }
                val hw = overrides

                val ovSlotsArr = JSONArray()
                val ovMetaArr = JSONArray()
                var d = from
                while (!d.isAfter(to)) {
                    val dStr = d.toString()
                    dao.getOverridesForDateSync(dStr).forEach { ov ->
                        ovSlotsArr.put(
                            JSONObject().apply {
                                put("date", ov.date)
                                put("lessonNumber", ov.lessonNumber)
                                put("startTime", ov.startTime)
                                put("endTime", ov.endTime)
                                put("subjectName", ov.subjectName)
                                put("room", ov.room)
                            }
                        )
                    }
                    dao.getOverrideMetaForDateSync(dStr)?.let { meta ->
                        ovMetaArr.put(
                            JSONObject().apply {
                                put("date", meta.date)
                                put("isIncomplete", meta.isIncomplete)
                            }
                        )
                    }
                    d = d.plusDays(1)
                }

                val slotsArr = JSONArray()
                slots.forEach { s ->
                    slotsArr.put(
                        JSONObject().apply {
                            put("id", s.id)
                            put("dayOfWeek", s.dayOfWeek)
                            put("lessonNumber", s.lessonNumber)
                            put("startTime", s.startTime)
                            put("endTime", s.endTime)
                            put("subjectName", s.subjectName)
                            put("room", s.room)
                        }
                    )
                }

                val hwArr = JSONArray()
                hw.forEach { h ->
                    val photosArr = JSONArray()
                    h.photoPaths().forEach { fullPath ->
                        photosArr.put(File(fullPath).name)
                    }
                    hwArr.put(
                        JSONObject().apply {
                            put("id", h.id)
                            put("date", h.date)
                            put("scheduleSlotId", h.scheduleSlotId ?: JSONObject.NULL)
                            put("subjectName", h.subjectName)
                            put("text", h.text)
                            put("isDone", h.isDone)
                            put("photos", photosArr)
                        }
                    )
                }

                val subjArr = JSONArray(subjects)
                val resp = JSONObject().apply {
                    put("today", today.toString())
                    put("device", Build.MODEL)
                    put("version", BuildConfig.VERSION_NAME)
                    put("syncVersion", changeSeq.get())
                    put("subjects", subjArr)
                    put("baseSchedule", slotsArr)
                    put("overrides", ovSlotsArr)
                    put("overrideMeta", ovMetaArr)
                    put("homework", hwArr)
                }
                writeJson(output, 200, "OK", resp)
            }

            method == "GET" && path == "/api/photo" -> {
                val fileName = query["name"].orEmpty()
                if (fileName.isBlank() || fileName.contains('/') || fileName.contains('\\') || fileName.contains("..")) {
                    writeJson(output, 400, "Bad Request", JSONObject().put("error", "invalid_name"))
                    return
                }
                val file = File(File(context.filesDir, "homework_photos"), fileName)
                if (!file.exists() || !file.isFile) {
                    writeJson(output, 404, "Not Found", JSONObject().put("error", "not_found"))
                    return
                }
                val bytes = file.readBytes()
                val header = "HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                output.write(header.toByteArray(Charsets.US_ASCII))
                output.write(bytes)
                output.flush()
            }

            method == "POST" && path == "/api/homework/toggle" -> {
                val json = JSONObject(bodyText)
                val id = json.getLong("id")
                val isDone = json.getBoolean("isDone")
                dao.updateHomeworkDone(id, isDone)
                WidgetUpdateHelper.refreshAll(context)
                writeJson(output, 200, "OK", JSONObject().put("ok", true))
            }

            method == "POST" && path == "/api/homework/save" -> {
                val json = JSONObject(bodyText)
                val id = if (json.has("id") && !json.isNull("id")) json.getLong("id") else 0L
                val date = json.getString("date")
                val subjectName = json.getString("subjectName").trim()
                val text = json.optString("text", "").trim()
                val isDone = json.optBoolean("isDone", false)
                val slotId = if (json.has("scheduleSlotId") && !json.isNull("scheduleSlotId")) {
                    json.getLong("scheduleSlotId")
                } else null

                if (subjectName.isEmpty()) {
                    writeJson(output, 400, "Bad Request", JSONObject().put("error", "empty_subject"))
                    return
                }

                val existing = if (id > 0L) dao.getHomeworkByIdSync(id) else null
                if (text.isEmpty() && (existing == null || existing.photoPaths().isEmpty())) {
                    if (existing != null) dao.deleteHomeworkById(existing.id)
                    WidgetUpdateHelper.refreshAll(context)
                    writeJson(output, 200, "OK", JSONObject().put("deleted", true))
                    return
                }

                dao.insertSubject(SubjectEntity(name = subjectName, isBuiltIn = false))
                val newId = dao.upsertHomework(
                    HomeworkEntryEntity(
                        id = existing?.id ?: 0L,
                        date = date,
                        scheduleSlotId = slotId ?: existing?.scheduleSlotId,
                        subjectName = subjectName,
                        text = text,
                        photoPathsSerialized = existing?.photoPathsSerialized.orEmpty(),
                        isDone = isDone,
                        createdAt = existing?.createdAt ?: System.currentTimeMillis()
                    )
                )
                WidgetUpdateHelper.refreshAll(context)
                writeJson(output, 200, "OK", JSONObject().put("id", if (existing != null) existing.id else newId))
            }

            method == "POST" && path == "/api/homework/next" -> {
                val json = JSONObject(bodyText)
                val rawSubject = json.getString("subjectName").trim()
                val text = json.optString("text", "").trim()
                if (rawSubject.isEmpty() || text.isEmpty()) {
                    writeJson(output, 400, "Bad Request", JSONObject().put("error", "empty_fields"))
                    return
                }
                val knownSubjects = dao.getAllSubjectsSync().map { it.name }.ifEmpty { ScheduleSeed.builtInSubjects }
                val subject = SubjectNormalizer.normalizeSubject(rawSubject, knownSubjects)
                val baseSlots = dao.getAllScheduleSlotsSync()
                val today = LocalDate.now()

                var targetDate: LocalDate? = null
                for (offset in 1L..21L) {
                    val d = today.plusDays(offset)
                    if (d.dayOfWeek == DayOfWeek.SUNDAY) continue
                    val ov = dao.getOverridesForDateSync(d.toString())
                    val daySubjects = if (ov.isNotEmpty()) {
                        ov.map { it.subjectName }
                    } else {
                        baseSlots.filter { it.dayOfWeek == d.dayOfWeek.value }.map { it.subjectName }
                    }
                    if (daySubjects.any { SubjectNormalizer.areEquivalent(it, subject, knownSubjects) }) {
                        targetDate = d
                        break
                    }
                }
                if (targetDate == null) {
                    var d = today.plusDays(1)
                    while (d.dayOfWeek == DayOfWeek.SUNDAY) d = d.plusDays(1)
                    targetDate = d
                }

                dao.insertSubject(SubjectEntity(name = subject, isBuiltIn = false))
                val existingOnDate = dao.getHomeworkForDateSync(targetDate.toString()).firstOrNull {
                    !it.isDone && SubjectNormalizer.areEquivalent(it.subjectName, subject, knownSubjects)
                }
                if (existingOnDate != null) {
                    val merged = listOf(existingOnDate.text.trim(), text).filter { it.isNotEmpty() }.distinct().joinToString("\n—\n")
                    dao.upsertHomework(existingOnDate.copy(text = merged))
                } else {
                    dao.upsertHomework(
                        HomeworkEntryEntity(
                            date = targetDate.toString(),
                            scheduleSlotId = null,
                            subjectName = subject,
                            text = text,
                            isDone = false
                        )
                    )
                }
                WidgetUpdateHelper.refreshAll(context)
                writeJson(
                    output,
                    200,
                    "OK",
                    JSONObject().apply {
                        put("date", targetDate.toString())
                        put("subjectName", subject)
                    }
                )
            }

            method == "POST" && path == "/api/homework/delete" -> {
                val json = JSONObject(bodyText)
                val id = json.getLong("id")
                dao.getHomeworkByIdSync(id)?.let { entry ->
                    PhotoStorage.deleteFiles(entry.photoPaths())
                    dao.deleteHomeworkById(entry.id)
                }
                WidgetUpdateHelper.refreshAll(context)
                writeJson(output, 200, "OK", JSONObject().put("ok", true))
            }

            else -> writeJson(output, 404, "Not Found", JSONObject().put("error", "unknown_endpoint"))
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        return query.split('&')
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null
                else {
                    val k = URLDecoder.decode(part.substring(0, idx), "UTF-8")
                    val v = URLDecoder.decode(part.substring(idx + 1), "UTF-8")
                    k to v
                }
            }
            .toMap()
    }

    private fun writeJson(output: java.io.OutputStream, code: Int, reason: String, json: JSONObject) {
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $code $reason\r\nContent-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(bytes)
        output.flush()
    }

    companion object {
        const val HTTP_PORT = 8765
        const val DISCOVERY_PORT = 8766
        const val PC_PUSH_PORT = 8767

        private val changeSeq = AtomicLong(1L)
        private val waiters = CopyOnWriteArrayList<CompletableDeferred<Long>>()

        @Volatile
        private var sharedInstance: WifiSyncServer? = null

        @Synchronized
        fun ensureStarted(context: Context) {
            if (sharedInstance == null) {
                sharedInstance = WifiSyncServer(context.applicationContext).also { it.start() }
            }
        }

        @Synchronized
        fun stopAll() {
            sharedInstance?.stop()
            sharedInstance = null
        }

        fun notifyPcDataChangedAsync(context: Context) {
            val nextVer = changeSeq.incrementAndGet()
            for (w in waiters) {
                w.complete(nextVer)
            }
            if (!WifiSyncPrefs.isSyncEnabled(context)) return
            val appCtx = context.applicationContext
            CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }).launch {
                runCatching {
                    val payload = "DNEVNIK_UPDATED".toByteArray(Charsets.UTF_8)
                    DatagramSocket().use { sock ->
                        sock.broadcast = true
                        WifiSyncPrefs.getLastPcIp(appCtx)?.let { pcIp ->
                            runCatching {
                                sock.send(DatagramPacket(payload, payload.size, InetAddress.getByName(pcIp), PC_PUSH_PORT))
                            }
                        }
                        runCatching {
                            sock.send(DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), PC_PUSH_PORT))
                        }
                        for (localIp in WifiSyncPrefs.getLocalWifiIpv4Addresses()) {
                            val parts = localIp.split('.')
                            if (parts.size == 4) {
                                val bcast = "${parts[0]}.${parts[1]}.${parts[2]}.255"
                                runCatching {
                                    sock.send(DatagramPacket(payload, payload.size, InetAddress.getByName(bcast), PC_PUSH_PORT))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
