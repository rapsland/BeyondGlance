package de.rapsland.huaweiwatch.protocol

object FileUpload {
    const val SERVICE_ID = 0x28
    const val SUCCESS = 100000

    object Command {
        const val INFO = 0x02
        const val HASH = 0x03
        const val CONSULT = 0x04
        const val CHUNK_PARAMS = 0x05
        const val CHUNK = 0x06
        const val RESULT = 0x07
        const val DEVICE_ERROR = 0x08
    }

    object FileType {
        const val WATCHFACE = 1
        const val MUSIC = 2
        const val APP = 6
    }

    data class Addressee(
        val source: String,
        val destination: String,
        val sourceFingerprint: String,
        val destinationFingerprint: String
    )

    fun info(fileName: String, size: Int, type: Int, addressee: Addressee? = null): HuaweiTLV {
        var tlv = HuaweiTLV()
            .with(0x01, fileName.toByteArray(Charsets.UTF_8))
            .with(0x02, intToBigEndian32(size))
            .with(0x03, byteArrayOf(type.toByte()))
        if (type == FileType.WATCHFACE) {
            val parts = fileName.split("_", limit = 2)
            tlv = tlv.with(0x05, parts[0].toByteArray(Charsets.UTF_8))
                .with(0x06, (parts.getOrNull(1) ?: "1.0.0").toByteArray(Charsets.UTF_8))
        }
        if (addressee != null) {
            tlv = tlv.with(0x08, addressee.source.toByteArray(Charsets.UTF_8))
                .with(0x09, addressee.destination.toByteArray(Charsets.UTF_8))
                .with(0x0A)
                .with(0x0B, addressee.sourceFingerprint.toByteArray(Charsets.UTF_8))
                .with(0x0C, addressee.destinationFingerprint.toByteArray(Charsets.UTF_8))
        }
        return tlv
    }

    fun hash(fileId: Int, sha256: ByteArray): HuaweiTLV =
        HuaweiTLV().with(0x01, byteArrayOf(fileId.toByte())).with(0x03, sha256)

    fun consultAck(fileId: Int, noEncrypt: Boolean): HuaweiTLV {
        var tlv = HuaweiTLV().with(0x7F, intToBigEndian32(SUCCESS)).with(0x01, byteArrayOf(fileId.toByte()))
        if (noEncrypt) tlv = tlv.with(0x09, byteArrayOf(0x01))
        return tlv
    }

    fun complete(fileId: Int): HuaweiTLV =
        HuaweiTLV().with(0x7F, intToBigEndian32(SUCCESS)).with(0x01, byteArrayOf(fileId.toByte()))

    fun chunkPayloads(data: ByteArray, offset: Int, size: Int, unitSize: Int, fileId: Int): List<ByteArray> {
        val payloads = ArrayList<ByteArray>()
        val step = unitSize.coerceAtLeast(1)
        val end = minOf(offset + size, data.size)
        var pos = offset
        var index = 0
        while (pos < end) {
            val sliceEnd = minOf(pos + step, end)
            val len = sliceEnd - pos
            val payload = ByteArray(6 + len)
            payload[0] = fileId.toByte()
            payload[1] = (index and 0xFF).toByte()
            intToBigEndian32(pos).copyInto(payload, 2)
            data.copyInto(payload, 6, pos, sliceEnd)
            payloads.add(payload)
            pos = sliceEnd
            index = (index + 1) and 0xFF
        }
        return payloads
    }

    fun describeError(code: Int): String = when (code) {
        140004 -> "Zu viele Watchfaces/Dateien auf der Uhr (140004)"
        140008 -> "Datei existiert bereits auf der Uhr (140008)"
        140009 -> "Kein Speicherplatz auf der Uhr (140009)"
        else -> "Uhr-Upload-Fehlercode $code"
    }
}

object WatchApps {
    const val SERVICE_ID = 0x2A
    const val DELETE_COMMAND = 0x01
    const val INSTALL_STATUS_COMMAND = 0x02
    const val LIST_COMMAND = 0x03
    const val PARAMS_COMMAND = 0x06

    data class InstalledApp(
        val packageName: String,
        val name: String,
        val version: String
    )

    fun delete(packageName: String): HuaweiTLV =
        HuaweiTLV().with(0x01, byteArrayOf(0x01)).with(0x02, packageName.toByteArray(Charsets.UTF_8))

    private fun groups(tlv: HuaweiTLV): List<HuaweiTLV> {
        val outer = tlv.value(0x81) ?: return emptyList()
        val container = runCatching { HuaweiTLV.parse(outer) }.getOrNull() ?: return emptyList()
        return container.items.filter { it.tag == 0x82 }.mapNotNull { runCatching { HuaweiTLV.parse(it.value) }.getOrNull() }
    }

    private fun text(tlv: HuaweiTLV, tag: Int): String =
        tlv.value(tag)?.toString(Charsets.UTF_8)?.trimEnd('\u0000')?.trim().orEmpty()

    fun apiLevel(tlv: HuaweiTLV): Int? = groups(tlv).firstOrNull()?.intValue(0x04)

    fun describeParams(tlv: HuaweiTLV): String {
        val p = groups(tlv).firstOrNull() ?: return "keine App-Plattform-Parameter"
        val type = p.intValue(0x03) ?: -1
        val api = p.intValue(0x04) ?: -1
        val os = text(p, 0x05)
        val w = p.intValue(0x07)
        val h = p.intValue(0x08)
        return buildString {
            append("Typ ").append(type)
            if (type == 38) append(" (Lite Wearable)")
            append(", API ").append(api)
            if (os.isNotEmpty()) append(", OS ").append(os)
            if (w != null && h != null) append(", ${w}×${h}")
        }
    }

    fun installed(tlv: HuaweiTLV): List<InstalledApp> {
        return groups(tlv).map {
            InstalledApp(
                packageName = text(it, 0x03),
                name = text(it, 0x06).ifBlank { text(it, 0x03) },
                version = text(it, 0x04)
            )
        }
    }

    fun describeStatus(status: Int): String = when (status) {
        in 0..100 -> "Installiere $status%"
        101 -> "Installation gestartet"
        102 -> "INSTALLIERT"
        103 -> "Installation FEHLGESCHLAGEN (103)"
        104 -> "Deinstallation gestartet"
        105 -> "Deinstalliert"
        106 -> "Deinstallation fehlgeschlagen"
        else -> "Status $status"
    }
}

object WatchFaceService {
    const val SERVICE_ID = 0x27
    const val PARAMS_COMMAND = 0x01
    const val LIST_COMMAND = 0x02
    const val OPERATION_COMMAND = 0x03
    const val CONFIRM_COMMAND = 0x05
    const val NAME_COMMAND = 0x06

    const val OP_ACTIVATE = 1
    const val OP_DELETE = 2

    data class InstalledFace(
        val name: String,
        val version: String,
        val type: Int,
        val title: String = ""
    ) {
        val isCurrent: Boolean get() = (type and 1) == 1
        val isFactory: Boolean get() = ((type ushr 1) and 1) == 1
        val fileName: String get() = if (version.isNotEmpty()) "${name}_$version" else name
        val displayTitle: String get() = title.ifBlank { name }
    }

    fun splitFileName(fileName: String): Pair<String, String> {
        val clean = fileName.removeSuffix(".hwt")
        val parts = clean.split("_", limit = 2)
        return parts[0] to (parts.getOrNull(1) ?: "")
    }

    fun listRequest(): HuaweiTLV =
        HuaweiTLV().with(0x01).with(0x06, byteArrayOf(0x03))

    fun parseList(tlv: HuaweiTLV): List<InstalledFace> {
        val outer = tlv.value(0x81) ?: return emptyList()
        val container = runCatching { HuaweiTLV.parse(outer) }.getOrNull() ?: return emptyList()
        return container.items.filter { it.tag == 0x82 }.mapNotNull { item ->
            val face = runCatching { HuaweiTLV.parse(item.value) }.getOrNull() ?: return@mapNotNull null
            val name = face.value(0x03)?.toString(Charsets.UTF_8)?.trim('\u0000', ' ').orEmpty()
            val version = face.value(0x04)?.toString(Charsets.UTF_8)?.trim('\u0000', ' ').orEmpty()
            val type = face.intValue(0x05) ?: 0
            if (name.isEmpty()) null else InstalledFace(name = name, version = version, type = type)
        }
    }

    fun operation(fileName: String, op: Int): HuaweiTLV {
        val (name, version) = splitFileName(fileName)
        return HuaweiTLV()
            .with(0x01, name.toByteArray(Charsets.UTF_8))
            .with(0x02, version.toByteArray(Charsets.UTF_8))
            .with(0x03, byteArrayOf(op.toByte()))
    }

    fun nameRequest(faces: List<InstalledFace>): HuaweiTLV {
        var list = HuaweiTLV()
        for (face in faces) {
            val inner = HuaweiTLV().with(0x04, face.name.toByteArray(Charsets.UTF_8))
            list = list.with(0x83, inner.serialize())
        }
        return HuaweiTLV().with(0x01, byteArrayOf(0x01)).with(0x82, list.serialize())
    }

    fun parseNames(tlv: HuaweiTLV): Map<String, String> {
        val outer = tlv.value(0x82) ?: return emptyMap()
        val container = runCatching { HuaweiTLV.parse(outer) }.getOrNull() ?: return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (item in container.items) {
            if (item.tag != 0x83) continue
            val face = runCatching { HuaweiTLV.parse(item.value) }.getOrNull() ?: continue
            val id = face.value(0x04)?.toString(Charsets.UTF_8)?.trim('\u0000', ' ').orEmpty()
            val title = face.value(0x05)?.toString(Charsets.UTF_8)?.trim('\u0000', ' ').orEmpty()
            if (id.isNotEmpty() && title.isNotEmpty()) {
                map[id] = title
            }
        }
        return map
    }

    fun confirmReply(fileName: String): HuaweiTLV {
        val (name, version) = splitFileName(fileName)
        var tlv = HuaweiTLV().with(0x01, name.toByteArray(Charsets.UTF_8))
        if (version.isNotEmpty()) {
            tlv = tlv.with(0x02, version.toByteArray(Charsets.UTF_8))
        }
        return tlv.with(0x7F, intToBigEndian32(HuaweiPacket.RESULT_SUCCESS))
    }

    fun activate(fileName: String): HuaweiTLV = operation(fileName, OP_ACTIVATE)
}

object P2P {
    const val SERVICE_ID = 0x34
    const val COMMAND_ID = 0x01

    object Kind {
        const val PING = 1
        const val DATA = 2
        const val ACK = 3
    }

    object Code {
        const val OK = 0xCF
        const val PING_REPLY = 0xCD
    }

    data class Message(
        val kind: Int,
        val sequence: Int,
        val source: String,
        val destination: String,
        val data: ByteArray?,
        val code: Int?
    )

    fun request(
        kind: Int,
        sequence: Int,
        source: String,
        destination: String,
        sourceFingerprint: String? = null,
        destinationFingerprint: String? = null,
        data: ByteArray? = null,
        code: Int = 0
    ): HuaweiTLV {
        var tlv = HuaweiTLV()
            .with(0x01, byteArrayOf(kind.toByte()))
            .with(0x02, intToBigEndian16(sequence))
            .with(0x03, source.toByteArray(Charsets.UTF_8))
            .with(0x04, destination.toByteArray(Charsets.UTF_8))
        if (kind == Kind.DATA) {
            sourceFingerprint?.let { tlv = tlv.with(0x05, it.toByteArray(Charsets.UTF_8)) }
            destinationFingerprint?.let { tlv = tlv.with(0x06, it.toByteArray(Charsets.UTF_8)) }
        }
        if (data != null && data.isNotEmpty()) {
            tlv = tlv.with(0x07, data)
        }
        if (kind == Kind.ACK) {
            tlv = tlv.with(0x08, intToBigEndian32(code))
        }
        return tlv
    }

    fun parse(tlv: HuaweiTLV): Message? {
        val kind = tlv.value(0x01)?.firstOrNull()?.toInt()?.and(0xFF) ?: return null
        val seq = tlv.intValue(0x02) ?: return null
        fun txt(tag: Int): String = tlv.value(tag)?.toString(Charsets.UTF_8).orEmpty()
        return Message(
            kind = kind,
            sequence = seq,
            source = txt(0x03),
            destination = txt(0x04),
            data = tlv.value(0x07),
            code = tlv.intValue(0x08)
        )
    }
}
