package com.dustersound.obd.obd

/**
 * Standard SAE J2012 OBD-II Mode 03 DTC parser with Ukrainian descriptions
 * for common Renault/Dacia Duster 1.6 (H4M/K4M + LPG) fault codes.
 */
object DtcDecoder {

    private val commonDescriptions: Map<String, String> = mapOf(
        "P0105" to "Датчик тиску MAP — несправність ланцюга",
        "P0106" to "Датчик тиску MAP — вихід за діапазон",
        "P0107" to "Датчик тиску MAP — низький сигнал",
        "P0108" to "Датчик тиску MAP — високий сигнал",
        "P0110" to "Датчик температури впускного повітря",
        "P0115" to "Датчик температури двигуна (ОР)",
        "P0117" to "Датчик температури ОР — низький рівень",
        "P0118" to "Датчик температури ОР — високий рівень",
        "P0120" to "Датчик положення дросельної заслінки",
        "P0130" to "Лямбда-зонд 1 (до каталізатора) — ланцюг",
        "P0135" to "Підігрів лямбда-зонда 1",
        "P0136" to "Лямбда-зонд 2 (після каталізатора)",
        "P0141" to "Підігрів лямбда-зонда 2",
        "P0170" to "Порушення паливної корекції (перевірте ГБО)",
        "P0171" to "Бідна суміш (підсмоктування повітря або бідне ГБО)",
        "P0172" to "Багата суміш (перелив ГБО або форсунок)",
        "P0300" to "Множинні пропуски запалювання",
        "P0301" to "Пропуски запалювання — циліндр 1",
        "P0302" to "Пропуски запалювання — циліндр 2",
        "P0303" to "Пропуски запалювання — циліндр 3",
        "P0304" to "Пропуски запалювання — циліндр 4",
        "P0325" to "Датчик детонації",
        "P0335" to "Датчик положення колінвала (ДПКВ)",
        "P0340" to "Датчик положення розподільчого вала (ДПРВ)",
        "P0420" to "Низька ефективність каталізатора (часто на ГБО)",
        "P0443" to "Клапан продувки адсорбера",
        "P0500" to "Датчик швидкості автомобіля",
        "P0505" to "Система регулювання холостого ходу",
        "P0562" to "Низька напруга бортмережі (АКБ / генератор)",
        "P0563" to "Висока напруга бортмережі (регулятор генератора)"
    )

    fun parseMode03Response(response: String): List<DtcItem> {
        val clean = response.uppercase().replace(Regex("[^0-9A-F]"), "")
        val idx = clean.indexOf("43")
        if (idx == -1) return emptyList()

        // CAN (ISO 15765-4) response format: 43 <count> <DTC1_hi><DTC1_lo> ...
        // Legacy KWP format: 43 <DTC1_hi><DTC1_lo> ...
        val payload = clean.substring(idx + 2)
        val hexData = if (payload.length >= 6 && payload.length % 4 == 2) {
            payload.substring(2) // strip CAN DTC count byte
        } else {
            payload
        }

        val result = mutableListOf<DtcItem>()
        var pos = 0
        while (pos + 4 <= hexData.length) {
            val word = hexData.substring(pos, pos + 4)
            pos += 4
            if (word == "0000") continue
            val code = decodeWord(word) ?: continue
            if (result.none { it.code == code }) {
                val desc = commonDescriptions[code] ?: "Код несправності $code"
                result.add(DtcItem(code = code, description = desc))
            }
        }
        return result
    }

    private fun decodeWord(fourHex: String): String? {
        val firstNibble = fourHex[0].digitToIntOrNull(16) ?: return null
        val prefix = when ((firstNibble shr 2) and 0x3) {
            0 -> 'P'
            1 -> 'C'
            2 -> 'B'
            else -> 'U'
        }
        val secondDigit = firstNibble and 0x3
        return "$prefix$secondDigit${fourHex.substring(1, 4)}"
    }
}
